package app.blickwinkel.composer

import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Bewegungsbild aus einem kurzen Video, aus der Hand: ein Foto, auf dem die Figur mehrmals nacheinander zu sehen ist.
 *
 * [LongShot] legt die Bilder aufeinander. Was von dem abweicht, was meistens an einer Stelle zu sehen ist, bewegt sich; verfolgt wird
 * der Fleck, der am weitesten kommt. Ein echtes Einzelbild bleibt der Untergrund, die anderen Figuren kommen dazu. So bleibt der Rest
 * scharf und jeder Schatten, wo er war.
 *
 * Erst alle Bilder klein ([of]), danach nur die gewählten noch einmal groß durch [Print].
 */
class MotionShot private constructor(private val small: List<RgbImage>, private val long: LongShot, private val tones: Map<Int, Tone>, private val limit: FloatArray, internal val path: List<Figure>) {
    /** Höchstens so viele Figuren, und so viel dürfen zwei sich überdecken. */
    enum class Amount(internal val most: Int, internal val over: Float) { FEW(3, 0.05f), SOME(5, 0.12f), MANY(9, 0.2f) }

    /** Warum es nicht geht: zu kurz, zu verwackelt, nichts bewegt sich, es bleibt auf der Stelle, alles bewegt sich. */
    enum class Trouble { SHORT, SHAKY, STILL, PLACE, BUSY }

    class Result internal constructor(val shot: MotionShot?, val trouble: Trouble?)

    val width = long.width
    val height = long.height
    private val chosen = HashMap<Amount, List<Figure>>()

    @Synchronized
    internal fun choice(amount: Amount) = chosen.getOrPut(amount) { choose(path, amount.most, amount.over) }

    /** So viele Figuren werden es wirklich: Mehr passen manchmal nicht nebeneinander. */
    fun count(amount: Amount) = choice(amount).size

    /** Welche Bilder [Print] dafür braucht. */
    fun needs(amount: Amount) = choice(amount).let { f -> (f + behind(f)).map { it.frame }.distinct().sorted() }

    /** Der Untergrund: das gewählte Bild, das am wenigsten gerückt werden muss, sonst fehlt am Rand etwas. */
    private fun base(figures: List<Figure>) = figures.minBy { abs(it.frame - small.size / 2) }

    /** Zeigt, was hinter der Figur im Untergrund liegt. */
    private fun behind(figures: List<Figure>) = base(figures).let { base -> path.filter { it !== base }.minBy { f -> shared(f, base) * 1000f + abs(f.frame - base.frame) / 1000f } }

    fun preview(amount: Amount): RgbImage {
        val p = Print(amount, width, height)
        p.needs.forEach { p.add(it, small[it].pixels) }
        return p.image()
    }

