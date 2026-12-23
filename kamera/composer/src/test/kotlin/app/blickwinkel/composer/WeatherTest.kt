package app.blickwinkel.composer

import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WeatherTest {
    private val w = 300
    private val h = 400

    /** Links ein nahes, dunkelrotes Ding, dahinter blauer Himmel. */
    private fun inside(x: Float, y: Float) = x < 0.4f && y > 0.3f
    private val img = RgbImage(w, h, IntArray(w * h) { if (inside((it % w) / 300f, (it / w) / 400f)) 0xFF802020.toInt() else 0xFF5078B0.toInt() })
    private val near = FloatArray(60 * 80) { if (inside((it % 60) / 60f, (it / 60) / 80f)) 0.9f else 0.05f }
    private val layers = Layers(60, 80, near, 0.8f..0.95f, subject = FloatArray(60 * 80) { if (inside((it % 60) / 60f, (it / 60) / 80f)) 0.95f else 0.02f })

    private fun run(air: Air, strength: Float) = img.pixels.clone().also { Weather(air, img, layers, strength, w, h).apply(it, 0) }
    private fun off(a: Int, b: Int) = (0..2).sumOf { abs((a shr 8 * it and 255) - (b shr 8 * it and 255)) }

    private fun change(px: IntArray, want: (Float, Float) -> Boolean): Double =
        px.indices.filter { want((it % w) / 300f, (it / w) / 400f) }.map { off(px[it], img.pixels[it]) }.average()

    @Test
    fun nebelLiegtHintenUndNichtVorDemMotiv() {
        val px = run(Air.FOG, 0.7f)
        val far = change(px) { x, y -> x > 0.5f }
        val close = change(px) { x, y -> x < 0.3f && y > 0.4f }
        assertTrue(far > 30, "hinten $far")
        assertTrue(close < far / 5, "vorn $close, hinten $far")
    }

    @Test
    fun flockenFallenAuchHinterDemMotiv() {
        // Auf dem Motiv landen nur die, die davor fallen
        val px = run(Air.SNOW, 0.8f)
        fun white(want: (Float, Float) -> Boolean) = px.indices.filter { want((it % w) / 300f, (it / w) / 400f) }.let { all -> all.count { luma(px[it]) > 0.8f } / all.size.toDouble() }
        val sky = white { x, _ -> x > 0.5f }
        val thing = white { x, y -> x < 0.3f && y > 0.4f }
        assertTrue(sky > 0.004, "Himmel $sky")
        assertTrue(thing < sky / 2, "Motiv $thing, Himmel $sky")
    }

    @Test
    fun ohneStaerkeBleibtAlles() {
        for (a in Air.entries) assertArrayEquals(img.pixels, run(a, 0f))
    }

    @Test
    fun inStreifenGerechnetIstEsDasselbe() {
        for (a in Air.entries) {
            val whole = run(a, 0.6f)
            val made = Weather(a, img, layers, 0.6f, w, h)
            val parts = IntArray(w * h)
            for (y in 0 until h step 128) {
                val rows = minOf(128, h - y)
                val px = img.pixels.copyOfRange(y * w, (y + rows) * w)
                made.apply(px, y)
                px.copyInto(parts, y * w)
            }
            assertArrayEquals(whole, parts, a.title)
        }
    }

    @Test
    fun strahlenFressenNichtsAus() {
        val white = RgbImage(w, h, IntArray(w * h) { if (it / w < 200) 0xFFE8E8E8.toInt() else 0xFF203020.toInt() })
        val px = white.pixels.clone().also { Weather(Air.RAYS, white, Layers(60, 80, FloatArray(60 * 80) { if (it / 60 < 40) 0f else 0.5f }, 0.4f..0.6f), 1f, w, h).apply(it, 0) }
        assertEquals(0, px.count { it and 0xFFFFFF == 0xFFFFFF })
        assertTrue(px.indices.any { off(px[it], white.pixels[it]) > 20 }, "Strahlen sind zu sehen")
    }

    @Test
    fun nurDasMotivBleibtFarbig() {
        val px = img.pixels.clone().also { Splash(img, layers, 1f, w, h).apply(it, 0) }
        fun grey(p: Int) = (p shr 16 and 255) == (p shr 8 and 255) && (p and 255) == (p shr 8 and 255)
        assertTrue(grey(px[100 * w + 250]))
        assertEquals(img.pixels[300 * w + 40], px[300 * w + 40])
        assertTrue(Splash.useful(layers))
        assertFalse(Splash.useful(Layers(60, 80, near, 0.8f..0.95f)))
        assertFalse(Splash.useful(Layers(60, 80, near, 0.8f..0.95f, subject = FloatArray(60 * 80) { 1f })))
    }
}
