package app.blickwinkel.composer

import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Wie ein Bild gegenüber dem mittleren liegt: um [a] größer, um [b] gedreht, um [x] und [y] verschoben. Einheit ist die Bildbreite, Nullpunkt die Mitte. */
internal class Drift(val a: Float = 0f, val b: Float = 0f, val x: Float = 0f, val y: Float = 0f)

/**
 * Langzeitbelichtung aus einem kurzen Video, aus der Hand: Die Bilder werden aufeinandergelegt, bis alles Feste stillsteht,
 * und dann verrechnet. Was sich bewegt, verschwimmt ([Kind.SOFT]), zieht Lichtspuren ([Kind.LIGHTS]) oder verschwindet ([Kind.EMPTY]).
 * [Kind.BURST] und [Kind.SHOW] sind Lichtspuren nur aus den Stücken, die [Fireworks] aussucht: das schönste oder bis zu drei.
 *
 * Erst alle Bilder klein ([of]), das gibt die Lage und eine Vorschau. Danach jedes noch einmal groß durch [Stack].
 */
class LongShot private constructor(private val small: List<RgbImage>, internal val drifts: List<Drift?>) {
    enum class Kind(/** Das Hellste zählt. */ val bright: Boolean, /** Nur die Stücke mit Feuerwerk. */ val fire: Boolean = false) {
        SOFT(false), LIGHTS(true), EMPTY(false), BURST(true, true), SHOW(true, true),

        /** Mit einem Licht in die Luft geschrieben, siehe [LightWriting]. */
        WRITE(true)
    }

    val width = small[0].width
    val height = small[0].height

    /** So viele Bilder waren es. */
    val count get() = drifts.size

    /** Welche Bilder brauchbar sind. Verrissene und fremde fallen weg. */
    val good = drifts.indices.filter { drifts[it] != null }

    /** Für [Kind.EMPTY]: je Bild, wo das zu sehen ist, was meistens dort ist (0..15). */
    private val usual: Map<Int, ByteArray> by lazy { usual() }

    /** Was hier am ehesten passt: im Dunkeln mit wandernden Lichtern Spuren, sonst weich. */
    val best: Kind by lazy {
        val soft = preview(Kind.SOFT)
        val lights = preview(Kind.LIGHTS)
        val dark = soft.pixels.sumOf { luma(it).toDouble() } / soft.pixels.size < 0.35
        val trails = soft.pixels.indices.count { luma(lights.pixels[it]) - luma(soft.pixels[it]) > 0.25f } > 0.004f * soft.pixels.size
        if (dark && trails) Kind.LIGHTS else Kind.SOFT
    }

    /**
     * Der Teil des Bildes, den die allermeisten Aufnahmen zeigen. Am Rand fehlt durch das Wackeln immer etwas,
     * dort bliebe es sonst schwarz oder unruhig.
     */
    val safe: Frame by lazy {
        val seen = IntArray(width * height)
        for (k in good) warp(small[k], drifts[k]!!).forEachIndexed { i, p -> if (p != 0) seen[i]++ }
        val need = (0.8f * good.size).coerceAtLeast(1f)
        var l = 0
        var t = 0
        var r = width - 1
        var b = height - 1
        fun column(x: Int) = (t..b).count { seen[it * width + x] < need } / (b - t + 1f)
        fun row(y: Int) = (l..r).count { seen[y * width + it] < need } / (r - l + 1f)
        while (r - l > width / 2 && b - t > height / 2) {
            // Immer die Seite einrücken, an der am meisten fehlt
            val bad = listOf(column(l), row(t), column(r), row(b))
            val worst = bad.max()
            if (worst == 0f) break
            when (bad.indexOf(worst)) { 0 -> l++; 1 -> t++; 2 -> r--; else -> b-- }
        }
        Frame(l / width.toFloat(), t / height.toFloat(), (r + 1 - l) / width.toFloat(), (b + 1 - t) / height.toFloat())
    }

    private val made = HashMap<Kind, RgbImage>()

    @Synchronized
    fun preview(kind: Kind): RgbImage = made.getOrPut(kind) {
        val s = Stack(kind, width, height)
        good.forEach { s.add(it, small[it].pixels) }
        s.image()
    }

