package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ZonesTest {
    private val w = 60
    private val h = 80

    /** Blauer Himmel, grüne Wiese, davor eine rote Säule, die in den Himmel ragt. */
    private val pillar = { x: Int, y: Int -> x in 24..35 && y in 20..70 }
    private val photo = RgbImage(w, h, IntArray(w * h) { i -> if (pillar(i % w, i / w)) 0xFFC04030.toInt() else if (i / w < 40) 0xFF80A0D0.toInt() else 0xFF508040.toInt() })
    private val layers = Layers(
        w, h, FloatArray(w * h) { i -> if (pillar(i % w, i / w)) 0.8f else if (i / w < 40) 0f else 0.4f }, 0.75f..0.85f, true,
        FloatArray(w * h) { i -> if (pillar(i % w, i / w)) 1f else 0f }, FloatArray(w * h) { i -> if (i / w < 40) 1f else 0f },
    )

    private fun run(vararg t: Pair<Zone, Tune>) = photo.pixels.copyOf().also { ZoneRetoucher(mapOf(*t), photo, layers, w, h).apply(it, 0) }
    private fun change(px: IntArray, x: Int, y: Int) = (px[y * w + x] - photo.pixels[y * w + x]).let { abs(luma(px[y * w + x]) - luma(photo.pixels[y * w + x])) }

    @Test
    fun `jeder Bereich ändert nur sich selbst`() {
        val dark = Tune().with(Knob.EXPOSURE, -0.8f)
        assertEquals(listOf(Zone.SUBJECT, Zone.BACK, Zone.SKY), ZoneRetoucher.of(layers))
        val sky = run(Zone.SKY to dark)
        assertTrue(change(sky, 8, 8) > 0.1f, "Himmel")
        assertTrue(change(sky, 8, 75) < 0.02f, "Wiese")
        assertTrue(change(sky, 30, 30) < 0.04f, "Säule vor dem Himmel")
        val motif = run(Zone.SUBJECT to dark)
        assertTrue(change(motif, 30, 45) > 0.05f)
        assertTrue(change(motif, 5, 60) < 0.02f && change(motif, 5, 10) < 0.02f)
        val back = run(Zone.BACK to dark)
        assertTrue(change(back, 5, 60) > 0.05f && change(back, 5, 10) > 0.05f)
        assertTrue(change(back, 30, 45) < 0.02f)
        assertTrue(run(Zone.SKY to dark, Zone.SUBJECT to dark).let { change(it, 8, 8) > 0.1f && change(it, 30, 45) > 0.05f })
    }

    @Test
    fun `ohne Änderung oder ohne Himmel passiert nichts`() {
        assertContentEquals(photo.pixels, run(Zone.SKY to Tune()))
        val none = Layers(w, h, layers.near, layers.focus)
        assertEquals(emptyList(), ZoneRetoucher.of(none))
        val px = photo.pixels.copyOf()
        ZoneRetoucher(mapOf(Zone.SKY to Tune().with(Knob.EXPOSURE, 1f), Zone.SUBJECT to Tune().with(Knob.EXPOSURE, 1f)), photo, none, w, h).apply(px, 0)
        assertContentEquals(photo.pixels, px)
    }

    @Test
    fun `in Streifen gerechnet kommt dasselbe heraus`() {
        val t = mapOf(Zone.SKY to Tune().with(Knob.WARMTH, 0.8f), Zone.BACK to Tune().with(Knob.CONTRAST, 0.5f))
        val whole = photo.pixels.copyOf().also { ZoneRetoucher(t, photo, layers, w, h).apply(it, 0) }
        val r = ZoneRetoucher(t, photo, layers, w, h)
        val parts = IntArray(w * h)
        for (y in 0 until h step 7) {
            val n = minOf(7, h - y)
            photo.pixels.copyOfRange(y * w, (y + n) * w).also { r.apply(it, y) }.copyInto(parts, y * w)
        }
        assertContentEquals(whole, parts)
    }

    @Test
    fun `das Korn sieht in jeder Größe gleich aus`() {
        assertEquals(1f, grainSize(1200))
        assertEquals(2.5f, grainSize(4000))
        fun spread(size: Float) = (0 until 40_000).map { grain(it % 200, it / 200, size) }.let { v -> v.sumOf { (it * it).toDouble() } / v.size }
        val fine = spread(1f)
        for (size in listOf(1.5f, 2.5f, 3.75f)) assertTrue(spread(size) / fine in 0.7..1.4, "$size: ${spread(size) / fine}")
        // Größeres Korn heißt: Nachbarn sind sich ähnlich
        fun step(size: Float) = (0 until 20_000).map { abs(grain(it % 200 + 1, it / 200, size) - grain(it % 200, it / 200, size)) }.average()
        assertTrue(step(3.75f) < 0.6 * step(1f))
    }
}
