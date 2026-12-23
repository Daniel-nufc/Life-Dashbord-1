package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BystandersTest {
    private val me = Frame(0.4f, 0.3f, 0.2f, 0.6f)
    private val friend = Frame(0.62f, 0.4f, 0.18f, 0.5f)
    private val far = Frame(0.1f, 0.45f, 0.04f, 0.1f)

    @Test
    fun nurWerZufaelligDraufIst() {
        assertEquals(listOf(far), Bystanders.of(listOf(me, friend, far)))
        assertEquals(emptyList(), Bystanders.of(listOf(me)))
        assertEquals(emptyList(), Bystanders.of(emptyList()))
        // Direkt neben oder hinter mir: Finger weg, sonst fehlt mir ein Arm
        assertEquals(emptyList(), Bystanders.of(listOf(me, Frame(0.37f, 0.4f, 0.05f, 0.12f))))
        // Freund weiter hinten im Selfie bleibt, und wer ihn berührt, auch
        val back = Frame(0.1f, 0.4f, 0.12f, 0.4f)
        assertEquals(listOf(0.02f), Bystanders.of(listOf(Frame(0.4f, 0.1f, 0.5f, 0.9f), back, Frame(0.2f, 0.5f, 0.05f, 0.12f), Frame(0.02f, 0.45f, 0.04f, 0.1f))).map { it.left })
        // In weiter Landschaft: Freund deutlich größer als die Passanten
        assertEquals(2, Bystanders.of(listOf(Frame(0.5f, 0.5f, 0.1f, 0.28f), far, Frame(0.8f, 0.5f, 0.04f, 0.1f))).size)
        // Wer liegt, ist breit statt hoch
        assertEquals(listOf(far), Bystanders.of(listOf(Frame(0.3f, 0.7f, 0.5f, 0.15f), far)))
        // Der Reiter bleibt auf dem Pferd, wer daneben steht, darf weg
        val horse = Frame(0.5f, 0.5f, 0.14f, 0.12f)
        val rider = Frame(0.55f, 0.44f, 0.04f, 0.12f)
        val beside = Frame(0.62f, 0.5f, 0.03f, 0.13f)
        assertEquals(listOf(beside), Bystanders.of(listOf(rider, beside), listOf(horse)))
        // Landschaft ohne Hauptperson: jeder Kleine darf weg, eine Menge bleibt
        assertEquals(1, Bystanders.of(listOf(far)).size)
        assertEquals(0, Bystanders.of(List(12) { Frame(0.05f + it * 0.07f, 0.5f, 0.03f, 0.1f) }).size)
    }

    @Test
    fun derStrichDecktAllesAb() {
        for (box in listOf(far, Frame(0.3f, 0.7f, 0.2f, 0.05f), Frame(0.97f, 0.5f, 0.03f, 0.08f))) for (aspect in listOf(0.75f, 1.333f)) {
            val s = Bystanders.stroke(box, aspect)
            val (ax, ay) = s.points.first()
            val (bx, by) = s.points.last()
            // Mitte jeder Kante liegt unter dem Pinsel, gemessen in Fotobreiten
            for ((x, y) in listOf(box.centerX to box.top, box.centerX to box.bottom, box.left to box.centerY, box.right to box.centerY)) {
                val dx = (bx - ax).toDouble()
                val dy = ((by - ay) / aspect).toDouble()
                val t = (((x - ax) * dx + (y - ay) / aspect * dy) / maxOf(dx * dx + dy * dy, 1e-9)).coerceIn(0.0, 1.0)
                val d = Math.hypot(x - ax - t * dx, (y - ay) / aspect - t * dy)
                assertTrue(d <= s.radius + 1e-4, "$box $aspect: $d > ${s.radius}")
            }
            assertTrue(s.radius < 0.2f)
        }
    }
}
