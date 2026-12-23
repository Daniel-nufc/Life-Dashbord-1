package app.blickwinkel.composer

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.IntBuffer
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Ein Punkt am Körper, 0..1 im Bild. [score]: wie sicher er erkannt ist. */
data class Joint(val x: Float, val y: Float, val score: Float)

/**
 * Eine Körperhaltung aus 17 Punkten: 0 Nase, 1–2 Augen, 3–4 Ohren, 5–6 Schultern, 7–8 Ellbogen, 9–10 Hände,
 * 11–12 Hüfte, 13–14 Knie, 15–16 Füße. Ungerade = links, so wie es im Bild aussieht (im Spiegelbild also vertauscht).
 * [ratio]: Breite durch Höhe des Bildes, damit Winkel stimmen.
 */
class Body(val joints: List<Joint>, val ratio: Float = Format.CLASSIC.ratio) {
    init {
        require(joints.size == 17)
    }

    /** In Bildhöhen gemessen. */
    internal class P(val x: Float, val y: Float) {
        operator fun minus(o: P) = P(x - o.x, y - o.y)
        val length get() = hypot(x, y)
    }

    fun seen(vararg i: Int) = i.all { joints[it].run { score > SURE && x in 0f..1f && y in 0f..1f } }
    internal fun p(i: Int) = P(joints[i].x * ratio, joints[i].y)
    internal fun mid(a: Int, b: Int): P? = when {
        seen(a, b) -> P((p(a).x + p(b).x) / 2, (p(a).y + p(b).y) / 2)
        seen(a) -> p(a)
        seen(b) -> p(b)
        else -> null
    }

    internal val head get() = if (seen(0)) p(0) else mid(3, 4) ?: mid(1, 2)
    internal val shoulders get() = mid(5, 6)
    internal val hips get() = mid(11, 12)

    /** Ist wirklich jemand da? */
    val real get() = joints.count { it.score > SURE } >= 6 && seen(5) || seen(6) && joints.count { it.score > SURE } >= 6

    /** Wo der Körper im Bild ist, Kopf grob mitgerechnet. */
    val box: Frame
        get() {
            val all = joints.filter { it.score > SURE }.ifEmpty { joints }
            val l = all.minOf { it.x }
            val r = all.maxOf { it.x }
            val b = all.maxOf { it.y }
            val t = all.minOf { it.y }.let { it - 0.08f * (b - it) }
            return Frame(l, t, max(r - l, 0.01f), max(b - t, 0.01f))
        }

    fun mirrored() = Body(List(17) { i -> joints[swap(i)].run { copy(x = 1 - x) } }, ratio)
    internal fun swapped() = Body(List(17) { joints[swap(it)] }, ratio)

    /** Länge des Rumpfs; bei Nahaufnahmen ohne Hüfte grob aus Kopf und Schultern geschätzt. */
    internal val unit: Float
        get() {
            val s = shoulders
            val h = hips
            if (s != null && h != null) return max((s - h).length, 0.04f)
            val width = if (seen(5, 6)) (p(5) - p(6)).length else 0f
            val neck = if (s != null) head?.let { (it - s).length } ?: 0f else 0f
            return maxOf(1.25f * width, 1.9f * neck, 0.04f)
        }

    /** Sitzt oder hockt jemand? null = Beine nicht zu sehen. Verglichen wird, wie weit die Knie unter der Hüfte sind. */
    internal val low: Boolean?
        get() {
            val h = hips ?: return null
            val knee = (listOf(13, 14).filter { seen(it) }.ifEmpty { return null }).maxOf { p(it).y }
            return when ((knee - h.y) / unit) {
                in 0.62f..9f -> false
                in -9f..0.42f -> true
                else -> null
            }
        }

    /** Von hinten fotografiert? Dann ist vom Gesicht nichts sicher zu erkennen. */
    val away get() = seen(5, 6) && listOf(0, 1, 2).all { joints[it].score < 0.35f }

    /** Schaut klar in die Kamera. Strenger als nicht [away], denn von hinten rät das Netz manchmal eine Nase dazu. */
    val frontal get() = listOf(0, 1, 2).all { joints[it].score > 0.6f }

    /** Wohin schaut die Person im Bild? -1 links, 1 rechts, 0 zur Kamera oder unklar. */
    val gaze: Int
        get() {
            val ear = mid(3, 4) ?: return 0
            val s = shoulders ?: return 0
            if (joints[0].score < 0.35f) return 0
            val turn = (p(0).x - ear.x) / max(abs(s.y - p(0).y), 0.01f)
            return if (turn > 0.5f) 1 else if (turn < -0.5f) -1 else 0
        }

