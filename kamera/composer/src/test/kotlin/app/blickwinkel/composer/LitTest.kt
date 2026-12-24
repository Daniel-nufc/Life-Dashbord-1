package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LitTest {
    private fun image(color: (Int, Int) -> Int) = RgbImage(120, 160, IntArray(120 * 160) { color(it % 120, it / 120) })
    private fun grey(v: Int) = (255 shl 24) or v * 0x010101
    private fun RgbImage.mean() = pixels.map { it and 255 }.average() / 255

    @Test
    fun `ein Bild bei Tageslicht bleibt genau, wie es ist`() {
        val day = image { x, y -> grey(60 + (x + y) % 120) }
        assertSame(day, day.lit())
    }

    @Test
    fun `ein dunkles Zimmer wird hell genug zum Erkennen`() {
        val room = image { x, y -> grey(10 + (x + y) % 30) }
        val lit = room.lit()
        assertEquals(0.38, lit.mean(), 0.03)
        // Was heller war, bleibt heller
        assertTrue((lit.pixels[29] and 255) > (lit.pixels[0] and 255) + 60)
    }

    @Test
    fun `leuchtende Schilder in der Nacht reissen nicht aus`() {
        val street = image { x, _ -> if (x < 10) grey(200) else grey(8) }
        val lit = street.lit()
        assertTrue((lit.pixels[0] and 255) < 250, "${lit.pixels[0] and 255}")
    }

    @Test
    fun `eine schwarze Aufnahme macht keinen Fehler`() {
        val black = image { _, _ -> grey(0) }
        assertEquals(0.0, black.lit().mean())
    }
}
