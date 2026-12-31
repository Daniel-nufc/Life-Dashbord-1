package app.blickwinkel.composer

import java.util.stream.Collectors
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Ein Stück des Videos, in dem es am Himmel schön knallt: die Bilder [from] bis [to], beide eingeschlossen. */
data class Burst(val from: Int, val to: Int, val worth: Float)

/**
 * Feuerwerk aus einem Video: Legt man alles übereinander, wird es weißer Matsch. Gesucht sind darum die ein bis drei kurzen Stücke,
 * in denen die Funken lange Linien ziehen, ohne dass etwas zuläuft. Am dunklen Himmel ist oft nichts Festes, woran sich
 * die Bilder ausrichten ließen; dann nimmt [still] nur das Zittern der Hand heraus, geschätzt an den Funken selbst.
 */
object Fireworks {
    /** So lange darf ein Stück sein, in Sekunden. */
    private val SPANS = floatArrayOf(0.5f, 0.9f, 1.5f)
    private const val MOST = 3

    /** Ab hier ist es sicher Feuerwerk. Darunter ist es sehr weit weg, sehr nah oder etwas anderes. */
    private const val SURE = 0.012f

    /** So viel vom Bild müssen Funken wenigstens treffen, und heller darf die Szene nicht sein. */
    private const val LEAST = 0.002f
    private const val DARK = 0.35f

    /** Auch bunt darf es im Ganzen nicht leuchten; gemessen am stärksten Farbkanal. */
    private const val VIVID = 0.5f

    /** So viele Stücke werden höchstens miteinander verglichen. */
    private const val TRIES = 24

    /** So viel Dunkles mit Umriss gegen Helles darf es höchstens sein, siehe [shapes]. */
    private const val SHAPES = 0.88f

    /** So klein wird gesucht. */
    private const val SIDE = 320

    /** [small]: Bilder in der Reihenfolge des Videos, [fps] davon je Sekunde. Das schönste Stück zuerst; leer = da leuchtet nichts auf.
     * [laid]: dieselben Bilder ausgerichtet, falls das ging. Sonst zöge bei wandernder Hand jede Laterne eine Linie wie ein Funke. */
    fun find(small: List<RgbImage>, fps: Float, laid: LongShot? = null): List<Burst> {
        if (small.size < 4 || vivid(small) > VIVID) return emptyList()
        val all = (laid?.aligned() ?: small).map { light(it, SIDE) }
        val safe = laid?.safe ?: Frame.FULL
        val w = all[0].w
        val h = all[0].h
        val usual = usual(all)
        if (usual.average() > DARK) return emptyList()
        // Straßenlaternen flimmern und wackeln: Erst was neben ihnen aufleuchtet, sind Funken
        val lamps = spread(usual, w, h, 2)
        val haze = LongShot.Companion.Gray(w, h, usual).blurred(5f).v

        // Am Rand fehlt durch das Ausrichten mal etwas, dort flackert es nur deshalb
        val inside = BooleanArray(w * h) { (it % w + 0.5f) / w in safe.left..safe.right && (it / w + 0.5f) / h in safe.top..safe.bottom }

        class Piece(val burst: Burst, val sparks: BooleanArray, val count: Int)
        val pieces = SPANS.flatMap { s ->
            val n = (s * fps).roundToInt().coerceIn(3, all.size)
            (0..all.size - n step max(1, (fps / 10).roundToInt())).map { it to n }
        }.distinct().toList().parallelStream().map { (from, n) ->
            val top = FloatArray(w * h)
            for (k in from until from + n) all[k].v.let { v -> for (i in top.indices) if (v[i] > top[i]) top[i] = v[i] }
            val wide = LongShot.Companion.Gray(w, h, top).blurred(5f).v
            val sparks = BooleanArray(w * h) { top[it] - wide[it] > 0.07f && top[it] - lamps[it] > 0.08f && inside[it] }
            val count = sparks.count { it }
            // Zugelaufen: breite helle Flecken statt Linien. Und Rauch, der nur den Himmel aufhellt
            var blob = 0
            var smoke = 0f
            for (i in top.indices) {
                if (wide[i] > 0.72f && top[i] - lamps[i] > 0.1f) blob++
                smoke += wide[i] - haze[i]
            }
            Piece(Burst(from, from + n - 1, (count - 1.5f * blob - 0.12f * max(0f, smoke)) / (w * h)), sparks, count)
        }.collect(Collectors.toList()).filter { it.count >= LEAST * w * h }.sortedByDescending { it.burst.worth }
        if (pieces.isEmpty() || shapes(pieces[0].burst.let { all.subList(it.from, it.to + 1) }) > SHAPES) return emptyList()

        val out = mutableListOf(pieces[0])
        val ground = marks(pieces[0].burst.let { all.subList(it.from, it.to + 1) })
        var tries = 0
        for (p in pieces) {
            if (p.burst.worth < max(SURE, 0.25f * pieces[0].burst.worth) || out.size == MOST) break
            // Noch eins nur, wenn es woanders knallt, sonst läuft es doch wieder zu
            if (out.all { o -> (p.burst.from > o.burst.to || p.burst.to < o.burst.from) && p.sparks.indices.count { p.sparks[it] && o.sparks[it] } < 0.2f * min(p.count, o.count) } &&
                tries++ < TRIES && same(ground, marks(p.burst.let { all.subList(it.from, it.to + 1) }))) out += p
        }
        return out.map { it.burst }
    }

