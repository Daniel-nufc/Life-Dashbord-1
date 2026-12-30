package app.blickwinkel.composer

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaletteTest {
    private fun load(f: File): RgbImage = ImageIO.read(f).let { b -> shrinkTo(RgbImage(b.width, b.height, b.getRGB(0, 0, b.width, b.height, null, 0, b.width)), 220f) }
    private fun shrinkTo(i: RgbImage, side: Float) = (side / maxOf(i.width, i.height)).let { k -> i.resample(Frame.FULL, Math.round(i.width * k), Math.round(i.height * k)) }
    private fun dye(photo: RgbImage, p: Palette, amount: Float = 1f) = photo.pixels.copyOf().also { Developer(null, photo, photo.width, photo.height, p).apply(it, 0, amount) }.let { RgbImage(photo.width, photo.height, it) }
    private fun look(photo: RgbImage, l: Look, amount: Float) = photo.pixels.copyOf().also { Developer(l, photo, photo.width, photo.height).apply(it, 0, amount) }.let { RgbImage(photo.width, photo.height, it) }

    @Test
    fun `jedes Foto wird zum Filter`() {
        val photos = File(System.getProperty("faces.dir") ?: "src/test/resources/gesichter").listFiles { f -> f.extension == "jpg" }!!.sorted().map(::load)
        var near = 0f
        var before = 0f
        var today = 0f
        var hard = 0
        var hardToday = 0
        var all = 0
        val rows = mutableListOf<List<RgbImage>>()
        for (i in photos.indices step if (photos.size > 9) 2 else 1) for (d in if (photos.size > 9) listOf(7, 16) else listOf(1)) {
            val a = photos[i]
            val b = photos[(i + d) % photos.size]
            val got = dye(a, Palette.of(b))
            val want = Tone(shrink(b))
            near += want.distance(Tone(shrink(got)))
            before += want.distance(Tone(shrink(a)))
            val (l, amount) = lookLike(a, b)
            val old = look(a, l, amount)
            today += want.distance(Tone(shrink(old)))
            fun lost(x: RgbImage) = x.pixels.count { p -> maxOf(p shr 16 and 255, p shr 8 and 255, p and 255) == 255 || p and 0xFFFFFF == 0 }
            hard += maxOf(0, lost(got) - lost(a))
            hardToday += maxOf(0, lost(old) - lost(a))
            all += a.pixels.size
            if (d == 7 && rows.size < 10) rows += listOf(a, b, got, old)
        }
        println("Abstand: vorher $before, bester Filter $today, aus dem Foto $near; ausgebrannt ${hard / all.toFloat()} statt ${hardToday / all.toFloat()}")
        System.getProperty("photos.out")?.let { out -> ImageIO.write(sheet(rows), "jpg", File(out, "palette.jpg")) }
        assertTrue(near < 0.6f * before && near < today, "vorher $before, bester Filter $today, aus dem Foto $near")
        assertTrue(hard < 0.02f * all, "${hard / all.toFloat()}")
    }

    private fun sheet(rows: List<List<RgbImage>>) = BufferedImage(2 * 4 * 170, 5 * 220, BufferedImage.TYPE_INT_RGB).also { o ->
        rows.forEachIndexed { r, row -> row.forEachIndexed { c, i -> o.createGraphics().drawImage(BufferedImage(i.width, i.height, BufferedImage.TYPE_INT_RGB).also { it.setRGB(0, 0, i.width, i.height, i.pixels, 0, i.width) }, (r / 5 * 4 + c) * 170, r % 5 * 220, 165, 218, null) } }
    }

    @Test
    fun `Schwarz-Weiß bleibt grau, Ränder zählen nicht, dasselbe Foto ändert sich kaum`() {
        val scene = RgbImage(60, 80, IntArray(4800) { i -> val v = 60 + (i / 60) * 2; 0xFF000000.toInt() or (v + 25 shl 16) or (v + 10 shl 8) or v - (i % 60) / 2 })
        val gray = RgbImage(60, 80, IntArray(4800) { i -> (40 + i / 30).let { 0xFF000000.toInt() or it * 0x10101 } })
        dye(scene, Palette.of(gray)).pixels.forEach { p -> assertTrue(maxOf(p shr 16 and 255, p shr 8 and 255, p and 255) - minOf(p shr 16 and 255, p shr 8 and 255, p and 255) < 4) }
        // Bildschirmfoto: dasselbe Bild mit weißen Leisten oben und unten
        val shot = RgbImage(60, 140, IntArray(8400) { i -> if (i / 60 in 30 until 110) scene.pixels[i - 1800] else -1 })
        Palette.of(scene).mean.zip(Palette.of(shot).mean).forEach { (a, b) -> assertTrue(abs(a - b) < 0.02f, "$a $b") }
        val p = Palette.of(scene)
        assertEquals(p, Palette.decode(p.encode()))
        assertNull(Palette.decode("1,2,NaN"))
        assertNotNull(Palette.decode(p.encode()))
    }

    @Test
    fun bunteVorbilderSanfterAufPortraits() {
        fun of(c: Int) = Palette.of(RgbImage(60, 80, IntArray(4800) { if (it % 60 < 40) c else 0xFF808080.toInt() }))
        assertEquals(1f, of(0xFF8A8580.toInt()).gentle, "fast neutral")
        assertEquals(1f, of(0xFF404040.toInt()).gentle, "Schwarz-Weiß ganz")
        assertEquals(0.4f, of(0xFFFF20A0.toInt()).gentle, "pinkes Licht")
    }
}
