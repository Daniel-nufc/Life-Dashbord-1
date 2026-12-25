package app.blickwinkel

import android.content.pm.ProviderInfo
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Format
import java.io.File
import org.junit.Assert.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowContentResolver

@RunWith(AndroidJUnit4::class)
class TreasuresTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun uri(i: Int) = Uri.parse("content://media/external/images/media/$i")
    private fun treasure(i: Int, minute: Int, worth: Float) = Treasure(uri(i), minute * 60_000L, worth, "Laterne", Edit(format = Format.SQUARE, cropX = 0.25f, cropZoom = 2f))

    @Before
    fun leer() { File(context.filesDir, "schaetze.txt").delete() }

    @Test
    fun `gemerkt bleibt nach einem Neustart, auch was leer war oder weg soll`() {
        assertTrue(Treasures.load(context).found.isEmpty())
        val t = treasure(1, 5, 0.8f)
        Treasures.note(context, uri(1), t)
        Treasures.note(context, uri(2), null)
        Treasures.note(context, uri(3), treasure(3, 9, 0.7f))
        Treasures.note(context, uri(3), null)
        assertEquals(mapOf(uri(1) to t, uri(2) to null, uri(3) to null), Treasures.load(context).found)
    }

    @Test
    fun `neue Bilderliste von Android macht alte Funde ungueltig`() {
        val gallery = FakeGallery().apply { version = "1300:abc" }
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, gallery.apply { attachInfo(context, ProviderInfo().apply { authority = MediaStore.AUTHORITY }) })
        val t = treasure(1, 5, 0.8f)
        Treasures.load(context)
        Treasures.note(context, uri(1), t)
        // Nur ein Android-Update: Die Nummern gelten weiter
        gallery.version = "1400:abc"
        assertEquals(mapOf(uri(1) to t), Treasures.load(context).found)
        gallery.version = null
        assertEquals("Weiß es gerade nicht", mapOf(uri(1) to t), Treasures.load(context).found)
        gallery.version = "1400:neu"
        assertTrue(Treasures.load(context).found.isEmpty())
        assertTrue("und beim nächsten Mal auch", Treasures.load(context).found.isEmpty())
    }

    @Test
    fun `abgebrochene Zeile schadet nicht`() {
        val t = treasure(1, 5, 0.8f)
        assertEquals(mapOf(uri(1) to t, uri(2) to null), Treasures.parse(listOf(Treasures.line(uri(1), t), "${uri(2)}\t123\t0.", "")).found)
    }

    @Test
    fun `die schoensten zuerst und jeder Augenblick nur einmal`() {
        val all = listOf(treasure(1, 0, 0.71f), null, treasure(2, 1, 0.80f), treasure(3, 60, 0.75f))
        assertEquals(listOf(uri(2), uri(3)), Treasures.best(all).map { it.uri })
    }

    private fun photo(i: Int, minute: Int) = Media(uri(i), "$i.jpg", "DCIM/", 1, minute * 60_000L, false)

    @Test
    fun `der kurze Blick wird gemerkt, bis genau gesucht ist`() {
        Treasures.load(context)
        Treasures.glanced(context, uri(1), 0.7f)
        Treasures.glanced(context, uri(2), 0.8f)
        Treasures.note(context, uri(2), null)
        val m = Treasures.load(context)
        assertEquals(mapOf(uri(1) to 0.7f), m.glances)
        assertEquals(mapOf(uri(2) to null), m.found)
    }

    @Test
    fun `die besten zuerst, aus jedem Augenblick nur eins`() {
        // Zehn Augenblicke mit je drei Fotos; je höher die Nummer, desto besser. Augenblick 9 enthält nichts
        val photos = (0 until 30).map { photo(it, it / 3 * 60) }
        val dug = mutableListOf<Int>()
        val skipped = mutableListOf<Int>()
        fun number(m: Media) = m.uri.lastPathSegment!!.toInt()
        val seen = mutableListOf<Int>()
        val done = runBlocking {
            Dig(photos, Treasures.Memory(mapOf(uri(0) to null), mapOf(uri(1) to 0.9f))).run(
                look = { all -> all.associateWith { m -> number(m).let { n -> seen += n; if (n < 6) null else n / 100f } } },
                search = { m -> dug += number(m); number(m) < 27 }, skip = { l -> skipped += l.map(::number) }, hot = { false },
            )
        }
        assertTrue(done)
        assertEquals("Jedes einmal kurz, Bekanntes nicht noch mal", (2 until 30).toList(), seen)
        assertEquals(listOf(1, 29, 28, 26, 23, 20, 17, 14, 11, 8), dug)
        assertEquals("27 nach zwei Fehlversuchen, von den anderen das schwächere", (6 until 28).toSet() - dug.toSet(), skipped.toSet())
    }

    @Test
    fun `wird es dem Handy zu warm, geht es danach weiter`() {
        val photos = (0 until 200).map { photo(it, it * 60) }
        var dug = 0
        val dig = Dig(photos, Treasures.Memory())
        val go: suspend () -> Boolean = { dig.run({ all -> all.associateWith { 0.7f } }, { dug++; true }, { }, { dug == 5 }) }
        assertFalse(runBlocking { go() })
        assertEquals(5, dug)
        assertEquals("Zwischen den gründlichen Suchen bleibt es bei wenigen kurzen Blicken", 200 - Dig.FIRST - 5 * Dig.BETWEEN, dig.left)
    }

    @Test
    fun `aufs Handy kopierte Bilder ohne Aufnahmezeit sind kein gemeinsamer Augenblick`() {
        val photos = (0 until 5).map { photo(it, 7).copy(dated = false) }
        var dug = 0
        assertTrue(runBlocking { Dig(photos, Treasures.Memory()).run({ all -> all.associateWith { 0.7f } }, { dug++; dug == 1 }, { }, { false }) })
        assertEquals(5, dug)
        val found = listOf(treasure(1, 7, 0.8f), treasure(2, 7, 0.79f))
        assertEquals(1, Treasures.best(found).size)
        assertEquals(2, Treasures.best(found) { false }.size)
    }
}
