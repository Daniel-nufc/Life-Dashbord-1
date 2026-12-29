package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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

    /** Von Hand gilt nicht mehr: wieder so streng wie sonst. Was die Aufsicht selbst abgedunkelt hat, bleibt dunkel, bis es heller sein darf. */
    fun release(nowMs: Long) {
        ev = if (base < 0f) 0f else min(ev, 0f)
        base = 0f
        allowed = BLOWN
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
        // Von Hand zu hell gezogen: beim erreichbaren Wert bleiben, statt es alle paar Sekunden wieder zu versuchen
        if (next < ev && base > 0f && allowed == BLOWN_BY_HAND) base = max(next, 0f)
        ev = next
        return ev
    }

    companion object {
        /** Heller oder dunkler ziehen: von [from] aus um [steps] Blenden. Mehr als eine heller nie, sonst brennt der Himmel aus. Nahe null rastet es ein. */
        fun pull(from: Float, steps: Float): Float = (from + steps).coerceIn(MIN_EV, MAX_PULL).let { if (abs(it) < 0.1f) 0f else it }

        const val MAX_PULL = 1f
        const val BLOWN = 0.04f
        const val BLOWN_BY_HAND = 0.25f
        const val HEAVY = 0.2f
        const val DARK = 0.2f
        const val MIN_EV = -2f
        const val SETTLE_MS = 400L
    }
}

/**
 * ISO und Zeit (Nanosekunden) von Hand. Fehlt einer von beiden, gleicht er aus, was der andere verstellt, damit das Foto so hell bleibt wie mit der
 * Automatik ([autoIso], [autoTime]). Weiter als [isos] und [times] geht es nicht, dann wird es doch heller oder dunkler.
 */
fun balanced(iso: Int?, time: Long?, autoIso: Int, autoTime: Long, isos: ClosedFloatingPointRange<Float>?, times: ClosedFloatingPointRange<Float>?): Pair<Int, Long> {
    val light = autoTime.toDouble() * autoIso
    return when {
        iso != null && time != null -> iso to time
        iso != null -> iso to (light / max(iso, 1)).toFloat().let { if (times == null) it else it.coerceIn(times) }.toLong()
        time != null -> (light / max(time, 1L)).toFloat().let { if (isos == null) it else it.coerceIn(isos) }.roundToInt() to time
        else -> autoIso to autoTime
    }
}
