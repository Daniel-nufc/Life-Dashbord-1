package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Der Zoom folgt bei einem Porträt-Vorbild dem Gesicht, bis es so groß ist wie dort ([reach]). Hier steht nur, wann er losfährt und wann nicht;
 * die Kamera bedient die App. Alle Zeiten in Millisekunden.
 */
class FaceZoom {
    enum class Step {
        /** Alles ruhig, was gemessen wurde, gilt. */
        STILL,
        /** Der Zoom fährt gleich: Ein Rat zum Abstand wäre falsch. */
        SOON,
        /** Er fährt oder ist gerade erst angekommen: Das Bild zeigt vielleicht noch den alten Zoom. */
        MOVING,
    }

    /** Dorthin fährt der Zoom gerade; null = er steht. */
    var aim: Float? = null
        private set
    private var movedAt = 0L
    private var metAt = 0L
    private var wished: Float? = null
    private var limit = MOST

    /** Neues Vorbild oder „Auto“ angetippt. */
    fun begin(now: Long) {
        limit = MOST
        rest(now)
    }

    /** Pause, Foto, Kamera neu: Der Zoom bleibt stehen, und in der Zwischenzeit ist niemand verschwunden. */
    fun rest(now: Long) {
        aim = null
        wished = null
        metAt = now
    }

    /** Kann der Zoom ein zu kleines Gesicht noch größer machen? Sonst muss die Person selbst näher heran. */
    fun helps(zoom: Float, most: Float) = zoom < min(limit, most) * 0.97f

    /** Der nächste kleine Schritt, einmal je Bildschirmbild; null = er steht. */
    fun next(zoom: Float, now: Long): Float? {
        val to = aim ?: return null
        movedAt = now
        val z = zoom + (to - zoom) * 0.12f
        if (abs(z / to - 1) >= 0.01f) return z
        aim = null
        return to
    }

    /**
     * Neues Bild von [taken], mit [zoom] aufgenommen; [me] null = kein Gesicht darauf. [least], [most]: was die Kamera kann und soll.
     * [free]: Darf er losfahren? Beim Auslösen und kurz davor nicht.
     */
    fun see(want: Portrait, me: Portrait?, zoom: Float, taken: Long, least: Float, most: Float, free: Boolean = true): Step {
        if (aim != null || taken - movedAt < LENS) return Step.MOVING
        if (me != null) {
            metAt = taken
            // Zweimal hintereinander dasselbe, sonst fährt er einem Ausreißer nach
            val to = if (free) reach(want, me, zoom, least, min(limit, most)) else null
            val last = wished
            wished = to
            if (to == null) return Step.STILL
            if (last == null) return Step.SOON
            if (abs(last / to - 1) > 0.12f) return Step.STILL
            aim = to
        } else {
            wished = null
            // Aus dem Bild gerutscht: wieder alles zeigen, dann findet man sich
            if (!free || zoom <= least * 1.05f || taken - max(metAt, movedAt) < LOST) return Step.STILL
            // Seit er hier angekommen ist, war kein Gesicht mehr zu erkennen: Dann lag es am Zoom, und er fährt nicht noch einmal so weit
            if (metAt < movedAt) limit = min(limit, max(least, zoom * 0.8f))
            aim = least
        }
        wished = null
        return Step.MOVING
    }

    companion object {
        /** Bei dreifachem Zoom hat ein Selfie noch gut 1000 Punkte Breite, so viel wie Instagram zeigt. */
        const val MOST = 3f
        /** So lange nach einer Zoomfahrt zeigt das nächste Bild vielleicht noch den alten Zoom. */
        private const val LENS = 350L
        private const val LOST = 1500L
    }
}
