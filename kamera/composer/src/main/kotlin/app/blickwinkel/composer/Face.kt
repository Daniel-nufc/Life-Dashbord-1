package app.blickwinkel.composer

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ein Gesicht im Bild. [blink]: Lider zu, 0..1; bei Lachen, Brille und Blick nach unten auch ohne Blinzeln erhöht,
 * darum nur innerhalb einer Serie vergleichen. null = zu sehr von der Seite, um etwas zu sagen.
 */
data class Face(val box: Frame, val blink: Float?)

/** Farbe zwischen den Bildpunkten, 0..1; außerhalb schwarz. */
internal fun RgbImage.sample(x: Float, y: Float, out: FloatArray, o: Int) {
    if (x < 0 || y < 0 || x > width - 1 || y > height - 1) return
    val x0 = min(x.toInt(), max(0, width - 2))
    val y0 = min(y.toInt(), max(0, height - 2))
    val fx = x - x0
    val fy = y - y0
    val x1 = min(x0 + 1, width - 1)
    val y1 = min(y0 + 1, height - 1)
    for (c in 0..2) {
        val shift = 16 - 8 * c
        fun at(px: Int, py: Int) = (pixels[py * width + px] shr shift and 255).toFloat()
        out[o + c] = ((at(x0, y0) * (1 - fx) + at(x1, y0) * fx) * (1 - fy) + (at(x0, y1) * (1 - fx) + at(x1, y1) * fx) * fy) / 255f
    }
}

