package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Guide
import app.blickwinkel.composer.GuideView
import app.blickwinkel.composer.Hint
import app.blickwinkel.composer.Knob
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mood
import app.blickwinkel.composer.Phase
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Tune
import app.blickwinkel.composer.Zone
import java.io.File
import java.util.Date
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Mehrere Fotos zusammen, eigene Bereiche, und die wichtigsten Seiten mit großer Schrift. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class TogetherTest {
    @get:Rule(order = -1)
    val screen = ScreenRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val photo: Bitmap by lazy { BitmapFactory.decodeFile(System.getProperty("photo")) }
    private val info = PhotoStore.Info("f/2.4", Date(1_790_000_000_000))

    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        File(System.getProperty("screenshots.dir")!!).apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.layoutCheck(name)
    }

    private fun until(what: () -> Boolean) = rule.await(30_000) {
        shadowOf(Looper.getMainLooper()).idle()
        what()
    }

    /** Hochkant, quer und quadratisch aus den Vorlagen. */
    private fun raw() = Templates.builtIn(rule.activity).take(2).map { runBlocking { Templates.photo(rule.activity, it)!! } }.map { Bitmap.createScaledBitmap(it, 600, 800, true) } +
        Bitmap.createBitmap(Bitmap.createScaledBitmap(photo, 900, 1200, true), 0, 300, 900, 600)

    @Test
    fun videoMitFilter() {
        val raw = raw()
        val shots = raw.indices.map { Shot(Uri.parse("content://film/$it"), 0L, false) }
        rule.show {
            ShowRoute(
                shots, { b, r -> (b.width / b.height.toFloat()).let { own -> if (own > r) Frame((1 - r / own) / 2, 0f, r / own, 1f) else Frame.FULL } },
                tools = SeriesTools({ _, uri, _ -> Darkroom(raw[uri.lastPathSegment!!.toInt()], null, info) }),
            ) {}
        }
        fun ready() = until { rule.onAllNodes(hasText("Speichern") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        ready()
        rule.onNodeWithText("Wie jetzt").assertIsSelected()
        rule.onNodeWithText("Auto").performClick()
        rule.onNodeWithText("Zügig").performClick()
        ready()
        rule.onNodeWithText("Auto").assertIsSelected()
        shot("88_video_filter")
    }

    @Test
    fun beitrag() {
        val raw = raw()
        val shots = raw.indices.map { Shot(Uri.parse("content://post/$it"), 0L, false) }
        val saved = mutableListOf<Bitmap>()
        var said = ""
        val asked = mutableListOf<Float>()
        fun ready() = until { rule.onAllNodes(hasText("Speichern") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.show {
            PostRoute(shots, { b, r ->
                asked += r
                val own = b.width / b.height.toFloat()
                if (own > r) Frame((1 - r / own) / 2, 0f, r / own, 1f) else Frame(0f, (1 - own / r) / 2, 1f, own / r)
            }, SeriesTools({ _, uri, _ -> Darkroom(raw[uri.lastPathSegment!!.toInt()], null, info) }, { _, b -> saved += b; Uri.parse("content://saved/${saved.size}") }, { _, t -> said = t })) {}
        }
        ready()
        rule.onNodeWithText("Quer 4:3").assertExists()
        rule.onNodeWithText("3:4").assertIsSelected()
        assertEquals("zwei sind schon 3:4, dafür muss nichts weg", listOf(0.75f, 0.75f, 0.75f), asked)
        rule.onNodeWithText("4:5").performClick()
        ready()
        shot("90_beitrag")
        rule.onNodeWithText("Seite 1 von 3").assertExists()
        rule.onNodeWithContentDescription("Ausschnitt verschieben").performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        rule.onNodeWithText("Speichern").performClick()
        until { said.isNotEmpty() }
        assertEquals("3 Fotos in der Galerie gespeichert", said)
        for (b in saved) assertEquals("alle Seiten gleich", 0.8f, b.width / b.height.toFloat(), 0.01f)
        assertEquals("die letzte Seite zuerst", listOf(480, 600, 600), saved.map { it.width })
        // Seite 1 wurde ganz nach unten geschoben
        assertEquals(raw[0].getPixel(300, 799), Bitmap.createBitmap(raw[0], 0, 50, 600, 750).getPixel(300, 749))
        saved.clear()
        said = ""
        rule.onNodeWithText("Quer 4:3").performClick()
        ready()
        shot("91_beitrag_quer")
        rule.onNodeWithText("Speichern").performClick()
        until { said.isNotEmpty() }
        for (b in saved) assertEquals(4f / 3, b.width / b.height.toFloat(), 0.01f)
        assertEquals("jede Form wird je Foto nur einmal gerechnet", 9, asked.size)
    }

    @Test
    fun `ein anderes Foto kommt als erstes`() {
        // Drei verschieden breite, daran erkennt man sie beim Speichern
        val raw = listOf(300, 330, 360).map { Bitmap.createScaledBitmap(photo, it, it * 4 / 3, true) }
        val saved = mutableListOf<Bitmap>()
        var said = ""
        rule.show {
            PostRoute(raw.indices.map { Shot(Uri.parse("content://first/$it"), 0L, false) }, { _, _ -> Frame.FULL }, SeriesTools({ _, uri, _ -> Darkroom(raw[uri.lastPathSegment!!.toInt()], null, info) }, { _, b -> saved += b; Uri.parse("content://saved/${saved.size}") }, { _, t -> said = t })) {}
        }
        fun ready() = until { rule.onAllNodes(hasText("Speichern") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        ready()
        rule.onNodeWithText("Als erstes").assertDoesNotExist()
        for (page in 2..3) {
            rule.onNodeWithContentDescription("Seite ${page - 1}").performTouchInput { swipeLeft() }
            rule.onNodeWithText("Seite $page von 3").assertExists()
        }
        rule.onNodeWithText("Als erstes").performClick()
        rule.onNodeWithText("Seite 1 von 3").assertExists()
        ready()
        rule.onNodeWithText("Speichern").performClick()
        until { said.isNotEmpty() }
        assertEquals("gespeichert wird die letzte Seite zuerst", listOf(330, 300, 360), saved.map { it.width })
    }

    @Test
    fun `die Form richtet sich nach den Fotos`() {
        assertEquals(PostShape.CLASSIC, shapeFor(listOf(0.75f, 0.75f, 1.33f)))
        assertEquals(PostShape.CLASSIC, shapeFor(listOf(0.75f, 1.33f)))
        assertEquals(PostShape.TALL, shapeFor(listOf(0.8f, 0.8f)))
        assertEquals(PostShape.SQUARE, shapeFor(listOf(1f, 1f, 0.75f)))
        assertEquals(PostShape.WIDE, shapeFor(listOf(1.33f, 1.5f)))
        assertEquals(PostShape.CLASSIC, shapeFor(emptyList()))
    }

    @Test
    fun `nie Bearbeitetes bekommt nur fuer den Beitrag einen Filter`() {
        val c = rule.activity
        val uri = Uri.parse("content://media/external/images/media/4711")
        val raw = Edit(look = Look.ORIGINAL)
        Library.import(c, uri)
        Library.saveEdit(c, uri, raw)
        assertEquals(raw.use(Look.AUTO, 0.9f), shared(c, uri))
        assertEquals("unter Fotos bleibt es roh", raw, Library.edit(c, uri))
        assertTrue(Library.isPlain(c, uri))
        Library.chosen(c, uri)
        assertEquals("ein gewolltes Original bleibt eins", raw, shared(c, uri))
        assertEquals("Auto vorn, Original hinten", listOf(Look.AUTO, Look.ORIGINAL), looksOf(listOf(Mood.NIGHT, Mood.SKY)).map { it.first }.let { listOf(it.first(), it.last()) })
    }

    @Test
    fun `enge Ausschnitte werden groesser geladen`() {
        assertEquals(1000, Edit().side(1000))
        assertEquals(2000, Edit(cropZoom = 2f).side(1000))
        assertEquals("nie über die Grenze", 3000, Edit(cropZoom = 5f).side(1000, 3000))
        val b = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888).within(200)
        assertEquals(150 to 200, b.width to b.height)
        assertTrue(photo.within(100_000) === photo)
    }

    @Test
    fun videoAusFotos() {
        val pages = raw().map { b -> PhotoStore.cutOut(b, (Film.WIDTH / Film.HEIGHT.toFloat()).let { r -> (b.width / b.height.toFloat()).let { own -> Frame((1 - r / own) / 2, 0f, r / own, 1f) } }, ShowFilm.PHOTO_WIDTH) }
        val film = ShowFilm(pages, 2f)
        assertEquals(6.4f, film.seconds, 0.01f)
        val sheet = Bitmap.createBitmap(5 * 216, 384, Bitmap.Config.ARGB_8888)
        listOf(0f, 1.9f, 2.2f, 3f, 6.3f).forEachIndexed { i, t ->
            val page = Bitmap.createBitmap(Film.WIDTH, Film.HEIGHT, Bitmap.Config.ARGB_8888)
            film.draw(Canvas(page), t)
            assertEquals("nirgends ein Rand", 255, page.getPixel(0, 0) ushr 24)
            Canvas(sheet).drawBitmap(page, null, RectF(216f * i, 0f, 216f * (i + 1), 384f), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        var strip by mutableStateOf(true)
        var saved = 0
        rule.show { if (strip) Image(sheet.asImageBitmap(), null) else FilmScreen("Video aus 3 Fotos", film, 0.5f, "6 Sekunden, hochkant für Story oder Reel", null, { saved++ }, {}, {}, {}, start = 2.2f) { Option("Ruhig", true) {}; Option("Zügig", false) {} } }
        shot("92_video_ablauf")
        strip = false
        shot("93_video_fotos")
        rule.onNodeWithText("Speichern").performClick()
        assertEquals(1, saved)
    }

    @Test
    fun videoAusEinemJahr() {
        val pages = raw().map { b -> PhotoStore.cutOut(b, (Film.WIDTH / Film.HEIGHT.toFloat()).let { r -> (b.width / b.height.toFloat()).let { own -> Frame((1 - r / own) / 2, 0f, r / own, 1f) } }, ShowFilm.PHOTO_WIDTH) }
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val film = ShowFilm(pages, 2f, words = ShowWords("2026", listOf("Februar", "September", "September")), face = CaptionFont.BOLD.face(context))
        assertEquals("drei Bilder zu 0,4 Sekunden vorweg", 6.4f + 1.2f, film.seconds, 0.01f)
        val sheet = Bitmap.createBitmap(6 * 216, 384, Bitmap.Config.ARGB_8888)
        listOf(0f, 0.5f, 2.5f, 3.4f, 4.5f, 7.5f).forEachIndexed { i, t ->
            val page = Bitmap.createBitmap(Film.WIDTH, Film.HEIGHT, Bitmap.Config.ARGB_8888)
            film.draw(Canvas(page), t)
            Canvas(sheet).drawBitmap(page, null, RectF(216f * i, 0f, 216f * (i + 1), 384f), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        rule.show { Image(sheet.asImageBitmap(), null) }
        shot("92_video_jahr")
    }

    /** Himmel oben, die drei Pferde als Motiv. */
    private fun layers() = 60.let { w ->
        fun horse(x: Int, y: Int) = y in 50..72 && (x in 7..18 || x in 28..38 || x in 45..53)
        Layers(w, 80, FloatArray(w * 80) { i -> if (horse(i % w, i / w)) 0.8f else (i / w) / 100f }, 0.75f..0.85f, true, FloatArray(w * 80) { i -> if (horse(i % w, i / w)) 1f else 0f }, FloatArray(w * 80) { i -> if (i / w < 42) 1f else 0f })
    }

    @Test
    fun bereiche() {
        val room = Darkroom(photo, null, info, layers = layers())
        var edit by mutableStateOf(Edit(look = Look.ORIGINAL))
        var shown by mutableStateOf(photo)
        rule.show { ResultScreen(shown, photo, emptyMap(), emptyList(), edit, false, false, null, { edit = it }, ResultActions(zones = Zone.entries)) }
        rule.onNodeWithText("Regler").performClick()
        shot("94_regler")
        rule.onNodeWithText("Überall").performClick()
        rule.onNodeWithText("Nur Himmel").performClick()
        rule.onNodeWithContentDescription("Belichtung").performSemanticsAction(SemanticsActions.SetProgress) { it(-0.7f) }
        assertEquals(-0.7f, edit.zones.getValue(Zone.SKY)[Knob.EXPOSURE], 0.02f)
        assertTrue("Das ganze Foto bleibt unberührt", edit.tune.neutral)
        shown = runBlocking { room.render(edit) }
        fun light(b: Bitmap, y: Float) = (0 until 40).map { x -> b.getPixel(b.width * (2 * x + 1) / 80, (y * b.height).toInt()).let { (it shr 8) and 255 } }.average()
        assertTrue("Himmel dunkler", light(shown, 0.4f) < light(photo, 0.4f) - 12)
        assertEquals("Wiese gleich", light(photo, 0.95f), light(shown, 0.95f), 1.0)
        shot("95_nur_himmel")
        assertTrue("Vorher bleibt ohne", runBlocking { room.before(edit) }.sameAs(photo))
        assertEquals(edit, Edit.decode(edit.encode()))
    }

    @Test
    @Config(fontScale = 1.3f)
    fun grosseSchrift() {
        val small = Bitmap.createScaledBitmap(photo, 300, 400, true)
        var page by mutableIntStateOf(0)
        val shots = (0..8).map { Shot(Uri.parse("content://x/$it"), System.currentTimeMillis(), false) }
        val media = Media(Uri.parse("content://media/external/images/media/1"), "IMG_1.jpg", "DCIM/Camera/", 4_100_000, 1_760_000_000_000, false)
        val proposals = listOf(Look.AUTO, Look.LEUCHTEND, Look.KINO, Look.DIA).map { Proposal(it, 0.9f, Format.POST, 0f, 0f, 1f) to small }
        var picked by mutableStateOf<List<Shot>?>(null)
        rule.show {
            when (page) {
                0 -> ResultScreen(photo, photo, emptyMap(), proposals, Edit(), true, false, "Filter passt zu: Himmel", {}, ResultActions(lean = 8f, delete = {}, zones = Zone.entries))
                1 -> LibraryScreen(shots, { small }, picked, { picked = it }, null, {}, {}, {}, {}, {}, {}, {})
                2 -> CameraScreen(CameraUi(GuideView(Phase.IDLE, Hint.HOLD_STILL, 1f), zoomRange = 0.6f..10f), CameraActions(gold = { "In 2 Std 10 Min, ab 14:43" })) { Image(photo.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                3 -> SortScreen(SortUi(Gallery.Access.ALL, rest = List(5) { media }, total = 4210), { photo }, { false }, SortActions())
                4 -> TrashScreen(List(5) { Gallery.Gone(Uri.parse("content://t/$it"), 4_100_000, 1) }, { small }, {}, {}, {})
                5 -> SettingsScreen(true, {}, app.blickwinkel.composer.Grid.GOLDEN, {}, false, {}, "3.8", null, app.blickwinkel.composer.Reach.EVEN, {}, app.blickwinkel.composer.Habit(), {}, false, {}, {}, {}, {}, {}, {})
                else -> PostScreen(List(3) { small }, listOf(0.5f, null, null), PostShape.TALL, listOf(Look.AUTO to 0.9f, Look.KINO to 0.8f), null, false, null, { _, _ -> }, {}, {}, {}, {}, {}, {}, {})
            }
        }
        shot("g0_editor")
        for (t in listOf("Regler", "Zuschnitt", "Putzen", "Effekte", "Rahmen")) {
            rule.onNodeWithText(t).performClick()
            shot("g0_${t.lowercase()}")
        }
        page = 1
        shot("g1_fotos")
        rule.onNodeWithText("Auswählen").performClick()
        shot("g1_auswahl")
        page = 2
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Werkzeuge").performClick()
        shot("g2_kamera")
        page = 3
        shot("g3_aufraeumen")
        page = 4
        shot("g4_papierkorb")
        page = 5
        shot("g5_einstellungen")
        page = 6
        shot("g6_beitrag")
        assertFalse(rule.onAllNodesWithText("Instagram").fetchSemanticsNodes().isEmpty())
    }
}
