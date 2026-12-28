package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UprightTest {
    private val tan = Upright.PHONE

    /** Eine Hauswand mit Fenstern, gesehen von einem um [roll] und [pitch] geneigten Handy (wie in [Tilt]). */
    private fun house(roll: Float, pitch: Float, w: Int = 600, h: Int = 800) = RgbImage(w, h, IntArray(w * h) { i ->
        val x = ((i % w + 0.5f) / w * 2 - 1) * tan * w / h
        val y = (1 - (i / w + 0.5f) / h * 2) * tan
        val a = Math.toRadians(roll.toDouble()).toFloat()
        val p = Math.toRadians(pitch.toDouble()).toFloat()
        // Vom Foto zurück in die Welt: erst die Schieflage, dann die Neigung
        val x1 = x * cos(a) - y * sin(a)
        val y1 = x * sin(a) + y * cos(a)
        val y2 = y1 * cos(p) + sin(p)
        val z2 = cos(p) - y1 * sin(p)
        val u = x1 / z2
        val v = y2 / z2
        val window = Math.floorMod(Math.round(u * 100), 24) in 6..15 && Math.floorMod(Math.round(v * 100), 34) in 8..25
        if (v < -0.45f) 0xFF666666.toInt() else if (window) 0xFF203040.toInt() else 0xFFD8C8A8.toInt()
    })

    @Test
    fun `liest die Schieflage aus Hauswaenden`() {
        for ((roll, pitch) in listOf(3f to 0f, -4f to 0f, 2f to 9f, -2.5f to -8f)) {
            val r = assertNotNull(Upright.roll(house(roll, pitch)), "$roll/$pitch: ${Upright.guess(house(roll, pitch))}")
            assertEquals(roll, r, 0.5f, "Neigung $pitch")
        }
    }

    @Test
    fun `gerades Haus und leeres Bild bleiben wie sie sind`() {
        assertNull(Upright.roll(house(0f, 0f)))
        assertNull(Upright.roll(house(0f, 10f)))
        assertNull(Upright.roll(RgbImage(600, 800, IntArray(600 * 800) { 0xFF88AACC.toInt() })))
    }

    @Test
    fun `nach dem Geraderuecken ist es gerade`() {
        val img = house(3.5f, 0f)
        val l = assertNotNull(Leveling.of(Tilt(Upright.roll(img)!!, 0f, tan * 0.75f, tan)))
        val c = l.corners
        val w = 600
        val h = 800
        val flat = RgbImage(w, h, IntArray(w * h) { i ->
            val s = (i % w + 0.5f) / w
            val t = (i / w + 0.5f) / h
            fun at(k: Int) = (c[k] * (1 - s) + c[2 + k] * s) * (1 - t) + (c[6 + k] * (1 - s) + c[4 + k] * s) * t
            img.pixels[(at(1) * h).toInt().coerceIn(0, h - 1) * w + (at(0) * w).toInt().coerceIn(0, w - 1)]
        })
        assert(abs(Upright.guess(flat)!!.roll) < 0.5f) { "${Upright.guess(flat)}" }
    }

    @Test
    fun `liest auch, wie weit nach oben geschaut wurde`() {
        for (pitch in listOf(6f, 12f, -9f)) {
            val t = assertNotNull(Upright.tilt(house(0f, pitch)), "${Upright.guess(house(0f, pitch))}")
            assertEquals(0f, t.roll)
            assertEquals(pitch, assertNotNull(t.lean), 1.5f)
        }
        assertNull(Upright.tilt(house(0f, 0f)))
    }

    @Test
    fun `sieht am eigenen Foto, ob Haeuser kippen`() {
        // Der Sensor liegt ein Stück daneben, das Bild weiß es genauer
        val t = assertNotNull(Upright.lines(house(1f, 9f), Tilt(0.2f, 8f, tan * 0.75f, tan)))
        assertEquals(1f, t.roll, 0.35f)
        assertEquals(9f, assertNotNull(t.lean), 1.2f)
        assertNull(Upright.lines(house(0f, 0f), Tilt(0f, 0.5f, tan * 0.75f, tan)), "gerade gehalten")
        assertNull(Upright.lines(house(0f, 0f), Tilt(0f, 9f, tan * 0.75f, tan)), "der Sensor irrt, im Bild kippt nichts")
        assertNull(Upright.lines(RgbImage(600, 800, IntArray(600 * 800) { 0xFF88AACC.toInt() }), Tilt(0f, 9f, tan * 0.75f, tan)), "nur Himmel")
    }
}
