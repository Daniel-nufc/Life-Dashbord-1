package app.blickwinkel.composer

import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Lebendes Foto aus einem kurzen Video, aus der Hand: Alles steht wie auf einem Foto, nur ein Bereich bewegt sich, endlos.
 *
 * [LongShot] legt die Bilder aufeinander, [suggestion] ist der Bereich, der sich dauernd und gleichmäßig rührt. [still] sucht das Einzelbild,
 * das stehen bleibt, [loop] die Stelle, an der Ende und Anfang am besten zusammenpassen; der Rest wird dort weich überblendet.
 *
 * Alles hier rechnet mit den kleinen Bildern. In Groß holt [big] ein Bild nach dem anderen in dieselbe Lage und Helligkeit.
 */
class LivingShot private constructor(
    /** So viele Bilder je Sekunde hat das Video. */
    val fps: Int,
    /** Das wievielte Bild aus [of] das erste brauchbare ist. */
    val first: Int,
    /** Was alle Bilder zeigen: Am Rand fehlt durch das Wackeln immer etwas. */
    internal val crop: Frame,
    val width: Int, val height: Int,
    private val frames: List<IntArray>, private val drifts: List<Drift>, private val dyes: List<Dye>, private val usual: IntArray, private val moving: FloatArray, private val limit: Float,
) {
    /** Warum es nicht geht: zu kurz, zu verwackelt, nichts bewegt sich, es läuft nur einmal etwas durch, alles bewegt sich. */
    enum class Trouble { SHORT, SHAKY, STILL, ONCE, BUSY }

    class Result internal constructor(val shot: LivingShot?, val trouble: Trouble?)

    val count get() = frames.size

    /** So viel größer muss ein Bild sein, damit nach dem Zuschneiden nichts fehlt. */
    val zoom get() = 1 / crop.width

    /** Der Bereich, der sich am schönsten bewegt. */
    lateinit var suggestion: Area
        private set

    /** Das Bild klein, ausgerichtet und gleich hell. */
    fun small(index: Int) = RgbImage(width, height, frames[index])

    /**
     * Was sich bewegt: 1 = ganz, 0 = steht, dazwischen der weiche Rand. Ändert sich nie, [paint] gibt einen neuen Bereich.
     */
    class Area internal constructor(val width: Int, val height: Int, val v: FloatArray) {
        /** Zu klein, um etwas zu sehen. */
        val empty by lazy { v.count { it > 0.5f } < 0.0004f * v.size }

        /** Malt mit dem Finger dazu ([moves]) oder weg. Der Rand des Strichs ist weich. */
        fun paint(s: Stroke, moves: Boolean): Area {
            val out = v.copyOf()
            val r = s.radius * width
            val p = s.points.map { (x, y) -> x * width to y * height }
            for (k in p.indices) {
                val (ax, ay) = p[max(0, k - 1)]
                val (bx, by) = p[k]
                for (y in floor(min(ay, by) - r).toInt().coerceAtLeast(0)..ceil(max(ay, by) + r).toInt().coerceAtMost(height - 1)) {
                    for (x in floor(min(ax, bx) - r).toInt().coerceAtLeast(0)..ceil(max(ax, bx) + r).toInt().coerceAtMost(width - 1)) {
                        val dx = bx - ax
                        val dy = by - ay
                        val t = (((x + 0.5f - ax) * dx + (y + 0.5f - ay) * dy) / max(1e-6f, dx * dx + dy * dy)).coerceIn(0f, 1f)
                        val b = MotionShot.smooth((r - hypot(x + 0.5f - ax - t * dx, y + 0.5f - ay - t * dy)) / (0.45f * r))
                        val i = y * width + x
                        out[i] = if (moves) max(out[i], b) else min(out[i], 1 - b)
                    }
                }
            }
            return Area(width, height, out)
        }
    }

    /**
     * Eine Runde: [length] Bilder ab [start]. Die ersten [fade] davon gehen aus denen hervor, die auf das Ende folgen; so läuft das Ende von selbst
     * in den Anfang. Hin und zurück ([swing]) braucht das nicht, dort kehrt es an beiden Enden um.
     */
    data class Loop(val start: Int, val length: Int, val fade: Int, val swing: Boolean = false) {
        /** So viele Bilder hat eine Runde. */
        val round get() = if (swing) 2 * length - 2 else length

        /** Was an der Stelle [step] zu sehen ist: das Bild [frame], darüber das Bild [over] mit der Deckkraft [share]. */
        class Look(val frame: Int, val over: Int, val share: Float)

        fun at(step: Int): Look {
            val i = Math.floorMod(step, round)
            if (swing) return (start + if (i < length) i else round - i).let { Look(it, it, 0f) }
            return if (i < fade) Look(start + i, start + length + i, 1 - MotionShot.smooth((i + 1f) / (fade + 1))) else Look(start + i, start + i, 0f)
        }

        /** Alle Bilder, die vorkommen. */
        val needs get() = start until start + length + if (swing) 0 else fade

        /** So oft laufen, dass das Video mindestens [seconds] dauert. */
        fun times(fps: Int, seconds: Float) = max(1, ceil(seconds * fps / round - 0.01f).toInt())
    }

    /** Wo Ende und Anfang in diesem Bereich am besten zusammenpassen. Von gleich guten Stellen die mit der längeren Runde. */
    fun loop(area: Area): Loop {
        val n = frames.size
        // Grob reicht: Es geht um die Form der Wellen, nicht um jeden Tropfen
        val cw = (width + CELL - 1) / CELL
        val ch = (height + CELL - 1) / CELL
        val weight = FloatArray(cw * ch)
        for (i in area.v.indices) weight[i / width / CELL * cw + i % width / CELL] += area.v[i]
        // Bei großen Flächen genügt eine Auswahl
        val cells = weight.indices.filter { weight[it] > CELL * CELL / 4f }.let { c -> c.filterIndexed { i, _ -> i % (c.size / 2500 + 1) == 0 } }.ifEmpty { listOf(weight.indices.maxBy { weight[it] }) }
        val seen = Array(n) { FloatArray(0) }
        IntStream.range(0, n).parallel().forEach { k ->
            val f = frames[k]
            seen[k] = FloatArray(3 * cells.size) { j ->
                val x0 = cells[j / 3] % cw * CELL
                val y0 = cells[j / 3] / cw * CELL
                var sum = 0
                var c = 0
                for (y in y0 until min(height, y0 + CELL)) for (x in x0 until min(width, x0 + CELL)) {
                    sum += f[y * width + x] ushr (16 - 8 * (j % 3)) and 255
                    c++
                }
                sum / c.toFloat()
            }
        }
        val apart = Array(n) { FloatArray(n) }
        IntStream.range(0, n).parallel().forEach { a ->
            for (b in a + 1 until n) {
                var s = 0f
                for (j in seen[a].indices) s += (seen[a][j] - seen[b][j]).let { it * it }
                apart[a][b] = sqrt(s / seen[a].size)
            }
        }
        val usual = max(0.3f, (0 until n - 1).map { apart[it][it + 1] }.sorted()[(n - 1) / 2])
        val look = max(2, (0.3f * fps).roundToInt())
        val least = min(fps.coerceAtLeast(LongShot.LEAST), n - look)
        val most = n - look
        var best = Loop(0, least, look)
        var low = Float.MAX_VALUE
        var gap = 0f
        for (length in least..most) for (start in 0..n - look - length) {
            var sum = 0f
            for (i in 0 until look) sum += apart[start + i][start + length + i]
            val off = sum / look / usual
            val cost = (off + 0.5f) * (1 + 0.6f * (most - length) / max(1, most))
            if (cost < low) {
                low = cost
                gap = off
                best = Loop(start, length, look)
            }
        }
        // Passt es fast genau, reicht ein kurzer Übergang. Sonst lieber länger, sonst ruckt es
        val fade = (fps * (0.12f + 0.09f * gap)).roundToInt().coerceIn(max(2, (0.15f * fps).roundToInt()), (0.6f * fps).roundToInt())
        return best.copy(fade = min(fade, min(n - best.start - best.length, best.length - 1)))
    }

    /**
     * Welches Bild stehen bleibt: ein scharfes, auf dem außerhalb des Bereichs nichts Fremdes ist. Am Rand des Bereichs zählt es am meisten,
     * dort bliebe sonst ein halbes Auto stehen.
     */
    fun still(area: Area): Int {
        val edge = FloatArray(area.v.size) { min(1f, 2 * area.v[it]) }
        MotionShot.blur(edge, width, height, max(2, (0.02f * width).roundToInt()))
        val off = FloatArray(count)
        val rim = FloatArray(count)
        val sharp = FloatArray(count)
        IntStream.range(0, count).parallel().forEach { k ->
            val f = frames[k]
            var no = 1f
            var nr = 1f
            for (y in 1 until height - 1) for (x in 1 until width - 1) {
                val i = y * width + x
                val out = 1 - area.v[i]
                if (out < 0.02f) continue
                val d = max(0f, MotionShot.far(f[i], usual[i]) - 8)
                val r = out * min(1f, 4 * edge[i])
                off[k] += out * d
                no += out
                rim[k] += r * d
                nr += r
                sharp[k] += out * abs(4 * (f[i] ushr 8 and 255) - (f[i - 1] ushr 8 and 255) - (f[i + 1] ushr 8 and 255) - (f[i - width] ushr 8 and 255) - (f[i + width] ushr 8 and 255))
            }
            off[k] /= no
            rim[k] /= nr
            sharp[k] /= no
        }
        val top = max(1e-3f, sharp.max())
        // Was heller oder dunkler gerechnet werden musste, verliert an den Enden
        return (0 until count).minBy { k -> 2 * rim[k] + off[k] + 12 * (1 - sharp[k] / top) + 20 * dyes[k].shift }
    }

    /** Bewegt sich in dem Bereich überhaupt etwas? */
    fun alive(area: Area) = area.v.indices.count { area.v[it] > 0.5f && moving[it] > limit } > 0.0004f * area.v.size

    /** Für das Bild [index] in voller Größe: [px] ist [w] mal [h], heraus kommt es zugeschnitten in [outWidth] mal [outHeight], in derselben Lage und Helligkeit wie alle anderen. */
    fun big(index: Int, px: IntArray, w: Int, h: Int, outWidth: Int, outHeight: Int): IntArray {
        require(px.size == w * h)
        return lay(px, w, h, drifts[index], crop, outWidth, outHeight).also { dyes[index].dye(it) }
    }

    /** Gleicht die Helligkeit eines Bildes an; als Tabelle, denn das trifft jeden Punkt. */
    internal class Dye(tone: MotionShot.Tone) {
        private val table = Array(3) { c -> IntArray(256) { v -> (tone.gain[c] * v + tone.lift[c]).roundToInt().coerceIn(0, 255) } }

        /** Wie viel sich ändert, 0..1. */
        val shift = (0..2).sumOf { c -> (32..224).sumOf { abs(table[c][it] - it) } } / (3 * 193 * 255f)

        fun dye(px: IntArray) = IntStream.range(0, px.size).parallel().forEach { i ->
            val p = px[i]
            px[i] = 255 shl 24 or (table[0][p ushr 16 and 255] shl 16) or (table[1][p ushr 8 and 255] shl 8) or table[2][p and 255]
        }
    }

    companion object {
        /** So lang muss das Video mindestens sein, in Sekunden. */
        const val SHORTEST = 1.5f
        private const val CELL = 4

        /** [small]: die Bilder in der Reihenfolge des Videos, alle gleich groß und mit gleichem Abstand, [fps] je Sekunde. */
        fun of(small: List<RgbImage>, fps: Int, onStep: (Float) -> Unit = {}): Result {
            val least = max(LongShot.LEAST, (SHORTEST * fps).roundToInt())
            if (small.size < least) return Result(null, Trouble.SHORT)
            val drifts = (LongShot.of(small) { onStep(0.7f * it) } ?: return Result(null, Trouble.SHAKY)).drifts
            // Das längste Stück ohne Aussetzer
            var from = 0
            var until = 0
            var begin = 0
            for (i in 0..drifts.size) if (drifts.getOrNull(i) == null) {
                if (i - begin > until - from) {
                    from = begin
                    until = i
                }
                begin = i + 1
            }
            if (until - from < least) return Result(null, Trouble.SHAKY)
            val w = small[0].width
            val h = small[0].height
            val room = (from until until).map { inside(drifts[it]!!, h / w.toFloat()) }.toMutableList()
            // Am Anfang und Ende tippt man aufs Handy: Was dort verrutscht, kostet sonst bei allen Bildern Rand
            while (size(room, w, h) < 0.88f && room.size > least) {
                if (size(room.subList(1, room.size), w, h) > size(room.subList(0, room.size - 1), w, h)) {
                    room.removeAt(0)
                    from++
                } else room.removeAt(room.lastIndex)
            }
            val part = size(room, w, h)
            // Bleibt nur ein kurzes Stück, wurde geschwenkt: Dann verschiebt sich Nahes gegen Fernes, und alles scheint sich zu bewegen
            if (part < 0.68f || room.size < 0.5f * small.size) return Result(null, Trouble.SHAKY)
            val crop = common(room).let { (l, t, r, b) ->
                Frame(((l + r - part) / 2).coerceIn(0f, 1 - part), ((t + b) / 2 * w / h - part / 2).coerceIn(0f, 1 - part), part, part)
            }
            val sw = (part * w).roundToInt()
            val sh = (part * h).roundToInt()
            val used = room.indices.map { drifts[from + it]!! }
            val laid = used.mapIndexed { k, d -> lay(small[from + k].pixels, w, h, d, crop, sw, sh).also { onStep(0.7f + 0.1f * (k + 1) / used.size) } }
            // Regelt die Kamera die Helligkeit nach, pulsiert sonst der bewegte Bereich
            val rough = MotionShot.middle(laid, sw * sh)
            val dyes = laid.map { px -> Dye(MotionShot.Tone().also { MotionShot.tune(px, rough, it) }).also { it.dye(px) } }
            val usual = MotionShot.middle(laid, sw * sh)
            onStep(0.85f)
            val find = Finder(laid, sw, sh, fps)
            onStep(0.95f)
            val shot = LivingShot(fps, from, crop, sw, sh, laid, used, dyes, usual, find.map, find.limit)
            find.trouble?.let { return Result(null, it) }
            shot.suggestion = Area(sw, sh, find.area!!)
            onStep(1f)
            return Result(shot, null)
        }

        /** Welcher Teil der gemeinsamen Lage auf einem Bild mit dieser Verschiebung drauf ist: links, oben, rechts, unten in Bildbreiten. */
        private fun inside(d: Drift, high: Float): FloatArray {
            val k = 1 + d.a
            val e = 0.002f
            val sideways = abs(d.b) * high / 2
            val upright = abs(d.b) / 2
            return floatArrayOf(
                (-0.5f - d.x + sideways) / k + 0.5f + e, (-high / 2 - d.y + upright) / k + high / 2 + e,
                (0.5f - d.x - sideways) / k + 0.5f - e, (high / 2 - d.y - upright) / k + high / 2 - e,
            )
        }

        private fun common(room: List<FloatArray>) = floatArrayOf(max(0f, room.maxOf { it[0] }), max(0f, room.maxOf { it[1] }), min(1f, room.minOf { it[2] }), room.minOf { it[3] })

        /** Wie groß ein Ausschnitt mit den Seiten des Videos sein kann, den alle Bilder zeigen; 1 = das ganze. */
        private fun size(room: List<FloatArray>, w: Int, h: Int) = common(room).let { (l, t, r, b) -> min(r - l, (b - t) * w / h).coerceAtMost(1f) }

        /** Holt den Ausschnitt [crop] der gemeinsamen Lage aus einem Bild, in [sw] mal [sh] Punkten und in einem Zug, damit es scharf bleibt. */
        private fun lay(px: IntArray, w: Int, h: Int, d: Drift, crop: Frame, sw: Int, sh: Int): IntArray {
            val out = IntArray(sw * sh)
            val high = h / w.toFloat()
            IntStream.range(0, sh).parallel().forEach { y ->
                val v = (crop.top + (y + 0.5f) / sh * crop.height - 0.5f) * high
                for (x in 0 until sw) {
                    val u = crop.left + (x + 0.5f) / sw * crop.width - 0.5f
                    val fx = ((u + d.a * u - d.b * v + d.x + 0.5f) * w - 0.5f).coerceIn(0f, w - 1.001f)
                    val fy = ((v + d.b * u + d.a * v + d.y) * w + h / 2f - 0.5f).coerceIn(0f, h - 1.001f)
                    val x0 = fx.toInt()
                    val y0 = fy.toInt()
                    val kx = ((fx - x0) * 256).toInt()
                    val ky = ((fy - y0) * 256).toInt()
                    val i = y0 * w + x0
                    val p = px[i]
                    val q = px[i + 1]
                    val r = px[i + w]
                    val s = px[i + w + 1]
                    fun mix(shift: Int) = (((p ushr shift and 255) * (256 - kx) + (q ushr shift and 255) * kx) * (256 - ky) + ((r ushr shift and 255) * (256 - kx) + (s ushr shift and 255) * kx) * ky + 32768) ushr 16
                    out[y * sw + x] = 255 shl 24 or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
                }
            }
            return out
        }
    }

    /**
     * Sucht den Bereich. Gerechnet wird mit halb so großen Bildern, das nimmt Rauschen weg: Für jede Stelle und jeden Abschnitt des Videos
     * die Bewegung in einer Zehntelsekunde. Wasser oder eine Flamme rührt sich in jedem Abschnitt, wer vorbeiläuft, nur in einem.
     */
    private class Finder(laid: List<IntArray>, private val width: Int, private val height: Int, fps: Int) {
        private val w = width / 2
        private val h = height / 2
        val map = FloatArray(width * height)
        var limit = 0f
        var area: FloatArray? = null
        var trouble: Trouble? = null

        init {
            val n = laid.size
            val half = arrayOfNulls<IntArray>(n)
            IntStream.range(0, n).parallel().forEach { half[it] = half(laid[it]) }
            val step = max(1, (0.1f * fps).roundToInt())
            val parts = ((n - step) / max(1f, 0.35f * fps)).toInt().coerceIn(4, 14)
            val all = Array(parts) { FloatArray(w * h) }
            IntStream.range(0, parts).parallel().forEach { p ->
                val out = all[p]
                val from = p * (n - step) / parts
                val until = (p + 1) * (n - step) / parts
                for (t in from until until) moved(half[t]!!, half[t + step]!!, out)
                for (i in out.indices) out[i] /= max(1, until - from).toFloat()
                MotionShot.blur(out, w, h, max(1, (0.008f * w).roundToInt()))
                MotionShot.blur(out, w, h, max(1, (0.008f * w).roundToInt()))
            }
            val mean = FloatArray(w * h) { i -> all.sumOf { it[i].toDouble() }.toFloat() / parts }
            // Im Umkreis: Autos auf einer Straße sind mal hier, mal dort, aber irgendwo ist immer eins
            val wide = all.map { a -> a.copyOf().also { MotionShot.blur(it, w, h, max(2, (0.05f * w).roundToInt())) } }
            val even = FloatArray(w * h) { i ->
                val s = FloatArray(parts) { wide[it][i] }
                s.sort()
                // Wer dicht an der Flamme vorbeiläuft, gehört trotzdem nicht dazu: An dieser Stelle selbst war fast alles auf einmal
                val here = FloatArray(parts) { all[it][i] }
                here.sort()
                if (here[parts - 1] + here[parts - 2] > ONCE * here.sum()) 0f else s[(0.3f * (parts - 1)).roundToInt()] / max(1e-3f, s.average().toFloat())
            }
            val noise = mean.sorted()[mean.size / 5]
            limit = 1.2f + min(1.5f, 2 * noise)
            for (y in 0 until height) for (x in 0 until width) map[y * width + x] = mean[min(h - 1, y / 2) * w + min(w - 1, x / 2)]
            search(mean, even)
        }

        private fun search(mean: FloatArray, even: FloatArray) {
            val lively = mean.count { it > limit } / mean.size.toFloat()
            val gap = max(1, (0.012f * w).roundToInt())
            var on = ByteArray(w * h) { if (mean[it] > limit && even[it] > EVEN) 1 else 0 }
            // Schmale Lücken gehören dazu, etwa ein Stein im Bach
            on = MotionShot.shrink(MotionShot.grow(on, w, h, gap), w, h, gap)
            val label = IntArray(w * h)
            var best = 0
            var top = 0f
            var next = 0
            for (start in on.indices) if (on[start] != 0.toByte() && label[start] == 0) {
                var worth = 0f
                var strong = 0
                flood(start, { on[it] != 0.toByte() && label[it] == 0 }) { i ->
                    if (label[i] == 0) {
                        if (mean[i] > 2 * limit) strong++
                        worth += min(4f, mean[i] / limit) * even[i]
                    }
                    label[i] = next + 1
                }
                next++
                if (strong > 0.0012f * w * h && worth > top) {
                    top = worth
                    best = next
                }
            }
            if (best == 0) {
                trouble = if (lively > 0.004f) Trouble.ONCE else Trouble.STILL
                return
            }
            var chosen = ByteArray(w * h) { if (label[it] == best) 1 else 0 }
            // Was unregelmäßiger zuckt, aber direkt daran hängt, ein Stück weit mitnehmen: Sonst geht die Grenze mitten durch einen Arm
            repeat((0.06f * w).roundToInt()) {
                val wider = MotionShot.grow(chosen, w, h, 1)
                for (i in wider.indices) if (mean[i] <= limit || even[i] < EVEN / 3) wider[i] = chosen[i]
                chosen = wider
            }
            // Kleine Inseln mittendrin nehmen, große bleiben stehen
            val seen = BooleanArray(w * h)
            for (start in chosen.indices) if (chosen[start] == 0.toByte() && !seen[start]) {
                val hole = mutableListOf<Int>()
                flood(start, { chosen[it] == 0.toByte() && !seen[it] }) { seen[it] = true; hole += it }
                if (hole.size < 0.01f * w * h) for (i in hole) chosen[i] = 1
            }
            chosen = MotionShot.grow(chosen, w, h, max(1, (0.01f * w).roundToInt()))
            if (chosen.count { it != 0.toByte() } > 0.88f * w * h) {
                trouble = Trouble.BUSY
                return
            }
            val out = FloatArray(width * height) { i -> chosen[min(h - 1, i / width / 2) * w + min(w - 1, i % width / 2)].toFloat() }
            repeat(2) { MotionShot.blur(out, width, height, max(1, (0.01f * width).roundToInt())) }
            // Rechenreste weg: Was steht, steht ganz
            for (i in out.indices) out[i] = MotionShot.smooth((out[i] - 0.01f) / 0.98f)
            area = out
        }

        private inline fun flood(start: Int, free: (Int) -> Boolean, take: (Int) -> Unit) {
            val stack = ArrayDeque<Int>()
            take(start)
            stack += start
            while (stack.isNotEmpty()) {
                val i = stack.removeLast()
                val x = i % w
                for (j in intArrayOf(if (x > 0) i - 1 else -1, if (x < w - 1) i + 1 else -1, i - w, i + w)) if (j in 0 until w * h && free(j)) {
                    take(j)
                    stack += j
                }
            }
        }

        private fun half(px: IntArray) = IntArray(w * h) { i ->
            val o = 2 * (i / w) * width + 2 * (i % w)
            fun one(shift: Int) = ((px[o] ushr shift and 255) + (px[o + 1] ushr shift and 255) + (px[o + width] ushr shift and 255) + (px[o + width + 1] ushr shift and 255) + 2) / 4
            255 shl 24 or (one(16) shl 16) or (one(8) shl 8) or one(0)
        }

        /** Zählt dazu, was sich von [a] nach [b] ändert. Eine Kante, die um einen halben Punkt danebenliegt, ist keine Bewegung. */
        private fun moved(a: IntArray, b: IntArray, out: FloatArray) {
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val i = y * w + x
                val d = MotionShot.far(a[i], b[i])
                if (d < 1.5f) continue
                val slope = max(max(MotionShot.far(a[i - 1], a[i]), MotionShot.far(a[i + 1], a[i])), max(MotionShot.far(a[i - w], a[i]), MotionShot.far(a[i + w], a[i])))
                out[i] += max(0f, d - 0.4f * slope)
            }
        }

        private companion object {
            /** So gleichmäßig muss es sich rühren: der ruhigere Teil des Videos gegenüber dem Schnitt. */
            const val EVEN = 0.4f

            /** Ab diesem Anteil in nur zwei Abschnitten war es bloß einmal da. */
            const val ONCE = 0.75f
        }
    }
}
