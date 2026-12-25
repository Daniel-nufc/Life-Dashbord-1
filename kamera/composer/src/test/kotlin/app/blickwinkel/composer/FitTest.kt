package app.blickwinkel.composer

import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FitTest {
    /** Himmel und Wiese, rechts eine kleine Hütte. */
    private fun hut(w: Int, h: Int, cx: Float) = RgbImage(w, h, IntArray(w * h) { i ->
        val x = (i % w - cx * w) / h
        val y = i / w / h.toFloat()
        when {
            x in -0.12f..0.12f && y in 0.45f..0.72f -> 0xFF8A4B2A.toInt()
            y in 0.33f..0.45f && kotlin.math.abs(x) < (y - 0.33f) * 1.4f -> 0xFF4A2A20.toInt()
            y < 0.6f -> 0xFF9CC0E8.toInt()
            else -> (0xFF5C8A48.toInt() + if (hypot(x * 40, y * 40).toInt() % 2 == 0) 0x040804 else 0)
        }
    })

    @Test
    fun `der Ausschnitt hat genau das Seitenverhältnis und bleibt im Bild`() = loadModels().use { m ->
        val c = Composer(m)
        for ((w, h) in listOf(800 to 600, 600 to 800, 700 to 700)) for (ratio in listOf(0.8f, 4f / 3)) {
            val f = c.fit(hut(w, h, 0.75f), ratio)
            assertEquals(ratio, f.width * w / (f.height * h), 0.01f, "$w x $h")
            assertTrue(f.left >= 0 && f.top >= 0 && f.right <= 1.0001f && f.bottom <= 1.0001f && maxOf(f.width, f.height) > 0.999f, "$f")
        }
        // Fällt fast nichts weg, wird nur gerade abgeschnitten
        val near = c.fit(RgbImage(402, 500, IntArray(402 * 500)), 0.8f)
        assertEquals(0.5f, near.centerX, 0.001f)
    }

    @Test
    fun `die Hütte am Rand bleibt drauf`() = loadModels().use { m ->
        for (x in listOf(0.2f, 0.8f)) {
            val f = Composer(m).fit(hut(1000, 700, x), 0.8f)
            assertTrue(x - 0.08f > f.left && x + 0.08f < f.right, "Hütte bei $x, gezeigt wird $f")
        }
    }
}
