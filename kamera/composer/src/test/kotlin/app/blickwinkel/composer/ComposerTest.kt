package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ComposerTest {
    /** Blauer Himmel, dunkelgrünes Land, kleiner heller Strandfleck links unter dem Horizont. */
    private fun cliff() = RgbImage(600, 800, IntArray(600 * 800) { i ->
        val x = i % 600
        val y = i / 600
        val noise = (x * 7919 + y * 104729) % 23
        when {
            y < 400 -> 0xFF3C78D2.toInt()
            x in 120..220 && y in 405..470 -> 0xFFF0DCAA.toInt() - noise * 0x010101
            else -> 0xFF285028.toInt() + noise * 0x010101
        }
    })

    @Test
    fun `findet den kleinen Strand und zoomt hin`() = loadModels().use { m ->
        val s = Composer(m).suggest(cliff())
        assertTrue(s.isNotEmpty())
        val f = s.first().frame
        assertTrue(f.left < 170f / 600 && f.right > 170f / 600 && f.top < 435f / 800 && f.bottom > 435f / 800, "$f")
        assertTrue(f.zoom > 1.5f, "zu weit: ${f.zoom}")
    }

    @Test
    fun `Ausschnitte bleiben im Bild, auch bei schwarzem Bild`() = loadModels().use { m ->
        val black = RgbImage(300, 400, IntArray(300 * 400) { 0xFF000000.toInt() })
        (Composer(m).suggest(cliff()) + Composer(m).suggest(black)).forEach {
            val f = it.frame
            assertTrue(f.left >= 0f && f.top >= 0f && f.right <= 1.001f && f.bottom <= 1.001f, "$f")
            assertTrue(it.score.isFinite())
        }
    }

    private fun meadowWithPerson(box: Frame): Scene {
        val img = RgbImage(300, 400, IntArray(300 * 400) { 0xFF609060.toInt() })
        return Scene.analyse(img, FloatArray(Models.SALIENCY_SIZE * Models.SALIENCY_SIZE), listOf(Detection(SubjectKind.PERSON, 0.9f, box)))
    }

    @Test
    fun `Menschen werden nicht am Knie abgeschnitten`() = loadModels().use { m ->
        val b = Frame(0.42f, 0.25f, 0.16f, 0.6f)
        val scene = meadowWithPerson(b)
        val c = Composer(m)
        fun cutAt(share: Float): Float {
            val bottom = b.top + share * b.height
            val size = 0.45f
            return c.rate(Frame.centered(b.centerX, bottom - size / 2, size), scene)
        }
        assertTrue(cutAt(0.62f) > cutAt(0.73f) + 1f, "Oberschenkel besser als Knie")
        assertTrue(cutAt(0.62f) > cutAt(0.50f) + 1f, "Oberschenkel besser als Hüfte")
    }

    @Test
    fun `Auto macht flaue Bilder kräftiger, lässt gute fast in Ruhe`() {
        val flau = IntArray(1000) { val v = 60 + it % 100; (255 shl 24) or (v * 0x10101) }
        val t = Look.autoTone(flau)
        assertTrue(t[159] - t[60] > 110)
        val gut = IntArray(2560) { val v = it % 256; (255 shl 24) or (v * 0x10101) }
        val g = Look.autoTone(gut)
        for (i in 0..255) assertTrue(kotlin.math.abs(g[i] - i) < 26, "$i -> ${g[i]}")
        for (i in 1..255) assertTrue(g[i] >= g[i - 1])
    }

    @Test
    fun `Looks lassen Schwarz-Weiß grau und Original unverändert`() {
        val px = intArrayOf(0xFF102030.toInt(), 0xFFFF8040.toInt())
        val same = px.copyOf().also { Look.ORIGINAL.apply(it) }
        assertTrue(px.contentEquals(same))
        val grey = px.copyOf().also { Look.SW.apply(it) }
        grey.forEach { assertEquals(it shr 16 and 255, it and 255) }
        Look.entries.forEach { l -> px.copyOf().also { l.apply(it) }.forEach { assertEquals(255, it ushr 24) } }
    }
}
