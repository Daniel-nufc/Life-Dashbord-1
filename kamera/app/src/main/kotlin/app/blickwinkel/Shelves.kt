package app.blickwinkel

import android.net.Uri
import app.blickwinkel.composer.Mood
import app.blickwinkel.composer.Motif
import app.blickwinkel.composer.Hue
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Funde, die zusammengehören, fertig für einen Beitrag. [finds]: die stärksten zuerst. */
data class Shelf(val id: String, val title: String, val finds: List<Treasure>, private val kind: Kind) {
    enum class Kind { MINE, SEASON, THEME, TRIP, COLOR }

    /** Beim Öffnen schon angetippt: die stärksten, aber nicht sechsmal derselbe Sonnenuntergang. Bei einem Ausflug und der eigenen Auswahl darf es ein Tag sein. */
    val suggested: List<Treasure> by lazy {
        if (kind == Kind.MINE) return@lazy finds.take(MOST)
        if (kind == Kind.TRIP) return@lazy finds.take(SOME)
        val days = HashMap<LocalDate, Int>()
        // Nach Mitternacht ist es noch derselbe Abend
        val some = finds.asSequence().filter { t -> days.merge(Instant.ofEpochMilli(t.time).atZone(ZoneId.systemDefault()).minusHours(4).toLocalDate(), 1, Int::plus)!! <= A_DAY }.take(SOME).toList()
        some + (finds - some.toSet()).take(SOME - some.size)
    }

    /** Die Reihenfolge im Beitrag: das stärkste vorn, dann wie die Zeit verging. */
    fun order(chosen: Collection<Treasure>): List<Treasure> {
        val first = chosen.maxByOrNull { it.worth } ?: return emptyList()
        return listOf(first) + (chosen - first).sortedBy { it.time }
    }

    companion object {
        /** Mehr nimmt Instagram in der App nicht bequem auf, und länger wischt auch keiner. */
        const val MOST = 10
        const val SOME = 6
        /** So viele vom selben Tag, solange es andere gibt. */
        private const val A_DAY = 2
        /** Darunter ist es keine Reihe. */
        const val LEAST = 4
    }
}

/** Themen, unter denen Funde zusammenkommen. */
enum class Theme(val title: String) {
    NIGHT("Bei Nacht"), GOLDEN("Goldenes Licht"), WATER("Am Wasser"), PLACES("Gebaut"), ANIMALS("Tiere"), PEOPLE("Menschen"), FOOD("Auf dem Teller"),
    NATURE("Draußen im Grünen"), AUTUMN("Herbst"), SNOW("Schnee"), SKY("Himmel"), WHEELS("Unterwegs"), THINGS("Kleine Dinge");

    fun has(motif: Motif?, mood: Mood?) = when (this) {
        NIGHT -> mood == Mood.NIGHT
        GOLDEN -> mood == Mood.GOLDEN || motif == Motif.SUNSET || motif == Motif.SUN
        WATER -> mood == Mood.WATER || motif == Motif.BOAT || motif == Motif.FOUNTAIN
        PLACES -> motif == Motif.BUILDING || motif == Motif.TOWER || motif == Motif.BRIDGE
        ANIMALS -> motif == Motif.ANIMAL
        PEOPLE -> motif == Motif.PERSON
        FOOD -> motif == Motif.FOOD
        NATURE -> (mood == Mood.GREEN || motif == Motif.FLOWER || motif == Motif.TREE) && motif != Motif.PERSON && motif != Motif.ANIMAL
        AUTUMN -> mood == Mood.AUTUMN
        SNOW -> mood == Mood.SNOW
        SKY -> mood == Mood.SKY && motif == null
        WHEELS -> motif == Motif.VEHICLE
        THINGS -> motif == Motif.DECOR || motif == Motif.STATUE || motif == Motif.LIGHT || motif == Motif.OBJECT
    }
}

object Shelves {
    /** So viele Tage davor und danach zählt es noch als „um diese Zeit“. */
    private const val SEASON_DAYS = 10L
    private const val MOST_SHELVES = 14

