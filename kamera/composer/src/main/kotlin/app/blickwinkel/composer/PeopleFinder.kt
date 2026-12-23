package app.blickwinkel.composer

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.exp

/**
 * Findet Leute im Hintergrund, auch wenn sie im Foto nur ein paar Striche hoch sind. Netz: D-FINE-S (Apache 2.0).
 * Schaut 14-mal hin, das dauert. Für die laufende Suche in der Kamera war es nicht besser als YOLOX (siehe README).
 */
class PeopleFinder(files: ModelFiles, threads: Int = 4) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val net = OrtSession.SessionOptions().use { o ->
        o.setIntraOpNumThreads(threads)
        env.createSession(files.read("people.onnx"), o)
    }

    private class Find(val person: Boolean, val score: Float, val box: Frame)

    /** Wer nur zufällig mit auf dem Foto ist, siehe [Bystanders]. */
    fun bystanders(img: RgbImage): List<Frame> {
        val all = look(img, Frame.FULL, WHOLE).toMutableList()
        for ((side, steps) in listOf(0.57f to 1, 0.38f to 2)) for (ty in 0..steps) for (tx in 0..steps) {
            all += look(img, Frame(tx * (1 - side) / steps, ty * (1 - side) / steps, side, side), PART)
        }
        val kept = mutableListOf<Find>()
        all.sortedByDescending { it.score }.forEach { d ->
            // Auch der unsichere große Kasten um einen sicheren kleinen herum ist nur derselbe Fund noch einmal
            if (kept.none { it.person == d.person && (it.box.overlap(d.box) > 0.45f || (d.score < 0.75f * it.score && d.box.area > 2 * it.box.area && d.box.nested(it.box) > 0.9f)) }) kept += d
        }
        return Bystanders.of(kept.filter { it.person }.map { it.box }, kept.filter { !it.person }.map { it.box })
    }

    private fun look(img: RgbImage, tile: Frame, sure: Float): List<Find> {
        val small = img.resample(tile, SIZE, SIZE)
        val n = SIZE * SIZE
        val data = FloatArray(3 * n) { i -> (small.pixels[i % n] shr (16 - 8 * (i / n)) and 255) / 255f }
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())).use { input ->
            net.run(mapOf(net.inputNames.first() to input), setOf("logits", "pred_boxes")).use { res ->
                // Je Fund 80 Klassen (vor der Sigmoid-Kurve) und ein Kasten: Mitte, Breite, Höhe
                val classes = (res["logits"].get() as OnnxTensor).floatBuffer
                val boxes = (res["pred_boxes"].get() as OnnxTensor).floatBuffer
                (0 until classes.remaining() / CLASSES).mapNotNull { q ->
                    var best = 0
                    for (c in 1 until CLASSES) if (classes[q * CLASSES + c] > classes[q * CLASSES + best]) best = c
                    val score = 1 / (1 + exp(-classes[q * CLASSES + best]))
                    if (score < sure || (best != 0 && best !in MOUNTS)) return@mapNotNull null
                    val (cx, cy, w, h) = (0..3).map { boxes[4 * q + it] }
                    val l = (cx - w / 2).coerceIn(0f, 1f)
                    val t = (cy - h / 2).coerceIn(0f, 1f)
                    val r = (cx + w / 2).coerceIn(0f, 1f)
                    val b = (cy + h / 2).coerceIn(0f, 1f)
                    // An einer Kante im Bildinneren Abgeschnittenes sieht ein Nachbar ganz
                    val cut = (l < 0.01f && tile.left > 0.001f) || (r > 0.99f && tile.right < 0.999f) || (t < 0.01f && tile.top > 0.001f) || (b > 0.99f && tile.bottom < 0.999f)
                    if (cut || r <= l || b <= t) null else Find(best == 0, score, Frame(tile.left + l * tile.width, tile.top + t * tile.height, (r - l) * tile.width, (b - t) * tile.height))
                }
            }
        }
    }

    override fun close() = net.close()

    private companion object {
        const val SIZE = 640
        const val CLASSES = 80
        const val WHOLE = 0.45f
        const val PART = 0.55f

        /** Fahrzeuge, Boote und Tiere: Wer darauf sitzt, gehört dazu. */
        val MOUNTS = (1..8) + (14..23)
    }
}
