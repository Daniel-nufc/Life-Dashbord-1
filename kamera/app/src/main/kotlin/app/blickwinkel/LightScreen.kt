package app.blickwinkel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Daylight
import app.blickwinkel.composer.LightSpan
import app.blickwinkel.composer.Sun
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Ort für die Sonnenzeiten. Von Hand gewählt, damit die App nicht nach dem Standort fragen muss. */
data class City(val name: String, val lat: Double, val lon: Double, val zone: ZoneId) {
    companion object {
        private val DE = ZoneId.of("Europe/Berlin")
        val ALL = listOf(
            City("Berlin", 52.52, 13.41, DE), City("Hamburg", 53.55, 9.99, DE), City("München", 48.14, 11.58, DE), City("Köln", 50.94, 6.96, DE),
            City("Frankfurt", 50.11, 8.68, DE), City("Stuttgart", 48.78, 9.18, DE), City("Leipzig", 51.34, 12.37, DE), City("Rostock", 54.09, 12.10, DE),
            City("Wien", 48.21, 16.37, ZoneId.of("Europe/Vienna")), City("Zürich", 47.38, 8.54, ZoneId.of("Europe/Zurich")),
            City("Amsterdam", 52.37, 4.90, ZoneId.of("Europe/Amsterdam")), City("Kopenhagen", 55.68, 12.57, ZoneId.of("Europe/Copenhagen")),
            City("Prag", 50.08, 14.44, ZoneId.of("Europe/Prague")), City("Warschau", 52.23, 21.01, ZoneId.of("Europe/Warsaw")),
            City("Paris", 48.86, 2.35, ZoneId.of("Europe/Paris")), City("London", 51.51, -0.13, ZoneId.of("Europe/London")),
            City("Rom", 41.90, 12.50, ZoneId.of("Europe/Rome")), City("Mallorca", 39.57, 2.65, ZoneId.of("Europe/Madrid")),
            City("Lissabon", 38.72, -9.14, ZoneId.of("Europe/Lisbon")), City("Athen", 37.98, 23.73, ZoneId.of("Europe/Athens")),
            City("Istanbul", 41.01, 28.98, ZoneId.of("Europe/Istanbul")), City("Antalya", 36.90, 30.70, ZoneId.of("Europe/Istanbul")),
            City("Teneriffa", 28.29, -16.63, ZoneId.of("Atlantic/Canary")), City("Dubai", 25.20, 55.27, ZoneId.of("Asia/Dubai")),
            City("New York", 40.71, -74.01, ZoneId.of("America/New_York")),
        )

        /** Zuletzt gewählt, sonst passend zur Zeitzone des Handys. */
        fun pick(name: String?, zone: ZoneId) = ALL.find { it.name == name } ?: ALL.find { it.zone == zone } ?: ALL.first()
    }
}

private val CLOCK = DateTimeFormatter.ofPattern("H:mm")
private val Dusk = Color(0xFF7FA6DE)

internal fun clock(t: Instant, zone: ZoneId): String = CLOCK.format(t.plusSeconds(30).atZone(zone))

internal fun waitText(d: Duration): String {
    val m = maxOf(1, d.plusSeconds(59).toMinutes())
    return if (m < 60) "$m Min" else "${m / 60} Std" + (if (m % 60 > 0) " ${m % 60} Min" else "")
}

/** Wann es das nächste Mal golden wird: der Abschnitt, in dem [now] liegt, oder der nächste danach. */
internal fun nextGold(now: Instant, city: City): LightSpan? {
    val today = now.atZone(city.zone).toLocalDate()
    return (0L..1L).flatMap { Sun.day(today.plusDays(it), city.zone, city.lat, city.lon) }.firstOrNull { it.light == Daylight.GOLD && it.to > now }
}

/** Kurz fürs Werkzeug-Menü. */
internal fun goldText(now: Instant, city: City): String = nextGold(now, city)?.let {
    if (it.from <= now) "Jetzt, noch ${waitText(Duration.between(now, it.to))}" else "In ${waitText(Duration.between(now, it.from))}, ab ${clock(it.from, city.zone)}"
} ?: "Heute nicht"

