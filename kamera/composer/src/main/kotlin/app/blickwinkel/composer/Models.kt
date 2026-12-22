package app.blickwinkel.composer

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.exp

/** Was ein Motiv ist. [weight]: wie sehr es sich im Alltag lohnt, genau darauf zu halten. */
enum class Motif(val weight: Float) {
    PERSON(1f), ANIMAL(1f), STATUE(1f), VEHICLE(0.85f), FOUNTAIN(0.85f), TOWER(0.85f), BOAT(0.85f), FLOWER(0.8f),
    BRIDGE(0.75f), FOOD(0.8f), OBJECT(0.65f), LIGHT(0.8f), BUILDING(0.6f), TREE(0.4f), SUN(0.75f),
    /** Ohne einzelnes Hauptmotiv: */
    SUNSET(0f), HORIZON(0f), DETAIL(0.6f),
}

data class Detection(val motif: Motif, val score: Float, val box: Frame)

/** Modelldateien als Bytes – Namen wie im Ordner assets. */
class ModelFiles(read: (String) -> ByteArray) {
    val saliency = read("u2netp.onnx")
    val detector = read("yolox.onnx")
    val segmenter = read("segment.onnx")
    val beauty = read("beauty.onnx")
    val beautyPositions = read("beauty_pos.bin")
}

/**
 * Die vier KI-Modelle. Alles läuft auf dem Gerät, nichts geht ins Internet.
 * - U²-Net-p: Wo schaut man zuerst hin?
 * - YOLOX-nano: Menschen, Tiere, Autos, Gegenstände
 * - PP-MobileSeg: Was ist was? (Baum, Haus, Himmel, Statue … 150 Klassen)
 * - Charm (DINOv2-small, AADB): Wie gut gestaltet ist ein Foto?
 */
