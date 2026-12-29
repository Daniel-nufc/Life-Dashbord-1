package app.blickwinkel.composer

import java.util.Locale

/**
 * Ein fertiges Foto: zu welcher Stimmung welcher Filter gespeichert oder geteilt wurde und wie stark.
 * [photo]: damit jedes Foto nur einmal zählt. [own]: selbst ausgesucht, false = so gelassen, wie die App es vorschlug.
 */
data class Pick(val photo: String, val mood: Mood, val look: Look, val amount: Float, val own: Boolean = true)

/**
 * Welche Filter jemand wirklich nimmt. Gezählt wird nur, was gespeichert oder geteilt wurde: Beim Durchtippen sieht man sich alle an.
 *
 * Gelernt wird je Stimmung, sonst sähen nach zwanzig Fotos alle gleich aus. Was bei Abendlicht gefällt, zählt bei Essen nur ein bisschen.
 */
class Flair(private val picks: List<Pick> = emptyList()) {
    val count get() = picks.size

    /** Dasselbe Foto noch einmal gespeichert: Nur die letzte Fassung zählt. Original ist keine Wahl eines Filters. */
    fun with(p: Pick) = if (p.look == Look.ORIGINAL) this else Flair((picks.filter { it.photo != p.photo } + p).takeLast(KEPT))

    /** Was zuletzt gewählt wurde, zählt mehr, und Ausgesuchtes mehr als bloß Hingenommenes. */
    private fun weight(p: Pick, age: Int, mood: Mood) = Math.pow(FADE, age.toDouble()).toFloat() * (if (p.mood == mood) 1f else ELSEWHERE) * if (p.own) 1f else LEFT

    /**
     * Dieselben Vorschläge, der liebste zuerst. [looks]: was zu dieser Stimmung passt, das passendste zuerst. Es bleiben gleich viele;
     * nimmt jemand immer etwas anderes, rückt das an die Stelle des letzten.
     */
    fun order(mood: Mood, looks: List<Pair<Look, Float>>): List<Pair<Look, Float>> {
        if (picks.isEmpty() || looks.isEmpty()) return looks
        val marks = LinkedHashMap<Look, Float>()
        looks.forEachIndexed { i, (look, _) -> marks[look] = START.getOrElse(i) { 0f } }
        // Das Alter zählt je Stimmung: Zehn Essensfotos machen das Abendlicht nicht vergessen
        val ages = HashMap<Mood, Int>()
        for (p in picks.asReversed()) marks.merge(p.look, weight(p, ages.merge(p.mood, 1, Int::plus)!! - 1, mood), Float::plus)
        val best = marks.entries.sortedByDescending { it.value }.map { it.key }.take(looks.size)
        return best.map { l -> l to amount(l, looks.find { it.first == l }?.second ?: USUAL) }
    }

    /** Wer einen Filter immer schwächer dreht, bekommt ihn gleich schwächer. [usual]: so stark wäre er sonst. */
    fun amount(look: Look, usual: Float): Float {
        val own = picks.filter { it.look == look }.takeLast(AMOUNTS)
        if (own.isEmpty()) return usual
        return ((usual * CAUTION + own.fold(0f) { a, p -> a + p.amount }) / (CAUTION + own.size)).coerceIn(0f, 1f)
    }

    /** Wo die Wahl schon anders ausfällt als der übliche Vorschlag, die am besten belegten zuerst. */
    fun habits(): List<Pair<Mood, Look>> = picks.groupBy { it.mood }.entries.sortedByDescending { it.value.size }.mapNotNull { (mood, _) ->
        val usual = looksFor(mood)
        order(mood, usual).first().first.takeIf { it != usual.first().first }?.let { mood to it }
    }

    /** Zum Merken; [of] liest es wieder. */
    override fun toString() = picks.joinToString("\n") { String.format(Locale.ROOT, "%s;%s;%.2f;%d;%s", it.mood.name, it.look.name, it.amount, if (it.own) 1 else 0, it.photo) }

    companion object {
        /** Unlesbares fällt weg, auch Filter, die es nicht mehr gibt. */
        fun of(text: String) = Flair(text.lines().mapNotNull { l ->
            val p = l.split(';', limit = 5)
            if (p.size < 5) return@mapNotNull null
            val mood = Mood.entries.find { it.name == p[0] } ?: return@mapNotNull null
            val look = Look.entries.find { it.name == p[1] } ?: return@mapNotNull null
            Pick(p[4], mood, look, p[2].toFloatOrNull()?.takeIf { it in 0f..1f } ?: return@mapNotNull null, p[3] == "1")
        }.takeLast(KEPT))

        private const val KEPT = 200

        /** Vorsprung des ersten bis vierten Vorschlags. Zwei gleiche Entscheidungen drehen die ersten beiden um, ein ganz anderer Filter braucht vier. */
        private val START = listOf(3f, 1.6f, 1.2f, 0.8f)
        private const val FADE = 0.93
        private const val ELSEWHERE = 0.12f
        private const val LEFT = 0.3f
        private const val USUAL = 0.8f
        private const val AMOUNTS = 12
        private const val CAUTION = 2f
    }
}
