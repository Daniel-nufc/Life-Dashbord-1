package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FaceLightTest {
    private val face = Frame(0.35f, 0.25f, 0.3f, 0.3f)

    private fun gray(v: Float) = (v * 255).toInt().let { it shl 16 or (it shl 8) or it }

    /** Ein Kopf dieser Helligkeit vor einer Wand dieser Helligkeit. */
    private fun scene(skin: Float, wall: Float) = RgbImage(120, 160, IntArray(120 * 160) { i ->
        val u = (i % 120 + 0.5f) / 120
        val v = (i / 120 + 0.5f) / 160
        gray(if (u in face.left..face.right && v in face.top..face.bottom) skin else wall) or (0xFF shl 24)
    })

    private fun luma(img: IntArray, x: Int, y: Int) = img[y * 120 + x].let { p -> (0.30f * (p shr 16 and 255) + 0.59f * (p shr 8 and 255) + 0.11f * (p and 255)) / 255f }

    private fun developed(img: RgbImage, look: Look, light: FaceLight?) = img.pixels.copyOf().also { Developer(look, img, 120, 160, face = light).apply(it, 0) }

    @Test
    fun `vor heller Wand wird das Gesicht nicht mehr dunkler`() {
        for (skin in listOf(0.2f, 0.3f, 0.4f, 0.5f)) {
            val img = scene(skin, 0.85f)
            val light = assertNotNull(FaceLight.of(img, listOf(face)))
            val before = luma(developed(img, Look.AUTO, null), 60, 64)
            val after = luma(developed(img, Look.AUTO, light), 60, 64)
            assertTrue(after >= skin + 0.02f, "$skin wird $after")
            assertTrue(after >= before - 0.01f, "nie dunkler als ohne: $before, $after")
            assertTrue(after < skin + 0.3f, "bleibt glaubhaft: $skin wird $after")
        }
    }

    @Test
    fun `gutes Licht bleibt wie es ist`() {
        val light = assertNotNull(FaceLight.of(scene(0.6f, 0.5f), listOf(face)))
        assertEquals(0f, light.lift)
        // Dunkle Haut vor dunkler Wand ist kein Gegenlicht
        assertEquals(0f, assertNotNull(FaceLight.of(scene(0.25f, 0.3f), listOf(face))).lift)
    }

    @Test
    fun `ein Schattenriss bleibt einer`() = assertEquals(0f, assertNotNull(FaceLight.of(scene(0.05f, 0.9f), listOf(face))).lift)

    @Test
    fun `der helle Hintergrund brennt nicht aus`() {
        val img = scene(0.3f, 0.9f)
        for (look in Look.entries) {
            val with = developed(img, look, FaceLight.of(img, listOf(face)))
            val without = developed(img, look, null)
            assertTrue(luma(with, 8, 8) < luma(without, 8, 8) + 0.06f, "$look: ${luma(without, 8, 8)} wird ${luma(with, 8, 8)}")
        }
    }

    @Test
    fun `ohne Filter und ohne nahes Gesicht passiert nichts`() {
        val img = scene(0.3f, 0.85f)
        assertTrue(developed(img, Look.ORIGINAL, FaceLight.of(img, listOf(face))).contentEquals(img.pixels))
        assertNull(FaceLight.of(img, emptyList()))
        assertNull(FaceLight.of(img, listOf(Frame(0.5f, 0.5f, 0.03f, 0.04f))))
        assertNull(FaceLight.of(img, listOf(Frame(1.2f, 0.5f, 0.3f, 0.3f))), "ganz außerhalb")
    }

    @Test
    fun `die Toene bleiben in ihrer Reihenfolge`() {
        // Ein Verlauf darf nach dem Aufhellen nirgends umkippen
        val img = scene(0.25f, 0.85f)
        val t = Developer(Look.AUTO, img, 120, 160, face = FaceLight.of(img, listOf(face))).table(33, 1f)
        val steps = (0 until 33).map { i -> t[3 * (i * 33 * 33 + i * 33 + i) + 1] }
        assertTrue(steps.zipWithNext().all { (a, b) -> b >= a - 0.004f }, steps.joinToString())
    }

    @Test
    fun `ein Ausschnitt neben dem Gesicht wird nicht aufgehellt`() {
        val img = scene(0.3f, 0.85f)
        assertNull(FaceLight.of(img, listOf(face), Frame(0.7f, 0f, 0.3f, 0.3f)))
        assertNotNull(FaceLight.of(img, listOf(face), Frame(0.2f, 0.1f, 0.6f, 0.6f)))
        // Klein im ganzen Foto, groß im Ausschnitt
        val small = Frame(0.45f, 0.45f, 0.05f, 0.05f)
        assertNull(FaceLight.of(img, listOf(small)))
        assertNotNull(FaceLight.of(img, listOf(small), Frame(0.35f, 0.35f, 0.3f, 0.3f)))
        assertTrue(developed(img, Look.AUTO, FaceLight.NONE).contentEquals(developed(img, Look.AUTO, null)))
    }

    @Test
    fun `heller heisst auch heller`() {
        for (skin in listOf(0.15f, 0.3f, 0.45f, 0.6f, 0.68f)) for (look in listOf(Look.AUTO, Look.KINO, Look.NOIR)) {
            val img = scene(skin, 0.95f)
            val light = assertNotNull(FaceLight.of(img, listOf(face)))
            val gain = light.gain(look == Look.AUTO, 1f)
            if (gain > 0.03f) assertTrue(luma(developed(img, look, light), 60, 64) > skin, "$look $skin")
        }
        assertTrue(FaceLight(0.68f, 0.05f).gain(true, 1f) < 0f)
    }

    @Test
    fun `gemerkt und wiedergelesen`() {
        val l = FaceLight(0.31f, 0.12f)
        assertEquals(l, FaceLight.decode(l.encode()))
        for (s in listOf(null, "", "null", "1", "NaN,0.1", "a,b")) assertNull(FaceLight.decode(s), "$s")
        assertTrue(abs(FaceLight.decode("0.3,9")!!.lift) <= FaceLight.MOST)
    }
}
