package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReelTest {
    @Test
    fun beginntGanzUndEndetImAusschnitt() {
        val crop = Frame(0.55f, 0.6f, 0.3f, 0.28f)
        val r = Reel(3000, 4000, crop, 1080, 1920)
        val a = r.at(0f)
        assertEquals(0f, a.left, 0.5f)
        assertEquals(1080f, a.width, 0.5f)
        assertEquals(1440f, a.height, 0.5f)
        assertEquals(0f, a.pen + a.wipe + a.dim, 0.001f)
        val b = r.at(r.seconds)
        // Der Ausschnitt liegt mittig und füllt die Breite, am Ende mit einem Hauch mehr
        assertEquals(540f, b.left + crop.centerX * b.width, 1f)
        assertEquals(960f, b.top + crop.centerY * b.height, 1f)
        assertEquals(1080 * 1.035f, crop.width * b.width, 3f)
        assertEquals(1f, b.wipe, 0.001f)
        assertEquals(1f, b.dim, 0.001f)
    }

    @Test
    fun ruckeltNicht() {
        for (crop in listOf(Frame(0.55f, 0.6f, 0.3f, 0.28f), Frame(0f, 0.1f, 1f, 0.9f), Frame.FULL)) {
            val r = Reel(3000, 4000, crop, 1080, 1920)
            assertTrue(r.seconds in 3f..8f, "${r.seconds}")
            var last = r.at(0f)
            for (i in 1..(r.seconds * 30).toInt()) {
                val s = r.at(i / 30f)
                assertTrue(abs(s.width / last.width - 1) < 0.09f, "Sprung bei ${i / 30f}")
                // Wo der Ausschnitt gerade zu sehen ist, wandert er ruhig zur Mitte
                assertTrue(abs(s.left + crop.centerX * s.width - last.left - crop.centerX * last.width) < 40f)
                assertTrue(s.wipe >= last.wipe && s.pen >= last.pen && s.dim >= last.dim)
                last = s
            }
        }
    }
}
