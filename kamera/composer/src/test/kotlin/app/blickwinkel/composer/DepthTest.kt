package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DepthTest {
    private val w = 480
    private val h = 640
    private fun grey(v: Int) = 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v

    /** Links ein rotes Motiv, rechts dahinter ein feines Schachbrett. */
    private val img = RgbImage(w, h, IntArray(w * h) { i ->
        val x = i % w
        if (x < w / 2) 0xFFC02020.toInt() else grey(if ((x / 3 + i / w / 3) % 2 == 0) 60 else 180)
    })

    private fun layers(left: Float, right: Float, focus: Float) = Layers(60, 80, FloatArray(60 * 80) { if (it % 60 < 30) left else right }, focus - 0.03f..focus + 0.03f)

    private fun blurred(l: Layers, strength: Float) = img.pixels.copyOf().also { LensBlur(img, l, l.focus, strength, w, h).apply(it, 0) }

    private fun rough(px: IntArray, x: Int) = (300 until 340).sumOf { y -> abs((px[y * w + x] and 255) - (px[y * w + x + 3] and 255)) } / 40f

    @Test
    fun `Hintergrund verschwimmt, das Motiv bleibt genau so scharf`() {
        val px = blurred(layers(0.9f, 0.1f, 0.9f), 0.8f)
        for (y in 100 until 500 step 40) for (x in 20 until 200 step 20) assertEquals(img.pixels[y * w + x], px[y * w + x])
        assertTrue(rough(img.pixels, 400) > 50 && rough(px, 400) < 6, "${rough(px, 400)}")
        // Das Rot des Motivs läuft nicht als Schein in den Hintergrund
        val p = px[320 * w + w / 2 + 14]
        assertTrue(abs((p shr 16 and 255) - (p and 255)) < 25, Integer.toHexString(p))
    }

    @Test
    fun `Vordergrund legt sich weich über das scharfe Motiv dahinter`() {
        val px = blurred(layers(0.9f, 0.1f, 0.1f), 0.8f)
        assertEquals(img.pixels[320 * w + 420], px[320 * w + 420])
        val p = px[320 * w + w / 2 + 3]
        assertTrue((p shr 16 and 255) - (p and 255) > 30, Integer.toHexString(p))
    }

    @Test
    fun `die Helligkeit bleibt`() {
        fun mean(px: IntArray) = (0 until h).sumOf { y -> (300 until w).sumOf { x -> Math.pow((px[y * w + x] and 255) / 255.0, 2.2) } }
        val ratio = mean(blurred(layers(0.9f, 0.1f, 0.9f), 1f)) / mean(img.pixels)
        assertTrue(ratio in 0.95..1.05, "$ratio")
    }

    @Test
    fun `antippen findet die Nähe, sanfter Boden bleibt sanft`() {
        assertTrue(0.9f in layers(0.9f, 0.1f, 0.5f).at(0.2f, 0.5f))
        val slope = Layers(60, 80, FloatArray(60 * 80) { (it / 60) / 79f }, 0.4f..0.5f)
        val fine = LensBlur.refine(img, slope)
        for (y in 40 until h - 40 step 30) assertTrue(abs(fine[y * w + 100] - y / h.toFloat()) < 0.03f)
    }

    @Test
    fun `das Netz liefert eine Karte im Seitenverhältnis des Fotos`() = loadModels().use { m ->
        val (dw, dh, v) = m.depth(img)
        assertEquals(252 to 336, dw to dh)
        assertEquals(dw * dh, v.size)
        assertTrue(v.all { it in 0f..1f })
        assertTrue(Composer(m).layers(img).focus.let { it.start <= it.endInclusive })
    }
}
