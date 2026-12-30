package app.blickwinkel

import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.blickwinkel.composer.Fresh
import app.blickwinkel.composer.Look
import java.util.Date
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** So viele Fotos im Voraus wird nach Kopien geschaut. */
private const val LOOK_AHEAD = 6

/** Ab so viel freiem Platz drängt nichts, und der Papierkorb darf liegen bleiben. */
private const val PLENTY = 20_000_000_000L

/** Wie viel Platz frei ist. Austauschbar für Tests. */
internal var room: (Context) -> Long = { it.filesDir.usableSpace }

/** Mehr auf einmal überfordert die Rückfrage von Android. */
private const val MAX_ASK = 1000

@Composable
fun CleanupRoute(freshen: suspend (Bitmap) -> Fresh, go: (Place) -> Unit, best: suspend (List<Media>) -> Int = { 0 }) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    var access by remember { mutableStateOf(Gallery.access(context)) }
    var pile by remember { mutableStateOf(Pile.PHOTOS) }
    var order by remember { mutableStateOf(Gallery.order(context)) }
    /** Noch nicht Entschiedenes aus allen Alben. */
    var open by remember { mutableStateOf<List<Media>?>(null) }
    var album by remember { mutableStateOf<String?>(null) }
    val history = remember { mutableStateListOf<Media>() }
    val memory = remember { Memory(context) }
    val prints = remember { HashMap<Uri, Print>() }
    /** Nachgesehen, ob es dieses Bild schon gab. Vorher wird nichts gezeigt. */
    val checked = remember { mutableStateMapOf<Uri, Unit>() }
    /** Genau gleiche Dateien zu einem Foto, sie werden zusammen entschieden. */
    val copies = remember { mutableStateMapOf<Uri, List<Media>>() }
    /** Sieht aus wie etwas schon Entschiedenes, siehe [Memory.like]. */
    val similar = remember { mutableStateMapOf<Uri, Boolean>() }
    /** Behaltenes, über das noch einmal entschieden werden soll: Das Gedächtnis darf es nicht gleich wieder abhaken. */
    val again = remember { HashSet<Uri>() }
    var asking by remember { mutableStateOf<List<Media>?>(null) }
    var queue by remember { Gallery.renumbered(context); mutableStateOf(Gallery.queue(context)) }
    /** Mit dieser Nummerierung sind die Listen hier entstanden. */
    var numbers by remember { mutableStateOf(Gallery.version(context)) }
    var trash by remember { mutableStateOf(Gallery.trash(context)) }
    var reload by remember { mutableIntStateOf(0) }
    var revising by remember { mutableStateOf<Media?>(null) }
    var inTrash by remember { mutableStateOf(false) }
    /** Alle auf einmal zeigen: Bei Videos und Screenshots reicht das Vorschaubild meistens. */
    var grid by remember { mutableStateOf(false) }
    /** Gerade in den Papierkorb gelegt, aber noch kein Platz frei. */
    var offer by remember { mutableStateOf(false) }
    var free by remember { mutableStateOf(room(context)) }
    var doubles by remember { mutableStateOf<DoublesUi?>(null) }
    var series by remember { mutableStateOf<SeriesUi?>(null) }
    var lastSeries by remember { mutableStateOf<Decided?>(null) }
    var deciding by remember { mutableStateOf<Job?>(null) }
    var learning by remember { mutableStateOf<Job?>(null) }
    var recount by remember { mutableIntStateOf(0) }
    val pictures = remember { LruCache<String, Bitmap>(6) }
    /** Die kleinen Bilder, in Kilobyte gezählt: Sonst blitzt es beim Zurückscrollen. */
    val little = remember { object : LruCache<Uri, Bitmap>(48_000) { override fun sizeOf(key: Uri, value: Bitmap) = value.byteCount / 1024 + 1 } }
    val albums by produceState(emptyList<Album>(), open) { value = withContext(Dispatchers.Default) { Gallery.albums(open.orEmpty()) } }
    var inQueue by remember { mutableStateOf(false) }
    val rest by remember { derivedStateOf { album.let { a -> if (a == null) open else open?.filter { it.album == a } } } }

    fun refresh() {
        queue = Gallery.queue(context)
        trash = Gallery.trash(context)
        free = room(context)
    }

    /** Nach dem Papierkorb: gleich anbieten, den Platz wirklich frei zu machen. */
    fun offerRoom() { if (free < PLENTY && trash.isNotEmpty()) offer = true }

    /** Diese Bilder gelten nicht mehr als aussortiert, auch wenn sie nur als Kopie dazugekommen waren. */
    suspend fun unlearn(uris: List<Uri>) {
        memory.restored(uris)
        for (u in uris) (prints[u] ?: Print.of(context, Media(u, "", "", 0, 0, false)))?.let { if (memory.kept(it) == false) memory.drop(it) }
    }

    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = Gallery.access(context)
        reload++
        if (access == Gallery.Access.NONE) Toast.makeText(context, "Ohne Erlaubnis geht es nicht. Du kannst sie unten über die Einstellungen geben.", Toast.LENGTH_LONG).show()
    }
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { Gallery.access(context).let { if (it != access) { access = it; reload++ } } } }
    LaunchedEffect(pile, order, reload) {
        open = null
        history.clear()
        checked.clear()
        copies.clear()
        similar.clear()
        little.evictAll()
        if (access == Gallery.Access.NONE) return@LaunchedEffect
        memory.load()
        val all = runCatching { Gallery.open(context, pile, order) }
        // Wer schnell weitertippt, bricht das Laden ab: kein Fehler, und die alte Liste darf nicht mehr erscheinen
        ensureActive()
        if (all.isFailure) Toast.makeText(context, "Deine Galerie ließ sich nicht lesen. Versuch es noch mal.", Toast.LENGTH_LONG).show()
        unlearn(Gallery.takeReturned())
        refresh()
        open = all.getOrDefault(emptyList())
    }

    val searching = series != null
    LaunchedEffect(searching, access) {
        if (!searching || series?.all != null) return@LaunchedEffect
        val all = runCatching { Gallery.closeOnes(context) { n, of -> scope.launch { series?.let { if (it.all == null && n >= it.done) series = it.copy(done = n, of = of) } } } }
        ensureActive()
        series = series?.copy(all = all.getOrDefault(emptyList()))
        if (all.isFailure) Toast.makeText(context, "Die Suche hat nicht geklappt. Versuch es noch mal.", Toast.LENGTH_LONG).show()
    }
    val first = series?.all?.firstOrNull()
    /** Das Beste je Serie. Die nächste wird schon gesucht, während man die erste ansieht. */
    val guesses = remember { HashMap<List<Uri>, Deferred<Uri>>() }
    fun guess(s: List<Media>) = guesses.getOrPut(s.map { it.uri }) { scope.async { s[best(s).coerceIn(s.indices)].uri } }
    LaunchedEffect(first) {
        if (first == null || series?.stay != null) return@LaunchedEffect
        val uri = guess(first).await()
        series?.all?.getOrNull(1)?.let(::guess)
        // Favoriten und schon Behaltenes bleiben, das hat man sich selbst ausgesucht
        val settled = Gallery.settled(context)
        series = series?.copy(stay = first.filter { it.favorite || it.uri.toString() in settled }.mapTo(HashSet()) { it.uri } + uri, best = uri)
    }

    val counting = doubles != null && series == null
    LaunchedEffect(counting, recount, access) {
        if (!counting || doubles?.all != null) return@LaunchedEffect
        doubles = DoublesUi(spared = Gallery.allStay(context))
        val all = runCatching { Gallery.doubles(context) { n, of -> scope.launch { doubles?.let { if (it.all == null && n >= it.done) doubles = it.copy(done = n, of = of) } } } }
        ensureActive()
        doubles = doubles?.copy(all = all.getOrDefault(emptyList()))
        if (all.isFailure) Toast.makeText(context, "Der Vergleich hat nicht geklappt. Versuch es noch mal.", Toast.LENGTH_LONG).show()
    }

    /** Kommt dieses Foto dran, oder gab es genau dieses Bild schon? */
    fun sift(m: Media, p: Print?) {
        val all = open ?: return
        if (m !in all) return
        if (p != null) {
            prints[m.uri] = p
            val before = memory.kept(p)
            // Favoriten und Zurückgeholtes nie von selbst aussortieren, höchstens nach hinten
            val safe = before == false && (m.favorite || Gallery.spared(context, m.uri, p.id))
            if (before != null && !safe && !(before && m.uri in again)) {
                if (before) Gallery.keep(context, m.uri) else Gallery.discard(context, m.uri, m.size)
                history.lastOrNull { prints[it.uri]?.id == p.id }?.let { copies[it.uri] = copies[it.uri].orEmpty() + m }
                open = all - m
                refresh()
                return
            }
            // Ein Herz sieht man nur auf der eigenen Karte, darum bekommen Favoriten immer eine. Alles andere steht als „2× auf dem Handy“ auf einer Karte
            if (!m.favorite) all.firstOrNull { it != m && it.uri in checked && prints[it.uri]?.id == p.id }?.let { first ->
                copies[first.uri] = copies[first.uri].orEmpty() + m
                open = all - m
                return
            }
            // Dasselbe Bild in anderer Qualität: nicht ungefragt weg, aber ganz nach hinten
            val like = if (safe) false else memory.like(p)
            if (m.uri !in similar && like != null) {
                similar[m.uri] = like
                open = all - m + m
            }
        }
        checked[m.uri] = Unit
    }
    LaunchedEffect(Unit) {
        // Im Raster springt nichts: Dort steht es dabei, statt dass Kacheln verschwinden
        snapshotFlow { if (grid) emptyList() else rest?.take(LOOK_AHEAD).orEmpty().filter { it.uri !in checked } }.collectLatest { new ->
            // Die nächsten zwei zuerst, dann der Vorrat
            for (some in listOf(new.take(2), new.drop(2))) {
                val found = coroutineScope { some.map { m -> async { m to (prints[m.uri] ?: Print.of(context, m)) } }.awaitAll() }
                withContext(NonCancellable) { found.forEach { (m, p) -> sift(m, p) } }
            }
        }
    }

    // Die nächsten Karten schon laden, damit auch schnelles Wischen nicht wartet
    LaunchedEffect(Unit) {
        snapshotFlow { if (grid) emptyList() else rest?.drop(2)?.take(2).orEmpty() }.collectLatest { next ->
            for (m in next) if (pictures[m.uri.toString()] == null) Gallery.picture(context, m)?.let { pictures.put(m.uri.toString(), it) }
        }
    }

    // Android fragt selbst noch einmal nach; erst bei Ja wird die Merkliste geändert
    var after by remember { mutableStateOf<(suspend () -> Unit)?>(null) }
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val then = after
        scope.launch(Dispatchers.Main.immediate) {
            if (r.resultCode == Activity.RESULT_OK) then?.invoke()
            // Bestätigt, aber die App wurde dazwischen beendet: Was offen ist, bleibt notiert, [Gallery.open] sieht beim Neuladen nach
            if (then == null && r.resultCode == Activity.RESULT_OK) reload++ else Gallery.pending(context, emptyList())
            after = null
            refresh()
        }
    }
    fun ask(then: suspend () -> Unit, request: () -> PendingIntent) {
        // Ein Doppeltipp darf keine zweite Rückfrage öffnen
        if (after != null) return
        try {
            after = then
            system.launch(IntentSenderRequest.Builder(request().intentSender).build())
        } catch (e: Exception) {
            after = null
            Gallery.pending(context, emptyList())
            Toast.makeText(context, "Das hat nicht geklappt. Versuch es noch mal.", Toast.LENGTH_LONG).show()
        }
    }
    val few = remember { Semaphore(6) }
    val small: suspend (Uri) -> Bitmap? = { u -> little[u] ?: few.withPermit { withContext(Dispatchers.IO) { runCatching { Print.thumbnail(context, u) }.getOrNull() } }?.also { little.put(u, it) } }
    /** Schon einmal entschieden, vielleicht als Kopie in einem anderen Album? Gelesen wird nur, was im Raster zu sehen ist. */
    val known: suspend (Media) -> Boolean? = { m -> (prints[m.uri] ?: few.withPermit { Print.of(context, m) }?.also { prints[m.uri] = it })?.let(memory::kept)?.takeIf { !it || m.uri !in again } }
    /** Zwischen dem Knopf im Raster und der Rückfrage von Android wird gelesen: So lange darf sich an der Auswahl nichts ändern. */
    var preparing by remember { mutableStateOf(false) }
    fun more(n: Int) = if (n > MAX_ASK) " Es sind noch ${n - MAX_ASK} übrig, tippe noch mal." else ""

    /** Fehlt inzwischen etwas, wird die Liste angepasst; aus einem einzelnen Foto ist keine Serie mehr zu machen. */
    fun trimSeries(gone: Set<Uri>) {
        val now = series ?: return
        val all = now.all?.map { s -> s.filter { it.uri !in gone } }?.filter { it.size > 1 } ?: return
        series = if (all.firstOrNull() == now.all.firstOrNull()) now.copy(all = all) else SeriesUi(all, canUndo = now.canUndo)
    }

    /** Vor jedem Löschen: Zeigen die gemerkten Adressen noch auf dieselben Bilder? */
    fun moved(): Boolean {
        Gallery.renumbered(context)
        // Nicht nur, ob es neu ist: Beim Neuladen hat es vielleicht schon jemand bemerkt, die Listen hier sind trotzdem alt
        val now = Gallery.version(context)
        if (now == null || now == numbers) return false
        numbers = now
        if (doubles != null) doubles = DoublesUi()
        if (series != null) series = SeriesUi()
        lastSeries = null
        recount++
        reload++
        refresh()
        Toast.makeText(context, "Android hat deine Galerie neu sortiert. Schau bitte noch mal durch.", Toast.LENGTH_LONG).show()
        return true
    }

    /** Alles Aussortierte in den Papierkorb, nach der Rückfrage von Android. */
    fun toTrash() {
        if (moved()) return
        val all = queue.take(MAX_ASK)
        val rest = more(queue.size)
        ask({
            // Zuerst, sonst ließe sich etwas zurücknehmen, das schon im Papierkorb liegt
            history.clear()
            lastSeries = null
            series = series?.copy(canUndo = false)
            inQueue = false
            // Was Android nicht wegbekommen hat, bleibt aussortiert und kommt nicht wieder zum Wischen
            val (stuck, gone) = Gallery.stuck(context, all).let { s -> all.partition { it.uri in s } }
            Gallery.trashed(context, gone)
            trimSeries(gone.mapTo(HashSet()) { it.uri })
            refresh()
            offerRoom()
            if (stuck.isNotEmpty() || rest.isNotEmpty()) Toast.makeText(context, (if (stuck.isEmpty()) "Erledigt." else if (stuck.size == 1) "1 ließ sich nicht löschen und bleibt aussortiert." else "${stuck.size} ließen sich nicht löschen und bleiben aussortiert.") + rest, Toast.LENGTH_LONG).show()
        }) {
            Gallery.pending(context, all)
            Gallery.askTrash(context, all)
        }
    }

    /** Im Raster Angekreuztes: erst fragt Android, dann wird es gemerkt. */
    fun away(chosen: List<Media>) {
        if (preparing || moved() || after != null) return
        val some = chosen.take(MAX_ASK)
        preparing = true
        scope.launch(Dispatchers.Main.immediate) { try {
            if (!withContext(Dispatchers.IO) { Gallery.unchanged(context, some) }) {
                Toast.makeText(context, "In der Galerie hat sich etwas geändert. Schau noch mal.", Toast.LENGTH_LONG).show()
                reload++
                return@launch
            }
            // Vorher ansehen: Aus dem Papierkorb lässt sich nichts mehr lesen
            val leaving = some.mapTo(HashSet()) { it.uri }
            val sizes = some.mapTo(HashSet()) { it.size to it.video }
            // Was genauso groß ist, könnte dasselbe Bild sein. Angetippt ist es nicht, also soll es bleiben
            val twins = open.orEmpty().filter { it.uri !in leaving && (it.size to it.video) in sizes }
            for (part in (some + twins).filter { it.uri !in prints }.chunked(8)) part.map { m -> async { m to Print.of(context, m) } }.awaitAll().forEach { (m, p) -> if (p != null) prints[m.uri] = p }
            val all = some.map { Gallery.Gone(it.uri, it.size, 0) }
            ask({
                history.clear()
                val stuck = Gallery.stuck(context, all)
                val gone = some.filter { it.uri !in stuck }
                for (m in gone) {
                    val p = prints[m.uri] ?: continue
                    val stay = twins.filter { t -> t.size == m.size && prints[t.uri].let { it == null || it.id == p.id } }
                    // Bleibt eine Kopie, gilt das Bild nicht als aussortiert: Sonst käme die letzte beim Wischen von selbst weg
                    if (stay.isNotEmpty()) Gallery.spare(context, stay.map { it.uri }) else if (memory.kept(p) != true) { memory.add(m.uri, p, false); Gallery.awayAgain(context, p.id) }
                }
                Gallery.trashed(context, all.filter { it.uri !in stuck })
                val uris = gone.mapTo(HashSet()) { it.uri }
                open = open?.filter { it.uri !in uris }
                refresh()
                offerRoom()
                if (stuck.isNotEmpty() || chosen.size > some.size) Toast.makeText(context, (if (stuck.isEmpty()) "Erledigt." else if (stuck.size == 1) "1 ließ sich nicht löschen." else "${stuck.size} ließen sich nicht löschen.") + more(chosen.size), Toast.LENGTH_LONG).show()
            }) {
                Gallery.pending(context, all)
                Gallery.askTrash(context, all)
            }
        } finally { preparing = false } }
    }

    /** Beim Wischen liegen gleiche Dateien auf einer Karte. Im Raster braucht jede ihre eigene Kachel. */
    fun merged() = copies.isNotEmpty() || similar.isNotEmpty()

    fun decide(m: Media, keep: Boolean) {
        // Ein zweiter Tipp während der Bewegung darf das nächste Bild nicht treffen
        if (rest?.firstOrNull() != m || after != null || preparing) return
        (listOf(m) + copies[m.uri].orEmpty()).forEach { if (keep) Gallery.keep(context, it.uri) else Gallery.discard(context, it.uri, it.size) }
        prints[m.uri]?.let {
            memory.add(m.uri, it, keep)
            if (!keep) Gallery.awayAgain(context, it.id)
        }
        history += m
        open = open?.minus(m)
        refresh()
        // Was schon bereitliegt, könnte dasselbe Bild sein
        if (!keep) rest?.take(LOOK_AHEAD).orEmpty().filter { it.uri in checked }.forEach { sift(it, prints[it.uri]) }
    }

    /** Die vorderste Serie ist entschieden: Was bleibt, gilt als behalten, der Rest wird vorgemerkt. */
    fun decideSeries(all: Boolean) {
        if (moved()) return
        val now = series ?: return
        val these = now.all?.firstOrNull() ?: return
        val stay = if (all) these.mapTo(HashSet()) { it.uri } else now.stay ?: return
        if (after != null || deciding?.isActive == true) return
        deciding = scope.launch(Dispatchers.Main.immediate) {
            val (keep, away) = these.partition { it.uri in stay }
            // Bevor der Rest geht, muss sicher sein, dass das Behaltene wirklich noch da ist
            val there = withContext(Dispatchers.IO) { Gallery.where(context, keep.map { it.uri }) }
            val lost = there.filterValues { it != Gallery.Where.GALLERY }.keys
            if (away.isNotEmpty() && lost.isNotEmpty()) {
                trimSeries(lost)
                Toast.makeText(context, "In der Galerie hat sich etwas geändert. Schau noch mal.", Toast.LENGTH_LONG).show()
                return@launch
            }
            learning?.join()
            val kept = Gallery.settled(context).let { s -> these.filter { it.uri.toString() in s }.mapTo(HashSet()) { it.uri } }
            history.clear()
            Gallery.decide(context, keep.map { it.uri }, away)
            val last = Decided(these, stay, kept)
            lastSeries = last
            series = SeriesUi(now.all.drop(1), canUndo = true)
            refresh()
            learning = scope.launch {
                val found = these.map { m -> async { m to (prints[m.uri] ?: Print.of(context, m)) } }.awaitAll()
                // Behaltenes zuletzt: Liegt dieselbe Datei zweimal in der Serie, zählt das. Ab hier ohne Unterbrechung, damit „Zurück“ alles oder nichts davon sieht
                for ((m, p) in found.sortedBy { it.first.uri in stay }) if (p != null) {
                    prints[m.uri] = p
                    if (p.id !in last.before) last.before[p.id] = p to memory.kept(p)
                    memory.add(m.uri, p, m.uri in stay)
                    if (m.uri !in stay) Gallery.awayAgain(context, p.id)
                }
            }
            // Ein schneller zweiter Tipp soll nicht die nächste Serie treffen
            delay(350)
        }
    }

    fun undoSeries() {
        val last = lastSeries ?: return
        if (after != null) return
        deciding?.cancel()
        learning?.cancel()
        Gallery.undecide(context, last.these.map { it.uri }, last.kept)
        last.before.values.forEach { (p, was) -> if (was == null) memory.drop(p) else memory.add(last.these.first().uri, p, was) }
        lastSeries = null
        series = SeriesUi(listOf(last.these) + series?.all.orEmpty(), last.stay.takeIf { it.size < last.these.size }, null)
        refresh()
    }

    /** Den Papierkorb endgültig leeren, nach der Rückfrage von Android. */
    fun empty() {
        if (moved()) return
        scope.launch(Dispatchers.Main.immediate) {
            // Direkt vorher nachsehen: Was in der Galerie zurückgeholt wurde, darf hier auf keinen Fall gelöscht werden
            val before = trash.size
            val really = Gallery.reallyTrashed(context)
            refresh()
            val changed = trash.size != before
            if (!changed && really.isEmpty()) {
                Toast.makeText(context, "Ich kann gerade nicht nachsehen, was im Papierkorb liegt. Leere ihn in der Samsung-Galerie.", Toast.LENGTH_LONG).show()
                return@launch
            }
            if (changed) {
                reload++
                Toast.makeText(context, "Der Papierkorb hat sich geändert. Schau noch mal und tippe dann erneut.", Toast.LENGTH_LONG).show()
                return@launch
            }
            val all = really.take(MAX_ASK)
            // Was schon vorher weg war, macht jetzt keinen Platz mehr
            val was = withContext(Dispatchers.IO) { Gallery.where(context, all.map { it.uri }) }
            ask({
                val (stuck, gone) = Gallery.undeleted(context, all).let { s -> all.partition { it.uri in s } }
                Gallery.forget(context, gone)
                val freed = gone.filter { was[it.uri] != Gallery.Where.NOWHERE }.sumOf { it.size }
                Toast.makeText(context, (if (freed == 0L) "Der Papierkorb ist leer." else "${sizeText(freed)} frei gemacht.") + (if (stuck.isEmpty()) "" else if (stuck.size == 1) " 1 ließ sich nicht löschen." else " ${stuck.size} ließen sich nicht löschen.") + more(really.size), Toast.LENGTH_LONG).show()
            }) { Gallery.askDelete(context, all) }
        }
    }

    if (offer) FreeDialog(trash.size, trash.sumOf { it.size }, { offer = false }, ::empty)
    val current = revising
    when {
        current != null -> ReviseRoute(current, copies[current.uri]?.size ?: 0, freshen, { revising = null }) { replace ->
            revising = null
            decide(current, keep = !replace)
        }
        inTrash -> {
            BackHandler { inTrash = false }
            TrashScreen(
                trash, small,
                onRestore = { chosen ->
                    val all = chosen.take(MAX_ASK)
                    val rest = more(chosen.size)
                    ask({
                        // Auch hier kann eine einzelne Datei scheitern; die bleibt in der Liste, bevor Android sie irgendwann löscht
                        val now = withContext(Dispatchers.IO) { Gallery.where(context, all.map { it.uri }) }
                        val (left, there) = all.partition { now[it.uri] == Gallery.Where.TRASH || now[it.uri] == Gallery.Where.UNKNOWN }
                        Gallery.forget(context, there)
                        Gallery.spare(context, there.map { it.uri })
                        unlearn(there.map { it.uri })
                        reload++
                        if (left.isNotEmpty() || rest.isNotEmpty()) Toast.makeText(context, (if (left.isEmpty()) "Wieder da." else (if (left.size == 1) "1 ließ" else "${left.size} ließen") + " sich nicht zurückholen. Versuch es in der Samsung-Galerie.") + rest, Toast.LENGTH_LONG).show()
                    }) { Gallery.askRestore(context, all) }
                },
                onEmpty = ::empty,
                onBack = { inTrash = false },
            )
        }
        inQueue && queue.isNotEmpty() -> {
            BackHandler { inQueue = false }
            QueueScreen(
                queue, small,
                onKeep = keep@{ g ->
                    // Nach dem Ja von Android wird noch nachgesehen; bis dahin nichts ändern
                    if (after != null) return@keep
                    // Nicht mehr rückgängig machen, was hier einzeln entschieden wurde
                    history.clear()
                    Gallery.undo(context, g.uri)
                    Gallery.keep(context, g.uri)
                    Gallery.spare(context, listOf(g.uri))
                    memory.restored(listOf(g.uri))
                    scope.launch { unlearn(listOf(g.uri)) }
                    refresh()
                    // Sonst ginge die Seite beim nächsten „Weg“ von selbst wieder auf
                    if (queue.isEmpty()) inQueue = false
                },
                onTrash = ::toTrash, onBack = { inQueue = false },
            )
        }
        else -> {
            BackHandler { go(Place.CAMERA) }
            SortScreen(
                SortUi(access, pile, order, rest?.takeIf { r -> r.isEmpty() || r[0].uri in checked }, history.isNotEmpty(), queue.size, queue.sumOf { it.size }, trash.size, trash.sumOf { it.size }, albums, album, open?.size ?: 0, rest?.firstOrNull()?.let { copies[it.uri]?.size } ?: 0, rest?.firstOrNull()?.let { similar[it.uri] }, doubles, series, grid, rest, free, preparing || after != null),
                // Mit key(): Sonst bliebe an derselben Stelle das vorige Bild stehen, und man entschiede über das falsche
                picture = { m ->
                    key(m.uri) { produceState(pictures[m.uri.toString()], m.uri) { if (value == null) value = Gallery.picture(context, m)?.also { pictures.put(m.uri.toString(), it) } }.value }
                },
                motion = { m -> key(m.uri) { produceState(false, m.uri) { value = !m.video && Gallery.isMotionPhoto(context, m.uri) }.value } },
                SortActions(
                    go = go, allow = { allow.launch(Gallery.permissions) }, pile = { if (series != null || it == pile && it != Pile.PHOTOS && merged()) reload++; doubles = null; series = null; pile = it; album = null; grid = it != Pile.PHOTOS }, order = {
                        Gallery.setOrder(context, it)
                        // Noch mal „Gemischt“ mischt neu
                        if (order == it) reload++ else order = it
                    },
                    keep = { decide(it, true) }, discard = { decide(it, false) },
                    undo = {
                        if (after == null) history.removeLastOrNull()?.let { m ->
                            (listOf(m) + copies[m.uri].orEmpty()).forEach { Gallery.undo(context, it.uri) }
                            prints[m.uri]?.let { memory.drop(it) }
                            open = listOf(m) + open.orEmpty()
                            if (album != null && album != m.album) album = null
                            refresh()
                        }
                    },
                    revise = { revising = it },
                    play = { m ->
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(m.uri, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                        } catch (e: ActivityNotFoundException) {
                            Toast.makeText(context, "Keine App zum Abspielen gefunden.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    toTrash = ::toTrash,
                    showQueue = { if (after == null) inQueue = true },
                    // Zuerst das Sichere: genau gleiche Dateien, ein Tipp für alle
                    doubles = { if (doubles == null) doubles = DoublesUi() },
                    close = { on ->
                        if (on && series == null) series = SeriesUi()
                        else if (!on && series != null) { series = null; doubles = DoublesUi(); reload++ }
                    },
                    series = SeriesActions(
                        toggle = { m -> series?.stay?.let { s -> series = series?.copy(stay = if (m.uri in s) s - m.uri else s + m.uri) } },
                        decide = ::decideSeries, undo = ::undoSeries,
                    ),
                    spare = { d -> 
                        doubles = doubles?.let { it.copy(spared = if (d.id in it.spared) it.spared - d.id else it.spared + d.id) }?.also { Gallery.allStay(context, it.spared) }
                    },
                    // Beim Wischen Zusammengelegtes und nach hinten Geschobenes gehört im Raster wieder an seinen Platz
                    grid = { if (!preparing) { if (it && merged()) reload++; grid = it } }, away = ::away, known = known,
                    small = { small(it.uri) }, large = { Gallery.picture(context, it) },
                    trashDoubles = { chosen ->
                        if (!moved()) scope.launch(Dispatchers.Main.immediate) {
                            // Kurz vorher nachsehen, ob das Bild, das bleiben soll, wirklich noch da ist
                            val safe = withContext(Dispatchers.IO) {
                                val there = Gallery.where(context, chosen.map { it.keep.uri })
                                chosen.filter { there[it.keep.uri] == Gallery.Where.GALLERY && Gallery.unchanged(context, it.extra + it.keep) }
                            }
                            if (safe.size < chosen.size) {
                                doubles = DoublesUi()
                                recount++
                                Toast.makeText(context, "In der Galerie hat sich etwas geändert. Ich vergleiche noch mal.", Toast.LENGTH_LONG).show()
                                return@launch
                            }
                            // Vor der Rückfrage: Was bleibt, darf auch nicht mehr zum Wegwerfen vorgemerkt sein
                            Gallery.spare(context, safe.map { it.keep.uri })
                            Gallery.queue(context).filter { g -> safe.any { it.keep.uri == g.uri } }.forEach { Gallery.undo(context, it.uri) }
                            refresh()
                            val extra = safe.flatMap { it.extra }
                            val all = extra.take(MAX_ASK).map { Gallery.Gone(it.uri, it.size, 0) }
                            ask({
                                history.clear()
                                val stuck = Gallery.stuck(context, all)
                                val gone = all.filter { it.uri !in stuck }
                                Gallery.trashed(context, gone)
                                val away = gone.mapTo(HashSet()) { it.uri }
                                doubles = doubles?.let { d -> d.copy(all = d.all?.map { x -> x.copy(extra = x.extra.filter { it.uri !in away }) }?.filter { it.extra.isNotEmpty() }) }
                                Toast.makeText(context, "${gone.size} ${if (gone.size == 1) "Kopie" else "Kopien"} im Papierkorb." + more(extra.size), Toast.LENGTH_LONG).show()
                                reload++
                                refresh()
                                offerRoom()
                            }) {
                                Gallery.pending(context, all)
                                Gallery.askTrash(context, all)
                            }
                        }
                    },
                    openTrash = {
                        inTrash = true
                        scope.launch {
                            Gallery.reallyTrashed(context)
                            refresh()
                        }
                    },
                    album = { album = it },
                    settings = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) },
                    startOver = {
                        scope.launch {
                            val all = Gallery.kept(context, pile).filter { album == null || it.album == album }
                            if (all.isEmpty()) Toast.makeText(context, "Hier hast du noch nichts behalten.", Toast.LENGTH_LONG).show() else asking = all
                        }
                    },
                ),
            )
            asking?.let { all ->
                AgainDialog(all.size, album ?: pile.title, { asking = null }) {
                    val uris = all.map { it.uri }
                    Gallery.startOver(context, uris)
                    memory.dropKept(uris)
                    again += uris
                    reload++
                }
            }
        }
    }
}

