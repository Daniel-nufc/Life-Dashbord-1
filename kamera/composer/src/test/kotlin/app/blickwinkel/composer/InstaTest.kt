package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InstaTest {
    private fun image(w: Int = 300, h: Int = 400) = RgbImage(w, h, IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val v = if ((x / 9 + y / 7) % 2 == 0) 70 else 180
        if (y < h / 3) 0xFF78A8DC.toInt() else (255 shl 24) or (v shl 16) or ((v * 0.9f).toInt() shl 8) or (v * 0.6f).toInt()
    })

    private fun blurred(img: RgbImage) = img.resample(Frame.FULL, img.width / 3, img.height / 3).resample(Frame.FULL, img.width, img.height)

    @Test
    fun `vier verschiedene Versionen im gewünschten Format`() = loadModels().use { m ->
        for ((w, h) in listOf(300 to 400, 400 to 300)) for (f in listOf(Format.POST, Format.STORY)) {
            val p = Composer(m).propose(image(w, h), f)
            // Vier Vorschläge, und Auto ist immer dabei
            assertTrue(Look.AUTO in p.map { it.look })
            assertTrue(p.single { it.look == Look.AUTO }.cropZoom < 1.3f, "Auto schneidet nie eng zu")
            assertEquals(p.size, p.map { it.look }.distinct().size)
            for (x in p) {
                assertEquals(f, x.format)
                val c = f.cut(w, h, x.cropX, x.cropY, x.cropZoom)
                assertTrue(c.left >= -1e-4f && c.top >= -1e-4f && c.right <= 1.0001f && c.bottom <= 1.0001f, "$c")
                val ratio = c.width * w / (c.height * h)
                assertEquals(if (w > h) 1 / f.ratio else f.ratio, ratio, 0.01f)
            }
        }
    }

    @Test
    fun `jede Stimmung hat vier klar verschiedene Filter`() {
        val img = image()
        for (mood in Mood.entries) {
            val out = looksFor(mood).map { (l, a) -> img.pixels.copyOf().also { Developer(l, img, img.width, img.height).apply(it, 0, a) } }
            assertEquals(4, out.size)
            for (i in out.indices) for (j in 0 until i) {
                val d = out[i].indices.sumOf { k -> (0..16 step 8).sumOf { s -> abs((out[i][k] shr s and 255) - (out[j][k] shr s and 255)) } } / (3.0 * out[i].size)
                assertTrue(d > 6, "$mood ${looksFor(mood)[i]} ${looksFor(mood)[j]}: $d")
            }
        }
    }

    @Test
    fun `Schärfe wird erkannt und Schärfen übertreibt nicht`() {
        val img = image()
        val soft = blurred(img)
        assertTrue(sharpness(img) > 2 * sharpness(soft))
        val better = sharpen(soft, 0.8f)
        assertTrue(sharpness(better) > 1.1f * sharpness(soft))
        for (i in soft.pixels.indices) assertTrue(abs((better.pixels[i] and 255) - (soft.pixels[i] and 255)) <= 23)
        // Glatte Flächen bleiben glatt
        val flat = RgbImage(20, 20, IntArray(400) { 0xFF6482A0.toInt() + it % 2 })
        assertTrue(flat.pixels.contentEquals(sharpen(flat, 1f).pixels))
    }

    @Test
    fun `Serie nimmt das schärfste Bild, aber nie einen verrutschten Ausschnitt`() {
        assertEquals(2, bestShot(listOf(10f, 9f, 15f), listOf(0f, 0.2f, 0.4f), 1f))
        assertEquals(0, bestShot(listOf(10f, 9f, 15f), listOf(0f, 0.2f, 3f), 1f))
        assertEquals(0, bestShot(listOf(10f, 10.5f), listOf(0f, 0.1f), 1f), "kaum schärfer: beim ersten bleiben")
        assertEquals(0, bestShot(listOf(10f, 20f), listOf(0f, 0.9f), 3f), "bei viel Zoom zählt jedes Grad")
        assertEquals(0, bestShot(listOf(10f), listOf(0f), 1f))
        assertEquals(1, bestShot(listOf(10f, 9f, 12f), listOf(0f, 0f, 0f), 1f, listOf(1f, 0f, 1f)), "offene Augen gehen vor Schärfe")
        val a = Math.toRadians(5.0)
        val r = floatArrayOf(cos(a).toFloat(), -sin(a).toFloat(), 0f, sin(a).toFloat(), cos(a).toFloat(), 0f, 0f, 0f, 1f)
        assertEquals(5f, turnBetween(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), r), 0.05f)
    }

    @Test
    fun `Tipps passen zur Lage`() {
        fun s(m: Motif, backlit: Boolean = false) = Suggestion(Frame.FULL, 1f, m, backlit = backlit)
        assertEquals(Tip.TURN_TO_LIGHT, tipFor(s(Motif.PERSON, true), 1f, -30f, 0.01f))
        assertEquals(Tip.GO_LOW, tipFor(s(Motif.ANIMAL), 1f, -30f, 0.01f))
        assertEquals(Tip.CLOSER, tipFor(s(Motif.STATUE), 6f, 0f, 0.01f))
        assertEquals(Tip.FRAMED, tipFor(s(Motif.VEHICLE).copy(framed = true), 6f, 0f, 0.01f))
        assertEquals(Tip.STEP_BACK, tipFor(s(Motif.BUILDING), 1f, 30f, 0.01f))
        assertEquals(Tip.HOLD, tipFor(s(Motif.LIGHT), 1f, 0f, 0.1f))
        assertNull(tipFor(s(Motif.VEHICLE), 1f, -30f, 0.01f))
    }

    @Test
    fun `Nachtfoto erst wenn es wirklich dunkel ist`() {
        assertFalse(nightly(100, 1_000_000), "Sonne")
        assertFalse(nightly(400, 33_000_000), "helles Zimmer")
        assertTrue(nightly(1600, 33_000_000), "Straße bei Nacht")
        assertTrue(nightly(800, 66_000_000), "Kerzenlicht")
    }
}
