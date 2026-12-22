package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RetouchTest {
    private val w = 120
    private val h = 160

    /** Grauverlauf oben, Farbflächen unten, dazu eine helle Lampe. */
    private val scene = RgbImage(w, h, IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val c = when {
            hypot(x - 60f, y - 40f) < 9 -> 0xFFFFFF
            y < 80 -> (30 + x * 180 / w).let { it shl 16 or (it shl 8) or it }
            else -> listOf(0xB43C32, 0xC88C46, 0x46823C, 0x3C64B4)[x * 4 / w]
        }
        0xFF000000.toInt() or c
    })

    private fun run(t: Tune) = scene.pixels.copyOf().also { Retoucher(t, scene, w, h).apply(it, 0) }

    private fun mean(px: IntArray, from: Int = 0, to: Int = h) = (from * w until to * w).map { luma(px[it]).toDouble() }.average()

    private fun lab(p: Int) = FloatArray(3).also { Ok.fromRgb(p, it) }

    @Test
    fun `ohne Regler bleibt alles gleich`() {
        assertContentEquals(scene.pixels, run(Tune()))
        // Auch ein winziger Wert darf keinen Farbstich machen
        val near = run(Tune(mapOf(Knob.EXPOSURE to 0.0001f)))
        assertTrue(scene.pixels.indices.all { i -> abs((near[i] and 255) - (scene.pixels[i] and 255)) <= 3 })
    }

    @Test
    fun `jeder Regler wirkt, in beide Richtungen`() {
        for (k in Knob.entries) {
            if (k == Knob.SHADOW_HUE || k == Knob.LIGHT_HUE) continue // wirken nur zusammen mit „färben“
            for (v in if (k.signed) listOf(-0.6f, 0.6f) else listOf(0.6f)) {
                val out = run(Tune().with(k, v))
                val changed = out.indices.count { out[it] != scene.pixels[it] }
                assertTrue(changed > out.size / 400, "$k $v verändert nur $changed Punkte")
            }
        }
    }

    @Test
    fun `heller, dunkler, wärmer gehen in die richtige Richtung`() {
        val before = mean(scene.pixels)
        for (k in listOf(Knob.EXPOSURE, Knob.SHADOWS, Knob.WHITES, Knob.BLACKS, Knob.HIGHLIGHTS)) {
            assertTrue(mean(run(Tune().with(k, 0.7f))) > before + 0.004, "$k heller")
            assertTrue(mean(run(Tune().with(k, -0.7f))) < before - 0.004, "$k dunkler")
        }
        val i = 20 * w + 100
        assertTrue(lab(run(Tune().with(Knob.WARMTH, 0.7f))[i])[2] > lab(scene.pixels[i])[2] + 0.02f)
        assertTrue(lab(run(Tune().with(Knob.SATURATION, -1f))[120 * w + 5]).let { hypot(it[1], it[2]) } < 0.01f)
    }

    @Test
    fun `Farbmischer ändert nur seine Farbe`() {
        val out = run(Tune().with(MixColor.BLUE, Mix(saturation = -1f)))
        fun move(x: Int) = lab(out[120 * w + x]).let { a -> lab(scene.pixels[120 * w + x]).let { b -> hypot(a[1] - b[1], a[2] - b[2]) } }
        assertTrue(move(105) > 0.08f, "Blau")
        for (x in listOf(15, 45, 75)) assertTrue(move(x) < 0.012f, "Farbe bei $x: ${move(x)}")
    }

    @Test
    fun `Lichthof ist rot und lässt die Lampe weiß`() {
        val out = run(Tune().with(Knob.HALATION, 1f))
        val edge = 40 * w + 47
        assertTrue((out[edge] shr 16 and 255) - (scene.pixels[edge] shr 16 and 255) > 12)
        assertTrue((out[edge] shr 16 and 255) > (out[edge] and 255) + 10)
        assertTrue((out[40 * w + 60] and 255) > 245)
    }

    @Test
    fun `Kurve ist glatt, steigt nur und trifft die Punkte`() {
        val s = listOf(0f, 0.15f, 0.5f, 0.88f, 1f)
        s.forEachIndexed { i, y -> assertEquals(y, curveAt(s, i / 4f), 1e-4f) }
        (1..200).forEach { assertTrue(curveAt(s, it / 200f) >= curveAt(s, (it - 1) / 200f)) }
        (0..50).forEach { assertEquals(it / 50f, curveAt(Tune.FLAT, it / 50f), 1e-4f) }
    }

    private val everything = Knob.entries.fold(Tune()) { t, k -> t.with(k, 0.5f) }.with(MixColor.RED, Mix(0.3f, -0.2f, 0.1f)).copy(curve = listOf(0.05f, 0.2f, 0.5f, 0.8f, 0.95f))

    @Test
    fun `in Streifen gerechnet kommt dasselbe heraus`() {
        val whole = run(everything)
        val r = Retoucher(everything, scene, w, h)
        val parts = (0 until h step 37).flatMap { y ->
            scene.pixels.copyOfRange(y * w, minOf(h, y + 37) * w).also { r.apply(it, y) }.asList()
        }.toIntArray()
        assertContentEquals(whole, parts)
        assertTrue(whole.all { it ushr 24 == 255 })
    }

    @Test
    fun `speichern und laden`() {
        assertEquals(everything, Tune.decode(everything.encode()))
        assertEquals(Tune(), Tune.decode(Tune().encode()))
        assertEquals(Tune(), Tune.decode("kaputt=x|ROT=1|7"))
    }
}
