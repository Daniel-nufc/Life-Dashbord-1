package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FireworksTest {
    private val w = 320
    private val h = 240

    /** Eine Rakete platzt bei Bild [at] an der Stelle [x], [y]. */
    private class Rocket(val at: Int, val x: Float, val y: Float, val rays: Int = 24)

    /** Nachthimmel mit Raketen; die Hand zittert um [shake] Punkte. [flash]: Bilder, in denen alles weiß ist. */
    private fun film(count: Int, rockets: List<Rocket>, shake: Float = 0f, flash: IntRange = IntRange.EMPTY, lamps: Boolean = false, wander: Float = 0f): List<RgbImage> {
        val hand = Random(3)
        // Unregelmäßig wie echte Häuser, sonst passt es auch um ein Fenster verschoben
        val town = LongShot.Companion.Gray(w + 40, h - 110, Random(8).let { r -> val block = FloatArray(60 * 40) { 10f + r.nextInt(30) }; FloatArray((w + 40) * (h - 110)) { i -> block[i / (w + 40) / 8 * 60 + i % (w + 40) / 11] } })
        val posts = Random(9).let { r -> List(16) { 20f * it + 14 * r.nextFloat() to 195f + 30 * r.nextFloat() } }
        return (0 until count).map { n ->
            val dx = shake * (2 * hand.nextFloat() - 1) + wander * sin(n * 0.25f)
            val dy = shake * (2 * hand.nextFloat() - 1) + wander * sin(n * 0.37f)
            val v = FloatArray(w * h) { 8f }
            fun dot(x: Float, y: Float, light: Float) {
                for (b in (y - 3).toInt()..(y + 4).toInt()) for (a in (x - 3).toInt()..(x + 4).toInt()) {
                    if (a in 0 until w && b in 0 until h) v[b * w + a] = max(v[b * w + a], light * (1 - hypot(a - x, b - y) / 2.4f))
                }
            }
            if (lamps && wander > 0f) for ((x, y) in posts) dot(x + dx, y + dy, 210f)
            else if (lamps) for (k in 0 until 40) dot(8f * k + dx, 210f + 9 * sin(k * 1.7f) + dy, 210f)
            // Häuser mit Fassade, woran sich die Bilder ausrichten lassen
            if (wander > 0f) for (y in 150 until h) for (x in 0 until w) v[y * w + x] = max(v[y * w + x], town.at(x + 20 - dx, y - 130 - dy))
            for (r in rockets) if (n - r.at in 0..13) for (k in 0 until r.rays) {
                val d = 4.5f * (n - r.at)
                // Jeder Funke zieht schon im einzelnen Bild einen kurzen Strich
                for (e in 0..3) dot(r.x + (d + 2 * e) * cos(6.283f * k / r.rays) + dx, r.y + (d + 2 * e) * sin(6.283f * k / r.rays) + dy, 250f - 6 * (n - r.at))
            }
            RgbImage(w, h, IntArray(w * h) { i -> (if (n in flash) 255 else v[i].toInt().coerceIn(0, 255)).let { 255 shl 24 or (it shl 16) or (it shl 8) or it } })
        }
    }

    private fun light(img: RgbImage, x: Int, y: Int) = img.pixels[y * img.width + x] and 255

    @Test
    fun `sucht die Rakete und laesst den Blitz weg`() {
        val film = film(60, listOf(Rocket(10, 100f, 100f), Rocket(30, 230f, 90f)), flash = 46..49)
        val found = Fireworks.find(film, 12f)
        assertTrue(Fireworks.sure(found))
        assertEquals(2, found.size, "$found")
        assertTrue(found.none { it.to >= 46 }, "$found")
        assertTrue(found.any { it.from <= 16 && it.to >= 20 } && found.any { it.to >= 34 }, "$found")
    }

    @Test
    fun `Laternen und Tageslicht sind kein Feuerwerk`() {
        assertTrue(!Fireworks.sure(Fireworks.find(film(40, emptyList(), shake = 1f, lamps = true), 12f)))
        val day = List(20) { n -> RgbImage(w, h, IntArray(w * h) { i -> (if ((i % w + 7 * n) % 40 < 3) 255 else 150).let { 255 shl 24 or (it shl 16) or (it shl 8) or it } }) }
        assertEquals(emptyList(), Fireworks.find(day, 12f))
        assertEquals(emptyList(), Fireworks.find(film(3, listOf(Rocket(0, 100f, 100f))), 12f), "zu kurz")
    }

    @Test
    fun `wandert die Hand, werden Laternen nicht zu Funken`() {
        val film = film(40, emptyList(), lamps = true, wander = 8f)
        assertTrue(Fireworks.sure(Fireworks.find(film, 12f)), "ohne Ausrichten sieht es so aus")
        val laid = LongShot.of(film)!!
        assertTrue(!Fireworks.sure(Fireworks.find(film, 12f, laid)))
        // Eine echte Rakete darüber wird trotzdem gefunden
        val real = film(40, listOf(Rocket(12, 160f, 90f)), lamps = true, wander = 8f)
        assertTrue(Fireworks.sure(Fireworks.find(real, 12f, LongShot.of(real))))
    }

    @Test
    fun `das Zittern ist aus den Linien raus`() {
        val rockets = listOf(Rocket(0, 160f, 110f))
        fun lines(film: List<RgbImage>, s: LongShot) = s.Stack(LongShot.Kind.BURST, w, h).run { film.forEachIndexed { i, b -> add(i, b.pixels) }; RgbImage(w, h, result()) }
        fun off(a: RgbImage, b: RgbImage) = (20 until h - 20).sumOf { y -> (20 until w - 20).sumOf { x -> abs(light(a, x, y) - light(b, x, y)) } }
        val calm = film(14, rockets)
        val shaky = film(14, rockets, shake = 2.5f)
        val want = lines(calm, LongShot.laid(calm, List(14) { Drift() }))
        val raw = off(want, lines(shaky, LongShot.laid(shaky, List(14) { Drift() })))
        val good = off(want, lines(shaky, Fireworks.still(listOf(shaky))))
        assertTrue(good < 0.65f * raw, "$good statt $raw")
        // Die Strahlen sind durchgehend hell
        assertTrue((10..50).all { light(want, 160 + it, 110) > 80 })
    }

    @Test
    fun `ist unten eine Stadt, muss sie an derselben Stelle liegen`() {
        val one = film(24, listOf(Rocket(2, 90f, 90f)), lamps = true)
        val two = film(24, listOf(Rocket(2, 240f, 90f)), lamps = true)
        fun sides(film: List<RgbImage>) = Fireworks.find(film, 12f).map { it.from >= 24 }.distinct().size
        assertEquals(2, sides(one + two))
        // Beim zweiten Mal ist die Kamera ein Stück nach oben geschwenkt
        val up = two.map { f -> RgbImage(w, h, IntArray(w * h) { i -> if (i + 14 * w < w * h) f.pixels[i + 14 * w] else 255 shl 24 or 0x080808 }) }
        assertEquals(1, sides(one + up))
    }
}
