package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SymmetryTest {
    /** Ein Giebelhaus vor glattem Himmel, Mitte bei [x] (0..1). [door] macht es schief. */
    private fun house(x: Float, wide: Float = 0.25f) = RgbImage(300, 400, IntArray(300 * 400) { i ->
        val px = (i % 300) / 300f
        val py = (i / 300) / 400f
        val d = abs(px - x)
        val roof = py > 0.3f + d && py < 0.5f && d < wide
        val wall = py in 0.5f..0.85f && d < wide
        val window = py in 0.55f..0.65f && d in 0.08f..0.15f
        val door = py > 0.7f && d < 0.05f
        val v = when { window || door -> 30; roof -> 90; wall -> 200; py > 0.85f -> 110; else -> 160 }
        0xFF shl 24 or (v shl 16) or (v shl 8) or v
    })

    @Test
    fun `ein Haus wird genau in die Mitte gerückt`() {
        val f = Frame(0.05f, 0.1f, 0.8f, 0.8f)
        val g = assertNotNull(Symmetry(house(0.52f)).centered(f, Format.CLASSIC))
        assertTrue(abs(g.centerX - 0.52f) < 0.015f, "$g")
        assertTrue(g.left >= 0 && g.right <= 1.0001f && g.top >= 0 && g.bottom <= 1.0001f && g.width >= 0.8f * f.width, "$g")
    }

    @Test
    fun `steht es schon in der Mitte, bleibt der Rahmen`() = assertNull(Symmetry(house(0.5f)).centered(Frame(0.1f, 0.1f, 0.8f, 0.8f), Format.CLASSIC))

    @Test
    fun `beim blossen Verschieben bleibt die Groesse und der Rahmen im Bild`() {
        val s = Symmetry(house(0.52f))
        val g = assertNotNull(s.moved(Frame(0.05f, 0.1f, 0.8f, 0.8f)))
        assertTrue(abs(g.centerX - 0.52f) < 0.015f && g.width == 0.8f, "$g")
        assertNull(s.moved(Frame(0f, 0f, 1f, 1f)), "dafür ist kein Platz")
    }

    @Test
    fun `eine glatte Wand und ein schraeger Weg haben keine Achse`() {
        assertNull(Symmetry(RgbImage(300, 400, IntArray(120_000) { 0xFF808080.toInt() })).centered(Frame.FULL, Format.CLASSIC))
        val path = RgbImage(300, 400, IntArray(120_000) { i -> if ((i % 300) + (i / 300) / 2 in 150..190) 0xFFE0E0E0.toInt() else 0xFF405030.toInt() })
        assertNull(Symmetry(path).centered(Frame(0.1f, 0.1f, 0.8f, 0.8f), Format.CLASSIC))
    }
}
