package app.blickwinkel.composer

import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ComposerTest {
    /**
     * Ältere Prozessoren ohne VNNI (manche bei GitHub) laufen bei 8-Bit-Netzen über und wählen in diesem gemalten Bild einen weiteren Rahmen,
     * siehe README 5.1. Handys sollten genau rechnen; das zeigt der Selbsttest der App.
     */
    private val exact = java.io.File("/proc/cpuinfo").takeIf { it.exists() }?.readText().orEmpty().let { "vnni" in it || "flags" !in it }

    /** Blauer Himmel, dunkelgrünes Land, kleines rotes Häuschen links am Horizont oder ein heller Strandfleck. */
    private fun cliff(beach: Boolean = false) = RgbImage(600, 800, IntArray(600 * 800) { i ->
        val x = i % 600
        val y = i / 600
        val noise = (x * 7919 + y * 104729) % 23
        when {
            y < 400 -> 0xFF3C78D2.toInt()
            beach && x in 120..220 && y in 405..470 -> 0xFFF0DCAA.toInt() - noise * 0x010101
            !beach && x in 130..190 && y in 400..470 -> 0xFFE05030.toInt() - noise * 0x010101
            else -> 0xFF285028.toInt() + noise * 0x010101
        }
    })

    @Test
    fun `findet das kleine Häuschen und zoomt hin`() = loadModels().use { m ->
        val s = Composer(m).suggest(cliff())
        assertTrue(s.isNotEmpty())
        val f = s.first().frame
        assertTrue(f.left < 160f / 600 && f.right > 160f / 600 && f.top < 435f / 800 && f.bottom > 435f / 800, "$f")
        if (exact) assertTrue(f.zoom > 1.5f, "zu weit: ${s.map { listOf(it.frame, it.frame.zoom, it.motif, it.score) }}")
    }

    @Test
    fun `die Probe für den Selbsttest kommt heraus, auch wenn jemand es weit mag`() = loadModels().use { m ->
        val f = Composer(m) { -4f }.probe()!!
        if (exact) assertEquals(PROBED, f.width, 0.02f) else assertTrue(f.width > PROBED)
    }

    @Test
    fun `sucht, was man sich wünscht, und sagt, wenn es fehlt`() = loadModels().use { m ->
        val c = Composer(m)
        val near = c.search(cliff(), wish = Wish.DETAIL)
        assertTrue(near.granted && near.list.isNotEmpty() && near.list.all { it.frame.width <= 0.5f }, "Details sind nah: ${near.list.map { it.frame }}")
        assertTrue(c.search(cliff(), 2f, wish = Wish.DETAIL, zoom = 3f).granted, "Wer schon dreifach zoomt, sieht nur Details")
        val wide = c.search(cliff(), wish = Wish.WIDE)
        assertTrue(wide.granted && wide.list.isNotEmpty() && wide.list.all { it.frame.width >= 0.6f }, "Weite bleibt weit: ${wide.list.map { it.frame }}")
        assertEquals(null, wide.far())
        // Kein Mensch, kein Tier: das Übliche zeigen, aber nicht so tun, als wäre es das
        val life = c.search(cliff(), wish = Wish.LIFE)
        assertTrue(!life.granted)
        assertEquals(c.search(cliff()).list.map { it.frame }, life.list.map { it.frame })
    }

    @Test
    fun `Ausschnitte bleiben im Bild, auch bei schwarzem Bild`() = loadModels().use { m ->
        val black = RgbImage(300, 400, IntArray(300 * 400) { 0xFF000000.toInt() })
        (Composer(m).suggest(cliff()) + Composer(m).suggest(black)).forEach {
            val f = it.frame
            assertTrue(f.left >= 0f && f.top >= 0f && f.right <= 1.001f && f.bottom <= 1.001f, "$f")
            assertTrue(it.score.isFinite())
        }
    }

    private fun meadowWithPerson(box: Frame): Scene {
        val img = RgbImage(300, 400, IntArray(300 * 400) { 0xFF609060.toInt() })
        val grass = IntArray(Models.SEGMENT_SIZE * Models.SEGMENT_SIZE) { 9 }
        return Scene.analyse(img, FloatArray(Models.SALIENCY_SIZE * Models.SALIENCY_SIZE), grass, listOf(Detection(Motif.PERSON, 0.9f, box)))
    }

    @Test
    fun `Menschen werden nicht am Knie abgeschnitten`() = loadModels().use { m ->
        val b = Frame(0.42f, 0.25f, 0.16f, 0.6f)
        val scene = meadowWithPerson(b)
        val c = Composer(m)
        fun cutAt(share: Float): Float {
            val bottom = b.top + share * b.height
            val size = 0.45f
            return c.rate(Frame.centered(b.centerX, bottom - size / 2, size), scene, scene.subjects.first())
        }
        assertTrue(cutAt(0.62f) > cutAt(0.73f) + 1f, "Oberschenkel besser als Knie")
        assertTrue(cutAt(0.62f) > cutAt(0.50f) + 1f, "Oberschenkel besser als Hüfte")
    }

    @Test
    fun `niemand wird geköpft, Nahaufnahmen bleiben erlaubt`() = loadModels().use { m ->
        val c = Composer(m)
        val far = meadowWithPerson(Frame(0.42f, 0.25f, 0.16f, 0.6f))
        assertTrue(c.beheads(Frame(0.2f, 0.4f, 0.6f, 0.6f), far), "Kopf ab")
        assertTrue(!c.beheads(Frame(0.2f, 0.2f, 0.6f, 0.6f), far), "Kopf drauf, Füße ab ist etwas anderes")
        assertTrue(!c.beheads(Frame(0f, 0.7f, 0.3f, 0.3f), far), "Person gar nicht im Ausschnitt")
        val near = meadowWithPerson(Frame(0.1f, 0.05f, 0.8f, 0.9f))
        assertTrue(!c.beheads(Frame(0.2f, 0.2f, 0.6f, 0.6f), near), "Gesicht formatfüllend")
        assertTrue(c.beheads(Frame(0.2f, 0.4f, 0.6f, 0.6f), near), "aber nicht nur der Bauch")
    }

    private fun Frame.contains(b: Frame) = b.left >= left && b.right <= right && b.top >= top && b.bottom <= bottom

    /** Einfarbige Szene mit Klassenkarte: [cls] bekommt die Lage (0..1) und liefert die Klasse. */
    @Test
    fun `wer nur im Fernseher zu sehen ist, zählt nicht als Mensch`() {
        val img = RgbImage(300, 400, IntArray(300 * 400) { 0xFF609060.toInt() })
        fun people(vararg spots: Detection) = Scene.analyse(
            img, FloatArray(Models.SALIENCY_SIZE * Models.SALIENCY_SIZE), IntArray(Models.SEGMENT_SIZE * Models.SEGMENT_SIZE), listOf(Detection(Motif.PERSON, 0.9f, Frame(0.3f, 0.3f, 0.2f, 0.3f))), spots.toList(),
        ).people.size
        assertEquals(0, people(Detection(Motif.OBJECT, 0.9f, Frame(0.2f, 0.25f, 0.5f, 0.4f), SCREEN, 0f)))
        assertEquals(1, people(Detection(Motif.OBJECT, 0.9f, Frame(0.6f, 0.6f, 0.3f, 0.3f), SCREEN, 0f)))
        assertEquals(1, people())
    }

    private fun scene(vararg found: Detection, cls: (Float, Float) -> Int): Scene {
        val n = Models.SEGMENT_SIZE
        val img = RgbImage(90, 120, IntArray(90 * 120) { 0xFF708090.toInt() })
        val map = IntArray(n * n) { cls((it % n + 0.5f) / n, (it / n + 0.5f) / n) }
        return Scene.analyse(img, FloatArray(Models.SALIENCY_SIZE * Models.SALIENCY_SIZE), map, found.toList())
    }

    @Test
    fun `im Park zählt die Statue, nicht die Bäume`() {
        val s = scene { x, y -> if (x in 0.45f..0.55f && y in 0.4f..0.65f) 132 else if (y < 0.6f) 4 else 9 }
        assertEquals(Motif.STATUE, s.subjects.first().motif)
        assertTrue(s.subjects.none { it.motif == Motif.TREE })
        loadModels().use { m ->
            val c = Composer(m)
            val statue = c.rate(Frame.centered(0.5f, 0.52f, 0.42f), s, s.subjects.first())
            val trees = c.rate(Frame.centered(0.5f, 0.22f, 0.42f), s, null)
            assertTrue(statue > trees + 1f, "$statue / $trees")
        }
    }

    @Test
    fun `eine Herde gehört zusammen aufs Bild`() {
        fun horse(x: Float) = Detection(Motif.ANIMAL, 0.8f, Frame(x, 0.6f, 0.13f, 0.2f))
        val s = scene(horse(0.15f), horse(0.45f), horse(0.75f)) { _, _ -> 9 }
        val herd = s.subjects.first()
        assertEquals(Motif.ANIMAL, herd.motif)
        assertEquals(0.15f, herd.box.left, 0.01f)
        assertEquals(0.88f, herd.box.right, 0.01f)
        // Mehr als anderthalb Körperlängen Abstand: zwei einzelne Tiere
        val apart = scene(horse(0.1f), horse(0.75f)) { _, _ -> 9 }
        assertTrue(apart.subjects.filter { it.motif == Motif.ANIMAL }.all { it.box.width < 0.2f })
    }

    @Test
    fun `an ein kleines Tier in der Ferne geht es nah ran`() {
        val s = scene(Detection(Motif.ANIMAL, 0.8f, Frame(0.3f, 0.6f, 0.08f, 0.05f))) { _, y -> if (y < 0.5f) 2 else 9 }
        val deer = s.subjects.first()
        assertEquals(Motif.ANIMAL, deer.motif)
        loadModels().use { m ->
            val c = Composer(m)
            fun at(size: Float) = c.rate(Frame.centered(deer.box.centerX, deer.box.centerY, size), s, deer)
            // Ohne die Nähe-Regel gewinnt hier der weite Rahmen
            assertTrue(at(0.2f) > at(0.6f) + 0.4f, "${at(0.2f)} / ${at(0.6f)}")
            val best = c.suggest(cliff(beach = true), s, 6f, 3).first { it.motif == Motif.ANIMAL }
            // Im gemalten Bild ist gar kein Tier zu sehen, der Geschmack kann hier also nicht helfen. Echte kleine Tiere: README, „Messwerte der Suche“
            assertTrue(best.frame.width < 0.45f && best.frame.contains(deer.box), "$best")
        }
    }

    @Test
    fun `der Geschmack benotet jeden Ausschnitt für sich und hält eine leere Wand für schwach`() = loadModels().use { m ->
        val frames = List(11) { Frame(0.05f * it, 0.04f * it, 0.4f, 0.4f) }
        val all = m.taste(cliff(), frames)
        assertEquals(frames.size, all.size)
        val beauty = m.beauty(cliff(), frames)
        // Im Paket gerechnet wären die Noten verrauscht, darum rechnet jeder für sich
        for (i in listOf(0, 7, 8, 10)) {
            assertEquals(m.taste(cliff(), listOf(frames[i]))[0], all[i], 1e-3f, "Ausschnitt $i")
            assertEquals(m.beauty(cliff(), listOf(frames[i]))[0], beauty[i], 1e-3f, "Ausschnitt $i")
        }
        val wall = RgbImage(600, 800, IntArray(600 * 800) { 0xFFD8D4CC.toInt() - (it * 7919 % 5) * 0x010101 })
        val best = Composer(m).suggest(wall).first()
        assertTrue(best.weak, "$best")
    }

    @Test
    fun `ohne Motiv kommt das Signal zum Umschalten vor den Vorschlägen`() = loadModels().use { m ->
        val c = Composer(m)
        fun search(img: RgbImage): Pair<Boolean, Suggestion> {
            var early = false
            return c.suggest(img) { early = true }.first().let { early to it }
        }
        val (empty, view) = search(RgbImage(600, 800, IntArray(600 * 800) { 0xFFD8D4CC.toInt() - (it * 7919 % 5) * 0x010101 }))
        assertTrue(empty)
        assertTrue(view.wantsWide, "$view")
        val face = javaClass.getResourceAsStream("/gesichter/130.jpg")!!.use { javax.imageio.ImageIO.read(it).toRgb() }
        val (_, person) = search(face).also { assertFalse(it.first, "${it.second}") }
        assertEquals(Motif.PERSON, person.motif)
    }

    @Test
    fun `dasselbe Feld ein Stück weiter gilt als dasselbe Foto`() = loadModels().use { m ->
        val (left, right, sky) = m.impressions(cliff(), listOf(Frame(0.1f, 0.5f, 0.4f, 0.4f), Frame(0.13f, 0.5f, 0.4f, 0.4f), Frame(0f, 0f, 0.3f, 0.3f)))
        assertEquals(1f, left.like(left), 1e-3f)
        assertTrue(left.like(right) > left.like(sky) + 0.05f, "${left.like(right)} / ${left.like(sky)}")
        // Kein Vorschlag zeigt fast dasselbe wie ein anderer
        val all = m.impressions(cliff(), Composer(m).suggest(cliff(), count = 3).map { it.frame })
        for (i in all.indices) for (j in 0 until i) assertTrue(all[i].like(all[j]) < 0.96f, "$i $j ${all[i].like(all[j])}")
    }

    @Test
    fun `das Auge nimmt lieber das ganze Gesicht als ein halbes`() = loadModels().use { m ->
        val face = javaClass.getResourceAsStream("/gesichter/130.jpg")!!.use { javax.imageio.ImageIO.read(it).toRgb() }
        val box = m.detect(face).filter { it.motif == Motif.PERSON }.maxBy { it.box.area }.box
        val s = 0.6f
        val whole = Frame((box.centerX - s / 2).coerceIn(0f, 1f - s), (box.top - 0.05f).coerceIn(0f, 1f - s), s, s)
        val marks = m.eye(face, listOf(whole, Frame(0f, 1f - s, s, s), Frame(1f - s, 1f - s, s, s), whole))
        assertTrue(marks[0] > marks[1] && marks[0] > marks[2], marks.toList().toString())
        assertEquals(marks[0], marks[3], 1e-4f)
    }

    @Test
    fun `der zweite Blick bleibt, wenn nichts Neues da ist`() = loadModels().use { m ->
        assertEquals(null, Composer(m).closer(cliff(), 2f))
        assertEquals(null, Composer(m).closer(cliff(), 1f), "Kein Zoom mehr übrig")
    }

    @Test
    fun `ein Auto am Bildrand gilt als abgeschnitten`() {
        val s = scene(Detection(Motif.VEHICLE, 0.9f, Frame(0.5f, 0.4f, 0.5f, 0.3f))) { _, _ -> 6 }
        assertTrue(s.subjects.first().cutOff)
    }

    @Test
    fun `Auffrischen schneidet nichts Erkanntes an und behält das Seitenverhältnis`() = loadModels().use { m ->
        val c = Composer(m)
        for (img in listOf(cliff(), RgbImage(800, 600, IntArray(800 * 600)), RgbImage(300, 900, IntArray(300 * 900) { 0x808080 }))) {
            val f = c.freshen(img)
            assertTrue(f.looks.size in 4..5 && f.looks.any { it.first == Look.AUTO } && f.looks.all { it.second in 0.3f..1f })
            f.crop?.let { k ->
                assertTrue(k.zoom <= 1.3f && k.frame.left >= 0 && k.frame.top >= 0 && k.frame.right <= 1.0001f && k.frame.bottom <= 1.0001f)
                val scene = Scene.analyse(img, m.saliency(img), m.segment(img), m.detect(img), m.spot(img).found)
                for (s in scene.subjects) assertTrue(s.box.left >= k.frame.left && s.box.right <= k.frame.right && s.box.top >= k.frame.top && s.box.bottom <= k.frame.bottom)
            }
        }
    }

    @Test
    fun `jeder Vorschlag zeigt eine andere Stelle`() = loadModels().use { m ->
        val s = scene(Detection(Motif.ANIMAL, 0.9f, Frame(0.2f, 0.55f, 0.12f, 0.14f)), Detection(Motif.FLOWER, 0.7f, Frame(0.7f, 0.6f, 0.12f, 0.12f))) { _, y -> if (y < 0.5f) 2 else 9 }
        val all = Composer(m).suggest(RgbImage(300, 400, IntArray(300 * 400) { if (it / 300 < 200) 0xFF90B0E0.toInt() else 0xFF50803C.toInt() }), s, 6f, 4)
        assertTrue(all.isNotEmpty())
        for (i in all.indices) for (j in 0 until i) assertTrue(all[i].frame.nested(all[j].frame) < 0.5f, "${all[i].frame} steckt in ${all[j].frame}")
        assertEquals(all.count { it.motif == Motif.ANIMAL }.coerceAtMost(1), all.count { it.motif == Motif.ANIMAL })
    }

    @Test
    fun `wer es näher mag, bekommt keinen weiteren Rahmen und umgekehrt`() = loadModels().use { m ->
        var reach = 0f
        val c = Composer(m) { reach }
        fun first() = c.suggest(cliff(), count = 1).first().frame
        fun widest() = first().width
        val usual = first()
        val even = usual.width
        // Eine übliche Vorliebe rückt höchstens näher an dieselbe Stelle: Der Mensch auf der Klippe bleibt das Motiv
        reach = 6f
        val closer = first()
        assertTrue(closer.width <= even && closer.nested(usual) > 0.8f, "$usual $closer")
        reach = 60f
        val near = widest()
        reach = -60f
        val wide = widest()
        assertTrue(near <= even && even <= wide && near < wide, "$near $even $wide")
    }

    @Test
    fun `näher und weiter weg zeigen dieselbe Stelle, nur enger oder mit mehr drumherum`() = loadModels().use { m ->
        var closer = 0
        for (wish in listOf(Wish.ALL, Wish.WIDE, Wish.DETAIL)) for (s in Composer(m).search(cliff(), wish = wish).list) {
            s.closer?.let { closer++; assertTrue(it.frame.width < 0.9f * s.frame.width && it.frame.nested(s.frame) > 0.7f, "$wish: ${s.frame} -> ${it.frame}") }
            s.wider?.let { assertTrue(it.frame.width > 1.1f * s.frame.width && it.frame.nested(s.frame) > 0.7f, "$wish: ${s.frame} -> ${it.frame}") }
            // Wer sich Details oder Weite wünscht, bekommt auch hier nichts anderes
            for (o in listOfNotNull(s.closer, s.wider)) assertTrue(if (wish == Wish.WIDE) o.frame.width >= 0.6f else if (wish == Wish.DETAIL) o.frame.width <= 0.5f else true, "$wish: ${o.frame}")
        }
        assertTrue(closer > 0, "nie geht es näher")
    }

    @Test
    fun `das Ausschnitt-Netz mag das Motiv ganz im Bild`() = loadModels().use { m ->
        val img = RgbImage(300, 400, IntArray(300 * 400) { i ->
            val x = i % 300 - 150
            val y = i / 300 - 210
            if (x * x + y * y < 45 * 45) 0xFFD03020.toInt() else if (i / 300 < 240) 0xFF9CC4EC.toInt() else 0xFF4E7A3A.toInt()
        })
        val (whole, cut) = m.crops(img, Frame.FULL, listOf(Frame.centered(0.5f, 0.52f, 0.75f), Frame(0.5f, 0f, 0.5f, 0.5f))).toList()
        assertTrue(whole > cut + 0.3f, "$whole / $cut")
    }

    @Test
    fun `Fernblick kommt als zweiter Vorschlag dazu und lässt die anderen in Ruhe`() = loadModels().use { m ->
        val c = Composer(m)
        val people = listOf(151 to 90, 130 to 600).map { (n, x) -> javax.imageio.ImageIO.read(javaClass.getResource("/gesichter/$n.jpg")).toRgb().resample(Frame.FULL, 210, 280) to x }
        val img = RgbImage(900, 1200, IntArray(900 * 1200) { i ->
            val x = i % 900
            val y = i / 900
            people.firstOrNull { (_, x0) -> x in x0 until x0 + 210 && y in 480 until 760 }?.let { (p, x0) -> p.pixels[(y - 480) * 210 + x - x0] }
                ?: if (y < 520) (0xFF shl 24) or ((150 + y / 6) shl 16) or ((185 + y / 10) shl 8) or 235 else 0xFFB8A478.toInt() + (x * 7919 + y * 104729) % 13 * 0x010101
        })
        val usual = c.suggest(img)
        val all = c.suggest(img, far = true)
        assertTrue(usual.none { it.far })
        assertEquals(usual.map { it.frame }, all.filterNot { it.far }.map { it.frame })
        assertEquals(1, all.indexOfFirst { it.far }, "$all")
        val f = all[1].frame
        assertTrue(usual.none { it.frame.overlap(f) > 0.3f }, "sonst wäre es dasselbe Foto")
        assertTrue(f.zoom in 2.4f..5.1f && f.left >= 0 && f.top >= 0 && f.right <= 1.0001f && f.bottom <= 1.0001f, "$f")
        assertTrue(c.suggest(img, 2f, far = true).none { it.far }, "Weiter als erlaubt darf er nicht zoomen")
        // Ist in der Ferne nichts Schönes, gibt es auch keinen Fernblick
        assertTrue(c.suggest(cliff(), far = true).none { it.far })
    }

    @Test
    fun `der Fernblick wird erst gerechnet, wenn ihn jemand braucht`() = loadModels().use { m ->
        val c = Composer(m)
        val s = c.search(cliff())
        assertEquals(c.suggest(cliff()).map { it.frame }, s.list.map { it.frame })
        assertEquals(c.suggest(cliff(), far = true).firstOrNull { it.far }?.frame, s.far()?.frame)
    }

    @Test
    fun `Schrift wird gefunden, und der Rand soll nicht durch das Wort gehen`() = loadModels().use { m ->
        val w = 900
        val h = 1200
        fun wall(word: String?, fence: Boolean = false) = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).let { b ->
            val g = b.createGraphics()
            g.color = Color(120, 140, 160); g.fillRect(0, 0, w, h)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.color = Color.WHITE; g.font = Font(Font.SANS_SERIF, Font.BOLD, 90)
            word?.let { g.drawString(it, 300, 600) }
            if (fence) for (x in 200..700 step 40) g.fillRect(x, 520, 12, 90)
            RgbImage(w, h, b.getRGB(0, 0, w, h, null, 0, w))
        }
        assertEquals(emptyList(), m.writing(wall(null)))
        assertEquals(emptyList(), m.writing(wall(null, fence = true)), "ein Zaun ist keine Schrift")
        val found = m.writing(wall("BAHNHOF")).single()
        assertTrue(found.left in 0.27f..0.36f && found.top in 0.4f..0.47f && found.bottom in 0.49f..0.54f && found.right > 0.7f, "$found")

        val c = Composer(m)
        assertEquals(0f, c.torn(Frame(0.2f, 0.2f, 0.75f, 0.75f), listOf(found)), "ganz drauf")
        assertEquals(0f, c.torn(Frame(0f, 0.55f, 0.4f, 0.4f), listOf(found)), "gar nicht drauf")
        val near = c.torn(Frame(0.1f, 0.2f, 0.4f, 0.4f), listOf(found))
        val far = c.torn(Frame(0f, 0f, 0.55f, 1f), listOf(found.copy(top = 0.45f, height = 0.022f)))
        assertTrue(near > far && far > 0f, "große Schrift stört mehr: $near, $far")
        assertEquals(0f, c.torn(Frame(0f, 0f, 0.5f, 0.5f), listOf(Frame(0.45f, 0.1f, 0.1f, 0.3f))), "eine Säule ist keine Schrift")
    }

    @Test
    fun `Schilder werden Motive, Tafeln an einem Pfosten gehören zusammen, Tempo und Preis zählen nicht`() = loadModels().use { m ->
        val c = Composer(m)
        fun line(x: Float, y: Float, w: Float = 0.3f, h: Float = 0.03f) = Frame(x, y, w, h)
        val post = c.signs(listOf(line(0.3f, 0.2f), line(0.32f, 0.24f), line(0.3f, 0.33f), line(0.35f, 0.37f)), emptyList(), 0.75f).single()
        assertEquals("Schild", post.name)
        assertTrue(listOf(0.2f, 0.4f).all { it in post.box.top..post.box.bottom } && post.box.left < 0.3f && post.box.right > 0.65f, "${post.box}")

        assertEquals(2, c.signs(listOf(line(0.02f, 0.1f, 0.4f, 0.07f), line(0.55f, 0.7f, 0.4f, 0.07f)), emptyList(), 0.75f).size, "zwei Schilder weit auseinander")
        assertEquals(emptyList(), c.signs(listOf(line(0.4f, 0.4f, 0.25f, 0.15f)), emptyList(), 0.75f), "„30“ ist zu kurz")
        assertEquals(emptyList(), c.signs(listOf(line(0.4f, 0.8f, 0.15f, 0.02f)), emptyList(), 0.75f), "zu klein")
        val dull = Detection(Motif.OBJECT, 0.3f, Frame(0.28f, 0.17f, 0.36f, 0.12f), null, 0f)
        assertEquals(emptyList(), c.signs(listOf(line(0.3f, 0.2f, 0.3f, 0.05f)), listOf(dull), 0.75f), "Verkehrsschild")
        assertEquals(emptyList(), c.signs(emptyList(), emptyList(), 0.75f))
    }

    @Test
    fun `ein zerschnittenes Wort rückt ganz ins Bild`() = loadModels().use { m ->
        val c = Composer(m)
        val word = Frame(0.04f, 0.39f, 0.27f, 0.053f)
        val f = Frame(0.124f, 0.293f, 0.31f, 0.31f)
        for (format in Format.entries) {
            assertTrue(c.torn(format.crop(f), listOf(word)) >= 0.8f, "vorher zerschnitten")
            val fine = c.readable(f, listOf(word, Frame(0.6f, 0.8f, 0.2f, 0.05f)), format)
            // Für 9:16 steht dieses Wort zu nah am Bildrand; so ein Vorschlag fällt weg
            if (format != Format.STORY) assertEquals(0f, c.torn(format.crop(fine), listOf(word)), "$format $fine")
            assertTrue(fine.width < 0.5f, "nicht viel weiter: $fine")
        }
        // Quer durchs ganze Bild geht es nie ganz hinein, dann gibt es den Vorschlag nicht
        val banner = Frame(0f, 0.4f, 1f, 0.12f)
        assertTrue(c.torn(Format.CLASSIC.crop(Frame(0.3f, 0.3f, 0.3f, 0.3f)), listOf(banner)) >= 0.8f)
    }

    @Test
    fun `ein halber Schmetterling wird zurechtgerückt, ein langes Schiff darf angeschnitten sein`() {
        val s = scene(Detection(Motif.ANIMAL, 0.8f, Frame(0.5f, 0.5f, 0.15f, 0.12f))) { _, _ -> 9 }
        loadModels().use { m ->
            val c = Composer(m)
            val half = Frame(0.25f, 0.4f, 0.31f, 0.31f)
            val cut = c.sliced(half, s)
            assertEquals(Motif.ANIMAL, cut?.motif)
            assertEquals(null, c.sliced(Frame(0.45f, 0.4f, 0.31f, 0.31f), s), "ganz drauf")
            assertEquals(null, c.sliced(Frame(0f, 0f, 0.31f, 0.31f), s), "gar nicht drauf")
            val ship = scene(Detection(Motif.BOAT, 0.8f, Frame(0.05f, 0.5f, 0.8f, 0.2f))) { _, y -> if (y < 0.5f) 2 else 21 }
            assertEquals(null, c.sliced(half, ship))
            for (format in Format.entries) for (box in listOf(cut!!.box, Frame(0f, 0.8f, 0.4f, 0.2f), Frame(0.7f, 0.02f, 0.3f, 0.4f))) {
                val f = c.around(half, box, format)
                assertTrue(f.left >= 0f && f.top >= 0f && f.right <= 1.0001f && f.bottom <= 1.0001f && f.width >= half.width, "$f")
                val seen = format.crop(f)
                // Am Bildrand kann ein schmales Format etwas verlieren, sonst ist alles drauf
                if (box === cut.box) assertTrue(box.left > seen.left && box.right < seen.right && box.top > seen.top && box.bottom < seen.bottom, "$format $seen")
            }
        }
    }

    @Test
    fun `halbe Leute am Seitenrand kosten`() = loadModels().use { m ->
        val c = Composer(m)
        val f = Frame(0.2f, 0.2f, 0.6f, 0.6f)
        fun at(vararg p: Frame) = c.halved(f, p.toList())
        assertEquals(0f, at(Frame(0.4f, 0.3f, 0.1f, 0.4f)), "ganz drin")
        assertEquals(0f, at(Frame(0.05f, 0.3f, 0.1f, 0.4f)), "ganz draußen")
        assertEquals(0f, at(Frame(0.15f, 0.7f, 0.1f, 0.08f)), "klein am Rand")
        assertEquals(0f, at(Frame(0.1f, 0.2f, 0.9f, 0.6f)), "Porträt füllt den Rahmen")
        val half = at(Frame(0.15f, 0.3f, 0.1f, 0.4f))
        assertTrue(half > 0.8f && half < at(Frame(0.75f, 0.2f, 0.1f, 0.6f), Frame(0.4f, 0.3f, 0.1f, 0.4f)), "$half")
    }

    @Test
    fun `wem der Kopf fehlt, der bekommt ihn zurück`() {
        val person = scene(Detection(Motif.PERSON, 0.9f, Frame(0.35f, 0.2f, 0.25f, 0.7f))) { x, y -> if (x in 0.35f..0.6f && y in 0.2f..0.9f) 12 else 9 }
        val crowd = scene(Detection(Motif.PERSON, 0.9f, Frame(0.3f, 0.42f, 0.35f, 0.55f)), Detection(Motif.PERSON, 0.9f, Frame(0.55f, 0.3f, 0.12f, 0.3f))) { _, y -> if (y in 0.3f..0.97f) 12 else 9 }
        loadModels().use { m ->
            val c = Composer(m)
            for (format in Format.entries) {
                val belly = Frame(0.25f, 0.4f, 0.45f, 0.45f)
                val up = c.crowned(belly, person, format)!!
                assertEquals(belly.width, up.width)
                assertTrue(up.top >= 0f && format.crop(up).top < 0.2f, "$format $up")
                assertEquals(null, c.crowned(up, person, format), "danach ist alles gut")
                assertEquals(null, c.crowned(Frame(0.25f, 0.15f, 0.45f, 0.45f), person, format), "Kopf drauf, Beine ab ist in Ordnung")
            }
            assertEquals(null, c.crowned(Frame(0.6f, 0.4f, 0.4f, 0.4f), person, Format.CLASSIC), "steht gar nicht im Rahmen")
            assertEquals(null, c.crowned(Frame(0.2f, 0.39f, 0.5f, 0.5f), crowd, Format.CLASSIC), "der Kopf dahinter zählt nicht")
        }
    }

    @Test
    fun `nested erkennt dieselbe Stelle aus anderem Abstand`() {
        assertEquals(1f, Frame.centered(0.5f, 0.5f, 0.8f).nested(Frame.centered(0.5f, 0.5f, 0.2f)), 0.001f)
        assertEquals(0f, Frame(0f, 0f, 0.3f, 0.3f).nested(Frame(0.5f, 0.5f, 0.3f, 0.3f)), 0.001f)
    }

    @Test
    fun `nur ohne klares Motiv lohnt sich der Blick durchs Ultraweit`() {
        fun s(m: Motif, taste: Float = 0f, cut: Boolean = false, zoom: Float = 0.6f, size: Float = 0.3f) = Suggestion(Frame(0f, 0f, zoom, zoom), 0f, m, cutOff = cut, taste = taste, size = size)
        assertTrue(s(Motif.HORIZON).wantsWide)
        assertTrue(s(Motif.FLOWER, taste = -1f).wantsWide)
        assertTrue(s(Motif.PERSON, cut = true).wantsWide)
        assertFalse(s(Motif.PERSON).wantsWide)
        assertFalse(s(Motif.FLOWER).wantsWide)
        assertTrue(s(Motif.STATUE, zoom = 0.8f).wantsWide, "der Rahmen ist schon fast das ganze Sucherbild")
        assertTrue(s(Motif.VEHICLE, size = 0.6f).wantsWide, "das Auto füllt den Sucher")
        assertTrue(s(Motif.HORIZON, 0.1f).beats(s(Motif.HORIZON, 0.2f)), "fast gleich: das weite")
        assertFalse(s(Motif.HORIZON, -0.3f).beats(s(Motif.HORIZON, 0.2f)))
        assertTrue(s(Motif.HORIZON, -0.3f).beats(s(Motif.PERSON, 0.2f, cut = true)), "ganz drauf ist wichtiger")
    }

    @Test
    fun `die Suche klappt auch, wenn kaum gezoomt werden darf`() = loadModels().use { m ->
        val img = RgbImage(240, 320, IntArray(240 * 320) { i -> if (i / 240 / 40 % 2 == 0) 0xFF305080.toInt() else 0xFFA08040.toInt() })
        val c = Composer(m)
        for (zoom in floatArrayOf(1f, 1.05f, 1.3f)) c.suggest(img, zoom)
        assertTrue(c.suggest(img, 2f).isNotEmpty())
        assertEquals(0, m.place(FloatArray(576 * 768), emptyList()).size)
    }
}
