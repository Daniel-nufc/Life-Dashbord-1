package app.blickwinkel.composer

import kotlin.math.pow

/**
 * Farb-Looks: Tonwertkurve je Farbkanal plus Sättigung.
 * [shadows]/[lights] färben dunkle bzw. helle Bereiche (Rot, Grün, Blau; 0 = neutral).
 */
enum class Look(
    val title: String,
    private val brightness: Float = 0f,
    private val contrast: Float = 0f,
    private val saturation: Float = 1f,
    private val fade: Float = 0f,
    private val shadows: FloatArray = floatArrayOf(0f, 0f, 0f),
    private val lights: FloatArray = floatArrayOf(0f, 0f, 0f),
) {
    ORIGINAL("Original"),
    AUTO("Auto", saturation = 1.18f),
    GOLD("Gold", 0.10f, 0.18f, 1.12f, 0.02f, floatArrayOf(0.02f, 0f, -0.01f), floatArrayOf(0.07f, 0.02f, -0.08f)),
    KINO("Kino", 0.02f, 0.28f, 1.05f, 0.03f, floatArrayOf(-0.03f, 0.01f, 0.05f), floatArrayOf(0.06f, 0.01f, -0.05f)),
    KLAR("Klar", 0.06f, 0.30f, 1.20f),
    FILM("Film", 0.07f, 0.08f, 0.88f, 0.07f, floatArrayOf(0.01f, 0.01f, 0.02f), floatArrayOf(0.04f, 0.02f, -0.03f)),
    KUEHL("Kühl", 0.04f, 0.18f, 0.98f, 0.02f, floatArrayOf(-0.02f, 0f, 0.03f), floatArrayOf(-0.04f, 0f, 0.04f)),
    SW("S/W", 0.04f, 0.35f, 0f),
    ;

    private val tables: Array<IntArray> by lazy {
        Array(3) { c ->
            IntArray(256) { i ->
                var x = (i / 255f).pow(1f / (1f + brightness * 1.6f))
                val s = x * x * (3 - 2 * x)
                x += (s - x) * contrast * 1.6f
                x += shadows[c] * (1 - x) * (1 - x) + lights[c] * x * x
                x = fade + x * (1 - fade)
                (x * 255f + 0.5f).toInt().coerceIn(0, 255)
            }
        }
    }

    /** Verändert die Pixel (0xAARRGGBB) direkt im Feld. [tone] passt das Bild an sich selbst an (nur [AUTO]). */
    fun apply(px: IntArray, tone: IntArray? = null) {
        if (this == ORIGINAL) return
        val (tr, tg, tb) = if (this == AUTO && tone != null) arrayOf(tone, tone, tone) else tables
        for (i in px.indices) {
            val p = px[i]
            var r = p shr 16 and 255
            var g = p shr 8 and 255
            var b = p and 255
            val y = (r * 77 + g * 150 + b * 29) shr 8
            var sat = saturation
            if (sat > 1f) {
                // Dynamik statt Sättigung: blasse Farben stärker anheben, kräftige und Hauttöne schonen
                val hi = maxOf(r, g, b)
                val lo = minOf(r, g, b)
                val vivid = if (hi == 0) 0f else (hi - lo) / hi.toFloat()
                val skin = r > g && g > b && (r - g) * 2 > (g - b) / 2 && vivid in 0.15f..0.65f
                sat = 1f + (sat - 1f) * (1.6f - 1.4f * vivid) * (if (skin) 0.4f else 1f)
            }
            val k = (sat * 256).toInt()
            r = (y + ((r - y) * k shr 8)).coerceIn(0, 255)
            g = (y + ((g - y) * k shr 8)).coerceIn(0, 255)
            b = (y + ((b - y) * k shr 8)).coerceIn(0, 255)
            px[i] = (p and 0xFF000000.toInt()) or (tr[r] shl 16) or (tg[g] shl 8) or tb[b]
        }
    }

    companion object {
        /**
         * Tonwerte für [AUTO] aus einer Stichprobe des Bildes: Schwarz- und Weißpunkt setzen,
         * Schatten sanft öffnen. Bewusst vorsichtig, damit es echt aussieht.
         */
        fun autoTone(sample: IntArray): IntArray {
            val hist = IntArray(256)
            for (p in sample) hist[((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8]++
            fun level(share: Float): Int {
                var left = (sample.size * share).toInt()
                for (i in 0..255) {
                    left -= hist[i]
                    if (left < 0) return i
                }
                return 255
            }
            val black = level(0.005f).coerceAtMost(26) / 255f
            val white = level(0.995f).coerceAtLeast(205) / 255f
            val mid = ((level(0.5f) / 255f - black) / (white - black)).coerceIn(0.05f, 0.95f)
            val gamma = (kotlin.math.ln(0.45f) / kotlin.math.ln(mid)).coerceIn(0.78f, 1.08f)
            return IntArray(256) { i ->
                var x = ((i / 255f - black) / (white - black)).coerceIn(0f, 1f).pow(gamma)
                x += (x * x * (3 - 2 * x) - x) * 0.22f
                (x * 255f + 0.5f).toInt().coerceIn(0, 255)
            }
        }
    }
}