    fun encode() = joints.joinToString(",") { "${Math.round(it.x * 1000)},${Math.round(it.y * 1000)},${Math.round(it.score * 100)}" }

    companion object {
        const val SURE = 0.3f

        internal fun swap(i: Int) = if (i == 0) 0 else if (i % 2 == 1) i + 1 else i - 1

        fun decode(s: String?, ratio: Float = Format.CLASSIC.ratio): Body? {
            val v = s?.split(',')?.map { it.trim().toFloatOrNull() ?: return null }?.takeIf { it.size == 51 } ?: return null
            return Body(List(17) { Joint(v[3 * it] / 1000, v[3 * it + 1] / 1000, v[3 * it + 2] / 100) }, ratio)
        }
    }
}

/** Wie gut jemand schon in der Pose steht (0..1), und was als Nächstes zu ändern ist. [ready]: So kann das Foto kommen. */
data class Coach(val match: Float, val cue: String?, val ready: Boolean)

/**
 * Vergleicht die Haltung mit dem Vorbild. Immer nur eine Ansage, die wichtigste zuerst: Abstand, sitzen oder stehen, Platz,
 * dann Arme, Kopf und Beine. Links und rechts sind so gemeint, wie die Person es selbst sieht.
 * [away]: Im Vorbild steht jemand mit dem Rücken zur Kamera. [mirror]: Das Bild ist gespiegelt (Selfie-Kamera).
 * [alone]: Niemand hält das Handy, es kann also nicht anders gekippt werden.
 */
fun coach(target: Body, person: Body, away: Boolean, mirror: Boolean, alone: Boolean): Coach {
    // Mit dem Gesicht zum Handy wären links und rechts vertauscht, darum zuerst umdrehen
    if (away && person.frontal) return Coach(0.2f, "Dreh dich um, mit dem Rücken zum Handy", false)
    val want = target.sorted()
    // Von der Seite verwechselt das Netz leicht links und rechts
    val me = if (want.slim || person.slim) listOf(person, person.swapped()).maxBy { likeness(want, it) } else person.sorted()
    val match = likeness(want, me)
    val place = placement(want, me, away == mirror, alone)
    val cue = place ?: posture(want, me, away == mirror)
    return Coach(match, cue, place == null && match > if (cue == null) 0.72f else 0.86f)
}

private val Body.slim get() = !seen(5, 6) || abs(p(5).x - p(6).x) < 0.4f * unit

/** Von hinten rät das Netz, welche Seite links ist. Damit alle gleich benannt sind, liegt „links“ hier immer rechts im Bild. */
private fun Body.sorted() = if (!slim && p(5).x < p(6).x) swapped() else this

/** Rumpf, Ober- und Unterarme, Ober- und Unterschenkel: von, nach, Gewicht. */
private val LIMBS = listOf(Triple(5, 7, 1f), Triple(6, 8, 1f), Triple(7, 9, 1f), Triple(8, 10, 1f), Triple(11, 13, 0.8f), Triple(12, 14, 0.8f), Triple(13, 15, 0.7f), Triple(14, 16, 0.7f))

/** Vergleicht nur Richtungen, darum sind Körpergröße und Abstand egal. Fehlt ein Körperteil, das im Vorbild zu sehen ist, zählt das halb. */
internal fun likeness(target: Body, me: Body): Float {
    var sum = 0f
    var all = 0f
    fun add(a: Body.P, b: Body.P, w: Float) {
        // Zeigt ein Arm zur Kamera, ist seine Richtung im Bild Zufall
        val sure = ((a.length / target.unit - 0.15f) / 0.25f).coerceIn(0f, 1f) * w
        val c = ((a.x * b.x + a.y * b.y) / max(a.length * b.length, 1e-5f)).coerceIn(-1f, 1f)
        val deg = Math.toDegrees(acos(c).toDouble()).toFloat()
        sum += sure * (1 - ((deg - 10f) / 50f).coerceIn(0f, 1f))
        all += sure
    }
    val ts = target.shoulders
    val th = target.hips
    val ms = me.shoulders
    val mh = me.hips
    if (ts != null && th != null && ms != null && mh != null) add(ts - th, ms - mh, 1.2f)
    for ((a, b, w) in LIMBS) if (target.seen(a, b)) {
        if (me.seen(a, b)) add(target.p(b) - target.p(a), me.p(b) - me.p(a), w)
        else {
            sum += 0.25f * w
            all += 0.5f * w
        }
    }
    target.turn?.let { t -> me.turn?.let { m -> sum += 1 - ((abs(t - m) - 0.06f) / 0.25f).coerceIn(0f, 1f); all += 1f } }
    return if (all == 0f) 0f else sum / all
}

