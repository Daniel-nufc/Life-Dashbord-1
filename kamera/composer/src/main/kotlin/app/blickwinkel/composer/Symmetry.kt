package app.blickwinkel.composer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Findet die Spiegelachse eines Bildteils, etwa die Mitte eines Altars, einer Laterne oder eines Giebels. So etwas soll genau in der Mitte stehen:
 * Knapp daneben sieht es nach Versehen aus. Verglichen werden die Richtungen der Kanten links und rechts, darum stören Licht und Schatten kaum.
 */
internal class Symmetry(img: RgbImage) {
    /** Je Feld, wie stark Kanten in acht Richtungen laufen, auf die Umgebung bezogen. */
    private val cells = FloatArray(W * H * B)

    init {
        val w = W * 4
        val h = H * 4
        val small = img.resample(Frame.FULL, w, h).pixels
        val l = FloatArray(w * h) { small[it].let { p -> 0.299f * (p shr 16 and 255) + 0.587f * (p shr 8 and 255) + 0.114f * (p and 255) } }
        val raw = FloatArray(W * H * B)
        for (y in 0 until h) for (x in 0 until w) {
            val gx = if (x in 1 until w - 1) l[y * w + x + 1] - l[y * w + x - 1] else 0f
            val gy = if (y in 1 until h - 1) l[(y + 1) * w + x] - l[(y - 1) * w + x] else 0f
            val m = hypot(gx, gy)
            if (m == 0f) continue
            val a = ((atan2(gy, gx) / PI.toFloat() + 1f) % 1f) * B
            val i = a.toInt().coerceAtMost(B - 1)
            val at = (y / 4 * W + x / 4) * B
            raw[at + i] += m * (1 - (a - i))
            raw[at + (i + 1) % B] += m * (a - i)
        }
        // Etwas weich, damit es nicht auf den Millimeter ankommt
        val energy = FloatArray(W * H)
        for (y in 0 until H) for (x in 0 until W) {
            val at = (y * W + x) * B
            for (dy in -1..1) for (dx in -1..1) {
                val from = ((y + dy).coerceIn(0, H - 1) * W + (x + dx).coerceIn(0, W - 1)) * B
                val k = if (dx == 0 && dy == 0) 1f else 0.5f
                for (b in 0 until B) cells[at + b] += k * raw[from + b]
            }
            var e = 0f
            for (b in 0 until B) e += cells[at + b] * cells[at + b]
            energy[y * W + x] = sqrt(e)
        }
        val base = 0.5f * energy.average().toFloat() + 1e-6f
        for (i in energy.indices) for (b in 0 until B) cells[i * B + b] /= energy[i] + base
    }

    /** Wo in [f] die Spiegelachse steht (Anteil der Bildbreite), oder null, wenn dort nichts klar symmetrisch ist. */
    fun axis(f: Frame): Float? {
        val half = f.width * W / 2
        val middle = f.centerX * W
        val rows = Math.round(f.top * H).coerceAtLeast(0) until Math.round(f.bottom * H).coerceAtMost(H)
        val at = mutableListOf<Float>()
        val like = mutableListOf<Float>()
        for (twice in (2 * (middle - 0.3f * half)).toInt()..(2 * (middle + 0.3f * half)).toInt()) {
            val from = max(max(0, (twice / 2f - half).toInt()), twice - W)
            val until = min(ceil(twice / 2f).toInt(), W)
            if (until - from < 0.7f * half) continue
            var both = 0.0
            var left = 1e-9
            var right = 1e-9
            for (y in rows) for (x in from until until) {
                val a = (y * W + x) * B
                val c = (y * W + twice - 1 - x) * B
                for (b in 0 until B) {
                    val p = cells[a + b]
                    val q = cells[c + (B - b) % B]
                    both += p * q
                    left += p * p
                    right += q * q
                }
            }
            at += twice / 2f / W
            like += (both / sqrt(left * right)).toFloat()
        }
        if (like.size < 5) return null
        val best = like.indices.maxBy { like[it] }
        // Gleichmäßiges wie Wiese oder Backstein ähnelt sich überall: Die Achse muss herausstechen
        return at[best].takeIf { like[best] >= ALIKE && like[best] - like.sorted()[like.size / 2] >= CLEAR }
    }

    /** [f] so verschoben, dass eine klare Spiegelachse genau in der Mitte steht, am Bildrand dafür etwas enger. Null, wenn es nichts zu tun gibt oder zu viel wegfiele. */
    fun centered(f: Frame, format: Format): Frame? {
        val x = axis(format.crop(f)) ?: return null
        if (abs(x - f.centerX) < OFF * f.width) return null
        val size = min(f.width, 2 * min(x, 1 - x))
        if (size < KEEP * f.width) return null
        return Frame((x - size / 2).coerceIn(0f, 1 - size), (f.top + (f.height - size) / 2).coerceIn(0f, 1 - size), size, size)
    }

    /** Wie [centered], aber genauso groß; null auch, wenn der Rahmen dafür aus dem Bild müsste. */
    fun moved(f: Frame): Frame? {
        val x = axis(f) ?: return null
        val left = x - f.width / 2
        return if (abs(x - f.centerX) < OFF * f.width || left < 0f || left + f.width > 1f) null else f.copy(left = left)
    }

    private companion object {
        const val W = 48
        const val H = 64
        const val B = 8
        /** So ähnlich müssen sich beide Hälften sein und so viel ähnlicher als bei anderen Achsen; an 450 Fotos eingestellt. */
        const val ALIKE = 0.8f
        const val CLEAR = 0.1f
        const val OFF = 0.025f
        const val KEEP = 0.82f
    }
}
