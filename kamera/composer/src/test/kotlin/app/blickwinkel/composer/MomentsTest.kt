package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MomentsTest {
    /** Ein gestreiftes Bild; [kind] bestimmt Muster und Farbe. */
    private fun sight(kind: Int) = Sight.of(RgbImage(64, 64, IntArray(64 * 64) { i ->
        val on = when (kind) { 0 -> i % 64 / 16 % 2 == 0; 1 -> i / 64 / 16 % 2 == 0; else -> (i % 64 / 8 + i / 64 / 8) % 2 == 0 }
        val c = intArrayOf(0xE0A030, 0x3060E0, 0x30C050)[kind]
        (0xFF shl 24) or if (on) c else c shr 1 and 0x7F7F7F
    }))

    private fun g(second: Float, kind: Int, sharp: Float, light: Float = 0.5f) = Moments.Glimpse(second, sight(kind), sharp, light)

    @Test
    fun `schaut ueberall hin, aber nie zu oft und nie ausserhalb`() {
        for (seconds in listOf(0.2f, 1f, 8f, 59f, 600f)) {
            val all = Moments.looks(seconds)
            assertTrue(all.size in 1..240, "$seconds: ${all.size}")
            assertTrue(all.all { it > 0f && it < seconds })
            assertEquals(all.sorted(), all)
        }
        assertTrue(Moments.looks(10f).zipWithNext().all { (a, b) -> b - a < 0.3f })
        assertEquals(240, Moments.looks(600f).size)
    }

    @Test
    fun `aus jeder Einstellung das schaerfste, die Hand vor der Linse nie`() {
        val all = listOf(
            g(0.0f, 0, 10f), g(0.3f, 0, 30f), g(0.6f, 0, 20f),
            g(0.9f, 1, 5f), g(1.2f, 1, 8f),
            g(1.5f, 2, 99f, light = 0.01f), g(1.8f, 2, 3f),
        )
        assertEquals(listOf(0.3f, 1.2f, 1.8f), Moments.pick(all, 24).map { it.second })
    }

    @Test
    fun `steht die Kamera lange still, kommt trotzdem alle paar Sekunden eins`() {
        val all = (0 until 40).map { g(it * 0.25f, 0, 10f + it % 7) }
        assertEquals(4, Moments.pick(all, 24).size)
    }

    @Test
    fun `zu viele werden gleichmaessig ueber das Video verteilt`() {
        val all = (0 until 90).map { g(it.toFloat(), it % 3, 1f + it) }
        val some = Moments.pick(all, 6)
        assertEquals(6, some.size)
        assertEquals((0 until 6).toList(), some.map { (it.second / 90.01f * 6).toInt() })
    }

    @Test
    fun `derselbe Augenblick kommt nur einmal`() = loadModels().use { m ->
        // Zwei Einstellungen von je einer halben Sekunde; scharf ist nur das Bild genau am Schnitt
        val film = object : Footage {
            override val seconds = 1.2f
            override val side = 1080
            override fun at(second: Float, side: Int): RgbImage {
                val w = 240
                val clear = abs(second - 0.6f) < 0.06f
                return RgbImage(w, 320, IntArray(w * 320) { i ->
                    val x = i % w; val y = i / w
                    val on = if (second < 0.6f) x / 40 % 2 == 0 else y / 40 % 2 == 0
                    val noise = if (clear) (x * 7919 + y * 104729) % 60 else 0
                    (if (on) 0xFF305080.toInt() else 0xFFA08040.toInt()) + noise * 0x010101
                })
            }
        }
        val all = Moments(Composer(m), null).find(film, least = -9f)
        assertTrue(all.isNotEmpty())
        assertTrue(all.zipWithNext().all { (a, b) -> b.second - a.second >= 0.7f }, "${all.map { it.second }}")
        assertTrue(Moments(Composer(m), null).find(film, least = 9f).isEmpty(), "Lieber nichts als etwas Schwaches")
    }
}
