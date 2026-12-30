package app.blickwinkel.composer

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Wie ein Kopf im Bild gehalten wird. [x], [y]: Mitte des Gesichts, [size]: seine Höhe, alles in Anteilen des Bildes. Winkel in Grad, so wie es
 * im Bild aussieht: [roll] + = im Uhrzeigersinn geneigt, [yaw] + = schaut nach rechts, [pitch] + = Kinn hoch. [smile] 0..1, null = nicht zu erkennen.
 * [clear]: Die Winkel sind gemessen; sonst ist das Gesicht so weit weggedreht, dass nur die Richtung stimmt.
 */
data class Head(val x: Float, val y: Float, val size: Float, val roll: Float, val yaw: Float, val pitch: Float, val smile: Float?, val clear: Boolean = true) {
    fun mirrored() = copy(x = 1 - x, roll = -roll, yaw = -yaw)
}

/** Eine Hand aus 21 Punkten, x und y abwechselnd in Anteilen des Bildes: 0 Handgelenk, 8 Spitze des Zeigefingers, 9 Wurzel des Mittelfingers. */
class Hand(val points: FloatArray) {
    init {
        require(points.size == 42)
    }

    fun x(i: Int) = points[2 * i]
    fun y(i: Int) = points[2 * i + 1]
    /** Mitte des Handtellers. */
    internal val palmX get() = PALM.sumOf { x(it).toDouble() }.toFloat() / PALM.size
    internal val palmY get() = PALM.sumOf { y(it).toDouble() }.toFloat() / PALM.size
    /** Mitte der drei mittleren Fingerspitzen: Dort berührt eine Hand das Gesicht. */
    internal val tipX get() = (x(8) + x(12) + x(16)) / 3
    internal val tipY get() = (y(8) + y(12) + y(16)) / 3

    fun mirrored() = Hand(FloatArray(42) { if (it % 2 == 0) 1 - points[it] else points[it] })

    private companion object {
        val PALM = intArrayOf(0, 5, 9, 13, 17)
    }
}

/** Gesicht und Hände aus der Nähe: was bei einem Porträt zählt, wo vom Körper kaum etwas zu sehen ist. [ratio]: Breite durch Höhe des Bildes. */
class Portrait(val head: Head, val hands: List<Hand>, val ratio: Float = Format.CLASSIC.ratio) {
    fun mirrored() = Portrait(head.mirrored(), hands.map { it.mirrored() }, ratio)

    /** Nah genug, dass das Gesicht wichtiger ist als die Haltung? */
    val near get() = head.size >= NEAR

    /** Der Zuschnitt auf 3:4 um Kopf und Hände in einem Bild dieser Größe; null = auch darin wäre das Gesicht zu klein für ein Porträt. */
    fun close(width: Int, height: Int): Frame? = around()?.let { frameFor(width, height, it) }?.takeIf { head.size / it.height >= NEAR }

    /** Kopf mit Haaren, Schultern und Händen; null = dafür ist die Person zu weit weg. */
    internal fun around(): Frame? {
        if (head.size < NEAR / 2) return null
        val wide = 1.05f * head.size / ratio
        val l = min(head.x - wide, hands.minOfOrNull { h -> (0..20).minOf(h::x) } ?: 1f)
        val r = max(head.x + wide, hands.maxOfOrNull { h -> (0..20).maxOf(h::x) } ?: 0f)
        val t = min(head.y - 1.05f * head.size, hands.minOfOrNull { h -> (0..20).minOf(h::y) } ?: 1f)
        val b = max(head.y + 1.7f * head.size, hands.maxOfOrNull { h -> (0..20).maxOf(h::y) } ?: 0f)
        return Frame(l.coerceIn(0f, 1f), t.coerceIn(0f, 1f), r.coerceIn(0f, 1f) - l.coerceIn(0f, 1f), b.coerceIn(0f, 1f) - t.coerceIn(0f, 1f))
    }

