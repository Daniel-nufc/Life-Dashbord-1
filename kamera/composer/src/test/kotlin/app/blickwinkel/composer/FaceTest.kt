package app.blickwinkel.composer

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FaceTest {
    private val dir = File(System.getProperty("models.dir"))
    private val files = ModelFiles { name -> RandomAccessFile(File(dir, name), "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) } }
    private fun face(blink: Float?, x: Float = 0.5f) = Face(Frame(x, 0.2f, 0.2f, 0.3f), blink)

    @Test
    fun `Gesichter auf den Vorbildern`() {
        // Mit -Pfaces.dir=… an vielen Fotos messen, sonst an zwei Vorbildern (CC0)
        val photos = File(System.getProperty("faces.dir") ?: "src/test/resources/gesichter").listFiles { f -> f.extension == "jpg" }!!.sorted()
        val found = FaceReader(files).use { r -> photos.map { f -> ImageIO.read(f).let { b -> r.read(RgbImage(b.width, b.height, b.getRGB(0, 0, b.width, b.height, null, 0, b.width))) } } }
        System.getProperty("photos.out")?.let { out -> File(out, "augen.txt").writeText(photos.indices.joinToString("\n") { "${photos[it].name} ${found[it]}" }) }
        assertTrue(photos.isNotEmpty() && found.count { it.isNotEmpty() } >= photos.size * 0.7, "${found.map { it.size }}")
        val all = found.flatten()
        assertTrue(all.all { it.box.width in 0.02f..0.9f && (it.blink ?: 0f) in 0f..1f }, "$all")
        assertTrue(all.count { it.blink != null } >= photos.size * 0.35, "$all")
        // Auf leeren Flächen ist niemand
        FaceReader(files).use { assertEquals(emptyList(), it.read(RgbImage(300, 400, IntArray(120_000) { i -> -0x1000000 or (120 + i / 3000) * 0x10101 }))) }
    }

    @Test
    fun `Blinzeln zählt nur im Vergleich zur eigenen offensten Aufnahme`() {
        val (open, shut) = blinks(listOf(listOf(face(0.1f)), listOf(face(0.55f))))
        assertEquals(0f, open)
        assertTrue(shut > 0.9f, "$shut")
        assertEquals(listOf(0f, 0f), blinks(listOf(listOf(face(0.5f)), listOf(face(0.55f)))), "schmale Augen beim Lachen")
        assertEquals(listOf(0f, 0f), blinks(listOf(listOf(face(null)), listOf(face(0.55f)))), "von der Seite nichts behaupten")
        assertEquals(listOf(0f, 0f, 0f), blinks(listOf(emptyList(), listOf(face(0.2f)), emptyList())))
        // Zu zweit: Einer blinzelt im ersten, das andere Gesicht hat immer schmale Augen
        val two = blinks(listOf(listOf(face(0.5f, 0.1f), face(0.6f, 0.7f)), listOf(face(0.12f, 0.72f), face(0.5f, 0.12f))))
        assertTrue(two[0] > 0.9f && two[1] == 0f, "$two")
        // Einer ist nur auf dem ersten Bild: Seine schmalen Augen dürfen nicht am anderen gemessen werden
        assertEquals(listOf(0f, 0f), blinks(listOf(listOf(face(0.5f, 0.1f), face(0.1f, 0.7f)), listOf(face(0.1f, 0.7f)))))
        // Verwischt ist nicht besser als offen
        assertEquals(listOf(0f, 0.4f, 0f), blinks(listOf(listOf(face(0.1f)), emptyList(), listOf(face(0.12f))), 0.4f))
    }
}