    /**
     * Funken sind helle Punkte im Leeren. Straßen, Häuser und Leute haben auch dunkle Umrisse: Eine Autofahrt durch die Stadt
     * leuchtet genauso, ist aber kein Feuerwerk. 0 = nur helle Striche, 1 = gleich viel Dunkles wie Helles.
     */
    private fun shapes(part: List<LongShot.Companion.Gray>): Float {
        var dark = 0.0
        var bright = 1e-6
        for (g in part) {
            val a = g.blurred(1f).v
            val b = g.blurred(3f).v
            for (i in a.indices) (a[i] - b[i]).let { if (it > 0.01f) bright += it - 0.01f else if (it < -0.01f) dark += -it - 0.01f }
        }
        return (dark / bright).toFloat()
    }

    internal fun lights(small: List<RgbImage>) = small.map { light(it, SIDE) }

    /** Was an jeder Stelle meistens zu sehen ist; mit [part] unter 0,5 eher das Dunklere davon. */
    internal fun usual(all: List<LongShot.Companion.Gray>, part: Float = 0.5f): FloatArray {
        val w = all[0].w
        val some = (0 until all.size step max(1, all.size / 40)).map { all[it].v }
        val usual = FloatArray(w * all[0].h)
        IntStream.range(0, all[0].h).parallel().forEach { y ->
            val seen = FloatArray(some.size)
            for (i in y * w until (y + 1) * w) {
                for (k in some.indices) seen[k] = some[k][i]
                seen.sort()
                usual[i] = seen[(seen.size * part).toInt()]
            }
        }
        return usual
    }

    /** Wie kräftig es im Ganzen leuchtet, 0 bis 1, im üblichen Bild. */
    private fun vivid(small: List<RgbImage>) = (0 until small.size step max(1, small.size / 9)).map { k ->
        val px = small[k].pixels
        var sum = 0L
        for (i in px.indices step 7) sum += max(px[i] shr 16 and 255, max(px[i] shr 8 and 255, px[i] and 255))
        sum / ((px.size + 6) / 7 * 255f)
    }.sorted().let { it[it.size / 2] }

    /** Ob das wirklich Feuerwerk ist und nicht bloß irgendwo etwas blinkt. */
    fun sure(found: List<Burst>) = found.isNotEmpty() && found[0].worth >= SURE

    /** Ob man es wenigstens anbieten sollte. */
    fun maybe(found: List<Burst>) = found.isNotEmpty() && found[0].worth >= SURE / 2

