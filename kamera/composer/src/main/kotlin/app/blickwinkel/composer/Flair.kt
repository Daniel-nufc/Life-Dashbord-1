package app.blickwinkel.composer

import java.util.Locale

/** Ein fertiges Foto: zu welcher Stimmung welcher Filter selbst ausgesucht wurde und wie stark. [photo]: damit jedes Foto nur einmal zählt. */
data class Pick(val photo: String, val mood: Mood, val look: Look, val amount: Float)

/**
 * Welche Filter jemand wirklich nimmt. Gezählt wird nur, was selbst ausgesucht und danach gespeichert oder geteilt wurde: Beim Durchtippen
 * sieht man sich alle an, und wer einen Vorschlag stehen lässt, hat nichts gewählt.
 *
 * Gelernt wird je Stimmung, sonst sähen nach zwanzig Fotos alle gleich aus. Was bei Abendlicht gefällt, zählt bei Essen nur ein bisschen.
 */
class Flair(private val picks: List<Pick> = emptyList()) {
    val count get() = picks.size

    /** Dasselbe Foto noch einmal: Nur die letzte Fassung zählt. Original und ein ganz weggedrehter Filter sind keine Wahl eines Filters. */
    fun with(p: Pick) = if (p.look == Look.ORIGINAL || p.amount < NOTHING) this else Flair((picks.filter { it.photo != p.photo } + p).takeLast(KEPT))

    /** Beides zusammen, das von hier gilt als das neuere. */
    fun after(older: Flair) = picks.fold(older) { f, p -> f.with(p) }

    /**
     * Dieselben Vorschläge, der liebste zuerst. [looks]: was zu dieser Stimmung passt, das passendste zuerst. Es bleiben gleich viele;
     * nimmt jemand immer etwas anderes, rückt das an die Stelle des letzten.
     */
    fun order(mood: Mood, looks: List<Pair<Look, Float>>): List<Pair<Look, Float>> {
        if (picks.isEmpty() || looks.isEmpty()) return looks
        // Was zuletzt gewählt wurde, zählt mehr. Das Alter zählt je Stimmung: Zehn Essensfotos machen das Abendlicht nicht vergessen
        val here = HashMap<Look, Float>()
        val elsewhere = HashMap<Look, Float>()
        val ages = HashMap<Mood, Int>()
        for (p in picks.asReversed()) (if (p.mood == mood) here else elsewhere).merge(p.look, Math.pow(FADE, (ages.merge(p.mood, 1, Int::plus)!! - 1).toDouble()).toFloat(), Float::plus)
        val marks = LinkedHashMap<Look, Float>()
        looks.forEachIndexed { i, (look, _) -> marks[look] = START.getOrElse(i) { 0f } }
        // Andere Stimmungen geben nur einen Schubs, allein drehen sie nichts um
        for (l in here.keys + elsewhere.keys) marks.merge(l, (here[l] ?: 0f) + minOf(NUDGE, ELSEWHERE * (elsewhere[l] ?: 0f)), Float::plus)
        val best = marks.entries.sortedByDescending { it.value }.map { it.key }.take(looks.size)
        return best.map { l -> l to amount(mood, l, looks.find { it.first == l }?.second ?: USUAL) }
    }

    /** Wer einen Filter bei dieser Stimmung immer schwächer dreht, bekommt ihn gleich schwächer. [usual]: so stark wäre er sonst. */
    fun amount(mood: Mood, look: Look, usual: Float): Float {
        val own = picks.filter { it.look == look && it.mood == mood }.takeLast(AMOUNTS)
        if (own.isEmpty()) return usual
        return ((usual * CAUTION + own.fold(0f) { a, p -> a + p.amount }) / (CAUTION + own.size)).coerceIn(0f, 1f)
    }

    /** Wo die Wahl schon anders ausfällt als der übliche Vorschlag, die am besten belegten zuerst. */
    fun habits(): List<Pair<Mood, Look>> = picks.groupBy { it.mood }.entries.sortedByDescending { it.value.size }.mapNotNull { (mood, _) ->
        val usual = looksFor(mood)
        order(mood, usual).first().first.takeIf { it != usual.first().first }?.let { mood to it }
    }

    /** Zum Merken; [of] liest es wieder. */
    override fun toString() = picks.joinToString("\n") { String.format(Locale.ROOT, "%s;%s;%.2f;%s", it.mood.name, it.look.name, it.amount, it.photo) }

    companion object {
        /** Unlesbares fällt weg, auch Filter, die es nicht mehr gibt. */
        fun of(text: String) = Flair(text.lines().mapNotNull { l ->
            val p = l.split(';', limit = 4)
            if (p.size < 4) return@mapNotNull null
            val mood = Mood.entries.find { it.name == p[0] } ?: return@mapNotNull null
            val look = Look.entries.find { it.name == p[1] } ?: return@mapNotNull null
            Pick(p[3], mood, look, p[2].toFloatOrNull()?.takeIf { it in 0f..1f } ?: return@mapNotNull null)
        }.takeLast(KEPT))

        private const val KEPT = 200
        private const val NOTHING = 0.02f

        /** Vorsprung des ersten bis vierten Vorschlags. Zwei gleiche Entscheidungen drehen die ersten beiden um, ein ganz anderer Filter braucht vier. */
        private val START = listOf(3f, 1.6f, 1.2f, 0.8f)
        private const val FADE = 0.93
        private const val ELSEWHERE = 0.12f
        private const val NUDGE = 1.2f
        private const val USUAL = 0.8f
        private const val AMOUNTS = 12
        private const val CAUTION = 2f
    }
}
