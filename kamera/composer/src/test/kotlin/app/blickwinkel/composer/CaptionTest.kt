package app.blickwinkel.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CaptionTest {
    private val w = 300
    private val h = 400

    /** Eine Figur in der Mitte vor hellem oder dunklem Grund. */
    private fun scene(light: Float, inside: (Float, Float) -> Boolean) = Caption(
        w, h, FloatArray(w * h) { if (inside((it % w) / w.toFloat(), (it / w) / h.toFloat())) 1f else 0f }, FloatArray(w * h) { if (it / w > h / 2) 0.8f else 0f }, FloatArray(w * h) { light },
    )

    private val figure = { x: Float, y: Float -> x in 0.38f..0.62f && y > 0.25f }

    @Test
    fun dieFigurRagtInsWortUndEsBleibtLesbar() {
        val s = scene(0.3f, figure).place(4f, 7)
        assertTrue(s.hidden in 0.02f..0.4f, "verdeckt: ${s.hidden}")
        assertTrue(s.width >= 0.6f)
        assertTrue(s.y < 0.55f, "über dem unruhigen Boden: ${s.y}")
    }

    @Test
    fun einKurzesWortSprengtKeinPanorama() {
        val flat = Caption(900, 300, FloatArray(270_000), FloatArray(270_000), FloatArray(270_000) { 0.3f }).place(0.3f, 1)
        assertTrue(flat.width * 900 / 0.3f <= 0.42f * 300, "so hoch: ${flat.width * 900 / 0.3f}")
    }

    @Test
    fun farbeHebtSichAb() {
        assertTrue(scene(0.3f, figure).place(4f, 7).white)
        assertFalse(scene(0.95f, figure).place(4f, 7).white)
    }

    @Test
    fun schwarzGehtNichtInDunklenBlaetternUnter() {
        fun ink(front: Float) = FloatArray(w * h) { if (figure((it % w) / w.toFloat(), (it / w) / h.toFloat())) 1f else 0f }.let { cover ->
            Caption(w, h, cover, FloatArray(w * h), FloatArray(w * h) { if (cover[it] > 0) front else 0.75f }).place(4f, 7).white
        }
        assertTrue(ink(0.1f))
        assertFalse(ink(0.6f))
    }

    @Test
    fun ohneVordergrundKeinTrick() {
        assertFalse(scene(0.3f) { _, _ -> false }.useful)
        assertTrue(scene(0.3f, figure).useful)
    }

    @Test
    fun ausDerTiefeWirdDerVordergrund() {
        val img = RgbImage(w, h, IntArray(w * h) { if (figure((it % w) / 300f, (it / w) / 400f)) 0x202020 else 0xB0C4DE })
        val near = FloatArray(60 * 80) { if (figure((it % 60) / 60f, (it / 60) / 80f)) 0.8f else 0.2f }
        val c = Caption.of(img, Layers(60, 80, near, 0.7f..0.9f))
        assertEquals(1f, c.cover[300 * w + 150], 0.05f)
        assertEquals(0f, c.cover[100 * w + 30], 0.05f)
        // Einen Menschen kennt die Freistellung genauer: Wo sie ihn sieht, verdeckt er die Schrift, auch wenn die Tiefe dort nichts merkt
        val cut = Triple(30, 40, FloatArray(30 * 40) { if (it % 30 < 6 && it / 30 in 5..14) 1f else 0.05f })
        val m = Caption.matte(cut, w, h)
        assertEquals(1f, m[100 * w + 30], 0f)
        assertEquals(0f, m[300 * w + 250], 0f)
        val both = Caption.of(img, Layers(60, 80, near, 0.7f..0.9f), m)
        assertEquals(1f, both.cover[100 * w + 30], 0.05f)
        assertEquals(1f, both.cover[300 * w + 150], 0.05f)
    }
}
