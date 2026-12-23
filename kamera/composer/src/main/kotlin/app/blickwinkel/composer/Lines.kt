package app.blickwinkel.composer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Gerade Linie im Bild, Punkte in Anteilen (0..1, y nach unten). [strength]: 0..1, wie deutlich und lang sie ist. */
data class Line(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val strength: Float) {
    val length get() = hypot(x2 - x1, y2 - y1)

    /** Fast waagerecht und lang: Horizont, Wasserkante, Dachkante. Gerechnet für ein Bild im Format 3:4. */
    val level get() = abs(y2 - y1) * 4 < 0.07f * abs(x2 - x1) * 3 + 0.03f && abs(x2 - x1) > 0.45f

    /** Teil der Linie in [f], umgerechnet auf diesen Ausschnitt; null, wenn sie nicht hindurchläuft. */
    fun within(f: Frame): Line? {
        val ax = (x1 - f.left) / f.width
        val ay = (y1 - f.top) / f.height
        val dx = (x2 - x1) / f.width
        val dy = (y2 - y1) / f.height
        var from = 0f
        var to = 1f
        for ((a, d) in listOf(ax to dx, ay to dy)) {
            if (abs(d) < 1e-6f) {
                if (a !in 0f..1f) return null
            } else {
                from = max(from, min(-a / d, (1 - a) / d))
                to = min(to, max(-a / d, (1 - a) / d))
            }
        }
        return if (to <= from) null else Line(ax + dx * from, ay + dy * from, ax + dx * to, ay + dy * to, strength)
    }

    /**
     * Führt diese Linie das Auge ins Bild? Dann beginnt sie am Rand, läuft schräg und endet irgendwo im Bild.
     * Ergebnis: dieselbe Linie, vom Rand nach innen gerichtet, sonst null.
     */
    fun leading(): Line? {
        val angle = Math.toDegrees(atan2(abs(y2 - y1), abs(x2 - x1)).toDouble())
        if (length < 0.25f || angle !in 14.0..80.0) return null
        val l = if (y1 >= y2) this else Line(x2, y2, x1, y1, strength)
        val atEdge = min(min(l.x1, 1 - l.x1), 1 - l.y1) < 0.07f
        return l.takeIf { atEdge && l.y2 in 0.05f..0.85f && l.x2 in 0.04f..0.96f }
    }
}

/** Findet die langen Linien eines Bildes: Wege, Hänge, Wasserkanten, Geländer, Horizont. */
object Lines {
    private const val W = 96
    private const val H = 128
    private const val ANGLES = 36
    private const val SPAN = W + H

