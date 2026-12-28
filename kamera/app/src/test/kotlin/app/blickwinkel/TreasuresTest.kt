package app.blickwinkel

import android.content.pm.ProviderInfo
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Look
import java.io.File
import org.junit.Assert.assertEquals
import kotlinx.coroutines.runBlocking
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

    private fun number(m: Media) = m.uri.lastPathSegment!!.toInt()

    @Test
    fun `die besten zuerst, aus jedem Augenblick nur eins`() {
        // Zehn Augenblicke mit je drei Fotos; je höher die Nummer, desto besser. Augenblick 9 enthält nichts
        val photos = (0 until 30).map { photo(it, it / 3 * 60) }
        val dug = mutableListOf<Int>()
        val skipped = mutableListOf<Int>()
        val seen = mutableListOf<Int>()
        val end = runBlocking {
            Dig(photos, Treasures.Memory(mapOf(uri(0) to null), mapOf(uri(1) to 0.9f))).run(
                look = { all -> all.associateWith { m -> number(m).let { n -> seen += n; if (n < 6) null else n / 100f } } },
                search = { m -> dug += number(m); number(m) < 27 }, skip = { l -> skipped += l.map(::number) },
            )
        }
        assertEquals(Dig.End.ALL, end)
        assertEquals("Jedes einmal kurz, Bekanntes nicht noch mal", (2 until 30).toList(), seen)
        assertEquals(listOf(1, 29, 28, 26, 23, 20, 17, 14, 11, 8), dug.sortedByDescending { if (it == 1) 100 else it })
        assertEquals("Erst ein Überblick, dann das Beste", setOf(1, 29), dug.take(2).toSet())
        assertEquals("27 nach zwei Fehlversuchen, von den anderen das schwächere", (6 until 28).toSet() - dug.toSet(), skipped.toSet())
    }

    @Test
    fun `zwei suchen zugleich, aber nie am selben Augenblick`() {
        val photos = (0 until 20).map { photo(it, it / 4 * 60) }
        val now = mutableListOf<Int>()
        var most = 0
        runBlocking {
            Dig(photos, Treasures.Memory(glances = photos.associate { it.uri to 0.9f })).run(
                look = { emptyMap() },
                search = { m ->
                    assertTrue("Augenblick ${number(m) / 4} doppelt", now.none { it / 4 == number(m) / 4 })
                    now += number(m)
                    most = maxOf(most, now.size)
                    kotlinx.coroutines.delay(5L + number(m) % 3)
                    now -= number(m)
                    false
                },
                skip = { },
            )
        }
        assertEquals(Dig.DIGGERS, most)
    }

    @Test
    fun `wird es dem Handy zu warm, geht es danach weiter`() {
        val photos = (0 until 200).map { photo(it, it * 60) }
        var dug = 0
        val dig = Dig(photos, Treasures.Memory())
        val end = runBlocking { dig.run({ all -> all.associateWith { 0.7f } }, { dug++; true }, { }, { if (dug >= 5) 2 else 1 }) }
        assertEquals(Dig.End.HOT, end)
        assertEquals("Nur noch eins nach dem anderen", 5, dug)
        assertTrue("Der Rest wartet", dig.left > 0)
    }

    @Test
    fun `lohnt es sich nicht mehr, ist Schluss, auf Wunsch geht es weiter`() {
        // Gute Aussichten halten, was sie versprechen, unter 0,7 steckt nichts mehr
        val photos = (0 until 300).map { photo(it, it * 60) }
        fun worth(m: Media) = 0.5f + number(m) / 1000f
        val dug = mutableListOf<Int>()
        val dig = Dig(photos, Treasures.Memory())
        val end = runBlocking { dig.run({ all -> all.associateWith(::worth) }, { m -> dug += number(m); worth(m) >= 0.7f }, { }) }
        assertEquals(Dig.End.ENOUGH, end)
        assertTrue("Alle Guten gefunden", dug.containsAll((200 until 300).toList()))
        assertTrue("Danach nur so lange weiter, bis es sicher ist: ${dug.size}", dug.size < 190)
        assertTrue("${dig.floor}", dig.floor in 0.6f..0.7f)
        // Beim nächsten Mal ist das bekannt, und nichts fängt von vorn an
        val memory = Treasures.Memory(dug.associate { uri(it) to null }, (photos.map(::number) - dug.toSet()).associate { uri(it) to 0.5f + it / 1000f }, floor = dig.floor)
        assertEquals(Dig.End.ENOUGH, runBlocking { Dig(photos, memory).run({ emptyMap() }, { error("lohnt nicht") }, { }) })
        var more = 0
        assertEquals(Dig.End.ALL, runBlocking { Dig(photos, memory, all = true).run({ emptyMap() }, { more++; false }, { }) })
        assertEquals(300, dug.size + more)
    }

    @Test
    fun `kommen die guten spaet, hoert die Suche nicht zu frueh auf`() {
        // Kaum etwas besteht den kurzen Blick, die Sucher graben solange im Schwachen. Das Beste kommt ganz am Ende
        val photos = (0 until 600).map { photo(it, it * 60) }
        fun worth(m: Media) = number(m).let { n -> if (n >= 560) 0.8f + (n % 40) / 400f else if (n % 6 == 0) 0.55f else null }
        val dug = mutableListOf<Int>()
        val floors = mutableListOf<Float>()
        val dig = Dig(photos, Treasures.Memory()) { floors += it }
        runBlocking { dig.run({ all -> kotlinx.coroutines.delay(2); all.associateWith(::worth) }, { m -> kotlinx.coroutines.delay(1); dug += number(m); number(m) >= 560 && number(m) % 3 == 0 }, { }) }
        assertTrue(dug.containsAll((560 until 600).toList()))
        assertTrue("$floors", floors.all { it <= 0.55f })
    }

    @Test
    fun `nach einer Pause zaehlt mit, was vorher schon leer war`() {
        val photos = (0 until 200).map { photo(it, it * 60) }
        val glances = photos.associate { it.uri to 0.6f }
        val lately = mutableListOf<Pair<Float, Boolean>>()
        var dug = 0
        val known = HashMap<Uri, Treasure?>()
        repeat(2) { round -> runBlocking { Dig(photos, Treasures.Memory(known, glances - known.keys), lately = lately).run({ emptyMap() }, { m -> known[m.uri] = null; dug++; false }, { }, { if (round == 0 && dug >= 30) 2 else 1 }) } }
        assertEquals(50, dug)
    }

    @Test
    fun `fuer Verstecktes rueckt kein aehnliches nach`() {
        val all = listOf(treasure(1, 0, 0.9f), treasure(2, 1, 0.8f), treasure(3, 60, 0.7f))
        assertEquals(listOf(uri(3)), Treasures.best(all, setOf(uri(1))).map { it.uri })
        Treasures.load(context)
        Treasures.note(context, uri(1), all[0])
        Treasures.hide(context, uri(1), true)
        assertEquals(setOf(uri(1)), Treasures.load(context).let { m -> assertEquals(all[0], m.found[uri(1)]); m.hidden })
        Treasures.hide(context, uri(1), false)
        assertEquals(emptySet<Uri>(), Treasures.load(context).hidden)
    }

    @Test
    fun `nur angesehen ist noch nicht bearbeitet`() {
        val u = uri(77)
        assertEquals(false, Library.isPlain(context, u))
        Library.import(context, u)
        Library.saveEdit(context, u, Edit(look = Look.ORIGINAL, mood = app.blickwinkel.composer.Mood.GREEN))
        assertTrue(Library.isPlain(context, u))
        Library.saveEdit(context, u, Edit(look = Look.GOLD))
        assertEquals(false, Library.isPlain(context, u))
        // Als Schatz geöffnet und selbst auf Original gestellt: Das bleibt so
        Library.saveEdit(context, u, Edit(look = Look.ORIGINAL))
        Library.chosen(context, u)
        assertEquals(false, Library.isPlain(context, u))
    }

    @Test
    fun `aufs Handy kopierte Bilder ohne Aufnahmezeit sind kein gemeinsamer Augenblick`() {
        val photos = (0 until 5).map { photo(it, 7).copy(dated = false) }
        var dug = 0
        assertEquals(Dig.End.ALL, runBlocking { Dig(photos, Treasures.Memory()).run({ all -> all.associateWith { 0.7f } }, { dug++; dug == 1 }, { }) })
        assertEquals(5, dug)
        val found = listOf(treasure(1, 7, 0.8f), treasure(2, 7, 0.79f))
        assertEquals(1, Treasures.best(found).size)
        assertEquals(2, Treasures.best(found) { false }.size)
    }

    @Test
    fun `behalten und die Grenze bleiben gemerkt`() {
        Treasures.load(context)
        val t = treasure(1, 5, 0.8f)
        Treasures.note(context, uri(1), t)
        listOf(3 to true, 1 to true, 2 to true, 3 to false).forEach { (i, on) -> Treasures.like(context, uri(i), on) }
        Treasures.enough(context, 0.61f)
        val m = Treasures.load(context)
        assertEquals(listOf(uri(1), uri(2)), m.liked.toList())
        assertEquals(0.61f, m.floor)
        assertEquals("Der Fund selbst bleibt unberührt", mapOf(uri(1) to t), m.found)
    }
}
