package app.blickwinkel.composer

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.hypot
import kotlin.math.pow

/** Die Farbfamilien für Reihen „Ton in Ton“. Bis zu welchem Farbton jede reicht, steht in [Shade.until]; Rosa läuft über die Null hinweg. */
enum class Shade(val title: String, internal val until: Float) {
    RED("Alles in Rot", 36f), GOLD("Orange und Gold", 98f), GREEN("Alles in Grün", 165f), TEAL("Türkis", 215f), BLUE("Alles in Blau", 292f), ROSE("Lila und Rosa", 360f)
}

/** Welche Farbe ein Foto beherrscht. [hue]: Farbton in Grad (OKLab), [strength]: wie farbig es ist, 0 = grau, [share]: wie viel von seiner Farbe zu diesem Ton gehört, [light]: Helligkeit, 0..1. */
data class Hue(val hue: Float, val strength: Float, val share: Float, val light: Float) {
    /** null = zu blass oder zu bunt gemischt. */
    val shade: Shade? get() = if (strength < 0.05f || share < 0.65f) null else if (hue < 8f) Shade.ROSE else Shade.entries.first { hue <= it.until }

    /** Einmal um den Farbkreis, von Rot über Gold, Grün und Blau bis Rosa, Farbloses am Ende von hell nach dunkel. */
    val order: Float get() = if (strength < 0.025f) 1000f + 100f * (1 - light) else (hue + 352f) % 360f

    companion object {
        fun of(img: RgbImage): Hue {
            val small = if (img.width * img.height > 4096) img.resample(Frame.FULL, 48, 64) else img
            var light = 0.0
            val bins = DoubleArray(36)
            val x = DoubleArray(36)
            val y = DoubleArray(36)
            var sum = 0.0
            for (p in small.pixels) {
                val (l, a, b) = lab(p)
                light += l
                val c = hypot(a, b)
                sum += c
                val i = (degrees(a, b) / 10).toInt().coerceIn(0, 35)
                bins[i] += c
                x[i] += a
                y[i] += b
            }
            val n = small.pixels.size
            // Der stärkste Bereich von 70 Grad
            fun around(i: Int, of: DoubleArray) = (-3..3).sumOf { of[(i + it + 36) % 36] }
            val top = bins.indices.maxBy { around(it, bins) }
            return Hue(degrees(around(top, x), around(top, y)).toFloat(), (sum / n).toFloat(), if (sum < 1e-6) 0f else (around(top, bins) / sum).toFloat(), (light / n).toFloat())
        }

        private fun degrees(a: Double, b: Double) = (atan2(b, a) * 180 / PI + 360) % 360

        private fun lab(p: Int): Triple<Double, Double, Double> {
            fun lin(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
            val r = lin(p shr 16 and 255)
            val g = lin(p shr 8 and 255)
            val b = lin(p and 255)
            val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
            val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
            val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
            return Triple(0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s, 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s, 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
        }
    }
}