/** Findet Gesichter (YuNet) und liest die Augen daran ab (MediaPipe). Nicht gleichzeitig aus mehreren Threads benutzen. */
class FaceReader(files: ModelFiles, threads: Int = 4) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private fun open(files: ModelFiles, name: String, threads: Int) = env.createSession(files.read(name), OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) })
    private val finder = open(files, "face.onnx", threads)
    private val points = open(files, "facepoints.onnx", threads)
    private val traits = open(files, "facetraits.onnx", threads)

    /** [nose]: wie weit die Nase neben der Mitte der Augen liegt, in Gesichtsbreiten. In Bildpunkten. */
    private class Found(val score: Float, val x: Float, val y: Float, val w: Float, val h: Float, val tilt: Float, val nose: Float)

    /** Die größten Gesichter, das größte zuerst. */
    fun read(img: RgbImage): List<Face> = find(img).map { f ->
        Face(Frame((f.x - f.w / 2) / img.width, (f.y - f.h / 2) / img.height, f.w / img.width, f.h / img.height), look(img, f))
    }

    private fun find(img: RgbImage): List<Found> {
        val k = SIDE / max(img.width, img.height).toFloat()
        val small = img.resample(Frame.FULL, max(1, Math.round(img.width * k)), max(1, Math.round(img.height * k)))
        val data = FloatArray(3 * SIDE * SIDE)
        for (y in 0 until small.height) for (x in 0 until small.width) {
            val p = small.pixels[y * small.width + x]
            val o = y * SIDE + x
            // Reihenfolge Blau, Grün, Rot
            data[o] = (p and 255).toFloat()
            data[SIDE * SIDE + o] = (p shr 8 and 255).toFloat()
            data[2 * SIDE * SIDE + o] = (p shr 16 and 255).toFloat()
        }
        val all = mutableListOf<Found>()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong())).use { input ->
            finder.run(mapOf("input" to input)).use { res ->
                fun out(name: String) = (res.get(name).get() as OnnxTensor).floatBuffer
                for (step in intArrayOf(8, 16, 32)) {
                    val n = SIDE / step
                    val cls = out("cls_$step")
                    val obj = out("obj_$step")
                    val box = out("bbox_$step")
                    val eyes = out("kps_$step")
                    for (i in 0 until n * n) {
                        val s = sqrt(cls.get(i).coerceIn(0f, 1f) * obj.get(i).coerceIn(0f, 1f))
                        if (s < SURE) continue
                        val cx = i % n
                        val cy = i / n
                        all += Found(
                            s, (cx + box.get(4 * i)) * step / k, (cy + box.get(4 * i + 1)) * step / k, exp(box.get(4 * i + 2)) * step / k, exp(box.get(4 * i + 3)) * step / k,
                            atan2(eyes.get(10 * i + 3) - eyes.get(10 * i + 1), eyes.get(10 * i + 2) - eyes.get(10 * i)),
                            (eyes.get(10 * i + 4) - (eyes.get(10 * i) + eyes.get(10 * i + 2)) / 2) / exp(box.get(4 * i + 2)),
                        )
                    }
                }
            }
        }
        val keep = mutableListOf<Found>()
        for (f in all.sortedByDescending { it.score }) if (keep.none { abs(it.x - f.x) < 0.5f * max(it.w, f.w) && abs(it.y - f.y) < 0.5f * max(it.h, f.h) }) keep += f
        // Leute im Hintergrund dürfen blinzeln
        val top = keep.maxOfOrNull { it.h } ?: return emptyList()
        return keep.filter { it.h >= 0.45f * top && it.h >= MIN * max(img.width, img.height) }.sortedByDescending { it.h }.take(MAX)
    }

    private fun look(img: RgbImage, f: Found): Float? = points(img, f)?.let { traits(it).let { o -> (o[9] + o[10]) / 2 } }

    /** Wie der größte Kopf im Bild gehalten wird, null = keiner da. */
    fun head(img: RgbImage): Head? {
        val f = find(img).firstOrNull() ?: return null
        val x = f.x / img.width
        val y = f.y / img.height
        val size = f.h / img.height
        val p = points(img, f)
        // Ganz von der Seite sieht das feine Netz nichts mehr, die Nase verrät noch die Richtung
        if (p == null) return Head(x, y, size, 0f, if (f.nose < -0.05f) -SIDEWAYS else if (f.nose > 0.05f) SIDEWAYS else 0f, 0f, null, false)
        fun at(i: Int, c: Int) = p[3 * i + c]
        fun deg(a: Float, b: Float) = Math.toDegrees(atan2(a, b).toDouble()).toFloat()
        // 234 und 454 liegen an den Schläfen, 10 oben an der Stirn, 152 am Kinn. Die Tiefe wächst von der Kamera weg
        val side = Triple(at(454, 0) - at(234, 0), at(454, 1) - at(234, 1), at(454, 2) - at(234, 2))
        val down = Triple(at(152, 0) - at(10, 0), at(152, 1) - at(10, 1), at(152, 2) - at(10, 2))
        val o = traits(p)
        return Head(
            x, y, size, Math.toDegrees(f.tilt.toDouble()).toFloat() + deg(side.second, side.first), deg(side.third, hypot(side.first, side.second)), -deg(down.third, hypot(down.first, down.second)), (o[44] + o[45]) / 2, true,
        )
    }

    /** Alle 478 Punkte im aufrecht gedrehten Ausschnitt, je x, y und Tiefe; null = nicht deutlich genug. */
    private fun points(img: RgbImage, f: Found): FloatArray? {
        val s = GROW * max(f.w, f.h) / CROP
        val c = cos(f.tilt) * s
        val d = sin(f.tilt) * s
        val data = FloatArray(CROP * CROP * 3)
        for (v in 0 until CROP) for (u in 0 until CROP) {
            val a = u - CROP / 2f
            val b = v - CROP / 2f
            img.sample(f.x + c * a - d * b, f.y + d * a + c * b, data, (v * CROP + u) * 3)
        }
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, CROP.toLong(), CROP.toLong(), 3)).use { input ->
            points.run(mapOf(points.inputNames.first() to input)).use { res ->
                if ((res[1] as OnnxTensor).floatBuffer.get(0) < CLEAR) return null
                val o = (res[0] as OnnxTensor).floatBuffer
                FloatArray(o.remaining()) { o.get(it) }
            }
        }
    }

    /** Gesichtsausdruck, 52 Werte 0..1, in der Reihenfolge von MediaPipe. */
    private fun traits(p: FloatArray): FloatArray {
        val marks = FloatArray(2 * SUBSET.size) { p[3 * SUBSET[it / 2] + it % 2] }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(marks), longArrayOf(1, SUBSET.size.toLong(), 2)).use { input ->
            traits.run(mapOf(traits.inputNames.first() to input)).use { res ->
                val o = (res[0] as OnnxTensor).floatBuffer
                return FloatArray(o.remaining()) { o.get(it) }
            }
        }
    }

    override fun close() {
        finder.close()
        points.close()
        traits.close()
    }

    private companion object {
        const val SIDE = 640
        const val CROP = 256
        const val GROW = 1.5f
        const val SURE = 0.6f
        const val CLEAR = 5f
        const val MIN = 0.04f
        const val MAX = 6
        const val SIDEWAYS = 65f

        /** Diese 146 der 478 Punkte braucht das Netz für den Gesichtsausdruck (blendshape_subset von MediaPipe). */
        val SUBSET = intArrayOf(
            0, 1, 4, 5, 6, 7, 8, 10, 13, 14, 17, 21, 33, 37, 39, 40, 46, 52, 53, 54, 55, 58, 61, 63,
            65, 66, 67, 70, 78, 80, 81, 82, 84, 87, 88, 91, 93, 95, 103, 105, 107, 109, 127, 132, 133, 136, 144, 145,
            146, 148, 149, 150, 152, 153, 154, 155, 157, 158, 159, 160, 161, 162, 163, 168, 172, 173, 176, 178, 181, 185, 191, 195,
            197, 234, 246, 249, 251, 263, 267, 269, 270, 276, 282, 283, 284, 285, 288, 291, 293, 295, 296, 297, 300, 308, 310, 311,
            312, 314, 317, 318, 321, 323, 324, 332, 334, 336, 338, 356, 361, 362, 365, 373, 374, 375, 377, 378, 379, 380, 381, 382,
            384, 385, 386, 387, 388, 389, 390, 397, 398, 400, 402, 405, 409, 415, 454, 466, 468, 469, 470, 471, 472, 473, 474, 475,
            476, 477,
        )
    }
}

