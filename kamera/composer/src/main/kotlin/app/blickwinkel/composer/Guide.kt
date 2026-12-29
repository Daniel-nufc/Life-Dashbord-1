package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Öffnungswinkel der Kamera bei 1x (Hochformat): Tangens des halben Winkels, quer und hoch. */
data class Lens(val tanX: Float, val tanY: Float) {
    companion object {
        /** 24 mm Kleinbild im Format 3:4 – Hauptkamera des Galaxy S25. */
        val DEFAULT = Lens(0.541f, 0.721f)
    }
}

enum class Phase { IDLE, STEADY, SEARCHING, GUIDING, ZOOMING, READY }

enum class Hint { POINT, HOLD_STILL, SEARCHING, WIDER, LEFT, RIGHT, UP, DOWN, ALMOST, ZOOMING, STRAIGHTEN, LOOK_AROUND, TAKEN, READY }

/** Was gerade gezeichnet wird. Positionen in halben Bildschirmen: 0 = Mitte, -1/1 = Rand (y nach unten). */
data class GuideView(
    val phase: Phase,
    val hint: Hint,
    val zoom: Float,
    val x: Float = 0f,
    val y: Float = 0f,
    /** Größe des Rahmens, 1 = füllt das Bild. */
    val size: Float = 1f,
    /** 0..1: Einblenden des Rahmens. */
    val appear: Float = 0f,
    /** Schieflage; NaN, wenn das Handy flach nach unten oder oben zeigt. */
    val rollDegrees: Float = 0f,
)

/**
 * Der Rahmen, auf den beim Abdrücken noch gezielt wurde, als Zuschnitt des geraden Fotos. [f]: wo er im Foto liegt, wie es aus der Kamera kommt,
 * das Handy hochkant gehalten; [turns]: so ist das Foto gedreht gespeichert. [lie]: was beim Geradestellen ausgeglichen wird.
 * null = er ragt über das Foto hinaus, ist zu klein für ein scharfes Bild oder zeigt ohnehin fast alles.
 */
fun sightedCrop(f: Frame, turns: Int, lie: Tilt, format: Format): Fresh.Crop? {
    if (f.width * format.keepWidth < LEAST_SIGHT) return null
    val x = f.centerX - 0.5f
    val y = f.centerY - 0.5f
    val (cx, cy) = when (turns) { 1 -> y to -x; 2 -> -x to -y; 3 -> -y to x; else -> x to y }.let { (a, b) -> a + 0.5f to b + 0.5f }
    if (cx !in 0f..1f || cy !in 0f..1f) return null
    val w = if (turns % 2 == 1) 4 else 3
    val h = 7 - w
    // Geradestellen dreht, verschiebt und vergrößert: Stelle und Größe suchen, die im Originalfoto genau auf dem Rahmen landen
    var u = cx
    var v = cy
    var s = f.width
    Leveling.of(lie)?.let { l ->
        repeat(30) {
            val (px, py) = l.source(u, v)
            u += cx - px
            v += cy - py
            val a = l.source(u - s / 2, v)
            val b = l.source(u + s / 2, v)
            s *= f.width / hypot(b.first - a.first, (b.second - a.second) * h / w)
        }
    }
    if (!(s < MOST_SIGHT)) return null
    val cut = format.cut(w, h, 0f, 0f, 1 / s)
    // Nur ganz wenig darf überstehen, das rückt der Zuschnitt zur Seite. Leer kann er nie sein: Er bleibt immer im geraden Foto
    fun lies(center: Float, size: Float) = ((2 * center - 1) / (1 - size)).takeIf { (abs(it) - 1) * (1 - size) / 2 <= SPARE * size }?.coerceIn(-1f, 1f)
    val atX = lies(u, cut.width) ?: return null
    val atY = lies(v, cut.height) ?: return null
    return Fresh.Crop(atX, atY, 1 / s, format.cut(w, h, atX, atY, 1 / s))
}

/** Von 12 Megapixeln bleiben damit noch gut 1000 Punkte in der Breite, so viel zeigt Instagram. */
private const val LEAST_SIGHT = 0.35f
private const val MOST_SIGHT = 0.92f
private const val SPARE = 0.05f

/**
 * Merkt sich die Richtung des Ausschnitts im Raum und führt das Handy dorthin.
 *
 * Lage kommt als 3×3-Drehmatrix (Gerät → Welt, zeilenweise) vom Bewegungssensor.
 * Achsen des Geräts: x nach rechts, y nach oben, z aus dem Bildschirm heraus; die Kamera schaut nach -z.
 */
