package app.blickwinkel.composer

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Mit Wunderkerze oder Handylicht in die Luft schreiben: ein einziges helles Licht, das kreuz und quer wandert. Anders als beim
 * Feuerwerk zählt dann das ganze Video, denn „2027“ dauert ein paar Sekunden.
 */
object LightWriting {
    /** So hell ist das Licht wenigstens, und so viel heller als sonst an dieser Stelle. */
    private const val BRIGHT = 0.75f
    private const val MORE = 0.25f

    /** So weit um das Licht herum ist nur dessen Schein, gemessen an der langen Seite. */
    private const val NEAR = 0.12f

    /** Im Mittel heller als das ist es nicht Nacht. */
    private const val DAY = 0.4f

    /** Ab hier ist es ein Schritt und kein Flimmern. */
    private const val LONG = 0.008f

    /** So viele Bilder müssen sich ausrichten lassen, sonst fehlt am Ende eine Ziffer. */
    private const val WHOLE = 0.95f

    /** Wo das hellste neue Licht in jedem Bild ist, in Punkten; null = keins da. */
    class Path internal constructor(internal val at: List<Pair<Float, Float>?>, internal val side: Int) {
        private val seen = at.filterNotNull()

        /**
         * Ob da wirklich jemand schreibt: lange genug da, weit unterwegs, mit Kurven und ohne Sprünge. Eine Hand bewegt sich weiter,
         * wie sie gerade unterwegs war; Funken, Reklame und Autos leuchten mal hier, mal da. Und ein einzelnes Auto fährt nur geradeaus vorbei.
         */
        val writes: Boolean by lazy {
            val steps = at.zipWithNext().mapNotNull { (a, b) -> if (a == null || b == null) null else hypot(b.first - a.first, b.second - a.second) }
            // Wie weit es neben dem landet, was die Bewegung davor erwarten ließ, gemessen am Schritt selbst
            val off = at.windowed(3).mapNotNull { (a, b, c) ->
                if (a == null || b == null || c == null) return@mapNotNull null
                val step = hypot(c.first - b.first, c.second - b.second)
                if (step < LONG * side) null else hypot(c.first - 2 * b.first + a.first, c.second - 2 * b.second + a.second) / step
            }.sorted()
            if (seen.size < 0.4f * at.size || off.size < max(6f, 0.15f * at.size)) return@lazy false
            val way = steps.filter { it > LONG * side }.sum()
            val room = hypot(wide { it.first }, wide { it.second })
            off[off.size / 2] < 0.9f && way > 0.8f * side && way > 1.4f * room
        }

        /** So groß ist das Geschriebene, ohne die äußersten Stellen. */
        private fun wide(of: (Pair<Float, Float>) -> Float) = seen.map(of).sorted().let { it[it.size * 9 / 10] - it[it.size / 10] }

        /**
         * Wer zur Kamera schaut und ganz normal schreibt, schreibt im Bild von rechts nach links, also seitenverkehrt.
         */
        val backwards: Boolean by lazy {
            fun middle(p: List<Pair<Float, Float>>) = p.map { it.first }.sorted().let { it[it.size / 2] }
            val n = seen.size / 4
            n > 0 && middle(seen.takeLast(n)) < middle(seen.take(n)) - 0.4f * wide { it.first }
        }
    }

    /** [small]: Bilder in der Reihenfolge des Videos, am besten schon ausgerichtet. */
    fun find(small: List<RgbImage>, laid: LongShot? = null, onStep: () -> Unit = {}): Path? {
        if (small.size < LongShot.LEAST) return null
        val flat = laid?.takeIf { it.whole }?.aligned() ?: small
        val all = Fireworks.lights(flat)
        // Wer das Licht lange stillhält, bei dem gehört es zum Üblichen. Dann noch einmal gegen das Dunklere
        return USUAL.firstNotNullOfOrNull { part ->
            onStep()
            val usual = Fireworks.usual(all, part)
            // Am hellen Tag schreibt niemand mit Licht
            if (usual.average() > DAY) null else path(all, usual).takeIf { it.writes }
        }
    }

    private val USUAL = floatArrayOf(0.5f, 0.2f).toList()

    /** Der Weg des hellsten Lichts, auch wenn es nicht nach Schrift aussieht: sehr schnell geschrieben oder nur ein Punkt. */
    fun guess(small: List<RgbImage>) = Fireworks.lights(small).let { path(it, Fireworks.usual(it, USUAL.last())) }

    private val LongShot.whole get() = good.size >= WHOLE * count

