package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

/**
 * Wie das Handy beim Auslösen gehalten wurde.
 * [roll]: seitlich gekippt (Grad), [pitch]: Blick nach oben (+) oder unten (-),
 * [tanX]/[tanY]: Tangens des halben Bildwinkels des fertigen Fotos,
 * [room]: So viel vom Foto (Kantenlänge) war beim Abdrücken im Sucher zu sehen. Der Rest drumherum ist Reserve fürs Geraderücken.
 * null = ein Foto aus der Zeit vor 4.6 oder aus der Galerie.
 */
data class Tilt(val roll: Float, val pitch: Float, val tanX: Float, val tanY: Float, val room: Float? = null) {
    fun encode() = "$roll;$pitch;$tanX;$tanY" + (room?.let { ";$it" } ?: "")

    /**
     * Was davon ausgeglichen werden soll. [straight]: der Horizont. [upright]: stürzende Linien, in Grad; das kostet so viel
     * Rand, dass es nur auf Wunsch passiert. null: Neigung wie gehalten, so war es bei Fotos aus der Zeit vor 3.6.
     * [by]: von Hand noch so viel Grad im Uhrzeigersinn dazu.
     */
    fun wanted(straight: Boolean, upright: Float?, by: Float = 0f): Tilt = when {
        upright == null -> if (straight) this else copy(roll = 0f, pitch = 0f)
        else -> copy(roll = if (straight && abs(roll) <= Leveling.MAX_ROLL) roll else 0f, pitch = upright)
    }.let { if (by == 0f) it else it.copy(roll = ((if (abs(it.roll) <= Leveling.MAX_ROLL) it.roll else 0f) - by).coerceIn(-Leveling.MAX_ROLL, Leveling.MAX_ROLL)) }

    /** Um wie viel Grad man aufrichten müsste, damit Hauswände senkrecht stehen; null, wenn es sich nicht lohnt oder der Blick zu steil ist. */
    val lean: Float? get() = if (abs(pitch) !in 2f..35f) null else pitch.coerceIn(-Leveling.MAX_PITCH, Leveling.MAX_PITCH)

    /** So viel Rand kostet es, dieses Foto ganz gerade zu stellen (1 = keinen). Um so viel weiter fotografiert, bleibt genau das übrig, was im Sucher war. */
    val cost: Float get() = Leveling.cost(wanted(straight = true, upright = lean ?: 0f))

    /** Wie [lean], aber nur so weit, wie die Reserve reicht und oben nichts verloren geht: Aufrichten auf Kosten von Turmspitzen und Füßen gefiel im Blindvergleich deutlich schlechter. 0 = lieber lassen. */
    val free: Float get() {
        var by = lean ?: return 0f
        while (abs(by) >= Leveling.LEAST) {
            if (Leveling.cost(wanted(straight = true, upright = by)) >= (room ?: 1f) * Leveling.KEEP) return by
            by *= 0.92f
        }
        return 0f
    }

    companion object {
        fun decode(s: String?): Tilt? {
            val v = s?.split(';')?.mapNotNull { it.toFloatOrNull() } ?: return null
            return if (v.size == 4 || v.size == 5) Tilt(v[0], v[1], v[2], v[3], v.getOrNull(4)?.takeIf { it in 0.3f..1f }) else null
        }

        /** Ein Foto, von dem man nichts weiß: gerade gehalten, mit einer normalen Handykamera. */
        fun unknown(width: Int, height: Int): Tilt {
            val short = Upright.PHONE * minOf(width, height) / maxOf(width, height)
            return Tilt(0f, 0f, if (width > height) Upright.PHONE else short, if (width > height) short else Upright.PHONE)
        }

        /** Vierteldrehungen gegen den Uhrzeigersinn, in denen das Handy gehalten wird: 0, 1, 2 oder 3; 0 wenn es flach liegt. */
        fun quarterTurns(r: FloatArray): Int {
            if (hypot(r[6], r[7]) < 0.5f) return 0
            return Math.floorMod(Math.round(Math.toDegrees(atan2(r[6].toDouble(), r[7].toDouble())) / 90).toInt(), 4)
        }

        /** [r]: Lage (Gerät → Welt), [turns]: wie das Foto gegenüber dem Handy gedreht gespeichert wird. */
        fun of(r: FloatArray, lens: Lens, zoom: Float, turns: Int = 0): Tilt? {
            // Richtung „oben“ aus Sicht des Fotos
            val (x, y) = when (turns) {
                1 -> -r[7] to r[6]
                2 -> -r[6] to -r[7]
                3 -> r[7] to -r[6]
                else -> r[6] to r[7]
            }
            if (hypot(x, y) < 0.5f) return null // flach nach unten oder oben: Es gibt kein „gerade“
            val roll = Math.toDegrees(atan2(x, y).toDouble()).toFloat()
            val pitch = Math.toDegrees(asin((-r[8]).coerceIn(-1f, 1f)).toDouble()).toFloat()
            val side = turns % 2 == 1
            val tx = lens.tanX / zoom
            val ty = lens.tanY / zoom
            return Tilt(roll, pitch, if (side) ty else tx, if (side) tx else ty)
        }
    }
}

/**
 * Stellt ein Foto gerade: Horizont waagerecht, Hauswände und Laternen senkrecht.
 * [corners]: die vier Ecken des geraden Bildes im Originalfoto (oben links, oben rechts, unten rechts, unten links; 0..1),
 * [scale]: wie viel von der Kantenlänge übrig bleibt.
 */
