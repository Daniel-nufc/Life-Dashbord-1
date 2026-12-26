package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Der Ablauf des Films: die Stellen hintereinander, jede genau eine ganze Zahl Bilder lang. */
class Order(val cuts: List<Cut>, val fps: Int) {
    private val counts = cuts.map { max(1, (it.take.length * fps).roundToInt()) }
    private val starts = counts.runningFold(0, Int::plus)

    val frames = starts.last()
    val seconds = frames / fps.toFloat()

    /** Welche Stelle bei Bild [n] läuft. */
    fun cut(n: Int): Int = starts.indexOfLast { it <= n.coerceIn(0, frames - 1) }

    /** Welche Sekunde des Videos bei Bild [n] zu sehen ist. */
    fun second(n: Int): Float = cut(n).let { cuts[it].take.from + (n.coerceIn(0, frames - 1) - starts[it]) / fps.toFloat() }

    /** Von wann bis wann die Stelle [cut] im Film läuft. */
    fun span(cut: Int): ClosedFloatingPointRange<Float> = starts[cut] / fps.toFloat()..starts[cut + 1] / fps.toFloat()

    /** Der gemeinsame Filter, je Stelle etwas heller oder dunkler, damit sie zusammenpassen. */
    fun tones(tone: Toning): List<Toning> = Toning.even(cuts.map { it.light }).map { if (abs(it - 1) < 0.01f) tone else tone.lifted(it) }

    companion object {
        /** Haben alle Videos dieselbe übliche Bildrate, bleibt sie: Umrechnen macht Schwenks ruckelig. */
        fun fps(tapes: List<Float>): Int = tapes.map { if (it > 45) (it / 2).roundToInt() else it.roundToInt() }.distinct().singleOrNull()?.takeIf { it in 24..30 } ?: 30
    }
}

/** Führt den Film vor. Die Bilder am besten der Reihe nach holen, dann läuft jedes Video nur einmal durch. */
class Projector(private val tapes: List<Tape?>, private val order: Order, tone: Toning?) : AutoCloseable {
    private val tones = tone?.let(order::tones)
    private var roll: Roll? = null
    private var cut = -1
    private var at = -1f

    /** Malt Bild [n] in [w] mal [h] Punkten. */
    fun paint(n: Int, w: Int, h: Int, out: IntArray) {
        val c = order.cut(n)
        val second = order.second(n)
        val tape = tapes[order.cuts[c].take.film] ?: return
        val half = 0.5f / tape.fps.coerceAtLeast(5f)
        if (c != cut || at > second + 3 * half) {
            close()
            roll = tape.from(second)
            cut = c
        }
        val r = roll!!
        while (at < second - half) at = r.next() ?: break
        if (at >= 0) r.picture().paint(order.cuts[c].aim(at, second), w, h, out, tones?.get(c))
    }

    override fun close() {
        roll?.close()
        roll = null
        cut = -1
        at = -1f
    }
}

/** Der Originalton einer Stelle, passend für den Film: [RATE] Werte je Sekunde, links und rechts abwechselnd. */
object Sound {
    const val RATE = 48_000
    private const val FADE = RATE / 25

    /** [pcm]: was aufgenommen wurde, [channels] Spuren nebeneinander. Das Ergebnis ist genau [count] Paare lang, kürzerer Ton endet in Stille. Am Anfang und Ende blendet er, sonst knackt es. */
    fun fit(pcm: ShortArray, channels: Int, rate: Int, count: Int): ShortArray {
        val out = ShortArray(2 * count)
        val n = pcm.size / max(1, channels)
        if (n < 2) return out
        val step = rate / RATE.toDouble()
        val real = min(count, ((n - 1) / step).toInt())
        for (i in 0 until real) {
            val p = i * step
            val a = p.toInt()
            val k = (p - a).toFloat()
            val near = min(i, real - 1 - i)
            val fade = if (near >= FADE) 1f else 0.5f - 0.5f * cos(Math.PI.toFloat() * near / FADE)
            for (c in 0..1) {
                val s = min(c, channels - 1)
                val v = pcm[a * channels + s] * (1 - k) + pcm[min(n - 1, a + 1) * channels + s] * k
                out[2 * i + c] = (v * fade).roundToInt().toShort()
            }
        }
        return out
    }
}
