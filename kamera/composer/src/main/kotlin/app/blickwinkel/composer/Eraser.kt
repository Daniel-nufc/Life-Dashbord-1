package app.blickwinkel.composer

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Ein Strich mit dem Finger: Punkte und Dicke als Anteil des Fotos (0..1), [radius] bezogen auf die Breite. */
class Stroke(val points: List<Pair<Float, Float>>, val radius: Float)

/** Ein neu gemaltes Stück: [image] mit Deckkraft gehört an die Stelle [box] des Fotos. */
class Patch(val box: Frame, val image: RgbImage)

/**
 * Malt Störendes weg und füllt die Stelle passend zur Umgebung: ein Passant, ein Mülleimer, ein Kabel.
 * Netz: MI-GAN (Picsart AI Research, MIT), rechnet nur rund um die Stelle.
 */
class Eraser(files: ModelFiles, threads: Int = 4) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val net = OrtSession.SessionOptions().use { o ->
        o.setIntraOpNumThreads(threads)
        env.createSession(files.read("erase.onnx"), o)
    }

    /** Null, wenn der Strich fast das ganze Foto bedeckt: Dann fehlt die Umgebung, aus der man etwas malen könnte. */
    fun erase(img: RgbImage, stroke: Stroke): Patch? = erase(img.width, img.height, stroke) { x, y, w, h -> IntArray(w * h) { img.pixels[(y + it / w) * img.width + x + it % w] } }

    /** Dasselbe für große Fotos: [pixels] liefert nur das Stück ab x, y mit Breite und Höhe. */
    fun erase(w: Int, h: Int, stroke: Stroke, pixels: (Int, Int, Int, Int) -> IntArray): Patch? {
        val r = max(stroke.radius * w, 3f)
        val xs = stroke.points.map { it.first * w }
        val ys = stroke.points.map { it.second * h }
        if (xs.isEmpty()) return null
        val soft = max(3f, r * 0.25f)
        val left = xs.min() - r - soft
        val right = xs.max() + r + soft
        val top = ys.min() - r - soft
        val bottom = ys.max() + r + soft
        // Reichlich Umgebung: Daraus lernt das Netz, was dort hingehört
        val side = max(MIN_SIDE.toFloat(), 2.6f * max(right - left, bottom - top))
        val x0 = ((left + right - side) / 2).toInt().coerceIn(0, max(0, w - side.toInt()))
        val y0 = ((top + bottom - side) / 2).toInt().coerceIn(0, max(0, h - side.toInt()))
        val cw = min(side.toInt(), w - x0)
        val ch = min(side.toInt(), h - y0)
        val far = distance(cw, ch, xs.map { it - x0 }, ys.map { it - y0 }, r, soft)
        // Es zählt, was übermalt ist: Ein dünnes Kabel quer durchs Bild geht
        if (far.count { it <= r } > MOST * w * h) return null
        val hole = ByteBuffer.allocateDirect(cw * ch)
        for (i in 0 until cw * ch) hole.put(i, if (far[i] <= r) 0 else -1)
        val rgb = ByteBuffer.allocateDirect(3 * cw * ch)
        pixels(x0, y0, cw, ch).forEachIndexed { i, p -> for (c in 0..2) rgb.put(c * cw * ch + i, (p shr (16 - 8 * c)).toByte()) }
        val out = OnnxTensor.createTensor(env, rgb, longArrayOf(1, 3, ch.toLong(), cw.toLong()), OnnxJavaType.UINT8).use { image ->
            OnnxTensor.createTensor(env, hole, longArrayOf(1, 1, ch.toLong(), cw.toLong()), OnnxJavaType.UINT8).use { mask ->
                net.run(mapOf("image" to image, "mask" to mask)).use { res -> (res[0] as OnnxTensor).byteBuffer.let { b -> ByteArray(b.remaining()).also(b::get) } }
            }
        }
        // Nur das Neue mitnehmen, mit weichem Rand
        val px0 = max(0, left.toInt() - x0)
        val py0 = max(0, top.toInt() - y0)
        val pw = min(cw, (right - x0).toInt() + 1) - px0
        val ph = min(ch, (bottom - y0).toInt() + 1) - py0
        if (pw <= 0 || ph <= 0) return null
        val fresh = IntArray(pw * ph) { i ->
            val j = (py0 + i / pw) * cw + px0 + i % pw
            val a = (255 * smooth((r + soft - far[j]) / soft)).toInt()
            fun c(k: Int) = out[k * cw * ch + j].toInt() and 255
            (a shl 24) or (c(0) shl 16) or (c(1) shl 8) or c(2)
        }
        return Patch(Frame((x0 + px0) / w.toFloat(), (y0 + py0) / h.toFloat(), pw / w.toFloat(), ph / h.toFloat()), RgbImage(pw, ph, fresh))
    }

    /** Abstand jedes Punkts zum Strich; weiter weg als Strich und weicher Rand zusammen wird nicht gerechnet. */
    private fun distance(w: Int, h: Int, xs: List<Float>, ys: List<Float>, radius: Float, soft: Float): FloatArray {
        // Dicht liegende Fingerpunkte bringen nichts Neues
        val keep = mutableListOf(0)
        for (i in 1 until xs.size) if (i == xs.size - 1 || dist(xs[i], ys[i], xs[keep.last()], ys[keep.last()]) > max(4f, radius / 4)) keep += i
        val out = FloatArray(w * h) { Float.MAX_VALUE }
        for (k in keep.indices) {
            val a = keep[k]
            val b = keep.getOrElse(k + 1) { a }
            if (k > 0 && a == b) continue
            val dx = xs[b] - xs[a]
            val dy = ys[b] - ys[a]
            val len = max(dx * dx + dy * dy, 1e-6f)
            val near = radius + soft + 1
            val rows = max(0, (min(ys[a], ys[b]) - near).toInt())..min(h - 1, (max(ys[a], ys[b]) + near).toInt())
            val cols = max(0, (min(xs[a], xs[b]) - near).toInt())..min(w - 1, (max(xs[a], xs[b]) + near).toInt())
            for (y in rows) for (x in cols) {
                val t = (((x - xs[a]) * dx + (y - ys[a]) * dy) / len).coerceIn(0f, 1f)
                val ex = x - xs[a] - t * dx
                val ey = y - ys[a] - t * dy
                val d = ex * ex + ey * ey
                if (d < out[y * w + x]) out[y * w + x] = d
            }
        }
        for (i in out.indices) out[i] = sqrt(out[i])
        return out
    }

    private fun dist(ax: Float, ay: Float, bx: Float, by: Float) = sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by))

    override fun close() = net.close()

    companion object {
        private const val MIN_SIDE = 512

        /** Mehr als dieser Teil des Fotos lässt sich nicht glaubwürdig neu malen. */
        const val MOST = 0.35f
    }
}
