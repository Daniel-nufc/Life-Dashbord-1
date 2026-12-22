package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals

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
}
