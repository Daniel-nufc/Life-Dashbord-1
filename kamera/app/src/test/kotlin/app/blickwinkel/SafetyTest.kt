package app.blickwinkel

import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Palette
import app.blickwinkel.composer.Tilt
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver

/** Was über Jahre schiefgehen kann: neue Nummern, neues Handy, voller Speicher, Absturz beim Start. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SafetyTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private val context get() = rule.activity.applicationContext
    private val gallery = FakeGallery()

    private fun uri(id: Long) = Uri.parse("content://media/external/images/media/$id")

    private fun add(id: Long, name: String, size: Int = 100 + name.length) {
        val f = File(context.cacheDir, name)
        f.writeBytes(ByteArray(size))
        gallery.items += FakeGallery.Item(id, f, "Pictures/Blickwinkel/", 1)
    }

    private fun register() {
        shadowOf(rule.activity.application).grantPermissions(*Gallery.permissions)
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, gallery.apply { attachInfo(rule.activity, ProviderInfo().apply { authority = MediaStore.AUTHORITY }) })
    }

    private fun palette() = Palette.of(PhotoStore.rgb(Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF804020.toInt()) }))

    private fun layers() = Layers(4, 4, FloatArray(16) { 0.5f }, 0f..0.2f, true, FloatArray(16) { 1f }, FloatArray(16))

    @After
    fun aufraeumen() = Starts.forget()

    @Test
    fun `neu nummeriert, alles bleibt beim richtigen Foto`() {
        register()
        gallery.version = "1:alt"
        add(1, "Blickwinkel_20260101_100000.jpg")
        add(2, "Blickwinkel_20260102_1000001.jpg")
        add(3, "Blickwinkel_20260103_10000022.jpg")
        val spot = Spot("abc", Frame(0f, 0f, 0.1f, 0.1f))
        Library.saveEdit(context, uri(1), Edit(look = Look.KINO, blur = 0.5f, spots = listOf(spot)))
        Library.chosen(context, uri(1))
        Library.saved(context, uri(1), Edit(look = Look.KINO), uri(2))
        Library.saveEdit(context, uri(3), Edit(look = Look.KLAR))
        Library.saveEdit(context, Uri.parse("content://fremd/7"), Edit(look = Look.LEUCHTEND))
        val own = Library.addFilter(context, palette())
        PhotoStore.rememberTilt(context, uri(1), Tilt.unknown(3000, 4000))
        DepthStore.save(context, uri(1), layers(), listOf(spot))
        val piece = context.filesDir.resolve("geputzt/${Moving.name(uri(1).toString())}/abc").apply { parentFile!!.mkdirs(); writeText("stück") }
        Treasures.load(context)
        Treasures.note(context, uri(2), Treasure(uri(2), 5, 0.9f, "Lampe", Edit()))
        Treasures.like(context, uri(2), true)
        Moving.check(context)
        assertEquals("Beim ersten Mal bleibt alles", Look.KINO, Library.edit(context, uri(1)).look)
        Moving.remember(context)

        // Neue Nummern, und die 1 gehört jetzt einem anderen Bild. Eines hat Android noch nicht wieder gefunden
        val (a, b, c) = gallery.items.toList()
        gallery.items.clear()
        gallery.items += FakeGallery.Item(1, b.file, b.folder, 1)
        gallery.items += FakeGallery.Item(50, a.file, a.folder, 1)
        gallery.version = "1:neu"
        Moving.check(context)
        assertEquals(Edit(), Library.edit(context, uri(1)))
        assertEquals(Look.KINO, Library.edit(context, uri(50)).look)
        assertFalse(Library.isNew(context, uri(50)))
        assertTrue(runBlocking { Library.isSaved(context, uri(50), Edit(look = Look.KINO)) })
        assertEquals("Fremde Adressen bleiben", Look.LEUCHTEND, Library.edit(context, Uri.parse("content://fremd/7")).look)
        assertEquals(listOf(own), Library.filters(context))
        assertNull(PhotoStore.tiltOf(context, uri(1)))
        assertNotNull(PhotoStore.tiltOf(context, uri(50)))
        assertNotNull("Die Unschärfe klappt weiter", DepthStore.load(context, uri(50), listOf(spot)))
        assertNull(DepthStore.load(context, uri(1), listOf(spot)))
        assertFalse(piece.exists())
        assertEquals("stück", context.filesDir.resolve("geputzt/${Moving.name(uri(50).toString())}/abc").readText())
        assertEquals("Lampe", Treasures.load(context).found[uri(1)]?.title)
        assertEquals(setOf(uri(1)), Treasures.load(context).liked)

        // Das fehlende taucht später auf und bekommt seine Bearbeitung doch noch
        Library.saveEdit(context, uri(50), Edit(look = Look.LEUCHTEND))
        gallery.items += FakeGallery.Item(60, c.file, c.folder, 1)
        Moving.check(context)
        Moving.settle(context)
        assertEquals(Look.KLAR, Library.edit(context, uri(60)).look)
        assertEquals("Neueres wird nicht überschrieben", Look.LEUCHTEND, Library.edit(context, uri(50)).look)
        assertTrue("Fertig umgezogen", context.filesDir.listFiles()!!.none { it.name.startsWith("umzug") })
    }

    @Test
    fun `Umzug scheitert, nichts geht verloren`() {
        register()
        gallery.version = "1:alt"
        add(1, "Blickwinkel_20260101_100000.jpg")
        Library.saveEdit(context, uri(1), Edit(look = Look.KINO))
        Moving.remember(context)
        val a = gallery.items.removeAt(0)
        gallery.items += FakeGallery.Item(9, a.file, a.folder, 1)
        gallery.version = "1:neu"
        // Kein Platz: Die Ablage lässt sich nicht schreiben
        val block = context.filesDir.resolve("umzug-neu").apply { mkdirs() }.resolve("voll").apply { writeText("x") }
        Moving.check(context)
        assertFalse(Moving.settled(context))
        Moving.remember(context)
        assertEquals("Die alte Zuordnung bleibt", "alt", context.filesDir.resolve("namen.txt").readLines()[0])
        // Beim Aufräumen klappt es dann
        block.delete()
        block.parentFile!!.delete()
        runBlocking { Library.sweep(context) }
        assertTrue(Moving.settled(context))
        assertEquals(Look.KINO, Library.edit(context, uri(9)).look)
        assertEquals(Edit(), Library.edit(context, uri(1)))
    }

    @Test
    fun `Schaetze warten auch ohne Bearbeitungen, Entferntes bleibt weg`() {
        register()
        gallery.version = "1:alt"
        add(1, "a.jpg")
        add(2, "bb.jpg")
        Library.import(context, uri(1))
        Library.saveEdit(context, uri(1), Edit(look = Look.KINO))
        Treasures.load(context)
        Treasures.note(context, uri(2), Treasure(uri(2), 5, 0.9f, "Lampe", Edit()))
        Moving.remember(context)
        val (a, b) = gallery.items.toList()
        gallery.items.clear()
        gallery.items += FakeGallery.Item(11, a.file, a.folder, 1)
        gallery.version = "1:neu"
        Moving.check(context)
        assertTrue(Library.isImported(context, uri(11)))
        runBlocking { Library.remove(context, listOf(Shot(uri(11), 1, true))) }
        gallery.items += FakeGallery.Item(12, b.file, b.folder, 1)
        Moving.settle(context)
        assertEquals("Lampe", Treasures.load(context).found[uri(12)]?.title)
        assertFalse(Library.isImported(context, uri(11)))
        assertTrue(context.filesDir.listFiles()!!.none { it.name.startsWith("umzug") })
    }

    @Test
    fun `mittendrin abgebrochener Umzug geht weiter`() {
        register()
        gallery.version = "1:alt"
        add(1, "Blickwinkel_20260101_100000.jpg")
        Library.saveEdit(context, uri(1), Edit(look = Look.KINO))
        Moving.remember(context)
        // Verpackt war schon, geleert noch nicht
        context.filesDir.resolve("umzug-1.zip").outputStream().use { Backup.pack(context, it, Moving.now(context)!!, inside = true) }
        context.filesDir.resolve("namen.txt").renameTo(context.filesDir.resolve("umzug.leeren"))
        val a = gallery.items.removeAt(0)
        gallery.items += FakeGallery.Item(9, a.file, a.folder, 1)
        gallery.version = "1:neu"
        Moving.check(context)
        assertEquals(Edit(), Library.edit(context, uri(1)))
        Moving.settle(context)
        assertEquals(Look.KINO, Library.edit(context, uri(9)).look)
    }

    @Test
    fun `Sicherung auf einem neuen Handy einlesen`() {
        register()
        add(1, "Blickwinkel_20260101_100000.jpg")
        add(2, "Blickwinkel_20260102_1000001.jpg")
        add(3, "nur_alt.jpg")
        val spot = Spot("abc", Frame(0f, 0f, 0.1f, 0.1f))
        Library.saveEdit(context, uri(1), Edit(look = Look.KINO, spots = listOf(spot)))
        Library.saveEdit(context, uri(2), Edit(look = Look.KLAR))
        Library.saveEdit(context, uri(3), Edit(look = Look.LEUCHTEND))
        Library.addFilter(context, palette())
        context.filesDir.resolve("geputzt/${Moving.name(uri(1).toString())}/abc").apply { parentFile!!.mkdirs(); writeText("stück") }
        context.filesDir.resolve("vorbilder").mkdirs()
        context.filesDir.resolve("vorbilder/eigen-1.txt").writeText("x")
        context.filesDir.resolve("entschieden.txt").writeText("k|${uri(2)}|inhalt|1.0|\nw|${uri(3)}|weg|1.0|\nx|weg\n")
        Treasures.load(context)
        Treasures.note(context, uri(1), Treasure(uri(1), 5, 0.9f, "Lampe", Edit()))
        val prefs = context.getSharedPreferences("camera", 0)
        prefs.edit().putBoolean("onward", true).putInt("timer", 3).putString("grid", "THIRDS").commit()
        val kino = Edit(look = Look.KINO, amount = 0.7f, mood = app.blickwinkel.composer.Mood.GOLDEN)
        Likes.forgetFlair(context)
        repeat(5) { Likes.finished(context, uri(it.toLong()), kino) }
        val out = ByteArrayOutputStream().also { runBlocking { Backup.write(context, it) } }.toByteArray()
        Likes.forgetFlair(context)
        gallery.version = "9:neu"
        Likes.finished(context, uri(1), kino.copy(look = Look.KLAR))

        // Neues Handy: leer, andere Nummern, ein Foto fehlt, eines ist schon anders bearbeitet
        Library.clear(context)
        context.getSharedPreferences("library", 0).edit().clear().commit()
        prefs.edit().clear().putInt("timer", 10).commit()
        context.filesDir.listFiles()!!.forEach { it.deleteRecursively() }
        val (a, b) = gallery.items.toList()
        gallery.items.clear()
        gallery.items += FakeGallery.Item(71, a.file, a.folder, 1)
        gallery.items += FakeGallery.Item(72, b.file, b.folder, 1)
        Library.saveEdit(context, uri(72), Edit(look = Look.LEUCHTEND))
        val r = runBlocking { Backup.read(context, ByteArrayInputStream(out)) }!!
        assertEquals(listOf(1, 1, 1), listOf(r.edits, r.finds, r.lost))
        assertEquals(Look.KINO, Library.edit(context, uri(71)).look)
        assertEquals(Look.LEUCHTEND, Library.edit(context, uri(72)).look)
        assertEquals(1, Library.filters(context).size)
        assertEquals("stück", context.filesDir.resolve("geputzt/${Moving.name(uri(71).toString())}/abc").readText())
        assertEquals("x", context.filesDir.resolve("vorbilder/eigen-1.txt").readText())
        assertEquals(listOf("k|${uri(72)}|inhalt|1.0|"), context.filesDir.resolve("entschieden.txt").readLines().filter { it.isNotEmpty() })
        assertEquals("Lampe", Treasures.load(context).found[uri(71)]?.title)
        assertTrue(prefs.getBoolean("onward", false))
        assertEquals("Was hier schon eingestellt ist, bleibt", 10, prefs.getInt("timer", 0))
        assertEquals("Gelerntes von früher kommt zu dem von hier dazu", 6, Likes.flair(context).count)
        // Zweimal einlesen verdoppelt nichts
        val again = runBlocking { Backup.read(context, ByteArrayInputStream(out)) }!!
        assertEquals(listOf(0, 0), listOf(again.edits, again.finds))
        assertEquals(1, Library.filters(context).size)
        assertEquals(6, Likes.flair(context).count)
    }

    @Test
    fun `fremde Dateien richten nichts an`() {
        register()
        assertNull(runBlocking { Backup.read(context, ByteArrayInputStream("kein Zip".toByteArray())) })
        val evil = ByteArrayOutputStream().also { o ->
            ZipOutputStream(o).use { z -> for (n in listOf("blickwinkel.txt", "namen.txt", "../boese.txt", "geputzt/../../boese.txt", "vorbilder/../boese.txt")) { z.putNextEntry(ZipEntry(n)); z.write("1".toByteArray()); z.closeEntry() } }
        }.toByteArray()
        runBlocking { Backup.read(context, ByteArrayInputStream(evil)) }
        assertTrue(context.dataDir.walk().none { it.name == "boese.txt" })
    }

    @Test
    fun `zwei Abstuerze beim Start, dann einmal sparsam`() {
        repeat(2) { Starts.forget(); Starts.begin(context); assertFalse(Starts.careful) }
        Starts.forget(); Starts.begin(context)
        assertTrue(Starts.careful)
        Starts.well(context)
        // Danach versucht sie es wieder normal, ein weiterer Absturz genügt
        Starts.forget(); Starts.begin(context); assertFalse(Starts.careful)
        Starts.forget(); Starts.begin(context); assertTrue(Starts.careful)
        Starts.well(context)
        Starts.forget(); Starts.begin(context); Starts.well(context)
        repeat(2) { Starts.forget(); Starts.begin(context); assertFalse(Starts.careful) }
    }

    @Test
    fun `Tiefenkarten bleiben klein und alte lesbar`() {
        val old = context.filesDir.resolve("tiefe").apply { mkdirs() }.resolve(Moving.name(uri(1).toString()))
        DataOutputStream(old.outputStream()).use { s -> s.writeInt(2); s.writeInt(1); s.writeFloat(0f); s.writeFloat(1f); s.writeBoolean(true); s.write(byteArrayOf(0, -1)) }
        assertEquals(1f, DepthStore.load(context, uri(1))!!.near[1], 0.01f)
        for (i in 2L..4L) DepthStore.save(context, uri(i), layers())
        val size = context.filesDir.resolve("tiefe/${Moving.name(uri(2).toString())}").length()
        for (i in 1L..4L) context.filesDir.resolve("tiefe/${Moving.name(uri(i).toString())}").setLastModified(i * 100_000)
        // Platz für zwei: Die ältesten gehen, außer ein Foto braucht seine
        DepthStore.trim(context, listOf(uri(2).toString()), size * 2 + 1)
        assertEquals(listOf(false, true, true, true), (1L..4L).map { DepthStore.load(context, uri(it)) != null })
        DepthStore.trim(context, emptyList(), size * 2 + 1)
        assertEquals(listOf(false, false, true, true), (1L..4L).map { DepthStore.load(context, uri(it)) != null })
    }

    @Test
    fun `gerettetes Foto kommt nach, kaputtes stoert nicht jedes Mal`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val solo = context.filesDir.resolve("allein").apply { mkdirs() }
        solo.resolve("1.jpg").writeText("kein Bild")
        solo.resolve("1.jpg.txt").writeText("halb")
        val saved = context.filesDir.resolve("gerettet").apply { mkdirs() }
        val photo = Bitmap.createBitmap(60, 80, Bitmap.Config.ARGB_8888)
        saved.resolve("5.jpg").outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        // Die Galerie nimmt gerade nichts an
        register()
        val engine = CameraEngine(context, scope)
        engine.recover()
        rule.await(30_000) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); solo.listFiles().isNullOrEmpty() }
        rule.await(30_000) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); engine.picks == null }
        assertTrue("Es bleibt liegen", saved.resolve("5.jpg").exists())
        assertNull(engine.lastPhoto)
        gallery.open = true
        // Der erste Versuch läuft vielleicht noch aus
        val end = System.currentTimeMillis() + 25_000
        rule.await(30_000) { if (System.currentTimeMillis() > end) throw AssertionError("Bericht: " + context.filesDir.resolve("tagebuch.txt").readText()); engine.recover(); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); engine.lastPhoto != null && saved.listFiles().isNullOrEmpty() }
        scope.cancel()
    }
}