    /**
     * Fertige Reihen aus den Funden. [found]: die besten zuerst; [motif]: welche Art Motiv hinter einem Namen wie „Kirche“ steckt;
     * [trips]: von wann bis wann die Ausflüge gingen; [tints]: Farben, soweit schon bekannt; [dated]: stimmt die Aufnahmezeit?
     */
    fun of(
        found: List<Treasure>, liked: Set<Uri>, motif: (String) -> Motif?, trips: List<LongRange>, tints: Map<Uri, Hue>,
        today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault(), dated: (Uri) -> Boolean = { true },
    ): List<Shelf> {
        fun day(t: Treasure) = Instant.ofEpochMilli(t.time).atZone(zone).toLocalDate()
        fun shelf(kind: Shelf.Kind, id: String, title: String, finds: List<Treasure>) = Shelf("$kind $id", title, finds, kind).takeIf { finds.size >= Shelf.LEAST }
        val season = shelf(Shelf.Kind.SEASON, "", "Um diese Zeit, früher", found.filter { t ->
            // Der Tag im Jahr zählt, auch über Silvester hinweg
            dated(t.uri) && day(t).let { d -> ChronoUnit.DAYS.between(d, today) > 300 && abs(ChronoUnit.DAYS.between(d.plusYears(Math.round(ChronoUnit.DAYS.between(d, today) / 365.25)), today)) <= SEASON_DAYS }
        })
        val themes = Theme.entries.mapNotNull { th -> shelf(Shelf.Kind.THEME, th.name, th.title, found.filter { th.has(motif(it.title), it.edit.mood) }) }
        val journeys = trips.mapNotNull { r -> shelf(Shelf.Kind.TRIP, "${r.first}", outingText(r.first, r.last, today, zone), found.filter { dated(it.uri) && it.time in r }) }
        val colors = found.groupBy { tints[it.uri]?.shade }.mapNotNull { (s, finds) -> s?.let { shelf(Shelf.Kind.COLOR, it.name, it.title, finds) } }
        // Von jeder Sorte abwechselnd die stärkste, sonst stünden zehn Ausflüge vor dem ersten Thema
        val rows = listOf(themes, journeys, colors).map { all -> all.sortedByDescending { s -> s.suggested.map { it.worth }.average() } }
        val mixed = (0 until (rows.maxOfOrNull { it.size } ?: 0)).flatMap { i -> rows.mapNotNull { it.getOrNull(i) } }
        return listOfNotNull(mine(found, liked), season) + mixed.take(MOST_SHELVES)
    }

    /** Beim Durchsehen Behaltenes, das letzte zuerst. */
    fun mine(found: List<Treasure>, liked: Set<Uri>): Shelf? {
        val all = found.associateBy { it.uri }
        return liked.reversed().mapNotNull(all::get).ifEmpty { null }?.let { Shelf("MINE", "Deine Auswahl", it, Shelf.Kind.MINE) }
    }

    /** Jeden Tag ein anderer aus den besten, und am selben Tag immer derselbe. [last] ist der von heute oder von gestern. */
    fun today(found: List<Treasure>, last: Pair<Long, Uri>?, day: Long = LocalDate.now().toEpochDay()): Treasure? {
        if (last?.first == day) found.find { it.uri == last.second }?.let { return it }
        val some = found.take((found.size / 3).coerceIn(minOf(7, found.size), 60)).filter { it.uri != last?.second }
        return if (some.isEmpty()) found.firstOrNull() else some[Math.floorMod(day * 17, some.size.toLong()).toInt()]
    }
}

/** So lassen sich alle Funde ordnen. */
enum class Sorting(val title: String) {
    BEST("Beste"), COLOR("Nach Farbe"), NEW("Neueste"), OLD("Älteste");

    fun sort(found: List<Treasure>, tints: Map<Uri, Hue>) = when (this) {
        BEST -> found
        COLOR -> found.sortedBy { tints[it.uri]?.order ?: Float.MAX_VALUE }
        NEW -> found.sortedByDescending { it.time }
        OLD -> found.sortedBy { it.time }
    }
}