    /** Sammelt die Bilder in voller Größe, eins nach dem anderen; es muss nie mehr als eins im Speicher sein. */
    inner class Stack(private val kind: Kind, val width: Int, val height: Int) {
        private val sum = IntArray(3 * width * height)
        private val count = IntArray(width * height)
        private val brightest = if (kind.bright) IntArray(width * height) else null

        /** [index]: das wievielte Bild von denen aus [of]. */
        fun add(index: Int, px: IntArray) = add(index.toFloat(), px)

        /** [at] zwischen zwei Bildern aus [of]: ein Bild, das beim Ausrichten ausgelassen wurde. Lichtspuren brauchen alle, sonst werden sie zu Punkten. */
        fun add(at: Float, px: IntArray) {
            require(px.size == width * height)
            val index = at.toInt().coerceIn(0, drifts.lastIndex)
            val from = drifts[index] ?: return
            val to = if (at > index) drifts.getOrNull(index + 1) ?: return else from
            val k = at - index
            val d = Drift(from.a + k * (to.a - from.a), from.b + k * (to.b - from.b), from.x + k * (to.x - from.x), from.y + k * (to.y - from.y))
            val weight = if (kind == Kind.EMPTY) usual.getValue(index) else null
            IntStream.range(0, height).parallel().forEach { y ->
                val v = (y + 0.5f - height / 2f) / width
                for (x in 0 until width) {
                    val u = (x + 0.5f) / width - 0.5f
                    // Lage im neuen Bild, in Pixeln
                    val fx = (u + d.a * u - d.b * v + d.x + 0.5f) * width - 0.5f
                    val fy = (v + d.b * u + d.a * v + d.y) * width + height / 2f - 0.5f
                    if (fx < 0 || fy < 0 || fx > width - 1.001f || fy > height - 1.001f) continue
                    val i = y * width + x
                    val w = weight?.let { it[y * this@LongShot.height / height * this@LongShot.width + x * this@LongShot.width / width].toInt() } ?: 1
                    if (w == 0) continue
                    val x0 = fx.toInt()
                    val y0 = fy.toInt()
                    val kx = ((fx - x0) * 256).toInt()
                    val ky = ((fy - y0) * 256).toInt()
                    val p = px[y0 * width + x0]
                    val q = px[y0 * width + x0 + 1]
                    val r = px[(y0 + 1) * width + x0]
                    val s = px[(y0 + 1) * width + x0 + 1]
                    fun mix(shift: Int): Int {
                        val top = (p ushr shift and 255) * (256 - kx) + (q ushr shift and 255) * kx
                        val low = (r ushr shift and 255) * (256 - kx) + (s ushr shift and 255) * kx
                        return (top * (256 - ky) + low * ky + 32768) ushr 16
                    }
                    val red = mix(16)
                    val green = mix(8)
                    val blue = mix(0)
                    // Licht addiert sich, nicht die Zahlen im Bild; das Quadrat kommt dem nahe genug
                    sum[3 * i] += w * red * red
                    sum[3 * i + 1] += w * green * green
                    sum[3 * i + 2] += w * blue * blue
                    count[i] += w
                    if (brightest != null) {
                        val b = brightest[i]
                        if (red * 3 + green * 6 + blue > (b shr 16 and 255) * 3 + (b shr 8 and 255) * 6 + (b and 255)) brightest[i] = red shl 16 or (green shl 8) or blue
                    }
                }
            }
        }

        /** Fertig, ohne den lückenhaften Rand. */
        fun image(): RgbImage {
            val px = result()
            val x0 = (safe.left * width).roundToInt()
            val y0 = (safe.top * height).roundToInt()
            val w = (safe.width * width).roundToInt().coerceIn(1, width - x0)
            val h = (safe.height * height).roundToInt().coerceIn(1, height - y0)
            if (w == width && h == height) return RgbImage(width, height, px)
            return RgbImage(w, h, IntArray(w * h).also { out -> for (y in 0 until h) px.copyInto(out, y * w, (y0 + y) * width + x0, (y0 + y) * width + x0 + w) })
        }

        internal fun result(): IntArray {
            val out = IntArray(width * height)
            IntStream.range(0, out.size).parallel().forEach { i ->
                val n = max(1, count[i]).toFloat()
                var r = sqrt(sum[3 * i] / n)
                var g = sqrt(sum[3 * i + 1] / n)
                var b = sqrt(sum[3 * i + 2] / n)
                if (brightest != null) {
                    // Nur echte Lichter, kein Rauschen: Das Hellste zählt erst, wenn es deutlich über dem Mittel liegt
                    val c = brightest[i]
                    val more = ((c shr 16 and 255) * 0.3f + (c shr 8 and 255) * 0.6f + (c and 255) * 0.1f) - (r * 0.3f + g * 0.6f + b * 0.1f)
                    val k = ((more - 12) / 40).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
                    r += k * ((c shr 16 and 255) - r)
                    g += k * ((c shr 8 and 255) - g)
                    b += k * ((c and 255) - b)
                }
                out[i] = 255 shl 24 or (min(255, (r + 0.5f).toInt()) shl 16) or (min(255, (g + 0.5f).toInt()) shl 8) or min(255, (b + 0.5f).toInt())
            }
            return out
        }
    }

