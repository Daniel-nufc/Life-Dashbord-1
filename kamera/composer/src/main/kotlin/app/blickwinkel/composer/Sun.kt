package app.blickwinkel.composer

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Wo die Sonne steht: [height] in Grad über dem Horizont, [side] in Grad von Norden über Osten. */
data class SunAt(val height: Double, val side: Double)

/** Welches Licht der Sonnenstand macht. Die Grenzen sind die üblichen unter Fotografen: −6°, −4° und 6°. */
enum class Daylight { NIGHT, BLUE, GOLD, DAY }

/** Ein Abschnitt des Tages mit gleichem Licht. */
data class LightSpan(val light: Daylight, val from: Instant, val to: Instant)

/** Sonnenstand ohne Internet, nach den Formeln der NOAA (Meeus). Genau auf etwa eine Minute, Berge und Häuser kennt sie nicht. */
object Sun {
    fun at(time: Instant, lat: Double, lon: Double): SunAt {
        val days = time.toEpochMilli() / 86_400_000.0
        val t = (days + 2440587.5 - 2451545) / 36525
        val mean = (280.46646 + t * (36000.76983 + t * 0.0003032)).mod(360.0)
        val m = rad(357.52911 + t * (35999.05029 - 0.0001537 * t))
        val e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
        val center = sin(m) * (1.914602 - t * (0.004817 + 0.000014 * t)) + sin(2 * m) * (0.019993 - 0.000101 * t) + sin(3 * m) * 0.000289
        val moon = rad(125.04 - 1934.136 * t)
        val way = rad(mean + center - 0.00569 - 0.00478 * sin(moon))
        val tilt = rad(23 + (26 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60) / 60 + 0.00256 * cos(moon))
        val up = asin(sin(tilt) * sin(way))
        val y = tan(tilt / 2).let { it * it }
        val l = rad(mean)
        val late = 4 * deg(y * sin(2 * l) - 2 * e * sin(m) + 4 * e * y * sin(m) * cos(2 * l) - 0.5 * y * y * sin(4 * l) - 1.25 * e * e * sin(2 * m))
        val hour = rad(((days.mod(1.0) * 1440 + late + 4 * lon).mod(1440.0)) / 4 - 180)
        val p = rad(lat)
        val h = asin((sin(p) * sin(up) + cos(p) * cos(up) * cos(hour)).coerceIn(-1.0, 1.0))
        val side = deg(atan2(sin(hour), cos(hour) * sin(p) - tan(up) * cos(p))) + 180
        return SunAt(deg(h), side.mod(360.0))
    }

    fun light(height: Double) = when {
        height < -6 -> Daylight.NIGHT
        height < -4 -> Daylight.BLUE
        height < 6 -> Daylight.GOLD
        else -> Daylight.DAY
    }

    /** Der ganze Tag von Mitternacht bis Mitternacht, lückenlos in Abschnitte geteilt. */
    fun day(date: LocalDate, zone: ZoneId, lat: Double, lon: Double): List<LightSpan> {
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        val out = mutableListOf<LightSpan>()
        var from = start
        var now = light(at(start, lat, lon).height)
        var i = start
        while (i < end) {
            val next = light(at(i, lat, lon).height)
            if (next != now) {
                out += LightSpan(now, from, i)
                from = i
                now = next
            }
            i = i.plusSeconds(60)
        }
        return out + LightSpan(now, from, end)
    }

    /** Wann die Sonne am höchsten steht. */
    fun noon(date: LocalDate, zone: ZoneId, lat: Double, lon: Double): Instant {
        val start = date.atStartOfDay(zone).toInstant()
        return (0 until 1440).map { start.plusSeconds(it * 60L) }.maxBy { at(it, lat, lon).height }
    }

    /** Himmelsrichtung in Worten. */
    fun direction(side: Double) = listOf("Norden", "Nordosten", "Osten", "Südosten", "Süden", "Südwesten", "Westen", "Nordwesten")[((side + 22.5) / 45).toInt().mod(8)]

    private fun rad(d: Double) = d * PI / 180
    private fun deg(r: Double) = r * 180 / PI
}
