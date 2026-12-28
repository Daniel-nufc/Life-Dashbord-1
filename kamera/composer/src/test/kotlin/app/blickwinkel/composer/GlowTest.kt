package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals

class GlowTest {
    private fun scene(lit: (Int, Int) -> Boolean): Scene {
        val none = HeatMap(Scene.W, Scene.H, FloatArray(Scene.W * Scene.H))
        val warm = HeatMap(Scene.W, Scene.H, FloatArray(Scene.W * Scene.H) { if (lit(it % Scene.W, it / Scene.W)) 1f else 0f })
        return Scene(none, none, none, none, none, none, warm, none, none, null, emptyList())
    }

    @Test
    fun `Abendlicht zaehlt nach dem Anteil, den der Ausschnitt mitnimmt`() {
        // Ein schmaler Streifen am Ende der Straße
        val s = scene { x, y -> x in 40..59 && y in 60..63 }
        assertEquals(1f, s.glow(Frame.FULL), 0.001f)
        assertEquals(0f, s.glow(Frame(0f, 0f, 0.3f, 0.3f)))
        assertEquals(0.5f, s.glow(Frame(0f, 0f, 50f / Scene.W, 1f)), 0.001f)
    }

    @Test
    fun `Ohne nennenswertes Abendlicht aendert sich nichts`() {
        assertEquals(0f, scene { _, _ -> false }.glow(Frame.FULL))
        assertEquals(0f, scene { x, y -> x < 5 && y < 5 }.glow(Frame.FULL))
    }
}