    /** Alle Bilder in einer Lage, in der die Schrift ganz bleibt. */
    fun lay(small: List<RgbImage>, laid: LongShot?, path: Path, onStep: () -> Unit = {}) = laid?.takeIf { it.whole }?.filled() ?: still(small, path, onStep)

    private fun path(all: List<LongShot.Companion.Gray>, usual: FloatArray): Path {
        val w = all[0].w
        val side = max(w, all[0].h)
        return Path(all.map { g ->
            // Wo am meisten neues Licht zusammenkommt; ferne Fenster und einzelne Funken sind dagegen klein
            val more = LongShot.Companion.Gray(w, g.h, FloatArray(g.v.size) { max(0f, g.v[it] - usual[it] - 0.15f) })
            val glow = Fireworks.run { more.blurred(3f) }.v
            val top = glow.indices.maxBy { glow[it] }
            var sum = 0f
            var x = 0f
            var y = 0f
            var lit = false
            for (v in max(0, top / w - 8)..min(g.h - 1, top / w + 8)) for (u in max(0, top % w - 8)..min(w - 1, top % w + 8)) {
                val i = v * w + u
                if (g.v[i] > BRIGHT && g.v[i] - usual[i] > MORE) lit = true
                val q = more.v[i] * more.v[i]
                sum += q
                x += q * u
                y += q * v
            }
            if (lit) x / sum to y / sum else null
        }, side)
    }

    /**
     * Für Videos, die sich nicht Bild für Bild ausrichten lassen, weil außer dem Licht alles schwarz ist: Die paar festen Lampen im Hintergrund
     * reichen, um das Wackeln herauszunehmen. Ohne sie bleibt jedes Bild, wo es ist; im Schwarzen fällt das nicht auf.
     */
    internal fun still(small: List<RgbImage>, path: Path, onStep: () -> Unit = {}): LongShot {
        val all = Fireworks.lights(small)
        val w = all[0].w
        val h = all[0].h
        val at = path.at
        val far = NEAR * max(w, h)
        // Das Licht selbst darf nicht mitreden. Erst die Punkte suchen, dann ausblenden, sonst wird der Rand der Lücke zum Punkt
        fun hide(g: LongShot.Companion.Gray, k: Int) = at[k]?.let { p -> LongShot.Companion.Gray(w, h, FloatArray(w * h) { if (hypot(it % w - p.first, it / w - p.second) < far) 0f else g.v[it] }) } ?: g
        val fine = all.map { Fireworks.fine(it) }
        val rest = fine.mapIndexed { k, g -> hide(g, k) }
        fun moved(g: LongShot.Companion.Gray, dx: Int, dy: Int) = LongShot.Companion.Gray(w, h, FloatArray(w * h) { val x = it % w + dx; val y = it / w + dy; if (x in 0 until w && y in 0 until h) g.v[y * w + x] else 0f })
        // Erst von Bild zu Bild: So darf die Hand auch langsam weit wandern. Beide Male ist das Licht aus beiden Bildern ausgeblendet
        var off = rest.indices.runningFold(0f to 0f) { sum, k ->
            val step = if (k == 0) null else Fireworks.step(hide(rest[k - 1], k), hide(rest[k], k - 1))
            if (step == null) sum else sum.first + step.first to sum.second + step.second
        }.drop(1)
        // Dabei sammeln sich kleine Fehler an. Darum noch einmal jedes Bild gegen das, was in dieser Lage an jeder Stelle meistens zu sehen ist
        repeat(2) {
            onStep()
            val place = off.map { (x, y) -> x.roundToInt() to y.roundToInt() }
            val laid = rest.mapIndexed { k, g -> moved(g, place[k].first, place[k].second) }
            val fixed = LongShot.Companion.Gray(w, h, Fireworks.usual(laid))
            off = off.mapIndexed { k, old ->
                val (dx, dy) = place[k]
                // Verdeckt das Licht gerade eine Lampe, darf auch die Vorlage sie nicht zeigen
                val hole = at[k]?.let { p -> LongShot.Companion.Gray(w, h, FloatArray(w * h) { if (hypot(it % w + dx - p.first, it / w + dy - p.second) < far) 0f else fixed.v[it] }) } ?: fixed
                Fireworks.step(hole, laid[k], 5)?.let { dx + it.first to dy + it.second } ?: old
            }
        }
        // Ein einzelner Ausrutscher ist kein Wackeln
        fun calm(i: Int, of: (Pair<Float, Float>) -> Float) = (max(0, i - 2)..min(off.lastIndex, i + 2)).map { of(off[it]) }.sorted().let { it[it.size / 2] }
        return LongShot.laid(small, off.indices.map { i -> Drift(x = calm(i) { it.first } / w, y = calm(i) { it.second } / w) })
    }
}
