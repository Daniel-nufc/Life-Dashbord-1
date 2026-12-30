package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Eine Person (Mitte) mit einer Hand weit vorn (unten links), dahinter ein Gitter. */
class PortraitureTest {
    private val w = 300
    private val h = 400
    private fun body(x: Float, y: Float) = x in 0.3f..0.7f && y > 0.2f
    private fun hand(x: Float, y: Float) = x in 0.15f..0.35f && y in 0.6f..0.8f
    private fun on(x: Float, y: Float) = body(x, y) || hand(x, y)
    private fun <T> grid(w: Int, h: Int, f: (Float, Float) -> T) = List(w * h) { i -> f((i % w + 0.5f) / w, (i / w + 0.5f) / h) }

    /** Überall ein feines Muster, damit man Unschärfe messen kann. */
    private fun photo(wall: Boolean = false) = RgbImage(w, h, grid(w, h) { x, y ->
        val stripe = ((x * w).toInt() / 2 + (y * h).toInt() / 2) % 2 == 0
        if (wall && !on(x, y)) 0xFFB0B0B0.toInt() else if (on(x, y)) (if (stripe) 0xFF604030.toInt() else 0xFFA08070.toInt()) else if (stripe) 0xFFF0F0F0.toInt() else 0xFF808080.toInt()
    }.toIntArray())

    private val matte = Matte(150, 200, grid(150, 200) { x, y -> if (on(x, y)) 1f else 0f }.toFloatArray())
    /** Die Karte allein hält nur den Pulli für das Motiv. */
    private val layers = Layers(60, 80, grid(60, 80) { x, y -> if (hand(x, y)) 0.95f else if (body(x, y)) (if (y < 0.4f) 0.45f else 0.6f) else 0.1f }.toFloatArray(), 0.55f..0.65f)
    private val seen = grid(60, 80) { x, y -> if (on(x, y)) 1f else 0f }.toFloatArray()

    private fun soft(l: Layers): IntArray = photo().let { img -> img.pixels.copyOf().also { LensBlur(img, l, l.focus, 0.6f, w, h).apply(it, 0) } }

    /** Wie viel vom Muster an dieser Stelle noch da ist, 1 = alles. */
    private fun left(px: IntArray, x: Float, y: Float): Float {
        fun contrast(p: IntArray): Float {
            val v = ArrayList<Int>()
            for (yy in (y * h).toInt() - 6..(y * h).toInt() + 6) for (xx in (x * w).toInt() - 6..(x * w).toInt() + 6) v += p[yy * w + xx] and 255
            val m = v.average()
            return v.sumOf { abs(it - m) }.toFloat()
        }
        return contrast(px) / contrast(photo().pixels)
    }

    @Test
    fun `Gesicht und Hand bleiben scharf, der Hintergrund nicht`() {
        val before = soft(layers)
        assertTrue(left(before, 0.25f, 0.7f) < 0.5f, "Nach der Entfernung allein verschwimmt die Hand")
        assertTrue(left(before, 0.5f, 0.28f) < 0.8f, "und das Gesicht")
        val l = assertNotNull(Portraiture.of(photo(), layers, matte, seen))
        assertTrue(l.clear)
        val px = soft(l)
        for ((x, y) in listOf(0.25f to 0.7f, 0.5f to 0.28f, 0.5f to 0.7f)) assertEquals(1f, left(px, x, y), 0.02f, "$x $y")
        for ((x, y) in listOf(0.1f to 0.2f, 0.85f to 0.5f, 0.5f to 0.08f)) assertTrue(left(px, x, y) < 0.25f, "$x $y ${left(px, x, y)}")
    }

    @Test
    fun `Neben der Person bleibt kein scharfer Saum`() {
        val px = soft(Portraiture.of(photo(), layers, matte, seen)!!)
        val from = photo().pixels
        // Drei Punkte neben der rechten Kante ist vom Muster nichts mehr da
        val y = (0.5f * h).toInt()
        val x = (0.7f * w).toInt() + 3
        val steps = (x..x + 12).map { abs((px[y * w + it] and 255) - (px[y * w + it + 1] and 255)) }.average()
        val was = (x..x + 12).map { abs((from[y * w + it] and 255) - (from[y * w + it + 1] and 255)) }.average()
        assertTrue(steps < 0.2 * was, "$steps von $was")
    }

    @Test
    fun `Vor einer glatten Wand bringt es nichts`() {
        assertEquals(false, Portraiture.of(photo(wall = true), layers, matte, seen)!!.clear)
    }

    @Test
    fun `Ohne Person bleibt alles wie es war`() {
        assertNull(Portraiture.of(photo(), layers, matte, FloatArray(seen.size)), "Die Flächen sehen niemanden")
        assertNull(Portraiture.of(photo(), layers, Matte(2, 2, FloatArray(4)), seen), "Nichts freigestellt")
    }

    @Test
    fun `Wer das ganze Bild füllt, hat keinen Hintergrund`() {
        val l = Portraiture.of(photo(), layers, Matte(2, 2, FloatArray(4) { 1f }), FloatArray(seen.size) { 1f })
        assertEquals(false, l?.clear ?: false)
        if (l != null) soft(l)
    }

    @Test
    fun `Wer daneben steht, bleibt auch scharf, wer weit hinten ist, nicht`() {
        fun friend(depth: Float): Float {
            val at = { x: Float, y: Float -> x > 0.78f && y > 0.3f }
            val near = grid(60, 80) { x, y -> if (at(x, y)) depth else layers.near[((y * 80).toInt() * 60 + (x * 60).toInt())] }.toFloatArray()
            val l = Portraiture.of(photo(), Layers(60, 80, near, layers.focus), matte, grid(60, 80) { x, y -> if (on(x, y) || at(x, y)) 1f else 0f }.toFloatArray())!!
            return left(soft(l), 0.9f, 0.6f)
        }
        assertEquals(1f, friend(0.35f), 0.02f)
        assertTrue(friend(0.12f) < 0.3f)
    }

    @Test
    fun `Antippen meint die ganze Person`() {
        val l = Portraiture.of(photo(), layers, matte, seen)!!
        assertEquals(l.focus, l.at(0.5f, 0.28f))
        assertEquals(l.focus, l.at(0.25f, 0.7f))
        assertTrue(l.at(0.9f, 0.1f).endInclusive < 0.3f)
    }
}
