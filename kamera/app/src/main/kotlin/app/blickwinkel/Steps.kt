package app.blickwinkel

/**
 * Zurück und vor beim Bearbeiten. Was schnell aufeinander folgt, etwa das Ziehen an einem Regler, zählt als ein Schritt.
 * Unveränderlich, damit Compose jede Änderung sieht.
 */
data class Steps(val now: Edit, val past: List<Edit> = emptyList(), val future: List<Edit> = emptyList(), private val at: Long = NEVER) {
    fun to(e: Edit, time: Long): Steps = when {
        e == now -> this
        // Noch derselbe Schritt. Wer dabei wieder am Anfang ankommt, hat nichts geändert
        time - at < TOGETHER && past.isNotEmpty() -> if (e == past.last()) Steps(e, past.dropLast(1)) else copy(now = e, future = emptyList(), at = time)
        else -> Steps(e, (past + now).takeLast(MOST), at = time)
    }

    /** Änderung der App selbst, etwa der erste Filter: Dafür gibt es keinen eigenen Schritt, sie gilt für alle. „Rückgängig“ nähme sie sonst mit weg. */
    fun quiet(change: (Edit) -> Edit) = copy(now = change(now), past = past.map(change), future = future.map(change))

    fun back() = if (past.isEmpty()) this else Steps(past.last(), past.dropLast(1), listOf(now) + future)
    fun forth() = if (future.isEmpty()) this else Steps(future.first(), past + now, future.drop(1))

    companion object {
        const val TOGETHER = 600L
        private const val MOST = 60
        private const val NEVER = -TOGETHER
    }
}
