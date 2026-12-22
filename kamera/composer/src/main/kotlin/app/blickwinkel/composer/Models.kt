package app.blickwinkel.composer

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.exp

enum class SubjectKind { PERSON, ANIMAL, THING }

data class Detection(val kind: SubjectKind, val score: Float, val box: Frame)

/**
 * Die drei kleinen KI-Modelle. Alles läuft auf dem Gerät, nichts geht ins Internet.
 * - U²-Net-p: Wo schaut man zuerst hin?
 * - YOLOX-nano: Wo sind Menschen und Tiere?
 * - NIMA (MobileNet): Wie schön finden Menschen so ein Foto (1–10)?
 */
class Models(u2netp: ByteArray, yolox: ByteArray, nima: ByteArray) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }
    private val saliency = env.createSession(u2netp, options)
    private val detector = env.createSession(yolox, options)
    private val aesthetic = env.createSession(nima, options)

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
        val small = img.resample(Frame.FULL, n, n)
        val data = FloatArray(3 * n * n)
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        for (i in small.pixels.indices) for (c in 0..2) {
            val v = (small.pixels[i] shr (16 - 8 * c) and 255) / 255f
            data[c * n * n + i] = (v - mean[c]) / std[c]
        }
        return run(saliency, data, longArrayOf(1, 3, n.toLong(), n.toLong()))
    }

    fun detect(img: RgbImage): List<Detection> {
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
                val kind = when (best) {
                    0 -> SubjectKind.PERSON
                    in 14..23 -> SubjectKind.ANIMAL
                    in 1..8 -> SubjectKind.THING // Fahrrad, Auto, Boot …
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
                if (kind == SubjectKind.ANIMAL && score < 0.55f) continue // Felsen sind keine Bären
                if (r - l > 0.01f && b - t > 0.01f) found += Detection(kind, score, Frame(l, t, r - l, b - t))
            }
        }
        val kept = mutableListOf<Detection>()
        found.sortedByDescending { it.score }.forEach { d -> if (kept.none { it.box.overlap(d.box) > 0.45f }) kept += d }
        return kept
    }

    /** Gefallen-Note eines Ausschnitts, etwa 3 (langweilig) bis 7 (stark). */
    fun beauty(img: RgbImage, frame: Frame): Float {
        val n = 224
        val small = img.resample(frame, n, n)
        val data = FloatArray(3 * n * n)
        for (i in small.pixels.indices) for (c in 0..2) {
            data[i * 3 + c] = (small.pixels[i] shr (16 - 8 * c) and 255) / 127.5f - 1f
        }
        val out = run(aesthetic, data, longArrayOf(1, n.toLong(), n.toLong(), 3))
        var s = 0f
        for (i in 0..9) s += (i + 1) * out[i]
        return s
    }

    override fun close() {
        saliency.close()
        detector.close()
        aesthetic.close()
    }

    companion object {
        const val SALIENCY_SIZE = 320
    }
}