/** Kopfdrehung: wie weit die Nase neben der Mitte der Schultern (oder Ohren) liegt, in Rumpflängen. */
private val Body.turn: Float?
    get() {
        if (!seen(0)) return null
        val m = (if (seen(3, 4)) mid(3, 4) else shoulders) ?: return null
        return (p(0).x - m.x) / unit
    }

/** Wie viel größer ist [me] im Bild als [target]? Verglichen wird nur, was auf beiden zu sehen ist. */
private fun scale(target: Body, me: Body): Float {
    fun span(a: Body.P?, b: Body.P?) = if (a == null || b == null) null else (a - b).length
    val both = mutableListOf<Float>()
    fun add(t: Float?, m: Float?) {
        if (t != null && m != null && t > 0.02f) both += m / t
    }
    if (listOf(target, me).all { it.seen(5, 6, 11, 12) }) add(span(target.shoulders, target.hips), span(me.shoulders, me.hips))
    if (target.seen(0, 5, 6) && me.seen(0, 5, 6)) {
        add(span(target.p(0), target.shoulders), span(me.p(0), me.shoulders))
        if (!target.slim && !me.slim) add(span(target.p(5), target.p(6)), span(me.p(5), me.p(6)))
    }
    if (both.isEmpty()) return me.unit / target.unit
    both.sort()
    return (both[(both.size - 1) / 2] + both[both.size / 2]) / 2
}

/** [turned]: Was links im Bild ist, ist für die Person selbst rechts. */
private fun placement(target: Body, me: Body, turned: Boolean, alone: Boolean): String? {
    val scale = scale(target, me)
    if (target.seen(15) && target.seen(16) && !me.seen(15) && !me.seen(16) && scale > 0.9f) return "Geh zurück, ich sehe deine Füße nicht"
    if (scale > 1.3f) return "Geh ein Stück zurück"
    if (scale < 0.75f) return "Komm ein Stück näher"
    val tl = target.low
    val ml = me.low
    if (tl == true && ml == false) return "Geh runter, wie auf dem Vorbild"
    if (tl == false && ml == true) return "Stell dich hin"
    val t = target.shoulders ?: return null
    val m = me.shoulders ?: return null
    if (abs(t.x - m.x) > 0.09f) return "Ein Schritt nach " + if ((t.x < m.x) != turned) "links" else "rechts"
    // Steht das Handy fest, gleicht der Zuschnitt die Höhe aus
    if (!alone && abs(t.y - m.y) > 0.1f) return if (t.y > m.y) "Handy etwas nach oben kippen" else "Handy etwas nach unten kippen"
    return null
}