    /** Setzt das Foto in voller Größe zusammen. Es braucht nur die Bilder aus [needs], in beliebiger Reihenfolge und immer nur eins im Speicher. */
    inner class Print(amount: Amount, val width: Int, val height: Int) {
        private val figures = choice(amount)

        private val base = base(figures)
        private val behind = behind(figures)
        val needs = needs(amount)

        private inner class Cut(val x: Int, val y: Int, val w: Int, val h: Int, val px: IntArray) {
            fun at(x: Int, y: Int) = px[y * w + x]
        }

        private var ground: IntArray? = null
        private var plate: Cut? = null
        private val cuts = HashMap<Int, Cut>()

        /** [index]: das wievielte Bild von denen aus [of]. */
        fun add(index: Int, px: IntArray) {
            require(px.size == width * height)
            if (index !in needs) return
            val laid = lay(long, index, px, width, height)
            val tone = tones.getValue(index)
            val to = tones.getValue(base.frame)
            fun cut(f: Figure): Cut {
                val x0 = ((f.left - EDGE) * width / this@MotionShot.width).coerceIn(0, width - 1)
                val y0 = ((f.top - EDGE) * height / this@MotionShot.height).coerceIn(0, height - 1)
                val x1 = ((f.right + EDGE + 1) * width / this@MotionShot.width).coerceIn(x0 + 1, width)
                val y1 = ((f.bottom + EDGE + 1) * height / this@MotionShot.height).coerceIn(y0 + 1, height)
                val w = x1 - x0
                return Cut(x0, y0, w, y1 - y0, IntArray(w * (y1 - y0)) { i -> tint(laid[(y0 + i / w) * width + x0 + i % w], tone, to) })
            }
            figures.find { it.frame == index }?.let { cuts[index] = cut(it) }
            if (index == behind.frame) plate = cut(base)
            if (index == base.frame) ground = laid
        }

        /** Fertig, ohne den lückenhaften Rand. */
        fun image(): RgbImage {
            val out = checkNotNull(ground)
            val hole = checkNotNull(plate)
            // Wie es ohne die Figur im Untergrund aussähe; daran zeigt sich, was an den anderen Figuren wirklich neu ist
            val empty = out.copyOf()
            Cover(base, 4).let { c -> each(hole) { x, y, i -> if (hole.at(x, y) != 0) empty[i] = mix(hole.at(x, y), empty[i], smooth(c.near(hole.x + x, hole.y + y) * 1.6f)) } }
            val own = cover(base, cuts.getValue(base.frame), empty) { 1f }
            // Der Reihe nach, so liegt die spätere vorn. Die Figur des Untergrunds ist schon da, frühere kommen hinter sie
            val taken = ByteArray(out.size)
            each(hole) { x, y, i -> taken[i] = (own[y * hole.w + x] * 100).toInt().toByte() }
            for (f in figures) if (f !== base) {
                val c = cuts.getValue(f.frame)
                val k = cover(f, c, empty) { i -> taken[i] / 100f }
                each(c) { x, y, i ->
                    val behind = f.frame < base.frame && x + c.x in hole.x until hole.x + hole.w && y + c.y in hole.y until hole.y + hole.h
                    val a = k[y * c.w + x] * if (behind) 1 - own[(y + c.y - hole.y) * hole.w + x + c.x - hole.x] else 1f
                    if (c.at(x, y) != 0) out[i] = mix(c.at(x, y), out[i], a)
                    taken[i] = max(taken[i].toInt(), (a * 100).toInt()).toByte()
                }
            }
            return trim(out)
        }

        private inline fun each(c: Cut, step: (Int, Int, Int) -> Unit) {
            for (y in 0 until c.h) for (x in 0 until c.w) step(x, y, (c.y + y) * width + c.x + x)
        }

        /** Die Maske einer Figur aus dem kleinen Bild, weich vergrößert. */
        private inner class Cover(f: Figure, by: Int) {
            private val sw = this@MotionShot.width
            private val sh = this@MotionShot.height
            private val v = soft(f.mask, sw, sh, by)
            fun near(x: Int, y: Int) = read(v, x, y)
        }

        /** Liest eine Karte des kleinen Bildes an einer Stelle des großen. */
        private fun read(v: FloatArray, x: Int, y: Int): Float {
            val sw = this@MotionShot.width
            val sh = this@MotionShot.height
            val fx = ((x + 0.5f) * sw / width - 0.5f).coerceIn(0f, sw - 1.001f)
            val fy = ((y + 0.5f) * sh / height - 0.5f).coerceIn(0f, sh - 1.001f)
            val x0 = fx.toInt()
            val y0 = fy.toInt()
            val kx = fx - x0
            val ky = fy - y0
            val i = y0 * sw + x0
            return (v[i] * (1 - kx) + v[i + 1] * kx) * (1 - ky) + (v[i + sw] * (1 - kx) + v[i + sw + 1] * kx) * ky
        }

        /**
         * Wie deckend die Figur an jeder Stelle ist: so viel, wie sie sich vom leeren Untergrund [empty] abhebt. Wo beide gleich aussehen,
         * ist es egal, und Schatten laufen von selbst weich aus. Liegt schon eine andere Figur darunter ([taken]), deckt das Innere ganz,
         * und der Rand wird enger, sonst käme ein Saum vom Hintergrund mit.
         */
        private fun cover(f: Figure, c: Cut, empty: IntArray, taken: (Int) -> Float): FloatArray {
            val inside = Cover(f, -3)
            val near = Cover(f, 3)
            val apart = FloatArray(c.w * c.h) { i -> far(c.px[i], empty[(c.y + i / c.w) * width + c.x + i % c.w]) }
            val sharp = apart.copyOf()
            val r = max(1, (0.75f * width / this@MotionShot.width).roundToInt())
            blur(apart, c.w, c.h, r)
            val out = FloatArray(c.w * c.h) { i ->
                val x = c.x + i % c.w
                val y = c.y + i / c.w
                val most = min(MOST, read(limit, x, y))
                val new = smooth(near.near(x, y) * 1.6f) * smooth((apart[i] / most - 0.25f) / 0.9f)
                val under = taken(y * width + x)
                max(new * (1 - under * (1 - smooth((sharp[i] / most - 0.6f) / 1.2f))), under * smooth(inside.near(x, y) * 2 - 1))
            }
            blur(out, c.w, c.h, max(1, r / 2))
            return out
        }

        private fun trim(px: IntArray): RgbImage {
            var l = 0
            var t = 0
            var r = width - 1
            var b = height - 1
            fun column(x: Int) = (t..b).count { px[it * width + x] == 0 } / (b - t + 1f)
            fun row(y: Int) = (l..r).count { px[y * width + it] == 0 } / (r - l + 1f)
            while (r - l > width / 2 && b - t > height / 2) {
                // Immer die Seite einrücken, an der am meisten fehlt
                val bad = listOf(column(l), row(t), column(r), row(b))
                val worst = bad.max()
                if (worst == 0f) break
                when (bad.indexOf(worst)) { 0 -> l++; 1 -> t++; 2 -> r--; else -> b-- }
            }
            val w = r - l + 1
            return RgbImage(w, b - t + 1, IntArray(w * (b - t + 1)) { 255 shl 24 or px[(t + it / w) * width + l + it % w] })
        }
    }

    /** Helligkeit und Farbe eines Bildes gegenüber dem Hintergrund, je Kanal Faktor und Versatz. */
    internal class Tone(val gain: FloatArray = floatArrayOf(1f, 1f, 1f), val lift: FloatArray = FloatArray(3))

