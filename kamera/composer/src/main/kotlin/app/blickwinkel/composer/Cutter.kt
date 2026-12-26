package app.blickwinkel.composer

import java.util.concurrent.CancellationException
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Ein hochkanter Streifen aus einem Bild: wo er liegt und wie schön er ist, siehe [Composer.strip]. */
class Strip internal constructor(val frame: Frame, val worth: Float, private val impression: Impression?) {
    /** 1 = wirkt gleich, zwei beliebige Bilder liegen um 0,6. */
    fun near(o: Strip) = if (impression == null || o.impression == null) 0f else impression.like(o.impression)

    companion object {
        /** Ohne KI, für Tests. */
        fun plain(frame: Frame, worth: Float) = Strip(frame, worth, null)
    }
}

/** Wer oder was im Bild ist. */
class Role(val kind: Kind, val box: Frame) {
    /** [weight]: wie wichtig es ist, dass es ganz zu sehen bleibt. */
    enum class Kind(val weight: Float) { FACE(1.3f), PERSON(1f), ANIMAL(1f), THING(0.5f) }
}

/** Was die KI zu einem Kurzfilm beiträgt; in Tests ersetzt. */
interface Critic {
    /** [star]: Das soll darauf sein. */
    fun strip(img: RgbImage, star: Frame?): Strip
    fun roles(img: RgbImage): List<Role>
}

/** Die KI der App; [faces]: siehe [FaceReader.read]. */
class Judges(private val composer: Composer, private val faces: (RgbImage) -> List<Face>) : Critic {
    override fun strip(img: RgbImage, star: Frame?) = composer.strip(img, Cutter.RATIO, star)
    override fun roles(img: RgbImage) = faces(img).map { Role(Role.Kind.FACE, it.box) } + composer.spy(img).mapNotNull { d ->
        val kind = when (d.motif) {
            Motif.PERSON -> Role.Kind.PERSON
            Motif.ANIMAL -> Role.Kind.ANIMAL
            Motif.VEHICLE, Motif.BOAT -> Role.Kind.THING
            else -> return@mapNotNull null
        }
        Role(kind, d.box)
    }
}

/** Eine Stelle, die in den Film könnte: aus welchem Video, von wann bis wann (Sekunden) und wie gut. [image]: ein Bild daraus, schon hochkant. */
class Take(val film: Int, val from: Float, val until: Float, val worth: Float, internal val strip: Strip, val image: RgbImage) {
    val length get() = until - from
}

/**
 * Eine Stelle, fertig geplant: für jedes Bild des Videos, welcher Ausschnitt daraus zu sehen ist. [real]: wie die Kamera sich dabei bewegt hat.
 * [light]: wie hell sie ist, 0..1.
 */
class Cut internal constructor(val take: Take, private val times: FloatArray, private val aims: List<Pose>, private val real: List<Pose>, val light: Float) {
    /** Dieselben Ausschnitte, aber in der Welt statt im Bild gemessen: So läuft die Fahrt glatt durch. */
    private val views = aims.indices.map { real[it].back().after(aims[it]) }

    /**
     * Der Ausschnitt für das Bild, das im Video bei [second] steht; für [Yuv.paint]. [show]: wann es im Film zu sehen ist. Hat das Video weniger
     * Bilder als der Film, steht eins länger da, der Ausschnitt fährt trotzdem weiter. Sonst ruckelt jeder Schwenk.
     */
    fun aim(second: Float, show: Float = second): Pose {
        var i = after(second)
        if (i > 0 && second - times[i - 1] < times[i] - second) i--
        val aim = aims[i]
        val b = after(show).coerceAtLeast(1)
        if (abs(show - times[i]) < 0.002f || b > times.lastIndex || abs(show - times[i]) > times[b] - times[b - 1]) return aim
        val k = ((show - times[b - 1]) / (times[b] - times[b - 1])).coerceIn(0f, 1f)
        val (v, w) = views[b - 1] to views[b]
        val at = real[i].after(Pose(v.re + (w.re - v.re) * k, v.im + (w.im - v.im) * k, v.x + (w.x - v.x) * k, v.y + (w.y - v.y) * k))
        // Aber nicht über den Rand des Bildes
        val room = max(abs(aim.x), 0.5f - aim.re / 2)
        return at.copy(x = at.x.coerceIn(-room, room))
    }

    private fun after(second: Float) = times.binarySearch(second).let { if (it < 0) -it - 1 else it }.coerceIn(0, times.lastIndex)
}