/** Eine entschiedene Serie, um sie zurücknehmen zu können. [kept]: war schon vorher behalten. [before]: was das Gedächtnis über jeden Inhalt wusste. */
private class Decided(val these: List<Media>, val stay: Set<Uri>, val kept: Set<Uri>) {
    val before = HashMap<String, Pair<Print, Boolean?>>()
}

/** [onDone]: true = Original aussortieren, false = beide behalten. */
@Composable
private fun ReviseRoute(m: Media, copies: Int, freshen: suspend (Bitmap) -> Fresh, onBack: () -> Unit, onDone: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ui by remember(m) { mutableStateOf(ReviseUi(m, edit = Edit(straight = false), copies = copies)) }
    /** Die Filter, die sich jemand selbst ausgesucht hat, siehe [Likes.chose]. */
    var picked by remember(m) { mutableStateOf(emptySet<String>()) }
    BackHandler { if (!ui.busy) onBack() }
    LaunchedEffect(m) {
        val raw = Gallery.picture(context, m)
        if (raw == null) {
            Toast.makeText(context, "Das Foto lässt sich nicht öffnen.", Toast.LENGTH_LONG).show()
            return@LaunchedEffect onBack()
        }
        ui = ui.copy(
            before = raw, motion = Gallery.isMotionPhoto(context, m.uri),
            lost = listOfNotNull(
                "Auf einem HDR-Bildschirm leuchtet das Original heller. Das neue Foto kann das nicht.".takeIf { Gallery.isHdr(context, m.uri) },
                "Dein Filter und dein Zuschnitt aus „Fotos“ stecken nicht im neuen Foto.".takeIf { Library.edit(context, m.uri).let { it.copy(mood = null, face = null, straight = true) !in listOf(Edit(), Edit(look = Look.ORIGINAL)) } },
            ),
        )
        launch {
            val k = 900f / maxOf(raw.width, raw.height, 900)
            val f = freshen(Bitmap.createScaledBitmap(raw, maxOf(8, (raw.width * k).toInt()), maxOf(8, (raw.height * k).toInt()), true))
            ui = ui.copy(fresh = f, edit = f.looks.first().let { (look, amount) -> ui.edit.copy(look = look, amount = amount, mood = f.mood, face = f.face) })
        }
        val room = Darkroom(raw, null, PhotoStore.Info("", Date(m.time)))
        snapshotFlow { ui.edit }.conflate().collect { e ->
            val after = room.render(e)
            ui = ui.copy(before = room.base(e), after = after)
        }
    }
    ReviseScreen(
        ui.copy(copies = copies),
        ReviseActions(
            back = { if (!ui.busy) onBack() },
            edit = {
                if (!ui.busy) {
                    picked = Likes.chose(picked, ui.edit, it)
                    ui = ui.copy(edit = it)
                }
            },
            save = {
                ui = ui.copy(busy = true)
                scope.launch {
                    val problem = try {
                        val new = Refresher.save(context, m, ui.edit)
                        // Der Filter steckt schon im Bild: Unter „Fotos“ darf „Auto“ nicht noch einmal darüber
                        Library.saveEdit(context, new.uri, Edit(look = Look.ORIGINAL, straight = false))
                        Library.chosen(context, new.uri)
                        ui = ui.copy(saved = new)
                        null
                    } catch (e: Refresher.NotSmaller) {
                        "Das Foto ist schon klein, da lohnt es sich nicht."
                    } catch (e: Exception) {
                        "Speichern hat nicht geklappt. Dein Original ist unverändert. Ist noch Platz auf dem Handy?"
                    } catch (e: OutOfMemoryError) {
                        "Das Foto ist zu groß für den Arbeitsspeicher. Dein Original ist unverändert."
                    }
                    ui = ui.copy(busy = false)
                    problem?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                }
            },
            decide = { replace ->
                // Das neue Foto ist schon entschieden und kommt nicht noch mal zum Wischen
                ui.saved?.let {
                    Gallery.keep(context, it.uri)
                    if (ui.edit.filter in picked) Likes.finished(context, it.uri, ui.edit)
                }
                onDone(replace)
            },
            discardNew = {
                val s = ui.saved
                ui = ui.copy(saved = null)
                // Eigene Datei der App, darf ohne Rückfrage weg
                if (s != null) scope.launch { withContext(Dispatchers.IO) { runCatching { context.contentResolver.delete(s.uri, null, null) } } }
            },
        ),
    )
}
