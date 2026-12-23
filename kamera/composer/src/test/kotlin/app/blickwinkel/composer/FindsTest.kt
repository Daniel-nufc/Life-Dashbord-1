package app.blickwinkel.composer

import javax.imageio.ImageIO
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FindsTest {
    /** Weiter Strand unter blassem Himmel, irgendwo darin klein eine Person. */
    private fun beach(w: Int, h: Int, x0: Int, y0: Int, size: Int): RgbImage {
        val someone = ImageIO.read(javaClass.getResource("/gesichter/151.jpg")).toRgb().resample(Frame.FULL, size, size * 4 / 3)
        val px = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            val inX = x - x0
            val inY = y - y0
            if (inX in 0 until size && inY in 0 until size * 4 / 3) someone.pixels[inY * size + inX]
            else if (y < h * 0.4f) { val g = 196 + y * 40 / h; (0xFF shl 24) or ((g - 10) shl 16) or (g shl 8) or (g + 12) }
            else { val g = (168 + 10 * sin(x / 31f + y / 9f) + 6 * sin(y / 4f)).toInt(); (0xFF shl 24) or (g shl 16) or ((g - 16) shl 8) or (g - 44) }
        }
        return RgbImage(w, h, px)
    }

    @Test
    fun findetKleinesAuchImQuerformat() {
        loadModels().use { m ->
            for ((w, h) in listOf(1200 to 1600, 1600 to 1200)) {
                val size = 150
                val x0 = w * 2 / 3
                val y0 = h * 45 / 100
                val all = Composer(m).finds(beach(w, h, x0, y0, size), 5f)
                assertTrue(all.isNotEmpty(), "Im Bild $w x $h nichts gefunden: " + Composer(m).suggest(beach(w, h, x0, y0, size), 5f).joinToString { "${it.motif} ${it.score} ${it.beauty} ${it.frame}" })
                val p = all.first()
                val f = p.format.cut(w, h, p.cropX, p.cropY, p.cropZoom)
                val cx = (x0 + size / 2f) / w
                val cy = (y0 + size * 2 / 3f) / h
                assertTrue(cx in f.left..f.right && cy in f.top..f.bottom, "$w x $h: $f zeigt nicht auf $cx, $cy")
                assertTrue(p.cropZoom > 1.35f, "${p.cropZoom}")
                assertEquals(if (w > h) Format.SQUARE else Format.CLASSIC, p.format)
                assertTrue(p.find != null && f.left >= -0.001f && f.right <= 1.001f && f.top >= -0.001f && f.bottom <= 1.001f)
            }
        }
    }
}
