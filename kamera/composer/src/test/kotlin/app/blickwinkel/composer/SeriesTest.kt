package app.blickwinkel.composer

import java.io.File
import javax.imageio.ImageIO
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SeriesTest {
    private fun load(f: File) = ImageIO.read(f).let { b -> RgbImage(b.width, b.height, b.getRGB(0, 0, b.width, b.height, null, 0, b.width)) }.let { i -> (360f / maxOf(i.width, i.height)).let { k -> i.resample(Frame.FULL, Math.round(i.width * k), Math.round(i.height * k)) } }

    /** Noch einmal abgedrückt: etwas verschoben, gedreht, näher dran, anders belichtet. [much]: 1 = übliches Wackeln. */
    private fun again(i: RgbImage, r: Random, much: Float): RgbImage {
        fun some(v: Float) = (r.nextFloat() * 2 - 1) * v * much
        val a = some(0.05f)
        val z = 0.9f + some(0.06f)
        val dx = some(0.05f) * i.width
        val dy = some(0.05f) * i.height
        val light = 1 + some(0.15f)
        return RgbImage(i.width, i.height, IntArray(i.pixels.size) { n ->
            val x = (n % i.width - i.width / 2f) * z
            val y = (n / i.width - i.height / 2f) * z
            val p = i.pixels[Math.round(x * sin(a) + y * cos(a) + dy + i.height / 2f).coerceIn(0, i.height - 1) * i.width + Math.round(x * cos(a) - y * sin(a) + dx + i.width / 2f).coerceIn(0, i.width - 1)]
            fun c(s: Int) = ((p shr s and 255) * light).toInt().coerceIn(0, 255) shl s
            0xFF000000.toInt() or c(16) or c(8) or c(0)
        })
    }

    @Test
    fun `messen an vielen Fotos`() {
        val files = File(System.getProperty("series.dir") ?: return).listFiles { f -> f.extension == "jpg" }!!.sorted()
        val photos = files.map(::load)
        val sights = photos.map(Sight::of)
        val r = Random(1)
        fun rate(v: List<Float>) = listOf(0.45f, 0.5f, 0.6f, 0.7f, 0.8f).joinToString { "$it: ${"%.4f".format(v.count { x -> x >= it } / v.size.toFloat())}" }
        for (much in listOf(0.5f, 1f, 2f)) println("Wackeln $much  " + rate(photos.indices.map { alike(sights[it], Sight.of(again(photos[it], r, much))) }))
        val other = photos.indices.flatMap { i -> (i + 1 until photos.size).map { Triple(alike(sights[i], sights[it]), i, it) } }.filter { it.first < 0.995f }
        println("Verschiedene  " + rate(other.map { it.first }) + " von ${other.size}")
        other.sortedByDescending { it.first }.take(12).forEach { println("  ${it.first} ${files[it.second].name} ${files[it.third].name}") }
    }

    private fun scene(seed: Int) = Random(seed).let { r ->
        val blocks = List(9) { listOf(r.nextInt(90), r.nextInt(120), 10 + r.nextInt(30), 10 + r.nextInt(40), r.nextInt(0xFFFFFF)) }
        RgbImage(90, 120, IntArray(10800) { i -> blocks.lastOrNull { (x, y, w, h) -> i % 90 in x until x + w && i / 90 in y until y + h }.let { 0xFF000000.toInt() or (it?.get(4) ?: 0x8899AA) } })
    }

    @Test
    fun `Serien sind kurz hintereinander und fast gleich`() {
        val r = Random(3)
        val a = scene(1)
        val b = scene(2)
        val sights = listOf(a, again(a, r, 0.6f), b, again(b, r, 0.6f), again(b, r, 0.6f), a).map(Sight::of)
        val time = listOf(0L, 3_000, 6_000, 40_000, 80_000, 90_000)
        assertEquals(listOf(listOf(0, 1), listOf(2, 3, 4)), series(time, sights))
        // Dasselbe Motiv eine Stunde später ist ein neues Foto; Unlesbares wird übersprungen
        assertEquals(emptyList(), series(listOf(0, 3_600_000), listOf(sights[0], sights[1])))
        assertEquals(listOf(listOf(0, 2)), series(listOf(0, 1_000, 2_000), listOf(sights[0], null, sights[1])))
        val plain = Sight.of(RgbImage(90, 120, IntArray(10800) { -1 }))
        assertEquals(0f, alike(plain, plain), "Leere Flächen sagen nichts")
        assertTrue(alike(sights[0], sights[0]) > 0.99f)
    }
}
