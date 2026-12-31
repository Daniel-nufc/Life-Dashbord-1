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
            val d = distance(img.pixels, develop(Look.AUTO, img))
            // 0.02 sieht man gerade so. An 117 echten Fotos lagen altes und neues Auto im Mittel bei 0.045
            // Ganz dunkle, glatte Flächen bleiben mit Absicht dunkel, siehe [void]
            assertTrue(d > if (dim < 0.5f) 0.025f else 0.04f, "Helligkeit $dim: $d")
        }
    }

    @Test
    fun `leerer Nachthimmel bleibt schwarz und die Stadt darunter wird heller`() {
        val dice = kotlin.random.Random(5)
        // Oben glatter Himmel, darunter dunkle Häuser mit Struktur
        val night = RgbImage(w, h, IntArray(w * h) { i -> (if (i / w < 130) 12 + i % 2 else 50 + dice.nextInt(40)).let { 255 shl 24 or (it shl 16) or (it shl 8) or it } })
        val px = develop(Look.AUTO, night)
        fun light(p: IntArray, y: IntRange) = y.sumOf { r -> (20 until w - 20).sumOf { p[r * w + it] shr 8 and 255 } } / (y.count() * (w - 40f))
        assertTrue(light(px, 40..90) < 16, "Himmel ${light(px, 40..90)}")
        assertTrue(light(px, 150..185) > 1.15f * light(night.pixels, 150..185), "Stadt ${light(px, 150..185)}")
    }

    /** Einfarbige Flächen untereinander, je ein Drittel. */
    private fun bands(vararg c: Int) = RgbImage(w, h, IntArray(w * h) { c[it / w * c.size / h] or (255 shl 24) })

    private fun labAt(px: IntArray, y: Int) = FloatArray(3).also { Ok.fromRgb(px[h * y / 100 * w + w / 2], it) }

    @Test
    fun `Auto macht nicht jedes Foto warm`() {
        // Weiße Wolke unter blauem Himmel bleibt weiß, Schnee wird nicht gelb, Abendrot bleibt warm
        val sky = develop(Look.AUTO, bands(0x5A96E0, 0xE4E6E8, 0x5A8240))
        assertTrue(labAt(sky, 50)[2] < 0.008f, "Wolke ${labAt(sky, 50)[2]}")
        val snow = develop(Look.AUTO, bands(0xE8E8EA, 0xDCDEE2, 0x707478))
        assertTrue(labAt(snow, 50)[2] < 0.002f, "Schnee ${labAt(snow, 50)[2]}")
        val dusk = bands(0xF09A50, 0x7A86B0, 0x1C2418)
        assertEquals(Mood.GOLDEN, Look.traits(dusk).mood)
        assertTrue(labAt(develop(Look.AUTO, dusk), 15)[2] > 0.08f)
    }

    @Test
    fun `Auto macht ein normal helles Foto nicht heller und nicht flacher`() {
        // Verlauf von dunklem Boden zu hellem Himmel, wie ein Handyfoto bei Tag
        val img = RgbImage(240, 320, IntArray(240 * 320) { i -> (60 + (319 - i / 240) * 180 / 319).let { (0xFF shl 24) or (it shl 16) or (it shl 8) or it } })
        fun light(px: IntArray) = px.map { val o = FloatArray(3); Ok.fromRgb(it, o); o[0] }.sorted()
        val before = light(img.pixels)
        for (m in Mood.entries) {
            val after = light(img.pixels.copyOf().also { Developer(Look.AUTO, img, 240, 320, mood = m).apply(it, 0) })
            fun List<Float>.at(p: Float) = this[(size * p).toInt()]
            assertTrue(after.at(0.5f) < before.at(0.5f) + 0.02f, "$m heller: ${before.at(0.5f)} -> ${after.at(0.5f)}")
            // Menschen und Räume bleiben mit Absicht sanfter: mehr Kontrast war dort im Blindvergleich nicht besser
            val soft = if (m == Mood.PEOPLE || m == Mood.INDOOR) 0.05f else 0.03f
            assertTrue(after.at(0.9f) - after.at(0.1f) > before.at(0.9f) - before.at(0.1f) - soft, "$m flacher")
        }
    }

    @Test
    fun `Auto richtet sich nach dem, was die KI erkannt hat`() {
        // Blasser Sonnenuntergang: Aus den Farben allein sieht er grau aus, und das warme Licht würde herausgerechnet
        val pale = bands(0xEFE2C4, 0xE9DCC0, 0xC9C2B4)
        assertTrue(Look.traits(pale).mood != Mood.GOLDEN)
        fun warm(mood: Mood?): Float {
            val out = pale.pixels.copyOf().also { Developer(Look.AUTO, pale, pale.width, pale.height, mood = mood).apply(it, 0) }
            return labAt(out, 15)[1]
        }
        assertTrue(warm(Mood.GOLDEN) > warm(null) + 0.01f, "${warm(Mood.GOLDEN)} gegen ${warm(null)}")
    }

    @Test
    fun `Klar rechnet gelbes Lampenlicht heraus`() {
        val room = bands(0xE6D2A8, 0xCDBB95, 0x5A4632)
        val before = labAt(room.pixels, 15)[2]
        assertTrue(labAt(develop(Look.KLAR, room), 15)[2] < before * 0.45f)
    }

    @Test
    fun `gleiche Art, anderes Licht, anderer Filter`() {
        fun t(light: Float, dull: Float) = Traits(Mood.SKY, 0f, dull, false, 0f, 0.1f, light)
        assertEquals(listOf(Look.AUTO, Look.LEUCHTEND), listOf(t(0.6f, 0.7f), t(0.6f, 0f)).map { looksFor(Mood.SKY, it).first().first })
        assertTrue(Mood.entries.map { looksFor(it).first().first }.distinct().size >= 4)
        for (m in Mood.entries) assertEquals(looksFor(m).toSet(), looksFor(m, t(0.6f, 0f)).toSet())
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