    fun find(img: RgbImage, count: Int = 8): List<Line> {
        val small = img.resample(Frame.FULL, W, H)
        val n = W * H
        val mag = FloatArray(n)
        val dir = IntArray(n)
        // Je Farbe weichzeichnen und die stärkste Kante nehmen: Grün gegen Blau zählt auch bei gleicher Helligkeit
        for (c in 0..2) {
            val a = smooth(smooth(FloatArray(n) { (small.pixels[it] shr (16 - 8 * c) and 255) / 255f }))
            for (y in 0 until H) for (x in 0 until W) {
                val i = y * W + x
                val gx = if (x in 1 until W - 1) a[i + 1] - a[i - 1] else 0f
                val gy = if (y in 1 until H - 1) a[i + W] - a[i - W] else 0f
                val m = sqrt(gx * gx + gy * gy)
                if (m > mag[i]) {
                    mag[i] = m
                    val angle = (atan2(gy, gx) + PI) % PI
                    dir[i] = Math.round(angle / PI * ANGLES).toInt() % ANGLES
                }
            }
        }
        val threshold = max(0.05f, mag.sortedArray()[(n * 0.8f).toInt()])
        val points = (0 until n).filter { mag[it] > threshold }.toIntArray()
        val cosines = FloatArray(ANGLES) { cos(it * PI / ANGLES).toFloat() }
        val sines = FloatArray(ANGLES) { sin(it * PI / ANGLES).toFloat() }
        fun rho(t: Int, i: Int) = Math.round((i % W) * cosines[t] + (i / W) * sines[t]) + SPAN

        // Jede Kante stimmt für die Geraden, auf denen sie liegen könnte
        val votes = Array(ANGLES) { FloatArray(2 * SPAN + 2) }
        fun vote(i: Int, sign: Float) {
            for (d in -1..1) {
                val t = Math.floorMod(dir[i] + d, ANGLES)
                votes[t][rho(t, i)] += sign * min(mag[i], 0.35f) * (if (d == 0) 1f else 0.6f)
            }
        }
        for (i in points) vote(i, 1f)

        val used = BooleanArray(n)
        val out = mutableListOf<Line>()
        repeat(count * 3) {
            var best = 1.5f
            var bt = -1
            var br = 0
            for (t in 0 until ANGLES) for (r in 1..2 * SPAN) {
                val s = votes[t][r - 1] + votes[t][r] + votes[t][r + 1]
                if (s > best) {
                    best = s
                    bt = t
                    br = r
                }
            }
            if (bt < 0) return@repeat
            fun along(i: Int) = -(i % W) * sines[bt] + (i / W) * cosines[bt]
            val near = points.filter { i ->
                val dt = abs(dir[i] - bt)
                !used[i] && min(dt, ANGLES - dt) <= 2 && abs(rho(bt, i) - br) <= 2
            }.sortedBy(::along)
            for (i in near) {
                used[i] = true
                vote(i, -1f)
            }
            for (r in br - 1..br + 1) if (near.size < 8) votes[bt][r] = 0f
            if (near.size < 8) return@repeat
            // Längstes Stück ohne größere Lücke
            var from = 0
            var a = 0
            var b = 0
            for (k in 1..near.size) if (k == near.size || along(near[k]) - along(near[k - 1]) > 5f) {
                if (along(near[k - 1]) - along(near[from]) > along(near[b]) - along(near[a])) {
                    a = from
                    b = k - 1
                }
                from = k
            }
            val length = along(near[b]) - along(near[a])
            if (length < 0.22f * W) return@repeat
            val c = (br - SPAN).toFloat()
            fun x(v: Float) = (c * cosines[bt] - v * sines[bt]) / W
            fun y(v: Float) = (c * sines[bt] + v * cosines[bt]) / H
            val clear = (a..b).sumOf { min(mag[near[it]], 0.35f).toDouble() }.toFloat() / (b - a + 1) / 0.2f
            out += Line(x(along(near[a])), y(along(near[a])), x(along(near[b])), y(along(near[b])), min(1f, clear) * min(1f, length / W))
        }
        return out.sortedByDescending { it.strength }.take(count)
    }

    /** Was sich zu zeigen lohnt: höchstens ein Horizont und zwei Linien, die ins Bild führen, keine doppelt. */
    fun guiding(all: List<Line>): List<Line> {
        val out = mutableListOf<Line>()
        all.firstOrNull { it.level && it.strength > 0.35f }?.let { out += it }
        for (l in all.filter { it.strength > 0.22f }.mapNotNull { it.leading() }) {
            if (out.size == 3 || out.count { !it.level } == 2) break
            if (out.none { hypot(it.x1 - l.x1, it.y1 - l.y1) < 0.12f || hypot(it.x2 - l.x2, it.y2 - l.y2) < 0.08f && !it.level }) out += l
        }
        return out
    }

    private fun smooth(a: FloatArray): FloatArray {
        fun at(x: Int, y: Int) = a[y.coerceIn(0, H - 1) * W + x.coerceIn(0, W - 1)]
        return FloatArray(a.size) { i ->
            var s = 0f
            for (dy in -1..1) for (dx in -1..1) s += at(i % W + dx, i / W + dy)
            s / 9
        }
    }
}
