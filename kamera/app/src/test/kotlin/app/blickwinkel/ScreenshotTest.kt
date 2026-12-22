package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.GuideView
import app.blickwinkel.composer.Hint
import app.blickwinkel.composer.Leveling
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Motif
import app.blickwinkel.composer.Phase
import app.blickwinkel.composer.Tilt
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class ScreenshotTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val photo: Bitmap by lazy {
        System.getProperty("photo")?.let { BitmapFactory.decodeFile(it) }
            ?: Bitmap.createBitmap(IntArray(600 * 800) { if (it / 600 < 400) Color.rgb(90, 150, 220) else Color.rgb(60, 100, 60) }, 600, 800, Bitmap.Config.ARGB_8888)
    }

    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(400)
        val dir = File(System.getProperty("screenshots.dir")!!).apply { mkdirs() }
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Zeigt vom Foto genau das, was die Kamera bei Zoom und Blickrichtung zeigen würde. */
    private fun crop(f: Frame) = Bitmap.createBitmap(
        photo, (f.left * photo.width).toInt(), (f.top * photo.height).toInt(), (f.width * photo.width).toInt(), (f.height * photo.height).toInt(),
    )

    @Test
    fun kamera() {
        rule.mainClock.autoAdvance = false
        val target = Frame(0.13f, 0.52f, 0.36f, 0.36f)
        var ui by mutableStateOf(CameraUi(GuideView(Phase.IDLE, Hint.HOLD_STILL, 1f), zoomRange = 0.6f..10f))
        var shown by mutableStateOf(photo)
        rule.setContent {
            CameraScreen(ui, CameraActions()) { Image(shown.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        shot("1_start")
        ui = ui.copy(view = GuideView(Phase.SEARCHING, Hint.SEARCHING, 1f))
        shot("2_suche")
        val v = GuideView(Phase.GUIDING, Hint.LEFT, 1f, target.centerX * 2 - 1, target.centerY * 2 - 1, target.width, 1f, -2f)
        ui = ui.copy(view = v, motif = Motif.HORIZON, hasMore = true)
        shot("3_fuehren")
        shown = crop(target)
        ui = ui.copy(view = GuideView(Phase.READY, Hint.READY, 2.8f, 0.02f, 0.03f, 1f, 1f, 0.3f))
        shot("4_bereit")
        ui = ui.copy(view = GuideView(Phase.IDLE, Hint.LOOK_AROUND, 1f), hasMore = false)
        shot("8_weiter")
    }

    @Test
    fun ergebnis() {
        val looks = runBlocking { Look.entries.associateWith { PhotoStore.applyLook(Bitmap.createScaledBitmap(photo, 200, 266, true), it) } }
        var edit by mutableStateOf(Edit())
        fun make() = runBlocking { PhotoStore.addBorder(PhotoStore.applyLook(photo, edit.look, edit.amount), edit.border, "Galaxy S25", "67mm   f/2.4   1/500s   ISO50") }
        var shown by mutableStateOf(make())
        rule.setContent { ResultScreen(shown, photo, looks, edit, true, false, { edit = it }, {}, {}, {}) }
        shot("5_ergebnis")
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText("Gerade").performClick()
        assertEquals(false, edit.straight)
        rule.onNodeWithText("Gold").performClick()
        assertEquals(Look.GOLD, edit.look)
        rule.onNodeWithText("Story 9:16").performClick()
        assertEquals(Border.STORY, edit.border)
        shown = make()
        assertEquals(1080 to 1920, shown.width to shown.height)
        shot("6_story")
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
    fun `Auslöser zeigt sofort das Standbild und bietet nichts doppelt an`() {
        var shots = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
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
        rule.setContent {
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
}