class Models(files: ModelFiles) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }
    private val saliency = env.createSession(files.saliency, options)
    private val detector = env.createSession(files.detector, options)
    private val segmenter = env.createSession(files.segmenter, options)
    private val beauty = env.createSession(files.beauty, options)
    private val positions = FloatArray(files.beautyPositions.size / 4).also {
        ByteBuffer.wrap(files.beautyPositions).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it)
    }

    private fun run(session: OrtSession, data: FloatArray, shape: LongArray): FloatArray =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape).use { input ->
            session.run(mapOf(session.inputNames.first() to input), setOf(session.outputNames.first())).use { res ->
                val buf = (res[0] as OnnxTensor).floatBuffer
                FloatArray(buf.remaining()).also { buf.get(it) }
            }
        }

    /** Aufmerksamkeits-Karte 320×320 (0..1). */
    fun saliency(img: RgbImage): FloatArray {
        val n = SALIENCY_SIZE
        return run(saliency, planes(img.resample(Frame.FULL, n, n)), longArrayOf(1, 3, n.toLong(), n.toLong()))
    }

    /** Klasse je Feld (ADE20K, 0..149) in einem Raster von 128×128 über das ganze Bild. */
    fun segment(img: RgbImage): IntArray {
        val n = 512
        val out = run(segmenter, planes(img.resample(Frame.FULL, n, n)), longArrayOf(1, 3, n.toLong(), n.toLong()))
        return IntArray(out.size) { out[it].toInt() }
    }

    /** Farbebenen R, G, B mit der üblichen ImageNet-Normierung. */
    private fun planes(img: RgbImage): FloatArray {
        val size = img.pixels.size
        val data = FloatArray(3 * size)
        for (i in 0 until size) for (c in 0..2) data[c * size + i] = normal(img.pixels[i], c)
        return data
    }

    private fun normal(p: Int, c: Int) = ((p shr (16 - 8 * c) and 255) / 255f - MEAN[c]) / STD[c]

    /** Einmal das ganze Bild und dann neun Ausschnitte: so findet die App auch Kleines und Entferntes. */
    fun detect(img: RgbImage): List<Detection> {
        val found = detectOnce(img).toMutableList()
        for (ty in 0..2) for (tx in 0..2) {
            val tile = Frame(tx * 0.25f, ty * 0.25f, 0.5f, 0.5f)
            for (d in detectOnce(img.resample(tile, 624, 832))) {
                val b = d.box
                // An der Kachelkante Abgeschnittenes sieht eine Nachbarkachel besser
                val cut = (b.left < 0.01f && tx > 0) || (b.right > 0.99f && tx < 2) || (b.top < 0.01f && ty > 0) || (b.bottom > 0.99f && ty < 2)
                if (cut || d.score < 0.5f) continue
                found += d.copy(score = d.score * 0.95f, box = Frame(tile.left + b.left / 2, tile.top + b.top / 2, b.width / 2, b.height / 2))
            }
        }
        return distinct(found)
    }

    private fun distinct(all: List<Detection>): List<Detection> {
        val kept = mutableListOf<Detection>()
        all.sortedByDescending { it.score }.forEach { d -> if (kept.none { it.box.overlap(d.box) > 0.45f }) kept += d }
        return kept
    }

    private fun detectOnce(img: RgbImage): List<Detection> {
        val n = 416
        val scale = minOf(n.toFloat() / img.width, n.toFloat() / img.height)
        val w = (img.width * scale).toInt()
        val h = (img.height * scale).toInt()
        val small = img.resample(Frame.FULL, w, h)
        val data = FloatArray(3 * n * n) { 114f }
        for (y in 0 until h) for (x in 0 until w) {
            val p = small.pixels[y * w + x]
            for (c in 0..2) data[c * n * n + y * n + x] = (p shr (8 * c) and 255).toFloat() // BGR
        }
        val out = run(detector, data, longArrayOf(1, 3, n.toLong(), n.toLong()))
        val found = mutableListOf<Detection>()
        var row = 0
        for (stride in intArrayOf(8, 16, 32)) {
            val cells = n / stride
            for (gy in 0 until cells) for (gx in 0 until cells) {
                val o = row++ * 85
                val obj = out[o + 4]
                if (obj < 0.2f) continue
                var best = 0
                for (c in 1 until 80) if (out[o + 5 + c] > out[o + 5 + best]) best = c
                val score = obj * out[o + 5 + best]
                if (score < 0.35f) continue
                val motif = when (best) {
                    0 -> Motif.PERSON
                    in 14..23 -> if (score < 0.55f) continue else Motif.ANIMAL // Felsen sind keine Bären
                    1, 2, 3, 5, 6, 7 -> Motif.VEHICLE
                    8 -> Motif.BOAT
                    in 46..55 -> Motif.FOOD
                    10, 13, 24, 25, 32, in 36..38, 39, 40, 41, 56, 58, 73, 74, 75, 77 -> Motif.OBJECT
                    else -> continue
                }
                val cx = (out[o] + gx) * stride
                val cy = (out[o + 1] + gy) * stride
                val bw = exp(out[o + 2]) * stride
                val bh = exp(out[o + 3]) * stride
                val l = ((cx - bw / 2) / w).coerceIn(0f, 1f)
                val t = ((cy - bh / 2) / h).coerceIn(0f, 1f)
                val r = ((cx + bw / 2) / w).coerceIn(0f, 1f)
                val b = ((cy + bh / 2) / h).coerceIn(0f, 1f)
                if (r - l > 0.01f && b - t > 0.01f) found += Detection(motif, score, Frame(l, t, r - l, b - t))
            }
        }
        return distinct(found)
    }

    /** Note für die Gestaltung eines Ausschnitts, etwa 0,3 (schwach) bis 0,9 (stark). */
    fun beauty(img: RgbImage, frame: Frame): Float {
        val p = PATCH
        val small = img.resample(frame, GRID_W * p, GRID_H * p)
        val tokens = 1 + GRID_W * GRID_H
        // Das Bild in Kacheln zerlegt; Kachel 0 ist ein leerer Platzhalter
        val data = FloatArray(tokens * 3 * p * p)
        for (i in small.pixels.indices) {
            val x = i % small.width
            val y = i / small.width
            val token = 1 + (y / p) * GRID_W + x / p
            val inTile = (y % p) * p + x % p
            for (c in 0..2) data[(token * 3 + c) * p * p + inTile] = normal(small.pixels[i], c)
        }
        val n = tokens.toLong()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, n, 3, p.toLong(), p.toLong())).use { patches ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(positions), longArrayOf(1, n, positions.size / n)).use { pos ->
                OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(tokens)), longArrayOf(1, n)).use { scale ->
                    beauty.run(mapOf("patches" to patches, "pos_embed" to pos, "scale_ids" to scale), setOf("score")).use { r ->
                        return (r[0] as OnnxTensor).floatBuffer.get(0)
                    }
                }
            }
        }
    }

    override fun close() {
        saliency.close()
        detector.close()
        segmenter.close()
        beauty.close()
    }

    companion object {
        const val SALIENCY_SIZE = 320
        const val SEGMENT_SIZE = 128
        private const val PATCH = 14
        private const val GRID_W = 18
        private const val GRID_H = 24
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}
