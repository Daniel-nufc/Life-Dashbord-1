package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuideTest {
    /** Handy aufrecht, Kamera nach Norden; [yaw] nach rechts, [pitch] nach oben (Grad). */
    private fun pose(yaw: Float, pitch: Float): FloatArray {
        val a = Math.toRadians(-yaw.toDouble())
        val p = Math.toRadians(pitch.toDouble())
        val fwd = doubleArrayOf(-sin(a) * cos(p), cos(a) * cos(p), sin(p))
        val right = doubleArrayOf(cos(a), sin(a), 0.0)
        val up = doubleArrayOf(right[1] * fwd[2] - right[2] * fwd[1], right[2] * fwd[0] - right[0] * fwd[2], right[0] * fwd[1] - right[1] * fwd[0])
        return FloatArray(9) { i -> (when (i % 3) { 0 -> right[i / 3]; 1 -> up[i / 3]; else -> -fwd[i / 3] }).toFloat() }
    }

    @Test
    fun `Rahmen erscheint dort, wo er vorgeschlagen wurde`() {
        val g = Guide()
        val f = Frame(0.6f, 0.5f, 0.25f, 0.25f)
        g.lock(f, pose(0f, 0f), 1f, 10f, 0)
        val v = g.update(pose(0f, 0f), 1)
        assertEquals(f.centerX * 2 - 1, v.x, 0.001f)
        assertEquals(f.centerY * 2 - 1, v.y, 0.001f)
        assertEquals(0.25f, v.size, 0.001f)
    }

    @Test
    fun `Hinweise zeigen in die richtige Richtung`() {
        val still = pose(0f, 0f)
        fun hint(f: Frame) = Guide().apply { lock(f, still, 1f, 10f, 0) }.update(still, 1).hint
        assertEquals(Hint.RIGHT, hint(Frame(0.7f, 0.375f, 0.25f, 0.25f)))
        assertEquals(Hint.LEFT, hint(Frame(0f, 0.375f, 0.25f, 0.25f)))
        assertEquals(Hint.DOWN, hint(Frame(0.375f, 0.75f, 0.25f, 0.25f)))
        assertEquals(Hint.UP, hint(Frame(0.375f, 0f, 0.25f, 0.25f)))
    }

    @Test
    fun `schräges Ziel - die Ansage springt beim Zittern nicht hin und her`() {
        val g = Guide()
        // Gleich weit rechts wie unten, und die Hand wackelt um ein Grad
        g.lock(Frame.centered(0.5f + 0.35f * 0.721f / 0.541f * 0.9f, 0.5f + 0.35f * 0.9f, 0.2f), pose(0f, 0f), 1f, 10f, 0)
        val rng = java.util.Random(4)
        val hints = (1..200).map { g.update(pose(rng.nextGaussian().toFloat() * 0.6f, rng.nextGaussian().toFloat() * 0.6f), it * 16L).hint }
        assertEquals(1, hints.distinct().size, "$hints")
        // Ist es zur Seite geschafft, kommt die andere Richtung
        assertEquals(Hint.DOWN, g.update(pose(13f, 0f), 4000).hint)
    }

    @Test
    fun `am Ziel nimmt ein kurzes Zittern das Grün nicht weg, Weggehen schon`() {
        val g = Guide()
        g.lock(Frame.centered(0.5f, 0.5f, 0.2f), pose(0f, 0f), 1f, 10f, 0)
        var t = 0L
        while (g.phase != Phase.READY && t < 5000) { t += 16; g.update(pose(0f, 0f), t) }
        assertEquals(Phase.READY, g.phase)
        // 1,6 Grad sind bei fünffachem Zoom gut ein Viertel des halben Bildes
        repeat(12) { t += 16; assertEquals(Hint.READY, g.update(pose(1.6f, 0f), t).hint) }
        repeat(20) { t += 16; assertEquals(Hint.READY, g.update(pose(0f, 0f), t).hint) }
        repeat(40) { t += 16; g.update(pose(1.6f, 0f), t) }
        assertEquals(Phase.GUIDING, g.phase)
        // Fast da: keine Richtungen mehr, die beim Zittern wechseln
        val rng = java.util.Random(2)
        val hints = (1..30).map { t += 16; g.update(pose(1.1f + 0.1f * rng.nextFloat(), 0.4f * rng.nextFloat()), t).hint }
        assertEquals(setOf(Hint.ALMOST), hints.toSet())
    }

    @Test
    fun `Handy nach rechts drehen schiebt den Rahmen nach links`() {
        val g = Guide()
        g.lock(Frame(0.6f, 0.375f, 0.25f, 0.25f), pose(0f, 0f), 1f, 10f, 0)
        val before = g.update(pose(0f, 0f), 1).x
        val after = g.update(pose(5f, 0f), 17).x
        assertTrue(after < before - 0.1f, "$before -> $after")
        val y0 = g.update(pose(5f, 0f), 33).y
        assertTrue(g.update(pose(5f, 5f), 49).y > y0, "Handy hoch -> Rahmen runter")
    }

    @Test
    fun `hinzielen, zoomen, bereit`() {
        val g = Guide()
        // Ziel 10 Grad rechts, 3 Grad tiefer
        val f = Frame.centered(0.5f + 0.5f * (Math.tan(Math.toRadians(10.0)) / 0.541).toFloat(), 0.5f + 0.5f * (Math.tan(Math.toRadians(3.0)) / 0.721).toFloat(), 0.25f)
        g.lock(f, pose(0f, 0f), 1f, 10f, 0)
        val phases = mutableListOf<Phase>()
        var last = g.update(pose(0f, 0f), 0)
        var maxZoomStep = 1f
        for (t in 16L..5000L step 16) {
            val k = (t / 1500f).coerceAtMost(1f)
            val v = g.update(pose(10f * k, -3f * k), t)
            maxZoomStep = maxOf(maxZoomStep, v.zoom / last.zoom)
            if (phases.lastOrNull() != v.phase) phases += v.phase
            last = v
        }
        assertEquals(listOf(Phase.GUIDING, Phase.ZOOMING, Phase.READY), phases.filterIndexed { i, p -> i == 0 || p != Phase.GUIDING })
        assertEquals(4f, last.zoom, 0.05f)
        assertEquals(1f, last.size, 0.02f)
        assertTrue(maxZoomStep < 1.08f, "Zoom ruckelt: $maxZoomStep")
    }

    @Test
    fun `schon am Ziel geht es auf Wunsch enger und wieder weiter`() {
        val g = Guide()
        val still = pose(0f, 0f)
        var t = 0L
        for (width in listOf(0.4f, 0.25f, 0.5f)) {
            g.lock(Frame.centered(0.5f, 0.5f, width), still, 1f, 10f, t)
            assertEquals(Phase.GUIDING, g.phase)
            val end = t + 6000
            while (g.phase != Phase.READY && t < end) { t += 16; g.update(still, t) }
            assertEquals(Phase.READY, g.phase, "$width")
            assertEquals(1 / width, g.zoom, 0.05f)
        }
    }

    @Test
    fun `am fernen Ziel noch einmal hinschauen und weiterführen`() {
        val g = Guide()
        val still = pose(0f, 0f)
        g.lock(Frame.centered(0.5f, 0.5f, 0.25f), still, 1f, 10f, 0)
        var ready = -1L
        var settled = -1L
        for (t in 0L..6000L step 16) {
            g.update(still, t)
            if (ready < 0 && g.phase == Phase.READY) ready = t
            if (settled < 0 && g.settled(t)) settled = t
        }
        assertTrue(ready > 0 && settled - ready in Guide.SETTLE_MS..Guide.SETTLE_MS + 50, "$ready $settled")
        // Aus der Nähe zeigt sich links unten etwas
        g.refine(Frame(0.1f, 0.4f, 0.6f, 0.6f), still, 10f, 6001)
        assertEquals(Phase.GUIDING, g.phase)
        assertEquals(4f / 0.6f, g.targetZoom, 0.01f)
        assertEquals(1f, g.baseZoom, "Die nächste Suche beginnt wieder weit")
        assertTrue(g.update(still, 6017).let { it.x < 0 && it.y > 0 })
        assertFalse(g.settled(7000), "Erst wieder am Ziel")
    }

    @Test
    fun `Motiv verloren zoomt wieder raus`() {
        val g = Guide()
        g.lock(Frame.centered(0.5f, 0.5f, 0.25f), pose(0f, 0f), 1f, 10f, 0)
        for (t in 16L..3000L step 16) g.update(pose(0f, 0f), t)
        assertEquals(Phase.READY, g.phase)
        for (t in 3000L..6000L step 16) g.update(pose(30f, 0f), t)
        assertEquals(1f, g.zoom, 0.05f)
    }

    @Test
    fun `woanders hinschauen startet eine neue Suche`() {
        val g = Guide()
        g.lock(Frame(0.6f, 0.375f, 0.25f, 0.25f), pose(0f, 0f), 1f, 10f, 0)
        for (t in 16L..1000L step 16) g.update(pose(0f, 0f), t)
        assertEquals(Phase.GUIDING, g.phase)
        for (t in 1000L..5000L step 16) g.update(pose(110f, 0f), t)
        assertEquals(Phase.IDLE, g.phase)
        assertTrue(g.wantsSearch(5000))
    }

    @Test
    fun `sucht erst, wenn das Handy ruhig ist`() {
        val g = Guide()
        for (t in 0L..1500L step 16) g.update(pose(t / 30f, 0f), t)
        assertFalse(g.wantsSearch(1500))
        for (t in 1516L..3500L step 16) g.update(pose(50f, 0f), t)
        assertTrue(g.wantsSearch(3500))
        g.auto = false
        assertFalse(g.wantsSearch(3500))
    }

    @Test
    fun `gerade gehalten ist die Wasserwaage auf null`() {
        assertEquals(0f, Guide().update(pose(40f, -20f), 0).rollDegrees, 0.01f)
    }

    /** Wie [pose], zusätzlich seitlich gekippt. */
    private fun tilted(yaw: Float, pitch: Float, roll: Float): FloatArray {
        val r = pose(yaw, pitch)
        val a = Math.toRadians(roll.toDouble())
        return FloatArray(9) { i ->
            val right = r[i / 3 * 3]
            val up = r[i / 3 * 3 + 1]
            when (i % 3) { 0 -> right * cos(a) + up * sin(a); 1 -> -right * sin(a) + up * cos(a); else -> r[i].toDouble() }.toFloat()
        }
    }

    @Test
    fun `erst gerade halten, dann bereit`() {
        val g = Guide()
        g.lock(Frame(0.1f, 0.1f, 0.8f, 0.8f), pose(0f, 0f), 1f, 10f, 0)
        var t = 0L
        var v = g.update(tilted(0f, 0f, 10f), t)
        repeat(200) { t += 16; v = g.update(tilted(0f, 0f, 10f), t) }
        assertEquals(Hint.STRAIGHTEN, v.hint)
        repeat(20) { t += 16; v = g.update(tilted(0f, 0f, 2f), t) }
        assertEquals(Hint.READY, v.hint)
    }

    @Test
    fun `nichts Gutes gefunden - erst in neuer Richtung wieder suchen`() {
        val g = Guide()
        var t = 0L
        fun hold(yaw: Float, ms: Long) = repeat((ms / 16).toInt()) { t += 16; g.update(pose(yaw, 0f), t) }
        hold(0f, 2000)
        assertTrue(g.wantsSearch(t))
        g.searchStarted(t)
        g.lookAround(t)
        hold(0f, 1500)
        assertFalse(g.wantsSearch(t), "gleiche Stelle")
        assertEquals(Hint.LOOK_AROUND, g.update(pose(0f, 0f), t).hint)
        hold(30f, 2000)
        assertTrue(g.wantsSearch(t), "neue Richtung")
        // Schon oft vergeblich gesucht: an derselben Stelle länger warten, in neuer Richtung nicht
        g.lookAround(t, pause = 16_000)
        hold(30f, 10_000)
        assertFalse(g.wantsSearch(t))
        hold(0f, 2000)
        assertTrue(g.wantsSearch(t))
    }

    @Test
    fun `Blick durchs Ultraweit wartet, bis die Linse umgeschaltet hat`() {
        val g = Guide()
        var t = 0L
        fun hold(ms: Long) = repeat((ms / 16).toInt()) { t += 16; g.update(pose(0f, 0f), t) }
        hold(2000)
        g.searchStarted(t)
        g.lookWider(t, 0.6f)
        hold(400)
        assertFalse(g.wantsSearch(t), "noch das alte Bild")
        val v = g.update(pose(0f, 0f), t)
        assertEquals(Hint.WIDER, v.hint)
        assertEquals(0.6f, v.zoom)
        hold(600)
        assertTrue(g.wantsSearch(t))
        g.reset(t, 1f)
        assertEquals(Hint.HOLD_STILL, g.update(pose(0f, 0f), t).hint)
    }

    @Test
    fun `ein Fund aus dem normalen Blick sitzt auch im weiten Bild richtig`() {
        val frame = Frame(0.55f, 0.3f, 0.3f, 0.3f)
        val g = Guide()
        val same = g.carry(frame, pose(0f, 0f), 1f, pose(0f, 0f), 0.6f)!!
        assertEquals(0.5f + 0.2f * 0.6f, same.centerX, 0.002f)
        assertEquals(0.5f - 0.05f * 0.6f, same.centerY, 0.002f)
        assertEquals(0.18f, same.width, 0.002f)
        // Inzwischen leicht gedreht: Beide Wege führen an dieselbe Stelle
        val there = g.carry(frame, pose(0f, 0f), 1f, pose(6f, -4f), 0.6f)!!
        fun seen(f: Frame, r: FloatArray, zoom: Float) = Guide().run { lock(f, r, zoom, 10f, 0); update(pose(3f, 0f), 16) }
        val a = seen(frame, pose(0f, 0f), 1f)
        val b = seen(there, pose(6f, -4f), 0.6f)
        assertEquals(a.x, b.x, 0.01f)
        assertEquals(a.y, b.y, 0.01f)
        assertEquals(a.size, b.size, 0.01f)
        assertEquals(null, g.carry(frame, pose(0f, 0f), 1f, pose(80f, 0f), 0.6f))
    }

    @Test
    fun `führt auch zu einem Motiv zurück, das schon hinter einem liegt`() {
        val g = Guide()
        g.lock(Frame(0.4f, 0.4f, 0.3f, 0.3f), pose(0f, 0f), 1f, 10f, 0)
        var t = 0L
        repeat(200) { t += 16; g.update(pose(60f, 0f), t) }
        val v = g.update(pose(60f, 0f), t + 16)
        assertEquals(Phase.GUIDING, v.phase)
        assertEquals(Hint.LEFT, v.hint)
    }

    @Test
    fun `Rahmen lässt sich von Hand verschieben und vergrößern`() {
        val g = Guide()
        g.lock(Frame(0.3f, 0.3f, 0.25f, 0.25f), pose(0f, 0f), 1f, 10f, 0)
        val a = g.update(pose(0f, 0f), 16)
        g.adjust(0.3f, -0.1f, 1.5f, 10f)
        val b = g.update(pose(0f, 0f), 32)
        assertEquals(a.x + 0.3f, b.x, 0.001f)
        assertEquals(a.y - 0.1f, b.y, 0.001f)
        assertEquals(a.size * 1.5f, b.size, 0.001f)
        g.adjust(0f, 0f, 100f, 10f)
        assertEquals(1f, g.update(pose(0f, 0f), 48).size, 0.001f)
    }

    @Test
    fun `Selfie-Kamera - gespiegelte Lage führt genauso`() {
        // Die Selfie-Kamera blickt aus dem Bildschirm: dieselbe Rechnung mit umgedrehter Blickachse
        fun front(r: FloatArray) = FloatArray(9) { if (it % 3 == 2) -r[it] else r[it] }
        val g = Guide()
        g.lock(Frame(0.6f, 0.375f, 0.25f, 0.25f), front(pose(0f, 0f)), 1f, 4f, 0)
        val x0 = g.update(front(pose(0f, 0f)), 1).x
        assertEquals(0.45f, x0, 0.001f)
        // Dreht sich das Handy nach links, blickt der Bildschirm weiter nach rechts: Das Ziel rückt zur Mitte oder weiter weg, nie sprunghaft
        val x1 = g.update(front(pose(2f, 0f)), 17).x
        assertTrue(kotlin.math.abs(x1 - x0) in 0.03f..0.12f, "$x0 -> $x1")
    }

    @Test
    fun `Motiv im Rücken - umdrehen statt kippen`() {
        for (pitch in listOf(-35f, 0f, 30f)) {
            val g = Guide()
            g.lock(Frame.centered(0.5f, 0.5f, 0.3f), pose(0f, -20f), 1f, 10f, 0)
            for (yaw in listOf(120f, 170f, 180f, 200f, 240f)) assertTrue(g.update(pose(yaw, pitch), 1).hint in setOf(Hint.LEFT, Hint.RIGHT), "$yaw/$pitch")
            assertEquals(Hint.LEFT, g.update(pose(120f, pitch), 2).hint)
        }
    }

    @Test
    fun `Rundumblick führt zum Schönsten`() {
        val t = Tour<String>(3)
        fun s(score: Float, name: String?) = Suggestion(Frame.FULL, score, Motif.DECOR, name = name)
        t.add("Tisch", s(7.0f, null), "Starkes Detail")
        t.add("Kranz", s(6.8f, "Adventskranz"), "Adventskranz")
        assertFalse(t.done)
        t.add("Lampe", s(5f, "Lampe"), "Lampe")
        assertTrue(t.done)
        assertEquals("Kranz", t.best)
        assertEquals(listOf("Adventskranz", "Starkes Detail", "Lampe"), t.names)
    }

    @Test
    fun `ein gerade gemachtes Foto kommt nicht noch mal, egal aus welchem Abstand`() {
        val g = Guide()
        val here = pose(0f, 0f)
        fun s(f: Frame, m: Motif) = Suggestion(f, 9f, m)
        val flower = Frame.centered(0.5f, 0.5f, 0.4f)
        assertFalse(g.taken(s(flower, Motif.FLOWER), here, 1f, 0))
        g.remember(here, 2.5f, Motif.FLOWER, 0)
        for (size in listOf(0.2f, 0.4f, 0.7f, 0.87f)) assertTrue(g.taken(s(Frame.centered(0.5f, 0.5f, size), Motif.FLOWER), here, 1f, 1000), "Größe $size")
        assertTrue(g.taken(s(Frame.centered(0.5f, 0.5f, 0.85f), Motif.HORIZON), here, 1f, 1000), "dieselbe Stelle von weiter weg")
        assertTrue(g.taken(s(flower, Motif.FLOWER), pose(3f, 0f), 1f, 1000), "Hand etwas bewegt")
        assertFalse(g.taken(s(flower, Motif.FLOWER), pose(40f, 0f), 1f, 1000), "andere Richtung")
        assertFalse(g.taken(s(flower, Motif.FLOWER), here, 1f, Guide.MEMORY_MS + 1), "lange her")
        g.remember(here, 1f, null, 0)
        g.forget()
        assertFalse(g.taken(s(flower, Motif.FLOWER), here, 1f, 1000), "selbst neu gesucht")
    }

    @Test
    fun `neu suchen zeigt nicht wieder den abgelehnten Ausschnitt`() {
        val g = Guide()
        val here = pose(0f, 0f)
        val left = Suggestion(Frame.centered(0.25f, 0.4f, 0.3f), 9f, Motif.FLOWER)
        val right = Suggestion(Frame.centered(0.75f, 0.6f, 0.3f), 8f, Motif.DETAIL)
        g.lock(left.frame, here, 1f, 10f, 0)
        g.reject(left.motif, 0)
        assertTrue(g.taken(left, here, 1f, 1000))
        assertFalse(g.taken(right, here, 1f, 1000), "das andere Motiv ist jetzt dran")
        g.lock(right.frame, here, 1f, 10f, 1000)
        g.reject(right.motif, 1000)
        assertTrue(listOf(left, right).all { g.taken(it, here, 1f, 2000) })
    }

    @Test
    fun `mehrmals neu suchen vergisst das fotografierte Motiv nicht`() {
        val g = Guide()
        val here = pose(0f, 0f)
        val flower = Suggestion(Frame.centered(0.25f, 0.4f, 0.3f), 9f, Motif.FLOWER)
        g.remember(pose(0f, 0f), 1f / 0.3f, Motif.FLOWER, 0)
        val shot = Suggestion(Frame.centered(0.5f, 0.5f, 0.3f), 9f, Motif.FLOWER)
        // Dreimal getippt, jedes Mal fünf Vorschläge weit daneben
        repeat(15) { i -> g.reject(flower, pose(60f + i, 0f), 1f, 10) }
        assertTrue(g.taken(shot, here, 1f, 1000))
    }

    @Test
    fun `ein verstecktes Motiv in einer fotografierten Landschaft ist neu`() {
        val g = Guide()
        val here = pose(0f, 0f)
        g.remember(here, 1.2f, Motif.HORIZON, 0)
        assertFalse(g.taken(Suggestion(Frame.centered(0.45f, 0.5f, 0.2f), 9f, Motif.ANIMAL), here, 1f, 10))
        assertTrue(g.taken(Suggestion(Frame.centered(0.45f, 0.5f, 0.2f), 9f, Motif.DETAIL), here, 1f, 10), "nur ein Stück Landschaft")
    }

    @Test
    fun `nach dem Foto erst weiterdrehen, dann neu suchen`() {
        val g = Guide()
        var t = 0L
        fun hold(yaw: Float, ms: Long): GuideView {
            var v = g.update(pose(yaw, 0f), t)
            repeat((ms / 16).toInt()) { t += 16; v = g.update(pose(yaw, 0f), t) }
            return v
        }
        hold(0f, 1000)
        g.lookAround(t, taken = true)
        assertEquals(Hint.TAKEN, hold(0f, 8000).hint)
        assertFalse(g.wantsSearch(t), "gleiche Richtung: Das Foto gibt es schon")
        hold(25f, 1500)
        assertTrue(g.wantsSearch(t))
    }

    @Test
    fun `auch einen fast bildfüllenden Rahmen kann man verlassen`() {
        val g = Guide()
        g.lock(Frame.centered(0.5f, 0.5f, 0.97f), pose(0f, 0f), 1f, 10f, 0)
        var t = 0L
        repeat(3) { t += 16; g.update(pose(0f, 0f), t) }
        // Ganz woanders hingeschaut und dort geblieben
        repeat(200) { t += 16; g.update(pose(85f, 0f), t) }
        assertEquals(Phase.IDLE, g.phase)
    }

    @Test
    fun `beim Abdruecken gezeigter Rahmen liegt im Foto richtig, auch wenn es weiter aufgenommen ist`() {
        val g = Guide()
        g.lock(Frame.centered(0.6f, 0.5f, 0.5f), pose(0f, 0f), 1.1f, 10f, 0)
        val f = g.sighted(pose(0f, 0f), 1f)!!
        assertEquals(0.5f + 0.1f / 1.1f, f.centerX, 0.001f)
        assertEquals(0.5f / 1.1f, f.width, 0.001f)
        // Die Hand ist seit dem Druecken nach rechts gewandert: Im Foto liegt er dann weiter links
        assertTrue(g.sighted(pose(4f, 0f), 1f)!!.centerX < f.centerX - 0.03f)
    }

    @Test
    fun `der Rahmen passt auch zum aufgerichteten Foto und ist nie leer`() {
        val f = Frame.centered(0.6f, 0.45f, 0.5f)
        for (roll in listOf(-20f, -8f, 0f, 3f, 8f)) for (pitch in listOf(-6f, 0f, 6f)) for (format in Format.entries) {
            val lie = Tilt(roll, pitch, 0.541f, 0.721f, 0.85f)
            val l = Leveling.of(lie)!!
            val c = sightedCrop(f, 0, lie, format) ?: if (abs(roll) > 10f) continue else error("$roll $pitch $format")
            assertTrue(c.frame.left >= -1e-4f && c.frame.top >= -1e-4f && c.frame.right <= 1.0001f && c.frame.bottom <= 1.0001f, "$roll $pitch $format ${c.frame}")
            for ((u, v) in listOf(c.frame.left to c.frame.top, c.frame.right to c.frame.bottom)) l.source(u, v).let { (x, y) -> assertTrue(x in -1e-3f..1.001f && y in -1e-3f..1.001f) }
            if (abs(roll) > 10f) continue
            val (x, y) = l.source(c.frame.centerX, c.frame.centerY)
            assertEquals(0.6f, x, 0.015f, "$roll $pitch $format")
            assertEquals(0.45f, y, 0.015f, "$roll $pitch $format")
            val a = l.source(c.frame.centerX - 0.5f / c.zoom, c.frame.centerY)
            val b = l.source(c.frame.centerX + 0.5f / c.zoom, c.frame.centerY)
            assertEquals(0.5f, hypot(b.first - a.first, (b.second - a.second) * 4 / 3), 0.01f, "$roll $pitch $format")
        }
    }

    @Test
    fun `kein Rahmen, der uebersteht, zu klein ist oder fast alles zeigt`() {
        val flat = Tilt(0f, 0f, 0.541f, 0.721f)
        fun of(f: Frame, turns: Int = 0) = sightedCrop(f, turns, flat, Format.CLASSIC)
        assertNull(of(Frame(0.6f, 0.3f, 0.5f, 0.5f)))
        assertNull(of(Frame(0.8f, 0.3f, 0.5f, 0.5f)))
        assertNull(of(Frame.centered(0.5f, 0.5f, 0.3f)))
        assertNull(of(Frame.centered(0.5f, 0.5f, 0.95f)))
        // Ein Hauch darueber hinaus rueckt nach innen
        assertEquals(1f, of(Frame(0.51f, 0.3f, 0.5f, 0.5f))!!.frame.right, 0.001f)
        // Quer gehalten: Was im Sucher oben ist, liegt im Foto an der Seite
        val side = of(Frame.centered(0.6f, 0.35f, 0.5f), turns = 1)!!.frame
        assertEquals(0.35f, side.centerX, 0.001f)
        assertEquals(0.4f, side.centerY, 0.001f)
    }
}
