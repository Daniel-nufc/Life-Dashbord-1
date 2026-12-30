package app.blickwinkel.composer

import app.blickwinkel.composer.FaceZoom.Step
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FaceZoomTest {
    private fun face(size: Float, x: Float = 0.5f, y: Float = 0.42f) = Portrait(Head(x, y, size, 0f, 0f, 0f, 0.05f), emptyList())

    /** Eine Kamera zum Ausprobieren: [real] ist das Gesicht bei Zoom 1, alle 140 ms ein Bild, alle 16 ms ein Schritt. */
    private class Rig(val want: Portrait, val follow: FaceZoom = FaceZoom()) {
        var zoom = 1f
        var now = 10_000L
        var trips = 0
        fun run(ms: Long, free: Boolean = true, real: (Float) -> Portrait?) {
            val end = now + ms
            while (now < end) {
                now += 16
                follow.next(zoom, now)?.let { zoom = it }
                if (now % 144 < 16) {
                    val before = follow.aim
                    follow.see(want, real(zoom), zoom, now, 1f, 8f, free)
                    if (before == null && follow.aim != null) trips++
                }
            }
        }
    }

    private fun small(size: Float) = { z: Float -> face(size * z) }

    @Test
    fun faehrtEinmalUndStehtDann() {
        val r = Rig(face(0.36f)).apply { follow.begin(now) }
        r.run(5000, real = small(0.18f))
        assertEquals(2f, r.zoom, 0.05f)
        assertEquals(1, r.trips)
    }

    /** Foto ansehen, Handy weglegen, „Nächste Pose“: Danach muss er wieder so weit können wie vorher. */
    @Test
    fun nachJederPauseWiederGenausoWeit() {
        val r = Rig(face(0.36f)).apply { follow.begin(now) }
        repeat(6) {
            r.run(4000, real = small(0.14f))
            assertEquals(2.57f, r.zoom, 0.08f)
            r.now += 60_000
            r.follow.rest(r.now)
            // Das Handy ist noch gesenkt
            r.run(3000) { null }
        }
        // Auch wer ohne Pause aus dem Bild geht und zurückkommt
        r.run(4000, real = small(0.14f))
        assertEquals(2.57f, r.zoom, 0.08f)
    }

    /** Im Gegenlicht ist das Gesicht herangezoomt nicht mehr zu erkennen: Er versucht es etwas weniger weit und pendelt nicht ewig. */
    @Test
    fun pendeltNicht() {
        val r = Rig(face(0.36f)).apply { follow.begin(now) }
        r.run(60_000) { z -> if (z > 1.5f) null else face(0.15f * z) }
        assertTrue(r.trips <= 9, "${r.trips} Fahrten")
        assertTrue(r.zoom in 1.1f..1.5f, "${r.zoom}")
        val before = r.trips
        r.run(30_000) { z -> if (z > 1.5f) null else face(0.15f * z) }
        assertEquals(before, r.trips)
    }

    @Test
    fun beimAusloesenBewegtSichNichts() {
        val r = Rig(face(0.36f)).apply { follow.begin(now) }
        r.run(3000, free = false, real = small(0.18f))
        assertEquals(1f, r.zoom)
        assertNull(r.follow.aim)
    }

    @Test
    fun einAusreisserZaehltNicht() {
        val f = FaceZoom().apply { begin(0) }
        val want = face(0.36f)
        assertEquals(Step.SOON, f.see(want, face(0.12f), 1f, 1000, 1f, 8f))
        assertEquals(Step.STILL, f.see(want, face(0.36f), 1f, 1140, 1f, 8f))
        assertEquals(Step.SOON, f.see(want, face(0.18f), 1f, 1280, 1f, 8f))
        assertEquals(Step.MOVING, f.see(want, face(0.18f), 1f, 1420, 1f, 8f))
        assertNotNull(f.aim)
    }

    /** Sitzt das Gesicht oben am Rand, kann der Zoom nicht weiter. Dann hilft „höher halten“, nicht „näher ran“. */
    @Test
    fun amRandZuerstDieLage() {
        val want = face(0.48f)
        val me = face(0.34f, y = 0.18f)
        assertEquals("Handy näher ran", coach(want, me, true, true).cue)
        assertEquals("Handy etwas höher halten", coach(want, me, true, true, zooms = true).cue)
        // Sitzt es richtig und der Zoom ist am Ende, bleibt es beim Abstand
        assertEquals("Handy näher ran", coach(want, face(0.3f), true, true, zooms = true).cue)
    }
}
