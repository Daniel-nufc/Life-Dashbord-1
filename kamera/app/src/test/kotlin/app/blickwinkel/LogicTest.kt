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
        assertTrue("Der erste Filter der App ist kein Schritt", Steps(a).quiet(b).past.isEmpty())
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
        assertTrue("Collage" in pickHint(5) && "Feed" in pickHint(10) && "Beitrag" in pickHint(11))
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
        assertFalse("Die App sucht sich keinen anderen Filter mehr aus", Library.isNew(context, uri(3)))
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
    fun nurEinAuftragUndNieZweimalDasselbe() {
        val said = mutableListOf<String>()
        var made = 0
        val out = Delivery(context, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), { _, t -> said += t })
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        fun save(what: String, wait: Boolean = false) {
            out.save(what) { if (wait) gate.await(); made++; Errands.SAVED }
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
        out.share { throw OutOfMemoryError() }
        assertEquals(Errands.NO_MEMORY, said.last())
        assertFalse(out.busy)
    }

    @Test
    fun spaeteVerkleinerungSagtWasVerlorenGeht() {
        assertEquals("12 statt 50 Megapixel", Refresher.Saved(Uri.EMPTY, 1, 12_200_000, 50_100_000).loss)
        assertNull(Refresher.Saved(Uri.EMPTY, 1, 12_000_000, 12_200_000).loss)
        assertNull(Refresher.Saved(Uri.EMPTY, 1).loss)
        assertEquals(Date(0), Date(0))
    }
}