    fun encode() = with(head) {
        listOf(x * 1000, y * 1000, size * 1000, roll, yaw, pitch, (smile ?: -1f) * 100, if (clear) 1f else 0f).joinToString(",") { "${Math.round(it)}" } + hands.joinToString("") { h -> ";" + h.points.joinToString(",") { "${Math.round(it * 1000)}" } }
    }

    companion object {
        const val NEAR = 0.2f

        fun decode(s: String?, ratio: Float = Format.CLASSIC.ratio): Portrait? {
            val all = s?.split(';')?.map { part -> part.split(',').map { it.trim().toFloatOrNull() ?: return null } } ?: return null
            val h = all.first().takeIf { it.size == 8 } ?: return null
            if (all.drop(1).any { it.size != 42 }) return null
            return Portrait(
                Head(h[0] / 1000, h[1] / 1000, h[2] / 1000, h[3], h[4], h[5], (h[6] / 100).takeIf { it >= 0 }, h[7] > 0),
                all.drop(1).map { v -> Hand(FloatArray(42) { v[it] / 1000 }) }, ratio,
            )
        }
    }
}

/**
 * Vergleicht ein Porträt mit dem Vorbild. Immer nur eine Ansage: erst Abstand und Platz, dann eine fehlende Hand, dann was am meisten abweicht.
 * Links und rechts aus Sicht der Person. [mirror]: Das Bild ist gespiegelt (Selfie-Kamera). [held]: Die Person hält das Handy selbst.
 * [glass]: Foto in den Spiegel. Das Handy gehört zur Pose und bleibt am Gesicht, also bewegt sich die Person oder kippt es nur.
 * [zooms]: Der Zoom kann ein zu kleines Gesicht noch größer machen, sobald es richtig sitzt. Dann geht der Platz vor.
 */