/**
 * Macht aus mehreren Videos einen kurzen Film. Drei Schritte, vom Billigen zum Teuren: [scan] schaut alles in klein durch, [takes] lässt die KI
 * die besten Stellen beurteilen und wählt aus, [plan] glättet eine gewählte Stelle und führt den Ausschnitt.
 */
class Cutter(private val critic: Critic) {
    /** Wie lang eine Stelle ungefähr bleibt. */
    enum class Pace(val hold: Float) { CALM(2.8f), QUICK(1.6f) }

    /** Ein kurzer Blick ins Video, verglichen mit dem davor. [cut]: Hier fängt etwas Neues an. [move] = null: lässt sich nicht ausrichten, also verrissen, oder jemand füllt das Bild. */
    internal class Peek(val second: Float, val cut: Boolean, val move: Pose?, val stir: Float, val sharp: Float, val light: Float, val sight: Sight)

    /** Alles, was über ein Video bekannt ist. */
    class Scan internal constructor(internal val peeks: List<Peek>, val seconds: Float, internal val aspect: Float)

    /** Geht ein Video durch. [share]: höchstens so viele Sekunden davon ansehen. [step] meldet den Fortschritt, 0..1, und darf mit einer Ausnahme abbrechen. */
    fun scan(tape: Tape, share: Float, step: (Float) -> Unit = {}): Scan {
        val out = mutableListOf<Peek>()
        val spans = spans(tape.seconds, share)
        var aspect = 1f
        spans.forEachIndexed { n, (from, until) ->
            var last: List<LongShot.Companion.Gray>? = null
            var before = 0f
            tape.play(from, until, EVERY) { t, yuv ->
                step((n + ((t - from) / (until - from)).coerceIn(0f, 1f)) / spans.size)
                val img = yuv.small(CLOSE)
                val sight = Sight.of(img)
                aspect = img.height / img.width.toFloat()
                val now = LongShot.pyramid(img.resample(Frame.FULL, img.width / 3, img.height / 3))
                val move = last?.let { LongShot.align(it, now, Drift()) }?.pose()
                val stir = if (move == null) 0f else Stir.of(last!!.last(), now.last(), move).amount
                // Auf eine Sekunde gerechnet, die Abstände sind nicht immer gleich
                val gap = max(0.01f, t - before)
                out += Peek(t, last == null || move == null && jump(out.last().sight, sight) > CUT, move, stir * EVERY / gap, sharpness(img), brightness(img), sight)
                last = now
                before = t
            }
        }
        return Scan(out, tape.seconds, aspect)
    }

    /** Die Auswahl: [chosen] der Reihe nach für den Film, [spare] ginge auch noch. */
    class Choice(val chosen: List<Take>, val spare: List<Take>)

    /** Ein Bild aus einem Video, beurteilt. [life]: Jemand ist darauf. */
    private class View(val strip: Strip, val image: RgbImage, val life: Boolean)

    private val seen = HashMap<Pair<Int, Int>, View?>()

