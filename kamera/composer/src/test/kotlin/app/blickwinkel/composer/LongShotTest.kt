package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LongShotTest {
    private val w = 240
    private val h = 320

    /** Feste Wand mit Mustern; die Kamera wackelt, dreht sich und bekommt etwas [more] dazugemalt. */
    private fun film(count: Int = 24, base: Int = 90, light: Boolean = true, more: (Int, Float, Float) -> Int? = { _, _, _ -> null }) = (0 until count).map { n ->
        val dx = 5 * sin(n * 0.7f)
        val dy = 4 * cos(n * 0.5f)
        val turn = 0.012f * sin(n * 0.4f)
        val noise = Random(n)
        RgbImage(w, h, IntArray(w * h) { i ->
            val x = i % w - w / 2f
            val y = i / w - h / 2f
            val u = x * cos(turn) - y * sin(turn) + dx + w / 2f
            val v = x * sin(turn) + y * cos(turn) + dy + h / 2f
            val c = more(n, u, v) ?: wall(u, v, base)
            val g = c + (if (light) noise.nextInt(-6, 7) else 0)
            g.coerceIn(0, 255).let { 255 shl 24 or (it shl 16) or (it shl 8) or it }
        })
    }

    private fun wall(u: Float, v: Float, base: Int) = (base + 30 * sin(u / 9) * cos(v / 13) + 25 * sin((u + v) / 17)).toInt()

    /** Das Bild ist am Rand etwas beschnitten; gefragt wird nach der Stelle im ungeschnittenen. */
    private fun RgbImage.gray(safe: Frame, x: Int, y: Int) = pixels[(y - (safe.top * h).roundToInt()) * width + x - (safe.left * w).roundToInt()] and 255

    private fun off(img: RgbImage, safe: Frame = Frame.FULL, want: (Float, Float) -> Int): Double {
        // Das mittlere Bild gibt die Lage vor
        val n = 12
        val turn = 0.012f * sin(n * 0.4f)
        var sum = 0.0
        var count = 0
        for (y in 30 until h - 30) for (x in 30 until w - 30) {
            val a = x - w / 2f
            val b = y - h / 2f
            val u = a * cos(turn) - b * sin(turn) + 5 * sin(n * 0.7f) + w / 2f
            val v = a * sin(turn) + b * cos(turn) + 4 * cos(n * 0.5f) + h / 2f
            sum += abs(img.gray(safe, x, y) - want(u, v))
            count++
        }
        return sum / count
    }

    @Test
    fun `Verwackeltes liegt danach genau aufeinander`() {
        val s = assertNotNull(LongShot.of(film()))
        assertEquals(24, s.good.size)
        assertTrue(off(s.preview(LongShot.Kind.SOFT), s.safe) { u, v -> wall(u, v, 90) } < 1.6, "Muster und Rauschen weg")
        assertEquals(LongShot.Kind.SOFT, s.best)
    }

    @Test
    fun `Lichter ziehen Spuren`() {
        val s = assertNotNull(LongShot.of(film(base = 40) { n, u, v -> if (abs(v - 200) < 5 && abs(u - 10 * n) < 8) 250 else null }))
        val soft = s.preview(LongShot.Kind.SOFT)
        val lights = s.preview(LongShot.Kind.LIGHTS)
        fun row(img: RgbImage) = (60 until 180).map { x -> (190..210).maxOf { y -> img.gray(s.safe, x, y) } }
        assertTrue(row(lights).average() > 215, "durchgehend hell: ${row(lights).average()}")
        assertTrue(row(soft).average() < 160)
        assertTrue(off(lights, s.safe) { u, v -> if (abs(v - 200) < 9) 250 else wall(u, v, 40) } < 8, "sonst kein Rauschen dazu")
        assertEquals(LongShot.Kind.LIGHTS, s.best)
    }

    @Test
    fun `wer durchs Bild läuft, verschwindet`() {
        val s = assertNotNull(LongShot.of(film { n, u, v -> if (v > 100 && v < 260 && abs(u - 12 * n) < 18) 20 else null }))
        assertTrue(off(s.preview(LongShot.Kind.EMPTY), s.safe) { u, v -> wall(u, v, 90) } < 2.5)
        assertTrue(off(s.preview(LongShot.Kind.SOFT), s.safe) { u, v -> wall(u, v, 90) } > 3, "gemittelt bleibt ein Schleier")
    }

    @Test
    fun `groß gerechnet sieht es aus wie die Vorschau`() {
        val film = film()
        val s = assertNotNull(LongShot.of(film))
        val big = s.Stack(LongShot.Kind.SOFT, 2 * w, 2 * h)
        for (i in s.good) big.add(i, film[i].resample(Frame.FULL, 2 * w, 2 * h).pixels)
        val small = RgbImage(2 * w, 2 * h, big.result()).resample(Frame.FULL, w, h)
        assertTrue(off(small) { u, v -> wall(u, v, 90) } < 1.8)
    }

    @Test
    fun `fremde Bilder fallen weg, ein Schnitt mittendrin geht nicht`() {
        val film = film().toMutableList()
        fun other(k: Int) = RgbImage(w, h, IntArray(w * h) { i -> ((i % w * 7 + i / w * (3 + k)) and 255).let { 255 shl 24 or (it shl 16) or (it shl 8) or it } })
        film[3] = other(1)
        assertTrue(3 !in assertNotNull(LongShot.of(film)).good)
        assertNull(LongShot.of(film().mapIndexed { i, f -> if (i % 3 != 0) other(i) else f }))
        assertNull(LongShot.of(film(5)), "zu kurz")
    }

    @Test
    fun `am Rand bleibt kein halb gefüllter Streifen`() {
        val film = film()
        val s = assertNotNull(LongShot.of(film))
        assertTrue(s.safe.width in 0.85f..0.999f && s.safe.height in 0.85f..0.999f, "${s.safe}")
        val stack = s.Stack(LongShot.Kind.SOFT, w, h)
        for (i in s.good) stack.add(i, film[i].pixels)
        val img = stack.image()
        assertTrue(img.width < w && img.height < h && img.width > 0.8f * w, "${img.width} x ${img.height}")
        // Nirgends schwarz: Die Wand ist überall mindestens 30 hell
        assertTrue(img.pixels.all { it and 255 > 20 })
    }
}
