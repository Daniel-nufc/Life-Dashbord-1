package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReliefTest {
    /** Eine nahe Person in der Mitte, dahinter alles fern: der härteste Sprung, den es gibt. */
    private val layers = Layers(60, 80, FloatArray(60 * 80) { i -> if (i % 60 in 20..40 && i / 60 > 25) 1f else 0f }, 0.95f..1f)
    private val relief = Relief(layers)
    private val row = Relief.COLS + 1
    private val times = (0..40).map { it / 40f }

    @Test
    fun laeuftAlsSchleife() {
        val a = relief.at(0f)
        val b = relief.at(1f)
        for (i in a.indices) assertEquals(a[i], b[i], 1e-4f)
    }

    @Test
    fun zeigtNieEinenLeerenRand() {
        for (u in times) {
            val v = relief.at(u)
            for (y in 0..Relief.ROWS) {
                assertTrue(v[2 * y * row] <= 0f, "links offen bei $u")
                assertTrue(v[2 * (y * row + Relief.COLS)] >= 1f, "rechts offen bei $u")
            }
            for (x in 0..Relief.COLS) {
                assertTrue(v[2 * x + 1] <= 0f, "oben offen bei $u")
                assertTrue(v[2 * (Relief.ROWS * row + x) + 1] >= 1f, "unten offen bei $u")
            }
        }
    }

    @Test
    fun nichtsKlapptUmUndDasMotivBleibtStehen() {
        val start = relief.at(0f)
        val person = 40 * row + 24
        var moved = 0f
        for (u in times) {
            val v = relief.at(u)
            for (y in 0..Relief.ROWS) for (x in 0 until Relief.COLS) assertTrue(v[2 * (y * row + x + 1)] > v[2 * (y * row + x)], "gefaltet bei $u")
            assertTrue(abs(v[2 * person] - start[2 * person]) < 0.003f)
            moved = maxOf(moved, abs(v[2 * (10 * row + 24)] - start[2 * (10 * row + 24)]))
        }
        assertTrue(moved > 0.015f, "Hintergrund bewegt sich kaum: $moved")
    }
}