fun coach(want: Portrait, me: Portrait, mirror: Boolean, held: Boolean, glass: Boolean = false, zooms: Boolean = false): Coach {
    val a = want.head
    val b = me.head
    val scale = b.size / a.size
    // Was links im Bild ist, ist ungespiegelt für die Person rechts
    fun side(right: Boolean) = if (right == mirror) "rechts" else "links"
    val dx = a.x - b.x
    val dy = a.y - b.y
    val off = abs(dx) > SHIFT || abs(dy) > SHIFT
    val small = scale < CLOSE && !(zooms && off)
    val place = when {
        glass -> when {
            scale > FAR -> "Etwas weg vom Spiegel"
            small -> "Näher an den Spiegel"
            abs(dx) > SHIFT && (abs(dx) * want.ratio >= abs(dy) || abs(dy) <= SHIFT) -> "Handy etwas nach ${side(dx < 0)} drehen"
            abs(dy) > SHIFT -> "Handy etwas nach ${if (dy > 0) "oben" else "unten"} kippen"
            else -> null
        }
        scale > FAR -> if (held) "Handy weiter weg" else "Geh ein Stück zurück"
        small -> if (held) "Handy näher ran" else "Komm ein Stück näher"
        abs(dx) > SHIFT && abs(dx) * want.ratio >= abs(dy) -> "Kopf etwas nach " + side(dx > 0)
        abs(dy) > SHIFT -> if (dy > 0) (if (held) "Handy etwas höher halten" else "Geh etwas runter") else if (held) "Handy etwas tiefer halten" else "Richte dich etwas auf"
        abs(dx) > SHIFT -> "Kopf etwas nach " + side(dx > 0)
        else -> null
    }
    val pairs = pair(want, me)
    val hands = pairs.map { (w, m) -> if (m == null) 0f else 1 - smooth((apart(want, w, me, m) - 0.25f) / 0.75f) }
    val yaw = b.yaw - a.yaw
    val roll = b.roll - a.roll
    val pitch = b.pitch - a.pitch
    val turn = when {
        a.clear && b.clear -> abs(yaw)
        // Hinter dem Handy oder auf dem Vorbild selbst nicht zu erkennen: dann lieber nichts dazu sagen
        glass && !b.clear || !a.clear && abs(a.yaw) < ASIDE -> 0f
        // Von da an ist nur die Richtung bekannt, bei Sonnenbrille oder gesenktem Kopf manchmal nicht einmal die
        max(abs(a.yaw), abs(b.yaw)) < ASIDE || abs(a.yaw) > 30 && abs(b.yaw) > 30 && a.yaw * b.yaw > 0 -> 0f
        else -> max(abs(yaw), 30f)
    }
    val exact = a.clear && b.clear
    val face = 1 - smooth((turn - 7) / 30) * 0.5f - if (exact) smooth((abs(roll) - 5) / 22) * 0.25f + smooth((abs(pitch) - 7) / 25) * 0.25f else 0f
    val match = if (hands.isEmpty()) face else 0.55f * face + 0.45f * hands.average().toFloat()

    class Fault(val size: Float, val text: String)
    val faults = mutableListOf<Fault>()
    if (turn > 12) faults += Fault(turn / 12, if (abs(a.yaw) < 10) "Schau gerade zur Kamera" else "Gesicht weiter nach " + side(a.yaw > b.yaw))
    if (exact && abs(pitch) > 11) faults += Fault(abs(pitch) / 12, if (pitch > 0) "Kinn etwas runter" else "Kinn etwas hoch")
    if (exact && abs(roll) > 9) faults += Fault(abs(roll) / 9, if (abs(a.roll) < 5) "Kopf gerade halten" else "Kopf etwas nach ${side(a.roll > b.roll)} neigen")
    pairs.firstOrNull { it.second == null }?.let { (w, _) ->
        // Eine fehlende Hand sieht man sofort, ein paar Grad nicht
        faults += Fault(if (me.hands.size < want.hands.size) 5f else 0f, (if (want.hands.size > 1 && me.hands.isNotEmpty()) "Auch die andere Hand " else "Hand ") + spot(want, w))
    }
    for ((w, m) in pairs) if (m != null) {
        val ox = (w.palmX - a.x) * want.ratio / a.size - (m.palmX - b.x) * me.ratio / b.size
        val oy = (w.palmY - a.y) / a.size - (m.palmY - b.y) / b.size
        val d = hypot(ox, oy)
        if (d > 0.4f) faults += Fault(d / 0.4f, if (d > 1.1f) "Hand ${spot(want, w)}" else if (abs(oy) > abs(ox)) "Hand etwas ${if (oy < 0) "höher" else "tiefer"}" else "Hand etwas nach " + side(ox > 0))
    }
    val sa = a.smile
    val sb = b.smile
    if (sa != null && sb != null) {
        if (sa > 0.55f && sb < 0.2f) faults += Fault(1f, "Und jetzt lächeln")
        else if (sa < 0.1f && sb > 0.6f) faults += Fault(1f, "Nicht lächeln, Mund locker zu")
    }
    val worst = faults.maxByOrNull { it.size }
    val cue = place ?: worst?.text
    // Eine passende Hand darf einen schiefen Kopf nicht ausgleichen, und was man deutlich sieht, ist kein „Passt“
    return Coach(match, cue, place == null && (worst == null || worst.size < VISIBLE) && if (cue == null) match > 0.7f else min(face, match) > 0.86f)
}

/** Wohin die Hand soll, in Worten. Gemessen in Gesichtshöhen von der Mitte des Gesichts aus. */
internal fun spot(p: Portrait, h: Hand): String {
    val y = (h.tipY - p.head.y) / p.head.size
    val x = abs(h.tipX - p.head.x) * p.ratio / p.head.size
    return when {
        y < -0.42f -> if (x > 0.55f) "an den Kopf" else "an die Stirn"
        x > 1.1f -> if (y < 0.6f) "neben den Kopf" else "vor die Schulter"
        y < -0.08f -> if (x > 0.3f) "an die Schläfe" else "vor die Augen"
        y < 0.32f -> if (x > 0.22f) "an die Wange" else "an den Mund"
        y < 0.72f -> "ans Kinn"
        y < 1.05f -> "an den Hals"
        else -> "vor die Brust"
    }
}

