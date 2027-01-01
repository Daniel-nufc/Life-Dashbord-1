package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Fresh
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mood
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class CleanupTest {
    @get:Rule(order = -1)
    val screen = ScreenRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val photo: Bitmap by lazy {
        System.getProperty("photo")?.let { BitmapFactory.decodeFile(it) }?.let { Bitmap.createScaledBitmap(it, 600, 800, true) }
            ?: Bitmap.createBitmap(IntArray(600 * 800) { i -> android.graphics.Color.rgb(i % 600 * 255 / 600, i / 600 * 255 / 800, 120) }, 600, 800, Bitmap.Config.ARGB_8888)
    }

    private fun media(n: Int, size: Long = 4_100_000, video: Boolean = false) =
        Media(Uri.parse("content://media/external/images/media/$n"), "2026_$n.jpg", "DCIM/Camera/", size, 1_760_000_000_000 + n * 86_400_000L, video, 75)

    private fun shot(name: String) {
        rule.waitForIdle()
        shotNow(name)
    }

    @Test
    fun wischen() {
        val all = (1..4).map { media(it) }
        var ui by mutableStateOf(SortUi(rest = all))
        val log = mutableListOf<String>()
        fun next(what: String, m: Media) {
            log += "$what ${m.name}"
            ui = ui.copy(rest = ui.rest!!.drop(1), canUndo = true)
        }
        rule.show {
            SortScreen(ui, { photo }, { false }, SortActions(keep = { next("behalten", it) }, discard = { next("weg", it); ui = ui.copy(queued = 1, queuedSize = it.size) }, revise = { log += "neu ${it.name}" }))
        }
        val card = rule.onNodeWithContentDescription("Wischkarte")
        card.performTouchInput { swipe(center, center.copy(x = center.x - width * 0.12f), 900) }
        rule.waitForIdle()
        assertEquals("Kurz angestupst entscheidet nichts", emptyList<String>(), log)
        rule.mainClock.autoAdvance = false
        card.performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(-width * 0.2f, 0f)); moveBy(androidx.compose.ui.geometry.Offset(-width * 0.1f, 0f)) }
        rule.mainClock.advanceTimeBy(50)
        shotNow("40_wischen")
        card.performTouchInput { up() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Wischkarte").performTouchInput { swipe(center, center.copy(x = center.x + width * 0.45f), 200) }
        rule.waitForIdle()
        assertEquals(listOf("weg 2026_1.jpg", "behalten 2026_2.jpg"), log)
        rule.onNodeWithText("Überarbeiten").performClick()
        rule.onNodeWithText("Weg").performClick()
        assertEquals(listOf("neu 2026_3.jpg", "weg 2026_3.jpg"), log.drop(2))
        rule.onNodeWithText("1 in den Papierkorb (4,1 MB)").assertExists()
        ui = ui.copy(rest = emptyList(), queued = 0, trashed = 3, trashedSize = 1_300_000_000)
        rule.onNodeWithText("Hier bist du durch").assertExists()
        rule.onNodeWithText("Papierkorb leeren macht 1,3 GB frei").assertExists()
        ui = ui.copy(access = Gallery.Access.NONE)
        rule.onNodeWithText("Galerie erlauben").assertExists()
    }

    @Test
    fun schnipsen() {
        assertTrue("weit gezogen", flung(-0.3f, 0f))
        assertTrue("kurz, aber schnell", flung(0.1f, 2f))
        assertFalse("nur angestupst", flung(0.05f, 3f))
        assertFalse("langsam", flung(0.15f, 0.5f))
        assertFalse("zurückgeschnipst", flung(0.1f, -2f))
    }

    @Test
    fun ganzeGalerie() {
        val all = listOf(media(1), media(2, 9_000_000).copy(folder = "Pictures/Blickwinkel/"), media(3, 200_000).copy(folder = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/"), media(4, 5_000_000))
        assertEquals("Eigene Fotos zuletzt", listOf(4, 1, 3, 2), Gallery.sort(all, Order.BIG).map { it.name[5].digitToInt() })
        val albums = Gallery.albums(all)
        assertEquals(listOf(Album("Camera", 2, 9_100_000), Album("Blickwinkel", 1, 9_000_000), Album("WhatsApp Images", 1, 200_000)), albums)
        var ui by mutableStateOf(SortUi(Gallery.Access.SOME, rest = all, albums = albums, total = 4))
        var settings = 0
        var picked: String? = null
        var order: Order? = null
        rule.show { SortScreen(ui, { photo }, { false }, SortActions(settings = { settings++ }, order = { order = it }, album = { picked = it })) }
        shot("43_teilfreigabe")
        rule.onNodeWithText("Einstellungen öffnen").performClick()
        assertEquals(1, settings)
        rule.onNodeWithText("Mit diesen Fotos weitermachen").performClick()
        rule.onNodeWithContentDescription("Wischkarte").assertExists()
        ui = ui.copy(access = Gallery.Access.ALL, copies = 4)
        shot("44_kopien")
        rule.onNodeWithText("Größte").performClick()
        shot("45_reihenfolge")
        rule.onNodeWithText("Gemischt").performClick()
        assertEquals(Order.RANDOM, order)
        rule.onNodeWithText("Alben").performClick()
        rule.onNodeWithText("WhatsApp Images").performClick()
        assertEquals("WhatsApp Images", picked)
    }

    private fun shotNow(name: String) {
        val dir = File(System.getProperty("screenshots.dir")!!).apply { mkdirs() }
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.layoutCheck(name)
    }

    @Test
    fun originalNurAusdruecklichWeg() {
        val after = runBlocking { PhotoStore.applyLook(photo, Look.AUTO) }
        val fresh = Fresh(listOf(Look.HERBST to 0.7f, Look.FILM to 0.8f, Look.AUTO to 0.9f), Fresh.Crop(0f, 0f, 1.2f, Frame.centered(0.5f, 0.5f, 1 / 1.2f)), Mood.SKY)
        var ui by mutableStateOf(ReviseUi(media(1), photo, after, fresh, Edit(straight = false)))
        val decided = mutableListOf<Boolean>()
        rule.show { ReviseScreen(ui, ReviseActions(edit = { ui = ui.copy(edit = it) }, decide = { decided += it })) }
        shot("41_vergleich")
        rule.onNodeWithText("Filter passt zu: Himmel").assertExists()
        fun left(t: String) = rule.onNodeWithText(t).fetchSemanticsNode().boundsInRoot.left
        assertTrue("Auto steht vorne", left("Auto") < left("Herbst"))
        rule.onNodeWithText("Noir").performScrollTo().performClick()
        assertEquals(Look.NOIR, ui.edit.look)
        rule.onNodeWithText("Zuschnitt").performClick()
        assertEquals(1.2f, ui.edit.cropZoom, 0.001f)
        rule.onNodeWithText("Zuschnitt").performClick()
        assertEquals(1f, ui.edit.cropZoom, 0.001f)
        ui = ui.copy(saved = Refresher.Saved(Uri.parse("content://media/external/images/media/9"), 1_600_000))
        rule.onNodeWithText("Original aussortieren").assertIsNotEnabled().performClick()
        assertEquals("Ohne Haken bleibt das Original", emptyList<Boolean>(), decided)
        rule.onNodeWithText("Ich habe verglichen. Das neue ist besser, das Original darf weg.").performClick()
        rule.onNodeWithText("Original aussortieren").assertIsEnabled().performClick()
        assertEquals(listOf(true), decided)
        rule.onNodeWithText("Beide behalten").performClick()
        assertEquals(listOf(true, false), decided)
    }

    @Test
    fun papierkorb() {
        var emptied = 0
        val all = listOf(Gallery.Gone(media(1).uri, 4_100_000, 1), Gallery.Gone(media(2).uri, 96_000_000, 1))
        val back = mutableListOf<List<Gallery.Gone>>()
        rule.show { TrashScreen(all, { photo }, { back += it }, { emptied++ }, {}) }
        shot("42_papierkorb")
        rule.onNodeWithText("Alles endgültig löschen, 100 MB frei").performClick()
        assertEquals(1, emptied)
        rule.onNodeWithText("Alles zurückholen").performClick()
        // Nur ein Foto antippen: Solange etwas gewählt ist, lässt sich nicht alles löschen
        rule.onNodeWithContentDescription("Im Papierkorb, 96 MB").performClick()
        rule.onNodeWithText("Alles endgültig löschen, 100 MB frei").assertIsNotEnabled()
        shot("42_papierkorb_wahl")
        rule.onNodeWithText("1 zurückholen").performClick()
        assertEquals(listOf(all, listOf(all[1])), back)
    }

    @Test
    fun merkliste() {
        val c = rule.activity
        val a = media(1).uri
        val b = media(2).uri
        val now = 2_000_000_000_000
        Gallery.discard(c, a, 5)
        Gallery.discard(c, b, 7)
        Gallery.undo(c, b)
        assertEquals("Vormerken löscht noch nichts", listOf(Gallery.Gone(a, 5, 0)), Gallery.queue(c))
        assertTrue(Gallery.trash(c, now).isEmpty())
        Gallery.trashed(c, Gallery.queue(c), now)
        assertTrue(Gallery.queue(c).isEmpty())
        assertEquals(listOf(Gallery.Gone(a, 5, now, sure = true)), Gallery.trash(c, now + 1000))
        assertTrue("Nach 30 Tagen hat Android ihn geleert", Gallery.trash(c, now + 31 * 86_400_000L).isEmpty())
        Gallery.forget(c, Gallery.trash(c, now))
        assertTrue(Gallery.trash(c, now).isEmpty())
        assertEquals(listOf(2, 3, 1), Gallery.sort(listOf(media(1, 1), media(2, 9), media(3, 5)), Order.BIG).map { it.name[5].digitToInt() })
        assertTrue(Gallery.isScreenshot("DCIM/Screenshots/", "x.jpg"))
        assertFalse(Gallery.isScreenshot("DCIM/Camera/", "2026.jpg"))
        assertEquals(listOf("850 KB", "4,1 MB", "96 MB", "1,3 GB"), listOf(850_000L, 4_100_000L, 96_000_000L, 1_300_000_000L).map(::sizeText))
    }

    @Test
    fun speichernPrueftUndBehaeltDatumUndOrt() {
        val dir = rule.activity.cacheDir
        val source = File(dir, "alt.jpg").apply { outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        ExifInterface(source).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2024:07:14 18:30:00")
            setAttribute(ExifInterface.TAG_ORIENTATION, "6")
            setLatLong(52.52, 13.405)
            saveAttributes()
        }
        val exif = Refresher.exifBlock(dir, ExifInterface(source), 0)
        assertNotNull(exif)
        assertEquals("Exif", String(exif!!, 0, 4))
        var tried = 0
        // Kaputte HEIC-Datei: wird erkannt und durch JPEG ersetzt
        val file = Refresher.encode(dir, photo, exif, { _, f, _ -> tried++; f.writeBytes(ByteArray(500)) })
        assertEquals(1, tried)
        assertEquals("jpg", file.extension)
        val back = ExifInterface(file)
        assertEquals("2024:07:14 18:30:00", back.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("1", back.getAttribute(ExifInterface.TAG_ORIENTATION))
        assertEquals(52.52, back.latLong!![0], 0.001)
        assertEquals(13.405, back.latLong!![1], 0.001)
        assertTrue(Refresher.same(file, photo))
        val other = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) }
        assertFalse("Ein schwarzes Bild fällt auf", Refresher.same(file, other))
        assertFalse(Refresher.same(file, Bitmap.createScaledBitmap(photo, 300, 400, true)))
        val undated = Refresher.exifBlock(dir, null, 1_760_000_000_000)!!
        assertTrue("Datum aus der Galerie", "2025:10:09" in String(undated, Charsets.ISO_8859_1))
        assertTrue(Refresher.worthIt(4_000_000, 1_700_000))
        assertFalse(Refresher.worthIt(1_000_000, 950_000))
    }
}