class Leveling(val corners: FloatArray, val scale: Float) {
    /** Welche Stelle im Originalfoto liegt an dieser Stelle des geraden Bildes? Alles 0..1. */
    fun source(u: Float, v: Float): Pair<Float, Float> {
        val (x0, y0, x1, y1) = corners
        val (x2, y2, x3, y3) = corners.drop(4)
        val dx1 = x1 - x2
        val dx2 = x3 - x2
        val dy1 = y1 - y2
        val dy2 = y3 - y2
        val sx = x0 - x1 + x2 - x3
        val sy = y0 - y1 + y2 - y3
        val det = dx1 * dy2 - dx2 * dy1
        val g = (sx * dy2 - dx2 * sy) / det
        val h = (dx1 * sy - sx * dy1) / det
        val w = g * u + h * v + 1
        return ((x1 - x0 + g * x1) * u + (x3 - x0 + h * x3) * v + x0) / w to ((y1 - y0 + g * y1) * u + (y3 - y0 + h * y3) * v + y0) / w
    }

    companion object {
        const val MAX_ROLL = 25f
        const val MAX_PITCH = 14f
        private const val MIN_SCALE = 0.74f
        private val SHARES = floatArrayOf(1f, 0.75f, 0.5f, 0.25f, 0f)
        /** So viel darf das Aufrichten vom Sucherbild kosten: Mehr sieht man, und dann fehlen Turmspitzen und Füße. */
        internal const val KEEP = 0.985f
        /** Weniger Grad sieht niemand. */
        internal const val LEAST = 1.5f

        /** null, wenn nichts zu tun ist oder das Foto absichtlich stark gekippt wurde. */
        fun of(t: Tilt): Leveling? {
            // Absichtlich stark gekippt: Nur die Reserve kommt wieder weg
            if (abs(t.roll) > MAX_ROLL) return plain(t)
            // Steiler Blick nach oben: Linien nur teilweise aufrichten, sonst wirkt das Haus wie umgekippt
            var pitch = if (abs(t.pitch) <= MAX_PITCH) t.pitch else if (abs(t.pitch) < 35f) MAX_PITCH * (if (t.pitch > 0) 1 else -1) else 0f
            if (abs(t.roll) < 0.15f && abs(pitch) < 0.4f) return plain(t)
            while (true) {
                val l = fit(t, pitch)
                if (l.scale >= MIN_SCALE * (t.room ?: 1f) || abs(pitch) < 0.5f) return l
                pitch *= 0.8f
            }
        }

        internal fun cost(t: Tilt) = if (abs(t.roll) > MAX_ROLL) 1f else largest(t, t.pitch.coerceIn(-MAX_PITCH, MAX_PITCH), 1f, 1f).scale

        private fun plain(t: Tilt) = t.room?.takeIf { it < 0.995f }?.let { Leveling(corners(t.copy(roll = 0f), 0f, it, 0f), it) }

        private fun fit(t: Tilt, pitch: Float): Leveling {
            val room = t.room ?: return largest(t, pitch, 1f, 0f)
            // Am liebsten oben und unten genau so viel wie im Sucher. Reicht die Reserve dafür nicht, rückt das Fenster zur Mitte
            var best: Leveling? = null
            for (share in SHARES) {
                val l = largest(t, pitch, room, share)
                if (l.scale >= room * KEEP) return l
                if (best == null || l.scale > best.scale) best = l
            }
            return best!!
        }

        private fun largest(t: Tilt, pitch: Float, most: Float, share: Float): Leveling {
            var lo = 0.3f
            var hi = most
            if (corners(t, pitch, hi, share).all { it in 0f..1f }) lo = hi
            else repeat(18) {
                val mid = (lo + hi) / 2
                if (corners(t, pitch, mid, share).all { it in 0f..1f }) lo = mid else hi = mid
            }
            return Leveling(corners(t, pitch, lo, share), lo)
        }

        /** Wie weit das Fenster rücken muss, damit es oben und unten gleich viel (oder wenig) verliert: Aufgerichtet reicht derselbe Bildwinkel oben weniger weit. */
        private fun even(p: Float, half: Float): Float {
            var lo = 0f
            var hi = 1f
            val a = abs(p)
            repeat(16) {
                val c = (lo + hi) / 2
                if (atan(tan(a) + c + half) + atan(tan(a) + c - half) < 2 * a) lo = c else hi = c
            }
            return if (p < 0) -lo else lo
        }

        private fun corners(t: Tilt, pitch: Float, s: Float, share: Float): FloatArray {
            // Das gerade Bild sieht in dieselbe Richtung: Fenster um den Punkt, auf den die Kamera gezielt hat
            val p = Math.toRadians(pitch.toDouble()).toFloat()
            val centerY = tan(p) + if (share == 0f) 0f else share * even(p, s * t.tanY)
            val out = FloatArray(8)
            for (i in 0..3) {
                val x = (if (i == 0 || i == 3) -1 else 1) * s * t.tanX
                val y = (if (i < 2) 1 else -1) * s * t.tanY + centerY
                // Blickstrahl (x, y, -1) erst um die Neigung, dann um die Schieflage zurückdrehen
                val y1 = y * cos(p) - sin(p)
                val z1 = -(y * sin(p) + cos(p))
                val a = Math.toRadians(t.roll.toDouble()).toFloat()
                val x2 = x * cos(a) + y1 * sin(a)
                val y2 = -x * sin(a) + y1 * cos(a)
                out[2 * i] = (x2 / -z1 / t.tanX + 1) / 2
                out[2 * i + 1] = (1 - y2 / -z1 / t.tanY) / 2
            }
            return out
        }
    }
}

/** Muss man das Handy noch gerade halten? Große Schieflage kostet sonst zu viel Rand. */
fun needsStraightening(roll: Float) = !roll.isNaN() && abs(roll) in 5f..25f
