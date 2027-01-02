package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.GuideView
import app.blickwinkel.composer.Hint
import app.blickwinkel.composer.Grid
import app.blickwinkel.composer.Lines
import app.blickwinkel.composer.Knob
import app.blickwinkel.composer.Leveling
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mix
import app.blickwinkel.composer.MixColor
import app.blickwinkel.composer.Mood
import app.blickwinkel.composer.Palette
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Tip
import app.blickwinkel.composer.Wish
import app.blickwinkel.composer.looksFor
import app.blickwinkel.composer.withAuto
import app.blickwinkel.composer.Motif
import app.blickwinkel.composer.Phase
import app.blickwinkel.composer.Tilt
import app.blickwinkel.composer.Tune
import java.io.File
import java.util.Date
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Matte
import androidx.compose.ui.test.click
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class ScreenshotTest {
    @get:Rule(order = -1)
    val screen = ScreenRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val photo: Bitmap by lazy {
        System.getProperty("photo")?.let { BitmapFactory.decodeFile(it) }
            ?: Bitmap.createBitmap(IntArray(600 * 800) { if (it / 600 < 400) Color.rgb(90, 150, 220) else Color.rgb(60, 100, 60) }, 600, 800, Bitmap.Config.ARGB_8888)
    }

    /** Gespeichert wird außerhalb der Seite, darum muss die Test-Uhr dem Handy zwischendurch Zeit geben. */
    private fun until(what: () -> Boolean) = rule.await(30_000) {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        what()
    }

    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(400)
        val dir = File(System.getProperty("screenshots.dir")!!).apply { mkdirs() }
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.layoutCheck(name)
    }

    /** Zeigt vom Foto genau das, was die Kamera bei Zoom und Blickrichtung zeigen würde. */
    /** Das App-Symbol so, wie das Handy es zeigt: normal, in Handyfarben und auf dem Startbildschirm. */
    @Test
    fun appSymbol() {
        val normal = rule.activity.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        val start = rule.activity.getDrawable(R.drawable.ic_start) as AdaptiveIconDrawable
        val mono = normal.monochrome!!
        fun draw(d: Drawable, paper: Int): Bitmap = Bitmap.createBitmap(288, 288, Bitmap.Config.ARGB_8888).also { d.setBounds(0, 0, 288, 288); Canvas(it).run { drawColor(paper); d.draw(this) } }
        val sheets = listOf(draw(normal, Color.WHITE), draw(start, Color.BLACK), draw(mono, 0xFF1D3A5C.toInt()))
        // Oben Blau, unten Orange – und in der Kugel genau andersherum
        for (b in sheets.take(2)) {
            fun warm(x: Int, y: Int) = b.getPixel(x, y).let { Color.red(it) > Color.blue(it) }
            assertEquals(listOf(false, true, false, true), listOf(warm(144, 12), warm(160, 100), warm(130, 190), warm(60, 262)))
        }
        rule.setContent { androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(Ink)) { sheets.forEach { Image(it.asImageBitmap(), null, Modifier.size(200.dp)) } } }
        shot("appsymbol")
    }

    private fun crop(f: Frame) = Bitmap.createBitmap(
        photo, (f.left * photo.width).toInt(), (f.top * photo.height).toInt(), (f.width * photo.width).toInt(), (f.height * photo.height).toInt(),
    )

    @Test
    fun kamera() {
        rule.mainClock.autoAdvance = false
        val target = Frame(0.13f, 0.52f, 0.36f, 0.36f)
        var ui by mutableStateOf(CameraUi(GuideView(Phase.IDLE, Hint.HOLD_STILL, 1f), zoomRange = 0.6f..10f))
        var shown by mutableStateOf(photo)
        var picked = -1
        val choices = listOf(target, Frame(0.44f, 0.55f, 0.2f, 0.2f), Frame(0.3f, 0.35f, 0.6f, 0.6f)).map { f -> Choice("Pferd", crop(f).asImageBitmap()) } + Choice("Baum", null)
        rule.show {
            CameraScreen(ui, CameraActions(choose = { picked = it })) { Image(shown.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        shot("1_start")
        ui = ui.copy(view = GuideView(Phase.SEARCHING, Hint.SEARCHING, 1f))
        shot("2_suche")
        ui = ui.copy(view = GuideView(Phase.STEADY, Hint.WIDER, 0.6f))
        shot("2_weiter_blick")
        val v = GuideView(Phase.GUIDING, Hint.LEFT, 1f, target.centerX * 2 - 1, target.centerY * 2 - 1, target.width, 1f, -2f)
        ui = ui.copy(view = v, motif = Motif.HORIZON, choices = choices, tip = Tip.TURN_TO_LIGHT, closer = true, wider = true)
        shot("3_fuehren_vier")
        rule.onNodeWithContentDescription("Vorschlag 3: Pferd").performClick()
        assertEquals(2, picked)
        ui = ui.copy(choices = choices.take(3))
        shot("3_fuehren")
        // Ziel außerhalb: Der Ring wartet am Rand
        ui = ui.copy(view = v.copy(x = 1.5f, y = 0.7f, hint = Hint.RIGHT))
        shot("3_fuehren_rand")
        // Kurz vor dem Ziel und mitten in der Zoomfahrt
        ui = ui.copy(view = v.copy(x = -0.12f, y = 0.05f, size = 0.62f, phase = Phase.ZOOMING, hint = Hint.ZOOMING), format = Format.STORY)
        shot("3_zoomfahrt")
        ui = ui.copy(view = v, format = Format.CLASSIC)
        shown = crop(target)
        ui = ui.copy(view = GuideView(Phase.READY, Hint.READY, 2.8f, 0.02f, 0.03f, 1f, 1f, 0.3f))
        shot("4_bereit")
        ui = ui.copy(view = GuideView(Phase.IDLE, Hint.LOOK_AROUND, 1f), choices = emptyList())
        shot("8_weiter")
        ui = ui.copy(tour = TourView(3, listOf("Adventskranz", "Lampe", "Pflanze")), tip = null)
        shot("9_rundum")
        rule.onNodeWithText("Adventskranz, Lampe, Pflanze").assertExists()
        ui = ui.copy(tour = null, name = "Adventskranz", motif = Motif.DECOR, view = v)
        shot("9_kranz")
    }

    @Test
    fun antippen() {
        rule.mainClock.autoAdvance = false
        var ui by mutableStateOf(CameraUi(GuideView(Phase.IDLE, Hint.HOLD_STILL, 1f), zoomRange = 0.6f..10f, spot = Tapped(0.4f, 0.55f)))
        var ev = 0f
        var night = false
        val asked = mutableListOf<Any>()
        rule.show {
            CameraScreen(ui, CameraActions(focus = { x, y -> asked += x to y }, bright = { ev = it; ui = ui.copy(spot = ui.spot?.copy(ev = it)) }, night = { night = it })) {
                Image(photo.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        shot("5_antippen")
        rule.onNodeWithText("Sonne ziehen: heller oder dunkler").assertExists()
        ui = ui.copy(spot = Tapped(0.95f, 0.5f, 0.7f))
        shot("5_antippen_rand")
        ui = ui.copy(spot = null, view = GuideView(Phase.GUIDING, Hint.LEFT, 1f, 0f, 0f, 0.6f, 1f), tip = Tip.NIGHT)
        shot("5_nacht")
        rule.onNodeWithText(Tip.NIGHT.text).performClick()
        assertTrue(night)
        assertEquals(0f, ev, 0f)
    }

    @Test
    fun hilfslinien() {
        rule.mainClock.autoAdvance = false
        val lines = Lines.guiding(Lines.find(PhotoStore.rgb(Bitmap.createScaledBitmap(photo, 300, 400, true))))
        var ui by mutableStateOf(CameraUi(GuideView(Phase.GUIDING, Hint.LEFT, 1f, 0f, 0f, 0.9f, 1f), lines = lines, heart = 0.7f to 0.7f))
        rule.show {
            CameraScreen(ui, CameraActions(grid = { ui = ui.copy(grid = it) })) { Image(photo.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        rule.mainClock.advanceTimeBy(200)
        ui = ui.copy(view = GuideView(Phase.READY, Hint.READY, 1f, 0f, 0f, 1f, 1f))
        rule.mainClock.advanceTimeBy(1800)
        // Linien aussuchen: zwei Tipps, und das Ergebnis ist sofort im Bild zu sehen
        rule.onNodeWithContentDescription("Werkzeuge").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithContentDescription("Linien").performClick()
        for (g in Grid.entries) {
            rule.mainClock.advanceTimeBy(300)
            rule.onNodeWithText(if (g == Grid.OFF) "Aus" else g.title).performSemanticsAction(SemanticsActions.OnClick)
            assertEquals(g, ui.grid)
            shot("50_linien_${g.name.lowercase()}")
        }
        rule.onNodeWithText("Fertig").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Fertig").assertDoesNotExist()
        ui = ui.copy(view = GuideView(Phase.IDLE, Hint.TAKEN, 1f), lines = emptyList())
        shot("51_schon_gemacht")
        rule.onNodeWithText("Das hast du schon. Dreh dich weiter").assertExists()
    }

    @Test
    fun `Teilen legt kein zweites Foto in die Galerie`() = runBlocking {
        val context = rule.activity
        val uri = PhotoStore.share(context, Bitmap.createBitmap(40, 50, Bitmap.Config.ARGB_8888))
        assertEquals(context.packageName + ".teilen", uri.authority)
        val folder = File(context.cacheDir, "teilen")
        assertEquals(1, folder.listFiles()!!.size)
        // Alte Dateien verschwinden beim nächsten Teilen
        folder.listFiles()!!.single().setLastModified(System.currentTimeMillis() - 7_200_000)
        val next = PhotoStore.share(context, Bitmap.createBitmap(40, 50, Bitmap.Config.ARGB_8888))
        assertEquals(listOf(next.lastPathSegment!!.substringAfterLast('/')), folder.listFiles()!!.map { it.name })
        assertNotNull(context.contentResolver.openInputStream(next).use { BitmapFactory.decodeStream(it) })
        val original = android.net.Uri.parse("content://media/external/images/media/1")
        assertFalse("noch nie gespeichert", Library.isSaved(context, original, Edit()))
        Library.saved(context, original, Edit(), android.net.Uri.parse("content://media/external/images/media/999"))
        assertFalse("Datei ist gelöscht", Library.isSaved(context, original, Edit()))
    }

    @Test
    fun geputztesBleibtLiegen(): Unit = runBlocking {
        val c = rule.activity
        val uri = android.net.Uri.parse(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI.toString() + "/4711")
        val spot = PatchStore.save(c, uri, app.blickwinkel.composer.Patch(Frame(0f, 0f, 1f, 1f), app.blickwinkel.composer.RgbImage(8, 8, IntArray(64) { 0xFFFF0000.toInt() })))
        Library.saveEdit(c, uri, Edit(spots = listOf(spot)))
        // Antwortet die Galerie nicht, wird nichts weggeräumt
        Library.sweep(c)
        val red = PatchStore.apply(c, uri, Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888), listOf(spot)).getPixel(4, 4)
        assertTrue(android.graphics.Color.red(red) > 200)
        // Nach dem Putzen gilt eine eigene Tiefe, nach dem Zurücknehmen wieder die alte
        fun depth(v: Float) = app.blickwinkel.composer.Layers(2, 2, FloatArray(4) { v }, 0f..1f, true)
        DepthStore.save(c, uri, depth(0f))
        DepthStore.save(c, uri, depth(1f), listOf(spot))
        assertEquals(1f, DepthStore.load(c, uri, listOf(spot))!!.near[0], 0.01f)
        assertEquals(0f, DepthStore.load(c, uri)!!.near[0], 0.01f)
        DepthStore.forget(c, uri)
        assertNull(DepthStore.load(c, uri, listOf(spot)))
        PatchStore.forget(c, uri)
        Library.saveEdit(c, uri, Edit())
    }

    @Test
    fun collage() {
        val all = Templates.builtIn(rule.activity).take(4).map { runBlocking { Templates.photo(rule.activity, it)!! } }.map { Piece(it, 0.5f, 0.25f) }
        var format by mutableStateOf(Format.STORY)
        var paper by mutableStateOf(Paperstock.WHITE)
        var n by mutableStateOf(3)
        rule.show { CollageScreen(drawCollage(all.take(n), format, paper, 720), n, format, paper, false, { format = it }, { paper = it }, {}, {}, {}, {}) }
        shot("53_collage")
        rule.onNodeWithText("Beitrag", substring = true).performClick()
        rule.onNodeWithText("Schwarz").performClick()
        n = 4
        shot("54_collage_vier")
        assertEquals(Format.POST to Paperstock.BLACK, format to paper)
        val b = drawCollage(all.take(2), Format.STORY, Paperstock.NONE, 360)
        assertEquals(360 to 640, b.width to b.height)
    }

    @Test
    fun feedPlanen() {
        val all = Templates.builtIn(rule.activity).take(8).map { runBlocking { Templates.photo(rule.activity, it)!! } } + photo
        var order by mutableStateOf(all.indices.toList())
        var look by mutableStateOf<Look?>(null)
        var even by mutableStateOf(false)
        var saved = 0
        rule.show {
            FeedScreen(order.map { all[it] }, app.blickwinkel.composer.Feed.looks(listOf(app.blickwinkel.composer.Mood.PEOPLE, app.blickwinkel.composer.Mood.CITY)), look, even, null, { look = it }, { even = it }, {
                order = app.blickwinkel.composer.Feed.mix(order.map { app.blickwinkel.composer.Feed.tone(PhotoStore.rgb(all[it])) }).map { order[it] }
            }, { a, b -> order = order.toMutableList().also { it[a] = order[b]; it[b] = order[a] } }, { saved++ }, {}, {})
        }
        shot("70_feed")
        rule.onNodeWithContentDescription("Foto auf Platz 1").performClick()
        rule.onNodeWithText("Mit welchem Foto soll es tauschen?").assertExists()
        rule.onNodeWithContentDescription("Foto auf Platz 3").performClick()
        assertEquals(listOf(2, 1, 0), order.take(3))
        rule.onNodeWithText("Mischen").performClick()
        rule.waitForIdle()
        assertEquals(all.indices.toSet(), order.toSet())
        rule.onNodeWithText("Auto").performClick()
        rule.onNodeWithText("Gleich hell").performClick()
        assertEquals(Look.AUTO to true, look to even)
        shot("71_feed_gemischt")
        rule.onNodeWithText("Alle speichern").performClick()
        assertEquals(1, saved)
        // Ein Look für alle lässt Zuschnitt und eigene Regler stehen
        val e = Edit(look = Look.KINO, format = Format.POST, tune = Tune().with(Knob.GRAIN, 0.3f)).inSeries(Look.KLAR to 0.8f, -0.2f)
        assertEquals(Edit(look = Look.KLAR, amount = 0.8f, format = Format.POST, tune = Tune().with(Knob.GRAIN, 0.3f).with(Knob.EXPOSURE, -0.2f)), e)
        assertEquals(Edit(look = Look.KINO), Edit(look = Look.KINO).inSeries(null, 0f))
    }

    @Test
    fun feedVonAnfangBisEnde() {
        val c = rule.activity
        // Drei Fotos in verschiedenen Größen, damit man sie beim Speichern wiedererkennt
        val raw = Templates.builtIn(c).take(3).mapIndexed { i, t -> runBlocking { Templates.photo(c, t)!! }.let { Bitmap.createScaledBitmap(it, 300 + 30 * i, 400, true) } }
        val shots = raw.indices.map { Shot(android.net.Uri.parse("content://feed/$it"), 0L, false) }
        val before = shots.map { Library.edit(c, it.uri) }
        val saved = mutableListOf<Bitmap>()
        var said = ""
        rule.show { FeedRoute(shots, SeriesTools({ _, uri, _ -> Darkroom(raw[uri.lastPathSegment!!.toInt()], null, PhotoStore.Info("", java.util.Date(0))) }, { _, b -> saved += b; android.net.Uri.parse("content://saved/${saved.size}") }, { _, text -> said = text })) {} }
        fun ready() = rule.await(30_000) { rule.onAllNodesWithText("Alle speichern").fetchSemanticsNodes().isNotEmpty() }
        ready()
        assertEquals(3, rule.onAllNodesWithContentDescription("Foto auf Platz", substring = true).fetchSemanticsNodes().size)
        rule.onNodeWithText("Auto").performClick()
        rule.onNodeWithText("Gleich hell").performClick()
        ready()
        rule.onNodeWithContentDescription("Foto auf Platz 1").performClick()
        rule.onNodeWithContentDescription("Foto auf Platz 2").performClick()
        shot("72_feed_drei")
        rule.onNodeWithText("Alle speichern").performClick()
        until { said.isNotEmpty() }
        assertEquals("3 Fotos in der Galerie gespeichert", said)
        assertEquals("das letzte zuerst, wie man posten muss", listOf(360, 300, 330), saved.map { it.width })
        assertEquals("die Bearbeitung in der Bibliothek bleibt", before, shots.map { Library.edit(c, it.uri) })
    }

    @Test
    fun doppelbelichtung() {
        val w = 90
        val h = 120
        // Eine Figur in der Mitte: Kopf und Schultern
        val body = FloatArray(w * h) { i -> val x = i % w - 45f; val y = i / w - 45f; if (x * x + y * y < 260 || (y > 12 && kotlin.math.abs(x) < 26)) 1f else 0f }
        val layers = Layers(w, h, FloatArray(w * h) { 0.5f }, 0f..1f, true, body)
        val saved = mutableListOf<Bitmap>()
        var said = ""
        var left = 0
        val uri = android.net.Uri.parse("content://double/1")
        fun room() = Darkroom(photo, null, PhotoStore.Info("", java.util.Date(0)))
        val gallery = FakeGallery()
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(android.provider.MediaStore.AUTHORITY, gallery.apply { attachInfo(rule.activity, android.content.pm.ProviderInfo().apply { authority = android.provider.MediaStore.AUTHORITY }) })
        fun keep(c: android.content.Context, b: Bitmap): android.net.Uri {
            saved += b
            gallery.items += FakeGallery.Item(saved.size.toLong(), File(c.cacheDir, "d${saved.size}.jpg"), "Pictures/Blickwinkel/", 0)
            return android.net.Uri.parse("content://media/external/images/media/${saved.size}")
        }
        var none by mutableStateOf(false)
        rule.show {
            if (!none) DoubleRoute(uri, Edit(), { layers }, { _, _, _ -> room() }, { _, _ -> photo }, ::keep, { _, t -> said = t }, first = uri) { left++ }
            else DoubleRoute(uri, Edit(), { Layers(w, h, body, 0f..1f, true, FloatArray(w * h)) }, { _, _, _ -> room() }, { _, _ -> photo }, ::keep, { _, t -> said = t }) { left++ }
        }
        rule.await(30_000) { rule.onAllNodesWithText("Mit einem Finger", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("73_doppelbelichtung")
        // Der Knopf ist während des Speicherns gesperrt
        fun save() {
            until { rule.onAllNodes(hasText("Speichern") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Speichern").performClick()
        }
        rule.onNodeWithText("Schwarz").performClick()
        rule.onNodeWithContentDescription("Stärke").performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        save()
        until { said.isNotEmpty() }
        assertEquals("In der Galerie gespeichert", said)
        assertEquals("volle Größe", photo.width to photo.height, saved.single().width to saved.single().height)
        assertTrue("schwarzer Grund", Color.red(saved.single().getPixel(3, 3)) < 25)
        // Noch einmal auf Speichern getippt: kein zweites Bild, erst nach einer Änderung wieder
        said = ""
        save()
        until { said.isNotEmpty() }
        assertEquals("Ist schon in deiner Galerie", said)
        assertEquals(1, saved.size)
        rule.onNodeWithText("Weiß").performClick()
        save()
        until { saved.size == 2 && "gespeichert" in said }
        // Kein klares Motiv: sagen und zurück, statt eine leere Seite zu zeigen
        said = ""
        none = true
        until { left == 1 }
        assertTrue(said, "kein Motiv" in said)
    }

    @Test
    fun leuteAntippen() {
        // Zwei kleine hinten; einer wird angetippt, dann alle zusammen
        val back = listOf(Frame(0.70f, 0.55f, 0.06f, 0.12f), Frame(0.20f, 0.52f, 0.05f, 0.10f))
        val asked = mutableListOf<List<app.blickwinkel.composer.Stroke>>()
        rule.show { ResultScreen(photo, photo, emptyMap(), emptyList(), Edit(), false, false, null, {}, ResultActions(wiping = Wiping(photo, false, 0, { asked += it }, people = back))) }
        rule.onNodeWithText("Putzen").performClick()
        shot("57_putzen_leute")
        rule.onNodeWithContentDescription("Wegmalen").performTouchInput { down(percentOffset(0.73f, 0.60f)); up() }
        rule.onNodeWithText("Alle 2 weg").performClick()
        rule.runOnIdle { }
        assertEquals(listOf(1, 2), asked.map { it.size })
        val s = asked[0].single()
        assertEquals(0.73f, s.points.first().first, 0.001f)
        assertTrue(s.points.first().second < 0.60f && s.points.last().second > 0.62f)
        // Daneben getippt ist ein normaler Tupfer
        rule.onNodeWithContentDescription("Wegmalen").performTouchInput { down(percentOffset(0.45f, 0.30f)); up() }
        rule.runOnIdle { }
        assertEquals(0.45f, asked[2].single().points.first().first, 0.01f)
    }

    @Test
    fun ausfluege() {
        val looks = runBlocking { listOf(Look.AUTO, Look.GOLD, Look.KINO, Look.NOIR, Look.DIA, Look.NACHTFILM, Look.PORTRAET).map { PhotoStore.applyLook(Bitmap.createScaledBitmap(photo, 240, 320, true), it) } }
        val day = 86_400_000L
        val trips = listOf(86 to 0L, 214 to 3L, 23 to 0L).mapIndexed { n, (count, days) ->
            Outing(List(count) { i -> Media(android.net.Uri.parse("content://t$n/$i"), "$i.jpg", "DCIM/Camera/", 1, 1_781_430_000_000L - n * 30 * day + i * (days * day + 7_200_000L) / count, false) })
        }
        fun thumb(m: Media) = looks[m.uri.lastPathSegment!!.toInt() % looks.size]
        var access by mutableStateOf(Gallery.Access.NONE)
        var list by mutableStateOf<List<Outing>?>(null)
        var open by mutableStateOf<Outing?>(null)
        var progress by mutableStateOf(0.42f)
        var picks by mutableStateOf<OutingPicks?>(null)
        var busy by mutableStateOf<String?>(null)
        val done = mutableListOf<String>()
        val year = Outing(List(1903) { i -> Media(android.net.Uri.parse("content://jahr/$i"), "$i.jpg", "DCIM/Camera/", 1, 1_767_300_000_000L + i * 16_000_000L, false) }, 2026)
        rule.show {
            val o = open
            if (o == null) OutingsScreen(access, list, androidx.compose.foundation.lazy.rememberLazyListState(), ::thumb, { open = it }, { done += "erlauben" }, {}, {})
            else OutingScreen("Samstag, 14. Juni", o.photos.size, progress, picks, busy, ::thumb, { picks!!.toggle(it) }, { done += it.name }, {})
        }
        rule.onNodeWithText("Galerie erlauben").performClick()
        access = Gallery.Access.ALL
        list = emptyList()
        rule.onNodeWithText("Noch kein Ausflug").assertExists()
        list = trips
        shot("78_ausfluege")
        list = listOf(year) + trips
        rule.onNodeWithText("1.903 Fotos").assertExists()
        shot("78_ausfluege_jahr")
        rule.onNodeWithText("86 Fotos").performClick()
        rule.onNodeWithText("Ich suche die besten aus 86 Fotos, 42 %").assertExists()
        picks = OutingPicks(List(9) { trips[0].photos[it * 9] to app.blickwinkel.composer.Highlight(it * 9, 0.9f - it * 0.02f, listOf(it * 9)) }, 6)
        shot("79_ausflug_auswahl")
        rule.onNodeWithText("Video").performClick()
        rule.onNodeWithText("Karussell machen").performClick()
        for (i in 0 until 5) rule.onAllNodesWithContentDescription("Foto")[0].performClick()
        rule.onNodeWithText("Karussell machen").assertIsNotEnabled()
        rule.onNodeWithText("Tippe mindestens zwei Fotos an.").assertExists()
        busy = "Holt 3 von 6"
        rule.onNodeWithText("Holt 3 von 6").assertIsNotEnabled()
        assertEquals(listOf("erlauben", "FILM", "POST"), done)
    }

    @Test
    fun auftraege() {
        val looks = runBlocking { listOf(Look.GOLD, Look.KINO).map { PhotoStore.applyLook(Bitmap.createScaledBitmap(photo, 240, 320, true), it) } }
        val all = listOf("vogel", "laterne", "symmetrie").map { app.blickwinkel.composer.Mission.byId(it)!! }
        val found = android.net.Uri.parse("content://x/1")
        var ticks by mutableStateOf(emptyMap<String, Tick>())
        var looking by mutableStateOf(true)
        val done = mutableListOf<String>()
        rule.show {
            MissionsScreen(
                MissionWeek(1, all, ticks, 7 + ticks.size), looking, { looks[it.lastPathSegment!!.toInt()] },
                { m -> ticks = if (m.id in ticks) ticks - m.id else ticks + (m.id to Tick(null)) }, { done += "auf $it" }, { done += "Kamera" }, {},
            )
        }
        rule.onNodeWithText("0 von 3 diese Woche").assertExists()
        shot("96_auftraege_suche")
        ticks = mapOf("laterne" to Tick(found))
        looking = false
        rule.onAllNodesWithText("Selbst abhaken")[1].performClick()
        rule.onNodeWithText("2 von 3 diese Woche").assertExists()
        shot("97_auftraege")
        rule.onNodeWithContentDescription("Dein Foto").performClick()
        rule.onNodeWithText("Rückgängig").performClick()
        assertEquals(setOf("laterne"), ticks.keys)
        rule.onNodeWithText("Stimmt nicht").performClick()
        assertTrue(ticks.isEmpty())
        ticks = mapOf("vogel" to Tick(android.net.Uri.parse("content://x/0")), "laterne" to Tick(found), "symmetrie" to Tick(null))
        rule.onNodeWithText("Neue Aufträge gibt es am Montag.").assertExists()
        shot("98_auftraege_fertig")
        rule.onNodeWithText("Zur Kamera").performClick()
        assertEquals(listOf("auf $found", "Kamera"), done)
    }

    @Test
    fun schaetze() {
        val found = listOf(Look.GOLD, Look.KINO, Look.AUTO, Look.DIA).mapIndexed { i, l ->
            Treasure(android.net.Uri.parse("content://x/$i"), 1_700_000_000_000L + i * 86_400_000L * 40, 0.8f - i * 0.02f, listOf("Laterne", "Weite Landschaft", "Starkes Detail", "Boot")[i], Edit(look = l, format = Format.CLASSIC, cropX = -0.5f + i * 0.3f, cropY = 0.3f, cropZoom = 1.8f + i * 0.3f))
        }
        val views = found.associateWith { t -> runBlocking { Darkroom(photo, null, PhotoStore.Info("", java.util.Date())).let { r -> r.whole(t.edit).let { (w, c) -> TreasureView(r.render(t.edit, border = false), w, c) } } } }
        var ui by mutableStateOf(TreasuresUi(Gallery.Access.NONE, null, 0, 0, false))
        val done = mutableListOf<String>()
        val actions = TreasuresActions({ done += "auf ${it.title}" }, { done += "weg ${it.title}" }, { done += "suche $it" }, { done += "rest" }, { done += it.title }, { done += it.title }, { done += "sichten" }, { done += "erlauben" })
        rule.show { TreasuresScreen(ui, actions) { views[it] } }
        rule.onNodeWithText("Galerie erlauben").performClick()
        ui = TreasuresUi(Gallery.Access.ALL, emptyList(), 0, 4210, false)
        shot("58_schaetze_leer")
        rule.onNodeWithText("Suchen").performClick()
        ui = TreasuresUi(Gallery.Access.ALL, found, 37, 4210, true)
        shot("59_schaetze")
        rule.onNodeWithText("Anhalten").performClick()
        rule.onNodeWithText("Laterne").performClick()
        rule.onNodeWithText("Weite Landschaft").performTouchInput { longClick() }
        rule.onNodeWithText("Nicht mehr zeigen").performClick()
        rule.runOnIdle { }
        assertEquals(listOf("erlauben", "suche true", "suche false", "auf Laterne", "weg Weite Landschaft"), done)
        ui = TreasuresUi(Gallery.Access.ALL, found, 12, 12, true, 3)
        rule.onNodeWithText("Alle angesehen. In den besten suche ich noch genau, lass die App offen.").assertExists()
        ui = TreasuresUi(Gallery.Access.ALL, emptyList(), 12, 12, false)
        rule.onNodeWithText("Kein Schatz dabei").assertExists()
        rule.onNodeWithText("Weiter suchen").assertDoesNotExist()
        // Das Beste ist gefunden, und daraus sind Reihen geworden
        done.clear()
        val shelves = listOf("Deine Auswahl" to found, "Bei Nacht" to found.reversed(), "12. bis 15. Juli 2024" to found.drop(1)).map { (t, f) -> Shelf(t, t, f, Shelf.Kind.THEME) }
        ui = TreasuresUi(Gallery.Access.ALL, found, 5500, 5500, false, 1240, enough = true, shelves = shelves, today = found[1], undecided = 4, learned = true)
        shot("59b_schaetze_reihen")
        rule.onNodeWithText("Nach deinem Geschmack sortiert, gelernt beim Durchsehen").assertExists()
        rule.onNodeWithText("Auch in den 1240 schwächeren suchen").performClick()
        rule.onNodeWithText("Bei Nacht").performClick()
        rule.onNodeWithText("Durchsehen").performClick()
        rule.onNodeWithText("Nach Farbe").performClick()
        rule.onNodeWithText("Fund des Tages").performClick()
        assertEquals(listOf("rest", "Bei Nacht", "sichten", "Nach Farbe", "auf Weite Landschaft"), done)
    }

    @Test
    fun schatzreihe() {
        val found = List(7) { i -> Treasure(android.net.Uri.parse("content://x/$i"), 1_700_000_000_000L + i * 86_400_000L * 40, 0.8f - i * 0.02f, "Fund $i", Edit(look = Look.entries[i + 1], cropX = -0.8f + i * 0.25f, cropY = 0.3f, cropZoom = 1.6f + i * 0.2f)) }
        val views = found.associateWith { t -> runBlocking { Darkroom(photo, null, PhotoStore.Info("", java.util.Date())).let { r -> r.whole(t.edit).let { (w, c) -> TreasureView(r.render(t.edit, border = false), w, c) } } } }
        val shelf = Shelf("x", "Goldenes Licht", found, Shelf.Kind.THEME)
        var chosen by mutableStateOf(shelf.suggested)
        val done = mutableListOf<String>()
        var sift by mutableStateOf<List<Treasure>?>(null)
        rule.show {
            val s = sift
            if (s == null) ShelfScreen(shelf, shelf.order(chosen), null, { views[it] }, { t -> chosen = if (t in chosen) chosen - t else chosen + t }, { done += "auf ${it.title}" }, { done += it.title }, {})
            else SiftScreen(s, 2, true, { views[it] }, { t, keep -> done += "${t.title} $keep"; sift = s - t }, { done += "zurück" }, { done += "Auswahl" }, {})
        }
        shot("59c_reihe")
        rule.onNodeWithContentDescription("Fund 6, ", substring = true).performClick()
        rule.onNodeWithContentDescription("Fund 0, ", substring = true).performClick()
        rule.runOnIdle { }
        assertEquals(found.drop(1), chosen)
        rule.onNodeWithContentDescription("Fund 2, ", substring = true).performTouchInput { longClick() }
        rule.onNodeWithText("Karussell machen").performClick()
        rule.onNodeWithText("Video").performClick()
        assertEquals(listOf("auf Fund 2", "Karussell", "Video"), done)
        done.clear()
        sift = found
        shot("59d_durchsehen")
        rule.onNodeWithText("Behalten").performClick()
        rule.onNodeWithText("Weg").performClick()
        rule.onNodeWithText("Zurück").performClick()
        rule.runOnIdle { }
        assertEquals(listOf("Fund 0 true", "Fund 1 false", "zurück"), done)
        sift = emptyList()
        rule.onNodeWithText("Deine Auswahl ansehen").performClick()
        assertEquals("Auswahl", done.last())
    }

    @Test
    fun schriftDahinter() {
        // Das untere Drittel steht vorn
        val w = 300
        val h = 300 * photo.height / photo.width
        val caption = app.blickwinkel.composer.Caption(w, h, FloatArray(w * h) { if (it / w > h * 0.55f) 1f else 0f }, FloatArray(w * h), FloatArray(w * h) { 0.4f })
        assertTrue(caption.useful)
        var style by mutableStateOf(CaptionStyle("DEZEMBER", CaptionFont.BOLD, CaptionInk.WHITE, 0.5f, 0.5f, 0.9f))
        var saved = 0
        rule.show { CaptionScreen(photo, coverOf(caption), style, "Mit einem Finger schieben, mit zweien größer oder kleiner.", false, { style = it }, {}, { saved++ }, {}, {}, {}) }
        shot("57_schrift_kraeftig")
        rule.onNodeWithText("Elegant").performClick()
        rule.onNodeWithText("Gelb").performClick()
        assertEquals(CaptionFont.ELEGANT, style.font)
        assertEquals(CaptionInk.YELLOW, style.ink)
        shot("58_schrift_elegant")
        rule.onNodeWithText("Handschrift").performClick()
        shot("59_schrift_hand")
        rule.onNodeWithText("Speichern").performClick()
        assertEquals(1, saved)

        // Vorn verdeckt, hinten sichtbar
        fun drawn(y: Float) = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).also {
            drawCaption(android.graphics.Canvas(it), 200f, 200f, coverOf(caption), style.copy(text = "HHH", font = CaptionFont.BOLD, y = y), CaptionFont.BOLD.face(androidx.test.core.app.ApplicationProvider.getApplicationContext()))
        }.let { b -> (0 until 200 * 200).count { android.graphics.Color.alpha(b.getPixel(it % 200, it / 200)) > 128 } }
        assertTrue(drawn(0.25f) > 2000)
        assertEquals(0, drawn(0.85f))
    }

    @Test
    fun karussell() {
        var kind by mutableStateOf(CarouselKind.STRIP)
        var count by mutableStateOf(2)
        val strip = app.blickwinkel.composer.Carousel.strip(photo.width, photo.height, 2)
        val pages = pagesOf(photo, app.blickwinkel.composer.Carousel.cut(strip, 2))
        assertEquals(2, pages.size)
        assertEquals(pages[0].width, pages[1].width)
        assertEquals(pages[0].height, pages[1].height)
        assertEquals(0.75f, pages[0].width / pages[0].height.toFloat(), 0.01f)
        // Die zweite Seite beginnt genau dort, wo die erste aufhört
        val x = (strip.left * photo.width).toInt() + pages[0].width
        assertEquals(photo.getPixel(x, (strip.top * photo.height).toInt() + 5), pages[1].getPixel(0, 5))
        rule.show { CarouselScreen(pages, kind, count, 0.2f, false, { kind = it }, { count = it }, {}, {}, {}, {}, {}) }
        shot("60_karussell")
        rule.onNodeWithText("3 Seiten").performClick()
        assertEquals(3, count)
        rule.onNodeWithText("Näher ran").performClick()
        assertEquals(CarouselKind.CLOSER, kind)
    }

    @Test
    fun alsVideo() {
        // Ganzes Bild, Stift, Fahrt, Filter: vier Augenblicke nebeneinander
        val crop = Frame(0.5f, 0.45f, 0.36f, 0.34f)
        val cut = Bitmap.createBitmap(photo, (crop.left * photo.width).toInt(), (crop.top * photo.height).toInt(), (crop.width * photo.width).toInt(), (crop.height * photo.height).toInt())
        val maker = ReelMaker(photo, runBlocking { PhotoStore.applyLook(cut, Look.AUTO) }, crop)
        val sheet = Bitmap.createBitmap(4 * 270, 480, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheet)
        listOf(0.2f, 1.3f, 2.5f, 3.95f).forEachIndexed { i, t ->
            val page = Bitmap.createBitmap(Film.WIDTH, Film.HEIGHT, Bitmap.Config.ARGB_8888)
            maker.draw(android.graphics.Canvas(page), t)
            canvas.drawBitmap(Bitmap.createScaledBitmap(page, 270, 480, true), 270f * i, 0f, null)
        }
        // Mehrere Schätze nacheinander aufgedeckt: Das zweite Foto fängt wieder ganz von vorn an
        val both = RevealFilm(listOf(maker, ReelMaker(photo, photo, Frame.FULL)))
        assertEquals((maker.seconds + 2.65f + 0.8f) / 1.7f, both.seconds, 0.4f)
        fun page(film: Film, t: Float) = Bitmap.createBitmap(Film.WIDTH, Film.HEIGHT, Bitmap.Config.ARGB_8888).also { film.draw(android.graphics.Canvas(it), t) }
        assertTrue(page(maker, 1.7f).sameAs(page(both, 1f)))
        assertTrue(page(ReelMaker(photo, photo, Frame.FULL), 0f).sameAs(page(both, maker.seconds / 1.7f)))
        page(both, both.seconds)
        var part by mutableStateOf<Float?>(null)
        var kind by mutableStateOf(Motion.FRAME)
        val near = FloatArray(60 * 80) { i -> (i / 60) / 80f }
        val relief = ReliefFilm(photo, app.blickwinkel.composer.Layers(60, 80, near, 0.5f..0.6f))
        var saved = 0
        var strip by mutableStateOf(true)
        rule.show {
            if (strip) androidx.compose.foundation.Image(sheet.asImageBitmap(), null)
            else ReelScreen(if (kind == Motion.FRAME) maker else relief, kind, "Erst das ganze Bild, dann dein Ausschnitt.", part, { kind = it }, { saved++ }, {}, {}, {}, start = 1.4f)
        }
        shot("55_video_ablauf")
        strip = false
        shot("56_video")
        rule.onNodeWithText("Speichern").performClick()
        assertEquals(1, saved)
        rule.onNodeWithText("3D-Bewegung").performClick()
        assertEquals(Motion.DEPTH, kind)
        shot("57_video_3d")
        part = 0.4f
        rule.onNodeWithText("Speichern").assertIsNotEnabled()
        rule.onNodeWithText("Ich rechne das Video … 40 %").assertExists()
        // Farben wie im Fernsehen: Schwarz ist 16, Weiß 235, Grau hat keine Farbe
        assertEquals(16, Film.luma(0xFF000000.toInt()).toInt() and 255)
        assertEquals(235, Film.luma(-1).toInt() and 255)
        assertEquals(128, Film.blueness(4 * 90, 4 * 90, 4 * 90).toInt() and 255)
        assertEquals(240, Film.redness(4 * 255, 0, 0).toInt() and 255)
    }

    @Test
    fun imFotoSuchen() {
        val auto = Proposal(Look.AUTO, 1f, Format.CLASSIC, 0f, 0f, 1f)
        val plain = Proposal(Look.entries.last(), 1f, Format.CLASSIC, 0f, 0f, 1.2f)
        val find = Proposal(Look.entries[3], 1f, Format.CLASSIC, -0.6f, 0.3f, 2.5f, find = app.blickwinkel.composer.Suggestion(Frame(0.1f, 0.4f, 0.4f, 0.4f), 6f, Motif.ANIMAL, name = "Pferd"))
        var ready by mutableStateOf(listOf(auto to photo, plain to photo))
        var edit by mutableStateOf(Edit())
        var started = 0
        var hunt by mutableStateOf(Hunt(false) { started++ })
        rule.show { ResultScreen(photo, photo, emptyMap(), ready, edit, false, false, null, { edit = it }, ResultActions(hunt = hunt)) }
        rule.onNodeWithText("Im Foto suchen").performClick()
        assertEquals(1, started)
        hunt = Hunt(true) { started++ }
        rule.onNodeWithText("Im Foto suchen").performClick()
        assertEquals("sucht schon", 1, started)
        hunt = Hunt()
        ready = ready + (find to photo)
        rule.onNodeWithText("Im Foto suchen").assertDoesNotExist()
        shot("51_fund")
        rule.onNodeWithText("Pferd").performClick()
        assertEquals(2.5f, edit.cropZoom, 0.01f)
    }

    @Test
    fun putzen() {
        val c = rule.activity
        val uri = android.net.Uri.parse("content://media/external/images/media/77")
        var edit by mutableStateOf(Edit())
        var busy by mutableStateOf(false)
        val strokes = mutableListOf<app.blickwinkel.composer.Stroke>()
        fun clean() = PatchStore.apply(c, uri, photo, edit.spots)
        rule.show {
            ResultScreen(
                photo, photo, emptyMap(), emptyList(), edit, false, false, null, { edit = it },
                ResultActions(wiping = Wiping(clean(), busy, edit.spots.size, { strokes += it.single(); busy = true }, { PatchStore.remove(c, uri, edit.spots.last()); edit = edit.copy(spots = edit.spots.dropLast(1)) })),
            )
        }
        rule.onNodeWithText("Putzen").performClick()
        rule.onNodeWithText("Letzten Strich zurück").assertDoesNotExist()
        rule.onNodeWithContentDescription("Wegmalen").performTouchInput {
            down(percentOffset(0.70f, 0.70f))
            moveTo(percentOffset(0.72f, 0.80f))
        }
        rule.waitForIdle()
        shot("50_putzen_strich")
        rule.onNodeWithContentDescription("Wegmalen").performTouchInput { up() }
        rule.runOnIdle { }
        val s = strokes.single()
        assertEquals(0.70f, s.points.first().first, 0.01f)
        assertEquals(0.80f, s.points.last().second, 0.01f)
        assertTrue("${s.radius}", s.radius in 0.01f..0.06f)
        // Das neu gemalte Stück kommt zurück: hier einfach rot, mit durchsichtigem Rand
        val px = IntArray(100 * 100) { i -> if (i % 100 in 10..89 && i / 100 in 10..89) 0xFFFF0000.toInt() else 0 }
        val spot = PatchStore.save(c, uri, app.blickwinkel.composer.Patch(Frame(0.6f, 0.6f, 0.2f, 0.2f), app.blickwinkel.composer.RgbImage(100, 100, px)))
        busy = false
        edit = edit.copy(spots = listOf(spot))
        rule.onNodeWithText("Letzten Strich zurück").assertExists()
        assertEquals("Auch nach einem Neustart noch da", edit, Edit.decode(edit.encode()))
        fun red(b: Bitmap, x: Float, y: Float) = b.getPixel((x * b.width).toInt(), (y * b.height).toInt()).let { android.graphics.Color.red(it) > 200 && android.graphics.Color.green(it) < 60 }
        // Im fertigen Foto ist es drin, mit Unschärfe, Zuschnitt und als Vorher-Bild
        val room = Darkroom(photo, null, info) { b, spots -> PatchStore.apply(c, uri, b, spots) }
        val plain = edit.use(Look.ORIGINAL)
        runBlocking {
            assertTrue(red(room.render(plain), 0.7f, 0.7f))
            assertFalse("Rand ist durchsichtig", red(room.render(plain), 0.605f, 0.605f))
            assertTrue(red(room.before(plain), 0.7f, 0.7f))
            assertTrue(red(room.render(plain.copy(flip = true)), 0.3f, 0.7f))
            assertFalse(red(room.render(plain.copy(spots = emptyList())), 0.7f, 0.7f))
        }
        PatchStore.tidy(c, uri, listOf(spot))
        assertTrue(red(clean(), 0.7f, 0.7f))
        rule.onNodeWithText("Letzten Strich zurück").performClick()
        rule.runOnIdle { assertTrue(edit.spots.isEmpty()) }
        // Fehlt die Datei, bleibt das Foto einfach, wie es war
        assertFalse(red(PatchStore.apply(c, uri, photo, listOf(spot)), 0.7f, 0.7f))
        // Zwei Finger zoomen nur, sie malen nichts
        rule.onNodeWithContentDescription("Wegmalen").performTouchInput {
            down(0, percentOffset(0.45f, 0.5f)); down(1, percentOffset(0.55f, 0.5f))
            moveTo(0, percentOffset(0.2f, 0.5f)); moveTo(1, percentOffset(0.8f, 0.5f))
            up(0); up(1)
        }
        rule.waitForIdle()
        assertEquals(1, strokes.size)
        // Herangezoomt wird derselbe Pinsel feiner
        rule.onNodeWithContentDescription("Wegmalen").performTouchInput { down(center); up() }
        rule.waitForIdle()
        assertEquals(0.5f, strokes.last().points.first().first, 0.05f)
        assertTrue("${strokes.last().radius} ${s.radius}", strokes.last().radius < s.radius * 0.6f)
    }

    @Test
    fun filterAusBild() {
        val c = rule.activity
        val evening = Palette.of(PhotoStore.rgb(runBlocking { PhotoStore.applyLook(Bitmap.createScaledBitmap(photo, 300, 400, true), Look.ABENDROT) }))
        val night = Palette.of(PhotoStore.rgb(runBlocking { PhotoStore.applyLook(Bitmap.createScaledBitmap(photo, 300, 400, true), Look.EIS) }))
        assertEquals("Eigener 1", Library.addFilter(c, evening).name)
        assertEquals("Eigener 2", Library.addFilter(c, night).name)
        assertEquals("Dasselbe Bild gibt keinen zweiten Filter", "Eigener 1", Library.addFilter(c, evening).name)
        var own by mutableStateOf(Library.filters(c))
        assertEquals(listOf("Eigener 2", "Eigener 1"), own.map { it.name })
        val small = Bitmap.createScaledBitmap(photo, 200, 266, true)
        val looks = runBlocking { Look.entries.associateWith { PhotoStore.applyLook(small, it) } }
        val images = runBlocking { own.associateWith { PhotoStore.applyLook(small, Look.AUTO, palette = it.palette) } }
        var edit by mutableStateOf(Edit(format = Format.POST))
        val room = Darkroom(photo, null, info)
        var shown by mutableStateOf(runBlocking { room.render(edit) })
        val auto = shown
        var asked = 0
        rule.show {
            ResultScreen(shown, photo, looks, emptyList(), edit, true, false, null, { edit = it }, ResultActions(own = OwnFilters(own.map { it to images[it] }, add = { asked++ }, remove = { Library.removeFilter(c, it); own = Library.filters(c) })))
        }
        rule.onNodeWithText("Filter").performClick()
        rule.onNodeWithText("Aus Bild").performClick()
        assertEquals(1, asked)
        rule.onNodeWithText("Eigener 1").performClick()
        assertEquals(evening, edit.palette)
        assertEquals(edit, Edit.decode(edit.encode()))
        shown = runBlocking { room.render(edit) }
        assertFalse("Der eigene Filter muss zu sehen sein", shown.sameAs(auto))
        shot("48_eigene_filter")
        // Ein fertiger Filter löst den eigenen ab
        rule.onNodeWithText("Gold").performSemanticsAction(SemanticsActions.OnClick)
        assertNull(edit.palette)
        rule.onNodeWithText("Eigener 1").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Eigener 1").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Löschen").assertDoesNotExist()
        rule.onNodeWithText("Eigener 1").performSemanticsAction(SemanticsActions.OnLongClick)
        rule.onNodeWithText("Löschen").performClick()
        rule.onNodeWithText("Eigener 1").assertDoesNotExist()
        assertEquals("Das Foto behält ihn", evening, edit.palette)
        assertEquals(listOf("Eigener 2"), Library.filters(c).map { it.name })
    }

    @Test
    fun ergebnis() {
        val looks = runBlocking { Look.entries.associateWith { PhotoStore.applyLook(Bitmap.createScaledBitmap(photo, 200, 266, true), it) } }
        val room = Darkroom(photo, Tilt(3f, 2f, 0.541f, 0.721f), info)
        var edit by mutableStateOf(Edit())
        var shown by mutableStateOf(runBlocking { room.render(edit) })
        val ready = withAuto(looksFor(Mood.SKY)).mapIndexed { i, (l, a) -> Proposal(l, a, Format.POST, 0f, 0.5f, if (i == 3) 1.4f else 1f) }
            .map { it to runBlocking { PhotoStore.applyLook(PhotoStore.cut(Bitmap.createScaledBitmap(photo, 300, 400, true), Edit().with(it)), it.look, it.amount) } }
        var deleted = 0
        val extras = mutableListOf<String>()
        var versions by mutableStateOf<List<Pair<Proposal, Bitmap>>?>(null)
        var plain by mutableStateOf(runBlocking { room.before(edit) })
        rule.show { ResultScreen(shown, plain, looks, versions, edit, true, false, "Filter passt zu: Himmel", { edit = it }, ResultActions(lean = 8f, delete = { deleted++ }, caption = { extras += "Schrift" }, carousel = { extras += "Karussell" }, double = { extras += "Doppelbelichtung" }, video = { extras += "Video" })) }
        rule.onNodeWithText("Mehr daraus").performClick()
        rule.waitForIdle()
        org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.let { v ->
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
            File(System.getProperty("screenshots.dir")!!).resolve("61_mehr_daraus.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        listOf("Schrift dahinter", "Doppelbelichtung", "Karussell", "Video").forEachIndexed { i, name ->
            if (i > 0) rule.onNodeWithText("Mehr daraus").performClick()
            rule.onNodeWithText(name).performClick()
        }
        assertEquals(listOf("Schrift", "Doppelbelichtung", "Karussell", "Video"), extras)
        rule.onNodeWithContentDescription("Löschen").performClick()
        rule.onNodeWithText("Behalten").performClick()
        assertEquals("Löschen fragt erst nach", 0, deleted)
        fun next(name: String) {
            shown = runBlocking { room.render(edit) }
            plain = runBlocking { room.before(edit) }
            assertEquals("Vorher und Nachher liegen genau übereinander", shown.width to shown.height, plain.width to plain.height)
            shot(name)
        }
        // Der Strich wartet links: Das fertige Foto ist ganz zu sehen, der Griff sagt, was er tut
        shot("29_wischer")
        rule.onNodeWithText("Vorher").assertExists()
        rule.onNodeWithText("Nachher").assertDoesNotExist()
        rule.onNodeWithContentDescription("Vorher und Nachher").performTouchInput { down(center); up() }
        rule.onNodeWithText("Vorher").assertExists()
        rule.onNodeWithText("Nachher").assertExists()
        rule.onNodeWithContentDescription("Vorher und Nachher").performTouchInput { down(center); moveBy(Offset(-width * 0.3f, 0f)); moveBy(Offset(-width * 0.19f, 0f)); up() }
        rule.onNodeWithText("Nachher").assertDoesNotExist()
        rule.onNodeWithText("Ich mache dir fertige Versionen …").assertExists()
        versions = ready
        // Auto ganz vorne, die Empfehlung direkt daneben mit Markierung
        fun left(t: String) = rule.onNodeWithText(t).fetchSemanticsNode().boundsInRoot.left
        assertTrue(left("Auto") < left("Leuchtend") && left("Leuchtend") < left("Kino"))
        assertTrue(left("Tipp") > left("Auto"))
        shot("28_auto")
        rule.onNodeWithText("Auto").performClick()
        assertEquals(Look.AUTO, edit.look)
        rule.onNodeWithText("Dia, näher").performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(edit.matches(ready[3].first))
        next("30_fertig")
        assertEquals(Format.POST.ratio, shown.width.toFloat() / shown.height, 0.01f)
        edit = Edit()
        rule.onNodeWithText("Filter").performClick()
        next("5_filter")
        rule.onNodeWithText("Gold").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(Look.GOLD, edit.look)

        rule.onNodeWithText("Regler").performClick()
        rule.onNodeWithText("Schatten").performClick()
        rule.onNodeWithContentDescription("Schatten").performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        assertEquals(0.5f, edit.tune[Knob.SHADOWS], 0.02f)
        next("6_licht")
        rule.onNodeWithText("Kurve").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithContentDescription("Kurve").performTouchInput {
            down(Offset(width * 0.25f, height * 0.75f)); moveBy(Offset(0f, height * 0.08f)); moveBy(Offset(0f, height * 0.04f)); up()
        }
        assertTrue(edit.tune.curve[1] < 0.2f)
        next("7_kurve")
        rule.onNodeWithText("Kurve").performClick()

        rule.onNodeWithText("Mischer").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithContentDescription("Blau").performClick()
        rule.onNodeWithContentDescription("Sättigung").performSemanticsAction(SemanticsActions.SetProgress) { it(-0.6f) }
        assertEquals(-0.6f, edit.tune.mix.getValue(MixColor.BLUE).saturation, 0.02f)
        next("8_mischer")

        rule.onNodeWithText("Effekte").performClick()
        rule.onNodeWithText("Lichtleck").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithContentDescription("Lichtleck").performSemanticsAction(SemanticsActions.SetProgress) { it(0.7f) }
        next("9_effekte")

        rule.onNodeWithText("Zuschnitt").performClick()
        rule.onNodeWithText("Linien senkrecht").performClick()
        assertEquals(8f, edit.upright)
        next("10_aufrichten")
        rule.onNodeWithContentDescription("Aufrichten").performSemanticsAction(SemanticsActions.SetProgress) { it(-0.5f) }
        assertEquals(-7f, edit.upright!!, 0.3f)
        rule.onNodeWithText("Gerade").performClick()
        assertEquals(false, edit.straight)
        rule.onNodeWithContentDescription("Neigen").performSemanticsAction(SemanticsActions.SetProgress) { it(0.2f) }
        assertEquals(0.2f * Edit.MAX_TILT, edit.tilt, 0.05f)
        next("10_neigen")
        edit = edit.copy(tilt = 0f)
        rule.onNodeWithText("1:1").performClick()
        next("10_zuschnitt")
        assertEquals(shown.width, shown.height)
        rule.onNodeWithContentDescription("Dein Foto").performTouchInput { down(center); moveBy(Offset(0f, 80f)); moveBy(Offset(0f, 80f)); up() }
        rule.runOnIdle { assertTrue("Im Quadrat lässt sich der Ausschnitt nach oben schieben", edit.cropY < -0.05f); assertEquals(0f, edit.cropX) }

        rule.onNodeWithText("Rahmen").performClick()
        rule.onNodeWithText("Datum aufs Foto").performClick()
        rule.onNodeWithText("Papier").performClick()
        assertEquals(Border.PAPER, edit.border)
        next("11_rahmen")
        rule.onNodeWithText("Story 9:16").performSemanticsAction(SemanticsActions.OnClick)
        next("12_story")
        rule.onNodeWithText("Zuschnitt").performClick()
        next("12_story_schnitt")
        assertEquals(1080 to 1920, shown.width to shown.height)
        assertEquals(edit, Edit.decode(edit.encode()))
    }

    /** Ein echtes Foto statt der Farbflächen, damit man auf den Bildern etwas sieht. */
    private fun scene() = runBlocking { Templates.builtIn(rule.activity).firstNotNullOf { Templates.photo(rule.activity, it) } }.let { Bitmap.createScaledBitmap(it, 900, 1200, true) }

    private class Reveal(val shown: Bitmap, val before: Bitmap, val raw: Bitmap, val versions: List<Version>, val room: Darkroom, val tilt: Tilt)

    private fun reveal(raw: Bitmap = scene()): Reveal = runBlocking {
        val tilt = Tilt(2.4f, 0f, 0.541f, 0.721f)
        val room = Darkroom(raw, tilt, info)
        val small = Bitmap.createScaledBitmap(raw, 300, 300 * raw.height / raw.width, true)
        val ready = looksFor(Mood.SKY).mapIndexed { i, (l, a) -> Proposal(l, a, Format.POST, 0f, 0.3f, if (i % 2 == 0) 1f else 1.4f, Mood.SKY) }
            .map { it to PhotoStore.applyLook(PhotoStore.cut(small, Edit().with(it)), it.look, it.amount, mood = it.mood) }
        val now = Edit().lookOf(ready.first().first)
        val versions = versionsOf(now, ready, small) { e -> PhotoStore.applyLook(PhotoStore.cut(PhotoStore.level(small, tilt, e), e), e.look, e.amount, e.palette, e.mood) }
        Reveal(room.render(now), room.before(now), raw, versions, room, tilt)
    }

    @Test
    fun abzugNebenDemVorbild() {
        rule.mainClock.autoAdvance = false
        val r = reveal()
        val t = Templates.builtIn(rule.activity).first { it.near }
        val model = runBlocking { Templates.photo(rule.activity, t)!! }
        val me = runBlocking { Templates.photo(rule.activity, Templates.builtIn(rule.activity).first { it.id == "p408" })!! }
        var went = ""
        val actions = RevealActions(instagram = { went = "allein" }, both = { went = "beide $it" }, next = { went = "weiter" })
        rule.show { RevealScreen(me, me, me, null, r.versions, r.versions[2].edit, "Farben vom Vorbild", "Galaxy S25", true, true, false, actions, model, still = true) }
        shot("108_vorbild_abzug")
        rule.onNodeWithText("Instagram").performClick()
        assertEquals("allein", went)
        rule.onNodeWithText("Nächste Pose").performClick()
        assertEquals("weiter", went)
        rule.mainClock.advanceTimeBy(500)
        fun top() = rule.onNodeWithText("Vergleichen").fetchSemanticsNode().boundsInRoot.top
        val before = top()
        rule.onNodeWithText("Vergleichen").performClick()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        shot("109_nebeneinander")
        // Der Knopf bleibt unter dem Finger
        assertEquals(before, top(), 2f)
        rule.onNodeWithContentDescription("Vorbild").assertExists()
        rule.onNodeWithContentDescription("Du").assertExists()
        shot("109_nebeneinander")
        // Es geht hinaus, was zu sehen ist
        rule.onNodeWithText("Instagram").performClick()
        assertEquals("beide INSTAGRAM", went)
        rule.onNodeWithText("Beide sichern").performClick()
        assertEquals("beide SAVE", went)
        val pair = duo(model, me)
        java.io.File(System.getProperty("screenshots.dir")!!).resolve("110_paar.png").outputStream().use { pair.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(pair.width.toFloat() / pair.height in 0.8f..1.91f)
        assertTrue(duo(model, Bitmap.createBitmap(900, 900, Bitmap.Config.ARGB_8888)).let { it.width.toFloat() / it.height } < 1.91f)
    }

    @Test
    fun unschaerfeBleibtBeimWechseln() {
        fun v(l: Look) = Version(l.title, null, Edit(look = l), plain = l == Look.ORIGINAL)
        val auto = v(Look.AUTO); val original = v(Look.ORIGINAL); val cinema = v(Look.KINO)
        val b = Backdrop()
        // Im Editor eigene Stärke und Schärfe gewählt
        val mine = auto.edit.copy(blur = 0.9f, focusX = 0.3f, focusY = 0.4f)
        assertEquals(cinema.edit.soft(mine), b.pick(cinema, mine, false))
        val bare = b.pick(original, mine, false)
        assertEquals("Das Original ist ganz scharf", original.edit, bare)
        assertEquals("und danach geht es weiter wie davor", cinema.edit.soft(mine), b.pick(cinema, b.pick(original, bare, true), true))
        // Aus und wieder an
        val off = b.flip(mine)
        assertEquals(0f, off.blur)
        assertEquals(mine, b.flip(off))
        assertEquals("Aus bleibt aus", 0f, b.pick(cinema, b.pick(original, off, false), true).blur)
        // Auf dem Original eingeschaltet, dann gewechselt: Es bleibt an. „Original“ bleibt dabei als gewählt markiert, statt „Deine“ zu überschreiben
        val soft = b.flip(original.edit)
        assertTrue(original.fits(soft) && b.pick(auto, soft, true).blur > 0f)
        assertEquals(SOFT, Backdrop().flip(auto.edit).blur)
    }

    @Test
    fun abzugMitUnschaerfe() {
        rule.mainClock.autoAdvance = false
        val r = reveal()
        var edit by androidx.compose.runtime.mutableStateOf(r.versions[2].edit)
        var ready by androidx.compose.runtime.mutableStateOf(false)
        val t = Templates.builtIn(rule.activity).first { it.near }
        var model by androidx.compose.runtime.mutableStateOf<Bitmap?>(null)
        rule.show {
            RevealScreen(
                r.shown, r.before, r.raw, null, r.versions, edit, "Hintergrund weich", "Galaxy S25", true, true, false,
                RevealActions(soften = { edit = edit.copy(blur = if (edit.blur > 0f) 0f else 0.6f) }.takeIf { ready }, next = {}), model, still = true,
            )
        }
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Unschärfe").assertDoesNotExist()
        ready = true
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(800)
        rule.onNodeWithText("Unschärfe").performClick()
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(300)
        assertTrue(edit.blur > 0f)
        // Die Fassung bleibt dieselbe, nur weicher
        assertTrue(r.versions[2].fits(edit))
        shot("111_unschaerfe")
        // Mit Vorbild rückt nichts, wenn der Schalter dazukommt
        val print = runBlocking { Templates.photo(rule.activity, t) }
        ready = false
        model = print
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Unschärfe").assertDoesNotExist()
        fun left() = rule.onNodeWithText("Vergleichen").fetchSemanticsNode().boundsInRoot.left
        val before = left()
        ready = true
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(500)
        assertEquals(before, left(), 1f)
        rule.onNodeWithText("Unschärfe").assertExists()
        shot("112_unschaerfe_vorbild")
    }

    @Test
    fun abzug() {
        rule.mainClock.autoAdvance = false
        val r = reveal()
        val first = r.versions[2]
        assertEquals("Auto steht immer ganz vorn", listOf("Auto", "Original", "Leuchtend"), r.versions.take(3).map { it.title })
        assertEquals("Auto behält den Ausschnitt vom Fotografieren", null, r.versions[0].edit.format)
        var edit by mutableStateOf(first.edit)
        var shown by mutableStateOf(r.shown)
        var before by mutableStateOf(r.before)
        var developed by mutableStateOf(false)
        var saved = 0
        var deleted = 0
        rule.show {
            RevealScreen(
                shown.takeIf { developed }, before.takeIf { developed }, r.raw, r.raw, r.versions.takeIf { developed }, edit, storyOf(edit, 900, 1200, r.tilt), takenText(info, "Galaxy S25"), developed, false, false,
                RevealActions(save = { saved++ }, delete = { deleted++ }, pick = { v -> edit = v.edit; runBlocking { shown = r.room.render(v.edit); before = r.room.before(v.edit) } }), still = false,
            )
        }
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithText("Dein Foto wird entwickelt …").assertExists()
        rule.onNodeWithText("Speichern").performClick()
        assertEquals("Erst speichern, wenn das Bild fertig ist", 0, saved)
        shot("100_abzug_wartet")
        developed = true
        rule.mainClock.advanceTimeBy(300)
        shot("101_abzug_entwickelt_sich")
        rule.mainClock.advanceTimeBy(1200)
        shot("102_abzug_fertig")
        rule.onNodeWithText("Gerade gerückt · Leuchtend").assertExists()
        rule.onNodeWithText("Galaxy S25 · 21. September 2026").assertExists()
        rule.onNodeWithText("Halten zeigt das Original").assertExists()
        rule.mainClock.advanceTimeBy(5000)
        rule.onNodeWithText("Halten zeigt das Original").assertDoesNotExist()
        fun left(t: String) = rule.onNodeWithText(t).fetchSemanticsNode().boundsInRoot.left
        assertTrue(left("Auto") < left("Original") && left("Original") < left("Leuchtend"))
        // Finger drauf: das unberührte Foto. Loslassen: wieder das fertige
        rule.onNodeWithContentDescription("Dein Foto").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithContentDescription("Original").assertExists()
        rule.onNodeWithText("Gerade gerückt · Leuchtend").assertDoesNotExist()
        shot("103_abzug_original")
        rule.onNodeWithContentDescription("Original").performTouchInput { up() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(100)
        // Wischen blättert, das Original wird dabei übersprungen
        fun swipe(by: Float) {
            rule.onNodeWithContentDescription("Dein Foto").performTouchInput { down(center); moveBy(Offset(by / 3, 0f)); moveBy(Offset(by / 3, 0f)); moveBy(Offset(by / 3, 0f)); up() }
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(100)
        }
        swipe(500f)
        assertEquals(r.versions[0].edit, edit)
        swipe(500f)
        assertEquals("vor Auto kommt nichts", r.versions[0].edit, edit)
        swipe(-500f)
        assertEquals(first.edit, edit)
        rule.onNodeWithText("Kino").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("Der Filter lässt den Ausschnitt, wie er ist", Look.KINO to null, edit.look to edit.format)
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithText("Gerade gerückt · Kino").assertExists()
        shot("104_abzug_kino")
        rule.onNodeWithText("Original").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(100)
        rule.onNodeWithText("Genau so, wie es aufgenommen wurde").assertExists()
        rule.onNodeWithText("Auto").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(100)
        rule.onNodeWithText("Gerade gerückt · Farben automatisch").assertExists()
        rule.onNodeWithText("Speichern").performClick()
        assertEquals(1, saved)
        rule.onNodeWithText("Löschen").performClick()
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Behalten").performClick()
        assertEquals("Löschen fragt erst nach", 0, deleted)
    }

    private fun abzugAt(name: String, scale: Float = 1f, raw: Bitmap = scene()) {
        val r = reveal(raw)
        var saved = 0
        rule.show {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, scale)) {
                RevealScreen(r.shown, r.before, r.raw, r.before, r.versions, r.versions[2].edit, storyOf(r.versions[2].edit, raw.width, raw.height, r.tilt), takenText(info, "Galaxy S25"), true, true, false, RevealActions(save = { saved++ }))
            }
        }
        rule.waitForIdle()
        for (word in listOf("Zur Kamera", "Löschen", "Bearbeiten", "Speichern", "Instagram")) {
            val all = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            rule.onNodeWithText(word, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(all) }
            all.single().let { t -> assertTrue("$word ist abgeschnitten", t.lineCount == 1 && t.getLineEnd(0) == word.length && t.size.width >= t.multiParagraph.intrinsics.maxIntrinsicWidth - 1) }
        }
        // Das Foto bleibt die Hauptsache, und die Knöpfe liegen ganz auf dem Bildschirm
        val page = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val print = rule.onNodeWithContentDescription("Dein Foto").fetchSemanticsNode().boundsInRoot
        val button = rule.onNodeWithText("Speichern").fetchSemanticsNode().boundsInRoot
        shot(name)
        assertTrue("$button in $page", button.bottom <= page.bottom && button.top >= 0)
        assertTrue("Abzug zu klein: $print in $page", print.height > page.height * 0.42f)
        rule.onNodeWithText("Speichern").performClick()
        assertEquals(1, saved)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-xxhdpi")
    fun abzugKleinesHandy() = abzugAt("105_abzug_klein")

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-xxhdpi")
    fun abzugGrosseSchrift() = abzugAt("106_abzug_grosse_schrift", 1.3f)

    @Test
    @Config(sdk = [35], qualifiers = "w740dp-h360dp-land-xxhdpi")
    fun abzugHandyQuer() = abzugAt("107_abzug_handy_quer", 1.3f)

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1280dp-xhdpi")
    fun abzugTablet() = abzugAt("108_abzug_tablet")

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun abzugTabletQuer() = abzugAt("109_abzug_tablet_quer")

    @Test
    fun abzugQuerformat() = abzugWide()

    private fun abzugWide() {
        val wide = scene().let { Bitmap.createBitmap(it, 0, 300, 900, 600) }
        val r = reveal(wide)
        // Ohne System-Animationen liegt das Foto sofort fertig da
        rule.mainClock.autoAdvance = false
        rule.show { RevealScreen(r.shown, r.before, wide, null, r.versions, r.versions[0].edit, "Farben automatisch", null, true, false, false, RevealActions(), still = true) }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("Halten zeigt das Original").assertExists()
        shot("110_abzug_querformat")
    }

    /** Alte Fotos bleiben, wie sie sind, bis jemand den Filter wechselt. Neue bekommen das Licht gleich, auch wenn der Filter schon vorher gewählt war. */
    @Test
    fun lichtAufsGesicht() {
        val c = rule.activity
        val picture = scene()
        val file = File(c.cacheDir, "Blickwinkel_20261230_120000.jpg").also { f -> f.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(android.provider.MediaStore.AUTHORITY, FakeGallery().apply {
            attachInfo(c, android.content.pm.ProviderInfo().apply { authority = android.provider.MediaStore.AUTHORITY })
            for (i in 601L..602L) items += FakeGallery.Item(i, file, "Pictures/Blickwinkel/", 0)
        })
        fun uri(i: Int) = android.net.Uri.parse("content://media/external/images/media/$i")
        val light = app.blickwinkel.composer.FaceLight(0.3f, 0.12f)
        Library.saveEdit(c, uri(601), Edit(look = Look.FILM))
        Library.chosen(c, uri(601))
        var go = kotlinx.coroutines.CompletableDeferred(Unit)
        var at by mutableStateOf(uri(601))
        rule.show {
            androidx.compose.runtime.key(at) {
                ResultRoute(
                    at, photo, { _, f -> go.await(); looksFor(Mood.PEOPLE).map { (l, a) -> Proposal(l, a, f, 0f, 0f, 1f, Mood.PEOPLE, face = light) } },
                    { null }, { _, _, _ -> null }, { _, _ -> null }, { _, _ -> null }, { emptyList() }, null, load = { _, _, _ -> picture },
                ) { }
            }
        }
        until { Library.edit(c, uri(601)).mood != null }
        assertNull("nicht ungefragt", Library.edit(c, uri(601)).face)
        rule.onNodeWithText("Filter").performClick()
        rule.onNodeWithText("Gold").performSemanticsAction(SemanticsActions.OnClick)
        until { Library.edit(c, uri(601)).look == Look.GOLD }
        assertEquals(light, Library.edit(c, uri(601)).face)
        // Schneller als die Vorschläge: Das Licht kommt nach
        go = kotlinx.coroutines.CompletableDeferred()
        at = uri(602)
        rule.waitForIdle()
        rule.onNodeWithText("Filter").performClick()
        rule.onNodeWithText("Gold").performSemanticsAction(SemanticsActions.OnClick)
        until { Library.edit(c, uri(602)).look == Look.GOLD }
        assertNull(Library.edit(c, uri(602)).face)
        go.complete(Unit)
        until { Library.edit(c, uri(602)).face == light }
        assertEquals(Look.GOLD, Library.edit(c, uri(602)).look)
    }

    /** Vom Auslösen bis in den Editor und zurück, mit der echten Rechnung und einem nachgemachten Vorschlag. */
    @Test
    fun abzugVonAnfangBisEnde() {
        val c = rule.activity
        val picture = scene()
        val file = File(c.cacheDir, "Blickwinkel_20261228_120000.jpg").also { f -> f.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(android.provider.MediaStore.AUTHORITY, FakeGallery().apply {
            attachInfo(c, android.content.pm.ProviderInfo().apply { authority = android.provider.MediaStore.AUTHORITY })
            for (i in 501L..502L) items += FakeGallery.Item(i, file, "Pictures/Blickwinkel/", 0)
        })
        fun uri(i: Int) = android.net.Uri.parse("content://media/external/images/media/$i")
        PhotoStore.rememberTilt(c, uri(501), Tilt(3f, 0f, 0.541f, 0.721f))
        val asked = mutableListOf<Format>()
        val go = kotlinx.coroutines.CompletableDeferred<Unit>()
        var from by mutableStateOf<String?>("Zur Kamera")
        var at by mutableStateOf(uri(501))
        var left = 0
        rule.show {
            androidx.compose.runtime.key(at) {
                ResultRoute(
                    at, photo, { _, f -> asked += f; go.await(); looksFor(Mood.SKY).mapIndexed { i, (l, a) -> Proposal(l, a, f, 0f, 0f, if (i % 2 == 0) 1f else 1.4f, Mood.SKY) } },
                    { null }, { _, _, _ -> null }, { _, _ -> null }, { _, _ -> null }, { emptyList() }, from, load = { _, _, _ -> picture },
                ) { left++ }
            }
        }
        until { asked.isNotEmpty() }
        rule.onNodeWithText("Dein Foto wird entwickelt …").assertExists()
        rule.onNodeWithText("Bearbeiten").assertIsNotEnabled()
        go.complete(Unit)
        fun there(t: String) = rule.onAllNodesWithText(t).fetchSemanticsNodes().isNotEmpty()
        until { there("Gerade gerückt · Leuchtend") }
        assertEquals("nur einmal gerechnet", 1, asked.size)
        assertEquals(Look.LEUCHTEND, Library.edit(c, uri(501)).look)
        assertFalse(Library.isNew(c, uri(501)))
        rule.onNodeWithText("Kino").performSemanticsAction(SemanticsActions.OnClick)
        until { Library.edit(c, uri(501)).look == Look.KINO }
        // In den Editor, dort etwas ändern und mit „Zurück“ wieder hierher
        rule.onNodeWithText("Bearbeiten").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Regler").assertExists()
        rule.onNodeWithText("Bearbeiten").assertDoesNotExist()
        rule.onNodeWithText("Rahmen").performClick()
        rule.onNodeWithText("Papier").performClick()
        until { Library.edit(c, uri(501)).border == Border.PAPER }
        repeat(20) { Thread.sleep(50); rule.waitForIdle() }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        until { there("Deine") }
        assertEquals("noch nicht zur Kamera", 0, left)
        rule.onNodeWithText("Regler").assertDoesNotExist()
        rule.onNodeWithText("Gerade gerückt · Kino · Angepasst").assertExists()
        shot("111_abzug_eigene_fassung")
        // Auto führt zurück an den Anfang, das Selbstgemachte bleibt daneben liegen
        rule.onNodeWithText("Auto").performClick()
        until { Library.edit(c, uri(501)).look == Look.AUTO }
        assertEquals(Border.NONE, Library.edit(c, uri(501)).border)
        rule.onNodeWithText("Deine").performClick()
        until { Library.edit(c, uri(501)).border == Border.PAPER }
        rule.onNodeWithText("Bearbeiten").performClick()
        rule.onNodeWithContentDescription("Zurück").performClick()
        rule.onNodeWithText("Bearbeiten").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.runOnIdle { assertEquals(1, left) }
        // Aus der Bibliothek geöffnet geht es wie immer gleich in den Editor, und „Zurück“ ganz hinaus
        from = null
        at = uri(502)
        rule.waitForIdle()
        rule.onNodeWithText("Regler").assertExists()
        rule.onNodeWithContentDescription("Zurück").performClick()
        rule.runOnIdle { assertEquals(2, left) }
    }

    /** Fürs Geraderücken ist etwas mehr auf dem Foto, als im Sucher war. Das darf in keiner Datei landen, auch nicht bei „Original“. */
    @Test
    fun originalOhneReserve() {
        val original = Edit(look = Look.ORIGINAL, straight = false)
        val t = Tilt(3f, 8f, 0.541f, 0.721f)
        assertTrue(untouched(null, original) && untouched(t, original) && untouched(t.copy(room = 1f), original))
        assertFalse(untouched(t.copy(room = 0.9f), original))
        assertFalse(untouched(t.copy(roll = 0f, room = 0.9f), original.copy(straight = true)))
        assertFalse("schief, wird gerade gerückt", untouched(t, original.copy(straight = true)))
        assertTrue("steht schon gerade", untouched(t.copy(roll = 0f), original.copy(straight = true)))
        assertFalse(untouched(null, original.copy(look = Look.KINO)))
        assertEquals(0.9f, runBlocking { PhotoStore.level(scene(), t.copy(room = 0.9f), original) }.width / 900f, 0.01f)
    }

    @Test
    fun `Der Satz unter dem Abzug stimmt`() {
        val tilted = Tilt(3f, 10f, 0.541f, 0.721f)
        fun say(e: Edit, t: Tilt? = tilted) = storyOf(e, 900, 1200, t)
        assertEquals("Gerade gerückt · Farben automatisch", say(Edit()))
        assertEquals("Gerade gehalten: nichts zu rücken", "Farben automatisch", say(Edit(), Tilt(0.05f, 0f, 0.541f, 0.721f)))
        assertEquals("Lage unbekannt", "Farben automatisch", say(Edit(), null))
        assertEquals("Mit Absicht schräg gehalten bleibt schräg", "Farben automatisch", say(Edit(), Tilt(40f, 0f, 0.541f, 0.721f)))
        assertEquals("Gold", say(Edit(look = Look.GOLD, straight = false)))
        assertEquals("Gerade gerückt · Linien senkrecht · Gold", say(Edit(look = Look.GOLD, upright = 10f)))
        assertEquals("Zugeschnitten · Gold", say(Edit(look = Look.GOLD, format = Format.POST), null))
        assertEquals("3:4 ist schon das ganze Foto", "Gold", say(Edit(look = Look.GOLD, format = Format.CLASSIC), null))
        assertEquals("Genau so, wie es aufgenommen wurde", say(Edit(look = Look.ORIGINAL, straight = false)))
        assertNull(takenText(PhotoStore.Info("", Date())))
    }

    @Test
    fun aufrichtenNurAufWunsch() {
        val room = Darkroom(photo, Tilt(0f, 10f, 0.541f, 0.721f), info)
        val plain = Edit(look = Look.ORIGINAL)
        fun size(e: Edit) = runBlocking { room.render(e) }.width
        assertEquals("Neue Fotos verlieren keinen Rand mehr", photo.width, size(plain))
        assertTrue(size(plain.copy(upright = 10f)) < photo.width)
        // Vor 3.6 bearbeitet: Da steht nichts vom Aufrichten, und es bleibt, wie es war
        val old = Edit.decode(org.json.JSONObject(plain.encode()).apply { remove("upright") }.toString())!!
        assertEquals(null, old.upright)
        assertEquals(size(plain.copy(upright = 10f)), size(old))
        assertEquals(old, Edit.decode(old.encode()))
    }

    private val info = PhotoStore.Info("67mm   f/2.4   1/500s   ISO50", Date(1_790_000_000_000))

    @Test
    fun ersterFilterVonDerKi() {
        val c = rule.activity
        val uri = android.net.Uri.parse("content://media/external/images/media/77")
        // So kommt eine Aufnahme aus der Kamera: höchstens das Format ist schon gewählt
        Library.saveEdit(c, uri, Edit(format = Format.SQUARE, cropX = 0.3f))
        assertTrue(Library.isNew(c, uri))
        val e = Library.edit(c, uri).lookOf(Proposal(Look.WALD, 0.8f, Format.POST, 1f, 1f, 2f, Mood.GREEN))
        assertEquals("Der eigene Ausschnitt bleibt, das Erkannte kommt dazu", Edit(Look.WALD, 0.8f, format = Format.SQUARE, cropX = 0.3f, mood = Mood.GREEN), e)
        Library.saveEdit(c, uri, e)
        Library.chosen(c, uri)
        assertFalse(Library.isNew(c, uri))
        Library.saveEdit(c, uri, Edit())
        assertFalse("Wer danach selbst Auto wählt, behält Auto", Library.isNew(c, uri))
        val own = android.net.Uri.parse("content://media/external/images/media/78")
        Library.saveEdit(c, own, Edit(look = Look.NOIR))
        assertFalse(Library.isNew(c, own))
    }

    @Test
    fun zuschnitt() {
        // Rot = x, Grün = y
        val src = Bitmap.createBitmap(IntArray(300 * 400) { Color.rgb(it % 300 * 255 / 299, it / 300 * 255 / 399, 0) }, 300, 400, Bitmap.Config.ARGB_8888)
        fun cut(e: Edit) = runBlocking { PhotoStore.cut(src, e) }
        assertEquals(src, cut(Edit()))
        for (f in Format.entries) cut(Edit(format = f)).let { assertEquals(f.title, f.ratio, it.width.toFloat() / it.height, 0.01f) }
        assertEquals("ganz oben", 0, Color.green(cut(Edit(format = Format.SQUARE, cropY = -1f)).getPixel(0, 0)))
        assertEquals("ganz unten", 255, Color.green(cut(Edit(format = Format.SQUARE, cropY = 1f)).getPixel(0, 299)))
        val turned = cut(Edit(turns = 1, format = Format.STORY))
        assertEquals("quer wird 16:9", 16f / 9, turned.width.toFloat() / turned.height, 0.02f)
        // Im Uhrzeigersinn gedreht liegt die linke untere Ecke oben links
        cut(Edit(turns = 1)).getPixel(1, 1).let { assertTrue(Color.red(it) < 5 && Color.green(it) > 250) }
        cut(Edit(flip = true)).getPixel(1, 1).let { assertTrue(Color.red(it) > 250 && Color.green(it) < 5) }
        assertEquals(100, cut(Edit(cropZoom = 3f)).width)
    }

    @Test
    fun instagram() = runBlocking {
        val big = Bitmap.createScaledBitmap(photo, 2400, 3200, true)
        for (e in listOf(Edit(format = Format.POST), Edit(border = Border.WHITE), Edit(border = Border.STORY, format = Format.SQUARE))) {
            val out = Darkroom(big, null, info, insta = true).render(e)
            assertEquals("$e", 1080, out.width)
        }
        assertEquals(1350, Darkroom(big, null, info, insta = true).render(Edit(format = Format.POST)).height)
        val small = Bitmap.createScaledBitmap(photo, 600, 800, true)
        assertEquals("Kleine Fotos nicht aufblasen", 600, PhotoStore.forInstagram(small).width)
        // Serie: ein verwackeltes Bild hat weniger Schärfe
        fun file(b: Bitmap) = File.createTempFile("serie", ".jpg").apply { outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        val soft = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(big, 300, 400, true), 2400, 3200, true)
        val (sharp, closed) = PhotoStore.judge(2, null, true) { PhotoStore.half(listOf(file(big), file(soft))[it]) }
        assertTrue(sharp[0] > sharp[1])
        assertEquals(listOf(0f, 0f), closed)
        // Die Kamera legt Hochkant-Fotos quer ab, für die Gesichter müssen sie aufrecht sein
        val lying = file(Bitmap.createBitmap(small, 0, 0, 600, 800, android.graphics.Matrix().apply { postRotate(-90f) }, false))
        androidx.exifinterface.media.ExifInterface(lying.path).apply { setAttribute("Orientation", "6"); saveAttributes() }
        val up = PhotoStore.half(lying)
        val want = PhotoStore.half(file(small))
        assertEquals(300 to 400, up.width to up.height)
        fun luma(p: Int) = (p shr 16 and 255) + (p shr 8 and 255) + (p and 255)
        assertTrue(up.pixels.indices.map { kotlin.math.abs(luma(up.pixels[it]) - luma(want.pixels[it])) / 3 }.average() < 6)
    }

    @Test
    fun dunkelkammer() = runBlocking {
        val small = Bitmap.createScaledBitmap(photo, 150, 200, true)
        val room = Darkroom(small, null, info)
        val steps = listOf(
            Edit(), Edit(amount = 0.4f), Edit(look = Look.GOLD), Edit(look = Look.GOLD, tune = Tune().with(Knob.FADE, 0.5f)),
            Edit(look = Look.GOLD, format = Format.SQUARE), Edit(look = Look.ORIGINAL, format = Format.SQUARE), Edit(look = Look.ORIGINAL), Edit(),
        )
        for (e in steps) assertTrue("$e", room.render(e).sameAs(Darkroom(small, null, info).render(e)))
        assertTrue("Original bleibt unberührt", small.sameAs(Bitmap.createScaledBitmap(photo, 150, 200, true)))
    }

    @Test
    fun rahmenformen() {
        val look = runBlocking { PhotoStore.applyLook(photo, Look.FILM) }
        val wide = Bitmap.createBitmap(look, 0, look.height / 4, look.width, look.height * 9 / 16 / 4 * 3)
        val sheet = Bitmap.createBitmap(Border.entries.size * 330, 900, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(sheet).apply { drawColor(Color.rgb(90, 90, 96)) }
        Border.entries.forEachIndexed { i, b ->
            for ((row, p) in listOf(look, wide).withIndex()) {
                val out = PhotoStore.addBorder(PhotoStore.addStamp(p, info.date), b, "Galaxy S25", info.details)
                val k = minOf(310f / out.width, 430f / out.height)
                val x = i * 330 + 10f
                val y = row * 450 + 10f
                c.drawBitmap(out, null, android.graphics.RectF(x, y, x + out.width * k, y + out.height * k), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                if (b == Border.NONE) assertEquals(p.width to p.height, out.width to out.height) else assertTrue(out.width > p.width || b == Border.STORY)
            }
        }
        File(System.getProperty("screenshots.dir")!!).apply { mkdirs() }.resolve("rahmen.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun kameraWerkzeuge() {
        val log = mutableListOf<String>()
        var ui by mutableStateOf(CameraUi(GuideView(Phase.IDLE, Hint.HOLD_STILL, 1f), zoomRange = 0.6f..10f, limits = ProLimits(50f..3200f, 1e5f..5e8f, true)))
        rule.mainClock.autoAdvance = false // vor setContent, sonst verschluckt die Test-Uhr Klicks
        rule.show {
            CameraScreen(
                ui,
                CameraActions(
                    format = { ui = ui.copy(format = it) }, pro = { ui = ui.copy(pro = it) }, flipCamera = { ui = ui.copy(front = !ui.front) },
                    grid = { ui = ui.copy(grid = it) }, auto = { ui = ui.copy(auto = it) }, wish = { ui = ui.copy(wish = it) }, night = { ui = ui.copy(night = it) }, search = { log += "suche" }, settings = { log += "einstellungen" }, gold = { "In 2 Std 10 Min, ab 14:43" }, light = { log += "licht" }, tour = { log += "rundum" }, motion = { log += "bewegung" }, go = { log += it.title }, last = { log += "letztes" }, long = { log += "langzeit" }, moves = { log += "bewegungsbild" }, timer = { ui = ui.copy(timer = it) },
                ),
            ) {
                Image(photo.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        fun SemanticsNodeInteraction.tap() {
            this.performClick()
            rule.mainClock.advanceTimeBy(300)
            rule.waitForIdle()
        }
        rule.onNodeWithContentDescription("Format").tap()
        assertEquals(Format.POST, ui.format)
        ui = ui.copy(format = Format.STORY)
        // Suche und Aufräumen sind von der Kamera aus mit einem Tipp erreichbar
        rule.onNodeWithContentDescription("Ausschnitt suchen").tap()
        rule.onNodeWithText("Suchen").assertExists()
        rule.onNodeWithText("Aufräumen").tap()
        rule.onNodeWithText("Fotos").tap()
        rule.onNodeWithContentDescription("Letztes Foto").tap()
        assertEquals(listOf("suche", "Aufräumen", "Fotos", "letztes"), log)
        val tools = rule.onNodeWithContentDescription("Werkzeuge")
        tools.tap()
        rule.onNodeWithText("Nachtfoto").assertDoesNotExist() // dieses Handy gibt den Nachtmodus nicht her
        ui = ui.copy(night = false)
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Nachtfoto").tap()
        assertEquals(true, ui.night)
        rule.onNodeWithText("Bei wenig Licht").assertExists()
        shot("23_werkzeuge")
        rule.onNodeWithContentDescription("Suche").tap()
        rule.onNodeWithText("Von selbst suchen").tap()
        assertFalse(ui.auto)
        rule.onNodeWithText("Details").tap()
        assertEquals(Wish.DETAIL, ui.wish)
        shot("23b_wonach")
        rule.onNodeWithText("Fertig").tap()
        rule.onNodeWithText("Details").assertExists()
        tools.tap()
        rule.onNodeWithContentDescription("Linien").tap()
        rule.onNodeWithText("Goldene Spirale").tap()
        assertEquals(Grid.SPIRAL, ui.grid)
        rule.onNodeWithText("Fertig").tap()
        tools.tap()
        rule.onNodeWithContentDescription("Rundumblick").tap()
        rule.onNodeWithContentDescription("Rundumblick").assertDoesNotExist()
        tools.tap()
        rule.onNodeWithContentDescription("Shooting").tap()
        rule.onNodeWithContentDescription("Shooting").assertDoesNotExist()
        tools.tap()
        rule.onNodeWithText("Einstellungen").tap()
        tools.tap()
        rule.onNodeWithContentDescription("Langzeit").tap()
        tools.tap()
        rule.onNodeWithContentDescription("Bewegung").tap()
        assertEquals(listOf("rundum", "bewegung", "einstellungen", "langzeit", "bewegungsbild"), log.takeLast(5))
        tools.tap()
        rule.onNodeWithContentDescription("Timer").tap()
        rule.onNodeWithText("3 Sekunden").tap()
        assertEquals(3, ui.timer)
        shot("23_timer")
        rule.onNodeWithText("Fertig").tap()
        ui = ui.copy(count = 2)
        rule.mainClock.advanceTimeBy(300)
        shot("23_timer_laeuft")
        ui = ui.copy(count = 0, timer = 0, capturing = true, gathering = true)
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Halt still, ich sammle Licht …").assertExists()
        ui = ui.copy(capturing = false, gathering = false)
        rule.mainClock.advanceTimeBy(300)
        tools.tap()
        rule.onNodeWithText("Goldenes Licht").tap()
        assertEquals("licht", log.last())
        tools.tap()
        rule.onNodeWithContentDescription("Profi").tap()
        rule.onNodeWithText("ISO Auto").tap()
        rule.onNodeWithContentDescription("ISO").performSemanticsAction(SemanticsActions.SetProgress) { it(kotlin.math.ln(800f)) }
        assertEquals(800f, ui.pro.iso!!.toFloat(), 12f)
        rule.onNodeWithText("RAW").tap()
        assertTrue(ui.pro.raw)
        shot("21_profi")
        rule.onNodeWithText("Fertig").tap()
        rule.onNodeWithContentDescription("Selfie-Kamera").tap()
        assertTrue(ui.front)
        assertEquals("1/250", timeText(4_000_000))
    }

    @Test
    fun effekte() {
        val tunes = Knob.entries.filter { it.group == Knob.Group.EFFECT }.map { Tune().with(it, 0.8f) } + listOf(
            Tune().with(Knob.SHADOWS, 0.8f), Tune().with(Knob.HIGHLIGHTS, -0.8f), Tune().with(Knob.EXPOSURE, 0.6f), Tune().with(Knob.WARMTH, 0.7f),
            Tune().with(MixColor.GREEN, Mix(hue = -1f)), Tune().with(Knob.SHADOW_HUE, 0.6f).with(Knob.SHADOW_COLOR, 0.8f), Tune().with(Knob.CONTRAST, 0.8f), Tune().with(Knob.BLACKS, -0.8f),
        )
        val sheet = Bitmap.createBitmap(8 * 300, 800, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(sheet)
        val src = Bitmap.createScaledBitmap(photo, 900, 1200, true)
        tunes.forEachIndexed { i, t ->
            val out = runBlocking { PhotoStore.retouch(src, t) }
            assertFalse("$t", out.sameAs(src))
            val x = i % 8 * 300f
            val y = i / 8 * 400f
            c.drawBitmap(out, null, android.graphics.RectF(x, y, x + 296, y + 396), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        }
        File(System.getProperty("screenshots.dir")!!).apply { mkdirs() }.resolve("effekte.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun rahmenAnfassen() {
        var moved = Offset.Zero
        var scale = 1f
        var own: Frame? = null
        var zoom = 1f
        var ui by mutableStateOf(CameraUi(GuideView(Phase.GUIDING, Hint.LEFT, 1f, 0f, 0f, 0.5f, 1f), auto = false))
        rule.mainClock.autoAdvance = false
        rule.show {
            CameraScreen(ui, CameraActions(adjust = { x, y, s -> moved += Offset(x, y); scale *= s }, ownFrame = { own = it }, zoom = { zoom = it })) {}
        }
        rule.mainClock.advanceTimeBy(100)
        fun pinch() = rule.onRoot().performTouchInput {
            down(0, Offset(450f, 700f)); down(1, Offset(600f, 800f))
            repeat(5) { moveBy(1, Offset(40f, 40f)) }
            up(1); up(0)
        }
        rule.onRoot().performTouchInput { down(Offset(540f, 850f)); repeat(4) { moveBy(Offset(30f, 0f)) }; up() }
        assertTrue("$moved", moved.x > 0.1f && kotlin.math.abs(moved.y) < 0.01f)
        assertNull(own)
        pinch()
        assertTrue("$scale", scale > 1.2f)
        assertEquals(1f, zoom)
        ui = ui.copy(view = GuideView(Phase.IDLE, Hint.POINT, 1f))
        rule.mainClock.advanceTimeBy(100)
        pinch()
        assertTrue("$zoom", zoom > 1.05f)
        assertNull("Zoomen zieht keinen Rahmen auf", own)
    }

    @Test
    fun bibliothek() {
        val context = rule.activity
        assertTrue(Library.isOriginal("Blickwinkel_20261222_101500.jpg"))
        assertFalse(Library.isOriginal("Blickwinkel_Edit_1790000000000.jpg"))
        assertFalse(Library.isOriginal("Blickwinkel_20261222_101500.dng"))
        assertTrue("beim Aufräumen verkleinert und immer noch meins", Library.isOriginal("Blickwinkel_20261222_101500.heic"))
        assertEquals("Blickwinkel_20261222_101500.dng", Library.rawName("Blickwinkel_20261222_101500.jpg"))
        val uri = android.net.Uri.parse("content://media/picker/1")
        val e = Edit(look = Look.KINO, tune = Tune().with(Knob.GRAIN, 0.3f), format = Format.POST)
        Library.import(context, uri)
        Library.saveEdit(context, uri, e)
        assertEquals(e, Library.edit(context, uri))
        assertEquals(listOf(uri), runBlocking { Library.all(context) }.map { it.uri })
        runBlocking { Library.remove(context, listOf(Library.all(context).single())) }
        assertEquals(Edit(), Library.edit(context, uri))
        assertEquals("ohne Angabe zum Aufrichten: vor 3.6 bearbeitet", Edit(upright = null), Edit.decode("{}"))
        assertNull(Edit.decode("kaputt"))

        val looks = runBlocking { listOf(Look.AUTO, Look.GOLD, Look.KINO, Look.NOIR, Look.DIA, Look.NACHTFILM, Look.PORTRAET).map { PhotoStore.applyLook(Bitmap.createScaledBitmap(photo, 240, 320, true), it) } }
        val shots = looks.indices.map { Shot(android.net.Uri.parse("content://x/$it"), System.currentTimeMillis() - (if (it < 4) 0 else 86_400_000L), it == 2) }
        var list by mutableStateOf(shots)
        var opened: Shot? = null
        var picked by mutableStateOf<List<Shot>?>(null)
        var busy by mutableStateOf<String?>(null)
        val done = mutableListOf<Pair<Together, List<Shot>>>()
        var moves = 0
        var living = 0
        var short = 0
        rule.show { LibraryScreen(list, { looks[shots.indexOf(it)] }, picked, { picked = it }, busy, { opened = it }, {}, { done += it to picked!! }, {}, {}, {}, {}, missions = "1/3", onMoves = { moves++ }, onLiving = { living++ }, onShort = { short++ }, find = looks[1], finds = 142) }
        shot("22_bibliothek")
        fun video(way: String) { rule.onNodeWithText("Aus Videos").performClick(); rule.onNodeWithText(way).performClick() }
        rule.onNodeWithText("Aus Videos").performClick()
        shot("22b_aus_videos")
        rule.onNodeWithText("Bewegungsbild").performClick()
        assertEquals(1, moves)
        video("Lebendes Foto")
        assertEquals(1, living)
        video("Kurzfilm")
        assertEquals(1, short)
        fun photo(i: Int) = rule.onAllNodesWithContentDescription("Foto")[i]
        rule.onNodeWithText("Auswählen").performClick()
        for (t in Together.entries) rule.onNodeWithText(t.title).assertIsNotEnabled()
        // In der Reihenfolge des Antippens; noch mal tippen nimmt es wieder heraus
        listOf(3, 0, 4, 1, 4).forEach { photo(it).performClick() }
        assertEquals(listOf(shots[3], shots[0], shots[1]), picked)
        assertNull("öffnet dabei nichts", opened)
        rule.waitForIdle()
        shot("52_auswahl")
        rule.onNodeWithText("Collage").performClick()
        for (i in listOf(2, 4)) photo(i).performClick()
        rule.onNodeWithText("Collage").assertIsNotEnabled()
        rule.onNodeWithText("Eine Collage geht bis 4 Fotos.").assertExists()
        rule.onNodeWithText("Karussell").performClick()
        assertEquals(listOf(Together.COLLAGE to listOf(shots[3], shots[0], shots[1]), Together.POST to listOf(shots[3], shots[0], shots[1], shots[2], shots[4])), done)
        // Solange etwas läuft, bleibt die Auswahl, wie sie ist
        busy = "Speichert 1 von 5"
        rule.waitForIdle()
        photo(0).performClick()
        rule.onNodeWithText("Abbrechen").performClick()
        assertEquals(5, picked!!.size)
        rule.onNodeWithText("Speichert 1 von 5").assertExists()
        busy = null
        rule.waitForIdle()
        rule.onNodeWithText("Abbrechen").performClick()
        assertNull(picked)
        photo(1).performClick()
        assertEquals(shots[1], opened)
        // Langer Druck fängt gleich mit diesem Foto an
        photo(2).performTouchInput { longClick() }
        assertEquals(listOf(shots[2]), picked)
        picked = null
        rule.onNodeWithText("Gestern").assertExists()
        list = emptyList()
        shot("24_leer")
        rule.onNodeWithText("Aus der Galerie holen").assertExists()
    }

    @Test
    fun langzeit() {
        assertEquals("ganz, jedes zweite", (0 until 240 step 2).toList(), VideoClip.pick(240, 8_000))
        VideoClip.pick(1800, 60_000).let { assertEquals("13 Sekunden aus der Mitte", listOf(705, 709, 1093), listOf(it[0], it[1], it.last())) }
        assertEquals("selbst gefilmt fehlt nichts", (0 until 360 step 3).toList(), VideoClip.pick(360, 12_000))
        assertEquals((0 until 30).toList(), VideoClip.pick(30, 1_000))
        // Das Foto als Film: Die Kamera wackelt, ein heller Fleck wandert durch
        class Fake(val bad: Boolean = false) : Clip {
            override val count = 24
            var closed = false
            override fun each(side: Int, all: Boolean, step: (Float, app.blickwinkel.composer.RgbImage) -> Unit) = repeat(count) { i ->
                val b = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(b)
                val dx = 4 * kotlin.math.sin(i * 0.8f)
                if (bad) c.drawColor(if (i % 2 == 0) Color.RED else Color.BLUE)
                else c.drawBitmap(photo, null, android.graphics.RectF(-20 + dx, -20f, 320 + dx, 420f), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                c.drawCircle(14f * i + dx, 250f, 7f, android.graphics.Paint().apply { color = Color.WHITE })
                step(i.toFloat(), app.blickwinkel.composer.RgbImage(300, 400, IntArray(300 * 400).also { b.getPixels(it, 0, 300, 0, 0, 300, 400) }))
            }
            override fun close() { closed = true }
        }
        val said = mutableListOf<String>()
        val done = mutableListOf<android.net.Uri>()
        var kept: Bitmap? = null
        var clip = Fake(bad = true)
        var key by mutableStateOf(0)
        rule.setContent {
            BlickwinkelTheme {
                androidx.compose.runtime.key(key) {
                    LongRoute({ _, _ -> clip }, { _, b -> kept = b; android.net.Uri.parse("content://fertig") }, { _, t -> said += t }, if (key < 2) android.net.Uri.parse("content://film") else null, { done += it }) {}
                }
            }
        }
        until { said.isNotEmpty() }
        assertTrue("Handy stiller" in said.single())
        rule.await(5_000) { clip.closed }
        shot("83_langzeit_start")
        clip = Fake()
        key = 1
        fun ready() = rule.await(60_000) { rule.onAllNodes(hasText("Speichern und ansehen") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        ready()
        rule.onNodeWithText("Lichtspuren").performClick()
        ready()
        shot("84_langzeit")
        rule.onNodeWithText("Ohne Leute").performClick()
        ready()
        rule.onNodeWithText("Speichern und ansehen").performClick()
        rule.await(5_000) { done.isNotEmpty() }
        assertTrue("nur ein schmaler Rand fällt weg: ${kept!!.width}", kept!!.width in 270..300)
        assertEquals(1, said.size)
        rule.onNodeWithText("Anderes Video").performClick()
        rule.onNodeWithText("Video aufnehmen").assertExists()
        rule.await(5_000) { clip.closed }
    }

    @Test
    fun lichtschrift() {
        // Schwarze Nacht, eine helle Spitze malt eine 7, für die Kamera seitenverkehrt: erst nach links, dann schräg nach unten
        val clip = object : Clip {
            override val count = 48
            override val fps = 12
            override fun each(side: Int, all: Boolean, step: (Float, app.blickwinkel.composer.RgbImage) -> Unit) = repeat(count) { i ->
                val b = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(b)
                c.drawColor(Color.rgb(8, 8, 14))
                val x = if (i < 20) 240f - 8f * i else 80f + 2.5f * (i - 20)
                val y = if (i < 20) 110f + 4 * kotlin.math.sin(i * 0.5f) else 110f + 7f * (i - 20)
                c.drawCircle(x, y, 8f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 240, 200) })
                step(i.toFloat(), app.blickwinkel.composer.RgbImage(300, 400, IntArray(300 * 400).also { b.getPixels(it, 0, 300, 0, 0, 300, 400) }))
            }
            override fun close() {}
        }
        var kept: Bitmap? = null
        val done = mutableListOf<android.net.Uri>()
        rule.setContent { BlickwinkelTheme { LongRoute({ _, _ -> clip }, { _, b -> kept = b; android.net.Uri.parse("content://fertig") }, { _, _ -> }, android.net.Uri.parse("content://film"), { done += it }) {} } }
        fun ready() = rule.await(60_000) { rule.onAllNodes(hasText("Speichern und ansehen") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        ready()
        shot("84f_lichtschrift")
        // Gleich lesbar: Der Strich oben beginnt links und die 7 endet unten links davon
        fun hell(x: Int, y: Int) = kept!!.getPixel(x, y).let { Color.red(it) > 180 }
        fun save() { val n = done.size; rule.onNodeWithText("Speichern und ansehen").performClick(); rule.await(5_000) { done.size > n }; ready() }
        save()
        assertTrue("Ecke oben rechts", hell(218, 112))
        assertTrue("Ende unten links davon", hell(154, 294) && !hell(146, 294 - 40))
        rule.onNodeWithText("Spiegeln").performClick()
        save()
        assertTrue("wie gefilmt", hell(82, 112) && hell(146, 294) && !hell(218, 180))
    }

    @Test
    fun feuerwerk() {
        // Dunkler Himmel, zwei Raketen, dazwischen nichts: ausrichten geht da nicht
        var broken = true
        val clip = object : Clip {
            override val count = 40
            override val fps = 12
            override fun each(side: Int, all: Boolean, step: (Float, app.blickwinkel.composer.RgbImage) -> Unit) = repeat(count) { i ->
                val b = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(b)
                c.drawColor(Color.rgb(8, 8, 14))
                val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 4f; strokeCap = android.graphics.Paint.Cap.ROUND }
                for ((at, x, y, tint) in listOf(listOf(3, 100, 130, Color.rgb(255, 120, 60)), listOf(22, 205, 200, Color.rgb(120, 200, 255)))) if (i - at in 0..13) repeat(26) { k ->
                    val d = 6f * (i - at)
                    val u = kotlin.math.cos(k * 0.2417f)
                    val v = kotlin.math.sin(k * 0.2417f)
                    c.drawLine(x + d * u, y + d * v, x + (d + 7) * u, y + (d + 7) * v, p.apply { color = tint })
                }
                step(i.toFloat(), app.blickwinkel.composer.RgbImage(300, 400, IntArray(300 * 400).also { b.getPixels(it, 0, 300, 0, 0, 300, 400) }))
            }
            override fun span(from: Int, to: Int, side: Int, step: (app.blickwinkel.composer.RgbImage) -> Unit) = if (broken) error("kaputt") else super.span(from, to, side, step)
            override fun close() {}
        }
        val said = mutableListOf<String>()
        val done = mutableListOf<android.net.Uri>()
        var kept: Bitmap? = null
        rule.setContent { BlickwinkelTheme { LongRoute({ _, _ -> clip }, { _, b -> kept = b; android.net.Uri.parse("content://fertig") }, { _, t -> said += t }, android.net.Uri.parse("content://film"), { done += it }) {} } }
        fun ready() = rule.await(60_000) { rule.onAllNodes(hasText("Speichern und ansehen") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        // Beim ersten Mal geht es schief: Dann muss es weitergehen, nicht ewig laden
        rule.await(60_000) { rule.onAllNodesWithText("Noch mal versuchen").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Das hat nicht geklappt.").assertExists()
        rule.onNodeWithText("Anderes Video").assertExists()
        shot("84d_feuerwerk_fehler")
        assertEquals(1, said.size)
        said.clear()
        broken = false
        rule.onNodeWithText("Noch mal versuchen").performClick()
        ready()
        rule.onNodeWithText("Feuerwerk").assertExists()
        // Seidig und Ohne Leute gehen hier nicht, also stehen sie auch nicht da
        rule.onNodeWithText("Seidig").assertDoesNotExist()
        shot("84b_feuerwerk")
        rule.onNodeWithText("Mehrere Raketen").performClick()
        ready()
        shot("84c_raketen")
        rule.onNodeWithText("Speichern und ansehen").performClick()
        rule.await(5_000) { done.isNotEmpty() }
        assertEquals(emptyList<String>(), said)
        // Beide Raketen sind drauf
        fun bright(x: Int, y: Int) = (-14..14).any { d -> Color.red(kept!!.getPixel(x + d, y)) + Color.blue(kept!!.getPixel(x + d, y)) > 250 }
        assertTrue(bright(100, 105) && bright(205, 175))
    }

    @Test
    fun bewegungsbild() {
        // Das Foto als Film: Die Kamera wackelt, jemand springt quer durchs Bild
        class Fake(val still: Boolean = false, override val cut: Boolean = false) : Clip {
            override val count = 30
            var closed = false
            var big = 0
            override fun each(side: Int, all: Boolean, step: (Float, app.blickwinkel.composer.RgbImage) -> Unit) = repeat(count) { i ->
                val b = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(b)
                val dx = 3 * kotlin.math.sin(i * 0.8f)
                c.drawBitmap(photo, null, android.graphics.RectF(-20 + dx, -20f, 320 + dx, 420f), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                val x = 28 + 8.4f * i + dx
                val y = 300 - 120 * kotlin.math.sin(3.14f * i / 29)
                if (!still) android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(230, 60, 30); strokeWidth = 7f; strokeCap = android.graphics.Paint.Cap.ROUND }.let { p ->
                    c.drawCircle(x, y - 32, 9f, p)
                    c.drawRoundRect(x - 9, y - 21, x + 9, y + 14, 6f, 6f, p)
                    c.drawLine(x - 5, y + 12, x - 14, y + 38, p)
                    c.drawLine(x + 5, y + 12, x + 15, y + 34, p)
                    c.drawLine(x, y - 14, x + 20, y - 26, p)
                }
                step(i.toFloat(), app.blickwinkel.composer.RgbImage(300, 400, IntArray(300 * 400).also { b.getPixels(it, 0, 300, 0, 0, 300, 400) }))
            }
            override fun some(which: Collection<Int>, side: Int, step: (Int, app.blickwinkel.composer.RgbImage) -> Unit) = super.some(which, side) { i, b -> big++; step(i, b) }
            override fun close() { closed = true }
        }
        val said = mutableListOf<String>()
        val done = mutableListOf<android.net.Uri>()
        var kept: Bitmap? = null
        var clip = Fake(still = true)
        var key by mutableStateOf(0)
        rule.setContent {
            BlickwinkelTheme {
                androidx.compose.runtime.key(key) {
                    MotionRoute({ _, _ -> clip }, { _, b -> kept = b; android.net.Uri.parse("content://fertig") }, { _, t -> said += t }, android.net.Uri.parse("content://film"), { done += it }) {}
                }
            }
        }
        rule.await(60_000) { said.isNotEmpty() }
        assertTrue(said.single(), "nichts, das sich bewegt" in said.single())
        rule.await(5_000) { clip.closed }
        shot("85_bewegungsbild_start")
        clip = Fake(cut = true)
        key = 1
        fun ready() = rule.await(60_000) { rule.onAllNodes(hasText("Speichern und ansehen") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        ready()
        assertTrue("nur die nötigen Bilder groß: ${clip.big}", clip.big in 3..6)
        rule.onNodeWithText("13 Sekunden aus der Mitte", substring = true).assertExists()
        shot("86_bewegungsbild")
        rule.onNodeWithText("Wenige").performClick()
        ready()
        rule.onNodeWithText("3-mal im Bild.", substring = true).assertExists()
        rule.onNodeWithText("Viele").performClick()
        ready()
        shot("87_bewegungsbild_viele")
        rule.onNodeWithText("Speichern und ansehen").performClick()
        rule.await(5_000) { done.isNotEmpty() }
        assertTrue("nur ein schmaler Rand fällt weg: ${kept!!.width}", kept!!.width in 270..300)
        assertEquals(1, said.size)
        // Jede Absage sagt, was hilft
        app.blickwinkel.composer.MotionShot.Trouble.entries.forEach { assertTrue(it.text.count { c -> c == '.' } == 2) }
        rule.onNodeWithText("Anderes Video").performClick()
        rule.onNodeWithText("Video aufnehmen").assertExists()
        rule.await(5_000) { clip.closed }
    }

    /** Das Foto als Film, 15 Bilder je Sekunde: Die Kamera wackelt, in der Mitte rauscht Wasser. */
    private inner class River(val still: Boolean = false, val by: Int = 1) : Clip {
        override val count = 48
        override val fps = 15
        @Volatile var closed = false
        val big = mutableListOf<Int>()

        // Erst klein, sonst flimmern feine Linien beim Wackeln
        private val back = Bitmap.createScaledBitmap(photo, 1200, 1600, true).let { Bitmap.createScaledBitmap(it, 640, 840, true) }.let { if (by == 1) Bitmap.createScaledBitmap(it, 320, 420, true) else it }
        fun paint(i: Int): app.blickwinkel.composer.RgbImage {
            val b = Bitmap.createBitmap(300 * by, 400 * by, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(b)
            c.scale(by.toFloat(), by.toFloat())
            val dx = 3 * kotlin.math.sin(i * 0.8f)
            c.drawBitmap(back, null, android.graphics.RectF(-10 + dx, -10f, 310 + dx, 410f), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            val p = android.graphics.Paint()
            if (!still) for (x in 0 until 26) for (y in 0 until 20) {
                val k = (120 + 60 * kotlin.math.sin(x * 0.9f + i * 0.33f) * kotlin.math.cos(y * 1.1f - i * 0.21f) + 40 * kotlin.math.sin(y * 0.7f + x * 0.5f + i * 0.47f)).toInt()
                p.color = Color.rgb(k / 3, k * 3 / 4, k)
                c.drawRect(90 + 5f * x + dx, 230 + 5f * y, 95 + 5f * x + dx, 235 + 5f * y, p)
            }
            return app.blickwinkel.composer.RgbImage(b.width, b.height, IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) })
        }
        override fun each(side: Int, all: Boolean, step: (Float, app.blickwinkel.composer.RgbImage) -> Unit) = repeat(count) { i -> check(!closed); step(i.toFloat(), paint(i).let { if (by == 1) it else it.resample(Frame.FULL, 300, 400) }) }
        override fun some(which: Collection<Int>, side: Int, step: (Int, app.blickwinkel.composer.RgbImage) -> Unit) = which.sorted().forEach { i -> check(!closed); big += i; step(i, paint(i)) }
        override fun close() { closed = true }
    }

    @Test
    fun lebendesFoto() {
        val said = mutableListOf<String>()
        var clip = River(still = true)
        var key by mutableStateOf(0)
        var left = 0
        rule.setContent {
            BlickwinkelTheme { androidx.compose.runtime.key(key) { LivingRoute({ _, _ -> clip }, { _, t -> said += t }, android.net.Uri.parse("content://film")) { left++ } } }
        }
        rule.await(60_000) { said.isNotEmpty() }
        assertTrue(said.single(), "nichts, das sich bewegt" in said.single())
        rule.await(5_000) { clip.closed }
        shot("88_lebend_start")
        clip = River(by = 2)
        key = 1
        fun ready() = rule.await(90_000) { rule.onAllNodes(hasText("Weiter") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        ready()
        assertEquals("nur das eine Bild, das steht, in voller Größe", 1, clip.big.size)
        shot("89_lebend_bereich")
        rule.onNodeWithText("Zurücksetzen").assertDoesNotExist()
        val area = rule.onNodeWithContentDescription("Vorschau zum Malen")
        // Tippen zeigt nur, malen ändert
        area.performTouchInput { click(Offset(width * 0.2f, height * 0.2f)) }
        rule.waitForIdle()
        rule.onNodeWithText("Zurücksetzen").assertDoesNotExist()
        rule.onNodeWithText("Steht").performClick()
        area.performTouchInput {
            down(Offset(width * 0.6f, height * 0.5f))
            for (k in 1..12) moveTo(Offset(width * (0.6f + 0.012f * k), height * (0.5f + 0.03f * k)))
        }
        shot("90_lebend_malen")
        area.performTouchInput { up() }
        rule.await(5_000) { rule.onAllNodesWithText("Zurücksetzen").fetchSemanticsNodes().isNotEmpty() }
        ready()
        rule.mainClock.advanceTimeBy(300)
        shot("91_lebend_weniger")
        rule.onNodeWithText("Zurücksetzen").performClick()
        rule.waitForIdle()
        ready()
        rule.onNodeWithText("Zurücksetzen").assertDoesNotExist()
        rule.onNodeWithText("Weiter").performClick()
        rule.await(60_000) { rule.onAllNodes(hasText("Speichern") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Sekunden, läuft endlos", substring = true).assertExists()
        shot("92_lebend_film")
        rule.onNodeWithText("Hin und zurück").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Instagram").assertExists()
        // Zurück geht es zum Malen, das Video ist noch offen
        rule.onNodeWithContentDescription("Zurück").performClick()
        ready()
        assertFalse(clip.closed)
        // Nichts geändert: Der Film ist noch da, kein Bild wird noch einmal geholt
        val read = clip.big.size
        rule.onNodeWithText("Weiter").performClick()
        rule.await(5_000) { rule.onAllNodes(hasText("Speichern") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(read, clip.big.size)
        rule.onNodeWithContentDescription("Zurück").performClick()
        ready()
        rule.onNodeWithText("Anderes Video").performClick()
        rule.onNodeWithText("Video aufnehmen").assertExists()
        rule.await(5_000) { clip.closed }
        assertEquals(1, said.size)
        assertEquals(0, left)
        app.blickwinkel.composer.LivingShot.Trouble.entries.forEach { assertTrue(it.text.count { c -> c == '.' } == 2) }
    }

    @Test
    fun lebendesFotoAlsFilm() {
        val clip = River(by = 2)
        val s = app.blickwinkel.composer.LivingShot.of((0 until clip.count).map { clip.paint(it).resample(Frame.FULL, 300, 400) }, clip.fps).shot!!
        val a = s.suggestion
        val l = s.loop(a)
        val (w, h) = filmSize(600, 800)
        assertEquals(600 to 800, w to h)
        fun big(i: Int) = s.big(i, clip.paint(s.first + i).pixels, 600, 800, w, h)
        val base = big(s.still(a))
        val part = a.bounds(w, h)
        assertTrue("nur der bewegte Teil wird behalten: $part", part.width() < 0.7f * w && part.height() < 0.5f * h)
        val stock = Stock(part, w, h)
        for (i in l.needs) stock.put(i, big(i))
        val film = LivingFilm(Bitmap.createBitmap(base, w, h, Bitmap.Config.ARGB_8888), a, l, s.fps, stock.open(half = false))
        assertTrue("lang genug für Instagram: ${film.seconds}", film.seconds in 6f..10f)
        assertEquals("nur ganze Runden", 0, (film.seconds * film.fps).toInt() % l.round)
        val page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        fun frame(k: Int) = IntArray(w * h).also { film.draw(android.graphics.Canvas(page), k / film.fps.toFloat()); page.getPixels(it, 0, w, 0, 0, w, h) }
        // Punkte, um die herum der Bereich ganz zu Ende ist oder ganz zählt
        fun around(i: Int) = ((i / w) * a.height / h to (i % w) * a.width / w).let { (y, x) -> (-1..1).flatMap { v -> (-1..1).map { u -> a.v[(y + v).coerceIn(0, a.height - 1) * a.width + (x + u).coerceIn(0, a.width - 1)] } } }
        val fixed = base.indices.filter { around(it).all { v -> v == 0f } }
        val moving = base.indices.filter { around(it).all { v -> v == 1f } }
        assertTrue(fixed.size > base.size / 2 && moving.size > base.size / 20)
        val all = (0..l.round).map(::frame)
        for (f in all) assertTrue("draußen steht jeder Punkt genau", fixed.all { f[it] == base[it] })
        assertTrue("eine Runde später genau dasselbe Bild", all[0].contentEquals(all[l.round]))
        fun step(p: IntArray, q: IntArray) = moving.sumOf { kotlin.math.abs((p[it] ushr 8 and 255) - (q[it] ushr 8 and 255)) } / moving.size.toDouble()
        val steps = (0 until l.round).map { step(all[it], all[it + 1]) }
        val usual = steps.sorted()[steps.size / 2]
        assertTrue("es bewegt sich: $usual", usual > 3)
        assertTrue("Sprung ${steps.last()}, sonst $usual", steps.last() < 1.2 * usual)
        // Drinnen ist vom stehenden Bild nichts mehr übrig: Es sieht aus wie das große Einzelbild
        val k = (l.fade until l.round).first()
        assertTrue(step(all[k], big(l.at(k).frame)) < 3)
        assertEquals(1080 to 1920, filmSize(1080, 1920))
        assertEquals(1920 to 1080, filmSize(3840, 2160))
        assertEquals(1080 to 1440, filmSize(3000, 4000))
        assertEquals(960 to 540, filmSize(960, 540))
        assertEquals("vier Sekunden aus der Mitte", listOf(90, 91, 209, 120), VideoClip.fluent(300, 10_000).let { listOf(it[0], it[1], it.last(), it.size) })
        assertEquals("60 Bilder je Sekunde: jedes zweite", listOf(180, 182, 418), VideoClip.fluent(600, 10_000).let { listOf(it[0], it[1], it.last()) })
        assertEquals((0 until 60).toList(), VideoClip.fluent(60, 2_000))
        assertTrue(VideoClip.fluent(1, 40) == listOf(0))
    }

    private fun waysFit(scale: Float) {
        rule.show {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, scale)) {
                LibraryScreen(List(2) { Shot(android.net.Uri.parse("content://x/$it"), 0L, false) }, { null }, null, {}, null, {}, {}, {}, {}, {}, {}, {}, missions = "1/3")
            }
        }
        for (word in listOf("Ausflüge", "Aus Videos", "Aufträge")) {
            val all = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            rule.onNodeWithText(word, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(all) }
            val t = all.single()
            assertTrue("$word: ${t.size.width} breit, gebraucht ${t.multiParagraph.intrinsics.maxIntrinsicWidth}", t.size.width >= t.multiParagraph.intrinsics.maxIntrinsicWidth - 1 && t.getLineEnd(0) == word.length)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w384dp-h832dp-xxhdpi")
    fun wegeSindGanzZuLesen() {
        waysFit(1.5f)
        shot("93_wege_384")
    }

    /** Der Fund kommt auf dem Handy in voller Größe herein: Die Kachel darf davon nicht länger werden. */
    @Test
    fun kachelnBleibenFlach() {
        val big = Bitmap.createScaledBitmap(photo, 900, 1600, true)
        rule.show { LibraryScreen(List(2) { Shot(android.net.Uri.parse("content://x/$it"), 0L, false) }, { big }, null, {}, null, {}, {}, {}, {}, {}, {}, {}, missions = "1/3", find = big, finds = 214) }
        shot("93_wege_fund")
        val tile = rule.onNodeWithText("214 Funde").fetchSemanticsNode().boundsInRoot
        assertTrue("$tile", tile.height < 130 * 3)
    }

    /** Im Auswahlmodus sind die Kacheln weg; danach stehen sie wieder oben, ohne dass man ziehen muss. */
    @Test
    fun kachelnKommenNachDemAuswaehlenZurueck() {
        var picked by mutableStateOf<List<Shot>?>(null)
        rule.show { LibraryScreen(List(60) { Shot(android.net.Uri.parse("content://x/$it"), 0L, false) }, { null }, picked, { picked = it }, null, {}, {}, {}, {}, {}, {}, {}) }
        rule.onNodeWithText("Ausflüge").assertIsDisplayed()
        rule.onNodeWithText("Auswählen").performClick()
        rule.onNodeWithText("Ausflüge").assertDoesNotExist()
        rule.onNodeWithText("Abbrechen").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Ausflüge").assertIsDisplayed()
    }

    @Test
    fun wegeSindGanzZuLesenSchmal() = waysFit(1f)

    @Test
    fun goldenesLicht() {
        val berlin = City.pick(null, java.time.ZoneId.of("Europe/Berlin"))
        assertEquals("Berlin", berlin.name)
        assertEquals("New York", City.pick("New York", berlin.zone).name)
        assertEquals("Berlin", City.pick("Atlantis", java.time.ZoneId.of("Asia/Tokyo")).name)
        assertEquals(listOf("1 Min", "59 Min", "1 Std", "2 Std 5 Min"), listOf(20L, 3540L, 3600L, 7500L).map { waitText(java.time.Duration.ofSeconds(it)) })
        val day = java.time.LocalDate.of(2026, 12, 25)
        fun at(h: Int, m: Int) = day.atTime(h, m).atZone(berlin.zone).toInstant()
        val gold = nextGold(at(12, 0), berlin)!!
        assertTrue(goldText(at(12, 0), berlin).startsWith("In 2 Std"))
        assertTrue(goldText(gold.from, berlin).startsWith("Jetzt, noch 1 Std"))
        // Abends zählt schon der nächste Morgen
        assertEquals(day.plusDays(1), nextGold(at(20, 0), berlin)!!.from.atZone(berlin.zone).toLocalDate())
        var now by mutableStateOf(at(12, 34))
        var city by mutableStateOf(berlin)
        rule.setContent { BlickwinkelTheme { LightScreen(city, { city = it }, now) {} } }
        shot("80_licht")
        rule.onNodeWithText("Tiefe Sonne, lange Schatten den ganzen Tag.").assertExists()
        now = gold.from.plusSeconds(1800)
        rule.waitForIdle()
        rule.onNodeWithText("Jetzt raus", substring = true).assertExists()
        shot("81_licht_jetzt")
        now = java.time.LocalDate.of(2026, 7, 1).atTime(12, 0).atZone(berlin.zone).toInstant()
        rule.waitForIdle()
        rule.onNodeWithText("Morgen").performClick()
        rule.onNodeWithText("Abends ab", substring = true).assertExists()
        rule.onNodeWithText("Such Schatten", substring = true).assertExists()
        rule.onNodeWithText("Hamburg").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("Hamburg", city.name)
        shot("82_licht_sommer")
    }

    @Test
    fun selbsttest() {
        val all = listOf(
            Finding("Motivsuche", "Findet das Testmotiv in 1,4 Sekunden."), Finding("Kamera", "Bereit, Zoom von 0,6x bis 100x."), Finding("Gerade Fotos", "Der Lagesensor ist da."),
            Finding("Galerie", "Ich sehe nur einen Teil. Für „Schätze“ und „Aufräumen“ gib alle Fotos frei: Handy-Einstellungen, Apps, Blickwinkel.", Finding.State.HINT),
            Finding("Speicherplatz", "0,1 GB frei. 2 Fotos warten noch auf Platz. Räum etwas weg und öffne dann die Kamera.", Finding.State.BAD),
        )
        var now by mutableStateOf<List<Finding>?>(null)
        var again = 0
        rule.show { CheckScreen(now, { again++ }, {}, {}) }
        rule.onNodeWithText("Noch mal prüfen").assertDoesNotExist()
        now = all
        shot("25c_selbsttest")
        rule.onNodeWithText("Eine Sache geht nicht").assertExists()
        rule.onNodeWithText("Noch mal prüfen").performClick()
        assertEquals(1, again)
    }

    @Test
    fun einstellungen() {
        val day = java.time.LocalDate.of(2026, 12, 23)
        val utc = java.time.ZoneOffset.UTC
        fun at(y: Int, m: Int, d: Int) = java.time.LocalDate.of(y, m, d).atTime(12, 0).toInstant(utc).toEpochMilli()
        assertEquals(listOf("Heute", "Gestern", "3. Mai", "3. Mai 2024"), listOf(at(2026, 12, 23), at(2026, 12, 22), at(2026, 5, 3), at(2024, 5, 3)).map { dayText(it, day, utc) })

        val file = File(rule.activity.cacheDir, "tagebuch-test.txt").apply { delete() }
        val journal = Journal(file)
        assertNull(journal.summary())
        journal.add(Journal.SEARCH, "1840 ms, 5 Vorschläge")
        journal.add(Journal.SHOT, "Vorschlag 1, Turm, getroffen")
        journal.add(Journal.SHOT, "frei, Zoom 1,0")
        journal.add("Fehler", "Suche: ${Journal.trace(IllegalStateException("kaputt\nzweite Zeile"))}")
        assertEquals("1 Suche, im Mittel 1,8 Sekunden. 1 von 2 Fotos nach einem Vorschlag.", journal.summary())
        assertTrue(journal.report("1.3").let { "kaputt | zweite Zeile" in it && "ScreenshotTest.einstellungen:" in it })
        repeat(3000) { journal.add("Test", "x".repeat(60)) }
        assertTrue("bleibt klein", file.length() < 150_000)

        var page by mutableStateOf(0)
        var auto by mutableStateOf(true)
        var onward by mutableStateOf(false)
        rule.show {
            when (page) {
                0 -> SettingsScreen(auto, { auto = it }, Grid.GOLDEN, {}, onward, { onward = it }, "1.3", "12 Suchen, im Mittel 1,8 Sekunden. 5 von 7 Fotos nach einem Vorschlag.", app.blickwinkel.composer.Reach.LEARN, {}, app.blickwinkel.composer.Habit.of(List(12) { "0.10;0.400" }.joinToString(" ")), {}, false, {}, {}, { page = 1 }, {}, { page = 2 }, {}, flair = app.blickwinkel.composer.Flair.of("GOLDEN;KINO;0.7;a\n".repeat(5) + "FOOD;SW;0.7;b\n".repeat(5)))
                1 -> IntroScreen("Verstanden") { page = 0 }
                else -> TextScreen("Lizenzen", rule.activity.assets.open("lizenzen.txt").bufferedReader().readText().take(3000)) { page = 0 }
            }
        }
        shot("25_einstellungen")
        rule.onNodeWithText("Einlesen").performScrollTo()
        shot("25b_sichern")
        rule.onNodeWithText("Von selbst suchen").performScrollTo().performClick()
        assertFalse(auto)
        rule.onNodeWithText("So geht’s").performScrollTo().performClick()
        shot("26_erklaerung")
        rule.onNodeWithText("Verstanden").performClick()
        rule.onNodeWithText("Lizenzen").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithContentDescription("Zurück").performClick()
        assertEquals(0, page)
    }

    @Test
    fun geradestellen() {
        // Farbe verrät die Herkunft: Rot = x, Grün = y
        val src = Bitmap.createBitmap(IntArray(300 * 400) { Color.rgb(it % 300 * 255 / 299, it / 300 * 255 / 399, 0) }, 300, 400, Bitmap.Config.ARGB_8888)
        val tilt = Tilt(4f, 8f, 0.541f, 0.721f)
        val l = Leveling.of(tilt)!!
        val out = runBlocking { PhotoStore.straighten(src, tilt) }
        assertEquals(300 * l.scale, out.width.toFloat(), 1f)
        val at = listOf(1 to 1, out.width - 2 to 1, out.width - 2 to out.height - 2, 1 to out.height - 2)
        at.forEachIndexed { i, (x, y) ->
            val c = out.getPixel(x, y)
            assertEquals(l.corners[2 * i], Color.red(c) / 255f, 0.02f)
            assertEquals(l.corners[2 * i + 1], Color.green(c) / 255f, 0.02f)
        }
        assertEquals(src, runBlocking { PhotoStore.straighten(src, null) })
    }

    @Test
    fun ausloeser() {
        var shots = 0
        rule.mainClock.autoAdvance = false
        rule.show {
            CameraScreen(CameraUi(GuideView(Phase.READY, Hint.READY, 2f), capturing = true, frozen = photo.asImageBitmap()), CameraActions(shoot = { shots++ })) {}
        }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Foto ist im Kasten …").assertExists()
        rule.onNodeWithContentDescription("Auslöser").performClick()
        assertEquals(0, shots)
        shot("7_ausgeloest")
    }

    @Test
    fun bedienung() {
        var own: Frame? = null
        var focus: Pair<Float, Float>? = null
        var shots = 0
        rule.mainClock.autoAdvance = false
        rule.show {
            CameraScreen(
                CameraUi(GuideView(Phase.IDLE, Hint.POINT, 1f), auto = false),
                CameraActions(shoot = { shots++ }, ownFrame = { own = it }, focus = { x, y -> focus = x to y }),
            ) {}
        }
        rule.mainClock.advanceTimeBy(100)
        rule.onNodeWithContentDescription("Auslöser").performClick()
        assertEquals(1, shots)
        rule.onRoot().performTouchInput {
            down(Offset(300f, 500f)); moveTo(Offset(450f, 700f)); moveTo(Offset(600f, 900f)); up()
        }
        assertNotNull("Rahmen ziehen", own)
        assertNull("Ziehen ist kein Fokus-Tippen", focus)
        rule.onRoot().performTouchInput { down(Offset(500f, 600f)); up() }
        assertNotNull("Tippen stellt scharf", focus)
    }

    @Test
    fun rahmenZiehen() {
        assertNull(drawnFrame(Offset(10f, 10f), Offset(20f, 20f), 300f, 400f))
        val f = drawnFrame(Offset(200f, 300f), Offset(100f, 200f), 300f, 400f)!! // nach links oben gezogen
        assertEquals(1 / 3f, f.width, 0.01f)
        assertEquals(1 / 3f, f.left, 0.01f)
        assertEquals("Galaxy S25", PhotoStore.deviceName("SM-S931B"))
    }

    /** Eine einfache Tiefenkarte: unten nah, oben fern, das Laub oben rechts ganz vorn. */
    private fun depthOfPhoto() = Layers(60, 80, FloatArray(60 * 80) { i -> if (i / 60 < 13 && i % 60 > 26) 1f else maxOf(0f, (i / 60 - 30) / 50f) }, 0.4f..0.55f, true)

    @Test
    fun tiefe() {
        val room = Darkroom(photo, null, info, layers = depthOfPhoto())
        var edit by mutableStateOf(Edit(look = Look.ORIGINAL, blur = 0.7f))
        var shown by mutableStateOf(runBlocking { room.render(edit) })
        assertFalse(shown.sameAs(photo))
        assertTrue("Vorher zeigt das Foto ohne Unschärfe", runBlocking { room.before(edit) }.sameAs(photo))
        assertTrue(runBlocking { room.render(edit.copy(blur = 0f)) }.sameAs(photo))
        var tapped: Pair<Float, Float>? = null
        rule.show { ResultScreen(shown, photo, emptyMap(), emptyList(), edit, false, false, null, { edit = it }, ResultActions(focus = { x, y -> tapped = x to y })) }
        rule.onNodeWithText("Effekte").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("Schärfe setzen").performTouchInput { click(Offset(width * 0.25f, height * 0.75f)) }
        assertEquals(0.25f, tapped!!.first, 0.02f)
        assertEquals(0.75f, tapped!!.second, 0.02f)
        shot("29_tiefe")
    }

    @Test
    fun wetterUndMotivInFarbe() {
        val flat = depthOfPhoto()
        // Das Motiv ist der untere mittlere Teil
        val l = Layers(flat.w, flat.h, flat.near, flat.focus, true, FloatArray(60 * 80) { i -> if (i / 60 in 48..64 && i % 60 in 10..50) 1f else 0f })
        val room = Darkroom(photo, null, info, layers = l)
        var edit by mutableStateOf(Edit(look = Look.ORIGINAL))
        var shown by mutableStateOf(photo)
        rule.show { ResultScreen(shown, photo, emptyMap(), emptyList(), edit, false, false, null, { edit = it }, ResultActions(focus = { _, _ -> }, splash = true)) }
        rule.onNodeWithText("Effekte").performClick()
        for ((name, air) in listOf("Nebel" to app.blickwinkel.composer.Air.FOG, "Schnee" to app.blickwinkel.composer.Air.SNOW, "Sonnenstrahlen" to app.blickwinkel.composer.Air.RAYS)) {
            rule.onNodeWithText(name).performScrollTo().performClick()
            assertEquals(air, edit.air)
            assertEquals(0.6f, edit.airAmount, 0.01f)
            shown = runBlocking { room.render(edit) }
            assertFalse(name, shown.sameAs(photo))
            assertTrue("Vorher bleibt ohne Wetter", runBlocking { room.before(edit) }.sameAs(photo))
            if (air != app.blickwinkel.composer.Air.RAYS) shot("62_${name.lowercase()}")
        }
        rule.onNodeWithText("Nur Motiv farbig").performScrollTo().performClick()
        assertEquals(1f, edit.splash, 0f)
        edit = edit.weather(app.blickwinkel.composer.Air.FOG, 0f)
        assertNull(edit.air)
        shown = runBlocking { room.render(edit) }
        val p = shown.getPixel(photo.width / 2, 5)
        assertTrue("oben grau", Color.red(p) == Color.green(p) && Color.green(p) == Color.blue(p))
        assertEquals("Motiv unverändert", photo.getPixel(photo.width / 2, photo.height * 7 / 10), shown.getPixel(photo.width / 2, photo.height * 7 / 10))
        shot("63_motiv_farbig")
        assertEquals(edit, Edit.decode(edit.encode()))
        val foggy = Edit(air = app.blickwinkel.composer.Air.SNOW, airAmount = 0.4f, splash = 0.5f)
        assertEquals(foggy, Edit.decode(foggy.encode()))
        // Das Erkannte bleibt gespeichert, zählt aber nur bei „Auto“ als Änderung. Sonst läge dasselbe Foto zweimal in der Galerie
        val seen = foggy.copy(mood = app.blickwinkel.composer.Mood.GOLDEN)
        assertEquals(seen, Edit.decode(seen.encode()))
        assertTrue(!seen.same(foggy) && seen.use(Look.FILM).same(foggy.use(Look.FILM)))
        // Gleiches Ergebnis, egal was vorher eingestellt war
        for (e in listOf(foggy, foggy.copy(turns = 1), foggy.copy(turns = 1, look = Look.FILM), foggy.copy(cropZoom = 1.5f), foggy.copy(air = null), foggy))
            assertTrue("$e", runBlocking { room.render(e).sameAs(Darkroom(photo, null, info, layers = l).render(e)) })
    }

    @Test
    fun `antippen trifft auch im gedrehten und beschnittenen Foto dieselbe Stelle`() = runBlocking {
        val w = 300
        val h = 400
        val plain = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        for (y in 176 until 184) for (x in 116 until 124) plain.setPixel(x, y, Color.WHITE)
        for (e in listOf(Edit(), Edit(tilt = 6f), Edit(tilt = -4f, turns = 1, flip = true, cropZoom = 1.3f), Edit(upright = 9f), Edit(turns = 1), Edit(turns = 3, flip = true), Edit(format = Format.POST, cropZoom = 1.4f, cropX = -0.5f, cropY = 0.2f), Edit(turns = 1, flip = true, cropZoom = 1.3f, cropX = 0.3f))) {
            val b = PhotoStore.cut(PhotoStore.level(plain, null, e), e)
            val hits = (0 until b.width * b.height).filter { Color.red(b.getPixel(it % b.width, it / b.width)) > 128 }
            assertTrue("$e", hits.isNotEmpty())
            val (u, v) = e.original((hits.map { it % b.width }.average().toFloat() + 0.5f) / b.width, (hits.map { it / b.width }.average().toFloat() + 0.5f) / b.height, w, h)
            assertEquals("$e", 0.4f, u, 0.02f)
            assertEquals("$e", 0.45f, v, 0.02f)
        }
    }

    @Test
    fun tiefeWirdGemerkt() {
        val uri = android.net.Uri.parse("content://media/external/images/media/77")
        assertNull(DepthStore.load(rule.activity, uri))
        val l = depthOfPhoto()
        DepthStore.save(rule.activity, uri, l)
        val back = DepthStore.load(rule.activity, uri)!!
        assertEquals(l.focus, back.focus)
        assertTrue(back.clear && back.w == l.w && back.near.indices.all { kotlin.math.abs(back.near[it] - l.near[it]) < 0.003f })
        assertNull("Karten von vor 2.3 gehen noch auf", back.subject)
        DepthStore.save(rule.activity, uri, Layers(l.w, l.h, l.near, l.focus, true, FloatArray(l.w * l.h) { 0.5f }, FloatArray(l.w * l.h)))
        assertEquals(0.5f, DepthStore.load(rule.activity, uri)!!.subject!![7], 0.01f)
        assertTrue("Karten von vor 5.6 werden neu gerechnet, andere nicht", !back.looked && DepthStore.load(rule.activity, uri)!!.let { it.looked && it.person == null })
        val matte = Matte(30, 40, FloatArray(30 * 40) { if (it % 30 < 10) 1f else 0f })
        DepthStore.save(rule.activity, uri, Layers(l.w, l.h, l.near, l.focus, true, FloatArray(l.w * l.h), FloatArray(l.w * l.h), matte))
        val whole = DepthStore.load(rule.activity, uri)!!
        assertTrue(whole.looked && whole.person!!.let { it.w == 30 && it.h == 40 && it.on.contentEquals(matte.on) })
        DepthStore.forget(rule.activity, uri)
        assertNull(DepthStore.load(rule.activity, uri))
        val e = Edit(blur = 0.5f, focusX = 0.2f, focusY = 0.9f)
        assertEquals(e, Edit.decode(e.encode()))
        assertEquals(Edit(), Edit.decode(Edit().encode()))
        // Bearbeitungen aus älteren Versionen kennen die Felder nicht
        assertEquals(0f, Edit.decode("{\"look\":\"FILM\"}")!!.blur)
    }
}
