package app.blickwinkel.composer

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SunTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    /** Aufgang: Der obere Rand der Sonne taucht bei −0,833° auf. */
    private fun rise(date: LocalDate, zone: ZoneId, lat: Double, lon: Double): Pair<Instant, Instant> {
        val up = (0 until 1440).map { date.atStartOfDay(zone).toInstant().plusSeconds(it * 60L) }.filter { Sun.at(it, lat, lon).height > -0.833 }
        return up.first() to up.last()
    }

    private fun close(want: String, got: Instant, date: LocalDate, zone: ZoneId) {
        val w = date.atTime(java.time.LocalTime.parse(want)).atZone(zone).toInstant()
        assertTrue(abs(Duration.between(w, got).toMinutes()) <= 2, "$want statt ${got.atZone(zone)}")
    }

    @Test
    fun `Auf- und Untergang stimmen mit den bekannten Zeiten`() {
        // Sonnenwenden in Berlin, wie sie im Kalender stehen
        for ((d, up, down) in listOf(Triple("2026-12-21", "08:15", "15:54"), Triple("2026-06-21", "04:43", "21:33"))) {
            val date = LocalDate.parse(d)
            val (a, b) = rise(date, berlin, 52.52, 13.405)
            close(up, a, date, berlin)
            close(down, b, date, berlin)
        }
    }

    @Test
    fun `mittags steht die Sonne im Süden, unter dem Äquator im Norden`() {
        val date = LocalDate.of(2026, 12, 21)
        val noon = Sun.noon(date, berlin, 52.52, 13.405)
        close("12:04", noon, date, berlin)
        val s = Sun.at(noon, 52.52, 13.405)
        assertEquals(90 - 52.52 - 23.44, s.height, 0.1)
        assertEquals("Süden", Sun.direction(s.side))
        val sydney = ZoneId.of("Australia/Sydney")
        val far = Sun.at(Sun.noon(LocalDate.of(2026, 6, 21), sydney, -33.87, 151.21), -33.87, 151.21)
        assertEquals("Norden", Sun.direction(far.side))
        assertEquals("Osten", Sun.direction(Sun.at(LocalDate.of(2026, 3, 20).atTime(7, 30).atZone(berlin).toInstant(), 0.0, 13.4).side))
        assertEquals(listOf("Norden", "Norden", "Nordosten", "Westen", "Nordwesten"), listOf(0.0, 359.0, 30.0, 270.0, 330.0).map(Sun::direction))
    }

    @Test
    fun `der Tag ist lückenlos geteilt, auch bei der Zeitumstellung`() {
        for ((d, minutes) in listOf("2026-12-25" to 1440L, "2026-03-29" to 1380L, "2026-10-25" to 1500L)) {
            val spans = Sun.day(LocalDate.parse(d), berlin, 52.52, 13.405)
            assertEquals(listOf(Daylight.NIGHT, Daylight.BLUE, Daylight.GOLD, Daylight.DAY, Daylight.GOLD, Daylight.BLUE, Daylight.NIGHT), spans.map { it.light })
            spans.zipWithNext { a, b -> assertEquals(a.to, b.from) }
            assertEquals(minutes, Duration.between(spans.first().from, spans.last().to).toMinutes())
        }
    }

    @Test
    fun `im hohen Norden fehlen Abschnitte`() {
        val oslo = ZoneId.of("Europe/Oslo")
        assertEquals(setOf(Daylight.DAY, Daylight.GOLD), Sun.day(LocalDate.of(2026, 6, 21), oslo, 69.65, 18.96).map { it.light }.toSet(), "Mitternachtssonne")
        assertTrue(Sun.day(LocalDate.of(2026, 12, 21), oslo, 69.65, 18.96).none { it.light == Daylight.DAY }, "Polarnacht")
    }
}
