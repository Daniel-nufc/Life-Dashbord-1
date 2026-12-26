package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Glättet das Handwackeln einer Einstellung. [moves]: wie jedes Bild gegenüber dem vorigen liegt, das erste ist [Pose] ohne alles.
 * [fix] sagt je Bild, wo das liegt, was eine ruhige Kamera gezeigt hätte.
 */
internal class Steady private constructor(private val real: List<Pose>, val fix: List<Pose>, /** So viel enger muss der Ausschnitt sein, damit am Rand nichts fehlt. */ val zoom: Float, /** Die ruhige Kamera steht ganz. */ val fixed: Boolean) {
    /** Wie das Bild [i] wirklich liegt, gegenüber dem ersten. */
    fun real(i: Int) = real[i]

    companion object {
        /** So viel enger darf es werden. Mehr als ein Sechstel vom Rand ist kein ruhigeres Bild wert. */
        private val ZOOMS = listOf(1.03f, 1.06f, 1.1f, 1.16f)

        /** Über so viele Sekunden wird die Fahrt geglättet, am liebsten lange. */
        private val SECONDS = listOf(1.2f, 0.8f, 0.5f, 0.35f, 0.25f)

        /**
         * [aspect]: Höhe durch Breite des Bildes. [free]: wie viel sich waagerecht ohnehin schieben lässt, weil hochkant aus einem Querbild geschnitten wird.
         * So wenig Rand wie möglich, so ruhig wie nötig: am liebsten steht die Kamera ganz, sonst gleitet sie.
         */
        fun of(moves: List<Pose>, fps: Float, aspect: Float, free: Float): Steady {
            val real = moves.runningReduce { all, next -> next.after(all) }
            // Was am Ende noch zittern darf: ein Viertel davon, oder so wenig, dass es keiner sieht
            fun jitter(p: List<Pose>) = hypot(jitter(p.map { it.x }, 0.1f * fps), jitter(p.map { it.y }, 0.1f * fps))
            val enough = max(0.0004f, 0.25f * jitter(real))
            for (zoom in ZOOMS) {
                // Der Ausschnitt ist um diesen Anteil kleiner als das Bild
                val room = (1 - 1 / zoom) / 2
                val one = still(real).back()
                val still = real.map { it.after(one) }
                if (still.all { inside(it, room, free, aspect) }) return Steady(real, still, zoom, true)
                for (s in SECONDS) {
                    val calm = glide(real, s * fps)
                    if (s != SECONDS[0] && jitter(calm) > enough) break
                    val fix = real.indices.map { real[it].after(calm[it].back()) }
                    if (fix.all { inside(it, room, free, aspect) }) return Steady(real, fix, zoom, false)
                }
            }
            // Zu wild zum Ganz-Glätten: überall gleich viel weniger, sodass es am Rand gerade noch reicht. Hart begrenzt würde es ruckeln
            val room = (1 - 1 / ZOOMS.last()) / 2
            val calm = glide(real, 0.35f * fps)
            val fix = real.indices.map { real[it].after(calm[it].back()) }
            val part = (20 downTo 0).map { it / 20f }.first { k -> fix.all { inside(it.part(k), room, free, aspect) } }
            return Steady(real, fix.map { it.part(part) }, ZOOMS.last(), false)
        }

        /** Alles, wie es ist. */
        fun none(count: Int) = List(count) { Pose() }.let { Steady(it, it, 1f, true) }

        /** Nur ein Teil dieser Bewegung. */
        private fun Pose.part(k: Float) = Pose(1 + (re - 1) * k, im * k, x * k, y * k)

        /** Bleibt das Bild an allen vier Ecken groß genug? */
        private fun inside(p: Pose, room: Float, free: Float, aspect: Float): Boolean {
            val turn = 0.5f * abs(p.im)
            val grow = 0.5f * max(0f, p.re - 1)
            return abs(p.x) + turn * aspect + grow <= room + free && abs(p.y) + turn + grow * aspect <= room * aspect
        }

        /** Die Mitte zwischen den äußersten Lagen. */
        private fun still(all: List<Pose>): Pose {
            fun mid(of: (Pose) -> Float) = (all.minOf(of) + all.maxOf(of)) / 2
            return Pose(mid { it.re }, mid { it.im }, mid { it.x }, mid { it.y })
        }

        /** Dieselbe Fahrt ohne Zittern. Am Rand wird gespiegelt, sonst bliebe die Kamera dort stehen. */
        private fun glide(all: List<Pose>, sigma: Float) = List(4) { k -> smoothed(FloatArray(all.size) { i -> all[i].let { p -> floatArrayOf(p.re, p.im, p.x, p.y)[k] } }, sigma) }
            .let { (re, im, x, y) -> all.indices.map { Pose(re[it], im[it], x[it], y[it]) } }

        /** Glockenkurve; über die Enden hinaus geht es punktgespiegelt weiter. */
        fun smoothed(v: FloatArray, sigma: Float): FloatArray {
            if (v.size < 3 || sigma < 0.3f) return v
            val r = min(v.size - 1, ceil(2.5f * sigma).toInt())
            val w = FloatArray(r + 1) { exp(-it * it / (2 * sigma * sigma)) }
            return FloatArray(v.size) { i ->
                var sum = 0f
                var n = 0f
                for (d in -r..r) {
                    val j = i + d
                    val s = when {
                        j < 0 -> 2 * v[0] - v[min(v.lastIndex, -j)]
                        j > v.lastIndex -> 2 * v.last() - v[max(0, 2 * v.lastIndex - j)]
                        else -> v[j]
                    }
                    sum += w[abs(d)] * s
                    n += w[abs(d)]
                }
                sum / n
            }
        }

        /** Wie sehr eine Kurve zittert: übliche Abweichung von ihrer geglätteten Fassung. */
        fun jitter(v: List<Float>, sigma: Float): Float {
            if (v.size < 3) return 0f
            val s = smoothed(v.toFloatArray(), sigma)
            return sqrt(v.indices.sumOf { ((v[it] - s[it]) * (v[it] - s[it])).toDouble() } / v.size).toFloat()
        }
    }
}