    private fun view(film: Int, tape: Tape, second: Float): View? = seen.getOrPut(film to (second * 5).roundToInt()) {
        // Lässt sich ein Bild nicht lesen, fehlt nur diese Stelle
        val img = try {
            still(tape, second)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return@getOrPut null
        val roles = critic.roles(img)
        val strip = critic.strip(img, Star.of(listOf(roles), min(1f, img.height * RATIO / img.width))?.boxes?.get(0))
        View(strip, img.cut(strip.frame), roles.any { it.kind != Role.Kind.THING && it.box.height > 0.12f })
    }

    /** Sucht die besten Stellen. [tapes]: null = ließ sich nicht lesen. Für ein anderes Tempo noch einmal aufrufen, das geht dann schnell. */
    fun takes(scans: List<Scan?>, tapes: List<Tape?>, pace: Pace, step: (Float) -> Unit = {}): Choice {
        val all = scans.flatMapIndexed { i, s -> s?.let { windows(it, pace.hold) }.orEmpty().map { i to it } }
        // Aus jedem Video die besten, aber zusammen nicht mehr, als die KI in ein paar Sekunden schafft
        val films = scans.count { it != null }.coerceAtLeast(1)
        val some = all.groupBy { it.first }.flatMap { (_, w) -> w.take(max(3, JUDGED / films)) }.sortedByDescending { it.second.worth }.take(JUDGED)
        val takes = some.mapIndexedNotNull { n, (film, w) ->
            step(n / some.size.toFloat())
            val tape = tapes[film] ?: return@mapIndexedNotNull null
            // Am Anfang und am Ende: Oft läuft jemand mitten in der Stelle aus dem Bild
            val two = listOf(0.25f, 0.75f).mapNotNull { view(film, tape, w.from + it * (w.until - w.from)) }
            if (two.size < 2) return@mapIndexedNotNull null
            val best = two.maxBy { it.strip.worth + if (it.life) LIFE else 0f }
            val life = when (two.count { it.life }) { 2 -> LIFE; 1 -> -0.5f * LIFE; else -> 0f }
            Take(film, w.from, w.until, w.worth + two.map { it.strip.worth }.average().toFloat() + life, best.strip, best.image)
        }
        return choose(takes, pace)
    }

    private fun still(tape: Tape, second: Float): RgbImage? = tape.from(second).use { r -> r.next()?.let { r.picture().small(LOOK) } }

    private fun RgbImage.cut(f: Frame): RgbImage = (THUMB * f.height * height / (f.width * width)).roundToInt().let { h -> resample(f, THUMB, h) }

    /**
     * Plant eine Stelle Bild für Bild. [least]: so viele Punkte breit muss der Ausschnitt im Video mindestens sein, sonst wird nicht herangezoomt.
     * [step] wie bei [scan].
     */
    fun plan(tape: Tape, take: Take, least: Int = 800, step: (Float) -> Unit = {}): Cut {
        val times = mutableListOf<Float>()
        val small = mutableListOf<List<LongShot.Companion.Gray>>()
        val keys = mutableListOf<Pair<Int, RgbImage>>()
        var light = 0f
        tape.play(take.from, take.until + 0.05f, if (tape.fps > 45) 1 / 30f else 0f) { t, yuv ->
            step(0.6f * ((t - take.from) / take.length).coerceIn(0f, 1f))
            small += LongShot.pyramid(yuv.small(TRACK))
            if (keys.isEmpty() || t - times[keys.last().first] > KEY) keys += times.size to yuv.small(LOOK_ROLES)
            times += t
        }
        check(times.size >= 3) { "keine Bilder" }
        val n = times.size
        val moves = arrayOfNulls<Pose>(n)
        moves[0] = Pose()
        IntStream.range(1, n).parallel().forEach { moves[it] = LongShot.align(small[it - 1], small[it], Drift())?.pose() }
        // Lässt sich eins nicht ausrichten, geht es weiter wie eben. Sind es viele, füllt jemand das Bild: dann lieber nichts glätten
        val lost = moves.count { it == null } > 0.2f * n
        for (i in 1 until n) if (lost) moves[i] = Pose() else if (moves[i] == null) moves[i] = moves[i - 1]
        val fps = (n - 1) / max(0.1f, times.last() - times[0])
        val aspect = small[0].last().let { it.h / it.w.toFloat() }
        val wide = min(1f, aspect * RATIO)
        step(0.7f)
        val roles = keys.mapIndexed { i, (_, img) -> step(0.7f + 0.3f * i / keys.size); critic.roles(img) }
        val star = Star.of(roles, wide, take.strip.frame.centerX)
        light = keys.map { brightness(it.second.resample(take.strip.frame, 27, 48)) }.average().toFloat()
        // Füllt ein Fischschwarm das Bild, wird aus dem Glätten ein Schaukeln: Dann lieber lassen, wie es war. Es zählt, was am Ende zu sehen ist
        val calm = Steady.of(moves.map { it!! }, fps, aspect, min(0.06f, (1 - wide) / 2))
        val ways = listOf(calm, Steady.none(n))
        val both = ways.map { aims(it, star, keys.map { k -> k.first }, small, take, fps, aspect, wide, tape.width, least) }
        val shakes = both.map { tremble(small, it, fps) }
        val best = if (shakes[1] <= shakes[0]) 1 else 0
        return Cut(take, times.toFloatArray(), both[best], List(n, ways[best]::real), light)
    }

    /** Wie sehr es im fertigen Ausschnitt noch zittert, in dessen Breiten je Bild. */
    private fun tremble(small: List<List<LongShot.Companion.Gray>>, aims: List<Pose>, fps: Float): Float {
        val w = 96
        val h = 168
        val cuts = arrayOfNulls<List<LongShot.Companion.Gray>>(aims.size)
        val moves = arrayOfNulls<Pose>(aims.size)
        fun each(from: Int, step: (Int) -> Unit) = IntStream.range(from, aims.size).parallel().forEach(step)
        each(0) { i ->
            val g = small[i].last()
            cuts[i] = LongShot.pyramid(LongShot.Companion.Gray(w, h, FloatArray(w * h) { k ->
                val u = (k % w + 0.5f) / w - 0.5f
                val v = (k / w + 0.5f - h / 2f) / w
                g.at((aims[i].px(u, v) + 0.5f) * g.w - 0.5f, aims[i].py(u, v) * g.w + g.h / 2f - 0.5f)
            }))
        }
        each(1) { moves[it] = LongShot.align(cuts[it - 1]!!, cuts[it]!!, Drift())?.pose() }
        val seen = moves.filterNotNull()
        return if (seen.size < 0.5f * aims.size) 0f else hypot(Steady.jitter(seen.map { it.x }, 0.12f * fps), Steady.jitter(seen.map { it.y }, 0.12f * fps))
    }

    private fun aims(steady: Steady, star: Star?, keys: List<Int>, small: List<List<LongShot.Companion.Gray>>, take: Take, fps: Float, aspect: Float, wide: Float, width: Int, least: Int): List<Pose> {
        val n = steady.fix.size
        // Kleine Figuren etwas heranholen, aber nur, wenn das Video genug Punkte hat
        val near = if (star == null) 1f else (0.5f / star.size).coerceIn(1f, max(1f, min(1.35f, width * wide / steady.zoom / least)))
        val across = wide / steady.zoom / near
        val high = across / RATIO
        // So weit wackelt es noch neben dem Ausschnitt; dort darf er nicht hin
        val slackX = steady.fix.maxOf { abs(it.x) + abs(it.im) * aspect / 2 }
        val slackY = steady.fix.maxOf { abs(it.y) + abs(it.im) / 2 }
        val roomX = max(0f, 0.5f - across / 2 - slackX)
        val roomY = max(0f, (aspect - high) / 2 - slackY)
        val backs = keys.map { steady.fix[it].back() }
        val slot = take.strip.frame.centerX - 0.5f
        val wants = arrayOfNulls<Follow.Want>(n)
        var y = 0f
        if (star != null) {
            var top = Float.MAX_VALUE
            star.boxes.forEachIndexed { k, b ->
                val box = b ?: return@forEachIndexed
                val at = backs[k]
                val mid = at.px(box.centerX - 0.5f, (box.centerY - 0.5f) * aspect)
                // Zu breit für den Ausschnitt: dann wenigstens die Mitte
                val half = min(box.width / 2 * at.scale, 0.40f * across)
                val free = across / 2 - half - 0.04f * across
                // Ein ganzes Tier passt oft nicht hinein: Dann zählt, welcher Teil davon am schönsten ist
                val over = box.width / 2 * at.scale - 0.45f * across
                wants[keys[k]] = if (over > 0 && !star.head) Follow.Want(mid - over, mid + over, slot.coerceIn(mid - over, mid + over))
                else Follow.Want(mid - free, mid + free, slot.coerceIn(mid - min(free, 0.10f * across), mid + min(free, 0.10f * across)))
                top = min(top, at.py(box.centerX - 0.5f, (box.top - 0.5f) * aspect))
            }
            // Über dem Kopf bleibt Luft
            val heads = top - 0.05f * high + high / 2
            y = (if (near > 1f) (star.boxes.filterNotNull().map { (it.centerY - 0.5f) * aspect }.average().toFloat()) else 0f).coerceAtMost(heads)
        } else {
            // Niemand zu erkennen: Bewegt sich nur an einer Stelle etwas, schaut der Ausschnitt dorthin
            for (k in 1 until keys.size) {
                val between = steady.real(keys[k]).after(steady.real(keys[k - 1]).back())
                val s = Stir.of(small[keys[k - 1]].last(), small[keys[k]].last(), between)
                if (s.amount > 0.0012f && s.spread < 0.35f * across) backs[k].px(s.x, s.y).let { mid -> (0.28f * across).let { free -> wants[keys[k]] = Follow.Want(mid - free, mid + free, slot.coerceIn(mid - free / 2, mid + free / 2)) } }
            }
            if (wants.count { it != null } < 0.6f * (keys.size - 1)) wants.fill(null)
        }
        y = y.coerceIn(-roomY, roomY)
        val x = Follow.of(wants.toList(), -roomX..roomX, slot, fps)
        val rests = x.max() - x.min() < 1e-4f
        return (0 until n).map { i ->
            // Steht alles, fährt der Ausschnitt ganz langsam heran, sonst wirkt es wie ein Foto
            val k = if (rests) 1 - PUSH * i / n else 1f
            steady.fix[i].after(Pose(across * k, 0f, x[i], y))
        }
    }

    internal class Window(val from: Float, val until: Float, val worth: Float)

    companion object {
        /** Breite durch Höhe des Films. */
        const val RATIO = 9f / 16
        /** So viele Videos auf einmal, und so viele Sekunden davon werden angesehen. */
        const val MOST = 10
        const val WATCHED = 120f
        /** Kürzer ergibt es keine Stelle. */
        const val LEAST = 1f
        private const val LONGEST = 30f
        private const val CLOSE = 480
        private const val TRACK = 320
        private const val LOOK = 800
        private const val LOOK_ROLES = 640
        private const val THUMB = 270
        private const val EVERY = 0.125f
        private const val KEY = 0.18f
        private const val PUSH = 0.045f
        private const val JUDGED = 24
        private const val LIFE = 0.15f

        internal fun Drift.pose() = Pose(1 + a, b, x, y)

        /** Welche Stücke eines Videos angesehen werden: alles, oder gleichmäßig verteilt je vier Sekunden. Ganz am Rand wackelt es vom Drücken. */
        internal fun spans(seconds: Float, share: Float): List<Pair<Float, Float>> {
            val rim = min(0.25f, seconds * 0.05f)
            val all = seconds - 2 * rim
            if (all <= share) return listOf(rim to seconds - rim)
            val n = max(1, (share / PIECE).toInt())
            return (0 until n).map { i -> (rim + (all - PIECE) * (if (n == 1) 0.5f else i / (n - 1f))).let { it to it + PIECE } }
        }

        private const val PIECE = 4f

        /** Wie viele Sekunden jedes Video bekommt: kurze ganz, der Rest wird unter den langen geteilt. */
        fun shares(seconds: List<Float>, all: Float = WATCHED): List<Float> {
            val out = FloatArray(seconds.size)
            var left = all
            seconds.indices.sortedBy { seconds[it] }.forEachIndexed { k, i ->
                out[i] = min(seconds[i], left / (seconds.size - k))
                left -= out[i]
            }
            return out.toList()
        }

        /** Alle brauchbaren Stellen eines Videos, die sich nicht überschneiden, die beste zuerst. */
        internal fun windows(scan: Scan, hold: Float): List<Window> {
            val p = scan.peeks
            if (p.size < 4) return emptyList()
            // In einem sehr kurzen Video wird auch die Stelle kürzer
            val long = min(hold, p.last().second - p.first().second)
            if (long < LEAST) return emptyList()
            val all = p.indices.mapNotNull { i ->
                val end = p[i].second + long
                val j = p.indexOfLast { it.second <= end + 0.02f }
                if (j - i < 3 || p[j].second < end - 1.6f * EVERY) null else rate(p.subList(i, j + 1), crisp(p, i, j), scan.aspect)?.let { Window(p[i].second, min(end, p[j].second), it) }
            }.sortedByDescending { it.worth }
            val out = mutableListOf<Window>()
            for (w in all) if (out.none { it.from < w.until + 0.4f && w.from < it.until + 0.4f }) out += w
            return out
        }

        /** So scharf wird es rund um diese Stelle. Weiter weg oder nach einem Schnitt ist etwas anderes zu sehen, das lässt sich nicht vergleichen. */
        private fun crisp(p: List<Peek>, i: Int, j: Int): Float {
            var a = i
            while (a > 0 && !p[a].cut && p[a - 1].second > p[i].second - NEAR) a--
            var b = j
            while (b < p.lastIndex && !p[b + 1].cut && p[b + 1].second < p[j].second + NEAR) b++
            return (a..b).map { p[it].sharp }.sorted().let { it[(it.size * 0.9f).toInt().coerceAtMost(it.lastIndex)] }
        }

        private const val NEAR = 3f

        /** Wie gut diese Blicke zusammen sind; null = unbrauchbar. [crisp]: So scharf wird es in diesem Video. */
        internal fun rate(p: List<Peek>, crisp: Float, aspect: Float): Float? = if (p.drop(1).any { it.cut }) null else Rating(p, crisp, aspect).worth

        /** Wie viel sich an Farben und Licht von einem Blick zum nächsten ändert, 0..2. Ein Schnitt lag in echten Videos ab 0,65, ein verrissenes Bild meist unter 0,5. */
        internal fun jump(a: Sight, b: Sight): Float {
            fun ByteArray.sum() = sumOf { it.toInt() and 255 }.coerceAtLeast(1).toFloat()
            val x = a.colour.sum()
            val y = b.colour.sum()
            val same = a.colour.indices.sumOf { min((a.colour[it].toInt() and 255) / x, (b.colour[it].toInt() and 255) / y).toDouble() }.toFloat()
            return 1 - same + a.light.indices.sumOf { abs((a.light[it].toInt() and 255) - (b.light[it].toInt() and 255)) } / 255f / a.light.size
        }

        private const val CUT = 0.55f

        /** Was an einer Stelle gut und schlecht ist. */
        internal class Rating(p: List<Peek>, crisp: Float, aspect: Float) {
            private val vx: List<Float>
            private val vy: List<Float>

            init {
                // In Teilen der langen Seite je Sekunde
                val k = 1 / max(1f, aspect)
                val all = p.drop(1).zip(p) { b, a -> b.move?.let { m -> (k / max(0.01f, b.second - a.second)).let { m.x * it to m.y * it } } }.filterNotNull()
                vx = all.map { it.first }
                vy = all.map { it.second }
            }

            /** Anteil der Blicke, die sich nicht ausrichten lassen. */
            val lost = p.drop(1).count { it.move == null } / (p.size - 1f)
            val light = p.map { it.light }.average().toFloat()
            val shake = hypot(Steady.jitter(vx, 2f), Steady.jitter(vy, 2f))
            val drive = if (vx.isEmpty()) 0f else hypot(vx.average().toFloat(), vy.average().toFloat())
            val blur = ln(crisp / max(1f, p.map { it.sharp }.sorted()[p.size / 3])).coerceIn(0f, 2f)
            val stir = p.drop(1).map { it.stir }.average().toFloat()

            // Etwas Bewegung macht es lebendig, noch mehr davon nicht besser
            private val alive = (ln(1 + stir / 0.004f) / ln(8f)).coerceIn(0f, 1f)
            private val dark = ((0.2f - light) / 0.14f).coerceIn(0f, 1f)
            val worth = if (light < 0.06f || light > 0.95f || lost > 0.6f || shake > 0.45f || drive > 0.7f) null
            else 0.35f * alive - 0.9f * ((shake - 0.03f) / 0.2f).coerceIn(0f, 1.5f) - 0.5f * ((drive - 0.12f) / 0.4f).coerceIn(0f, 1f) - 0.35f * blur - 0.4f * dark - 0.6f * lost
        }

        /** Wählt die Stellen für den Film: aus jedem brauchbaren Video die beste, dann das Beste vom Rest, möglichst verschieden. */
        internal fun choose(takes: List<Take>, pace: Pace): Choice {
            if (takes.isEmpty()) return Choice(emptyList(), emptyList())
            val order = takes.sortedByDescending { it.worth }
            val bar = order.take(3).map { it.worth }.average().toFloat() - DROP
            val out = mutableListOf<Take>()
            fun near(a: Take, b: Take) = a.strip.near(b.strip)
            fun total() = out.sumOf { it.length.toDouble() }.toFloat()
            fun add(t: Take) = (total() + t.length <= LONGEST + 0.01f).also { if (it) out += t }
            // Erst eins je Video, das zeigt den ganzen Ausflug. Sieht es aus wie ein anderes, reicht das bessere
            for (t in order.distinctBy { it.film }) if (t.worth > bar && out.none { near(it, t) > SAME }) add(t)
            // Dann noch das Beste vom Rest, wenn es wirklich etwas Neues zeigt
            val left = (order - out.toSet()).toMutableList()
            val goal = max(if (pace == Pace.CALM) 12f else 10f, 1.35f * total())
            fun fresh(t: Take) = t.worth - VARIETY * ((out.maxOfOrNull { near(it, t) } ?: 0f) - 0.6f).coerceAtLeast(0f)
            // Und nicht immer wieder aus demselben Video
            fun List<Take>.next() = maxByOrNull { t -> fresh(t) - AGAIN * out.count { it.film == t.film } }
            while (total() < goal) {
                val next = left.filter { t -> out.none { near(it, t) > SAME } }.next()?.takeIf { fresh(it) > bar } ?: break
                left -= next
                if (!add(next)) break
            }
            // Reicht es nicht für einen richtigen Film, darf sich auch etwas ähneln
            while (total() < SHORTEST) add(left.filter { it.worth > bar - 0.3f }.next()?.also { left -= it } ?: break)
            val line = compareBy<Take>({ it.film }, { it.from })
            return Choice(out.sortedWith(line), left.filter { it.worth > bar - 0.3f }.take(SPARE).sortedWith(line))
        }

        private const val DROP = 0.45f
        private const val SAME = 0.92f
        private const val VARIETY = 1.2f
        private const val AGAIN = 0.15f
        private const val SHORTEST = 8f
        private const val SPARE = 4

        /** Die Aufnahmezeit, wie sie im Video steht: „20261224T101500.000Z“. Kameras ohne Uhr schreiben 1904 oder 1970, das zählt nicht. */
        fun clock(text: String?): Long? = Regex("""(\d{4})(\d\d)(\d\d)T(\d\d)(\d\d)(\d\d).*""").matchEntire(text.orEmpty())?.groupValues?.drop(1)?.map(String::toInt)?.let { (year, month, day, hour, min) ->
            if (year < 1980) null else runCatching { java.time.LocalDateTime.of(year, month, day, hour, min).toEpochSecond(java.time.ZoneOffset.UTC) }.getOrNull()
        }?.let { (it + text!!.substring(13, 15).toInt()) * 1000 }

        /**
         * In welcher Reihenfolge die Videos laufen: so, wie sie aufgenommen wurden. Fehlt bei einem die Zeit, bleibt es bei der Reihenfolge des Antippens,
         * denn halb sortiert wäre es ganz durcheinander.
         */
        fun order(times: List<Long?>): List<Int> = if (times.any { it == null }) times.indices.toList() else times.indices.sortedBy { times[it] }
    }
}

/** Was sich zwischen zwei Bildern rührt, wenn man die Kamerabewegung abzieht: wie viel, wo (von der Mitte aus, in Bildbreiten) und wie weit verstreut. */
internal class Stir(val amount: Float, val x: Float, val y: Float, val spread: Float) {
    companion object {
        fun of(a: LongShot.Companion.Gray, b: LongShot.Companion.Gray, move: Pose): Stir {
            val w = a.w
            val h = a.h
            val now = FloatArray(w * h) { -1f }
            var gain = 0f
            var n = 0
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val u = (x + 0.5f) / w - 0.5f
                val v = (y + 0.5f - h / 2f) / w
                val fx = (move.px(u, v) + 0.5f) * w - 0.5f
                val fy = move.py(u, v) * w + h / 2f - 0.5f
                val x0 = fx.toInt()
                val y0 = fy.toInt()
                if (fx < 0 || fy < 0 || x0 >= w - 1 || y0 >= h - 1) continue
                val kx = fx - x0
                val ky = fy - y0
                val i = y0 * w + x0
                val p = (b.v[i] * (1 - kx) + b.v[i + 1] * kx) * (1 - ky) + (b.v[i + w] * (1 - kx) + b.v[i + w + 1] * kx) * ky
                now[y * w + x] = p
                gain += p - a.v[y * w + x]
                n++
            }
            if (n == 0) return Stir(0f, 0f, 0f, 1f)
            gain /= n
            var sum = 0f
            var sx = 0f
            var sy = 0f
            var xx = 0f
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val i = y * w + x
                if (now[i] < 0) continue
                // An Kanten macht schon ein Hauch Versatz einen Unterschied, das ist keine Bewegung
                val edge = max(abs(a.v[i + 1] - a.v[i - 1]), abs(a.v[i + w] - a.v[i - w]))
                val d = max(0f, abs(now[i] - gain - a.v[i]) - 0.035f - 0.35f * edge)
                val u = (x + 0.5f) / w - 0.5f
                sum += d
                sx += d * u
                sy += d * (y + 0.5f - h / 2f) / w
                xx += d * u * u
            }
            if (sum <= 0f) return Stir(0f, 0f, 0f, 1f)
            val mx = sx / sum
            return Stir(sum / n, mx, sy / sum, kotlin.math.sqrt(max(0f, xx / sum - mx * mx)))
        }
    }
}