class Guide(var lens: Lens = Lens.DEFAULT) {
    var phase = Phase.IDLE
        private set

    /** Automatisch suchen, sobald das Handy ruhig gehalten wird. */
    var auto = true

    /** Zoom, mit dem gesucht wird (1x oder Weitwinkel). */
    var baseZoom = 1f
        private set
    var zoom = 1f
        private set
    var targetZoom = 1f
        private set

    private var world = floatArrayOf(0f, 0f, -1f)
    private var lastR: FloatArray? = null
    private var lastMs = 0L
    private var speed = 90f
    private var steadySince = -1L
    private var phaseSince = 0L
    private var lockedAt = 0L
    private var nearSince = -1L
    private var lostSince = -1L
    private var awaySince = -1L
    private var zoomFrom = 1f
    private var zoomTo = 1f
    private var seen = false
    private var scoutFrom: FloatArray? = null
    private var scoutSince = 0L
    private var patient = false
    private var pause = SCOUT_MS
    private var sideways: Boolean? = null
    private var outSince = -1L
    private var almost = false
    private var wider = false

    /** Schon fotografiert: Richtung im Raum, halbe Bildbreite (Tangens), Motiv und Zeit. */
    private class Shot(val ray: FloatArray, val half: Float, val motif: Motif?, val at: Long)
    private val shots = ArrayDeque<Shot>()

    fun reset(nowMs: Long, zoomTo: Float = baseZoom) {
        baseZoom = zoomTo
        zoom = zoomTo
        scoutFrom = null
        wider = false
        go(Phase.IDLE, nowMs)
        steadySince = -1
    }

    /** Noch einmal suchen, jetzt mit dem Ultraweit. Die Linse braucht nach dem Umschalten einen Moment, darum erst wieder ruhig werden. */
    fun lookWider(nowMs: Long, wide: Float) {
        reset(nowMs, wide)
        wider = true
        go(Phase.STEADY, nowMs)
    }

    /** Knopf ✦: sofort suchen, sobald das Bild ruhig ist. */
    fun requestSearch(nowMs: Long) {
        reset(nowMs)
        go(Phase.STEADY, nowMs)
    }

    fun searchStarted(nowMs: Long) {
        scoutFrom = null
        go(Phase.SEARCHING, nowMs)
    }

    /** Hier gibt es nichts Starkes: weiterschwenken lassen und in einer neuen Richtung wieder suchen, in derselben erst nach [pause]. */
    fun lookAround(nowMs: Long, taken: Boolean = false, pause: Long = if (taken) PATIENT_MS else SCOUT_MS) {
        this.pause = pause
        go(Phase.IDLE, nowMs)
        patient = taken
        scoutFrom = lastR?.copyOf()
        scoutSince = nowMs
    }

    /** Dieses Foto ist im Kasten, die Suche soll dieselbe Stelle nicht gleich wieder zeigen. */
    fun remember(r: FloatArray, atZoom: Float, motif: Motif?, nowMs: Long) {
        shots += Shot(toWorld(r, ray(0f, 0f, atZoom)), lens.tanX / atZoom, motif, nowMs)
        if (shots.size > SHOTS) shots.removeFirst()
    }

    /** „Neu suchen“: Der gezeigte Ausschnitt gefiel nicht, jetzt etwas anderes. */
    fun reject(motif: Motif?, nowMs: Long) {
        shots += Shot(world.copyOf(), lens.tanX / targetZoom, motif, nowMs)
        if (shots.size > SHOTS) shots.removeFirst()
    }

    /** Auch das wurde schon gezeigt und weitergetippt. */
    fun reject(s: Suggestion, r: FloatArray, atZoom: Float, nowMs: Long) {
        shots += Shot(toWorld(r, ray(s.frame.centerX * 2 - 1, s.frame.centerY * 2 - 1, atZoom)), lens.tanX / atZoom * s.frame.width, s.motif, nowMs)
        if (shots.size > SHOTS) shots.removeFirst()
    }

    fun forget() = shots.clear()

