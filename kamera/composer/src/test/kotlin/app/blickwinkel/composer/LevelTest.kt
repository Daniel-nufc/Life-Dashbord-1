package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LevelTest {
    private val lens = Lens.DEFAULT

    /** Lage: Blick nach Norden, um [pitch] nach oben geneigt, dann um [roll] gegen den Uhrzeigersinn gekippt. */
    private fun pose(pitch: Float, roll: Float): FloatArray {
        val p = Math.toRadians(pitch.toDouble())
        val a = Math.toRadians(roll.toDouble())
        // Spalten: rechts, oben und „aus dem Bildschirm“ in Weltkoordinaten (x Ost, y Nord, z oben)
        val right0 = doubleArrayOf(1.0, 0.0, 0.0)
        val up0 = doubleArrayOf(0.0, -sin(p), cos(p))
        val back = doubleArrayOf(0.0, -cos(p), -sin(p))
        val right = DoubleArray(3) { right0[it] * cos(a) + up0[it] * sin(a) }
        val up = DoubleArray(3) { -right0[it] * sin(a) + up0[it] * cos(a) }
        return FloatArray(9) { val row = it / 3; (when (it % 3) { 0 -> right[row]; 1 -> up[row]; else -> back[row] }).toFloat() }
    }

    /** Wo landet ein Punkt der Welt im Foto (0..1)? */
    private fun project(r: FloatArray, w: DoubleArray): Pair<Double, Double> {
        val d = DoubleArray(3) { r[it] * w[0] + r[3 + it] * w[1] + r[6 + it] * w[2] }
        return (d[0] / -d[2] / lens.tanX + 1) / 2 to (1 - d[1] / -d[2] / lens.tanY) / 2
    }

    /** Rechnet einen Punkt des Originals ins gerade Bild um (Umkehrung der Vier-Ecken-Abbildung per Suche). */
    private fun straight(l: Leveling, x: Double, y: Double): Pair<Double, Double> {
        val c = DoubleArray(8) { l.corners[it].toDouble() }
        // Projektive Abbildung Einheitsquadrat → Viereck
        val dx1 = c[2] - c[4]; val dx2 = c[6] - c[4]; val sx = c[0] - c[2] + c[4] - c[6]
        val dy1 = c[3] - c[5]; val dy2 = c[7] - c[5]; val sy = c[1] - c[3] + c[5] - c[7]
        val den = dx1 * dy2 - dx2 * dy1
        val g = (sx * dy2 - dx2 * sy) / den
        val h = (dx1 * sy - sx * dy1) / den
        val a = c[2] - c[0] + g * c[2]; val b = c[6] - c[0] + h * c[6]
        val d = c[3] - c[1] + g * c[3]; val e = c[7] - c[1] + h * c[7]
        // (a - gx)u + (b - hx)v = x - c0 usw.
        val m1 = a - g * x; val m2 = b - h * x; val m3 = d - g * y; val m4 = e - h * y
        val q = m1 * m4 - m2 * m3
        val rx = x - c[0]; val ry = y - c[1]
        return (rx * m4 - m2 * ry) / q to (m1 * ry - m3 * rx) / q
    }

    @Test
    fun `Horizont wird waagerecht und Laternen werden senkrecht`() {
        for ((pitch, roll) in listOf(0f to 4f, 8f to -3f, 12f to 6f, -9f to 2f)) {
            val r = pose(pitch, roll)
            val t = assertNotNull(Tilt.of(r, lens, 1f))
            assertEquals(roll, t.roll, 0.01f)
            assertEquals(pitch, t.pitch, 0.01f)
            val l = assertNotNull(Leveling.of(t))
            fun at(e: Double, u: Double) = project(r, doubleArrayOf(e, 1.0, u)).let { (x, y) -> straight(l, x, y) }
            assertTrue(abs(at(-0.2, 0.0).second - at(0.2, 0.0).second) < 1e-3, "Horizont bei $pitch/$roll")
            assertTrue(abs(at(0.2, -0.1).first - at(0.2, 0.3).first) < 1e-3, "Laterne bei $pitch/$roll")
            assertTrue(l.scale > 0.7f, "zu viel weggeschnitten: ${l.scale}")
            assertTrue(l.corners.all { it in 0f..1f })
        }
    }

    @Test
    fun `gerade oder absichtlich gekippte Fotos bleiben unverändert`() {
        assertNull(Leveling.of(Tilt(0.05f, 0.1f, 0.5f, 0.7f)))
        assertNull(Leveling.of(Tilt(40f, 0f, 0.5f, 0.7f)))
        assertNull(Tilt.of(pose(-85f, 10f), lens, 1f), "Blick auf den Tisch")
    }

    @Test
    fun `Querformat wird erkannt`() {
        assertEquals(0, Tilt.quarterTurns(pose(5f, 8f)))
        assertEquals(1, Tilt.quarterTurns(pose(5f, 86f)))
        assertEquals(3, Tilt.quarterTurns(pose(5f, -95f)))
        val t = assertNotNull(Tilt.of(pose(5f, 86f), lens, 1f, 1))
        assertEquals(-4f, t.roll, 0.01f)
        assertEquals(lens.tanY, t.tanX)
        val u = assertNotNull(Tilt.of(pose(5f, -95f), lens, 2f, 3))
        assertEquals(-5f, u.roll, 0.01f)
    }

    @Test
    fun `Lage lässt sich speichern`() {
        val t = Tilt(1.5f, -2f, 0.5f, 0.7f)
        assertEquals(t, Tilt.decode(t.encode()))
        assertNull(Tilt.decode("kaputt"))
        assertNull(Tilt.decode(null))
    }

    @Test
    fun `aufgerichtet wird nur auf Wunsch`() {
        val t = Tilt(4f, 9f, 0.5f, 0.7f)
        assertEquals(t.copy(pitch = 0f), t.wanted(straight = true, upright = 0f))
        assertEquals(t.copy(roll = 0f, pitch = 5f), t.wanted(straight = false, upright = 5f))
        assertEquals(t, t.wanted(straight = true, upright = null), "Bearbeitungen von früher bleiben, wie sie sind")
        assertNull(Leveling.of(t.wanted(straight = false, upright = null)))
        assertNotNull(Leveling.of(t.copy(roll = 40f).wanted(straight = true, upright = 5f)), "stark gekippt: aufrichten geht trotzdem")
        assertEquals(9f, t.lean)
        assertEquals(-Leveling.MAX_PITCH, t.copy(pitch = -20f).lean)
        assertNull(t.copy(pitch = 1f).lean)
        assertNull(t.copy(pitch = 60f).lean, "steil in den Himmel")
    }

    @Test
    fun `von Hand geneigt kommt obendrauf`() {
        val t = Tilt(4f, 9f, 0.5f, 0.7f)
        assertEquals(2f, t.wanted(straight = true, upright = 0f, by = 2f).roll)
        assertEquals(3f, t.wanted(straight = false, upright = 0f, by = -3f).roll)
        assertEquals(-Leveling.MAX_ROLL, t.wanted(straight = true, upright = 0f, by = 90f).roll, "nie weiter als möglich")
        assertEquals(-2f, t.copy(roll = 40f).wanted(straight = true, upright = null, by = 2f).roll, "stark gekippt zählt als gewollt")
        // „Im Uhrzeigersinn“ muss auch so aussehen: Die waagerechte Mitte des fertigen Bildes steigt im Original nach rechts an
        val l = assertNotNull(Leveling.of(Tilt(0f, 0f, 0.5f, 0.7f).wanted(straight = false, upright = 0f, by = 5f)))
        assertTrue(l.source(0.9f, 0.5f).second < l.source(0.1f, 0.5f).second - 0.03f)
        for (i in 0..3) {
            val (u, v) = l.source(if (i == 1 || i == 2) 1f else 0f, if (i > 1) 1f else 0f)
            assertEquals(l.corners[2 * i], u, 0.001f)
            assertEquals(l.corners[2 * i + 1], v, 0.001f)
        }
    }

    @Test
    fun `mit Reserve bleibt genau das Sucherbild uebrig`() {
        val seen = Tilt(2f, 10f, 0.36f, 0.48f)
        // So viel weiter fotografiert, wie das Geraderücken kostet
        val k = seen.cost
        val t = seen.copy(tanX = seen.tanX / k, tanY = seen.tanY / k, room = k)
        assertEquals(k, assertNotNull(Leveling.of(t.wanted(straight = true, upright = t.lean))).scale, 0.012f)
        // Auch ohne Aufrichten kommt die Reserve wieder weg, und zwar mittig
        val flat = assertNotNull(Leveling.of(t.copy(roll = 0f).wanted(straight = true, upright = 0f)))
        assertEquals(k, flat.scale, 0.001f)
        assertEquals((1 - k) / 2, flat.corners[0], 0.001f)
        assertEquals((1 - k) / 2, flat.corners[1], 0.001f)
        assertEquals(k, assertNotNull(Leveling.of(t.copy(roll = 60f))).scale, 0.001f, "absichtlich gekippt")
        assertNull(Leveling.of(Tilt(0f, 0f, 0.5f, 0.7f, 1f)))
    }

    @Test
    fun `aufgerichtet wird nur, so weit die Reserve reicht`() {
        val t = Tilt(0f, 5f, 0.54f, 0.72f, 0.91f)
        assertEquals(5f, t.free, 0.01f, "genug Reserve")
        val steep = t.copy(pitch = 13f, room = 0.95f)
        assertTrue(steep.free in 5f..12f, "${steep.free}")
        assertTrue(assertNotNull(Leveling.of(steep.wanted(straight = true, upright = steep.free))).scale >= 0.95f * 0.985f)
        assertEquals(0f, t.copy(room = 1f, pitch = 9f).free, "ohne Reserve bleibt das Bild, wie es ist")
        assertEquals(0f, t.copy(pitch = 1f).free)
        assertTrue(t.copy(pitch = -5f).free < -4f)
    }

    @Test
    fun `Reserve wird gemerkt, alte Angaben bleiben lesbar`() {
        val t = Tilt(1f, 5f, 0.5f, 0.7f, 0.9f)
        assertEquals(t, Tilt.decode(t.encode()))
        assertEquals(t.copy(room = null), Tilt.decode("1.0;5.0;0.5;0.7"))
    }
}
