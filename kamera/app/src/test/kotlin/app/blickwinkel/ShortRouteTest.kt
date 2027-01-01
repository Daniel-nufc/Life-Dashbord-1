package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Critic
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.RgbImage
import app.blickwinkel.composer.Roll
import app.blickwinkel.composer.Strip
import app.blickwinkel.composer.Yuv
import java.io.File
import java.io.IOException
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Kurzfilm, von den gewählten Videos bis zur Vorschau. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class ShortRouteTest {
    @get:Rule(order = -1)
    val screen = ScreenRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val photo: Bitmap by lazy { BitmapFactory.decodeFile(System.getProperty("photo")) }

    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(500)
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        File(System.getProperty("screenshots.dir")!!).apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.layoutCheck(name)
    }

    /** Ein Schwenk über das Testfoto, leicht aus der Hand. [part]: wo im Foto. */
    private inner class Wander(private val part: Float, override val seconds: Float = 6f, override val loud: Boolean = true, private val dark: Boolean = false) : Recording {
        override val width = 480
        override val height = 270
        override val fps = 15f
        private val big = Bitmap.createScaledBitmap(photo, 560, 560 * photo.height / photo.width, true).let { b -> RgbImage(b.width, b.height, IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }) }
        @Volatile var open = 0
        @Volatile var opened = 0

        override fun from(second: Float) = object : Roll {
            private var n = floor(second * fps + 0.01f).toInt() - 1
            init { open++; opened++ }
            override fun next() = (++n / fps).takeIf { it < seconds }
            override fun picture(): Yuv {
                val dx = (30 + 3 * n / fps + 2 * sin(n * 1.3f)).toInt()
                val dy = (part * (big.height - 290) + 8 + 2 * sin(n * 1.7f)).toInt()
                fun at(x: Int, y: Int) = big.pixels[(y + dy) * big.width + x + dx].let { if (dark) it ushr 5 and 0x070707 else it }
                val y = ByteArray(width * height) { Film.luma(at(it % width, it / width)) }
                val u = ByteArray(width * height / 4) { at(it % 240 * 2, it / 240 * 2).let { p -> Film.blueness(4 * (p shr 16 and 255), 4 * (p shr 8 and 255), 4 * (p and 255)) } }
                val v = ByteArray(width * height / 4) { at(it % 240 * 2, it / 240 * 2).let { p -> Film.redness(4 * (p shr 16 and 255), 4 * (p shr 8 and 255), 4 * (p and 255)) } }
                return Yuv(width, height, y, width, u, v, 240, 1)
            }
            override fun close() { open-- }
        }
        override fun sound(from: Float, count: Int) = ShortArray(2 * count) { 100 }
        override fun close() = Unit
    }

    private val critic = object : Critic {
        override fun strip(img: RgbImage, star: Frame?) = Strip.plain(Frame(0.34f, 0f, 0.316f, 1f), 0f)
        override fun roles(img: RgbImage) = emptyList<app.blickwinkel.composer.Role>()
    }

    private fun ready() = rule.await(90_000) { rule.onAllNodes(hasText("Sekunden. Stelle antippen", substring = true)).fetchSemanticsNodes().isNotEmpty() && rule.onAllNodes(hasText("Speichern") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    private val takes get() = rule.onAllNodes(hasContentDescription("Stelle", substring = true)).fetchSemanticsNodes().size

    @Test
    fun `Videos werden zum Film, Stellen lassen sich weglassen`() {
        val said = mutableListOf<String>()
        val films = listOf(Wander(0.1f), null, Wander(0.5f), Wander(0.9f, loud = false))
        var scale by mutableStateOf(1f)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                BlickwinkelTheme {
                    ShortRoute({ critic }, { _, u -> films[u.lastPathSegment!!.toInt()] ?: throw IOException("kaputt") }, { _, all -> all.map { 100L - it.lastPathSegment!!.toInt() } }, { _, t -> said += t }, films.indices.map { Uri.parse("content://film/$it") }) {}
                }
            }
        }
        ready()
        assertEquals(listOf("Ein Video lässt sich nicht lesen, ich nehme die anderen."), said)
        // Zuletzt gewählt, aber zuerst aufgenommen
        rule.onNodeWithContentDescription("Stelle 1, Video 1", substring = true).assertIsOn()
        val before = takes
        assertTrue("$before", before >= 3)
        shot("100_kurzfilm")
        rule.onNodeWithContentDescription("Stelle 1,", substring = true).performClick()
        rule.waitForIdle()
        ready()
        rule.onNodeWithContentDescription("Stelle 1,", substring = true).assertIsOff()
        rule.onNodeWithText("Ton").performClick()
        rule.onNodeWithText("Zügig").performClick()
        rule.waitForIdle()
        ready()
        rule.onNodeWithContentDescription("Stelle 1,", substring = true).assertIsOn()
        rule.onNodeWithText("Original").performScrollTo().performClick()
        rule.waitForIdle()
        scale = 1.6f
        rule.waitForIdle()
        shot("101_kurzfilm_gross")
        assertEquals("alles wieder zu", 0, films.filterNotNull().sumOf { it.open })
        // Alle bis auf eine weg: Die letzte bleibt
        val all = takes
        for (i in 1..all) rule.onNodeWithContentDescription("Stelle $i,", substring = true).let { n -> if (runCatching { n.assertIsOn() }.isSuccess) n.performScrollTo().performClick(); rule.waitForIdle() }
        assertEquals("Eine Stelle muss bleiben.", said.last())
    }

    @Test
    fun `eine kaputte Stelle faellt weg, der Rest bleibt, und Ruhig bleibt derselbe Film`() {
        val said = mutableListOf<String>()
        val good = Wander(0.2f)
        // Lässt sich ansehen, aber nicht schneiden
        val bad = object : Recording by Wander(0.8f) {
            private val inner = Wander(0.8f)
            override fun from(second: Float): Roll = if (Throwable().stackTrace.any { it.methodName == "plan" }) throw IOException("Dekoder hängt") else inner.from(second)
        }
        rule.setContent { BlickwinkelTheme { ShortRoute({ critic }, { _, u -> if (u.lastPathSegment == "0") good else bad }, { _, a -> a.map { null } }, { _, t -> said += t }, List(2) { Uri.parse("content://film/$it") }) {} } }
        ready()
        assertTrue("$said", said.isNotEmpty() && said.all { "nicht schneiden" in it && "lasse" in it })
        assertTrue("steht im Bericht", "Dekoder hängt" in Journal(rule.activity).report("1"))
        val opened = good.opened
        rule.onNodeWithText("Zügig").performClick()
        rule.waitForIdle()
        ready()
        val more = good.opened
        assertTrue(more > opened)
        // Zurück zu Ruhig: Alles ist noch da, nichts wird neu gerechnet
        rule.onNodeWithText("Ruhig").performClick()
        rule.waitForIdle()
        ready()
        assertEquals(more, good.opened)
    }

    @Test
    fun `klare Absagen, und danach geht es von vorn los`() {
        val said = mutableListOf<String>()
        var turn by mutableStateOf(0)
        var film: Recording? = null
        rule.setContent {
            BlickwinkelTheme { key(turn) { ShortRoute({ critic }, { _, _ -> film ?: throw IOException("kaputt") }, { _, a -> a.map { null } }, { _, t -> said += t }, listOf(Uri.parse("content://film/0"))) {} } }
        }
        rule.await(20_000) { said.size == 1 }
        assertTrue(said.last(), "lassen sich nicht lesen" in said.last())
        rule.onNodeWithText("Videos wählen").assertExists()
        shot("102_kurzfilm_start")
        film = Wander(0.5f, seconds = 0.8f)
        turn = 1
        rule.waitForIdle()
        runCatching { rule.await(20_000) { said.size == 2 } }.onFailure { error("$said") }
        assertTrue(said.last(), "zu kurz" in said.last())
        film = Wander(0.5f, dark = true)
        turn = 2
        rule.waitForIdle()
        rule.await(40_000) { said.size == 3 }
        assertTrue(said.last(), "keine gute Stelle" in said.last())
    }

    @Test
    fun `Warteseite und Start mit grosser Schrift`() {
        var page by mutableStateOf(0)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                BlickwinkelTheme { if (page == 0) ShortStart({}, {}) else ShortWait("Ich sehe mir die Videos an, 43 %", 0.43f) {} }
            }
        }
        shot("103_kurzfilm_start_gross")
        page = 1
        rule.waitForIdle()
        shot("104_kurzfilm_warten")
    }

    @Test
    fun `das fertige Bild ist dasselbe wie in der Vorschau, nur schaerfer`() {
        val tape = Wander(0.5f)
        val cutter = app.blickwinkel.composer.Cutter(critic)
        val scan = cutter.scan(tape, 9f)
        val takes = cutter.takes(listOf(scan), listOf(tape), app.blickwinkel.composer.Cutter.Pace.QUICK).chosen
        val scenes = takes.map { Scene.of(cutter.plan(tape, it), listOf(tape), 30) {} }
        val film = object {
            val f = ShortFilm(scenes, listOf(tape), 30, app.blickwinkel.composer.Toning.of(app.blickwinkel.composer.Look.KINO, 0.8f, takes.map { it.image }), true)
        }.f
        val page = Bitmap.createBitmap(film.width, film.height, Bitmap.Config.ARGB_8888)
        val px = IntArray(film.width * film.height)
        for (n in listOf(0, 20, (film.seconds * 30).toInt() - 1)) {
            film.draw(Canvas(page), n / 30f)
            film.fill(n, px)
            var sum = 0L
            for (i in px.indices step 997) sum += kotlin.math.abs((px[i] shr 8 and 255) - (page.getPixel(i % film.width, i / film.width) shr 8 and 255))
            assertTrue("Bild $n: ${sum * 997f / px.size}", sum * 997f / px.size < 9)
        }
        film.done()
        assertEquals(0, tape.open)
        // Neu geschnitten ist es derselbe Film, mit anderem Filter nicht
        fun film(look: app.blickwinkel.composer.Look) = ShortFilm(takes.map { Scene.of(cutter.plan(tape, it), listOf(tape), 30) {} }, listOf(tape), 30, app.blickwinkel.composer.Toning.of(look, 0.8f, emptyList()), true, look)
        assertEquals(film(app.blickwinkel.composer.Look.KINO).key, film(app.blickwinkel.composer.Look.KINO).key)
        assertTrue(film(app.blickwinkel.composer.Look.KINO).key != film(app.blickwinkel.composer.Look.AUTO).key)
        assertEquals((film.seconds * 48_000).toInt(), film.sound()!!.size / 2, 2)
    }

    private fun assertEquals(a: Int, b: Int, by: Int) = assertTrue("$a $b", kotlin.math.abs(a - b) <= max(by, 0))
}
