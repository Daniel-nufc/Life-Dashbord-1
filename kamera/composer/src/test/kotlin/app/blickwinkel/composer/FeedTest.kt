package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeedTest {
    private fun plain(rgb: Int) = Feed.tone(RgbImage(60, 80, IntArray(4800) { rgb or (255 shl 24) }))
    private val blue = plain(0x3050A0)
    private val sand = plain(0xE0C090)

    @Test
    fun `gleiche Fotos landen nicht nebeneinander`() {
        val tones = listOf(blue, blue, blue, blue, sand, sand, sand, sand, sand)
        val order = Feed.mix(tones)
        assertEquals(tones.indices.toSet(), order.toSet())
        // Wie auf dem Schachbrett: kein direkter Nachbar ist gleich
        for (i in order.indices) {
            if (i % 3 < 2) assertTrue(tones[order[i]] != tones[order[i + 1]], "$order")
            if (i < 6) assertTrue(tones[order[i]] != tones[order[i + 3]], "$order")
        }
        assertEquals(listOf(0, 1, 2), Feed.mix(listOf(blue, sand, blue)), "was schon passt, bleibt")
        assertEquals(listOf(0), Feed.mix(listOf(blue)))
    }

    @Test
    fun `ein Look für alle passt zu möglichst vielen`() {
        val looks = Feed.looks(listOf(Mood.FOOD, Mood.FOOD, Mood.INDOOR))
        assertEquals(Look.AUTO, looks[0].first)
        assertEquals(Look.LECKER, looks[1].first)
        assertEquals(looks.size, looks.distinctBy { it.first }.size)
        assertEquals(Look.AUTO, Feed.looks(emptyList()).single().first)
        assertTrue(Mood.entries.all { m -> Feed.looks(listOf(m)).first().first == Look.AUTO })
    }

    @Test
    fun `angleichen zieht vorsichtig zur Mitte`() {
        fun t(l: Float) = Feed.Tone(l, 0f, 0f)
        val e = Feed.even(listOf(t(0.15f), t(0.5f), t(0.55f), t(0.9f)))
        assertTrue(e[0] > 0 && e[0] <= 0.15f, "die Nacht bleibt dunkel: $e")
        assertTrue(e[3] < 0 && e[3] >= -0.3f, "$e")
        assertTrue(kotlin.math.abs(e[1]) < 0.1f, "$e")
        assertEquals(listOf(0f), Feed.even(listOf(t(0.3f))))
    }
}