    /** Zeigt [s] (im Bild bei Lage [r] und Zoom [atZoom]) etwas, das gerade erst fotografiert wurde, egal ob näher oder weiter? */
    fun taken(s: Suggestion, r: FloatArray, atZoom: Float, nowMs: Long): Boolean {
        val frame = s.frame
        shots.removeAll { nowMs - it.at > MEMORY_MS }
        val d = toWorld(r, ray(frame.centerX * 2 - 1, frame.centerY * 2 - 1, atZoom))
        val half = lens.tanX / atZoom * frame.width
        return shots.any { old ->
            val dot = (d[0] * old.ray[0] + d[1] * old.ray[1] + d[2] * old.ray[2]).coerceIn(-1f, 1f)
            val off = Math.tan(acos(dot.toDouble()).coerceAtMost(1.5)).toFloat()
            // Nur ein kleines anderes Motiv, das vorher in der weiten Ansicht unterging, ist ein neues Foto
            val hidden = !s.open && s.motif != old.motif && half < old.half / 2.2f
            off < 0.7f * max(half, old.half) && !hidden
        }
    }

    /** Derselbe Ausschnitt [frame] in einem anderen Bild; null, wenn er dort nicht ganz drauf ist. */
    fun carry(frame: Frame, r: FloatArray, atZoom: Float, toR: FloatArray, toZoom: Float): Frame? {
        val k = toZoom / atZoom
        return place(toWorld(r, ray(frame.centerX * 2 - 1, frame.centerY * 2 - 1, atZoom)), frame.width * k, frame.height * k, toR, toZoom)
            ?.takeIf { it.left >= 0 && it.top >= 0 && it.right <= 1 && it.bottom <= 1 }
    }

    /** Wo der gezeigte Rahmen in einem Bild bei Lage [r] und Zoom [atZoom] liegt, auch wenn er darüber hinausragt; null = hinter dem Handy. */
    fun sighted(r: FloatArray, atZoom: Float): Frame? = (atZoom / targetZoom).let { place(world, it, it, r, atZoom) }

    /** Ein Ausschnitt um die Richtung [w] in einem Bild bei Lage [r] und Zoom [atZoom]. */
    private fun place(w: FloatArray, width: Float, height: Float, r: FloatArray, atZoom: Float): Frame? {
        val d = FloatArray(3) { r[it] * w[0] + r[3 + it] * w[1] + r[6 + it] * w[2] }
        if (d[2] > -0.05f) return null
        val x = (-d[0] / d[2] * atZoom / lens.tanX + 1) / 2
        val y = (d[1] / d[2] * atZoom / lens.tanY + 1) / 2
        return Frame(x - width / 2, y - height / 2, width, height)
    }

    /** [frame] bezieht sich auf das Bild bei Lage [r] und Zoom [atZoom]. */
    fun lock(frame: Frame, r: FloatArray, atZoom: Float, maxZoom: Float, nowMs: Long) {
        world = toWorld(r, ray(frame.centerX * 2 - 1, frame.centerY * 2 - 1, atZoom))
        targetZoom = (atZoom * frame.zoom).coerceAtMost(maxZoom)
        baseZoom = atZoom
        lockedAt = nowMs
        seen = false
        sideways = null
        scoutFrom = null
        go(Phase.GUIDING, nowMs)
    }

    /** Am Ziel aus der Nähe etwas Besseres gesehen: dorthin weiterführen. Zum Suchen geht es später wieder an den alten Ausgangspunkt. */
    fun refine(frame: Frame, r: FloatArray, maxZoom: Float, nowMs: Long) {
        val base = baseZoom
        lock(frame, r, zoom, maxZoom, nowMs)
        baseZoom = base
    }

    /**
     * Rahmen von Hand anpassen: um [dx]/[dy] verschieben (halbe Bildbreiten bzw. -höhen)
     * und um [scale] vergrößern. Danach führt die App zum neuen Ziel.
     */
    fun adjust(dx: Float, dy: Float, scale: Float, maxZoom: Float) {
        val r = lastR ?: return
        if (phase != Phase.GUIDING && phase != Phase.READY) return
        val (x, y) = project(r)
        world = toWorld(r, ray((x + dx).coerceIn(-1f, 1f), (y + dy).coerceIn(-1f, 1f), zoom))
        targetZoom = (targetZoom / scale).coerceIn(baseZoom, max(baseZoom, maxZoom))
        nearSince = -1
        phase = Phase.GUIDING
    }

    /** Lange genug ruhig am Ziel, um dort noch einmal genauer hinzuschauen? Die Linse braucht nach dem Zoomen einen Moment. */
    fun settled(nowMs: Long) = phase == Phase.READY && nowMs - phaseSince > SETTLE_MS && steadySince >= 0

