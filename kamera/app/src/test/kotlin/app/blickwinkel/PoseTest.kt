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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Coach
import app.blickwinkel.composer.GuideView
import app.blickwinkel.composer.Hint
import app.blickwinkel.composer.Phase
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class PoseTest {
    @get:Rule(order = -1)
    val screen = ScreenRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val scene: Bitmap by lazy {
        System.getProperty("photo")?.let { BitmapFactory.decodeFile(it) }
            ?: Bitmap.createBitmap(IntArray(600 * 800) { if (it / 600 < 400) Color.rgb(90, 150, 220) else Color.rgb(60, 100, 60) }, 600, 800, Bitmap.Config.ARGB_8888)
    }

    private fun SemanticsNodeInteraction.tap() {
        performClick()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        File(System.getProperty("screenshots.dir")!!).apply { mkdirs() }.resolve("$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.layoutCheck(name)
    }

    @Test
    fun vorbilder() = runBlocking {
        val all = Templates.builtIn(rule.activity)
        assertTrue(all.size >= 70)
        // Alle Portraits stehen vorn, und fast alle kennt die App genau
        assertEquals(all.count { it.near }, all.indexOfFirst { !it.near })
        assertTrue(all.count { it.portrait != null } >= 40)
        // Nah ohne Portrait hiesse: Die App vergleicht Beine, die niemand sieht
        assertTrue(all.all { it.known && (it.portrait != null) == it.near } && all.none { !it.near && it.portrait != null })
        assertEquals(all.size, all.map { it.title }.distinct().size)
        PoseGroup.entries.forEach { g -> assertTrue("$g", all.count { it.group == g } >= 4) }
        for (t in all) {
            assertTrue(t.title, t.tip.isNotBlank() && t.setup.isNotBlank() && (t.near || t.body!!.real))
            val s = Templates.stencil(rule.activity, t)!!
            assertEquals(Templates.WIDTH to Templates.HEIGHT, s.photo.width to s.photo.height)
            assertNotNull(t.title, s.person)
            // Schultern oder Gesicht gehören zur Person, die Ecke oben links nicht unbedingt zum Bild
            val (x, y) = t.portrait?.head?.let { it.x to it.y } ?: t.body!!.joints[5].let { it.x to it.y }
            assertTrue(t.title, Color.alpha(s.person!!.getPixel((x * 719).toInt().coerceIn(0, 719), (y * 959).toInt().coerceIn(0, 959))) > 100)
        }
    }

    @Test
    fun eigenesVorbild() = runBlocking {
        val context = rule.activity
        val photo = Bitmap.createScaledBitmap(scene, Templates.WIDTH, Templates.HEIGHT, true)
        val body = Templates.builtIn(context).first().body
        val t = Templates.store(context, photo, Bitmap.createScaledBitmap(scene, 90, 120, true), body)
        assertTrue(t.own)
        assertEquals(body!!.encode(), Templates.find(context, t.id)!!.body!!.encode())
        assertNotNull(Templates.stencil(context, t)!!.outline)
        assertFalse(t.near)
        Templates.remove(context, t)
        // Ein Gesicht aus der Naehe wird zum Portrait
        val face = Templates.builtIn(context).first { it.portrait != null }.portrait!!
        val close = Templates.store(context, photo, null, null, face)
        val back = Templates.find(context, close.id)!!
        assertEquals(face.encode(), back.portrait!!.encode())
        assertTrue(back.near && back.selfie && back.known)
        Templates.remove(context, close)
        assertTrue(Templates.own(context).isEmpty())
        // Ohne Person nur als Schablone
        val plain = Templates.store(context, photo, null, null)
        assertNull(Templates.own(context).single().body)
        assertNull(Templates.stencil(context, plain)!!.person)
        Templates.remove(context, plain)

        val uri = android.net.Uri.parse("content://x/7")
        assertNull(Library.template(context, uri))
        Library.saveTemplate(context, uri, "71", true)
        assertEquals("71" to true, Library.template(context, uri))
    }

    /** „Nächste Pose“: der Reihe nach, was noch fehlt; sind alle gemacht, einfach die naechste. */
    @Test
    fun naechstePose() {
        val all = Templates.builtIn(rule.activity).filter { it.near }
        assertEquals(all[3], after(all[2], all, setOf(all[0].id, all[2].id)))
        assertEquals(all[0], after(all.last(), all, emptySet()))
        assertEquals(all[1], after(all[0], all, all.map { it.id }.toSet()))
        assertNull(after(all[0], all.take(1), emptySet()))
        val uri = android.net.Uri.parse("content://x/8")
        Library.saveTemplate(rule.activity, uri, all[5].id, false)
        // Zum Foto gehoert auch, dass es noch da ist
        assertFalse(all[5].id in runBlocking { Library.posed(rule.activity) })
        // Eine Reihe bleibt bei derselben Kamera
        val row = all.filter(all[0]::like)
        assertTrue(row.none { it.mirror } && row.size >= 35)
        assertEquals(listOf(PoseGroup.HAND, PoseGroup.CLOSE, PoseGroup.HAT, PoseGroup.SIDE), row.map { it.group }.distinct())
        assertTrue(all.single { it.id == "p1389" }.both)
    }

    @Test
    fun auswahlseite() {
        val context = rule.activity
        val all = Templates.builtIn(context)
        val images = runBlocking { all.associateWith { t -> Bitmap.createScaledBitmap(Templates.photo(context, t)!!, 360, 480, true) } }
        val mine = Template("e1", null, "Eigenes", "", "", null)
        var own by mutableStateOf(emptyList<Template>())
        var marked by mutableStateOf(emptySet<String>())
        var picked: Template? = null
        var deleted: Template? = null
        var moving = false
        var imported = false
        rule.show { PosesScreen(all, own, { images[it] ?: images[all[4]] }, false, { picked = it }, { imported = true }, { deleted = it }, { moving = true }, {}, marked, setOf(all[0].id), { t -> marked = if (t.id in marked) marked - t.id else marked + t.id }) }
        shot("30_posen")
        rule.onNodeWithContentDescription("Eigenes Vorbild").tap()
        assertTrue(imported)
        rule.onNodeWithContentDescription(all[1].title).tap()
        assertEquals(all[1], picked)
        // Lange druecken merkt sich ein Vorbild und stellt es nach oben
        rule.onNodeWithContentDescription(all[2].title).performTouchInput { longClick() }
        assertEquals(setOf(all[2].id), marked)
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        rule.onNodeWithText("Gemerkt").assertExists()
        shot("30c_gemerkt")
        marked = emptySet()
        rule.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasText("Shooting starten"))
        shot("30b_ganzer_koerper")
        rule.onNodeWithText("Shooting starten").tap()
        assertTrue(moving)
        rule.onNodeWithText("Sitzen").performScrollTo().tap()
        shot("31_sitzen")
        rule.onNodeWithContentDescription("Auf der Treppe").assertExists()
        rule.onNodeWithText("Alle").performScrollTo().tap()
        own = listOf(mine)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Eigenes").performTouchInput { longClick() }
        assertNull(deleted)
        rule.onNodeWithText("Löschen").tap()
        assertEquals(mine, deleted)
    }

    @Test
    fun kameraMitVorbild() {
        rule.mainClock.autoAdvance = false
        val context = rule.activity
        val t = Templates.builtIn(context).first { it.id == "45" }
        val s = runBlocking { Templates.stencil(context, t)!! }
        val ghost = Ghost(t.title, t.setup, s.photo.asImageBitmap(), s.person!!.asImageBitmap(), s.outline!!.asImageBitmap())
        var ui by mutableStateOf(CameraUi(GuideView(Phase.IDLE, Hint.POINT, 1f), zoomRange = 0.6f..10f, ghost = ghost))
        var cameras = 0
        rule.show {
            CameraScreen(ui, CameraActions(ghost = { ui = ui.copy(ghost = it) }, solo = { ui = ui.copy(solo = if (ui.solo == null) SoloView("Linke Hand höher", 0, 3) else null) })) {
                androidx.compose.runtime.LaunchedEffect(Unit) { cameras++ }
                Image(scene.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        rule.onNodeWithText("Stell dich ins Vorbild").assertExists()
        shot("32_vorbild")
        ui = ui.copy(coach = Coach(0.6f, "Linke Hand höher", false))
        rule.onNodeWithContentDescription("Deckkraft").performSemanticsAction(SemanticsActions.SetProgress) { it(0.8f) }
        rule.onNodeWithContentDescription("Vorbild wechseln").tap()
        rule.onNodeWithText("Umriss").tap()
        rule.onNodeWithText("Spiegeln").tap()
        shot("33_umriss")
        assertEquals(Triple(GhostStyle.OUTLINE, true, 0.8f), ui.ghost!!.let { Triple(it.style, it.flip, Math.round(it.strength * 10) / 10f) })
        rule.onNodeWithText("Fertig").tap()
        ui = ui.copy(ghost = ghost.copy(style = GhostStyle.PHOTO), coach = Coach(0.95f, null, true))
        shot("34_passt")
        rule.onNodeWithText("Passt. Abdrücken!").assertExists()
        rule.onNodeWithContentDescription("Allein fotografieren").tap()
        ui = ui.copy(ghost = ghost)
        shot("35_allein")
        ui = ui.copy(solo = SoloView("Halten", 1, 3, 2, 3))
        shot("36_zaehlen")
        assertEquals("Kamera darf beim Umschalten nicht neu starten", 1, cameras)
        rule.onNodeWithText("Aufhören").tap()
        assertNull(ui.solo)
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithContentDescription("Vorbild weglegen").tap()
        assertNull(ui.ghost)
        rule.onNodeWithContentDescription("Ausschnitt suchen").assertExists()
    }

    /** So wie im Video: Foto drueber, Regler darunter, Vorbild links, alles mit dem Daumen. */
    @Test
    fun selfieMitVorbild() {
        rule.mainClock.autoAdvance = false
        val context = rule.activity
        val all = Templates.builtIn(context).filter { it.near }
        val t = all.first { it.portrait?.hands?.isNotEmpty() == true }
        val me = runBlocking { Templates.photo(context, all[3])!! }
        val s = runBlocking { Templates.stencil(context, t)!! }
        val ghost = Ghost(t.title, t.setup, s.photo.asImageBitmap(), s.person!!.asImageBitmap(), s.outline!!.asImageBitmap(), GhostStyle.PHOTO, near = true, id = t.id, tip = t.tip)
        var ui by mutableStateOf(CameraUi(GuideView(Phase.IDLE, Hint.POINT, 1f), zoomRange = 0.8f..4f, front = true, ghost = ghost, poses = all, fitting = true))
        var picked: Template? = null
        var zoomed = 0f
        var fit = false
        var light = false
        rule.show {
            CameraScreen(ui, CameraActions(ghost = { ui = ui.copy(ghost = it) }, pose = { picked = it }, sample = { Templates.photo(context, it) }, flash = { light = true }, zoom = { zoomed = it }, fit = { fit = true })) {
                Image(me.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        rule.onNodeWithText("Komm mit dem Gesicht ins Bild").assertExists()
        ui = ui.copy(coach = Coach(0.5f, "Gesicht weiter nach links", false))
        // Der Zoom folgt dem Gesicht, von Hand geht es trotzdem
        ui = ui.copy(view = ui.view.copy(zoom = 1.8f))
        shot("38_selfie")
        rule.onNodeWithText("Auto").assertIsSelected()
        rule.onNodeWithText("5").assertDoesNotExist()
        rule.onNodeWithText("3").tap()
        assertEquals(3f, zoomed)
        ui = ui.copy(fitting = false)
        rule.onNodeWithText("Auto").tap()
        assertTrue(fit)
        rule.onNodeWithContentDescription("Vorbild ausblenden").tap()
        assertEquals(0f, ui.ghost!!.strength)
        rule.onNodeWithContentDescription("Vorbild ganz zeigen").tap()
        assertEquals(1f, ui.ghost!!.strength)
        ui = ui.copy(ghost = ghost)
        rule.onNodeWithContentDescription("Vorbild wechseln").tap()
        repeat(8) { rule.mainClock.advanceTimeBy(100); rule.waitForIdle(); Thread.sleep(30) }
        shot("39_wechseln")
        rule.onNodeWithContentDescription(all[1].title).tap()
        assertEquals(all[1], picked)
        rule.onNodeWithContentDescription("Blitz vom Bildschirm").tap()
        assertTrue(light)
        ui = ui.copy(glow = true)
        shot("39b_blitz")
        // Solange es leuchtet, sieht man die Knoepfe nicht, also duerfen sie auch nichts tun
        light = false
        rule.onNodeWithContentDescription("Blitz vom Bildschirm").performTouchInput { click() }
        assertFalse(light)
        // Beide Haende im Bild: Das Handy muss lehnen
        ui = ui.copy(glow = false, ghost = ghost.copy(both = true))
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Vorbild wechseln").tap()
        rule.onNodeWithText("Handy anlehnen, 5 Sekunden Timer").assertExists()
        shot("39c_anlehnen")
        ui = ui.copy(ghost = ghost.copy(mirror = true))
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Allein fotografieren").assertDoesNotExist()
    }

    @Test
    fun auswahlNachDerSitzung() {
        val context = rule.activity
        val all = Templates.builtIn(context).take(9)
        val shots = runBlocking { all.map { SoloShot(File("x"), Templates.photo(context, it)!!, null) } }
        val varied = shots.mapIndexed { i, s -> SoloShot(s.file, s.image, null, picked = i < 4) }
        var list by mutableStateOf(emptyList<SoloShot>())
        var kept: List<SoloShot>? = null
        var again = false
        rule.mainClock.autoAdvance = false
        rule.show { PickScreen(list, false, { kept = it }, { again = true }, {}) }
        rule.onNodeWithText("Ich lege die schärfsten nach vorn …").assertExists()
        list = shots
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithContentDescription("Kleines Bild 3").tap()
        rule.mainClock.advanceTimeBy(1500)
        rule.onNodeWithText("Dieses auch nehmen").tap()
        shot("37_auswahl")
        rule.onNodeWithText("2 behalten").tap()
        assertEquals(listOf(shots[0], shots[2]), kept)
        rule.onNodeWithText("Noch mal").tap()
        rule.mainClock.advanceTimeBy(400)
        assertFalse("fragt erst nach", again)
        rule.onNodeWithText("Wegwerfen").tap()
        assertTrue(again)
        rule.mainClock.advanceTimeBy(400)
        assertTrue(rule.onAllNodesWithText("Alle Bilder wegwerfen?").fetchSemanticsNodes().isEmpty())
        // Nach dem Shooting sind mehrere verschiedene schon gewählt
        list = varied
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1500)
        rule.onNodeWithText("behalten", substring = true).assertTextEquals("4 behalten")
    }
}
