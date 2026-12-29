package app.blickwinkel.composer

import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LightGuardTest {
    /** Szene aus echten Lichtmengen, so wie die Kamera sie bei [ev] sieht. */
    private fun camera(scene: FloatArray, ev: Float) = LightLevel.measure(scene.size) {
        val v = ((scene[it] * 2f.pow(ev)).coerceIn(0f, 1f).pow(1 / 2.2f) * 255).toInt()
        v shl 16 or (v shl 8) or v
    }

    private fun run(scene: FloatArray, g: LightGuard = LightGuard()): LightGuard {
        var t = 1000L
        repeat(100) { t += 100; g.update(camera(scene, g.ev), t) }
        return g
    }

    @Test
    fun `misst weiße Fläche und Mitte`() {
        val l = LightLevel.measure(100) { if (it < 30) 0xFFFFFF else 0x808080 }
        assertEquals(0.3f, l.blown, 0.001f)
        assertEquals(128 / 255f, l.mid, 0.01f)
    }

    @Test
    fun `massiv überbelichtet wird schnell gerettet`() {
        // Halbes Bild Himmel, gut eine Blende zu hell
        val scene = FloatArray(1000) { if (it < 500) 1.2f + it / 500f else 0.25f }
        assertTrue(camera(scene, 0f).blown > 0.45f)
        val g = LightGuard()
        var t = 1000L
        repeat(17) { t += 100; g.update(camera(scene, g.ev), t) }
        assertTrue(camera(scene, g.ev).blown <= LightGuard.BLOWN, "nach 1,7 s noch ${camera(scene, g.ev).blown} bei ${g.ev}")
    }

    @Test
    fun `normales Bild bleibt, wie es ist`() = assertEquals(0f, run(FloatArray(1000) { it / 1200f }).ev)

    @Test
    fun `Nacht mit ein paar Lampen wird nicht noch dunkler`() =
        assertEquals(0f, run(FloatArray(1000) { if (it < 80) 3f else 0.01f }).ev)

    @Test
    fun `wird wieder heller, wenn das helle Stück aus dem Bild ist, und pendelt nicht`() {
        val g = run(FloatArray(1000) { if (it < 400) 2f else 0.2f })
        assertTrue(g.ev < -0.5f)
        val calm = g.ev
        var t = 50_000L
        repeat(50) { t += 100; g.update(camera(FloatArray(1000) { i -> if (i < 400) 2f else 0.2f }, g.ev), t) }
        assertTrue(kotlin.math.abs(g.ev - calm) <= 0.31f, "$calm -> ${g.ev}")
        repeat(100) { t += 100; g.update(camera(FloatArray(1000) { 0.2f }, g.ev), t) }
        assertEquals(0f, g.ev, 0.001f)
    }

    @Test
    fun `wer selbst antippt, darf heller belichten`() {
        val scene = FloatArray(1000) { if (it < 150) 2f else 0.2f }
        assertTrue(run(scene).ev < 0f)
        assertEquals(0f, run(scene, LightGuard().apply { aim(0f, 0, byHand = true) }).ev)
    }

    @Test
    fun `Sonne ziehen - heller nur eine Blende, und nahe der Mitte rastet es ein`() {
        assertEquals(1f, LightGuard.pull(0f, 3f))
        assertEquals(-2f, LightGuard.pull(0.5f, -5f))
        assertEquals(0f, LightGuard.pull(-0.5f, 0.45f))
        assertEquals(0.3f, LightGuard.pull(0.5f, -0.2f), 0.001f)
    }

    @Test
    fun `von Hand zu hell gezogen geht es einmal herunter und pendelt nicht`() {
        val scene = FloatArray(1000) { if (it < 400) 0.7f else 0.1f }
        val g = run(scene, LightGuard().apply { aim(1f, 0, byHand = true) })
        assertEquals(0.3f, g.ev, 0.001f)
        assertEquals(0.3f, run(scene, g).ev, 0.001f)
    }

    @Test
    fun `losgelassen gilt nichts mehr von Hand`() {
        fun held(ev: Float) = LightGuard().apply { aim(ev, 0, byHand = true) }
        assertEquals(0f, held(1f).apply { release(500) }.ev, "heller gezogen")
        assertEquals(0f, held(-1.5f).apply { release(500) }.ev, "dunkler gezogen")
        // Ein Siebtel weiss: von Hand erlaubt, danach wieder zu viel
        val sky = FloatArray(1000) { if (it < 150) 2f else 0.2f }
        val g = run(sky, held(0f))
        assertEquals(0f, g.ev)
        g.release(20_000)
        var t = 20_000L
        repeat(60) { t += 100; g.update(camera(sky, g.ev), t) }
        assertTrue(g.ev < 0f)
        // Selbst abgedunkelt: springt beim Loslassen nicht wieder ins Weisse
        val white = run(FloatArray(1000) { if (it < 500) 1.5f else 0.1f }, held(0f))
        val low = white.ev
        assertTrue(low < 0f)
        assertEquals(low, white.apply { release(20_000) }.ev)
    }

    @Test
    fun `nur ISO oder nur Zeit gewaehlt - der andere Wert gleicht aus`() {
        val isos = 50f..3200f
        val times = 60_000f..500_000_000f
        fun of(iso: Int?, time: Long?, autoIso: Int = 800, autoTime: Long = 20_000_000) = balanced(iso, time, autoIso, autoTime, isos, times)
        assertEquals(50 to 320_000_000L, of(50, null))
        assertEquals(1600 to 10_000_000L, of(null, 10_000_000))
        assertEquals(50 to 500_000_000L, of(50, null, 3200, 40_000_000), "laenger als erlaubt geht nicht")
        assertEquals(3200 to 1_000_000L, of(null, 1_000_000), "mehr ISO gibt es nicht")
        assertEquals(100 to 5_000_000L, of(100, 5_000_000))
        assertEquals(800 to 20_000_000L, of(null, null))
    }
}
