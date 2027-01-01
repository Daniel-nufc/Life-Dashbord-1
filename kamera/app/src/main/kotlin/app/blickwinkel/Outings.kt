package app.blickwinkel

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Highlight
import app.blickwinkel.composer.Highlights
import app.blickwinkel.composer.outings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Ein Tag oder mehrere hintereinander, an denen viel fotografiert wurde, oder ein ganzes [year]. [photos] der Reihe nach. */
class Outing(val photos: List<Media>, val year: Int? = null) {
    /** Beim Jahr zählen die Favoriten mit: Neue Herzen, neue Auswahl. */
    val key by lazy { "${photos.first().uri} ${photos.last().uri} ${photos.size}" + if (year == null) "" else photos.filter { it.favorite }.map { it.uri }.hashCode() }
    /** Ein paar Bilder für die Liste, über den Ausflug verteilt. */
    val cover get() = (if (year == null) 4 else 6).let { n -> List(n) { photos[(it * 2 + 1) * photos.size / (2 * n)] }.distinct() }
}

/** Was die Auswahl ergab, dazu was davon angetippt ist. Bleibt, solange die App läuft: Nach dem Beitrag landet man wieder hier. */
class OutingPicks(found: List<Pair<Media, Highlight>>, suggested: Int) {
    val all = mutableStateListOf<Pair<Media, Highlight>>().apply { addAll(found) }
    val on = mutableStateListOf<Media>().apply { addAll(all.take(suggested).map { it.first }) }

    fun toggle(m: Media) { if (!on.remove(m) && on.size < Highlights.MOST) on += m }

    /** Inzwischen in der Galerie gelöscht. */
    fun drop(gone: Collection<Media>) {
        on.removeAll(gone)
        all.removeAll { it.first in gone }
    }

    /** In der Reihenfolge des Beitrags: das stärkste vorn, dann wie der Tag verlief. */
    val order: List<Media> get() {
        val some = all.filter { it.first in on }
        val first = some.maxByOrNull { it.second.worth } ?: return emptyList()
        return listOf(first.first) + (some - first).map { it.first }.sortedBy { it.time }
    }
}

object Outings {
    /** So viele Fotos aus so vielen Monaten braucht ein Jahresrückblick. */
    private const val PLENTY = 30
    private const val MONTHS = 3

    /** Nur echte Kamerafotos: Bilder aus Chats und Downloads haben oft eine fremde oder gar keine Aufnahmezeit. */
    private fun own(photos: List<Media>) = photos.filter { !it.video && !it.raw && it.dated && (it.folder.startsWith("DCIM") || it.own && Library.isOriginal(it.name)) }.sortedBy { it.time }

    /** Nur die Ausflüge, ohne ganze Jahre. */
    fun trips(photos: List<Media>): List<Outing> = own(photos).let { own -> outings(own.map { it.time }).map { Outing(own.slice(it)) }.reversed() }

