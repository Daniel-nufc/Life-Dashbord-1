package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Hue
import app.blickwinkel.composer.Mood
import app.blickwinkel.composer.Motif
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShelvesTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val today = LocalDate.of(2026, 12, 28)
    private fun uri(i: Int) = Uri.parse("content://media/external/images/media/$i")
    private fun find(i: Int, day: LocalDate, title: String = "", mood: Mood? = null) = Treasure(uri(i), day.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli() + i, 0.95f - i / 1000f, title, Edit(mood = mood))
    private fun shelves(found: List<Treasure>, liked: Set<Uri> = emptySet(), trips: List<LongRange> = emptyList(), tints: Map<Uri, Hue> = emptyMap()) =
        Shelves.of(found, liked, MotifNames.of(context)::get, trips, tints, today, ZoneOffset.UTC)

    @Test
    fun `Namen aus der Wortliste und Arten ohne Namen werden erkannt`() {
        val names = MotifNames.of(context)
        assertEquals(Motif.BUILDING, names["Kirche"])
        assertEquals(Motif.TOWER, names["Turm"])
        assertEquals(Motif.ANIMAL, names["Hund"])
        assertEquals(Motif.HORIZON, names["Weite Landschaft"])
        assertNull(names[""])
    }

    @Test
    fun `Themen brauchen mindestens vier Funde`() {
        val day = LocalDate.of(2024, 5, 3)
        val found = listOf("Kirche", "Haus", "Schloss").mapIndexed { i, n -> find(i, day.plusDays(i * 9L), n) } + (10..13).map { find(it, day.plusDays(it * 9L), "Hund", Mood.GREEN) }
        assertEquals(listOf("Tiere"), shelves(found).map { it.title })
        assertEquals(listOf("Gebaut", "Tiere"), shelves(found + find(20, day.plusDays(300), "Turm")).map { it.title }.sorted())
    }

    @Test
    fun `um diese Zeit geht ueber Silvester und nimmt nichts aus diesem Jahr`() {
        val then = listOf(LocalDate.of(2024, 1, 3), LocalDate.of(2024, 12, 20), LocalDate.of(2023, 12, 31), LocalDate.of(2026, 1, 6)).mapIndexed { i, d -> find(i, d) }
        val not = listOf(LocalDate.of(2026, 12, 24), LocalDate.of(2025, 7, 1), LocalDate.of(2026, 1, 20)).mapIndexed { i, d -> find(10 + i, d) }
        val s = shelves(then + not).single()
        assertEquals("Um diese Zeit, früher", s.title)
        assertEquals(then, s.finds)
    }

    @Test
    fun `Ausfluege und Farben werden Reihen, deine Auswahl steht vorn`() {
        val day = LocalDate.of(2025, 7, 12)
        val trip = (0..4).map { find(it, day.plusDays(it / 2L)) }
        val blue = Hue(250f, 0.1f, 0.9f, 0.5f)
        val range = trip.first().time - 1000..trip.last().time + 1000
        val other = (10..14).map { find(it, LocalDate.of(2025, 3, 1).plusDays(it * 5L)) }
        val all = shelves(trip + other, liked = linkedSetOf(uri(12), uri(3), uri(99)), trips = listOf(range), tints = other.associate { it.uri to blue })
        assertEquals("Deine Auswahl", all[0].title)
        assertEquals("Zuletzt Behaltenes vorn, Gelöschtes fehlt", listOf(uri(3), uri(12)), all[0].finds.map { it.uri })
        assertEquals(setOf("12. bis 14. Juli 2025", "Alles in Blau"), all.drop(1).map { it.title }.toSet())
        assertEquals("Jede Reihe hat ihre eigene Kennung", all.size, all.map { it.id }.toSet().size)
    }

    @Test
    fun `im Beitrag steht das staerkste vorn, danach geht es der Zeit nach`() {
        val d = LocalDate.of(2025, 7, 1)
        val a = find(3, d); val b = find(1, d.plusDays(5)); val c = find(2, d.plusDays(2))
        val s = Shelf("x", "x", listOf(b, c, a), Shelf.Kind.THEME)
        assertEquals(listOf(b, a, c), s.order(listOf(a, b, c)))
        assertTrue(s.order(emptyList()).isEmpty())
    }

    @Test
    fun `vorgewaehlt sind hoechstens zwei vom selben Tag, solange es andere gibt`() {
        val d = LocalDate.of(2025, 7, 1)
        val evening = (0..5).map { find(it, d) }
        val later = (10..12).map { find(it, d.plusDays(it.toLong())) }
        fun picked(finds: List<Treasure>, kind: Shelf.Kind) = Shelf("x", "x", finds, kind).suggested
        assertEquals("der Rest füllt auf", evening.take(2) + later + evening[2], picked(evening + later, Shelf.Kind.THEME))
        assertEquals(evening, picked(evening, Shelf.Kind.COLOR))
        assertEquals("im Ausflug ist ein Tag in Ordnung", evening, picked(evening + later, Shelf.Kind.TRIP))
        assertEquals(evening + later, picked(evening + later, Shelf.Kind.MINE))
    }

    @Test
    fun `der Fund des Tages bleibt einen Tag und wechselt dann`() {
        val found = (0 until 30).map { find(it, LocalDate.of(2025, 1, 1).plusDays(it.toLong())) }
        var last: Pair<Long, Uri>? = null
        val seen = (100L until 120L).map { day ->
            val t = Shelves.today(found, last, day)!!
            assertEquals("Auch wenn inzwischen Neues gefunden wurde", t, Shelves.today(listOf(find(50, today)) + found, day to t.uri, day))
            last?.let { assertNotEquals(it.second, t.uri) }
            last = day to t.uri
            t.uri
        }
        assertTrue("Abwechslung aus den besten", seen.toSet().size >= 7 && seen.all { u -> found.indexOfFirst { it.uri == u } < 12 })
        assertNull(Shelves.today(emptyList(), last))
        assertEquals(found[0], Shelves.today(found.take(1), 5L to uri(0), 6))
    }

    @Test
    fun `nach Farbe sortiert steht noch Unbekanntes hinten`() {
        val found = (0..3).map { find(it, today) }
        val tints = mapOf(uri(0) to Hue(250f, 0.1f, 1f, 0.5f), uri(1) to Hue(30f, 0.1f, 1f, 0.5f), uri(3) to Hue(0f, 0f, 0f, 0.9f))
        assertEquals(listOf(1, 0, 3, 2), Sorting.COLOR.sort(found, tints).map { it.uri.lastPathSegment!!.toInt() })
        assertEquals(found, Sorting.BEST.sort(found, tints))
        assertEquals(found.reversed(), Sorting.NEW.sort(found, tints))
    }

    @Test
    fun `das kleine Bild kommt aus dem Zwischenspeicher zurueck`() {
        fun image(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val f = File(context.cacheDir, "probe")
        assertNull(Previews.read(f))
        Previews.write(f, TreasureView(image(48, 64), image(30, 20), Frame(0.1f, 0.2f, 0.3f, 0.4f)))
        val v = Previews.read(f)!!
        assertEquals(listOf(48, 64, 30, 20), listOf(v.done.width, v.done.height, v.whole.width, v.whole.height))
        assertEquals(Frame(0.1f, 0.2f, 0.3f, 0.4f), v.crop)
        assertTrue(File(f.path + ".neu").exists().not())
    }
}