/** Welche Hand gehört zu welcher? Mehr als zwei gibt es nicht. */
private fun pair(want: Portrait, me: Portrait): List<Pair<Hand, Hand?>> {
    val w = want.hands.take(2)
    val m = me.hands.take(2)
    fun cost(a: Hand, b: Hand) = apart(want, a, me, b)
    if (w.size == 2 && m.size == 2) return if (cost(w[0], m[0]) + cost(w[1], m[1]) <= cost(w[0], m[1]) + cost(w[1], m[0])) listOf(w[0] to m[0], w[1] to m[1]) else listOf(w[0] to m[1], w[1] to m[0])
    if (w.size == 2 && m.size == 1) return if (cost(w[0], m[0]) <= cost(w[1], m[0])) listOf(w[0] to m[0], w[1] to null) else listOf(w[0] to null, w[1] to m[0])
    return w.map { a -> a to m.minByOrNull { cost(a, it) } }
}

/** Abstand zweier Hände, jede gemessen an ihrem Gesicht, in Gesichtshöhen. Handteller und Fingerspitzen zählen je halb. */
private fun apart(want: Portrait, w: Hand, me: Portrait, m: Hand): Float {
    fun off(ax: Float, ay: Float, bx: Float, by: Float) =
        hypot((ax - want.head.x) * want.ratio / want.head.size - (bx - me.head.x) * me.ratio / me.head.size, (ay - want.head.y) / want.head.size - (by - me.head.y) / me.head.size)
    return (off(w.palmX, w.palmY, m.palmX, m.palmY) + off(w.tipX, w.tipY, m.tipX, m.tipY)) / 2
}

/** Zuschnitt (Format 3:4), mit dem das Gesicht so groß und an derselben Stelle ist wie im Vorbild; Lage und Zoom wie bei [Format.cut]. */
fun align(want: Portrait, me: Portrait): Triple<Float, Float, Float> {
    val zoom = (want.head.size / me.head.size).coerceIn(1f, 1.5f)
    if (zoom < 1.02f) return Triple(0f, 0f, 1f)
    val size = 1 / zoom
    fun at(t: Float, m: Float) = (2 * (m - t * size) / (1 - size) - 1).coerceIn(-1f, 1f)
    return Triple(at(want.head.x, me.head.x), at(want.head.y, me.head.y), zoom)
}

/**
 * Zoom, mit dem das Gesicht so groß ist wie im Vorbild. Viele Vorbilder sind aus zwei, drei Metern herangezoomt, die Selfie-Kamera zeigt am
 * ausgestreckten Arm viel mehr drumherum. [zoom]: womit [me] zu sehen ist. Ganz im Bild bleibt das Gesicht immer, auch wenn es am Rand sitzt.
 * null = passt schon so gut, dass sich das Bild nicht noch einmal bewegen muss.
 */
fun reach(want: Portrait, me: Portrait, zoom: Float, least: Float, most: Float): Float? {
    val h = me.head
    val room = 0.5f / (max(abs(h.x - 0.5f), abs(h.y - 0.5f)) + 0.55f * h.size)
    val by = min(want.head.size / h.size, max(1f, room))
    val to = (zoom * by).coerceIn(least, max(least, most))
    return to.takeIf { abs(ln(it / zoom)) > 0.14f }
}

private const val FAR = 1.28f
private const val CLOSE = 0.78f
private const val SHIFT = 0.09f
private const val ASIDE = 45f
/** Ab hier sieht man einen Fehler auch ohne Vorbild daneben, etwa 13 Grad Neigung. */
private const val VISIBLE = 1.4f

