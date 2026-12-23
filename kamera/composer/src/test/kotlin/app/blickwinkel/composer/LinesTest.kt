package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinesTest {
    /** Himmel und Meer, davor ein dunkler Hang, der von links unten schräg ansteigt. */
    private fun coast() = RgbImage(300, 400, IntArray(300 * 400) { i ->
        val x = (i % 300) / 300f
        val y = (i / 300) / 400f
        when {
            y > 1f - 0.8f * x && y > 0.45f -> 0xFF26401E.toInt()
            y < 0.6f -> 0xFF8FC4F0.toInt()
            else -> 0xFF1E4E86.toInt()
        }
    })

    @Test
    fun `findet Horizont und Hang`() {
        val all = Lines.guiding(Lines.find(coast()))
        val horizon = assertNotNull(all.firstOrNull { it.level }, "$all")
        assertEquals(0.6f, horizon.y1, 0.03f)
        val slope = assertNotNull(all.firstOrNull { !it.level }, "$all")
        // Beginnt unten am Rand und führt nach oben ins Bild
        assertTrue(slope.y1 > 0.9f && slope.x1 < 0.15f && slope.y2 < slope.y1, "$slope")
        assertTrue(abs(1f - 0.8f * slope.x2 - slope.y2) < 0.06f, "$slope")
    }

    @Test
    fun `eine glatte Wand hat keine Linien`() {
        assertTrue(Lines.find(RgbImage(90, 120, IntArray(90 * 120) { 0xFF808080.toInt() })).isEmpty())
    }

    @Test
    fun `Linie wird auf den Ausschnitt umgerechnet`() {
        val l = Line(0f, 1f, 1f, 0f, 1f)
        val half = assertNotNull(l.within(Frame(0f, 0.5f, 0.5f, 0.5f)))
        assertEquals(0f, half.x1, 0.001f)
        assertEquals(1f, half.y1, 0.001f)
        assertEquals(1f, half.x2, 0.001f)
        assertEquals(0f, half.y2, 0.001f)
        assertNull(l.within(Frame(0f, 0f, 0.3f, 0.3f)))
    }

    @Test
    fun `Linien quer durchs Bild oder ohne Rand führen nicht hinein`() {
        assertNull(Line(0f, 0.5f, 1f, 0.52f, 1f).leading(), "waagerecht")
        assertNull(Line(0.4f, 0.7f, 0.6f, 0.4f, 1f).leading(), "beginnt mitten im Bild")
        assertNotNull(Line(0.6f, 0.5f, 0.05f, 1f, 1f).leading())
    }

    @Test
    fun `Hilfslinien bleiben im Bild und die Spirale endet beim Motiv`() {
        for (g in Grid.entries) for (aspect in listOf(0.75f, 1f, 1.33f)) for (l in g.lines(aspect)) for ((x, y) in l) assertTrue(x in 0f..1f && y in 0f..1f, "$g $x $y")
        for (x in listOf(0.28f, 0.72f)) for (y in listOf(0.28f, 0.72f)) {
            val spiral = Grid.SPIRAL.lines(0.75f, x to y).single()
            val (ex, ey) = spiral.last()
            assertTrue(hypot(ex - x, ey - y) < 0.06f, "$ex $ey statt $x $y")
            // Ein durchgehender Zug ohne Sprünge
            assertTrue(spiral.zipWithNext().all { (a, b) -> hypot(a.first - b.first, a.second - b.second) < 0.2f })
        }
        assertEquals(Grid.entries.toSet(), generateSequence(Grid.GOLDEN) { it.next() }.take(Grid.entries.size).toSet())
    }
}
