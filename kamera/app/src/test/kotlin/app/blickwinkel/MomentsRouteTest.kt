package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Moment
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Tilt
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Beste Momente aus einem Video, vom Suchen bis unter „Fotos“. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class MomentsRouteTest {
    @get:Rule(order = -1)
    val screen = ScreenRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val photo: Bitmap by lazy { BitmapFactory.decodeFile(System.getProperty("photo")) }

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

    /** Ein Video aus einem Foto; [broken] = lässt sich nicht lesen. */
    private inner class Fake(val broken: Boolean = false) : Scan {
        var closed = false
        val reads = mutableListOf<Float>()
        override val seconds = 12f
        override val side = photo.height
        override fun full(second: Float): Bitmap? = photo.takeIf { !broken }.also { reads += second }
        override fun small(second: Float, side: Int): Bitmap? = photo.takeIf { !broken }
        override fun at(second: Float, side: Int) = PhotoStore.rgb(photo)
        override fun tilt(second: Float): Tilt? = null
        override fun close() { closed = true }
    }

    private fun moment(second: Float, look: Look, zoom: Float) = Moment(second, Proposal(look, 0.9f, Format.POST, 0f, 0f, zoom), 0.7f)

    @Test
    fun `suchen, ankreuzen, speichern, nie doppelt`() {
        val context = rule.activity.applicationContext
        val said = mutableListOf<String>()
        val opened = mutableListOf<Uri>()
        val kept = mutableListOf<Uri>()
        val scans = mutableListOf<Fake>()
        var broken = false
        val go = CompletableDeferred<Unit>()
        val all = listOf(moment(1.2f, Look.AUTO, 1f), moment(4f, Look.LEUCHTEND, 1.4f), moment(9.7f, Look.KINO, 1f), moment(11f, Look.KLAR, 1.2f))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val hunt = MomentHunt(
            context, scope, { _, step -> step(0.4f); go.await(); step(0.9f); all }, { _, _ -> Fake(broken).also { scans += it } },
            { _, _ -> Uri.parse("content://media/external/images/media/${900 + kept.size}").also { kept += it } }, { _, s -> said += s },
        )
        var backs = 0
        rule.show { MomentsRoute(hunt, { opened += it }) { backs++ } }
        shot("90_momente_start")
        rule.onNodeWithText("Video wählen").assertIsEnabled()
        rule.runOnUiThread { hunt.start(Uri.parse("content://film")) }
        until { hunt.progress == 0.4f }
        rule.onNodeWithText("Ich suche die besten Bilder, 40 %").assertExists()
        shot("91_momente_sucht")
        go.complete(Unit)
        until { hunt.found?.size == 4 }
        assertTrue("Das Video ist wieder zu", scans.single().closed)
        rule.onNodeWithText("Speichern und ansehen").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Bild 2 bei 0:04").performClick()
        shot("92_momente")
        rule.onNodeWithText("Speichern und ansehen").performClick()
        until { hunt.saving == null && opened.size == 1 }
        assertEquals(kept, opened)
        assertEquals("Zuschnitt und Filter sind schon dran", Look.LEUCHTEND to 1.4f, Library.edit(context, kept[0]).let { it.look to it.cropZoom })
        assertFalse("Auto fragt nicht noch einmal", Library.isNew(context, kept[0]))
        // Zurück aus dem Editor: Die anderen sind noch da, der gespeicherte lässt sich nicht noch einmal nehmen
        rule.onNodeWithText("Gespeichert").assertDoesNotExist()
        rule.onNodeWithContentDescription("Bild 2 bei 0:04").performClick()
        rule.onNodeWithText("Speichern und ansehen").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Bild 1 bei 0:01").performClick()
        rule.onNodeWithContentDescription("Bild 3 bei 0:09").performClick()
        rule.onNodeWithText("2 Fotos speichern").performClick()
        until { hunt.saving == null && kept.size == 3 }
        shot("93_momente_gespeichert")
        assertEquals(listOf("2 Fotos liegen unter „Fotos“"), said)
        assertEquals(1, opened.size)
        assertEquals(listOf(4f, 1.2f, 9.7f), scans.drop(1).flatMap { it.reads })
        assertTrue(scans.all { it.closed })
        // Kaputtes Video: ein Satz, und man kann ein anderes wählen
        broken = true
        rule.runOnUiThread { hunt.start(Uri.parse("content://kaputt")) }
        until { said.size == 2 && hunt.progress == null }
        assertEquals("Das Video ließ sich nicht lesen.", said.last())
        rule.onNodeWithText("Video wählen").assertExists()
        // Dasselbe Video noch einmal: Was schon unter „Fotos“ liegt, ist als gespeichert markiert
        broken = false
        rule.runOnUiThread { hunt.start(Uri.parse("content://film")) }
        until { hunt.found?.size == 4 }
        assertEquals(listOf(1.2f, 4f, 9.7f), hunt.saved.map { it.second })
        // Inzwischen gelöscht: ein Satz, der stimmt
        broken = true
        rule.runOnUiThread { hunt.toggle(hunt.found!![3]); hunt.keep { opened += it } }
        until { said.size == 3 && hunt.saving == null }
        assertEquals("Das Video lässt sich nicht mehr lesen. Liegt es noch in der Galerie?", said.last())
        assertEquals(3, kept.size)
        // Selbst Gefilmtes liegt nur auf Zeit in der App
        val own = PhotoStore.momentFile(context).apply { writeText("x") }
        rule.onNodeWithContentDescription("Zurück").performClick()
        rule.onNodeWithText("Verwerfen").performClick()
        assertEquals(1, backs)
        assertFalse(own.exists())
        scope.cancel()
    }

    @Test
    fun `wer die Suche abbricht, bekommt nichts mehr davon`() {
        val scan = Fake()
        val said = mutableListOf<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val hunt = MomentHunt(rule.activity, scope, { _, step -> step(0.2f); awaitCancellation() }, { _, _ -> scan }, { _, _ -> error("nein") }, { _, s -> said += s })
        rule.runOnUiThread { hunt.start(Uri.parse("content://film")) }
        until { hunt.progress == 0.2f }
        rule.runOnUiThread { hunt.stop() }
        until { scan.closed }
        assertTrue(hunt.progress == null && hunt.found == null && said.isEmpty())
        scope.cancel()
    }

    @Test
    fun `frisch Gefilmtes geht nicht ungefragt verloren`() {
        var kept = 0
        var dropped = 0
        rule.show { DropFilmDialog({}, { dropped++ }) { kept++ } }
        rule.onNodeWithText("Was wird aus dem Video?").assertExists()
        rule.onNodeWithText("In die Galerie").performClick()
        rule.onNodeWithText("Verwerfen").performClick()
        assertEquals(1 to 1, kept to dropped)
        val context = rule.activity.applicationContext
        PhotoStore.momentFile(context).createNewFile()
        assertEquals("Abgebrochen gefilmt zählt nicht", 0, PhotoStore.momentFiles(context).size)
    }

    @Test
    fun `zurueck fragt auch nach dem Bearbeiten eines Fundes`() {
        val context = rule.activity.applicationContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val hunt = MomentHunt(context, scope, { _, _ -> emptyList() }, { _, _ -> Fake() }, { _, _ -> Uri.EMPTY }, { _, _ -> })
        var backs = 0
        // Die Seite ist neu aufgebaut und weiß nichts mehr vom Filmen
        val film = PhotoStore.momentFile(context).apply { writeText("film") }
        rule.show { MomentsRoute(hunt, {}) { backs++ } }
        rule.onNodeWithContentDescription("Zurück").performClick()
        rule.onNodeWithText("Was wird aus dem Video?").assertExists()
        assertEquals(0, backs)
        assertTrue(film.exists())
        rule.onNodeWithText("Verwerfen").performClick()
        assertEquals(1, backs)
        assertFalse(film.exists())
        rule.onNodeWithContentDescription("Zurück").performClick()
        assertEquals("Ohne Video keine Frage", 2, backs)
        scope.cancel()
    }
}