/** Findet Gesicht und Hände (MediaPipe) und verfolgt sie von Bild zu Bild, darum je Kamera ein eigenes Objekt und nur ein Thread. */
class PortraitFinder(files: ModelFiles, threads: Int = 3) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private fun open(files: ModelFiles, name: String, threads: Int) = env.createSession(files.read(name), OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) })
    private val faces = FaceReader(files, threads)
    private val palms = open(files, "palm.onnx", threads)
    private val fingers = open(files, "hand.onnx", threads)
    private var last = emptyList<Hand>()

    /** Einzelnes Foto. */
    fun find(img: RgbImage): Portrait? {
        last = emptyList()
        return track(img)
    }

    fun track(img: RgbImage): Portrait? {
        val head = faces.head(img)
        if (head == null) {
            last = emptyList()
            return null
        }
        // Wo eben noch eine Hand war, ist sie meist noch. Neu gesucht wird nur, wenn eine fehlen könnte
        val kept = last.mapNotNull { trace(img, around(img, it)) }
        val hands = kept.toMutableList()
        if (hands.size < 2) for (p in palms(img)) if (hands.size < 2) trace(img, p)?.let { h -> if (hands.none { same(it, h, head) }) hands += h }
        last = hands.filterIndexed { i, h -> hands.take(i).none { same(it, h, head) } }
        // Von Leuten im Hintergrund oder weit weg vom Gesicht: gehört nicht zur Pose
        return Portrait(head, last.filter { hypot((it.palmX - head.x) * img.width / img.height, it.palmY - head.y) < REACH * head.size }, img.width / img.height.toFloat())
    }

    private fun same(a: Hand, b: Hand, head: Head) = hypot(a.palmX - b.palmX, a.palmY - b.palmY) < 0.3f * head.size

    /** Ein gedrehtes Quadrat um eine Hand, in Bildpunkten; [turn] im Bogenmaß, 0 = Finger zeigen nach oben. */
    private class Spot(val x: Float, val y: Float, val side: Float, val turn: Float)

    private fun around(img: RgbImage, h: Hand): Spot {
        val w = img.width
        val hh = img.height
        val turn = turnOf(h.x(0) * w, h.y(0) * hh, h.x(9) * w, h.y(9) * hh)
        return box(FloatArray(2 * CORE.size) { if (it % 2 == 0) h.x(CORE[it / 2]) * w else h.y(CORE[it / 2]) * hh }, turn, 2f, 0.1f)
    }

    private fun turnOf(x0: Float, y0: Float, x1: Float, y1: Float) = atan2(x1 - x0, y0 - y1)

    /** Kasten um [p] in der gedrehten Lage, [grow]-mal so groß und um [up] seiner Höhe zu den Fingern hin verschoben. */
    private fun box(p: FloatArray, turn: Float, grow: Float, up: Float): Spot {
        val c = cos(turn)
        val s = sin(turn)
        // In Richtung der Hand gedreht: u quer, v zum Handgelenk hin
        val u = FloatArray(p.size / 2) { p[2 * it] * c + p[2 * it + 1] * s }
        val v = FloatArray(p.size / 2) { -p[2 * it] * s + p[2 * it + 1] * c }
        val side = max(u.max() - u.min(), v.max() - v.min())
        val mu = (u.max() + u.min()) / 2
        val mv = (v.max() + v.min()) / 2 - up * (v.max() - v.min())
        return Spot(mu * c - mv * s, mu * s + mv * c, side * grow, turn)
    }

    private fun trace(img: RgbImage, at: Spot): Hand? {
        val c = cos(at.turn) * at.side / HAND
        val s = sin(at.turn) * at.side / HAND
        val data = FloatArray(HAND * HAND * 3)
        for (v in 0 until HAND) for (u in 0 until HAND) {
            val a = u - HAND / 2f
            val b = v - HAND / 2f
            img.sample(at.x + c * a - s * b, at.y + s * a + c * b, data, (v * HAND + u) * 3)
        }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, HAND.toLong(), HAND.toLong(), 3)).use { input ->
            fingers.run(mapOf(fingers.inputNames.first() to input)).use { res ->
                if ((res[1] as OnnxTensor).floatBuffer.get(0) < SURE_HAND) return null
                val o = (res[0] as OnnxTensor).floatBuffer
                return Hand(FloatArray(42) {
                    val a = o.get(it / 2 * 3) - HAND / 2f
                    val b = o.get(it / 2 * 3 + 1) - HAND / 2f
                    if (it % 2 == 0) (at.x + c * a - s * b) / img.width else (at.y + s * a + c * b) / img.height
                })
            }
        }
    }

    /** Handteller im Bild, die sichersten zuerst. */
    private fun palms(img: RgbImage): List<Spot> {
        val k = PALM / max(img.width, img.height).toFloat()
        val w = max(1, Math.round(img.width * k))
        val h = max(1, Math.round(img.height * k))
        val ox = (PALM - w) / 2
        val oy = (PALM - h) / 2
        val small = img.resample(Frame.FULL, w, h)
        val data = FloatArray(PALM * PALM * 3)
        for (y in 0 until h) for (x in 0 until w) for (c in 0..2) data[((y + oy) * PALM + x + ox) * 3 + c] = (small.pixels[y * w + x] shr (16 - 8 * c) and 255) / 255f
        val found = mutableListOf<Pair<Float, FloatArray>>()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, PALM.toLong(), PALM.toLong(), 3)).use { input ->
            palms.run(mapOf(palms.inputNames.first() to input)).use { res ->
                val box = (res[0] as OnnxTensor).floatBuffer
                val mark = (res[1] as OnnxTensor).floatBuffer
                for (i in 0 until ANCHORS) {
                    val sure = 1 / (1 + exp(-mark.get(i)))
                    if (sure < SURE_PALM) continue
                    // Zwei Kästen je Feld im feinen Raster, sechs im groben
                    val (n, cell) = if (i < 2 * FINE * FINE) FINE to i / 2 else ROUGH to (i - 2 * FINE * FINE) / 6
                    val ax = (cell % n + 0.5f) / n * PALM
                    val ay = (cell / n + 0.5f) / n * PALM
                    found += sure to FloatArray(18) { j ->
                        val r = box.get(18 * i + j)
                        if (j == 2 || j == 3) r / k else if (j % 2 == 0) (r + ax - ox) / k else (r + ay - oy) / k
                    }
                }
            }
        }
        val keep = mutableListOf<FloatArray>()
        for ((_, f) in found.sortedByDescending { it.first }) if (keep.none { hypot(it[0] - f[0], it[1] - f[1]) < 0.5f * min(it[2], f[2]) }) keep += f
        // Punkt 0 ist das Handgelenk, 2 die Wurzel des Mittelfingers
        return keep.take(4).map { f -> box(FloatArray(14) { f[4 + it] }, turnOf(f[4], f[5], f[8], f[9]), 2.9f, 0.5f) }
    }

    override fun close() {
        faces.close()
        palms.close()
        fingers.close()
    }

    private companion object {
        const val PALM = 192
        const val HAND = 224
        const val FINE = 24
        const val ROUGH = 12
        const val ANCHORS = 2 * FINE * FINE + 6 * ROUGH * ROUGH
        const val SURE_PALM = 0.4f
        const val SURE_HAND = 0.6f
        const val REACH = 3.2f
        /** Handteller und Fingerwurzeln; die Spitzen wackeln zu sehr. */
        val CORE = intArrayOf(0, 1, 2, 3, 5, 6, 9, 10, 13, 14, 17, 18)
    }
}
