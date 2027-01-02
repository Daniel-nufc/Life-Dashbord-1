package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FormatTest {
    @Test
    fun `Ausschnitt hat das richtige Seitenverhältnis und liegt mittig im Kamerabild`() {
        val f = Frame(0.2f, 0.1f, 0.5f, 0.5f)
        for (t in Format.entries) {
            val c = t.crop(f)
            assertEquals(t.ratio, c.width * 3 / (c.height * 4), 1e-4f, t.title)
            assertEquals(f.centerX, c.centerX, 1e-5f)
            assertEquals(f.centerY, c.centerY, 1e-5f)
            assertEquals(1f, maxOf(c.width / f.width, c.height / f.height), 1e-5f)
        }
    }

    @Test
    fun `quer dreht sich das Format mit, nur auf Wunsch nicht`() {
        for (t in Format.entries) {
            val wide = t.cut(1200, 900, 0.3f, 0f, 1.2f)
            assertEquals(1 / t.ratio, wide.width * 1200 / (wide.height * 900), 1e-4f, t.title)
            val tall = t.cut(1200, 900, 0.3f, 0f, 1.2f, tall = true)
            assertEquals(t.ratio, tall.width * 1200 / (tall.height * 900), 1e-4f, t.title)
            assertEquals(t.cut(900, 1200, 0.3f, 0f, 1.2f), t.cut(900, 1200, 0.3f, 0f, 1.2f, tall = true))
        }
    }

    @Test
    fun `etwas weiter oder enger bleibt der Ausschnitt im Bild und behält seine Form`() {
        for (f in listOf(Frame(0f, 0f, 1f, 1f), Frame(0f, 0.7f, 0.3f, 0.3f), Frame(0.1f, 0.0f, 0.8f, 1f), Frame(0.4f, 0.4f, 0.2f, 0.15f))) for (k in listOf(1.05f, 0.95f)) {
            val g = f.scaled(k)
            assertTrue(g.left >= 0f && g.top >= 0f && g.right <= 1.0001f && g.bottom <= 1.0001f, "$f -> $g")
            assertEquals(f.width / f.height, g.width / g.height, 1e-4f)
            assertTrue(f.nested(g) > 0.94f, "$f -> $g")
        }
        assertEquals(0.19f, Frame(0.4f, 0.4f, 0.2f, 0.2f).scaled(0.95f).width, 1e-5f)
    }
}
