package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LookTest {
    private val w = 150
    private val h = 200

    /** Kleine Alltagsszene: Himmelsverlauf, Hauswand, Wiese, Hautton und Schatten. */
    private fun scene(dim: Float = 1f): RgbImage = RgbImage(w, h, IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val (r, g, b) = when {
            y < 90 -> Triple(90 + y, 140 + y * 2 / 3, 215)
            x < 40 -> Triple(168, 150, 130)
            x in 60..85 && y in 95..140 -> Triple(214, 168, 140)
            y > 170 -> Triple(28, 30, 26)
            else -> Triple(84, 122, 48)
        }
        fun c(v: Int) = ((v + (x * 7 + y * 13) % 9) * dim).toInt().coerceIn(0, 255)
        (255 shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
    })

    private fun develop(look: Look, img: RgbImage = scene(), amount: Float = 1f) =
        img.pixels.copyOf().also { Developer(look, img.resample(Frame.FULL, 96, 128), w, h).apply(it, 0, amount) }

    /** Mittlerer sichtbarer Farbabstand (OkLab, 0.02 erkennt man gerade so). */
    private fun distance(a: IntArray, b: IntArray): Float {
        val p = FloatArray(3)
        val q = FloatArray(3)
        var sum = 0f
        for (i in a.indices) {
            Ok.fromRgb(a[i], p)
            Ok.fromRgb(b[i], q)
            sum += hypot(p[0] - q[0], hypot(p[1] - q[1], p[2] - q[2]))
        }
        return sum / a.size
    }

    @Test
    fun `Original bleibt unverändert`() = assertContentEquals(scene().pixels, develop(Look.ORIGINAL))

    @Test
    fun `Auto ist deutlich anders als das Original`() {
        for (dim in listOf(1f, 0.6f, 0.3f)) {
            val img = scene(dim)
            assertTrue(distance(img.pixels, develop(Look.AUTO, img)) > 0.05f, "Helligkeit $dim")
        }
    }

    @Test
    fun `jeder Look sieht anders aus als alle anderen`() {
        val all = Look.entries.filter { it != Look.AUTO }.associateWith { develop(it) }
        for ((a, x) in all) for ((b, y) in all) if (a < b) {
            val d = distance(x, y)
            assertTrue(d > 0.03f, "$a und $b sind zu ähnlich: $d")
        }
    }

    @Test
    fun `Schwarzweiß ist grau und nichts wird durchsichtig`() {
        for (look in listOf(Look.SW, Look.NOIR)) for (p in develop(look)) {
            assertTrue(abs((p shr 16 and 255) - (p and 255)) <= 2, look.name)
        }
        for (look in Look.entries) assertTrue(develop(look).all { it ushr 24 == 255 }, look.name)
    }

    @Test
    fun `Stärke null ist das Original, halbe Stärke liegt dazwischen`() {
        val img = scene()
        assertTrue(distance(img.pixels, develop(Look.KINO, amount = 0f)) < 0.004f)
        val full = distance(img.pixels, develop(Look.KINO))
        assertEquals(full / 2, distance(img.pixels, develop(Look.KINO, amount = 0.5f)), full * 0.12f)
    }

    @Test
    fun `in Blöcken gerechnet kommt dasselbe heraus`() {
        val img = scene()
        val dev = Developer(Look.GOLD, img.resample(Frame.FULL, 96, 128), w, h)
        val whole = img.pixels.copyOf().also { dev.apply(it, 0) }
        val parts = IntArray(w * h)
        for (y in 0 until h step 64) {
            val rows = minOf(64, h - y)
            val px = img.pixels.copyOfRange(y * w, (y + rows) * w)
            dev.apply(px, y)
            px.copyInto(parts, y * w)
        }
        assertContentEquals(whole, parts)
    }
}
