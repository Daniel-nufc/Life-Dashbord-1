package app.blickwinkel.composer

import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortraitTest {
    private val straight = Head(0.5f, 0.4f, 0.35f, 0f, 0f, 0f, 0.05f)

    /** Eine Hand, deren Fingerspitzen bei [x], [y] liegen und deren Handgelenk darunter ist. */
    private fun hand(x: Float, y: Float) = Hand(FloatArray(42) { if (it % 2 == 0) x + (it / 2 % 4 - 1.5f) * 0.01f else y + if (it / 2 in intArrayOf(8, 12, 16)) 0f else 0.1f })

    private fun cue(want: Head, me: Head, mirror: Boolean = false, held: Boolean = false) = coach(Portrait(want, emptyList()), Portrait(me, emptyList()), mirror, held).cue

    @Test
    fun wieImVorbildPasst() {
        val p = Portrait(straight, listOf(hand(0.6f, 0.5f)))
        val c = coach(p, p, mirror = true, held = true)
        assertNull(c.cue)
        assertTrue(c.ready && c.match > 0.99f, "$c")
    }

    @Test
    fun seitenAusSichtDerPerson() {
        // Im Bild soll der Kopf weiter nach rechts. Ungespiegelt ist das für die Person links, in der Selfie-Kamera rechts
        val want = straight.copy(yaw = 40f)
        assertEquals("Gesicht weiter nach links", cue(want, straight))
        assertEquals("Gesicht weiter nach rechts", cue(want, straight, mirror = true))
        assertEquals("Kopf etwas nach rechts", cue(straight.copy(x = 0.7f), straight, mirror = true))
        assertEquals("Kopf etwas nach links neigen", cue(straight.copy(roll = 25f), straight))
        assertEquals("Schau gerade zur Kamera", cue(straight, want))
    }

    @Test
    fun abstandZuerst() {
        val far = straight.copy(size = 0.2f, yaw = 40f)
        assertEquals("Handy näher ran", cue(straight, far, held = true))
        assertEquals("Komm ein Stück näher", cue(straight, far))
        assertEquals("Handy etwas höher halten", cue(straight.copy(y = 0.55f), straight, held = true))
        assertEquals("Kinn etwas hoch", cue(straight.copy(pitch = 25f), straight))
        assertEquals("Und jetzt lächeln", cue(straight.copy(smile = 0.9f), straight))
    }

    @Test
    fun schieferKopfPasstNicht() {
        fun ready(me: Head) = coach(Portrait(straight, emptyList()), Portrait(me, emptyList()), true, true).ready
        assertTrue(ready(straight.copy(roll = straight.roll + 8)))
        assertTrue(!ready(straight.copy(roll = straight.roll + 15)))
        assertTrue(!ready(straight.copy(yaw = straight.yaw + 20)))
    }

    /** Verdeckt das Handy im Spiegel das halbe Gesicht, rät das Netz „ganz zur Seite“. Dazu sagt die App nichts. */
    @Test
    fun hinterDemHandyKeineFalscheAnsage() {
        val hidden = Portrait(straight.copy(yaw = 65f, clear = false), emptyList())
        assertTrue(coach(Portrait(straight, emptyList()), hidden, true, true, glass = true).ready)
        assertNull(coach(Portrait(straight.copy(clear = false), emptyList()), hidden, true, true).cue)
    }

    /** Ein Story-Bild (9:16) mit jemandem auf einer Treppe: Früher wurden daraus Kopf und Schultern, und die Beine fehlten. */
    @Test
    fun werGanzZuSehenIstBehaeltSeineBeine() {
        val story = 9f / 16
        fun person(size: Float) = Portrait(straight.copy(size = size), emptyList(), story)
        assertNull(person(0.11f).close(1080, 1920))
        val near = person(0.2f).close(1080, 1920)!!
        assertEquals(0.75f, near.width * 1080 / (near.height * 1920), 0.01f)
        assertTrue(0.2f / near.height >= Portrait.NEAR)
    }

    /** Die Selfie-Kamera zeigt am ausgestreckten Arm viel mehr als das Vorbild: Der Zoom gleicht das aus. */
    @Test
    fun zoomtBisDasGesichtSoGrossIstWieImVorbild() {
        fun to(size: Float, zoom: Float = 1f, x: Float = 0.5f, y: Float = 0.45f, want: Float = 0.35f) = reach(Portrait(straight.copy(size = want), emptyList()), Portrait(straight.copy(x = x, y = y, size = size), emptyList()), zoom, 1f, 3f)
        assertEquals(1.75f, to(0.2f)!!, 0.01f)
        assertEquals(3f, to(0.08f)!!, 0.01f)
        // Zu nah herangekommen: wieder heraus, aber nie weiter als ganz
        assertEquals(1.4f, to(0.5f, 2f)!!, 0.01f)
        assertNull(to(0.6f))
        assertNull(to(0.33f, 1.6f))
        // Am Rand nur so weit, dass der Kopf ganz im Bild bleibt
        val z = to(0.2f, x = 0.72f)!!
        assertTrue(z in 1.2f..1.6f && 0.5f + (0.22f + 0.1f) * z <= 1f, "$z")
    }

    /** Im Spiegel gehört das Handy zur Pose: Es bleibt am Gesicht, bewegt wird man selbst. */
    @Test
    fun imSpiegelBleibtDasHandyAmGesicht() {
        fun say(want: Head) = coach(Portrait(want, emptyList()), Portrait(straight, emptyList()), mirror = true, held = true, glass = true).cue
        assertEquals("Näher an den Spiegel", say(straight.copy(size = straight.size * 1.5f)))
        assertEquals("Etwas weg vom Spiegel", say(straight.copy(size = straight.size * 0.6f)))
        // Dreht sich das Handy nach links, wandert alles im Bild nach rechts; kippt es hoch, wandert alles nach unten
        assertEquals("Handy etwas nach links drehen", say(straight.copy(x = straight.x + 0.2f)))
        assertEquals("Handy etwas nach oben kippen", say(straight.copy(y = straight.y + 0.15f)))
        assertNull(say(straight))
    }

    @Test
    fun handAnsagen() {
        val cheek = Portrait(straight, listOf(hand(0.63f, 0.42f)))
        val none = Portrait(straight, emptyList())
        assertEquals("Hand an die Wange", coach(cheek, none, true, true).cue)
        assertEquals("Hand ans Kinn", coach(Portrait(straight, listOf(hand(0.5f, 0.58f))), none, true, true).cue)
        assertTrue(!coach(cheek, none, true, true).ready)
        val both = Portrait(straight, listOf(hand(0.35f, 0.6f), hand(0.65f, 0.6f)))
        assertEquals("Auch die andere Hand ans Kinn", coach(both, Portrait(straight, listOf(hand(0.66f, 0.6f))), true, true).cue)
        // Eine Hand zu viel stört nicht
        assertNull(coach(none, cheek, true, true).cue)
    }

    @Test
    fun ohneMessungKeineFalscheAnsage() {
        val unsure = Head(0.5f, 0.4f, 0.35f, 0f, 0f, 0f, null, clear = false)
        // Sonnenbrille: Die Winkel sind unbekannt, also auch nichts dazu sagen
        assertNull(cue(straight.copy(yaw = 25f, pitch = -20f), unsure))
        assertNull(cue(straight.copy(yaw = -50f), unsure.copy(yaw = -65f)))
        assertEquals("Gesicht weiter nach rechts", cue(straight.copy(yaw = -50f), unsure.copy(yaw = 65f)))
        assertEquals("Schau gerade zur Kamera", cue(straight, unsure.copy(yaw = 65f)))
    }

    @Test
    fun speichernUndSpiegeln() {
        val p = Portrait(straight.copy(yaw = 20f, roll = -5f), listOf(hand(0.3f, 0.6f)))
        val back = assertNotNull(Portrait.decode(p.encode()))
        assertEquals(p.encode(), back.encode())
        assertEquals(p.encode(), assertNotNull(Portrait.decode(p.mirrored().mirrored().encode())).encode())
        assertEquals(-20f, p.mirrored().head.yaw)
        assertNull(Portrait.decode(""))
        assertNull(Portrait.decode("1,2,3"))
        assertNull(Portrait.decode(p.head.let { "500,400,350,0,0,0,5,1;1,2,3" }))
    }

    @Test
    fun zuschnittHoltDasGesichtHeran() {
        val (x, y, zoom) = align(Portrait(straight, emptyList()), Portrait(straight.copy(x = 0.6f, size = 0.28f), emptyList()))
        assertEquals(1.25f, zoom, 0.01f)
        val left = (x + 1) / 2 * (1 - 1 / zoom)
        assertEquals(0.5f, (0.6f - left) * zoom, 0.02f)
        assertTrue(y in -1f..1f)
        assertEquals(Triple(0f, 0f, 1f), align(Portrait(straight, emptyList()), Portrait(straight.copy(size = 0.5f), emptyList())))
    }

    @Test
    fun listeLesbar() {
        val lines = File(System.getProperty("models.dir"), "vorbilder/liste.txt").readLines().filter { it.isNotBlank() }
        val portraits = lines.mapNotNull { l -> l.split('|').let { it[2] to Portrait.decode(it[5]) } .takeIf { it.second != null } }
        assertTrue(portraits.size >= 40, "${portraits.size}")
        for ((name, p) in portraits) {
            assertTrue(p!!.near, name)
            assertTrue(coach(p, p, true, true).ready, name)
            assertTrue(abs(p.head.x - 0.5f) < 0.3f, name)
            // Gespiegelt und dazu die gespiegelte Person: genauso gut
            assertTrue(coach(p.mirrored(), p.mirrored(), true, true).ready, name)
        }
        // Verschiedene Posen gehen nicht durcheinander: höchstens jede zehnte passt zufällig auf eine andere
        val hits = portraits.sumOf { a -> portraits.count { b -> a !== b && coach(a.second!!, b.second!!, true, true).ready } }
        assertTrue(hits < portraits.size * (portraits.size - 1) / 10, "$hits von ${portraits.size * (portraits.size - 1)}")
    }

    /** Echte Bilder durch die echten Netze: Das Vorbild passt zu sich selbst, auch dunkel, klein und gespiegelt, und nicht zu den anderen. */
    @Test
    fun echteBilder() {
        val stored = File(System.getProperty("models.dir"), "vorbilder/liste.txt").readLines().filter { it.isNotBlank() }.associate { l -> l.split('|').let { it[0] to Portrait.decode(it[5]) } }
        val all = listOf("p1386", "p29", "p194").associateWith { id ->
            javaClass.getResourceAsStream("/vorbild_$id.jpg")!!.use { javax.imageio.ImageIO.read(it) }.let { b -> RgbImage(b.width, b.height, IntArray(b.width * b.height).also { b.getRGB(0, 0, b.width, b.height, it, 0, b.width) }) }
        }
        fun RgbImage.each(f: (Int) -> Int) = RgbImage(width, height, IntArray(pixels.size) { f(it) })
        fun dim(p: Int) = (0..2).fold(255 shl 24) { a, c -> a or (((p shr 8 * c and 255) * 0.45f).toInt() shl 8 * c) }
        PortraitFinder(ModelFiles { name -> java.io.RandomAccessFile(File(System.getProperty("models.dir"), name), "r").use { it.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.length()) } }, 4).use { f ->
            for ((id, img) in all) {
                val want = assertNotNull(stored[id])
                fun check(what: String, w: Portrait, i: RgbImage) = coach(w, assertNotNull(f.find(i), "$id $what"), true, true).let { assertTrue(it.ready, "$id $what $it") }
                check("gleich", want, img)
                check("dunkel", want, img.each { dim(img.pixels[it]) })
                check("klein", want, img.resample(Frame.FULL, 270, 360))
                check("gespiegelt", want.mirrored(), img.each { img.pixels[it / img.width * img.width + img.width - 1 - it % img.width] })
                // Zweimal hintereinander verfolgt: wie in der Kamera
                f.track(img)
                assertTrue(coach(want, assertNotNull(f.track(img)), true, true).ready, id)
                for (other in all.keys) if (other != id) assertTrue(!coach(assertNotNull(stored[other]), assertNotNull(f.find(img)), true, true).ready, "$id passt nicht zu $other")
            }
            assertNull(f.find(RgbImage(480, 640, IntArray(480 * 640) { 0xFF336699.toInt() })))
        }
    }

    @Test
    fun ausschnittUmsGesicht() {
        // Bildschirmfoto: Das Gesicht sitzt oben, die Hand gehört mit hinein
        val p = Portrait(Head(0.5f, 0.3f, 0.15f, 0f, 0f, 0f, null), listOf(hand(0.7f, 0.42f)), 1080f / 2340)
        val f = assertNotNull(p.around())
        val cut = frameFor(1080, 2340, f)
        assertTrue(f.top > 0.1f && f.bottom < 0.62f && f.right > 0.7f, "$f")
        assertEquals(1f, cut.width, 0.001f)
        assertTrue(0.3f in cut.top..cut.bottom && 0.42f in cut.top..cut.bottom, "$cut")
        assertNull(Portrait(Head(0.5f, 0.3f, 0.05f, 0f, 0f, 0f, null), emptyList()).around())
    }
}