    private fun usual(): Map<Int, ByteArray> {
        val n = width * height
        // Alle Bilder in dieselbe Lage bringen
        val laid = good.map { k -> warp(small[k], drifts[k]!!) }
        val out = good.associateWith { ByteArray(n) }
        IntStream.range(0, n).parallel().forEach { i ->
            val seen = laid.mapNotNull { p -> p[i].takeIf { it != 0 } }
            if (seen.isEmpty()) return@forEach
            fun middle(shift: Int) = seen.map { it ushr shift and 255 }.sorted().let { it[it.size / 2] }
            val r = middle(16)
            val g = middle(8)
            val b = middle(0)
            laid.forEachIndexed { k, p ->
                val c = p[i]
                val off = if (c == 0) 255 else max(abs((c ushr 16 and 255) - r), max(abs((c ushr 8 and 255) - g), abs((c and 255) - b)))
                out.getValue(good[k])[i] = (15 * (1 - (off - 10) / 22f)).toInt().coerceIn(0, 15).toByte()
            }
        }
        // Der Saum eines Menschen gehört noch zu ihm; ganz ohne Bild bleibt keine Stelle
        val all = out.mapValues { (_, w) ->
            ByteArray(n) { i ->
                val x = i % width
                val y = i / width
                var least = 15
                for (v in max(0, y - 1)..min(height - 1, y + 1)) for (u in max(0, x - 1)..min(width - 1, x + 1)) least = min(least, w[v * width + u].toInt())
                least.toByte()
            }
        }
        IntStream.range(0, n).parallel().forEach { i -> if (all.values.sumOf { it[i].toInt() } < 15) all.forEach { (k, w) -> w[i] = max(1, out.getValue(k)[i].toInt()).toByte() } }
        return all
    }

    /** Alle Bilder in derselben Lage, so viele wie vorher. Was nicht passte, liegt wie das letzte davor. */
    internal fun aligned(): List<RgbImage> {
        var last = drifts.first { it != null }!!
        val lay = drifts.map { d -> (d ?: last).also { last = it } }
        val out = arrayOfNulls<RgbImage>(small.size)
        IntStream.range(0, small.size).parallel().forEach { out[it] = RgbImage(width, height, warp(small[it], lay[it])) }
        return out.map { it!! }
    }

    /** Auch die Bilder, die nicht passten, dürfen mit: Sie liegen zwischen ihren Nachbarn. Nur gut, wenn es wenige sind. */
    internal fun filled(): LongShot = laid(small, drifts.mapIndexed { i, d ->
        if (d != null) return@mapIndexed d
        val a = good.lastOrNull { it < i } ?: good.first()
        val b = good.firstOrNull { it > i } ?: a
        val p = drifts[a]!!
        val q = drifts[b]!!
        val k = if (a >= b) 0f else (i - a) / (b - a).toFloat()
        Drift(p.a + k * (q.a - p.a), p.b + k * (q.b - p.b), p.x + k * (q.x - p.x), p.y + k * (q.y - p.y))
    })

    private fun warp(img: RgbImage, d: Drift): IntArray = IntArray(width * height).also { out ->
        for (y in 0 until height) for (x in 0 until width) {
            val u = (x + 0.5f) / width - 0.5f
            val v = (y + 0.5f - height / 2f) / width
            val fx = ((u + d.a * u - d.b * v + d.x + 0.5f) * width).toInt()
            val fy = ((v + d.b * u + d.a * v + d.y) * width + height / 2f).toInt()
            if (fx in 0 until width && fy in 0 until height) out[y * width + x] = 255 shl 24 or img.pixels[fy * width + fx]
        }
    }

