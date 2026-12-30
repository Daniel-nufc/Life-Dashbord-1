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
    fun findetWinzigeLeuteZumWegputzen() {
        val files = ModelFiles { name -> java.io.RandomAccessFile(java.io.File(System.getProperty("models.dir"), name), "r").use { it.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.length()) } }
        PeopleFinder(files).use { f ->
            val img = beach(1200, 1600, 780, 700, 70)
            val p = f.bystanders(img)
            assertEquals(1, p.size, "$p")
            assertTrue(p[0].centerX in 780 / 1200f..850 / 1200f && p[0].centerY in 700 / 1600f..794 / 1600f, "$p")
            assertEquals(0, f.bystanders(beach(1200, 1600, 2000, 700, 70)).size)
        }
    }

    @Test
    fun schatzIstStrengerAlsEinFund() {
        loadModels().use { m ->
            val c = Composer(m)
            // Eine gemalte Kiste am Strand ist ein Fund, aber nichts zum Posten
            assertTrue(c.finds(beach(1200, 1600, 800, 720, 150), 5f).isNotEmpty())
            assertEquals(null, c.treasure(beach(1200, 1600, 800, 720, 150), 5f))
            assertEquals(null, c.treasure(RgbImage(1200, 1600, IntArray(1200 * 1600) { 0xFF808080.toInt() }), 5f))
            // Beim kurzen Blick fällt Leeres gleich heraus, hochkant wie quer, ein schönes Foto bleibt im Rennen
            for ((w, h) in listOf(384 to 512, 512 to 288)) assertEquals(null, c.glance(RgbImage(w, h, IntArray(w * h) { 0xFF808080.toInt() })))
            val good = ImageIO.read(javaClass.getResource("/gesichter/151.jpg")).toRgb()
            assertTrue(c.glance(good) != null)
        }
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

    @Test
    fun unscharfeStellenSindKeinFund() {
        val face = ImageIO.read(javaClass.getResource("/gesichter/151.jpg")).toRgb()
        fun soft(img: RgbImage, by: Int) = img.resample(Frame.FULL, img.width / by, img.height / by).resample(Frame.FULL, img.width, img.height)
        val clear = crispness(face)!!
        assertTrue(clear > CRISP + 0.1f, "$clear")
        assertTrue(crispness(soft(face, 6))!! < CRISP)
        // Weniger Kontrast ist nicht unschärfer
        val pale = RgbImage(face.width, face.height, IntArray(face.pixels.size) { i -> face.pixels[i].let { p -> (0xFF shl 24) or ((128 + ((p shr 16 and 255) - 128) / 2) shl 16) or ((128 + ((p shr 8 and 255) - 128) / 2) shl 8) or (128 + ((p and 255) - 128) / 2) } })
        assertEquals(clear, crispness(pale)!!, 0.12f)
        assertEquals(null, crispness(RgbImage(200, 200, IntArray(40_000) { 0xFF808080.toInt() })))
        assertEquals(null, crispness(face, Frame(0.5f, 0.5f, 0.01f, 0.01f)))
    }
}
