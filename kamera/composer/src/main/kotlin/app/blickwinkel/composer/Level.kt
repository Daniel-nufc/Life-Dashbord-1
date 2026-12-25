package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Wie das Handy beim Auslösen gehalten wurde.
 * [roll]: seitlich gekippt (Grad), [pitch]: Blick nach oben (+) oder unten (-),
 * [tanX]/[tanY]: Tangens des halben Bildwinkels des fertigen Fotos.
 */
data class Tilt(val roll: Float, val pitch: Float, val tanX: Float, val tanY: Float) {
    fun encode() = "$roll;$pitch;$tanX;$tanY"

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

    companion object {
        fun decode(s: String?): Tilt? {
            val v = s?.split(';')?.mapNotNull { it.toFloatOrNull() } ?: return null
            return if (v.size == 4) Tilt(v[0], v[1], v[2], v[3]) else null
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

        /** null, wenn nichts zu tun ist oder das Foto absichtlich stark gekippt wurde. */
        fun of(t: Tilt): Leveling? {
            if (abs(t.roll) > MAX_ROLL) return null
            // Steiler Blick nach oben: Linien nur teilweise aufrichten, sonst wirkt das Haus wie umgekippt
            var pitch = if (abs(t.pitch) <= MAX_PITCH) t.pitch else if (abs(t.pitch) < 35f) MAX_PITCH * (if (t.pitch > 0) 1 else -1) else 0f
            if (abs(t.roll) < 0.15f && abs(pitch) < 0.4f) return null
            while (true) {
                val l = fit(t, pitch)
                if (l.scale >= MIN_SCALE || abs(pitch) < 0.5f) return l
                pitch *= 0.8f
            }
        }

        private fun fit(t: Tilt, pitch: Float): Leveling {
            var lo = 0.3f
            var hi = 1f
            repeat(18) {
                val mid = (lo + hi) / 2
                if (corners(t, pitch, mid).all { it in 0f..1f }) lo = mid else hi = mid
            }
            return Leveling(corners(t, pitch, lo), lo)
        }

        private fun corners(t: Tilt, pitch: Float, s: Float): FloatArray {
            // Das gerade Bild sieht in dieselbe Richtung: Fenster um den Punkt, auf den die Kamera gezielt hat
            val p = Math.toRadians(pitch.toDouble()).toFloat()
            val centerY = sin(p) / cos(p)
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