    /** Die Figur in einem der Bilder. [mask]: 1 = gehört dazu; [left] bis [bottom] umschließen sie. */
    internal class Figure(val frame: Int, val mask: ByteArray, val bits: LongArray, val area: Int, val x: Float, val y: Float, val left: Int, val top: Int, val right: Int, val bottom: Int) {
        /** Wie gut man sie erkennt, 0..1. */
        var worth = 1f

        /** Wie weit sie seit dem Anfang gekommen ist, in Bildpunkten. */
        var way = 0f

        val size get() = sqrt(((right - left + 1) * (bottom - top + 1)).toFloat())
    }

    /** Ein Fleck, der in einem Bild vom Hintergrund abweicht. */
    private class Spot(val frame: Int, val label: Int, val area: Int, val x: Float, val y: Float, val box: IntArray, /** Mittlere Farbe. */ val colour: Int) {
        val size = sqrt(((box[2] - box[0] + 1) * (box[3] - box[1] + 1)).toFloat())
        var best = 0f
        var from: Spot? = null
        var used = false
    }

    companion object {
        /** So viele Punkte Luft bleiben um eine Figur, gemessen im kleinen Bild. */
        private const val EDGE = 7

        /** Aus so vielen Bildern höchstens entsteht der Hintergrund. */
        private const val VOICES = 61

        /** Ab diesem Unterschied zählt eine ruhige Stelle als verändert, und mehr als [MOST] muss es nirgends sein. */
        private const val CALM = 13f
        private const val MOST = 48f

        fun of(small: List<RgbImage>, onStep: (Float) -> Unit = {}): Result {
            if (small.size < LongShot.LEAST) return Result(null, Trouble.SHORT)
            val long = LongShot.of(small) { onStep(0.7f * it) } ?: return Result(null, Trouble.SHAKY)
            val w = long.width
            val h = long.height
            val good = long.good
            val laid = good.mapIndexed { k, i -> lay(long, i, small[i].pixels, w, h).also { onStep(0.7f + 0.05f * (k + 1) / good.size) } }
            val tones = good.associateWith { Tone() }
            var back = middle(laid, w * h)
            // Regelt die Kamera die Helligkeit nach, sähe sonst alles nach Bewegung aus
            laid.forEachIndexed { k, px ->
                tune(px, back, tones.getValue(good[k]))
                IntStream.range(0, px.size).parallel().forEach { px[it] = tint(px[it], tones.getValue(good[k])) }
                onStep(0.75f + 0.05f * (k + 1) / good.size)
            }
            back = middle(laid, w * h)
            onStep(0.82f)
            // Stand die Figur lange still, steckt sie selbst im Hintergrund: Dann dort nachsehen, wo sie weg ist
            var limit = limit(laid, back, w, h)
            var maps = islands(laid, back, limit, w, h)
            if (repair(laid, maps, back, w, h)) {
                // Erst weg mit den alten Karten: Beide zusammen passen bei langen Videos kaum in den Speicher
                maps = emptyList()
                onStep(0.87f)
                limit = limit(laid, back, w, h)
                maps = islands(laid, back, limit, w, h)
            }
            onStep(0.92f)
            val moving = maps.map { m -> m.label.count { it > 0 } / (w * h).toFloat() }.sorted()[maps.size / 2]
            if (moving > 0.45f) return Result(null, Trouble.BUSY)
            val all = follow(maps, good, w, h) ?: return Result(null, if (maps.count { it.spots.isNotEmpty() } > maps.size / 2) Trouble.PLACE else Trouble.STILL)
            // Wo es rundherum ständig zappelt, steckt der Rest der Figur im Hintergrund: Sie steht dort, und die Maske zeigt nur einen Zipfel
            val calm = limit.sorted()[limit.size / 2]
            val wild = all.map { (around(it, limit, w, h) - CALM) / max(4f, calm - CALM) }
            if (wild.sorted()[wild.size / 2] > 6f) return Result(null, Trouble.PLACE)
            val path = all.filterIndexed { i, _ -> wild[i] < 6f }
            if (path.size < 4) return Result(null, Trouble.PLACE)
            // Wer weit läuft und doch nirgends hinkommt, turnt auf der Stelle oder ist ein Ast im Wind
            fun wide(v: (Figure) -> Float) = path.map(v).sorted().let { it[(0.95f * (it.size - 1)).roundToInt()] - it[(0.05f * (it.size - 1)).roundToInt()] }
            if (path.last().way - path[0].way > 4.5f * hypot(wide { it.x }, wide { it.y })) return Result(null, Trouble.PLACE)
            path.forEach { it.worth = worth(it, laid[good.indexOf(it.frame)], w, h) }
            val size = path.map { it.area }.sorted()[path.size / 2]
            path.forEach { f -> f.worth -= min(0.5f, 0.6f * abs(ln(f.area / size.toFloat()))) }
            onStep(1f)
            val shot = MotionShot(small, long, tones, limit, path)
            return if (shot.count(Amount.MANY) < 2) Result(null, Trouble.PLACE) else Result(shot, null)
        }

        /** Das Bild in der Lage des mittleren. Wo es nichts zeigt, steht 0; echtes Schwarz ist um eins heller, damit man beides unterscheiden kann. */
        private fun lay(long: LongShot, index: Int, px: IntArray, w: Int, h: Int): IntArray {
            val lifted = IntArray(px.size) { i -> px[i].let { p -> max(1, p ushr 16 and 255) shl 16 or (max(1, p ushr 8 and 255) shl 8) or max(1, p and 255) } }
            val out = long.Stack(LongShot.Kind.SOFT, w, h).apply { add(index, lifted) }.result()
            for (i in out.indices) if (out[i] and 0xFFFFFF == 0) out[i] = 0
            return out
        }

        /** Je Bildpunkt und Kanal das, was meistens zu sehen ist. */
        internal fun middle(all: List<IntArray>, n: Int, only: ((Int, Int) -> Boolean)? = null): IntArray {
            val step = max(1, (all.size + VOICES - 1) / VOICES)
            val some = all.indices.step(step).toList()
            val out = IntArray(n)
            IntStream.range(0, n).parallel().forEach { i ->
                val v = IntArray(some.size)
                var count = 0
                for (k in some) if (all[k][i] != 0 && (only == null || only(k, i))) v[count++] = all[k][i]
                if (count == 0) return@forEach
                val s = IntArray(count)
                fun mid(shift: Int): Int {
                    for (k in 0 until count) s[k] = v[k] ushr shift and 255
                    s.sort()
                    return s[count / 2]
                }
                out[i] = 255 shl 24 or (mid(16) shl 16) or (mid(8) shl 8) or mid(0)
            }
            return out
        }

        /** Gerade durch die Punkte „hier so hell, im Hintergrund so hell“; was sich bewegt, zählt dabei nicht. */
        internal fun tune(px: IntArray, back: IntArray, tone: Tone) {
            for (c in 0..2) {
                val shift = 16 - 8 * c
                var a = 1f
                var b = 0f
                for (round in 0 until 5) {
                    val near = floatArrayOf(60f, 40f, 25f, 15f, 12f)[round]
                    var n = 0.0
                    var x = 0.0
                    var y = 0.0
                    var xx = 0.0
                    var xy = 0.0
                    for (i in px.indices step 3) {
                        if (px[i] == 0 || back[i] == 0) continue
                        val p = (px[i] ushr shift and 255).toDouble()
                        val q = (back[i] ushr shift and 255).toDouble()
                        // Ausgebranntes und Schwarzes sagt nichts
                        if (p < 4 || p > 250 || q < 4 || q > 250 || abs(a * p + b - q) > near) continue
                        n++
                        x += p
                        y += q
                        xx += p * p
                        xy += p * q
                    }
                    if (n < px.size / 60) break
                    // Etwas Halt, damit eine einfarbige Wand keine wilden Werte gibt
                    val hold = 40 * n
                    val s = xx - x * x / n
                    a = ((xy - x * y / n + hold) / (s + hold)).toFloat().coerceIn(0.5f, 2f)
                    b = ((y - a * x) / n).toFloat()
                }
                tone.gain[c] = a
                tone.lift[c] = b
            }
        }

        internal fun tint(p: Int, from: Tone, to: Tone? = null): Int {
            if (p == 0) return 0
            fun one(c: Int): Int {
                val v = from.gain[c] * (p ushr (16 - 8 * c) and 255) + from.lift[c]
                return (if (to == null) v else (v - to.lift[c]) / to.gain[c]).roundToInt().coerceIn(1, 255)
            }
            return 255 shl 24 or (one(0) shl 16) or (one(1) shl 8) or one(2)
        }

        /** Wie verschieden zwei Farben sind; Helles und Buntes zählt zusammen. */
        internal fun far(p: Int, q: Int): Float {
            if (p == 0 || q == 0) return 0f
            val r = (p ushr 16 and 255) - (q ushr 16 and 255)
            val g = (p ushr 8 and 255) - (q ushr 8 and 255)
            val b = (p and 255) - (q and 255)
            return sqrt((r * r + g * g + b * b) / 2f)
        }

        /** Ab wann eine Abweichung zählt: Wo es rauscht, flimmert oder Blätter wehen, muss sie größer sein. */
        private fun limit(laid: List<IntArray>, back: IntArray, w: Int, h: Int): FloatArray {
            val step = max(1, (laid.size + VOICES - 1) / VOICES)
            val some = laid.indices.step(step).toList()
            val out = FloatArray(w * h)
            IntStream.range(0, w * h).parallel().forEach { i ->
                val s = FloatArray(some.size)
                var n = 0
                for (k in some) if (laid[k][i] != 0) s[n++] = far(laid[k][i], back[i])
                if (n > 0) out[i] = s.copyOf(n).also { it.sort() }[n / 2]
            }
            blur(out, w, h, 2)
            for (i in out.indices) out[i] = CALM + 3.5f * out[i]
            return out
        }

        /** [label]: zu welchem Fleck ein Punkt gehört, 0 = keiner. [hint]: 2 = hebt sich ab, wenn man unruhige Stellen nicht strenger prüft, 1 = nur ein bisschen. */
        private class Marks(val label: IntArray, val hint: ByteArray, val spots: List<Spot>)

        /** Wie sehr sich jede Stelle vom Hintergrund abhebt. */
        private fun strength(px: IntArray, back: IntArray, w: Int, h: Int): FloatArray {
            val d = FloatArray(w * h)
            IntStream.range(0, h).parallel().forEach { y ->
                for (x in 0 until w) {
                    val i = y * w + x
                    if (px[i] == 0) continue
                    // Eine Kante, die um einen halben Punkt danebenliegt, ist keine Bewegung: Verglichen wird mit der ähnlichsten Stelle daneben
                    var least = Float.MAX_VALUE
                    for (v in max(0, y - 1)..min(h - 1, y + 1)) for (u in max(0, x - 1)..min(w - 1, x + 1)) {
                        val q = back[v * w + u]
                        if (q != 0) least = min(least, far(px[i], q))
                    }
                    if (least < Float.MAX_VALUE) d[i] = least
                }
            }
            blur(d, w, h, 1)
            return d
        }

        /** Alle Flecken je Bild. Was sich dauernd rührt, ist keine Figur, sondern ein Baum oder ein Muster, das nicht genau aufeinanderliegt. */
        private fun islands(laid: List<IntArray>, back: IntArray, limit: FloatArray, w: Int, h: Int): List<Marks> {
            // Als Byte, sonst brauchen die Karten aller Bilder zu viel Speicher
            val all = laid.map { px -> strength(px, back, w, h).let { d -> ByteArray(w * h) { min(127, (d[it] / 2).roundToInt()).toByte() } } }
            val busy = FloatArray(w * h) { i -> all.count { 2 * it[i] > 0.8f * min(MOST, limit[i]) } / all.size.toFloat() }
            blur(busy, w, h, 1)
            return laid.mapIndexed { k, px ->
                val d = all[k]
                marks(px, w, h, FloatArray(w * h) { 2 * d[it] / limit[it] }, ByteArray(w * h) { i -> (2 * d[i] / min(MOST, limit[i])).let { if (busy[i] > 0.45f) 0 else if (it > 0.8f) 2 else if (it > 0.5f) 1 else 0 } })
            }
        }

        private fun marks(px: IntArray, w: Int, h: Int, d: FloatArray, hint: ByteArray): Marks {
            val on = ByteArray(w * h) { if (d[it] > 0.8f && hint[it] > 0) 1 else 0 }
            // Zusammenhängend ist auch, was nur ein schmaler Spalt trennt
            val wide = grow(on, w, h, 3)
            val label = IntArray(w * h)
            val spots = mutableListOf<Spot>()
            val stack = IntArray(w * h)
            var next = 0
            for (start in wide.indices) {
                if (wide[start] == 0.toByte() || label[start] != 0) continue
                next++
                var top = 0
                stack[top++] = start
                label[start] = next
                var area = 0
                var strong = 0
                var sx = 0.0
                var sy = 0.0
                val sum = IntArray(3)
                val box = intArrayOf(w, h, 0, 0)
                while (top > 0) {
                    val i = stack[--top]
                    val x = i % w
                    val y = i / w
                    if (on[i] > 0) {
                        area++
                        if (d[i] > 1.5f) strong++
                        sx += x
                        sy += y
                        for (c in 0..2) sum[c] += px[i] ushr (16 - 8 * c) and 255
                        box[0] = min(box[0], x)
                        box[1] = min(box[1], y)
                        box[2] = max(box[2], x)
                        box[3] = max(box[3], y)
                    }
                    fun go(j: Int) {
                        if (wide[j] > 0 && label[j] == 0) {
                            label[j] = next
                            stack[top++] = j
                        }
                    }
                    if (x > 0) go(i - 1)
                    if (x < w - 1) go(i + 1)
                    if (y > 0) go(i - w)
                    if (y < h - 1) go(i + w)
                }
                if (area >= max(16, w * h / 6000) && strong >= area / 8) spots += Spot(-1, next, area, (sx / area).toFloat(), (sy / area).toFloat(), box, 255 shl 24 or (sum[0] / area shl 16) or (sum[1] / area shl 8) or sum[2] / area)
            }
            val real = BooleanArray(next + 1)
            spots.forEach { real[it.label] = true }
            for (i in label.indices) if (on[i] == 0.toByte() || !real[label[i]]) label[i] = 0
            return Marks(label, hint, spots)
        }

        /**
         * Ein Fleck, dessen Umriss im Hintergrund als Kante zu sehen ist, im Bild aber nicht, ist ein Loch: Dort steht jemand im Hintergrund,
         * der im Bild schon weg ist. Zeigen das genug Bilder, liefern sie den Hintergrund an dieser Stelle.
         */
        private fun repair(laid: List<IntArray>, maps: List<Marks>, back: IntArray, w: Int, h: Int): Boolean {
            val holes = maps.mapIndexed { k, m ->
                val hole = BooleanArray(m.label.max() + 1)
                val here = FloatArray(hole.size)
                val there = FloatArray(hole.size)
                val n = IntArray(hole.size)
                for (y in 3 until h - 3) for (x in 3 until w - 3) {
                    val i = y * w + x
                    val l = m.label[i]
                    if (l == 0) continue
                    for (o in intArrayOf(1, -1, w, -w)) if (m.label[i + o] == 0) {
                        val q = i + 3 * o
                        val p = i - o
                        if (m.label[q] != 0 || laid[k][q] == 0 || laid[k][p] == 0) continue
                        here[l] += far(laid[k][p], laid[k][q])
                        there[l] += far(back[p], back[q])
                        n[l]++
                    }
                }
                for (l in hole.indices) hole[l] = n[l] > 8 && there[l] > 10 * n[l] && there[l] > 1.4f * here[l]
                hole
            }
            val votes = IntArray(w * h)
            maps.forEachIndexed { k, m -> for (i in votes.indices) if (holes[k][m.label[i]]) votes[i]++ }
            val need = max(3, laid.size / 12)
            val on = ByteArray(w * h) { if (votes[it] >= need) 1 else 0 }
            if (on.none { it > 0 }) return false
            val wide = grow(on, w, h, 2)
            // Am Saum zählen dieselben Bilder mit wie innen
            val near = maps.mapIndexed { k, m -> grow(ByteArray(w * h) { if (holes[k][m.label[it]]) 1 else 0 }, w, h, 2) }
            val fresh = middle(laid, w * h) { k, i -> wide[i] > 0 && near[k][i] > 0 }
            for (i in back.indices) if (wide[i] > 0 && fresh[i] != 0) back[i] = fresh[i]
            return true
        }

        /** Der Fleck, der am weitesten kommt, durch alle Bilder verfolgt. Null, wenn sich nichts vom Fleck bewegt. */
        private fun follow(maps: List<Marks>, good: List<Int>, w: Int, h: Int): List<Figure>? {
            val all = maps.mapIndexed { k, m -> m.spots.map { Spot(k, it.label, it.area, it.x, it.y, it.box, it.colour) } }
            var most = 0f
            var best: List<Spot>? = null
            for (turn in 0 until 6) {
                var end: Spot? = null
                for (k in all.indices) for (s in all[k]) {
                    s.best = 0f
                    s.from = null
                    if (s.used) continue
                    val worth = sqrt(s.area.toFloat())
                    s.best = worth
                    for (gap in 1..4) for (p in all.getOrNull(k - gap).orEmpty()) {
                        if (p.used) continue
                        val far = hypot(p.x - s.x, p.y - s.y) / (gap * (p.size + s.size) / 2)
                        val other = abs(ln(p.area / s.area.toFloat()))
                        val tint = far(p.colour, s.colour)
                        // Etwas Großes springt nicht von Bild zu Bild, ein kleiner Ball schon
                        val shape = 2 * abs(ln(p.size / s.size))
                        if (far > 0.5f + 60f / (p.size + s.size) || other > 1.1f || shape > 1.1f || tint > 45) continue
                        val cost = min(worth, sqrt(p.area.toFloat())) * (0.4f * far + 0.4f * other + 0.3f * shape + tint / 50 + 0.15f * (gap - 1))
                        val sum = p.best + worth - cost
                        if (sum > s.best) {
                            s.best = sum
                            s.from = p
                        }
                    }
                    if (end == null || s.best > end.best) end = s
                }
                val run = generateSequence(end ?: break) { it.from }.toList().reversed()
                run.forEach { it.used = true }
                if (run.size < 4) continue
                fun wide(v: (Spot) -> Float) = run.map(v).sorted().let { it[(0.95f * (it.size - 1)).roundToInt()] - it[(0.05f * (it.size - 1)).roundToInt()] }
                val size = run.map { it.size }.sorted()[run.size / 2]
                val trip = hypot(wide { it.x }, wide { it.y }) / size
                // Ein Baum im Wind rührt sich immer an derselben Stelle, eine Figur ist jedes Mal woanders
                val seen = HashMap<Int, Int>()
                for (s in run) maps[s.frame].label.let { l -> for (y in s.box[1]..s.box[3]) for (x in s.box[0]..s.box[2]) if (l[y * w + x] == s.label) seen.merge(y * w + x, 1, Int::plus) }
                val stay = seen.values.sumOf { it.toDouble() * it }.toFloat() / seen.values.sum() / run.size
                val value = (1 - stay) * (1 - stay) * sqrt(run.map { it.area }.sorted()[run.size / 2].toFloat()) * min(trip, 4f) * sqrt(min(run.size, 12).toFloat())
                if (trip > 0.8f && value > most) {
                    most = value
                    best = run
                }
            }
            val run = best ?: return null
            val busy = FloatArray(w * h)
            for (m in maps) for (i in busy.indices) if (m.label[i] > 0) busy[i] += 1f / maps.size
            val wide = run.map { it.box[2] - it.box[0] }.sorted()[run.size * 3 / 4]
            val high = run.map { it.box[3] - it.box[1] }.sorted()[run.size * 3 / 4]
            val out = run.map { s ->
                // Ein Bein, das eine dunkle Stelle vom Körper trennt, gehört dazu: nah dran, zusammen nicht zu groß und nicht immer dort
                val box = s.box.copyOf()
                val all = mutableListOf(s.label)
                val m = maps[s.frame]
                for (o in m.spots.sortedByDescending { it.area }) {
                    if (o.label == s.label) continue
                    val gap = max(max(o.box[0] - box[2], box[0] - o.box[2]), max(o.box[1] - box[3], box[1] - o.box[3]))
                    val both = intArrayOf(min(box[0], o.box[0]), min(box[1], o.box[1]), max(box[2], o.box[2]), max(box[3], o.box[3]))
                    if (gap > 0.15f * max(wide, high) || both[2] - both[0] > 1.2f * wide + 4 || both[3] - both[1] > 1.2f * high + 4) continue
                    if (m.label.indices.sumOf { if (m.label[it] == o.label) busy[it].toDouble() else 0.0 } / o.area > 0.35) continue
                    all += o.label
                    both.copyInto(box)
                }
                figure(m, all, intArrayOf(box[2] - (1.15f * wide).toInt(), box[3] - (1.15f * high).toInt(), box[0] + (1.15f * wide).toInt(), box[1] + (1.15f * high).toInt()), good[s.frame], w, h)
            }
            // Der Weg, ohne das Zittern beim Stillstehen
            var sum = 0f
            var x = out[0].x
            var y = out[0].y
            for (f in out) {
                val d = hypot(f.x - x, f.y - y)
                if (d > 0.08f * f.size) {
                    sum += d
                    x = f.x
                    y = f.y
                }
                f.way = sum
            }
            return out
        }

        /** Aus den Flecken [parts] die Figur, höchstens in [room]: schwache Stellen am Rand dazu, Lücken geschlossen, Löcher gefüllt. */
        private fun figure(m: Marks, parts: List<Int>, room: IntArray, frame: Int, w: Int, h: Int): Figure {
            var raw = ByteArray(w * h) { if (m.label[it] in parts) 1 else 0 }
            for (round in 0 until 40) {
                val next = grow(raw, w, h, 1)
                for (i in next.indices) if (next[i] > raw[i]) {
                    val inside = i % w in room[0]..room[2] && i / w in room[1]..room[3]
                    if (m.hint[i] < (if (round < 4) 1 else 2) || round >= 4 && !inside) next[i] = 0
                }
                if (next.contentEquals(raw)) break
                raw = next
            }
            val closed = shrink(grow(raw, w, h, 3), w, h, 3)
            for (i in raw.indices) if (raw[i] > 0) closed[i] = 1
            val box = intArrayOf(w, h, 0, 0)
            for (i in closed.indices) if (closed[i] > 0) {
                box[0] = min(box[0], i % w)
                box[1] = min(box[1], i / w)
                box[2] = max(box[2], i % w)
                box[3] = max(box[3], i / w)
            }
            // Von außen fluten: Was das Wasser nicht erreicht, ist ein Loch
            val x0 = max(0, box[0] - 1)
            val y0 = max(0, box[1] - 1)
            val x1 = min(w - 1, box[2] + 1)
            val y1 = min(h - 1, box[3] + 1)
            val bw = x1 - x0 + 1
            val bh = y1 - y0 + 1
            val wet = BooleanArray(bw * bh)
            val stack = IntArray(bw * bh)
            var top = 0
            fun go(x: Int, y: Int) {
                if (x !in 0 until bw || y !in 0 until bh) return
                val i = y * bw + x
                if (wet[i] || closed[(y0 + y) * w + x0 + x] > 0) return
                wet[i] = true
                stack[top++] = i
            }
            for (x in 0 until bw) { go(x, 0); go(x, bh - 1) }
            for (y in 0 until bh) { go(0, y); go(bw - 1, y) }
            while (top > 0) {
                val i = stack[--top]
                go(i % bw - 1, i / bw)
                go(i % bw + 1, i / bw)
                go(i % bw, i / bw - 1)
                go(i % bw, i / bw + 1)
            }
            var area = 0
            var sx = 0f
            var sy = 0f
            val bits = LongArray((w * h + 63) / 64)
            for (y in 0 until bh) for (x in 0 until bw) if (!wet[y * bw + x]) {
                val i = (y0 + y) * w + x0 + x
                closed[i] = 1
                bits[i shr 6] = bits[i shr 6] or (1L shl (i and 63))
                sx += x0 + x
                sy += y0 + y
                area++
            }
            return Figure(frame, closed, bits, area, sx / area, sy / area, box[0], box[1], box[2], box[3])
        }

        /** Wie unruhig es gleich neben der Figur ist. */
        private fun around(f: Figure, limit: FloatArray, w: Int, h: Int): Float {
            val ring = grow(f.mask, w, h, 6)
            var sum = 0f
            var n = 0
            for (i in ring.indices) if (ring[i] > 0 && f.mask[i] == 0.toByte()) {
                sum += limit[i]
                n++
            }
            return sum / max(1, n)
        }

        /** Ganz im Bild und scharf ist gut. */
        private fun worth(f: Figure, px: IntArray, w: Int, h: Int): Float {
            var cut = 0
            var edge = 0f
            var n = 0
            for (y in f.top..f.bottom) for (x in f.left..f.right) {
                val i = y * w + x
                if (f.mask[i] == 0.toByte()) continue
                if (x < 2 || y < 2 || x > w - 3 || y > h - 3 || px[i - 2] == 0 || px[i + 2] == 0 || px[i - 2 * w] == 0 || px[i + 2 * w] == 0) {
                    cut++
                    continue
                }
                edge += far(px[i - 1], px[i + 1]) + far(px[i - w], px[i + w])
                n++
            }
            return 1f - min(0.8f, 8f * cut / sqrt(f.area.toFloat()) / 4) + min(0.3f, if (n > 0) edge / n / 200 else 0f)
        }

        /** Welcher Anteil der kleineren Figur auf der anderen liegt. */
        private fun shared(a: Figure, b: Figure): Float {
            var n = 0
            for (i in a.bits.indices) n += java.lang.Long.bitCount(a.bits[i] and b.bits[i])
            return n / min(a.area, b.area).toFloat()
        }

        /** Wählt bis zu [most] Zeitpunkte, gleichmäßig über den Weg verteilt, die sich höchstens zu [over] überdecken. */
        internal fun choose(path: List<Figure>, most: Int, over: Float): List<Figure> {
            val n = path.size
            val on = Array(n) { a -> FloatArray(n) }
            for (a in 0 until n) for (b in 0 until a) shared(path[a], path[b]).let { on[a][b] = it; on[b][a] = it }
            val all = path.last().way
            for (count in min(most, n) downTo 2) {
                fun worth(c: IntArray): Float {
                    var sum = 0f
                    for (i in c.indices) {
                        sum += path[c[i]].worth / count
                        for (j in 0 until i) if (c[i] <= c[j]) return -1e9f else sum -= 6 * max(0f, on[c[i]][c[j]] - 0.3f * over)
                    }
                    val gaps = (1 until count).map { path[c[it]].way - path[c[it - 1]].way }
                    val mean = gaps.average().toFloat()
                    if (mean <= 0) return -1e9f
                    return sum + 1.2f * (path[c.last()].way - path[c[0]].way) / all - 0.6f * sqrt(gaps.sumOf { ((it - mean) * (it - mean)).toDouble() }.toFloat() / gaps.size) / mean
                }
                val c = IntArray(count)
                for (i in c.indices) {
                    val at = all * (i + 0.5f) / count
                    c[i] = path.indices.minBy { abs(path[it].way - at) }.coerceIn(if (i > 0) c[i - 1] + 1 else 0, n - count + i)
                }
                var best = worth(c)
                for (round in 0 until 12) {
                    var better = false
                    for (i in c.indices) for (k in (if (i > 0) c[i - 1] + 1 else 0) until if (i < count - 1) c[i + 1] else n) {
                        val old = c[i]
                        c[i] = k
                        val v = worth(c)
                        if (v > best + 1e-4f) {
                            best = v
                            better = true
                        } else c[i] = old
                    }
                    if (!better) break
                }
                if (c.indices.all { i -> (0 until i).all { on[c[i]][c[it]] <= over } }) return c.map { path[it] }
            }
            return listOf(path[n / 2])
        }

        internal fun smooth(k: Float) = k.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

        /** Weicher Rand um die Figur, um [by] Punkte größer oder kleiner. */
        private fun soft(mask: ByteArray, w: Int, h: Int, by: Int): FloatArray {
            val m = if (by > 0) grow(mask, w, h, by) else shrink(mask, w, h, -by)
            return FloatArray(m.size) { m[it].toFloat() }.also { blur(it, w, h, 1) }
        }

        private fun mix(p: Int, q: Int, share: Float): Int {
            if (q == 0) return p
            val k = (share * 256).toInt()
            fun one(shift: Int) = ((p ushr shift and 255) * k + (q ushr shift and 255) * (256 - k) + 128) ushr 8
            return 255 shl 24 or (one(16) shl 16) or (one(8) shl 8) or one(0)
        }

        internal fun grow(m: ByteArray, w: Int, h: Int, r: Int) = spread(m, w, h, r, 1)

        internal fun shrink(m: ByteArray, w: Int, h: Int, r: Int) = spread(m, w, h, r, 0)

        /** Dehnt alles mit dem Wert [what] um [r] Punkte aus, erst waagerecht, dann senkrecht. */
        private fun spread(m: ByteArray, w: Int, h: Int, r: Int, what: Int): ByteArray {
            val one = what.toByte()
            val mid = m.copyOf()
            for (y in 0 until h) for (x in 0 until w) if (m[y * w + x] == one) for (u in max(0, x - r)..min(w - 1, x + r)) mid[y * w + u] = one
            val out = mid.copyOf()
            for (y in 0 until h) for (x in 0 until w) if (mid[y * w + x] == one) for (v in max(0, y - r)..min(h - 1, y + r)) out[v * w + x] = one
            return out
        }

        /** Mittelwert über ein Quadrat, an Ort und Stelle. */
        internal fun blur(v: FloatArray, w: Int, h: Int, r: Int) {
            val line = FloatArray(max(w, h))
            fun run(start: Int, step: Int, n: Int) {
                for (i in 0 until n) line[i] = v[start + i * step]
                var sum = 0f
                for (k in -r..r) sum += line[k.coerceIn(0, n - 1)]
                for (i in 0 until n) {
                    v[start + i * step] = sum / (2 * r + 1)
                    sum += line[min(n - 1, i + r + 1)] - line[max(0, i - r)]
                }
            }
            for (y in 0 until h) run(y * w, 1, w)
            for (x in 0 until w) run(x, w, h)
        }
    }
}