    /** Was im unteren Drittel die ganze Zeit leuchtet: Fenster, Laternen, Lichter am Ufer. */
    private fun marks(part: List<LongShot.Companion.Gray>): FloatArray {
        val g = part[0]
        val top = g.h * 7 / 10
        val v = FloatArray(g.v.size)
        val seen = FloatArray(part.size)
        for (i in v.indices) {
            for (k in part.indices) seen[k] = part[k].v[i]
            seen.sort()
            v[i] = seen[seen.size / 4]
        }
        return fine(LongShot.Companion.Gray(g.w, g.h, v)).v.copyOfRange(top * g.w, v.size)
    }

    /** Ob die Kamera in beiden Stücken dasselbe zeigt. Nur Himmel passt immer; ist unten eine Stadt, muss sie an derselben Stelle stehen. */
    private fun same(a: FloatArray, b: FloatArray): Boolean {
        if (min(a.count { it > 0.05f }, b.count { it > 0.05f }) < 60) return true
        var both = 0f
        for (i in a.indices) both += a[i] * b[i]
        return both > 0.15f * sqrt(a.sumOf { (it * it).toDouble() } * b.sumOf { (it * it).toDouble() })
    }

    /** Nur die feinen hellen Punkte, ohne das breite Leuchten drumherum. */
    internal fun fine(g: LongShot.Companion.Gray) = g.blurred(4f).v.let { b -> LongShot.Companion.Gray(g.w, g.h, FloatArray(b.size) { max(0f, g.v[it] - b[it] - 0.03f) }) }

    /** Die Bilder der Stücke [parts], jedes für sich lückenlos hintereinander, so zurechtgerückt, dass sie sich übereinanderlegen lassen. */
    fun still(parts: List<List<RgbImage>>, onStep: (Float) -> Unit = {}): LongShot {
        val all = parts.flatten()
        // Ist genug Festes mit drauf, Häuser oder Lichter am Ufer, hält das am besten
        LongShot.of(all, onStep)?.takeIf { it.good.size >= 0.95f * all.size }?.let { return it }
        // Sonst jedes Stück für sich; stehen unten Lichter, rücken die Stücke danach noch zueinander
        val low = parts.map { p -> p.map { light(it, SIDE) }.let { g -> marks(g).let { LongShot.Companion.Gray(g[0].w, it.size / g[0].w, it) } } }
        return LongShot.laid(all, parts.flatMapIndexed { k, p ->
            val (dx, dy) = if (k == 0) 0f to 0f else step(low[0], low[k]) ?: (0f to 0f)
            shake(p).map { Drift(x = it.x + dx / low[0].w, y = it.y + dy / low[0].w) }
        })
    }

    /** Das Zittern je Bild. Was gleichmäßig wandert, bleibt: Das sind fallende Funken oder ein ruhiger Schwenk. */
    internal fun shake(part: List<RgbImage>): List<Drift> {
        val all = part.map { fine(light(it, SIDE)) }
        val x = FloatArray(all.size)
        val y = FloatArray(all.size)
        for (i in 1 until all.size) {
            val (dx, dy) = step(all[i - 1], all[i]) ?: (0f to 0f)
            x[i] = x[i - 1] + dx
            y[i] = y[i - 1] + dy
        }
        fun calm(v: FloatArray, i: Int): Float {
            // Die beste Gerade durch die Nachbarn, die nahen zählen mehr: So stimmt es auch am Anfang und am Ende
            var n = 0f
            var a = 0f
            var b = 0f
            var aa = 0f
            var ab = 0f
            for (k in max(0, i - 2 * CALM)..min(v.lastIndex, i + 2 * CALM)) {
                val d = (k - i).toFloat()
                val q = exp(-d * d / (2 * CALM * CALM))
                n += q
                a += q * d
                b += q * v[k]
                aa += q * d * d
                ab += q * d * v[k]
            }
            val det = n * aa - a * a
            return if (det < 1e-6f) v[i] else (aa * b - a * ab) / det
        }
        val w = all[0].w.toFloat()
        return all.indices.map { Drift(x = (x[it] - calm(x, it)) / w, y = (y[it] - calm(y, it)) / w) }
    }

    /** Über so viele Bilder gemittelt gilt eine Bewegung als gewollt. */
    private const val CALM = 7