private fun posture(target: Body, me: Body, turned: Boolean): String? {
    class Fault(val size: Float, val text: String)

    val faults = mutableListOf<Fault>()
    fun side(i: Int) = (i % 2 == 1) == turned
    val unit = target.unit * scale(target, me)
    /** Unterschied der Lage von [i] gegenüber [anchor], in Rumpflängen; + = muss nach rechts bzw. unten. */
    fun off(i: Int, anchor: Int): Body.P? {
        if (!target.seen(i, anchor) || !me.seen(i, anchor)) return null
        val a = target.p(i) - target.p(anchor)
        val b = me.p(i) - me.p(anchor)
        return Body.P(a.x / target.unit - b.x / unit, a.y / target.unit - b.y / unit)
    }
    for (s in 0..1) {
        val hand = 9 + s
        val left = side(hand)
        val who = if (left) "Linke Hand" else "Rechte Hand"
        off(hand, 5 + s)?.let { d ->
            // Nach außen heißt weg von der Körpermitte
            val out = if (me.p(5 + s).x >= (me.shoulders?.x ?: 0f)) d.x else -d.x
            if (d.length > 0.3f) faults += Fault(d.length, if (abs(d.y) > abs(d.x)) "$who ${if (d.y < 0) "höher" else "tiefer"}" else "$who ${if (out > 0) "weiter nach außen" else "näher an den Körper"}")
        }
        val elbow = if (left) "Linken Ellbogen" else "Rechten Ellbogen"
        off(7 + s, 5 + s)?.let { d ->
            val out = if (me.p(5 + s).x >= (me.shoulders?.x ?: 0f)) d.x else -d.x
            if (d.length > 0.26f) faults += Fault(d.length * 0.9f, if (abs(d.y) > abs(d.x)) "$elbow ${if (d.y < 0) "höher" else "tiefer"}" else "$elbow ${if (out > 0) "weiter raus" else "näher ran"}")
        }
        val foot = if (left) "Linken Fuß" else "Rechten Fuß"
        off(15 + s, 11 + s)?.let { d ->
            val out = if (me.p(11 + s).x >= (me.hips?.x ?: 0f)) d.x else -d.x
            if (d.length > 0.4f) faults += Fault(d.length * 0.7f, if (abs(d.y) > abs(d.x)) "$foot ${if (d.y < 0) "höher" else "tiefer"}" else "$foot ${if (out > 0) "weiter nach außen" else "weiter nach innen"}")
        }
    }
    val t = target.turn
    val m = me.turn
    if (t != null && m != null && abs(t - m) > 0.12f) faults += Fault(abs(t - m) * 2.2f, "Kopf etwas nach " + if ((t < m) != turned) "links" else "rechts")
    val ts = target.shoulders
    val th = target.hips
    val ms = me.shoulders
    val mh = me.hips
    if (ts != null && th != null && ms != null && mh != null) {
        val d = (ts.x - th.x) / target.unit - (ms.x - mh.x) / me.unit
        if (abs(d) > 0.2f) faults += Fault(abs(d) * 1.6f, "Lehn dich etwas nach " + if ((d < 0) != turned) "links" else "rechts")
    }
    return faults.maxByOrNull { it.size }?.text
}

/** Zuschnitt (Format 3:4), mit dem die Person genauso groß und an derselben Stelle ist wie im Vorbild; Lage und Zoom wie bei [Format.cut]. */
fun align(target: Body, me: Body): Triple<Float, Float, Float> {
    val zoom = (1 / scale(target, me)).coerceIn(1f, 1.5f)
    val a = target.shoulders
    val b = me.shoulders
    if (a == null || b == null || zoom < 1.02f) return Triple(0f, 0f, 1f)
    val size = 1 / zoom
    fun at(t: Float, m: Float) = (2 * (m - t * size) / (1 - size) - 1).coerceIn(-1f, 1f)
    return Triple(at(a.x / target.ratio, b.x / me.ratio), at(a.y, b.y), zoom)
}

/** Findet die Körperhaltung einer Person (MoveNet Lightning). Verfolgt sie von Bild zu Bild, darum je Kamera ein eigenes Objekt. */
class BodyFinder(files: ModelFiles, threads: Int = 3) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val net = env.createSession(files.read("body.onnx"), OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) })
    private var last: Body? = null

    /** Einzelnes Foto: erst grob, dann noch einmal genau um die Person herum. */
    fun find(img: RgbImage): Body? {
        last = null
        track(img)
        return track(img)
    }

    /** Laufendes Bild; schaut dort genauer hin, wo die Person eben noch war. */
    fun track(img: RgbImage): Body? {
        val near = last?.let { look(img, it.box) }?.takeIf { it.real }
        val b = near ?: look(img, null).takeIf { it.real }
        last = b
        return b
    }

    /** Die Person in einem schon bekannten Kasten. */
    fun at(img: RgbImage, box: Frame): Body? = look(img, box).takeIf { it.real }

    private fun look(img: RgbImage, box: Frame?): Body {
        // Quadrat in Bildpunkten, darf über den Rand hinausragen
        val side = if (box == null) max(img.width, img.height).toFloat() else 1.3f * maxOf(box.width * img.width, box.height * img.height, 0.15f * img.height)
        val x0 = (box?.centerX ?: 0.5f) * img.width - side / 2
        val y0 = (box?.centerY ?: 0.5f) * img.height - side / 2
        val l = max(x0, 0f)
        val t = max(y0, 0f)
        val r = minOf(x0 + side, img.width.toFloat())
        val b = minOf(y0 + side, img.height.toFloat())
        val k = SIZE / side
        val w = Math.round((r - l) * k).coerceIn(1, SIZE)
        val h = Math.round((b - t) * k).coerceIn(1, SIZE)
        val ox = Math.round((l - x0) * k).coerceIn(0, SIZE - w)
        val oy = Math.round((t - y0) * k).coerceIn(0, SIZE - h)
        val part = img.resample(Frame(l / img.width, t / img.height, (r - l) / img.width, (b - t) / img.height), w, h)
        val data = IntArray(SIZE * SIZE * 3)
        for (y in 0 until h) for (x in 0 until w) {
            val p = part.pixels[y * w + x]
            val o = ((y + oy) * SIZE + x + ox) * 3
            data[o] = p shr 16 and 255
            data[o + 1] = p shr 8 and 255
            data[o + 2] = p and 255
        }
        OnnxTensor.createTensor(env, IntBuffer.wrap(data), longArrayOf(1, SIZE.toLong(), SIZE.toLong(), 3)).use { input ->
            net.run(mapOf(net.inputNames.first() to input)).use { res ->
                val o = (res[0] as OnnxTensor).floatBuffer
                return Body(List(17) { Joint((x0 + o.get(it * 3 + 1) * side) / img.width, (y0 + o.get(it * 3) * side) / img.height, o.get(it * 3 + 2)) }, img.width / img.height.toFloat())
            }
        }
    }

    override fun close() = net.close()

    private companion object {
        const val SIZE = 192
    }
}

