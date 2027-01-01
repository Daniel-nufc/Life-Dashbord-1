package app.blickwinkel

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Highlight
import app.blickwinkel.composer.Highlights
import app.blickwinkel.composer.Look
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class OutingsTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) = LocalDateTime.of(y, m, d, h, min).atZone(berlin).toInstant().toEpochMilli()
    private fun photo(i: Int, time: Long, folder: String = "DCIM/Camera/", video: Boolean = false, dated: Boolean = true) =
        Media(Uri.parse("content://m/$folder$i"), "$i.jpg", folder, 1, time, video, dated = dated)

    @Test
    fun `nur echte Kamerafotos zaehlen, das Neueste steht oben`() {
        val day = List(12) { photo(it, at(2026, 6, 14, 10, it)) }
        val later = List(14) { photo(100 + it, at(2026, 7, 12, 15, it)) }
        val noise = List(20) { photo(200 + it, at(2026, 6, 14, 10, it), "Pictures/WhatsApp/") } + List(20) { photo(300 + it, at(2026, 6, 14, 11, it), video = true) } +
            List(20) { photo(400 + it, at(2026, 6, 14, 12, it), dated = false) }
        val all = Outings.of((day + noise + later).shuffled(kotlin.random.Random(1)))
        assertEquals(listOf(later, day), all.map { it.photos })
        assertEquals(4, all[0].cover.size)
        assertTrue(Outings.of(noise).isEmpty())
    }

    @Test
    fun `ein Jahr mit genug Fotos wird zum Rueckblick und steht um Silvester oben`() {
        val year = (1..12).flatMap { m -> List(3) { photo(1000 * m + it, at(2026, m, 5 + 7 * it, 12)) } }
        val few = List(40) { photo(90_000 + it, at(2025, 7, 1 + it % 20, 12, it)) }
        val party = List(12) { photo(80_000 + it, at(2027, 1, 1, 0, it)) }
        fun years(today: LocalDate) = Outings.of(year + few + party, today, berlin).map { it.year }
        val now = Outings.of(year + few + party, LocalDate.of(2027, 1, 1), berlin)
        assertEquals("2025 hat nur einen Monat, 2027 ist noch nicht vorbei", listOf(2026, null), now.map { it.year }.distinct())
        assertEquals("das Feuerwerk um Mitternacht gehört noch dazu", year + party, now[0].photos)
        assertEquals(6, now[0].cover.size)
        assertEquals("Dein 2026", now[0].title)
        assertTrue("„Schätze“ kennt nur Ausflüge", Outings.trips(year + few + party).none { it.year != null })
        fun hearted(n: Int) = Outing(year.mapIndexed { i, m -> m.copy(favorite = i < n) }, 2026).key
        assertTrue("neue Herzen, neue Auswahl", hearted(1) != hearted(2))
        assertEquals("im Sommer hinter den Ausflügen", 2026, years(LocalDate.of(2027, 7, 1)).last())
        assertEquals(null, years(LocalDate.of(2027, 7, 1)).first())
        assertEquals("im Dezember schon das laufende", 2026, years(LocalDate.of(2026, 12, 10)).first())
        assertTrue(years(LocalDate.of(2026, 11, 10)).none { it == 2026 })
        assertEquals("Dezember", Outings.month(at(2026, 12, 31, 23)))
    }

    @Test
    fun `kopierte Fotos bekommen ihre Aufnahmezeit aus dem Dateinamen`() {
        for (n in listOf("20260614_103005.jpg", "IMG_20260614_103005.jpg", "20260614_103005(0).jpg")) assertEquals(n, at(2026, 6, 14, 10, 30) + 5000, Gallery.namedTime(n, berlin))
        assertEquals("Pixel-Handys schreiben Weltzeit", at(2026, 6, 14, 10, 30) + 5000 + 7_200_000, Gallery.namedTime("PXL_20260614_103005123.jpg", berlin))
        for (n in listOf("IMG-20260614-WA0012.jpg", "DSC_0815.JPG", "20261399_103005.jpg", "1700000000000.jpg", "")) assertEquals(n, null, Gallery.namedTime(n, berlin))
    }

    @Test
    fun `der Titel sagt, wann es war`() {
        val today = LocalDate.of(2026, 7, 20)
        fun text(a: Long, b: Long) = outingText(a, b, today, berlin)
        assertEquals("Sonntag, 14. Juni", text(at(2026, 6, 14, 10), at(2026, 6, 14, 18)))
        assertEquals("nach Mitternacht ist noch derselbe Abend", "Sonntag, 14. Juni", text(at(2026, 6, 14, 20), at(2026, 6, 15, 2)))
        assertEquals("12. bis 15. Juli", text(at(2026, 7, 12, 10), at(2026, 7, 15, 10)))
        assertEquals("30. Juni bis 2. Juli", text(at(2026, 6, 30, 10), at(2026, 7, 2, 10)))
        assertEquals("12. bis 15. Juli 2025", text(at(2025, 7, 12, 10), at(2025, 7, 15, 10)))
        assertEquals("30. Dezember 2025 bis 2. Januar 2026", text(at(2025, 12, 30, 10), at(2026, 1, 2, 10)))
        assertEquals("Heute", text(at(2026, 7, 20, 10), at(2026, 7, 20, 12)))
        assertEquals("Gestern", text(at(2026, 7, 19, 10), at(2026, 7, 19, 12)))
    }

    @Test
    fun `die Auswahl laesst sich tauschen und bleibt in der richtigen Reihenfolge`() {
        val all = List(14) { photo(it, 1000L * (20 - it)) to Highlight(it, 1f - it * 0.01f, listOf(it)) }
        val p = OutingPicks(all, 4)
        assertEquals("das Beste vorn, dann nach der Uhrzeit", listOf(0, 3, 2, 1).map { all[it].first }, p.order)
        p.toggle(all[0].first)
        assertEquals(listOf(1, 3, 2).map { all[it].first }, p.order)
        all.forEach { if (it.first !in p.on) p.toggle(it.first) }
        assertEquals(Highlights.MOST, p.order.size)
        for (m in p.order) p.toggle(m)
        assertTrue(p.order.isEmpty())
    }

    @Test
    fun `inzwischen Geloeschtes faellt heraus`() {
        val all = List(6) { photo(it, 1000L * it) to Highlight(it, 1f - it * 0.01f, listOf(it)) }
        val p = OutingPicks(all, 4)
        p.drop(listOf(all[0].first, all[5].first))
        assertEquals(listOf(1, 2, 3).map { all[it].first }, p.order)
        assertEquals(4, p.all.size)
    }

    @Test
    fun `ein schon ueber die Fotoauswahl geholtes Foto bleibt, wie es ist`() = kotlinx.coroutines.runBlocking {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val picked = Uri.parse("content://media/picker/0/com.android.providers.media.photopicker/media/1000012")
        Library.import(context, picked)
        val e = Edit(look = Look.KINO)
        Library.saveEdit(context, picked, e)
        assertEquals(picked, Library.fetch(context, Uri.parse("content://media/external/images/media/1000012")))
        assertEquals(e, Library.edit(context, picked))
        assertEquals(1, Library.all(context).size)
        val other = Uri.parse("content://media/external/images/media/77")
        Library.import(context, other)
        Library.saveEdit(context, other, e)
        assertEquals(other, Library.fetch(context, other))
        assertEquals(e, Library.edit(context, other))
    }
}
