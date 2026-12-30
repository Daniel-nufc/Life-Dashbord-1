package app.blickwinkel

import android.content.ContentUris
import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Knob
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Motif
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Suggestion
import app.blickwinkel.composer.Tune
import app.blickwinkel.composer.Zone
import java.io.File
import java.util.Date
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver

/** Rechnen und Merken ohne Bildschirm. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class LogicTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test
    fun rueckgaengig() {
        val a = Edit()
        val b = Edit(look = Look.GOLD)
        val c = Edit(look = Look.KINO)
        val d = Edit(look = Look.NOIR)
        var s = Steps(a).to(b, 0).to(c, 5_000)
        assertEquals(listOf(a, b), s.past)
        s = s.back()
        assertEquals(b, s.now)
        s = s.back()
        assertEquals(a to listOf(b, c), s.now to s.future)
        assertEquals("am Anfang geht es nicht weiter zurück", s, s.back())
        s = s.forth().forth()
        assertEquals(c, s.now)
        assertEquals(s, s.forth())
        // Nach einem neuen Schritt gibt es kein Vor mehr
        assertTrue(s.back().to(d, 9_000).future.isEmpty())
        // Ein Zug am Regler ist ein Schritt, auch wenn er hundertmal meldet
        var t = Steps(a)
        for (i in 1..100) t = t.to(a.copy(amount = 1f - i / 200f), 10_000L + 16 * i)
        assertEquals(1, t.past.size)
        assertEquals(a, t.back().now)
        // Hin und wieder ganz zurück geschoben: nichts passiert
        assertTrue(t.to(a, 10_000L + 16 * 101).past.isEmpty())
        // Direkt nach „Rückgängig“ zählt die nächste Änderung als eigener Schritt
        assertEquals(2, Steps(a).to(b, 0).to(c, 5_000).back().to(d, 5_100).past.size)
        assertTrue("Der erste Filter der App ist kein Schritt", Steps(a).quiet { b }.past.isEmpty())
        // Kommt er erst nach dem ersten Schritt von Hand, darf „Rückgängig“ ihn nicht mitnehmen
        val late = Steps(a).to(a.copy(tilt = 2f), 0).quiet { it.copy(look = Look.GOLD) }
        assertEquals(Look.GOLD to 2f, late.now.look to late.now.tilt)
        assertEquals(b, late.back().now)
        var many = Steps(a)
        for (i in 1..200) many = many.to(a.copy(amount = i / 300f), i * 1000L)
        assertTrue(many.past.size in 40..80)
    }

    @Test
    fun neueReglerWerdenGemerkt() {
        val e = Edit(look = Look.GOLD, tilt = -3.5f, zones = mapOf(Zone.SKY to Tune().with(Knob.EXPOSURE, -0.4f), Zone.SUBJECT to Tune().with(Knob.WARMTH, 0.3f)), format = Format.POST, cropX = 0.4f)
        assertEquals(e, Edit.decode(e.encode()))
        assertEquals("ein Bereich ohne Änderung fällt weg", setOf(Zone.SUBJECT), e.with(Zone.SKY, Tune()).zones.keys)
        // Beim Übertragen des Looks bleibt der eigene Ausschnitt
        val mine = Edit(look = Look.NOIR, tilt = 2f, format = Format.SQUARE, cropZoom = 1.5f, turns = 1, border = Border.WHITE)
        val got = mine.colorsOf(e)
        assertEquals(e.look to e.zones, got.look to got.zones)
        assertEquals(listOf(mine.tilt, mine.format, mine.cropZoom, mine.turns, mine.border), listOf(got.tilt, got.format, got.cropZoom, got.turns, got.border))
        // Licht aufs Gesicht: Fotos von vor 5.7 bleiben, wie sie waren
        val lit = Edit(face = app.blickwinkel.composer.FaceLight(0.3f, 0.1f))
        assertEquals(lit, Edit.decode(lit.encode()))
        assertFalse("face" in Edit().encode())
        assertNull(Edit.decode("{\"look\":\"FILM\"}")!!.face)
        assertFalse(lit.same(Edit()))
        assertTrue("beim Original gibt es nichts aufzuhellen", lit.use(Look.ORIGINAL).same(Edit(look = Look.ORIGINAL)))
        assertEquals("Vor 3.8 bearbeitet", 0f, Edit.decode("{\"look\":\"FILM\"}")!!.tilt)
        assertTrue(Edit.decode("{\"look\":\"FILM\",\"tilt\":900}")!!.tilt <= Edit.MAX_TILT)
    }

    @Test
    fun imRahmenGefunden() {
        // Ein rotes Foto in jedem Rahmen: Wo das Foto liegen soll, ist es rot, daneben nicht
        for (b in Border.entries) for ((w, h) in listOf(300 to 400, 400 to 300)) {
            val out = PhotoStore.addBorder(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }, b, "Galaxy S25", "f/2.4")
            val f = PhotoStore.inside(b, w, h)
            fun red(x: Float, y: Float) = out.getPixel((x * out.width).toInt().coerceIn(0, out.width - 1), (y * out.height).toInt().coerceIn(0, out.height - 1)).let { Color.red(it) > 200 && Color.green(it) < 60 }
            val e = 0.012f
            assertTrue("$b innen", red(f.left + e, f.top + e) && red(f.right - e, f.bottom - e))
            if (b != Border.NONE) {
                if (f.left > 2 * e) assertFalse("$b links", red(f.left - e, f.centerY))
                if (f.top > 2 * e) assertFalse("$b oben", red(f.centerX, f.top - e))
                if (f.bottom < 1 - 2 * e) assertFalse("$b unten", red(f.centerX, f.bottom + e))
            }
        }
    }

    @Test
    fun ausschnittVerschieben() {
        val wide = Frame(0.1f, 0f, 0.6f, 1f)
        assertEquals(0.25f, wide.slide!!, 0.001f)
        assertEquals(1f, wide.slid(1f).right, 0.001f)
        val tall = Frame(0f, 0.2f, 1f, 0.5f)
        assertEquals(0.4f, tall.slide!!, 0.001f)
        assertEquals(0f, tall.slid(0f).top, 0f)
        assertNull("nichts zu verschieben", Frame(0.01f, 0f, 0.98f, 1f).slide)
        for (at in listOf(0f, 0.3f, 1f)) assertEquals(at, wide.slid(at).slide!!, 0.001f)
    }

    @Test
    fun lautstaerketaste() {
        val keys = Keys()
        var shots = 0
        assertFalse("ohne Kamera regelt sie die Lautstärke", keys.down(KeyEvent.KEYCODE_VOLUME_UP, 0) || keys.up(KeyEvent.KEYCODE_VOLUME_UP))
        keys.shutter = { shots++; true }
        assertTrue(keys.down(KeyEvent.KEYCODE_VOLUME_DOWN, 0))
        repeat(20) { assertTrue(keys.down(KeyEvent.KEYCODE_VOLUME_DOWN, it + 1)) }
        assertTrue(keys.up(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertEquals("festhalten macht nur ein Foto", 1, shots)
        assertFalse(keys.down(KeyEvent.KEYCODE_BACK, 0) || keys.up(KeyEvent.KEYCODE_BACK))
        // Zwischen Drücken und Loslassen die Seite gewechselt: Das Loslassen gehört noch dazu
        keys.down(KeyEvent.KEYCODE_VOLUME_UP, 0)
        keys.shutter = null
        assertTrue(keys.up(KeyEvent.KEYCODE_VOLUME_UP))
        assertFalse(keys.down(KeyEvent.KEYCODE_VOLUME_UP, 0))
    }

    @Test
    fun auswahlHinweise() {
        assertTrue("Noch eins" in pickHint(1))
        assertTrue("Collage" in pickHint(5) && "Feed" in pickHint(10) && "Karussell" in pickHint(11))
        assertTrue(Together.entries.all { it.count.first in 1..2 && it.count.last >= 4 })
    }

    @Test
    fun lookUebertragenUndEntfernen() {
        val dir = File(context.cacheDir, "bib").apply { mkdirs() }
        val gallery = FakeGallery()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        shadowOf(activity.application).grantPermissions(*Gallery.permissions)
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, gallery.apply { attachInfo(activity, ProviderInfo().apply { authority = MediaStore.AUTHORITY }) })
        fun uri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        for (i in 1L..3L) gallery.items += FakeGallery.Item(i, File(dir, "Blickwinkel_2026122${i}_101500.jpg").apply { writeText("x") }, "Pictures/Blickwinkel/", 1_790_000_000_000 + i)
        Library.saveEdit(context, uri(1), Edit(look = Look.KINO, amount = 0.7f, cropX = 0.9f))
        Library.saveEdit(context, uri(2), Edit(format = Format.SQUARE))
        Library.copyLook(context, uri(1), listOf(uri(2), uri(3)))
        assertEquals(Edit(look = Look.KINO, amount = 0.7f, format = Format.SQUARE), Library.edit(context, uri(2)))
        assertEquals(Look.KINO, Library.edit(context, uri(3)).look)
        assertFalse("Die App sucht sich keinen anderen Filter mehr aus", Library.isNew(context, uri(3)) || Library.isNew(context, uri(1)))
        // Aus der Galerie geholt: Beim Entfernen verschwindet nur die Bearbeitung, das Foto bleibt liegen
        val shot = Shot(uri(2), 0L, true)
        assertTrue(runBlocking { Library.remove(context, listOf(shot)) }.isEmpty())
        assertEquals(Edit(), Library.edit(context, uri(2)))
        assertFalse(gallery.items.first { it.id == 2L }.trashed)
        // Eine eigene Aufnahme darf Android ohne Rückfrage nicht in den Papierkorb legen: Dann muss gefragt werden
        assertEquals(listOf(uri(1)), runBlocking { Library.remove(context, listOf(Shot(uri(1), 0L, false))) }.map { it.uri })
        assertEquals("Die Bearbeitung wartet mit im Papierkorb", Look.KINO, Library.edit(context, uri(1)).look)
    }

    @Test
    fun geteiltesUndGespeichertesWirdWiedererkannt() = runBlocking {
        val dir = File(context.cacheDir, "teil").apply { mkdirs() }
        val gallery = FakeGallery()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        shadowOf(activity.application).grantPermissions(*Gallery.permissions)
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, gallery.apply { attachInfo(activity, ProviderInfo().apply { authority = MediaStore.AUTHORITY }) })
        fun uri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        for (i in 1L..3L) gallery.items += FakeGallery.Item(i, File(dir, "Blickwinkel_2026122${i}_101500.jpg").apply { writeText("x$i") }, "Pictures/Blickwinkel/", 1_790_000_000_000 + i)
        // Eine eigene Aufnahme, geteilt aus der Samsung-Galerie: keine Kopie, nichts wird verändert
        assertEquals(uri(1), Library.adopt(context, Uri.parse("content://media/external_primary/images/media/1")))
        assertEquals(Edit(), Library.edit(context, uri(1)))
        assertEquals(3, Library.all(context).size)
        // Jede gespeicherte Fassung zählt, nicht nur die letzte
        val gold = Edit(look = Look.GOLD)
        val noir = Edit(look = Look.NOIR)
        Library.saved(context, uri(1), gold, uri(2))
        Library.saved(context, uri(1), noir, uri(3))
        assertTrue(Library.isSaved(context, uri(1), gold) && Library.isSaved(context, uri(1), noir))
        assertFalse(Library.isSaved(context, uri(1), Edit(look = Look.KINO)))
        gallery.items.first { it.id == 2L }.trashed = true
        assertFalse("im Papierkorb zählt nicht", Library.isSaved(context, uri(1), gold))
        assertTrue(Library.isSaved(context, uri(1), noir))
    }

    @Test
    fun drehenUndSpiegelnBehaltenDenAusschnitt() = runBlocking {
        // Ein buntes Bild: Jede Stelle hat ihre eigene Farbe
        val b = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888)
        for (y in 0 until 160) for (x in 0 until 120) b.setPixel(x, y, Color.rgb(2 * x, y, 90))
        val e = Edit(cropZoom = 2f, cropX = 0.6f, cropY = -0.4f)
        val cut = PhotoStore.cut(b, e)
        fun same(a: Bitmap, c: Bitmap) = a.width == c.width && a.height == c.height && (0 until 25).all { i ->
            val x = (i % 5) * (a.width - 1) / 4
            val y = i / 5 * (a.height - 1) / 4
            listOf<(Int) -> Int>(Color::red, Color::green).all { kotlin.math.abs(it(a.getPixel(x, y)) - it(c.getPixel(x, y))) <= 5 }
        }
        fun with(m: android.graphics.Matrix, s: Bitmap) = Bitmap.createBitmap(s, 0, 0, s.width, s.height, m, true)
        val mirror = android.graphics.Matrix().apply { postScale(-1f, 1f) }
        val right = android.graphics.Matrix().apply { postRotate(90f) }
        assertTrue("gespiegelt", same(with(mirror, cut), PhotoStore.cut(b, e.mirrored())))
        assertTrue("gedreht", same(with(right, cut), PhotoStore.cut(b, e.turned())))
        assertTrue("erst gespiegelt, dann gedreht", same(with(right, with(mirror, cut)), PhotoStore.cut(b, e.mirrored().turned())))
        assertEquals(e, e.mirrored().mirrored())
        assertEquals(e, e.turned().turned().turned().turned())
    }

    @Test
    fun ausschnittWandertNurWoPlatzIst() {
        val e = Edit()
        assertEquals("Ganz und ohne Zoom gibt es nichts zu schieben", e, e.dragged(0.5f, 0.5f, 0.5f, 0.5f, 1f, 300, 400))
        val sq = Edit(format = Format.SQUARE).dragged(0.5f, 0.5f, 0.5f, 0.05f, 1f, 300, 400)
        assertEquals("beim Quadrat aus 3:4 nur hoch und runter", 0f, sq.cropX, 0f)
        assertEquals("nach unten gezogen kommt oben mehr ins Bild", -0.3f, sq.cropY, 0.001f)
        val slow = (1..60).fold(e) { a, _ -> a.dragged(0.5f, 0.5f, 0f, 0f, 1.0005f, 300, 400) }
        assertTrue("auch ganz langsam aufgezogen", slow.cropZoom > 1.02f)
        assertEquals("wieder ganz zu", e, Edit(cropZoom = 2f, cropX = 0.4f).dragged(0.2f, 0.7f, 0f, 0f, 0.4f, 300, 400))
        assertEquals("War der Filter ganz weggedreht, wirkt der nächste wieder", 1f, Edit(amount = 0f).use(Look.GOLD).amount, 0f)
        assertEquals(0.6f, Edit(amount = 0.6f).use(Look.GOLD).amount, 0f)
    }

    @Test
    fun `Was unter dem Finger liegt, bleibt unter dem Finger`() {
        // Welche Stelle des ganzen Fotos an dieser Stelle des Ausschnitts zu sehen ist
        fun Edit.at(x: Float, y: Float, w: Int, h: Int) = window(w, h).let { it.left + x * it.width to it.top + y * it.height }
        for ((w, h) in listOf(900 to 1200, 1200 to 900)) for (turns in 0..1) for (e in listOf(Edit(cropZoom = 1.2f), Edit(cropZoom = 5f, cropX = 0.3f), Edit(format = Format.STORY, cropZoom = 2f, cropY = -0.2f), Edit(format = Format.STORY, tall = true, cropZoom = 1.5f))) {
            val a = e.copy(turns = turns)
            for (zoom in listOf(1f, 1.1f, 0.95f)) {
                val b = a.dragged(0.4f, 0.55f, 0.02f, -0.03f, zoom, w, h)
                val was = a.at(0.4f, 0.55f, w, h)
                val now = b.at(0.42f, 0.52f, w, h)
                assertEquals("$a $zoom", was.first, now.first, 0.001f)
                assertEquals("$a $zoom", was.second, now.second, 0.001f)
            }
            val far = a.dragged(0.5f, 0.5f, 30f, -30f, 1f, w, h).window(w, h)
            assertTrue("bleibt im Foto: $far", far.left >= -0.001f && far.top >= -0.001f && far.right <= 1.001f && far.bottom <= 1.001f)
        }
    }

    @Test
    fun `Aus dem Querfoto wird auf Wunsch ein Hochformat`() = runBlocking {
        fun Edit.shape(w: Int, h: Int) = window(w, h).let { f -> f.width * (if (turns % 2 == 1) h else w) / (f.height * if (turns % 2 == 1) w else h) }
        val story = Edit().shaped(Format.STORY, wide = true)
        assertTrue("9:16 gleich hochkant", story.tall)
        assertEquals(9f / 16, story.shape(1200, 900), 0.001f)
        assertEquals("die ganze Höhe bleibt", 1f, story.window(1200, 900).height, 0.001f)
        assertFalse("3:4 dreht sich weiter mit", Edit().shaped(Format.CLASSIC, wide = true).tall)
        assertTrue("einmal hochkant, bleibt es das", story.shaped(Format.POST, wide = true).tall)
        assertFalse("ein Hochkant-Foto braucht das nicht", Edit().shaped(Format.STORY, wide = false).tall)
        assertEquals("Ganz ist wieder das ganze Foto", Edit(), story.shaped(null, wide = true))
        assertTrue(Edit().wide(1200, 900) && Edit(turns = 1).wide(900, 1200) && !Edit(turns = 1).wide(1200, 900))
        // Gespeichert und geschnitten
        assertEquals(story, Edit.decode(story.encode()))
        assertFalse("sonst steht davon nichts in der Datei", "tall" in Edit(format = Format.STORY).encode())
        assertEquals("so waren Querfotos in 9:16 bisher geschnitten", 16f / 9, Edit.decode("{\"format\":\"STORY\"}")!!.shape(1200, 900), 0.001f)
        val b = PhotoStore.cut(Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888), story)
        assertEquals(169 to 300, b.width to b.height)
        assertFalse("ein Vorschlag bringt seinen eigenen Ausschnitt mit", story.with(Proposal(Look.KINO, 1f, Format.CLASSIC, 0f, 0f, 1f)).tall)
    }

    @Test
    fun `Ein Filter im Abzug schneidet nichts weg`() = runBlocking {
        val small = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
        val ready = listOf(Look.LEUCHTEND to 1f, Look.AUTO to 1f, Look.KINO to 1.5f, Look.DIA to 1f).map { (l, z) -> Proposal(l, 0.7f, Format.CLASSIC, 0.2f, 0f, z) to small }
        val now = Edit(format = Format.CLASSIC).lookOf(ready[0].first)
        val made = mutableListOf<Edit>()
        val all = versionsOf(now, ready, small) { made += it; small }
        assertEquals("Auto" to "Original", all[0].title to all[1].title)
        val near = all.single { it.title == "Näher" }
        assertEquals("enger, aber mit dem empfohlenen Filter", now.copy(cropX = 0.2f, cropZoom = 1.5f), near.edit)
        for (v in all) if (v != near) assertEquals(v.title, 1f, v.edit.window(300, 400).area, 0.001f)
        assertTrue(all.any { it.title == "Kino" })
        assertTrue("jedes Bildchen zeigt genau seine Fassung", all.filter { !it.plain }.all { it.edit in made })
        // Schon beim Fotografieren so eng: Dann gibt es nichts Engeres
        assertTrue(versionsOf(now.copy(cropZoom = 1.4f), ready, small) { small }.none { it.title == "Näher" })
        assertTrue(versionsOf(now, ready.filter { it.first.cropZoom == 1f }, small) { small }.none { it.title == "Näher" })
    }

    @Test
    fun `Mit Rahmen passt ein Foto noch ganz in den Feed`() {
        for (b in listOf(Border.PAPER, Border.SHOT_ON, Border.WHITE)) for ((w, h) in listOf(1080 to 1440, 1080 to 1350, 1501 to 2000, 1200 to 900)) {
            val out = PhotoStore.addBorder(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888), b, "Galaxy S25", "f/2.4")
            assertTrue("$b $w × $h: ${out.width} × ${out.height}", out.width >= 0.75f * out.height)
        }
        assertEquals("quer ist Platz genug", 6f, PhotoStore.sideMargin(1200, 900, 6f, 26f), 0f)
        assertEquals("9:16 ist für die Story", 6f, PhotoStore.sideMargin(1080, 1920, 6f, 26f), 0f)
        assertEquals(9.8f, PhotoStore.sideMargin(1080, 1440, 6f, 26f), 0.1f)
    }

    @Test
    fun `Hinter der Story liegt das Foto selbst, aber dunkel`() {
        val out = PhotoStore.addBorder(Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(250, 120, 20)) }, Border.STORY, "Galaxy S25", "f/2.4")
        val p = out.getPixel(540, 30)
        assertTrue("die Farbe des Fotos: ${Integer.toHexString(p)}", Color.red(p) > Color.green(p) + 20 && Color.green(p) > Color.blue(p) + 10)
        assertTrue("dunkel genug für weiße Schrift", Color.red(p) < 90)
    }

    @Test
    fun zeitzoneAusDemFoto() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val time = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).apply { timeZone = utc }.parse("2026-07-14 10:00:30")!!.time
        assertEquals("+02:00", Refresher.zone("2026:07:14 12:00:30", time))
        assertEquals("-03:30", Refresher.zone("2026:07:14 06:30:10", time))
        assertEquals("+00:00", Refresher.zone("2026:07:14 10:00:30", time))
        // Die Galerie kennt eine ganz andere Zeit, etwa die vom Kopieren: dann die Zone von hier, im Sommer die vom Sommer
        val old = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Berlin"))
            assertEquals("+02:00", Refresher.zone("2019:07:14 12:00:30", time))
            assertEquals("+01:00", Refresher.zone("2019:01:14 12:00:30", time))
        } finally {
            java.util.TimeZone.setDefault(old)
        }
    }

    @Test
    fun kornWieGezeigt() = runBlocking {
        // Halb so groß ausgeschnitten und viermal so groß gespeichert: Das Korn ist im Verhältnis zum Bild dasselbe
        val e = Edit(look = Look.ORIGINAL, cropZoom = 2f, tune = Tune().with(Knob.GRAIN, 1f))
        fun rough(side: Int): Double {
            val gray = Bitmap.createBitmap(side * 3 / 4, side, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
            val b = runBlocking { Darkroom(gray, null, PhotoStore.Info("", Date(0))).render(e) }
            fun at(x: Int, y: Int) = Color.green(b.getPixel(x, y))
            return (0 until 4000).map { i -> val x = i % 200 + 3; val y = i / 200 + 3; kotlin.math.abs(at(x + 1, y) - at(x, y)) }.average() / (0 until 4000).map { i -> kotlin.math.abs(at(i % 200 + 3, i / 200 + 3) - 128) }.average()
        }
        assertTrue("groß gespeichert liegt ein Korn über mehreren Punkten: ${rough(4800)} ${rough(1600)}", rough(4800) < 0.7 * rough(1600))
    }

    @Test
    fun nurEinAuftragUndNieZweimalDasselbe() {
        val said = mutableListOf<String>()
        var made = 0
        val file = Uri.parse("content://t/1")
        val gone = mutableSetOf<Uri>()
        val out = Delivery(context, { _, t -> said += t }) { it !in gone }
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        fun save(what: String, wait: Boolean = false) {
            out.save(what) { if (wait) gate.await(); made++; file }
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        save("a", wait = true)
        assertTrue(out.busy)
        save("a")
        save("b")
        assertEquals("solange etwas läuft, kommt nichts dazu", 0, made)
        gate.complete(Unit)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(out.busy)
        save("a")
        save("b")
        save("a")
        assertEquals(2, made)
        assertEquals(listOf(Errands.SAVED, Errands.KNOWN, Errands.SAVED, Errands.KNOWN), said)
        // Ging es schief, darf man es noch einmal versuchen
        out.save("c") { throw java.io.IOException("voll") }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        save("c")
        assertEquals(Errands.FAILED to Errands.SAVED, said[4] to said[5])
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        out.share(scope) { throw OutOfMemoryError() }
        assertEquals(Errands.NO_MEMORY, said.last())
        out.share(scope) { throw java.io.IOException("weg") }
        assertEquals(Errands.NOT_SHARED, said.last())
        // Inzwischen aus der Galerie gelöscht: Dann noch einmal
        gone += file
        save("a")
        assertEquals(4 to Errands.SAVED, made to said.last())
        gone.clear()
        // Bricht es mitten in einer Reihe ab, macht der nächste Versuch dort weiter
        val steps = mutableListOf<Int>()
        var full = true
        fun row() {
            out.saveAll(listOf("x", "y", "z"), "Seiten") { i -> if (i == 1 && full) throw java.io.IOException("voll"); steps += i; file }
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        row()
        assertEquals(Errands.FAILED, said.last())
        full = false
        row()
        assertEquals("genannt wird, was neu dazukam", listOf(0, 1, 2) to "2 Seiten in der Galerie gespeichert", steps to said.last())
        row()
        assertEquals(3 to Errands.KNOWN, steps.size to said.last())
        assertFalse(out.busy)
    }

    @Test
    fun spaeteVerkleinerungSagtWasVerlorenGeht() {
        assertEquals("12 statt 50 Megapixel", Refresher.Saved(Uri.EMPTY, 1, 12_200_000, 50_100_000).loss)
        assertNull(Refresher.Saved(Uri.EMPTY, 1, 12_000_000, 12_200_000).loss)
        assertNull(Refresher.Saved(Uri.EMPTY, 1).loss)
        assertEquals(Date(0), Date(0))
    }

    @Test
    fun `etwas weiter aufnehmen, aber nie mit einer anderen Linse`() {
        val steps = listOf(1f, 3f)
        assertEquals(1.8f, stepBack(2f, 0.9f, steps, 0.6f), 0.001f)
        assertEquals("bei 1x ist kein Platz", 1f, stepBack(1f, 0.9f, steps, 0.6f), 0f)
        assertEquals("nicht vom Tele zurueck zur Hauptkamera", 3.03f, stepBack(3.2f, 0.9f, steps, 0.6f), 0.001f)
        assertEquals("nichts auszugleichen", 2f, stepBack(2f, 1f, steps, 0.6f), 0f)
        assertEquals("vom normalen Blick bis zum Rand der Linse", 1f, stepBack(1.1f, 0.88f, steps, 0.6f), 0f)
        assertEquals("selbst gewaehltes Ultraweit", 0.72f, stepBack(0.8f, 0.9f, steps, 0.6f), 0.001f)
        assertEquals("hoechstens ein Fuenftel", 4f, stepBack(5f, 0.5f, steps, 0.6f), 0.001f)
    }

    @Test
    fun `der Rahmen aus dem Sucher steht direkt hinter Original`() = runBlocking {
        val b = Bitmap.createBitmap(30, 40, Bitmap.Config.ARGB_8888)
        val gold = Proposal(Look.GOLD, 0.8f, Format.CLASSIC, 0f, 0f, 1f)
        val sight = Proposal(Look.AUTO, 1f, Format.CLASSIC, 0.5f, 0f, 2f, find = Suggestion(Frame.FULL, 0f, Motif.OBJECT, name = "Rahmen"))
        val all = versionsOf(Edit().use(Look.GOLD), listOf(gold to b, sight to b), b) { b }
        assertEquals(listOf("Auto", "Original", "Rahmen", Look.GOLD.title), all.map { it.title })
        assertEquals("nur der Ausschnitt aendert sich", Edit().use(Look.GOLD).copy(format = Format.CLASSIC, cropX = 0.5f, cropZoom = 2f), all[2].edit)
    }
}
