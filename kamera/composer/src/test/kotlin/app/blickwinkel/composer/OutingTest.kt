package app.blickwinkel.composer

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OutingTest {
    private val hour = 3_600_000L
    /** [n] Fotos ab Stunde [from], alle fünf Minuten eins. */
    private fun walk(from: Int, n: Int) = List(n) { from * hour + it * 300_000L }

    @Test
    fun `ein Tag mit vielen Fotos ist ein Ausflug, einzelne Schnappschuesse nicht`() {
        val times = walk(10, 3) + walk(34, 12) + walk(100, 9) + walk(200, 30)
        assertEquals(listOf(3..14, 24..53), outings(times))
        assertEquals(emptyList(), outings(emptyList()))
        assertEquals(emptyList(), outings(walk(0, FEW - 1)))
    }

    @Test
    fun `mehrere Tage hintereinander sind eine Reise, ein ruhiger Tag dazwischen trennt`() {
        val trip = walk(10, 20) + walk(34, 20) + walk(58, 20)
        assertEquals(listOf(0..59), outings(trip))
        assertEquals(listOf(0..19, 23..42), outings(walk(10, 20) + walk(34, 3) + walk(58, 20)))
        // Wer jeden Tag viel knipst, bekommt trotzdem nicht das ganze Jahr auf einmal
        val year = (0 until 60).flatMap { walk(10 + 24 * it, 12) }
        val all = outings(year)
        assertTrue(all.size >= 4 && all.sumOf { it.count() } == year.size, "$all")
    }

    @Test
    fun `das Schoenste zuerst, aber nichts, was genauso wirkt`() {
        // 0 und 1 zeigen dasselbe, 2 aehnelt ihnen, 3 ist anders und etwas schwaecher
        val near = arrayOf(floatArrayOf(1f, 0.95f, 0.85f, 0.5f), floatArrayOf(0.95f, 1f, 0.85f, 0.5f), floatArrayOf(0.85f, 0.85f, 1f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f, 1f))
        assertEquals(listOf(0, 3, 2), Highlights.choose(listOf(0.9f, 0.89f, 0.88f, 0.8f), { a, b -> near[a][b] }, 10))
        assertEquals(listOf(0, 3), Highlights.choose(listOf(0.9f, 0.89f, 0.88f, 0.8f), { a, b -> near[a][b] }, 2))
    }

    @Test
    fun `deutlich Schwaecheres ist nicht gleich angekreuzt`() {
        assertEquals(3, Highlights.enough(listOf(0.9f, 0.8f, 0.7f, 0.4f, 0.3f)))
        assertEquals(10, Highlights.enough(List(14) { 0.8f }))
        assertEquals(2, Highlights.enough(listOf(0.5f, 0.1f)))
        assertEquals(0, Highlights.enough(emptyList()))
    }

    /** Zwölfmal dasselbe geknipst: Es muss trotzdem genug für einen Beitrag zur Wahl stehen, aber nur eins ist angekreuzt. */
    @Test
    fun `lauter fast gleiche Fotos sind keine Sackgasse`() = loadModels().use { m ->
        val img = RgbImage(384, 512, IntArray(384 * 512) { i -> val v = 60 + (i % 384 / 24 + i / 384 / 24) % 2 * 120; 0xFF shl 24 or (v shl 16) or (v / 2 shl 8) or 40 })
        val h = await { Highlights.find(Composer(m), walk(10, 12), { img }) }
        assertEquals(1, h.suggested)
        assertEquals(Highlights.MOST, h.all.size)
        assertEquals(h.all.size, h.all.map { it.index }.toSet().size)
        assertTrue(h.all.all { it.twins == listOf(it.index) })
    }

    private fun <T> await(work: suspend () -> T): T {
        var out: Result<T>? = null
        work.startCoroutine(Continuation(EmptyCoroutineContext) { out = it })
        return out!!.getOrThrow()
    }

    @Test
    fun `das staerkste vorn, der Rest wie der Tag verlief`() {
        fun h(i: Int, w: Float) = Highlight(i, w, listOf(i))
        assertEquals(listOf(7, 1, 4, 9), Highlights.inOrder(listOf(h(7, 0.9f), h(9, 0.8f), h(1, 0.7f), h(4, 0.6f))).map { it.index })
    }

    @Test
    fun `sehr viele Fotos werden ueber den ganzen Ausflug verteilt angesehen`() {
        val groups = List(500) { if (it == 250) listOf(it, it) else listOf(it) }
        val some = Highlights.spread(groups, 100)
        assertEquals(100, some.size)
        assertTrue(some.first()[0] < 5 && some.last()[0] >= 495 && groups[250] in some)
    }
}
