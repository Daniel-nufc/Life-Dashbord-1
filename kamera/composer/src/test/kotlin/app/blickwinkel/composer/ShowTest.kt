package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShowTest {
    @Test
    fun `alle Fotos kommen der Reihe nach und füllen immer das Bild`() {
        val s = Show(4, 1.5f)
        val times = generateSequence(0f) { it + 1 / 30f }.takeWhile { it <= s.seconds }.toList()
        val seen = times.map { t -> s.at(t).also { l -> assertTrue(l.size in 1..2 && l.first().alpha == 1f && l.all { it.zoom in 1f..1f + Show.MOVE + 1e-4f }, "$t") }.last().index }
        assertEquals(listOf(0, 1, 2, 3), seen.distinct())
        assertEquals(seen.sorted(), seen)
        assertEquals(6.4f, s.seconds, 0.01f)
    }

    @Test
    fun `mit hartem Schnitt liegt nie ein Foto ueber dem anderen`() {
        val s = Show(3, 1.1f, fade = 0f)
        val times = generateSequence(0f) { it + 1 / 30f }.takeWhile { it <= s.seconds }.toList()
        val seen = times.map { t -> s.at(t).single().also { assertTrue(it.alpha == 1f && it.zoom in 1f..1f + Show.MOVE + 1e-4f, "$t") }.index }
        assertEquals(listOf(0, 1, 2), seen.distinct())
        assertEquals(1, s.at(1.1f).single().index)
    }

    @Test
    fun `nichts springt, weder beim Überblenden noch beim Heranfahren`() {
        val s = Show(3, 1f)
        fun weight(t: Float, i: Int): Float = s.at(t).let { l -> l.find { it.index == i }?.let { a -> if (l.last() === a) a.alpha else 1 - l.last().alpha } ?: 0f }
        fun zoom(t: Float, i: Int) = s.at(t).find { it.index == i }?.zoom
        var t = 0f
        while (t < s.seconds) {
            val n = t + 1 / 60f
            for (i in 0..2) {
                assertTrue(abs(weight(t, i) - weight(n, i)) < 0.08f, "Foto $i bei $t")
                val a = zoom(t, i)
                val b = zoom(n, i)
                if (a != null && b != null) assertTrue(abs(a - b) < 0.003f, "Zoom $i bei $t: $a $b")
            }
            t = n
        }
    }
}
