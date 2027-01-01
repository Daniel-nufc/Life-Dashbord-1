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

    @Test
    fun `ein Jahr verteilt sich ueber die Monate`() {
        // Im August war Urlaub: Dessen Fotos sind alle etwas besser, aber nicht viel
        val months = List(20) { if (it < 10) 8 else it - 9 }
        val worth = List(20) { if (it < 10) 1f - it * 0.001f else 0.9f }
        assertEquals((0..9).toList(), Highlights.choose(worth, { _, _ -> 0f }, 10).sorted())
        assertTrue(Highlights.choose(worth, { _, _ -> 0f }, 10, crowd = months::get).map(months::get).toSet().size >= 8)
    }

    @Test
    fun `aus einem vollen Jahr kommt jeder Monat dran und jeder Favorit`() {
        // 5000 im Juli, je 20 in den anderen
        val months = List(5220) { if (it < 120) 1 + it / 20 else if (it < 5120) 7 else 8 + (it - 5120) / 20 }
        val year = Highlights.Year(months::get) { it == 777 || it == 3 }
        val seen = year.glance(months.size)!!
        assertEquals(Highlights.GLANCED, seen.size)
        assertTrue((0 until 120).all { it in seen } && (5120 until 5220).all { it in seen } && 777 in seen)
        val july = seen.filter { it in 120 until 5120 }.sorted()
        assertTrue(july.first() < 300 && july.last() > 4900)
        assertEquals(null, year.glance(200))
        val closer = year.closer(seen.sorted().map { listOf(it) })
        assertEquals(Highlights.NEARER, closer.size)
        assertEquals((1..12).toSet(), closer.map { months[it[0]] }.toSet())
        assertTrue(listOf(777) in closer && listOf(3) in closer)
    }

    /** Ein beschriebenes Blatt auf dem Tisch ist kein Motiv, ein Sonnenuntergang schon. */
    @Test
    fun `ein Zettel kommt nicht in den Beitrag`() = loadModels().use { m ->
        val w = 384
        val sheet = RgbImage(w, 512, IntArray(w * 512) { i ->
            val x = i % w; val y = i / w
            val ink = x in 50..330 && y in 40..470 && y % 18 < 5 && (x * 7 + y / 18 * 31) % 23 > 5 && x % 41 > 6
            if (x < 24 || x > 360 || y < 16 || y > 496) 0xFF7A5A3C.toInt() else if (ink) 0xFF303030.toInt() else 0xFFF4F2EC.toInt()
        })
        val sky = RgbImage(w, 512, IntArray(w * 512) { i ->
            val x = i % w; val y = i / w
            val sun = (x - 190) * (x - 190) + (y - 300) * (y - 300) < 900
            if (y > 340) 0xFF241C28.toInt() else if (sun) 0xFFFFE9B0.toInt() else 0xFF000000.toInt() or ((110 + y / 3) shl 16) or ((60 + y / 4) shl 8) or (120 - y / 6)
        })
        val c = Composer(m)
        assertTrue(c.whole(sheet).paper)
        assertTrue(!c.whole(sky).paper)
        assertTrue((c.glance(sheet) ?: 0f) <= 0.5f, "höchstens ganz hinten")
        assertEquals(0, await { Highlights.find(c, listOf(0L, hour), { if (it == 0) sky else sheet }) }.all.first().index)
    }

    /** 1000 Fotos, immer zwei gleiche hintereinander, das zweite scharf: Angesehen wird nicht jedes, genommen trotzdem das scharfe. */
    @Test
    fun `auch im vollen Jahr kommt das schaerfere aus einer Serie`() = loadModels().use { m ->
        fun scene(k: Int, sharp: Boolean) = RgbImage(96, 128, IntArray(96 * 128) { i ->
            val x = i % 96; val y = i / 96; val s = 10 + k * 3
            val on = ((x / s + y / s) % 2).let { if (sharp) it * 1f else 0.1f + 0.8f * it }
            val v = (50 + 160 * on).toInt()
            0xFF shl 24 or ((v * (k % 3 + 1) / 3) shl 16) or ((v * (k % 2 + 1) / 2) shl 8) or v / 2
        })
        val times = List(1000) { it / 2 * 600_000L + it % 2 * 1000 }
        var loads = 0
        val year = Highlights.Year({ it / 84 + 1 }) { false }
        val h = await { Highlights.find(Composer(m), times, { loads++; scene(it / 2 % 6, it % 2 == 1) }, year) }
        assertTrue(h.all.isNotEmpty() && h.all.all { it.index % 2 == 1 && it.index in it.twins }, "${h.all.map { it.index }}")
        assertEquals(h.all.size, h.all.map { it.index }.toSet().size)
        assertTrue(loads <= Highlights.GLANCED + Highlights.NEARER + 120, "$loads")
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
