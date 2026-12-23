package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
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
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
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
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Tip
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
        ui = ui.copy(view = v, motif = Motif.HORIZON, hasMore = true, tip = Tip.TURN_TO_LIGHT)
        shot("3_fuehren")
        shown = crop(target)
        ui = ui.copy(view = GuideView(Phase.READY, Hint.READY, 2.8f, 0.02f, 0.03f, 1f, 1f, 0.3f))
        shot("4_bereit")
        ui = ui.copy(view = GuideView(Phase.IDLE, Hint.LOOK_AROUND, 1f), hasMore = false)
        shot("8_weiter")
        ui = ui.copy(tour = TourView(3, listOf("Adventskranz", "Lampe", "Pflanze")), tip = null)
        shot("9_rundum")
        rule.onNodeWithText("Adventskranz · Lampe · Pflanze").assertExists()
        ui = ui.copy(tour = null, name = "Adventskranz", motif = Motif.DECOR, view = v)
        shot("9_kranz")
    }

    @Test
    fun hilfslinien() {
        rule.mainClock.autoAdvance = false
        val lines = Lines.guiding(Lines.find(PhotoStore.rgb(Bitmap.createScaledBitmap(photo, 300, 400, true))))
        var ui by mutableStateOf(CameraUi(GuideView(Phase.GUIDING, Hint.LEFT, 1f, 0f, 0f, 0.9f, 1f), lines = lines, heart = 0.7f to 0.7f))
        rule.setContent {
            CameraScreen(ui, CameraActions(grid = { ui = ui.copy(grid = ui.grid.next()) })) { Image(photo.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        rule.mainClock.advanceTimeBy(200)
        ui = ui.copy(view = GuideView(Phase.READY, Hint.READY, 1f, 0f, 0f, 1f, 1f))
        rule.mainClock.advanceTimeBy(1800)
        for (g in Grid.entries) {
            assertEquals(g, ui.grid)
            shot("50_linien_${g.name.lowercase()}")
            rule.onNodeWithContentDescription("Hilfslinien").performClick()
            rule.mainClock.advanceTimeBy(100)
            rule.onNodeWithText(g.next().title).assertExists()
            rule.mainClock.advanceTimeBy(1700)
            rule.onNodeWithText(g.next().title).assertDoesNotExist()
        }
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
    fun ergebnis() {
        val looks = runBlocking { Look.entries.associateWith { PhotoStore.applyLook(Bitmap.createScaledBitmap(photo, 200, 266, true), it) } }
        val room = Darkroom(photo, Tilt(3f, 2f, 0.541f, 0.721f), info)
        var edit by mutableStateOf(Edit())
        var shown by mutableStateOf(runBlocking { room.render(edit) })
        val ready = withAuto(looksFor(Mood.SKY)).mapIndexed { i, (l, a) -> Proposal(l, a, Format.POST, 0f, 0.5f, if (i % 2 == 0) 1f else 1.4f) }
            .map { it to runBlocking { PhotoStore.applyLook(PhotoStore.cut(Bitmap.createScaledBitmap(photo, 300, 400, true), Edit().with(it)), it.look, it.amount) } }
        var versions by mutableStateOf<List<Pair<Proposal, Bitmap>>?>(null)
        var plain by mutableStateOf(runBlocking { room.before(edit) })
        rule.setContent { ResultScreen(shown, plain, looks, versions, edit, true, false, "Erkannt: Himmel", { edit = it }, ResultActions()) }
        fun next(name: String) {
            shown = runBlocking { room.render(edit) }
            plain = runBlocking { room.before(edit) }
            assertEquals("Vorher und Nachher liegen genau übereinander", shown.width to shown.height, plain.width to plain.height)
            shot(name)
        }
        // Strich ganz nach links: nur das fertige Foto ist zu sehen
        shot("29_wischer")
        rule.onNodeWithText("Vorher").assertExists()
        rule.onNodeWithText("Nachher").assertExists()
        rule.onNodeWithContentDescription("Vorher und Nachher").performTouchInput { down(center); moveBy(Offset(-width * 0.3f, 0f)); moveBy(Offset(-width * 0.19f, 0f)); up() }
        rule.onNodeWithText("Vorher").assertDoesNotExist()
        rule.onNodeWithText("Ich mache dir fertige Versionen …").assertExists()
        versions = ready
        // Auto ganz vorne, die Empfehlung direkt daneben mit Markierung
        fun left(t: String) = rule.onNodeWithText(t).fetchSemanticsNode().boundsInRoot.left
        assertTrue(left("Auto") < left("Leuchtend") && left("Leuchtend") < left("Kino"))
        assertTrue(left("Tipp") > left("Auto"))
        shot("28_auto")
        rule.onNodeWithText("Auto").performClick()
        assertEquals(Look.AUTO, edit.look)
        rule.onNodeWithText("Dia").performScrollTo().performClick()
        assertTrue(edit.matches(ready[3].first))
        next("30_fertig")
        assertEquals(Format.POST.ratio, shown.width.toFloat() / shown.height, 0.01f)
        edit = Edit()
        rule.onNodeWithText("Filter").performClick()
        next("5_filter")
        rule.onNodeWithText("Gold").performScrollTo().performClick()
        assertEquals(Look.GOLD, edit.look)

        rule.onNodeWithText("Licht").performClick()
        rule.onNodeWithText("Schatten").performClick()
        rule.onNodeWithContentDescription("Schatten").performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        assertEquals(0.5f, edit.tune[Knob.SHADOWS], 0.02f)
        next("6_licht")
        rule.onNodeWithText("Kurve").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Kurve").performTouchInput {
            down(Offset(width * 0.25f, height * 0.75f)); moveBy(Offset(0f, height * 0.08f)); moveBy(Offset(0f, height * 0.04f)); up()
        }
        assertTrue(edit.tune.curve[1] < 0.2f)
        next("7_kurve")

        rule.onNodeWithText("Farbe").performClick()
        rule.onNodeWithText("Mischer").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Blau").performClick()
        rule.onNodeWithContentDescription("Sättigung").performSemanticsAction(SemanticsActions.SetProgress) { it(-0.6f) }
        assertEquals(-0.6f, edit.tune.mix.getValue(MixColor.BLUE).saturation, 0.02f)
        next("8_mischer")

        rule.onNodeWithText("Effekte").performClick()
        rule.onNodeWithText("Lichtleck").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Lichtleck").performSemanticsAction(SemanticsActions.SetProgress) { it(0.7f) }
        next("9_effekte")

        rule.onNodeWithText("Schnitt").performScrollTo().performClick()
        rule.onNodeWithText("Gerade").performClick()
        assertEquals(false, edit.straight)
        rule.onNodeWithText("1:1").performClick()
        next("10_zuschnitt")
        assertEquals(shown.width, shown.height)

        rule.onNodeWithText("Rahmen").performScrollTo().performClick()
        rule.onNodeWithText("Datum aufs Foto").performClick()
        rule.onNodeWithText("Papier").performClick()
        assertEquals(Border.PAPER, edit.border)
        next("11_rahmen")
        rule.onNodeWithText("Story 9:16").performScrollTo().performClick()
        next("12_story")
        assertEquals(1080 to 1920, shown.width to shown.height)
        assertEquals(edit, Edit.decode(edit.encode()))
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
        assertEquals("Der eigene Ausschnitt bleibt", Edit(Look.WALD, 0.8f, format = Format.SQUARE, cropX = 0.3f), e)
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
        assertTrue(PhotoStore.sharpnessOf(file(big)) > PhotoStore.sharpnessOf(file(soft)))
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
    fun posen() {
        assertEquals(POSES.size, POSES.map { it.title }.distinct().size)
        rule.setContent {
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF335544))) { POSES.forEach { PoseIcon(it, false, androidx.compose.ui.graphics.Color.White, Modifier.size(60.dp, 84.dp)) } }
        }
        shot("posen")
    }

    @Test
    fun kameraWerkzeuge() {
        var ui by mutableStateOf(CameraUi(GuideView(Phase.IDLE, Hint.HOLD_STILL, 1f), zoomRange = 0.6f..10f, limits = ProLimits(50f..3200f, 1e5f..5e8f, true)))
        rule.mainClock.autoAdvance = false // vor setContent, sonst verschluckt die Test-Uhr Klicks
        rule.setContent {
            CameraScreen(ui, CameraActions(format = { ui = ui.copy(format = it) }, pro = { ui = ui.copy(pro = it) }, flipCamera = { ui = ui.copy(front = !ui.front) })) {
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
        rule.onNodeWithContentDescription("Posen").tap()
        rule.onNodeWithText("Arme verschränkt").tap()
        rule.onNodeWithText("Kinn leicht runter, Schultern locker").assertExists()
        shot("20_posen")
        rule.onNodeWithContentDescription("Profi").tap()
        rule.onNodeWithText("ISO Auto").tap()
        rule.onNodeWithContentDescription("ISO").performSemanticsAction(SemanticsActions.SetProgress) { it(kotlin.math.ln(800f)) }
        assertEquals(800f, ui.pro.iso!!.toFloat(), 12f)
        rule.onNodeWithText("RAW").tap()
        assertTrue(ui.pro.raw)
        shot("21_profi")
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
        rule.setContent {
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
        assertEquals("Blickwinkel_20261222_101500.dng", Library.rawName("Blickwinkel_20261222_101500.jpg"))
        val uri = android.net.Uri.parse("content://media/picker/1")
        val e = Edit(look = Look.KINO, tune = Tune().with(Knob.GRAIN, 0.3f), format = Format.POST)
        Library.import(context, uri)
        Library.saveEdit(context, uri, e)
        assertEquals(e, Library.edit(context, uri))
        assertEquals(listOf(uri), runBlocking { Library.all(context) }.map { it.uri })
        runBlocking { Library.remove(context, Library.all(context).single()) }
        assertEquals(Edit(), Library.edit(context, uri))
        assertEquals(Edit(), Edit.decode("{}"))
        assertNull(Edit.decode("kaputt"))

        val looks = runBlocking { listOf(Look.AUTO, Look.GOLD, Look.KINO, Look.NOIR, Look.DIA, Look.NACHTFILM, Look.PORTRAET).map { PhotoStore.applyLook(Bitmap.createScaledBitmap(photo, 240, 320, true), it) } }
        val shots = looks.indices.map { Shot(android.net.Uri.parse("content://x/$it"), it.toLong(), it == 2) }
        var opened: Shot? = null
        var deleted: Shot? = null
        rule.setContent { LibraryScreen(shots, { looks[shots.indexOf(it)] }, { opened = it }, { deleted = it }, {}, {}) }
        shot("22_bibliothek")
        rule.onAllNodesWithContentDescription("Foto")[1].performClick()
        assertEquals(shots[1], opened)
        rule.onAllNodesWithContentDescription("Foto")[2].performTouchInput { longClick() }
        assertNull("Löschen fragt erst nach", deleted)
        rule.onNodeWithText("Entfernen").performClick()
        assertEquals(shots[2], deleted)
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