    /** Wie weit [b] gegen [a] verrutscht ist, in Punkten, höchstens [reach]. Null, wenn die Funken nicht zusammenpassen. */
    internal fun step(a: LongShot.Companion.Gray, b: LongShot.Companion.Gray, reach: Int = REACH): Pair<Float, Float>? {
        val w = a.w
        val h = a.h
        val spots = a.v.indices.filter { a.v[it] > 0.05f && it % w in reach until w - reach && it / w in reach until h - reach }.let { s -> if (s.size > 6000) s.filterIndexed { k, _ -> k % (s.size / 6000 + 1) == 0 } else s }
        if (spots.size < 12) return null
        val n = 2 * reach + 1
        val fit = FloatArray(n * n)
        IntStream.range(0, n * n).parallel().forEach { k ->
            val d = (k / n - reach) * w + k % n - reach
            var sum = 0f
            for (i in spots) sum += a.v[i] * b.v[i + d]
            fit[k] = sum
        }
        val best = fit.indices.maxBy { fit[it] }
        val u = best % n
        val v = best / n
        val d = (v - reach) * w + u - reach
        val own = spots.sumOf { (a.v[it] * a.v[it]).toDouble() }
        val other = spots.sumOf { (b.v[it + d] * b.v[it + d]).toDouble() }
        if (u !in 1 until n - 1 || v !in 1 until n - 1 || fit[best] < 0.35f * sqrt(own * other)) return null
        // Zwischen den Punkten: Scheitel der Parabel
        fun peak(l: Float, m: Float, r: Float) = (l - 2 * m + r).let { if (abs(it) < 1e-9f) 0f else (0.5f * (l - r) / it).coerceIn(-0.5f, 0.5f) }
        return u - reach + peak(fit[best - 1], fit[best], fit[best + 1]) to v - reach + peak(fit[best - n], fit[best], fit[best + n])
    }

    private const val REACH = 9

    /** Graubild, die lange Seite [side] Punkte, Punkte gemittelt statt ausgelassen: Funken sind dünn. */
    private fun light(img: RgbImage, side: Int): LongShot.Companion.Gray {
        val f = min(1f, side / max(img.width, img.height).toFloat())
        val w = (img.width * f).roundToInt()
        val h = (img.height * f).roundToInt()
        val sum = FloatArray(w * h)
        val n = IntArray(w * h)
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val c = img.pixels[y * img.width + x]
            val i = y * h / img.height * w + x * w / img.width
            sum[i] += ((c shr 16 and 255) * 0.3f + (c shr 8 and 255) * 0.59f + (c and 255) * 0.11f) / 255
            n[i]++
        }
        return LongShot.Companion.Gray(w, h, FloatArray(w * h) { sum[it] / max(1, n[it]) })
    }

    internal fun LongShot.Companion.Gray.blurred(s: Float): LongShot.Companion.Gray {
        val r = (2.5f * s).roundToInt()
        val k = FloatArray(2 * r + 1) { exp(-(it - r) * (it - r) / (2 * s * s)) }.let { k -> val t = k.sum(); FloatArray(k.size) { k[it] / t } }
        val row = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) { var t = 0f; for (d in -r..r) t += k[d + r] * v[y * w + (x + d).coerceIn(0, w - 1)]; row[y * w + x] = t }
        val out = FloatArray(w * h)
        for (y in 0 until h) for (d in -r..r) { val from = (y + d).coerceIn(0, h - 1) * w; val q = k[d + r]; for (x in 0 until w) out[y * w + x] += q * row[from + x] }
        return LongShot.Companion.Gray(w, h, out)
    }

    /** Das Hellste im Umkreis von [r] Punkten. */
    private fun spread(v: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val row = FloatArray(w * h) { i -> var m = 0f; for (d in -r..r) m = max(m, v[i / w * w + (i % w + d).coerceIn(0, w - 1)]); m }
        return FloatArray(w * h) { i -> var m = 0f; for (d in -r..r) m = max(m, row[(i / w + d).coerceIn(0, h - 1) * w + i % w]); m }
    }
}