/** Das Motiv einer Stelle, verfolgt über mehrere Blicke: [boxes] je Blick, null = dort nicht zu sehen. [size]: seine Höhe im Bild, 0..1. */
internal class Star(val boxes: List<Frame?>, val size: Float, /** Es geht um ein Gesicht. */ val head: Boolean) {
    companion object {
        /** [seen]: was auf jedem Blick zu sehen war. [wide]: So breit ist der Ausschnitt, in Bildbreiten. [near]: Dort war das Motiv beim Aussuchen, es soll dasselbe bleiben. */
        fun of(seen: List<List<Role>>, wide: Float, near: Float? = null): Star? {
            val rows = mutableListOf<Pair<Role.Kind, Array<Frame?>>>()
            seen.forEachIndexed { k, roles ->
                for (r in roles.sortedByDescending { it.box.area }) {
                    val same = rows.filter { it.first == r.kind && it.second[k] == null }.maxByOrNull { close(it.second, k, r.box) }?.takeIf { close(it.second, k, r.box) > 0f }
                    (same ?: (r.kind to arrayOfNulls<Frame>(seen.size)).also { rows += it }).second[k] = r.box
                }
            }
            fun Array<Frame?>.share() = count { it != null } / seen.size.toFloat()
            fun Array<Frame?>.mean(of: (Frame) -> Float) = filterNotNull().map(of).average().toFloat()
            val real = rows.filter { it.second.share() > 0.45f }
            val heads = real.filter { it.first == Role.Kind.FACE }
            fun face(b: Array<Frame?>) = heads.any { h -> b.indices.count { k -> val f = h.second[k]; val body = b[k]; f != null && body != null && Scene.covered(f, body) > 0.6f } > 0.3f * seen.size }
            fun worth(kind: Role.Kind, b: Array<Frame?>): Float {
                // Wer sein Gesicht zeigt, zählt mehr; wer vom Bildrand abgeschnitten ist, weniger
                val whole = b.filterNotNull().count { it.left > 0.01f && it.right < 0.99f && it.top > 0.01f } / b.count { it != null }.toFloat()
                val same = if (near == null) 1f else 1.5f - min(1f, abs(b.mean { it.centerX } - near) / 0.3f)
                val middle = 1 - 0.5f * abs(b.mean { it.centerX } - 0.5f)
                return kind.weight * b.share() * min(0.6f, b.mean { it.height }) * (if (kind != Role.Kind.FACE && face(b)) 1.5f else 1f) * (0.5f + 0.5f * whole) * middle * same
            }
            val people = real.filter { it.first != Role.Kind.FACE }
            val main = (people.ifEmpty { real }).maxByOrNull { worth(it.first, it.second) } ?: return null
            // Ganz winzig ist kein Motiv, dann zählt das ganze Bild
            val size = main.second.mean { it.height }
            if (size < if (main.first == Role.Kind.FACE) 0.04f else 0.05f) return null
            val boxes = seen.indices.map { k ->
                val b = main.second[k]
                val group = real.filter { it !== main && it.first == main.first && it.second.mean { f -> f.height } > 0.6f * size }.mapNotNull { it.second[k] }
                val head = heads.mapNotNull { it.second[k] }.filter { h -> b == null || Scene.covered(h, b) > 0.6f }.maxByOrNull { it.area }
                val body = b ?: head ?: return@map null
                // Ist der Mensch breiter als der Ausschnitt, zählt sein Gesicht; sind mehrere nah beieinander, zählen alle
                if (body.width > 0.85f * wide) head?.let(::around) ?: body
                else group.sortedBy { abs(it.centerX - body.centerX) }.fold(body) { all, g -> Scene.union(all, g).takeIf { it.width < 0.85f * wide } ?: all }
            }
            return if (boxes.all { it == null }) null else Star(boxes, if (main.first == Role.Kind.FACE) min(1f, 4 * size) else size, heads.isNotEmpty())
        }

        /** Mit Haaren und etwas Luft. */
        private fun around(h: Frame) = Frame(h.left - 0.35f * h.width, h.top - 0.45f * h.height, 1.7f * h.width, 1.6f * h.height)

        /** Kann das dieselbe Figur sein wie zuletzt? > 0 = ja, je mehr, desto eher. */
        private fun close(row: Array<Frame?>, k: Int, b: Frame): Float {
            val at = (k - 1 downTo max(0, k - 4)).firstOrNull { row[it] != null } ?: return 0f
            val a = row[at]!!
            val away = hypot((a.centerX - b.centerX) / max(a.width, b.width), (a.centerY - b.centerY) / max(a.height, b.height))
            return 1 - away / (0.7f + 0.2f * (k - at))
        }
    }
}