@Composable
fun LightScreen(city: City, onCity: (City) -> Unit, now: Instant, onBack: () -> Unit) {
    var ahead by remember { mutableIntStateOf(0) }
    val today = now.atZone(city.zone).toLocalDate()
    val date = today.plusDays(ahead.toLong())
    val spans = remember(date, city) { Sun.day(date, city.zone, city.lat, city.lon) }
    val noon = remember(date, city) { Sun.noon(date, city.zone, city.lat, city.lon) }
    val top = Sun.at(noon, city.lat, city.lon).height
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        BackHead("Goldenes Licht", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            val gold = if (ahead == 0) nextGold(now, city) else spans.lastOrNull { it.light == Daylight.GOLD }
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp)) {
                Text(
                    when {
                        gold == null -> "Hier wird es nicht golden"
                        ahead > 0 -> "Abends ab ${clock(gold.from, city.zone)}"
                        gold.from <= now -> "Jetzt raus, noch ${waitText(Duration.between(now, gold.to))}"
                        else -> "In ${waitText(Duration.between(now, gold.from))}"
                    },
                    style = Title,
                )
                if (gold != null) {
                    val side = Sun.direction(Sun.at(gold.from.plus(Duration.between(gold.from, gold.to).dividedBy(2)), city.lat, city.lon).side)
                    Text("Von ${clock(gold.from, city.zone)} bis ${clock(gold.to, city.zone)} ist das Licht warm und weich. Die Sonne steht dann im $side.", Modifier.padding(top = 6.dp))
                }
            }
            SunPath(date, city, spans, now.takeIf { ahead == 0 }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp).height(150.dp))
            OptionRow { (0..6).forEach { i -> Option(dayName(today, i), i == ahead) { ahead = i } } }
            Column(Modifier.padding(top = 10.dp)) { spans.filter { it.light != Daylight.NIGHT }.forEach { Span(it, city, noon, top) } }
            Text("Ort", Modifier.padding(start = 16.dp, top = 18.dp, bottom = 10.dp), style = Label)
            OptionRow { (listOf(city) + (City.ALL - city)).forEach { c -> Option(c.name, c == city) { onCity(c) } } }
            Text("Auf dem Handy gerechnet, ohne deinen Standort. Wetter, Häuser und Berge kennt die App nicht.", Modifier.padding(16.dp), style = Small)
        }
    }
}

private fun dayName(today: LocalDate, i: Int) = when (i) {
    0 -> "Heute"
    1 -> "Morgen"
    else -> today.plusDays(i.toLong()).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.GERMAN)
}

@Composable
private fun Span(s: LightSpan, city: City, noon: Instant, top: Double) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp)) {
    Box(Modifier.padding(top = 4.dp).size(10.dp).background(colorOf(s.light), FrameCorner))
    Text("${clock(s.from, city.zone)}–${clock(s.to, city.zone)}", Modifier.widthIn(min = 92.dp), style = Label, maxLines = 1, softWrap = false)
    Column(Modifier.weight(1f)) {
        Text(
            when (s.light) {
                Daylight.GOLD -> "Goldenes Licht"
                Daylight.DAY -> "Tageslicht"
                else -> "Blaue Stunde"
            },
            style = Label,
        )
        Text(
            when {
                s.light == Daylight.GOLD -> "Sonne seitlich oder hinter dein Motiv."
                s.light != Daylight.DAY -> "Tiefblauer Himmel, Lampen leuchten schon."
                top > 35 -> "Um ${clock(noon, city.zone)} am härtesten. Such Schatten."
                else -> "Tiefe Sonne, lange Schatten den ganzen Tag."
            },
            style = Small,
        )
    }
}

private fun colorOf(l: Daylight) = when (l) {
    Daylight.GOLD -> Yellow
    Daylight.DAY -> Paper
    Daylight.BLUE -> Dusk
    Daylight.NIGHT -> Edge
}

/** Weg der Sonne über den Tag, eingefärbt nach Licht. [now]: der Punkt auf der Bahn. */
@Composable
private fun SunPath(date: LocalDate, city: City, spans: List<LightSpan>, now: Instant?, modifier: Modifier) {
    val from = spans.first().from
    val all = Duration.between(from, spans.last().to).seconds.toFloat()
    val points = remember(date, city) { (0..96).map { i -> from.plusSeconds((all * i / 96).toLong()).let { t -> t to Sun.at(t, city.lat, city.lon).height } } }
    val high = maxOf(points.maxOf { it.second }, 12.0)
    Canvas(modifier.semantics { contentDescription = "Weg der Sonne" }) {
        // Unter dem Horizont nur ein kleines Stück zeigen
        val low = -14.0
        fun y(h: Double) = (size.height * (1 - (h.coerceAtLeast(low) - low) / (high - low))).toFloat()
        fun x(t: Instant) = Duration.between(from, t).seconds / all * size.width
        drawLine(Edge, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
        points.zipWithNext { (a, h), (b, k) ->
            if (h <= low && k <= low) return@zipWithNext
            drawLine(colorOf(Sun.light((h + k) / 2)), Offset(x(a), y(h)), Offset(x(b), y(k)), 4.dp.toPx(), StrokeCap.Round)
        }
        if (now != null) {
            val h = Sun.at(now, city.lat, city.lon).height
            val at = Offset(x(now), y(h))
            drawCircle(Ink, 11.dp.toPx(), at)
            drawCircle(colorOf(Sun.light(h)).let { if (it == Edge) Soft else it }, 7.dp.toPx(), at)
        }
    }
}
