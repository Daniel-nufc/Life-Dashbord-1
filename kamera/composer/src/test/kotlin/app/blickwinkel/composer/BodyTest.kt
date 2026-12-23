package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BodyTest {
    /** Steht frontal, Arme hängen. Im Bild ist die linke Seite der Person rechts. */
    private val stand = body(
        0 to (0.5f to 0.15f), 1 to (0.52f to 0.14f), 2 to (0.48f to 0.14f), 3 to (0.54f to 0.15f), 4 to (0.46f to 0.15f),
        5 to (0.6f to 0.25f), 6 to (0.4f to 0.25f), 7 to (0.64f to 0.38f), 8 to (0.36f to 0.38f), 9 to (0.65f to 0.5f), 10 to (0.35f to 0.5f),
        11 to (0.56f to 0.52f), 12 to (0.44f to 0.52f), 13 to (0.56f to 0.7f), 14 to (0.44f to 0.7f), 15 to (0.56f to 0.88f), 16 to (0.44f to 0.88f),
    )

    private fun body(vararg p: Pair<Int, Pair<Float, Float>>) = p.toMap().let { m -> Body(List(17) { i -> m[i]?.let { Joint(it.first, it.second, 0.9f) } ?: Joint(0f, 0f, 0f) }) }
    private fun Body.with(vararg p: Pair<Int, Pair<Float, Float>>) = p.toMap().let { m -> Body(joints.mapIndexed { i, j -> m[i]?.let { Joint(it.first, it.second, 0.9f) } ?: j }) }
    private fun Body.map(f: (Joint) -> Joint) = Body(joints.map(f))
    private fun cue(target: Body, me: Body, away: Boolean = false, mirror: Boolean = false, alone: Boolean = true) = coach(target, if (away) me.behind() else me, away, mirror, alone).cue
    /** Von hinten ist kein Gesicht zu sehen. */
    private fun Body.behind() = Body(joints.mapIndexed { i, j -> if (i < 3) j.copy(score = 0.1f) else j })

    @Test
    fun `gleiche Haltung passt, auch etwas kleiner und verschoben`() {
        val c = coach(stand, stand, false, false, true)
        assertTrue(c.ready && c.cue == null && c.match > 0.99f, "$c")
        val near = coach(stand, stand.map { it.copy(x = 0.5f + (it.x - 0.5f) * 0.9f + 0.04f, y = 0.5f + (it.y - 0.5f) * 0.9f) }, false, false, true)
        assertTrue(near.ready, "$near")
    }

    @Test
    fun `Abstand und Platz kommen vor den Armen`() {
        val small = stand.map { it.copy(x = 0.5f + (it.x - 0.5f) * 0.6f, y = 0.5f + (it.y - 0.5f) * 0.6f) }
        assertEquals("Komm ein Stück näher", cue(stand, small.with(9 to (0.6f to 0.1f))))
        assertEquals("Geh ein Stück zurück", cue(small, stand))
        assertEquals("Geh zurück, ich sehe deine Füße nicht", cue(stand, stand.map { it.copy(y = it.y + 0.2f) }))
    }

    @Test
    fun `links und rechts stimmen aus Sicht der Person`() {
        val right = stand.map { it.copy(x = it.x + 0.15f) } // steht im Bild zu weit rechts, muss nach links im Bild
        assertEquals("Ein Schritt nach rechts", cue(stand, right))
        assertEquals("Ein Schritt nach links", cue(stand, right, mirror = true))
        assertEquals("Ein Schritt nach links", cue(stand, right, away = true))
        val up = stand.with(7 to (0.7f to 0.25f), 9 to (0.72f to 0.1f)) // der Arm rechts im Bild ist oben
        assertEquals("Linke Hand höher", cue(up, stand))
        assertEquals("Linke Hand tiefer", cue(stand, up))
        assertEquals("Rechte Hand höher", cue(up, stand, mirror = true))
        assertEquals("Rechte Hand höher", cue(up, stand, away = true))
    }

    @Test
    fun `verwechselte Seiten von hinten stören nicht`() = assertTrue(coach(stand, stand.swapped().behind(), true, false, true).ready)

    @Test
    fun `sitzen und stehen, Kopf drehen, Handy kippen`() {
        val sit = stand.with(13 to (0.62f to 0.56f), 14 to (0.38f to 0.56f), 15 to (0.62f to 0.75f), 16 to (0.38f to 0.75f))
        assertEquals("Geh runter, wie auf dem Vorbild", cue(sit, stand))
        assertEquals("Stell dich hin", cue(stand, sit))
        assertEquals("Kopf etwas nach rechts", cue(stand.with(0 to (0.44f to 0.15f)), stand))
        val high = stand.map { it.copy(y = it.y - 0.12f) }
        assertEquals("Handy etwas nach oben kippen", cue(stand, high, alone = false))
        assertNull(cue(stand, high))
    }

    @Test
    fun `der Zuschnitt bringt die Person an den Platz des Vorbilds`() {
        val me = stand.map { it.copy(x = 0.55f + (it.x - 0.5f) * 0.8f, y = 0.45f + (it.y - 0.5f) * 0.8f) }
        val (x, y, zoom) = align(stand, me)
        assertEquals(1.25f, zoom, 0.01f)
        val f = Format.CLASSIC.cut(900, 1200, x, y, zoom)
        assertEquals(0.5f, (me.joints[0].x - f.left) / f.width, 0.02f)
        assertEquals(0.15f, (me.joints[0].y - f.top) / f.height, 0.03f)
        assertEquals(Triple(0f, 0f, 1f), align(stand, stand))
    }

    @Test
    fun `Haltung überlebt das Speichern`() {
        val b = assertNotNull(Body.decode(stand.encode()))
        assertTrue(b.joints.indices.all { kotlin.math.abs(b.joints[it].x - stand.joints[it].x) < 0.001f })
        assertNull(Body.decode("1,2,x"))
        assertNull(Body.decode(null))
        assertEquals(stand.joints[9].x, 1 - stand.mirrored().joints[10].x, 0.001f)
    }

    @Test
    fun `Blickrichtung nur, wenn jemand klar zur Seite schaut`() {
        assertEquals(0, stand.gaze)
        val none = Joint(0f, 0f, 0f)
        val right = Body(stand.joints.mapIndexed { i, j -> if (i == 0) j.copy(x = 0.6f) else if (i == 3) none else j })
        assertEquals(1, right.gaze)
        assertEquals(-1, right.mirrored().gaze)
    }

    @Test
    fun `nur die Person bleibt übrig, Reste daneben nicht`() {
        val m = FloatArray(100)
        for (y in 1..8) for (x in 1..3) m[y * 10 + x] = 0.9f
        m[58] = 1f
        val o = mainPart(10, 10, m)
        assertEquals(24, o.count { it > 0 })
        assertEquals(0f, o[58])
        assertTrue(mainPart(10, 10, FloatArray(100)).all { it == 0f })
    }

    @Test
    fun `eigene Vorbilder werden um die Person herum geschnitten`() {
        val f = frameFor(900, 1600, Frame(0.3f, 0.5f, 0.4f, 0.45f)) // Bildschirmfoto, Person unten
        assertEquals(0.75f, f.width * 900 / (f.height * 1600), 0.01f)
        assertTrue(f.top <= 0.5f && f.bottom >= 0.95f && f.bottom <= 1.001f)
        val tall = frameFor(900, 1600, Frame(0.1f, 0.02f, 0.8f, 0.96f)) // passt nicht hinein: über den Rand hinaus
        assertEquals(1f, tall.height, 0.001f)
        assertTrue(tall.left < 0 && tall.right > 1)
        assertEquals(0.5f, frameFor(1600, 900, null).centerX, 0.001f)
    }

    @Test
    fun `im leeren Bild steht niemand`() {
        val dir = java.io.File(System.getProperty("models.dir"))
        val files = ModelFiles { name -> java.io.RandomAccessFile(java.io.File(dir, name), "r").use { it.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.length()) } }
        val wall = RgbImage(300, 400, IntArray(120_000) { val v = 120 + it / 300 / 10; 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v })
        BodyFinder(files).use { assertNull(it.find(wall)) }
        val (w, h, mask) = cutOut(files, wall)
        assertEquals(512 to 672, w to h)
        assertTrue(mask.average() < 0.3, "${mask.average()}")
    }

    /** Spielt eine Sitzung durch; [see] liefert, was die Kamera zu einem Zeitpunkt sieht. */
    private fun play(see: (Long) -> Coach?): List<Act> {
        val s = Session("Hände in die Taschen.", false)
        val all = mutableListOf(s.begin(0))
        var now = 0L
        while (s.phase != Session.Phase.DONE && now < 200_000) {
            now += 150
            val a = s.update(now, see(now), false) ?: continue
            all += a
            if (a == Act.Shoot) all += s.shot(now.also { now += 1500 })
        }
        return all
    }

    @Test
    fun `eine Sitzung macht drei Runden und hört dann auf`() {
        val all = play { if (it < 3000) null else Coach(0.9f, null, true) }
        assertEquals(3, all.count { it == Act.Shoot })
        assertEquals(Act.Done, all.last())
        assertEquals(listOf(3, 2, 1), all.filterIsInstance<Act.Count>().take(3).map { it.left })
        assertEquals("Hände in die Taschen.", (all[1] as Act.Say).text)
    }

    @Test
    fun `wer die Pose nicht trifft, bekommt Ansagen und trotzdem Bilder`() {
        val all = play { Coach(0.4f, "Linke Hand höher", false) }
        assertTrue(all.count { it == Act.Say("Linke Hand höher") } in 2..6)
        assertEquals(3, all.count { it == Act.Shoot })
    }

    @Test
    fun `kommt niemand, wird auch nichts fotografiert`() {
        val all = play { null }
        assertEquals(Act.GiveUp, all.last())
        assertFalse(Act.Shoot in all)
    }

    @Test
    fun `wer nach der ersten Runde weggeht, wird nicht weiter fotografiert`() {
        val all = play { if (it in 1500..9000) Coach(0.9f, null, true) else null }
        assertEquals(1, all.count { it == Act.Shoot })
        assertEquals(Act.GiveUp, all.last())
        assertTrue(all.any { it is Act.Say && "Komm zurück" in it.text })
    }

    @Test
    fun `ein kurzer Aussetzer der Erkennung stört nicht`() {
        val all = play { if (it % 1500 < 450) null else Coach(0.9f, null, true) }
        assertEquals(3, all.count { it == Act.Shoot })
        assertFalse(all.any { it is Act.Say && "Komm zurück" in it.text })
    }

    /** Spielt „In Bewegung“ durch; jede Ansage dauert zwei Sekunden. */
    private fun move(see: (Long) -> Boolean): List<Act> {
        val m = Motion()
        val all = mutableListOf(m.begin(0))
        var now = 0L
        var talk = 2000L
        while (all.last() != Act.Done && all.last() != Act.GiveUp && now < 300_000) {
            now += 150
            val a = m.update(now, null, now < talk, see(now)) ?: continue
            all += a
            if (a == Act.Shoot) {
                assertTrue(see(now), "Foto ohne Person bei $now")
                now += 2500
                all += m.shot(now)
            }
            if (all.last() is Act.Say) talk = now + 2000
        }
        return all
    }

    @Test
    fun `in Bewegung sagt fünf Dinge an und fotografiert jedes`() {
        val all = move { it > 4000 }
        assertEquals(5, all.count { it == Act.Shoot })
        assertEquals(Act.Done, all.last())
        assertEquals(Motion.MOVES, all.filterIsInstance<Act.Say>().drop(1).map { it.text })
    }

    @Test
    fun `in Bewegung darf man kurz aus dem Bild laufen, aber nicht wegbleiben`() {
        assertEquals(5, move { it > 1000 && it % 5000 < 3000 }.count { it == Act.Shoot })
        val gone = move { it in 1000..9000 }
        assertEquals(Act.GiveUp, gone.last())
        assertTrue(gone.any { it is Act.Say && it.text.startsWith("Ich sehe dich nicht") })
        assertFalse(Act.Shoot in move { false })
    }

    @Test
    fun `aus jeder Runde liegt zuerst das beste Bild vorn`() {
        assertEquals(listOf(4, 1, 2, 3, 0), varied(listOf(4, 3, 1, 0, 2), listOf(0, 0, 2, 1, 1)))
    }

    @Test
    fun `von hinten heißt es zuerst umdrehen`() {
        fun face(score: Float) = Body(List(17) { i -> Joint(0.5f + (if (i % 2 == 1) 0.05f else -0.05f), 0.1f + i * 0.05f, if (i < 3) score else 0.9f) })
        assertEquals("Dreh dich um, mit dem Rücken zum Handy", coach(face(0.1f), face(0.9f), true, false, true).cue)
        assertFalse(coach(face(0.1f), face(0.1f), true, false, true).cue.orEmpty().startsWith("Dreh dich um"))
        assertFalse(coach(face(0.9f), face(0.9f), false, false, true).cue.orEmpty().startsWith("Dreh dich um"))
    }

    @Test
    fun `das beste Bild ist scharf und trifft die Pose`() {
        assertEquals(1, rank(listOf(0.9f, 0.9f, 0.5f), listOf(20f, 90f, 100f)).first())
        assertEquals(emptyList(), rank(emptyList(), emptyList()))
    }

    @Test
    fun `der Filter folgt den Farben des Vorbilds`() {
        val scene = RgbImage(60, 80, IntArray(4800) { i -> val v = 40 + (i / 60) * 2; 0xFF000000.toInt() or (v + 20 shl 16) or (v + 10 shl 8) or v })
        fun like(l: Look) = scene.pixels.copyOf().also { Developer(l, scene, 60, 80).apply(it, 0, 0.95f) }.let { lookLike(scene, RgbImage(60, 80, it)).first }
        for (l in listOf(Look.NOIR, Look.ABENDROT, Look.EIS)) assertEquals(l, like(l))
    }
}