/** Schneidet eine Person sauber frei (MODNet). Nur kurz gebraucht, darum nicht dauerhaft im Speicher. */
fun cutOut(files: ModelFiles, img: RgbImage, threads: Int = 4): Triple<Int, Int, FloatArray> {
    val env = OrtEnvironment.getEnvironment()
    val k = 512f / min(img.width, img.height)
    val w = max(1, Math.round(img.width * k / 32)) * 32
    val h = max(1, Math.round(img.height * k / 32)) * 32
    val small = img.resample(Frame.FULL, w, h)
    val data = FloatArray(3 * w * h)
    for (i in 0 until w * h) for (c in 0..2) data[c * w * h + i] = (small.pixels[i] shr (16 - 8 * c) and 255) / 127.5f - 1
    env.createSession(files.read("person.onnx"), OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) }).use { net ->
        OnnxTensor.createTensor(env, java.nio.FloatBuffer.wrap(data), longArrayOf(1, 3, h.toLong(), w.toLong())).use { input ->
            net.run(mapOf(net.inputNames.first() to input)).use { r ->
                val o = (r[0] as OnnxTensor).floatBuffer
                return Triple(w, h, mainPart(w, h, FloatArray(w * h) { o.get(it).coerceIn(0f, 1f) }))
            }
        }
    }
}

/** Nur das größte zusammenhängende Stück behalten: Was daneben schwebt, gehört nicht zur Person. */
internal fun mainPart(w: Int, h: Int, mask: FloatArray): FloatArray {
    val part = IntArray(w * h)
    val stack = IntArray(w * h)
    var n = 0
    var best = 0
    var most = 0
    for (s in mask.indices) {
        if (mask[s] < 0.2f || part[s] != 0) continue
        n++
        var top = 0
        var count = 0
        stack[top++] = s
        part[s] = n
        while (top > 0) {
            val i = stack[--top]
            count++
            val x = i % w
            for (k in intArrayOf(if (x > 0) i - 1 else -1, if (x < w - 1) i + 1 else -1, i - w, i + w)) {
                if (k !in mask.indices || part[k] != 0 || mask[k] < 0.2f) continue
                part[k] = n
                stack[top++] = k
            }
        }
        if (count > most) {
            most = count
            best = n
        }
    }
    return FloatArray(w * h) { if (part[it] == best && best != 0) mask[it] else 0f }
}

/**
 * Ausschnitt im Format 3:4 für ein eigenes Vorbild, in Anteilen des Bildes. Hohe Bilder (Bildschirmfotos) werden um die Person herum
 * beschnitten; passt sie so nicht hinein, darf der Ausschnitt seitlich über den Rand hinausragen.
 */
fun frameFor(width: Int, height: Int, person: Frame?): Frame {
    val full = min(height.toFloat(), width / Format.CLASSIC.ratio)
    if (person == null) return Frame((1 - full * Format.CLASSIC.ratio / width) / 2, (1 - full / height) / 2, full * Format.CLASSIC.ratio / width, full / height)
    val h = max(full, min(height.toFloat(), person.height * height * 1.08f))
    val w = h * Format.CLASSIC.ratio
    fun place(center: Float, size: Float, all: Float) = if (size >= all) (all - size) / 2 else (center * all - size / 2).coerceIn(0f, all - size)
    return Frame(place(person.centerX, w, width.toFloat()) / width, place(person.centerY, h, height.toFloat()) / height, w / width, h / height)
}
