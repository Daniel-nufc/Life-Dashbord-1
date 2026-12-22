package app.blickwinkel.composer

/**
 * Rundumblick: einmal durch den Raum schwenken, alles Schöne merken und am Ende zum besten Motiv zurückführen.
 * [T] ist, was die Kamera zum Zurückführen braucht (Ausschnitte und Lage des Handys).
 */
class Tour<T>(private val stops: Int = STOPS) {
    private var bestRank = Float.NEGATIVE_INFINITY
    var best: T? = null
        private set
    var seen = 0
        private set

    /** Namen der Funde, der schönste zuerst. */
    val names get() = ranked.entries.sortedByDescending { it.value }.map { it.key }
    private val ranked = LinkedHashMap<String, Float>()
    val done get() = seen >= stops

    fun add(item: T, s: Suggestion, label: String) {
        seen++
        // Etwas mit Namen (Adventskranz) ist mehr wert als ein bloß gefälliger Ausschnitt
        val rank = s.score + (if (s.name != null) NAMED else 0f)
        ranked.merge(label, rank) { a, b -> maxOf(a, b) }
        if (rank > bestRank) {
            bestRank = rank
            best = item
        }
    }

    companion object {
        const val STOPS = 6
        const val NAMED = 0.8f
    }
}
