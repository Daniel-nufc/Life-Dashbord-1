package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log2

/** Mehrere Fotos nebeneinander wie im Profil: drei pro Reihe, das neueste oben links. */
object Feed {
    const val MOST = 9
    const val ROW = 3

    /** Wie ein Foto aus der Ferne wirkt: Helligkeit und Farbe im Mittel. */
    data class Tone(val light: Float, val a: Float, val b: Float) {
        /** Farbe zählt doppelt, sie fällt beim Überfliegen zuerst auf. */
        fun to(o: Tone) = hypot(light - o.light, 2 * hypot(a - o.a, b - o.b))
    }

    fun tone(img: RgbImage): Tone {
        val small = img.resample(Frame.FULL, 24, 32)
        val lab = FloatArray(3)
        val sum = FloatArray(3)
        for (p in small.pixels) {
            Ok.fromRgb(p, lab)
            for (i in 0..2) sum[i] += lab[i]
        }
        val n = small.pixels.size
        return Tone(sum[0] / n, sum[1] / n, sum[2] / n)
    }

    /** Wie viel Gleiches direkt nebeneinander liegt; diagonal stört es weniger. */
    fun sameness(tones: List<Tone>, order: List<Int>): Float {
        var s = 0f
        for (i in order.indices) for (j in i + 1 until order.size) {
            val dx = abs(i % ROW - j % ROW)
            val dy = j / ROW - i / ROW
            if (dx > 1 || dy > 1) continue
            s += (if (dx + dy == 2) 0.4f else 1f) * exp(-tones[order[i]].to(tones[order[j]]) / 0.12f)
        }
        return s
    }

    /** Beste Reihenfolge, damit sich Helles und Dunkles, Warmes und Kühles abwechseln. Beginnt mit der gewählten und tauscht, solange es besser wird. */
    fun mix(tones: List<Tone>): List<Int> {
        fun improve(start: List<Int>): Pair<List<Int>, Float> {
            var best = start
            var cost = sameness(tones, best)
            while (true) {
                val next = best.indices.flatMap { i -> (i + 1 until best.size).map { j -> best.toMutableList().also { it[i] = best[j]; it[j] = best[i] } } }
                    .map { it to sameness(tones, it) }.minByOrNull { it.second } ?: break
                if (next.second >= cost - 1e-4f) break
                best = next.first
                cost = next.second
            }
            return best to cost
        }
        val own = tones.indices.toList()
        // Von mehreren Anfängen aus, sonst bleibt der Tausch zu zweit manchmal hängen
        return own.indices.map { r -> improve(own.drop(r) + own.take(r)) }.minByOrNull { it.second }?.first ?: own
    }

    /** Filter, die zu möglichst vielen dieser Fotos passen, der beste zuerst; Auto steht immer vorn. */
    fun looks(moods: List<Mood>, count: Int = 6): List<Pair<Look, Float>> {
        val votes = moods.flatMap { m -> looksFor(m).mapIndexed { i, (look, amount) -> Triple(look, amount, 4 - i) } }.groupBy { it.first }
        val ranked = votes.entries.sortedByDescending { e -> e.value.sumOf { it.third } }.map { (l, v) -> l to v.map { it.second }.average().toFloat() }
        val auto = ranked.find { it.first == Look.AUTO } ?: (Look.AUTO to 0.9f)
        return (listOf(auto) + ranked.filter { it.first != Look.AUTO }).take(count)
    }

    /**
     * Um wie viel jedes Foto heller oder dunkler wird ([Knob.EXPOSURE]), damit alle zusammenpassen. Nur der halbe Weg zur Mitte
     * und nach oben höchstens ein kleiner Schritt: Ein Nachtfoto soll Nacht bleiben, und nichts darf ausbrennen.
     */
    fun even(tones: List<Tone>): List<Float> {
        if (tones.size < 2) return tones.map { 0f }
        val mid = tones.map { it.light }.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
        return tones.map { (0.5f * log2(mid / it.light.coerceAtLeast(0.05f)) * 3 / 1.6f).coerceIn(-0.3f, 0.15f) }
    }
}