    companion object {
        /** So lang soll die lange Seite der kleinen Bilder sein. */
        const val SIDE = 480

        /** So viele Bilder reichen, und so viele müssen es mindestens sein. */
        const val MOST = 120
        const val LEAST = 8

        /** [small]: die Bilder in der Reihenfolge des Videos, alle gleich groß. Null, wenn zu wenige zusammenpassen. */
        fun of(small: List<RgbImage>, onStep: (Float) -> Unit = {}): LongShot? {
            if (small.size < LEAST) return null
            val middle = small.size / 2
            val base = pyramid(small[middle])
            val drifts = arrayOfNulls<Drift>(small.size)
            drifts[middle] = Drift()
            var done = 0
            // Von der Mitte nach außen: Jedes Bild fängt dort an, wo sein Nachbar lag
            for (side in listOf(middle - 1 downTo 0, middle + 1 until small.size)) {
                var last = Drift()
                for (i in side) {
                    align(base, pyramid(small[i]), last)?.let { drifts[i] = it; last = it }
                    onStep(++done / (small.size - 1f))
                }
            }
            val kept = drifts.count { it != null }
            return if (kept < max(LEAST, small.size / 2)) null else LongShot(small, drifts.toList())
        }

        /** Die Lage steht schon fest. */
        internal fun laid(small: List<RgbImage>, drifts: List<Drift>) = LongShot(small, drifts)

        private const val TILES = 6

        internal class Gray(val w: Int, val h: Int, val v: FloatArray) {
            /** Zwischen den Punkten gemischt, draußen gilt der Rand. */
            fun at(x: Float, y: Float): Float {
                val cx = x.coerceIn(0f, w - 1.001f)
                val cy = y.coerceIn(0f, h - 1.001f)
                val kx = cx - cx.toInt()
                val ky = cy - cy.toInt()
                val i = cy.toInt() * w + cx.toInt()
                return (v[i] * (1 - kx) + v[i + 1] * kx) * (1 - ky) + (v[i + w] * (1 - kx) + v[i + w + 1] * kx) * ky
            }
        }

        /** Graubild in vier Größen, das kleinste zuerst. */
        internal fun pyramid(img: RgbImage): List<Gray> = pyramid(Gray(img.width, img.height, FloatArray(img.pixels.size) { luma(img.pixels[it]) }))

        internal fun pyramid(full: Gray): List<Gray> {
            val out = mutableListOf(full)
            repeat(3) {
                val g = out.last()
                val w = g.w / 2
                val h = g.h / 2
                out += Gray(w, h, FloatArray(w * h) { i -> (2 * (i / w) * g.w + 2 * (i % w)).let { p -> (g.v[p] + g.v[p + 1] + g.v[p + g.w] + g.v[p + g.w + 1]) / 4 } })
            }
            return out.reversed()
        }

        /**
         * Kleinste Quadrate von grob nach fein (Lucas-Kanade). Was nicht passt, zählt immer weniger: Fließendes Wasser und Autos
         * dürfen das Bild nicht mitziehen. Null, wenn es nicht dieselbe Szene ist oder zu weit weg.
         */
        internal fun align(ref: List<Gray>, img: List<Gray>, start: Drift): Drift? {
            val p = floatArrayOf(start.a, start.b, start.x, start.y, 0f, 0f) // dazu Helligkeit: Faktor und Versatz
            var fit = 0f
            for (l in ref.indices) {
                val r = ref[l]
                val g = img[l]
                val w = r.w
                val h = r.h
                val rest = FloatArray(w * h)
                var typical = 0.1f
                for (round in 0 until if (l == ref.lastIndex) 4 else 8) {
                    val m = Array(6) { DoubleArray(7) }
                    val j = DoubleArray(6)
                    var count = 0
                    var close = 0
                    for (y in 1 until h - 1) for (x in 1 until w - 1) {
                        val u = (x + 0.5f) / w - 0.5f
                        val v = (y + 0.5f - h / 2f) / w
                        val fx = (u + p[0] * u - p[1] * v + p[2] + 0.5f) * w - 0.5f
                        val fy = (v + p[1] * u + p[0] * v + p[3]) * w + h / 2f - 0.5f
                        val x0 = floor(fx).toInt()
                        val y0 = floor(fy).toInt()
                        if (x0 < 0 || y0 < 0 || x0 >= w - 1 || y0 >= h - 1) continue
                        val kx = fx - x0
                        val ky = fy - y0
                        val i = y0 * w + x0
                        val now = (g.v[i] * (1 - kx) + g.v[i + 1] * kx) * (1 - ky) + (g.v[i + w] * (1 - kx) + g.v[i + w + 1] * kx) * ky
                        val k = y * w + x
                        val gx = (r.v[k + 1] - r.v[k - 1]) / 2 * w
                        val gy = (r.v[k + w] - r.v[k - w]) / 2 * w
                        val e = now * (1 + p[4]) + p[5] - r.v[k]
                        rest[count++] = abs(e)
                        val s = e / (3 * typical)
                        val c = 1 / (1 + s * s).let { it * it }
                        if (abs(s) < 1) close++
                        j[0] = (gx * u + gy * v).toDouble()
                        j[1] = (gy * u - gx * v).toDouble()
                        j[2] = gx.toDouble()
                        j[3] = gy.toDouble()
                        j[4] = now.toDouble()
                        j[5] = 1.0
                        for (a in 0..5) {
                            for (b in a..5) m[a][b] += c * j[a] * j[b]
                            m[a][6] += c * j[a] * e
                        }
                    }
                    if (count < 0.5f * w * h) return null
                    // Übliche Abweichung: der Median, grob ausgezählt
                    val bins = IntArray(256)
                    for (i in 0 until count) bins[min(255, (rest[i] * 512).toInt())]++
                    var sum = 0
                    var bin = 0
                    while (sum + bins[bin] < count / 2) sum += bins[bin++]
                    typical = max(0.004f, (bin + 1) / 512f)
                    fit = close / count.toFloat()
                    for (a in 0..5) for (b in 0 until a) m[a][b] = m[b][a]
                    val step = solve(m) ?: return null
                    for (a in 0..5) p[a] -= step[a].toFloat()
                    if (max(abs(step[2]), abs(step[3])) * w < 0.01 && max(abs(step[0]), abs(step[1])) * w < 0.02) break
                }
            }
            val wild = max(abs(p[0]), abs(p[1])) > 0.12f || max(abs(p[2]), abs(p[3])) > 0.2f || abs(p[4]) > 0.6f
            return if (wild || fit < 0.5f || alike(ref[2], img[2], p) < 0.5f) null else Drift(p[0], p[1], p[2], p[3])
        }

        /** Wie gut die beiden Bilder in dieser Lage zusammenpassen, 1 = gleich. In Kacheln, der Median zählt: Wer durchs Bild läuft, stört nur ein paar davon. */
        private fun alike(r: Gray, g: Gray, p: FloatArray): Float {
            val t = Array(TILES * TILES) { DoubleArray(6) }
            for (y in 0 until r.h) for (x in 0 until r.w) {
                val u = (x + 0.5f) / r.w - 0.5f
                val v = (y + 0.5f - r.h / 2f) / r.w
                val fx = ((u + p[0] * u - p[1] * v + p[2] + 0.5f) * r.w).toInt()
                val fy = ((v + p[1] * u + p[0] * v + p[3]) * r.w + r.h / 2f).toInt()
                if (fx !in 0 until r.w || fy !in 0 until r.h) continue
                val a = r.v[y * r.w + x].toDouble()
                val b = g.v[fy * r.w + fx].toDouble()
                val k = t[y * TILES / r.h * TILES + x * TILES / r.w]
                k[0] += 1.0
                k[1] += a
                k[2] += b
                k[3] += a * a
                k[4] += b * b
                k[5] += a * b
            }
            // Leere Kacheln (Himmel, Nacht) sagen nichts
            val all = t.filter { it[0] > 20 && (it[3] - it[1] * it[1] / it[0]) / it[0] > 1e-4 }
                .map { ((it[0] * it[5] - it[1] * it[2]) / sqrt(max(1e-12, (it[0] * it[3] - it[1] * it[1]) * (it[0] * it[4] - it[2] * it[2])))).toFloat() }.sorted()
            return if (all.isEmpty()) 0f else all[all.size / 2]
        }

        /** Gauß mit Zeilentausch; Null, wenn das Bild zu leer ist, um etwas auszurichten. */
        private fun solve(m: Array<DoubleArray>): DoubleArray? {
            val n = m.size
            for (c in 0 until n) {
                val best = (c until n).maxBy { abs(m[it][c]) }
                if (abs(m[best][c]) < 1e-9) return null
                m[c] = m[best].also { m[best] = m[c] }
                for (r in 0 until n) if (r != c) {
                    val f = m[r][c] / m[c][c]
                    if (f != 0.0) for (k in c..n) m[r][k] -= f * m[c][k]
                }
            }
            return DoubleArray(n) { m[it][n] / m[it][it] }
        }

        private fun luma(c: Int) = ((c shr 16 and 255) * 0.3f + (c shr 8 and 255) * 0.59f + (c and 255) * 0.11f) / 255
    }
}
