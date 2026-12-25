package app.blickwinkel

import android.content.pm.ProviderInfo
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Format
import java.io.File
import org.junit.Assert.assertEquals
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
        assertTrue(Treasures.load(context).isEmpty())
        val t = treasure(1, 5, 0.8f)
        Treasures.note(context, uri(1), t)
        Treasures.note(context, uri(2), null)
        Treasures.note(context, uri(3), treasure(3, 9, 0.7f))
        Treasures.note(context, uri(3), null)
        assertEquals(mapOf(uri(1) to t, uri(2) to null, uri(3) to null), Treasures.load(context))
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
        assertEquals(mapOf(uri(1) to t), Treasures.load(context))
        gallery.version = null
        assertEquals("Weiß es gerade nicht", mapOf(uri(1) to t), Treasures.load(context))
        gallery.version = "1400:neu"
        assertTrue(Treasures.load(context).isEmpty())
        assertTrue("und beim nächsten Mal auch", Treasures.load(context).isEmpty())
    }

    @Test
    fun `abgebrochene Zeile schadet nicht`() {
        val t = treasure(1, 5, 0.8f)
        assertEquals(mapOf(uri(1) to t, uri(2) to null), Treasures.parse(listOf(Treasures.line(uri(1), t), "${uri(2)}\t123\t0.", "")))
    }

    @Test
    fun `die schoensten zuerst und jeder Augenblick nur einmal`() {
        val all = listOf(treasure(1, 0, 0.71f), null, treasure(2, 1, 0.80f), treasure(3, 60, 0.75f))
        assertEquals(listOf(uri(2), uri(3)), Treasures.best(all).map { it.uri })
    }
}
