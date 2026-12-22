package app.blickwinkel.composer

import kotlin.math.max
import kotlin.math.min

/** Helligkeit eines Kamerabilds: Anteil rein weißer Stellen und mittlere Helligkeit (0..1). */
data class LightLevel(val blown: Float, val mid: Float) {
    companion object {
        /** [count] Bildpunkte, [pixel] liefert 0xRRGGBB. */
        inline fun measure(count: Int, pixel: (Int) -> Int): LightLevel {
            val steps = IntArray(256)
            var white = 0
            for (i in 0 until count) {
                val p = pixel(i)
                val r = p shr 16 and 255
                val g = p shr 8 and 255
                val b = p and 255
                if (r >= 245 && g >= 245 && b >= 245) white++
                steps[(r * 30 + g * 59 + b * 11) / 100]++
            }
            var sum = 0
            var mid = 0
            while (mid < 255 && sum + steps[mid] < (count + 1) / 2) sum += steps[mid++]
            return LightLevel(white / max(count, 1).toFloat(), mid / 255f)
        }
    }
}

/**
 * Passt laufend auf, dass nichts ausbrennt. Weiße Stellen sind für immer verloren,
 * dunkle holt der Filter zurück – darum im Zweifel dunkler.
 */
class LightGuard {
    /** Belichtungskorrektur in Blendenstufen. */
    var ev = 0f
        private set
    private var base = 0f
    private var allowed = BLOWN
    private var changedAt = 0L

    /** Neues Ziel mit empfohlener Korrektur. [byHand]: Hat jemand selbst auf eine Stelle getippt, darf der Rest heller werden. */
    fun aim(ev: Float, nowMs: Long, byHand: Boolean = false) {
        base = ev
        this.ev = ev
        allowed = if (byHand) BLOWN_BY_HAND else BLOWN
        changedAt = nowMs
    }

    fun isFarTooBright(l: LightLevel) = l.blown > max(HEAVY, allowed)

    /** Neues Bild gemessen; liefert die Korrektur, die jetzt gelten soll. */
    fun update(l: LightLevel, nowMs: Long): Float {
        // Die Kamera braucht einen Moment, bis eine Änderung im Bild ankommt
        if (nowMs - changedAt < SETTLE_MS) return ev
        val next = when {
            isFarTooBright(l) -> ev - 0.7f
            l.blown > allowed && l.mid > DARK -> ev - 0.3f
            l.blown < allowed * 0.15f && ev < base -> min(base, ev + 0.2f)
            else -> ev
        }.coerceIn(min(base, MIN_EV), max(base, 0f))
        if (next != ev) changedAt = nowMs
        ev = next
        return ev
    }

    companion object {
        const val BLOWN = 0.04f
        const val BLOWN_BY_HAND = 0.25f
        const val HEAVY = 0.2f
        const val DARK = 0.2f
        const val MIN_EV = -2f
        const val SETTLE_MS = 400L
    }
}
