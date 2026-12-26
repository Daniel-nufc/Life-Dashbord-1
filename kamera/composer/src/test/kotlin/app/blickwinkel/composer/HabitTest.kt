package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HabitTest {
    private fun crop(width: Float, rank: Float = 5f, far: Boolean = false) = Suggestion(Frame(0.1f, 0.1f, width, width), 5f, Motif.entries.first(), far = far, rank = rank)

    private fun after(times: Int, taken: Suggestion, vararg seen: Suggestion) = (1..times).fold(Habit()) { h, _ -> h.chose(taken, seen.toList()) }

    @Test
    fun `wer das Enge nimmt, bekommt es enger, und umgekehrt`() {
        val near = after(12, crop(0.3f), crop(0.6f, 5.2f), crop(0.3f)).near
        val wide = after(12, crop(0.6f), crop(0.3f, 5.2f), crop(0.6f)).near
        assertTrue(near in 1f..6f, "$near")
        assertTrue(wide in -4f..-1f, "$wide")
        assertTrue(after(200, crop(0.3f), crop(0.6f, 5.2f)).near <= 6f)
    }

    @Test
    fun `ein einzelnes Foto sagt wenig, gemischte sagen nichts`() {
        assertEquals(0f, Habit().near)
        assertTrue(after(1, crop(0.4f), crop(0.5f)).near < 1f)
        var h = Habit()
        repeat(20) { h = h.chose(crop(0.3f), listOf(crop(0.6f))).chose(crop(0.6f), listOf(crop(0.3f))) }
        assertTrue(h.near in -0.1f..0.1f, "${h.near}")
    }

    @Test
    fun `wo es nichts zu vergleichen gab, wird nichts gelernt`() {
        val t = crop(0.3f)
        assertEquals(0, Habit().chose(t, listOf(t)).count)
        // Hin und her geblättert ist trotzdem nur einmal gesehen
        assertEquals(1, Habit().chose(t, listOf(crop(0.5f), t, crop(0.5f))).count)
        assertEquals(0, Habit().chose(t, listOf(crop(0.5f, far = true), crop(0.5f, Float.NaN))).count)
        assertEquals(0, Habit().chose(crop(0.3f, far = true), listOf(crop(0.5f))).count)
        assertEquals(0, Habit().chose(crop(0.3f, Float.NaN), listOf(crop(0.5f))).count)
    }

    @Test
    fun `übersteht das Speichern, vergisst Altes und verträgt Unsinn`() {
        val h = after(300, crop(0.3f), crop(0.6f, 5.2f))
        assertEquals(200, h.count)
        assertEquals(h.near, Habit.of("$h").near, 0.02f)
        assertEquals(0, Habit.of("").count)
        assertEquals(1, Habit.of("quatsch 1;2;3 NaN;1 0.10;0.200").count)
        assertEquals(-6f, Reach.WIDE.near(h))
        assertEquals(h.near, Reach.LEARN.near(h))
    }
}