    /** Soll jetzt ein Bild ausgewertet werden? */
    fun wantsSearch(nowMs: Long): Boolean {
        val waiting = phase == Phase.STEADY || (phase == Phase.IDLE && auto)
        val from = scoutFrom
        val now = lastR
        if (from != null && now != null && angle(from, now) < SCOUT_DEGREES && nowMs - scoutSince < pause) return false
        return waiting && steadySince >= 0 && nowMs - steadySince > STEADY_MS
    }

    fun update(r: FloatArray, nowMs: Long): GuideView {
        trackMotion(r, nowMs)
        val upright = sqrt(r[6] * r[6] + r[7] * r[7]) > 0.5f
        val roll = if (upright) Math.toDegrees(atan2(r[6].toDouble(), r[7].toDouble())).toFloat() else Float.NaN

        if (phase == Phase.ZOOMING) {
            val duration = 450f + 420f * abs(ln(zoomTo / zoomFrom))
            val t = min(1f, (nowMs - phaseSince) / duration)
            val e = t * t * (3 - 2 * t)
            zoom = zoomFrom * exp(ln(zoomTo / zoomFrom) * e)
            if (t >= 1f) go(Phase.GUIDING, nowMs)
        }

        if (phase == Phase.IDLE || phase == Phase.STEADY || phase == Phase.SEARCHING) {
            val hint = when {
                wider && (phase == Phase.STEADY || phase == Phase.SEARCHING) -> Hint.WIDER
                phase == Phase.SEARCHING -> Hint.SEARCHING
                scoutFrom != null -> if (patient) Hint.TAKEN else Hint.LOOK_AROUND
                phase == Phase.STEADY || auto -> Hint.HOLD_STILL
                else -> Hint.POINT
            }
            return GuideView(phase, hint, zoom, rollDegrees = roll)
        }

        val (x, y) = project(r)
        val off = max(abs(x), abs(y))
        val atTarget = abs(zoom / targetZoom - 1f) < 0.01f
        when {
            phase == Phase.ZOOMING -> Unit
            !atTarget -> {
                // Je stärker der Zoom, desto genauer muss vorher gezielt werden
                val limit = (0.5f * zoom / targetZoom).coerceIn(0.06f, AIM)
                nearSince = if (off < limit) (if (nearSince < 0) nowMs else nearSince) else -1
                if (nearSince >= 0 && nowMs - nearSince > AIM_MS && nowMs - lockedAt > APPEAR_MS) startZoom(targetZoom, nowMs)
            }
            phase == Phase.READY -> {
                // Ein kurzes Zittern nimmt das Grün nicht gleich wieder weg, sonst flackert es bei starkem Zoom
                val out = off > LOSE || (needsStraightening(roll) && abs(roll) > 7f)
                outSince = if (out) (if (outSince < 0) nowMs else outSince) else -1
                if (off > 2 * LOSE || (out && nowMs - outSince > LOSE_MS)) go(Phase.GUIDING, nowMs)
            }
            off < 0.11f && !needsStraightening(roll) -> go(Phase.READY, nowMs)
        }
        // Motiv verloren: wieder rauszoomen, damit man es findet
        lostSince = if (atTarget && phase != Phase.ZOOMING && off > 1.7f) (if (lostSince < 0) nowMs else lostSince) else -1
        if (lostSince >= 0 && nowMs - lostSince > 500 && targetZoom > baseZoom * 1.05f) startZoom(baseZoom, nowMs)

        // Ganz woanders hingeschaut: Ziel vergessen und neu suchen
        if (off < 1.2f) seen = true
        // Ein fast bildfüllender Rahmen ist sofort „am Ziel“ und lässt sich nicht mehr herauszoomen, auch den kann man verlassen
        val away = (!atTarget || targetZoom <= baseZoom * 1.05f) && phase == Phase.GUIDING && off > 2.4f && seen
        awaySince = if (away) (if (awaySince < 0) nowMs else awaySince) else -1
        if (awaySince >= 0 && nowMs - awaySince > 1500) {
            awaySince = -1
            reset(nowMs)
            return GuideView(phase, if (auto) Hint.HOLD_STILL else Hint.POINT, zoom, rollDegrees = roll)
        }

        // Kurz vor dem Ziel würden die Richtungen mit jedem Zittern wechseln
        almost = off < if (almost) CLOSE * STICKY else CLOSE
        val hint = when {
            phase == Phase.READY -> Hint.READY
            phase == Phase.ZOOMING -> Hint.ZOOMING
            atTarget && off < 0.2f && needsStraightening(roll) -> Hint.STRAIGHTEN
            almost -> Hint.ALMOST
            sideways(abs(x) * lens.tanX, abs(y) * lens.tanY) -> if (x > 0) Hint.RIGHT else Hint.LEFT
            else -> if (y > 0) Hint.DOWN else Hint.UP
        }
        val a = min(1f, (nowMs - lockedAt) / APPEAR_MS.toFloat())
        return GuideView(phase, hint, zoom, x, y, zoom / targetZoom, 1 - (1 - a) * (1 - a) * (1 - a), roll)
    }