/**
 * Wie sehr stören geschlossene Augen in jedem Bild einer Serie, 0..1? Verglichen wird jedes Gesicht mit seiner offensten
 * Aufnahme, damit schmale Augen beim Lachen oder ein gewollter Blick nach unten nicht als Blinzeln gelten.
 * [lost]: So sehr stört es, wenn ein Gesicht nur in diesem Bild nicht zu erkennen ist, etwa verwischt.
 */
fun blinks(series: List<List<Face>>, lost: Float = 0f): List<Float> {
    val alone = series.all { it.size <= 1 }
    // Wer ist wer? In einer schnellen Serie bleibt jeder fast an seinem Platz, eine einzelne Person darf auch laufen
    val people = mutableListOf<Array<Face?>>()
    series.forEachIndexed { n, faces ->
        for (f in faces) {
            val same = people.filter { it[n] == null }.minByOrNull { away(it, f) }?.takeIf { alone || away(it, f) < 0.7f }
            (same ?: arrayOfNulls<Face>(series.size).also { people += it })[n] = f
        }
    }
    val worst = FloatArray(series.size)
    for (p in people) {
        val open = p.mapNotNull { it?.blink }.minOrNull() ?: continue
        val sure = p.count { it?.blink != null } * 2 > series.size
        for (n in series.indices) worst[n] = max(worst[n], p[n]?.blink?.let { smooth((it - open - 0.12f) / 0.2f) } ?: if (sure) lost else 0f)
    }
    return worst.toList()
}

/** Abstand zur letzten bekannten Stelle, in Gesichtsbreiten. */
private fun away(person: Array<Face?>, f: Face): Float {
    val p = person.last { it != null }!!.box
    return max(abs(p.centerX - f.box.centerX) / max(p.width, f.box.width), abs(p.centerY - f.box.centerY) / max(p.height, f.box.height))
}

/** Schärfe des größten Gesichts, denn darauf schaut jeder zuerst; null = keins oder zu klein. */
fun faceSharpness(img: RgbImage, faces: List<Face>): Float? {
    val b = faces.firstOrNull()?.box ?: return null
    val l = max(0f, b.left)
    val t = max(0f, b.top)
    val f = Frame(l, t, min(1f, b.left + b.width) - l, min(1f, b.top + b.height) - t)
    val w = Math.round(f.width * img.width)
    val h = Math.round(f.height * img.height)
    return if (min(w, h) < 90) null else sharpness(img.resample(f, w, h))
}
