package app.blickwinkel.composer

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Licht aufs Gesicht. [from]: wie hell es im unbearbeiteten Foto ist (0..1), [lift]: wie viel heller es werden soll.
 *
 * Ein Filter richtet sich nach dem ganzen Bild: Vor heller Wand oder Himmel dreht er alles herunter, und das Gesicht gleich mit.
 * Mit „Auto“ bleibt es mindestens so hell wie aufgenommen (bis [BRIGHT], was schon hell ist, darf gebändigt werden), bei Gegenlicht wird es etwas heller;
 * andere Filter dürfen um [OWN_MOOD] darunter bleiben. Wie hell jemandes Haut ist, spielt keine Rolle: Es zählt nur,
 * wie viel heller es dahinter ist, und mehr als [MOST] kommt nie dazu.
 */
data class FaceLight(val from: Float, val lift: Float) {
    /** So hell soll es nach dem Filter mindestens sein. [auto]: „Auto“ ohne Farben eines anderen Fotos. */
    fun goal(auto: Boolean) = min(from + lift, BRIGHT) - if (auto) 0f else OWN_MOOD

    /** Wie viel heller als aufgenommen das Gesicht damit sicher wird. */
    fun gain(auto: Boolean, amount: Float) = (goal(auto) - from) * amount

    fun encode() = "$from,$lift"

    companion object {
        const val MOST = 0.16f
        private const val BRIGHT = 0.58f
        private const val OWN_MOOD = 0.04f

        /** Hier ist kein Gesicht, etwa in einem Ausschnitt daneben. Anders als null heißt das: nachgesehen. */
        val NONE = FaceLight(0f, 0f)

        fun decode(s: String?): FaceLight? = s?.split(',')?.mapNotNull { it.toFloatOrNull()?.takeIf(Float::isFinite) }?.takeIf { it.size == 2 }?.let { (f, l) -> FaceLight(f.coerceIn(0f, 1f), l.coerceIn(0f, MOST)) }

        /** [faces]: die größten Gesichter, das größte zuerst. [within]: nur dieser Teil des Fotos zählt. Null = niemand nah genug. */
        fun of(img: RgbImage, faces: List<Frame>, within: Frame = Frame.FULL): FaceLight? {
            val large = faces.filter { it.height > SMALL * within.height && it.centerX in within.left..within.right && it.centerY in within.top..within.bottom }.take(3).ifEmpty { return null }
            fun luma(x: Int, y: Int) = img.pixels[y * img.width + x].let { p -> (0.30f * (p shr 16 and 255) + 0.59f * (p shr 8 and 255) + 0.11f * (p and 255)) / 255f }
            val step = max(1, (max(img.width * within.width, img.height * within.height) / 240).toInt())
            val skin = ArrayList<Float>()
            val behind = ArrayList<Float>()
            for (y in 0 until img.height step step) for (x in 0 until img.width step step) {
                val u = (x + 0.5f) / img.width
                val v = (y + 0.5f) / img.height
                if (large.any { f -> square((u - f.centerX) / (0.36f * f.width)) + square((v - f.centerY) / (0.4f * f.height)) < 1 }) skin += luma(x, y)
                else if (u !in within.left..within.right || v !in within.top..within.bottom) continue
                // Haare und Körper sind kein Hintergrund
                else if (large.none { f -> if (v < f.bottom) u in f.left - 0.25f * f.width..f.right + 0.25f * f.width && v > f.top - 0.45f * f.height else u in f.centerX - 1.6f * f.width..f.centerX + 1.6f * f.width }) behind += luma(x, y)
            }
            if (skin.size < 12) return null
            val from = skin.apply { sort() }.let { it[it.size / 2] }
            val back = if (behind.size < 40) from else behind.apply { sort() }.let { it[it.size / 2] }
            // Fast schwarz ist ein Schattenriss, und der ist gewollt; Aufhellen brächte nur Rauschen
            val lift = (0.45f * (back - from - 0.15f)).coerceIn(0f, MOST) * ((from - 0.06f) / 0.08f).coerceIn(0f, 1f)
            // Gerundet, damit dasselbe Foto in zwei Größen gemessen dasselbe ergibt
            return FaceLight((from * 100).roundToInt() / 100f, (lift * 100).roundToInt() / 100f)
        }

        private const val SMALL = 0.07f
        private fun square(v: Float) = v * v
    }
}