    /** Ausflüge und Jahre. Rund um den Jahreswechsel steht das Jahr obenan, sonst stehen die Jahre hinter den Ausflügen. */
    fun of(photos: List<Media>, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<Outing> {
        val years = own(photos).groupBy { day(it.time, zone).year }.filter { (y, some) ->
            (y < today.year || y == today.year && today.monthValue == 12) && some.size >= PLENTY && some.distinctBy { day(it.time, zone).monthValue }.size >= MONTHS
        }.map { (y, some) -> Outing(some, y) }.sortedByDescending { it.year }
        val top = years.take(1).filter { it.year == fresh(today) }
        return top + trips(photos) + (years - top.toSet())
    }

    /** Das Jahr, das gerade zu Ende geht oder ging, von Dezember bis Februar. */
    fun fresh(today: LocalDate = LocalDate.now()): Int? = when (today.monthValue) { 12 -> today.year; 1, 2 -> today.year - 1; else -> null }

    /** Wer nach Mitternacht noch feiert, ist am selben Tag: Das Feuerwerk um halb eins gehört zum alten Jahr. */
    internal fun day(t: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(t).atZone(zone).minusHours(4).toLocalDate()

    internal fun month(t: Long) = day(t).format(DateTimeFormatter.ofPattern("LLLL", Locale.GERMANY))

    internal val picks = mutableStateMapOf<String, OutingPicks>()
}

/** „Samstag, 14. Juni“, „12. bis 15. Juli“, „30. Juli bis 2. August“; bei älteren mit Jahr. */
internal fun outingText(from: Long, to: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    fun LocalDate.text(p: String) = format(DateTimeFormatter.ofPattern(p, Locale.GERMANY))
    val a = Outings.day(from, zone)
    val b = Outings.day(to, zone)
    val year = if (b.year == today.year) "" else " yyyy"
    return when {
        a == b -> if (a == today) "Heute" else if (a == today.minusDays(1)) "Gestern" else a.text("EEEE, d. MMMM$year")
        a.year != b.year -> "${a.text("d. MMMM yyyy")} bis ${b.text("d. MMMM yyyy")}"
        a.month == b.month -> "${a.dayOfMonth}. bis ${b.text("d. MMMM$year")}"
        else -> "${a.text("d. MMMM")} bis ${b.text("d. MMMM$year")}"
    }
}

internal val Outing.title get() = if (year != null) "Dein $year" else outingText(photos.first().time, photos.last().time)

/** Was mit der Auswahl passiert. */
enum class OutingUse { POST, FILM }

/** [choose]: die besten Fotos eines Ausflugs, siehe [CameraEngine.highlights]. */
@Composable
internal fun OutingsRoute(choose: suspend (Outing, (Float) -> Unit) -> Pair<List<Pair<Media, Highlight>>, Int>, fit: suspend (Bitmap, Float) -> Frame, onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var access by remember { mutableStateOf(Gallery.access(context)) }
    var trips by remember { mutableStateOf<List<Outing>?>(null) }
    var open by remember { mutableStateOf<Outing?>(null) }
    var progress by remember { mutableStateOf(0f) }
    var busy by remember { mutableStateOf<String?>(null) }
    var making by remember { mutableStateOf<Pair<OutingUse, List<Shot>>?>(null) }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { access = Gallery.access(context) }
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { access = Gallery.access(context) } }
    LaunchedEffect(access) { if (access != Gallery.Access.NONE) trips = withContext(Dispatchers.Default) { Outings.of(Gallery.calm(context, 0)) } }
    making?.let { (what, all) ->
        return when (what) {
            OutingUse.POST -> PostRoute(all, fit) { making = null }
            OutingUse.FILM -> ShowRoute(all, fit, words = open?.year?.let { y -> remember(all) { ShowWords("$y", all.map { Outings.month(it.time) }) } }) { making = null }
        }
    }
    val list = rememberLazyListState()
    val trip = open
    if (trip == null) {
        BackHandler(onBack = onBack)
        OutingsScreen(
            access, trips, list, { m -> thumbnail(context, m) }, { open = it }, { allow.launch(Gallery.permissions) },
            { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }, onBack,
        )
        return
    }
    fun close() { if (busy == null) open = null }
    BackHandler(onBack = ::close)
    LaunchedEffect(trip) {
        if (trip.key in Outings.picks) return@LaunchedEffect
        progress = 0f
        try {
            val (all, n) = choose(trip) { progress = it }
            ensureActive()
            if (all.isEmpty()) {
                Errands.toast(context, "Diese Fotos lassen sich nicht öffnen. Vielleicht sind sie schon gelöscht.")
                open = null
            } else Outings.picks[trip.key] = OutingPicks(all, n)
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            Errands.toast(context, Errands.NO_MEMORY)
            open = null
        } catch (e: Exception) {
            Errands.toast(context, "Die Auswahl hat nicht geklappt. Versuch es noch mal.")
            open = null
        }
    }
    val picks = Outings.picks[trip.key]
    OutingScreen(
        trip.title, trip.photos.size, progress, picks, busy, { m -> thumbnail(context, m) }, { picks?.toggle(it) },
        onUse = { what ->
            if (busy != null || picks == null) return@OutingScreen
            busy = "Holt die Fotos"
            // Läuft zu Ende, auch wenn man weitergeht: Sonst kämen die letzten schief herein
            Errands.run(context, { busy = null }) {
                val now = withContext(Dispatchers.IO) { Gallery.where(context, picks.order.map { it.uri }) }
                val gone = picks.order.filter { now[it.uri] == Gallery.Where.NOWHERE || now[it.uri] == Gallery.Where.TRASH }
                picks.drop(gone)
                if (gone.isNotEmpty()) Errands.toast(context, if (gone.size == 1) "Ein Foto gibt es nicht mehr." else "${gone.size} Fotos gibt es nicht mehr.")
                // Ein Jahr erzählt das Video von vorn bis hinten
                val some = picks.order.let { o -> if (what == OutingUse.FILM && trip.year != null) o.sortedBy { it.time } else o }
                if (some.size < 2) return@run null
                val shots = some.mapIndexed { i, m ->
                    busy = "Holt ${i + 1} von ${some.size}"
                    Shot(if (m.own) m.uri else Library.fetch(context, m.uri), m.time, !m.own)
                }
                making = what to shots
                null
            }
        },
        onBack = ::close,
    )
}

private suspend fun thumbnail(context: Context, m: Media): Bitmap? = withContext(Dispatchers.IO) { runCatching { Print.thumbnail(context, m.uri) }.getOrNull() }
