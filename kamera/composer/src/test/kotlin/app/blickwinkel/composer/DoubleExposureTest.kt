package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DoubleExposureTest {
    private val w = 120
    private val h = 160

    /** Dunkle Figur mit heller Kante rechts vor grauer Wand. */
    private fun inside(x: Int, y: Int) = x in 40..79 && y in 40..139
    private val photo = RgbImage(w, h, IntArray(w * h) { val x = it % w; if (!inside(x, it / w)) 0xFF909090.toInt() else if (x > 65) 0xFFE0E0E0.toInt() else 0xFF101010.toInt() })
    private fun layers(on: (Int, Int) -> Boolean) = Layers(w, h, FloatArray(w * h) { 0.5f }, 0f..1f, true, FloatArray(w * h) { if (on(it % w, it / w)) 1f else 0f })
    private val blend = DoubleExposure(photo, layers(::inside))

    /** Links rot, rechts blau. */
    private val second = RgbImage(200, 100, IntArray(200 * 100) { if (it % 200 < 100) 0xFFC01010.toInt() else 0xFF1010C0.toInt() })
    private fun make(s: DoubleExposure.Style) = photo.pixels.clone().also { blend.apply(it, 0, w, h, second, s) }
    private fun at(px: IntArray, x: Int, y: Int, shift: Int) = px[y * w + x] shr shift and 255

    @Test
    fun `das zweite Foto liegt nur in der Silhouette`() {
        val white = make(DoubleExposure.Style())
        assertTrue(at(white, 10, 10, 16) > 235 && at(white, 110, 80, 0) > 230, "drumherum Papier")
        assertTrue(at(white, 45, 90, 16) > at(white, 45, 90, 0) + 80, "links in der Figur das Rot")
        val photoGround = make(DoubleExposure.Style(DoubleExposure.Ground.PHOTO))
        assertEquals(photo.pixels[10 * w + 10], photoGround[10 * w + 10])
        assertTrue(at(make(DoubleExposure.Style(DoubleExposure.Ground.BLACK)), 10, 10, 16) < 25)
    }

    @Test
    fun `Helles bleibt hell, Staerke null zeigt nur das Motiv`() {
        val px = make(DoubleExposure.Style())
        assertTrue(at(px, 74, 90, 8) > at(px, 45, 90, 8) + 80)
        val none = make(DoubleExposure.Style(amount = 0f))
        assertTrue(abs(at(none, 45, 90, 16) - at(none, 45, 90, 0)) < 6)
    }

    @Test
    fun `schieben zeigt eine andere Stelle`() {
        // Nach rechts geschoben kommt der linke Teil ins Fenster, also Rot
        assertTrue(at(make(DoubleExposure.Style(x = 1f)), 60, 90, 16) > 150)
        assertTrue(at(make(DoubleExposure.Style(x = -1f)), 45, 90, 0) > 150)
        for (zoom in listOf(1f, 3f)) for (x in listOf(-1f, 0f, 1f)) {
            val f = blend.part(200, 100, w, h, DoubleExposure.Style(x = x, y = x, zoom = zoom))
            assertTrue(f.left >= -1e-4f && f.top >= -1e-4f && f.left + f.width <= 1.0001f && f.top + f.height <= 1.0001f, "$f")
            assertEquals(blend.box.width * w / (blend.box.height * h), f.width * 200 / (f.height * 100), 0.01f, "nicht verzerrt")
        }
    }

    @Test
    fun `in Streifen gerechnet kommt dasselbe heraus`() {
        val s = DoubleExposure.Style(x = 0.3f, zoom = 1.4f)
        val whole = make(s)
        val rows = 32
        val parts = (0 until h step rows).flatMap { y -> photo.pixels.copyOfRange(y * w, minOf(h, y + rows) * w).also { blend.apply(it, y, w, h, second, s) }.toList() }
        assertEquals(whole.toList(), parts)
    }

    @Test
    fun `ohne Silhouette geht es nicht`() {
        assertTrue(blend.useful)
        assertFalse(DoubleExposure(photo, layers { _, _ -> false }).useful)
        assertFalse(DoubleExposure(photo, layers { _, _ -> true }).useful)
    }
}