    /** Liegt das Ziel schräg, bleibt die Ansage bei einer Richtung, statt zwischen „links“ und „oben“ zu springen. */
    private fun sideways(dx: Float, dy: Float): Boolean {
        val lead = when (sideways) { null -> dx; true -> dx * STICKY; false -> dx / STICKY }
        return (lead > dy).also { sideways = it }
    }

    private fun startZoom(to: Float, nowMs: Long) {
        zoomFrom = zoom
        zoomTo = to
        nearSince = -1
        lostSince = -1
        go(Phase.ZOOMING, nowMs)
    }

    private fun go(p: Phase, nowMs: Long) {
        phase = p
        phaseSince = nowMs
        outSince = -1
    }

    private fun trackMotion(r: FloatArray, nowMs: Long) {
        val old = lastR
        val dt = nowMs - lastMs
        if (old != null && dt in 1..500) {
            val k = min(1f, dt / 120f)
            speed += (angle(old, r) / dt * 1000f - speed) * k
        }
        lastR = r.copyOf()
        lastMs = nowMs
        steadySince = if (speed < MAX_STEADY_SPEED) (if (steadySince < 0) nowMs else steadySince) else -1
    }

    private fun angle(a: FloatArray, b: FloatArray): Float {
        var trace = 0f
        for (i in 0..8) trace += a[i] * b[i]
        return Math.toDegrees(acos(((trace - 1) / 2).coerceIn(-1f, 1f)).toDouble()).toFloat()
    }

    private fun ray(x: Float, y: Float, zoom: Float): FloatArray {
        val v = floatArrayOf(x * lens.tanX / zoom, -y * lens.tanY / zoom, -1f)
        val n = sqrt(v[0] * v[0] + v[1] * v[1] + 1f)
        return floatArrayOf(v[0] / n, v[1] / n, v[2] / n)
    }

    private fun toWorld(r: FloatArray, v: FloatArray) =
        FloatArray(3) { r[3 * it] * v[0] + r[3 * it + 1] * v[1] + r[3 * it + 2] * v[2] }

    private fun project(r: FloatArray): Pair<Float, Float> {
        val d = FloatArray(3) { r[it] * world[0] + r[3 + it] * world[1] + r[6 + it] * world[2] }
        // Hinter dem Handy: Richtung behalten, Entfernung groß. Dort hilft nur Umdrehen, nicht Kippen
        if (d[2] > 0) {
            d[1] *= 0.1f
            if (abs(d[0]) < 0.3f) d[0] = if (d[0] < 0) -0.3f else 0.3f
        }
        val depth = max(-d[2], 0.05f)
        return (d[0] / depth * zoom / lens.tanX) to (-d[1] / depth * zoom / lens.tanY)
    }

    companion object {
        const val APPEAR_MS = 550L

        /** So viele Stellen gelten höchstens als erledigt. „Neu suchen“ legt gleich alle Vorschläge ab, das Fotografierte soll trotzdem bleiben. */
        const val SHOTS = 40
        const val STEADY_MS = 650L
        const val SETTLE_MS = 450L

        /** So viel weiter muss es in die andere Richtung sein, bis die Ansage wechselt. */
        const val STICKY = 1.4f

        /** So nah (in halben Bildschirmen) und so lange muss der Punkt am Ring sein, bis es heranzoomt. */
        const val AIM = 0.16f
        const val AIM_MS = 220

        /** Ab hier heißt es nur noch „fast“. */
        const val CLOSE = 0.25f

        /** So weit und so lange darf es am Ziel wackeln, bevor das Grün verschwindet. */
        const val LOSE = 0.2f
        const val LOSE_MS = 350
        const val MAX_STEADY_SPEED = 7f
        const val SCOUT_DEGREES = 18f
        const val SCOUT_MS = 4000L

        /** Alles hier ist schon fotografiert: so lange aufs Weiterdrehen warten. */
        const val PATIENT_MS = 20_000L

        /** So lange gilt ein Foto als schon gemacht. */
        const val MEMORY_MS = 120_000L
    }
}