/**
 * Wohin der hochkante Ausschnitt schaut, je Bild. Wie ein ruhiger Kameramann: Reicht eine Stelle für die ganze Einstellung, bleibt er dort,
 * sonst gleitet er mit, ohne jedes Zucken mitzumachen.
 */
internal object Follow {
    /** Zwischen [low] und [high] muss die Mitte des Ausschnitts liegen, damit das Motiv ganz zu sehen ist; am schönsten bei [best]. null = hier nicht zu sehen. */
    class Want(val low: Float, val high: Float, val best: Float)

    /** [room]: so weit darf die Mitte nach links und rechts. [fallback]: ohne Motiv. */
    fun of(wants: List<Want?>, room: ClosedFloatingPointRange<Float>, fallback: Float, fps: Float): FloatArray {
        val n = wants.size
        fun Float.inRoom() = coerceIn(room.start, room.endInclusive)
        val known = wants.indices.filter { wants[it] != null }
        if (known.isEmpty()) return FloatArray(n) { fallback.inRoom() }
        val low = known.maxOf { wants[it]!!.low }
        val high = known.minOf { wants[it]!!.high }
        if (low <= high) {
            val best = known.map { wants[it]!!.best }.sorted()[known.size / 2]
            return FloatArray(n) { best.coerceIn(low, high).inRoom() }
        }
        // Lücken: von einer bekannten Stelle gerade zur nächsten
        val line = FloatArray(n) { i ->
            val a = known.lastOrNull { it <= i } ?: known.first()
            val b = known.firstOrNull { it >= i } ?: known.last()
            val k = if (a == b) 0f else (i - a) / (b - a).toFloat()
            wants[a]!!.best.inRoom() * (1 - k) + wants[b]!!.best.inRoom() * k
        }
        fun lost(v: FloatArray) = known.maxOf { i -> max(wants[i]!!.low.inRoom() - v[i], v[i] - wants[i]!!.high.inRoom()) }
        // Am ruhigsten ist eine gleichmäßige Fahrt
        val straight = fit(line)
        if (lost(straight) <= 0.002f) return FloatArray(n) { straight[it].inRoom() }
        var out = line
        for (s in listOf(0.7f, 0.5f, 0.35f, 0.25f)) {
            out = Steady.smoothed(line, s * fps)
            if (lost(out) <= 0.01f) break
        }
        return FloatArray(n) { out[it].inRoom() }
    }

    /** Die Gerade, die am besten durch alle Punkte geht. */
    private fun fit(v: FloatArray): FloatArray {
        val m = (v.size - 1) / 2f
        val mean = v.average().toFloat()
        var up = 0f
        var down = 0f
        for (i in v.indices) {
            up += (i - m) * (v[i] - mean)
            down += (i - m) * (i - m)
        }
        val slope = if (down > 0) up / down else 0f
        return FloatArray(v.size) { mean + slope * (it - m) }
    }
}
