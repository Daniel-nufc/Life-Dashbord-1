package app.blickwinkel

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import app.blickwinkel.composer.Motif
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Hue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Ohne erkanntes Ding heißt alles „weite Landschaft“, auch ein Sessel; dann lieber gar kein Name. */
internal fun titleOf(p: Proposal): String = p.find?.let { f -> f.name ?: f.motif.takeIf { it != Motif.HORIZON }?.let(::motifText) }.orEmpty()

/** Dreimal hintereinander ein Fehler: Dann liegt es nicht am Foto. Klappt danach wieder eins, lag es am Foto, und das kommt nicht noch mal dran. */
private class Luck(private val drop: (List<Media>) -> Unit) {
    private val odd = mutableListOf<Media>()
    fun bad(m: Media, e: Exception) {
        odd += m
        if (odd.size >= 3) throw e
    }
    fun good() {
        if (odd.isNotEmpty()) drop(odd.toList())
        odd.clear()
    }
}

/** Welche Art Motiv hinter dem Namen eines Fundes steckt: „Kirche“ ist ein Bauwerk. Die Namen stehen in words.txt. */
internal object MotifNames {
    private var all: Map<String, Motif>? = null

    fun of(context: Context): Map<String, Motif> = all ?: buildMap {
        runCatching {
            context.assets.open("words.txt").bufferedReader().useLines { lines ->
                for (l in lines) l.split('|').let { p -> if (p.size == 4 && p[1].isNotEmpty() && p[2].isNotEmpty()) putIfAbsent(p[1], Motif.valueOf(p[2])) }
            }
        }
        // Ohne eigenen Namen heißt der Fund nach seiner Art
        for (m in Motif.entries) putIfAbsent(motifText(m), m)
    }.also { all = it }
}

/** Nimmt einen Fund unter „Fotos“ auf, fertig zugeschnitten. Beim zweiten Mal bleibt, was man inzwischen selbst daran geändert hat. */
private fun take(context: Context, t: Treasure): Shot {
    if (!Library.isImported(context, t.uri)) {
        Library.import(context, t.uri)
        Library.saveEdit(context, t.uri, t.edit)
        Library.chosen(context, t.uri)
    }
    return Shot(t.uri, t.time, true)
}

/** Eine offene Reihe. [chosen]: was davon angetippt ist. */
private class OpenShelf(val shelf: Shelf) {
    val chosen = mutableStateListOf<Treasure>().apply { addAll(shelf.suggested) }
    val order get() = shelf.order(chosen)
    fun toggle(t: Treasure) { if (!chosen.remove(t) && chosen.size < Shelf.MOST) chosen += t }
}

/** Was bleibt, wenn man einen Fund öffnet und zurückkommt. */
private class TreasuresPage {
    val grid = LazyGridState()
    var order by mutableStateOf(Sorting.BEST)
    var shelf by mutableStateOf<OpenShelf?>(null)
    /** Beim Durchsehen: was noch kommt. null = die Seite ist zu. */
    var sifting by mutableStateOf<List<Treasure>?>(null)
    val decided = mutableStateListOf<Pair<Treasure, Boolean>>()
    val tints = mutableStateMapOf<Uri, Hue?>()
    var busy by mutableStateOf<String?>(null)
}

/**
 * Sucht in der ganzen Galerie nach Schätzen und macht etwas daraus. [glance]: ein Vorschaubild kurz ansehen, null = lohnt nicht; [dig]: ein Foto
 * gründlich durchsuchen, siehe [CameraEngine.treasure]; [fit] und [piece] wie bei [LibraryRoute].
 */
@Composable
internal fun TreasuresRoute(
    glance: suspend (Bitmap) -> Float?, dig: suspend (Bitmap, Int) -> Pair<Proposal, Float>?, fit: suspend (Bitmap, Float) -> Frame, piece: suspend (Bitmap) -> Piece, onOpen: (Uri) -> Unit, onBack: () -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val page = remember { Errands.page("Schätze") { TreasuresPage() } }
    var access by remember { mutableStateOf(Gallery.access(context)) }
    var photos by remember { mutableStateOf<List<Media>?>(null) }
    /** Alles schon Durchsuchte, auch ohne Fund. */
    var known by remember { mutableStateOf<Map<Uri, Treasure?>>(emptyMap()) }
    /** Kurz angesehen und gut genug, um gründlich zu suchen. */
    var glances by remember { mutableStateOf<Map<Uri, Float>>(emptyMap()) }
    var liked by remember { mutableStateOf<Set<Uri>>(emptySet()) }
    var floor by remember { mutableFloatStateOf(0f) }
    var searching by remember { mutableStateOf(false) }
    /** Auch die mit schwachen Aussichten. */
    var thorough by remember { mutableStateOf(false) }
    var trips by remember { mutableStateOf<List<LongRange>>(emptyList()) }
    var making by remember { mutableStateOf<Pair<Together, List<Shot>>?>(null) }

    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { access = Gallery.access(context) }
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { access = Gallery.access(context) } }
    LaunchedEffect(Unit) { Previews.tidy(context) }
    LaunchedEffect(access) {
        if (access == Gallery.Access.NONE) return@LaunchedEffect
        val every = Gallery.photos(context, 0)
        val all = Gallery.photos(context, Treasures.MIN_SIDE)
        val memory = withContext(Dispatchers.IO) { Treasures.load(context) }
        known = memory.found
        glances = memory.glances
        liked = memory.liked
        floor = memory.floor
        trips = withContext(Dispatchers.Default) { Outings.of(every).map { it.photos.first().time..it.photos.last().time } }
        // Eigene Aufnahmen hat die App schon beim Fotografieren zugeschnitten. Gemischt, damit nicht erst hundertmal derselbe Tag kommt
        photos = all.filter { !it.own }.shuffled()
    }
    LaunchedEffect(searching, photos) {
        val all = photos ?: return@LaunchedEffect
        if (!searching) return@LaunchedEffect
        // Nur solange man zuschaut: Im Hintergrund würde es das Handy unbemerkt heiß machen
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                // Nach „Anhalten“ schreibt niemand mehr etwas, sonst gälte das gerade offene Foto für immer als leer
                fun note(all: List<Media>, found: Treasure? = null) {
                    ensureActive()
                    if (all.isEmpty()) return
                    all.forEach { Treasures.note(context, it.uri, found) }
                    known = known + all.map { it.uri to found }
                    glances = glances - all.mapTo(HashSet()) { it.uri }
                }
                val looks = Luck { note(it) }
                val digs = Luck { note(it) }
                // Lesen geht nebeneinander, aber nicht beliebig viel auf einmal
                val reading = Dispatchers.IO.limitedParallelism(6)
                val seeing = Semaphore(2)
                val power = context.getSystemService(PowerManager::class.java)
                val plan = Dig(all, Treasures.Memory(known, glances, floor = floor), thorough)
                val end = plan.run(
                    look = { batch ->
                        val (old, new) = batch.partition { Library.isImported(context, it.uri) }
                        note(old)
                        val seen = coroutineScope {
                            new.map { m ->
                                async {
                                    val b = withContext(reading) { runCatching { Print.thumbnail(context, m.uri) }.getOrNull() ?: runCatching { PhotoStore.load(context, m.uri, 512) }.getOrNull() }
                                    // Zwei zugleich: Eins allein lastet das Handy nicht aus
                                    m to try {
                                        Result.success(b?.let { seeing.withPermit { glance(it) } }).also { if (b != null) looks.good() }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        looks.bad(m, e)
                                        Result.failure(e)
                                    }
                                }
                            }.awaitAll()
                        }
                        ensureActive()
                        note(seen.filter { (_, r) -> r.isSuccess && r.getOrNull() == null }.map { it.first })
                        val good = seen.mapNotNull { (m, r) -> r.getOrNull()?.let { m to it } }
                        good.forEach { (m, worth) -> Treasures.glanced(context, m.uri, worth) }
                        glances = glances + good.map { (m, worth) -> m.uri to worth }
                        good.toMap()
                    },
                    search = { m ->
                        // Inzwischen selbst geöffnet und vielleicht schon bearbeitet: Finger weg
                        if (Library.isImported(context, m.uri)) null.also { note(listOf(m)) } else try {
                            val side = PhotoStore.longSide(context, m.uri)
                            val photo = if (side < Treasures.MIN_SIDE) null else try {
                                PhotoStore.load(context, m.uri, 1600)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) { // beschädigt oder gerade gelöscht
                                null
                            }
                            // Genau so gerade, wie das Foto nachher im Editor steht, sonst verrutscht der Ausschnitt
                            val tilt = photo?.let { PhotoStore.guessTilt(it) }
                            val best = photo?.let { dig(PhotoStore.level(it, tilt, Edit()), side) }
                            ensureActive()
                            val found = best?.let { (p, worth) ->
                                tilt?.let { PhotoStore.rememberTilt(context, m.uri, it) }
                                Treasure(m.uri, m.time, worth, titleOf(p), Edit().with(p))
                            }
                            if (photo != null) digs.good()
                            note(listOf(m), found)
                            found != null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            digs.bad(m, e)
                            null
                        }
                    },
                    skip = { note(it) },
                    heat = {
                        // Ab „mäßig warm“ nur noch eins nach dem anderen, dann muss es meist gar nicht erst aufhören
                        val t = power.currentThermalStatus
                        if (t >= PowerManager.THERMAL_STATUS_SEVERE) 2 else if (t >= PowerManager.THERMAL_STATUS_MODERATE) 1 else 0
                    },
                )
                if (end != Dig.End.HOT) listOf(looks, digs).forEach { it.good() }
                if (plan.floor > floor) {
                    floor = plan.floor
                    Treasures.enough(context, floor)
                }
                if (end == Dig.End.HOT) Toast.makeText(context, "Dein Handy ist warm geworden. Lass es kurz abkühlen und such dann weiter.", Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "Die Suche hat nicht geklappt. Versuch es noch mal.", Toast.LENGTH_LONG).show()
            } catch (e: OutOfMemoryError) {
                Toast.makeText(context, "Dafür reicht der Arbeitsspeicher gerade nicht.", Toast.LENGTH_LONG).show()
            }
            searching = false
        }
    }

    val here = remember(photos) { photos?.associate { it.uri to it.dated } }
    // Was inzwischen gelöscht wurde, zählt nicht mehr
    val best = remember(here, known) { here?.let { h -> Treasures.best(known.values.filter { it != null && it.uri in h }) { h[it] == true } } }
    // Die Farben kommen nach und nach dazu, mehrere auf einmal, damit sich die Reihen nicht ständig umordnen
    LaunchedEffect(best) {
        best.orEmpty().filter { it.uri !in page.tints }.chunked(24).forEach { some ->
            page.tints.putAll(coroutineScope { some.map { t -> async { t.uri to Previews.tint(context, t.uri, t.edit) } }.awaitAll() })
        }
    }
    val tints = page.tints.toMap().mapNotNull { (u, t) -> t?.let { u to it } }.toMap()
    val shelves = remember(best, liked, trips, tints) { best?.let { Shelves.of(it, liked, MotifNames.of(context)::get, trips, tints) { u -> here?.get(u) == true } }.orEmpty() }
    val today = remember(best) { best?.takeIf { it.size >= Shelf.LEAST }?.let { Treasures.today(context, it) } }
    fun open(t: Treasure) {
        take(context, t)
        searching = false
        onOpen(t.uri)
    }
    fun like(t: Treasure, on: Boolean) {
        Treasures.like(context, t.uri, on)
        liked = if (on) liked - t.uri + t.uri else liked - t.uri
    }
    fun note(t: Treasure, found: Treasure?) {
        Treasures.note(context, t.uri, found)
        known = known + (t.uri to found)
    }
    val view: suspend (Treasure) -> TreasureView? = { Previews.of(context, it) }

    making?.let { (what, shots) ->
        fun done() { making = null }
        when (what) {
            Together.POST -> return PostRoute(shots, fit, onBack = ::done)
            Together.FILM -> return ShowRoute(shots, fit, ::done)
            Together.COLLAGE -> return CollageRoute(shots, piece, ::done)
            Together.FEED -> return FeedRoute(shots, onBack = ::done)
            else -> Unit
        }
    }
    page.shelf?.let { s ->
        fun close() { if (page.busy == null) page.shelf = null }
        BackHandler(onBack = ::close)
        return ShelfScreen(
            s.shelf, s.order, page.busy, view, onToggle = s::toggle, onOpen = ::open,
            onUse = { what ->
                if (page.busy != null) return@ShelfScreen
                searching = false
                page.busy = "Holt die Fotos"
                Errands.run(context, { page.busy = null }) {
                    val order = s.order
                    val now = withContext(Dispatchers.IO) { Gallery.where(context, order.map { it.uri }) }
                    val gone = order.filter { now[it.uri] == Gallery.Where.NOWHERE || now[it.uri] == Gallery.Where.TRASH }
                    s.chosen.removeAll(gone)
                    val left = order - gone.toSet()
                    val lost = if (gone.isEmpty()) null else if (gone.size == 1) "Ein Foto gibt es nicht mehr." else "${gone.size} Fotos gibt es nicht mehr."
                    if (left.size !in what.count) return@run lost
                    val shots = left.map { take(context, it) }
                    if (what != Together.SAVE) {
                        making = what to shots
                        return@run lost
                    }
                    // Das erste zuletzt, dann steht es in der Galerie vorn
                    shots.reversed().forEachIndexed { i, shot ->
                        page.busy = "Speichert ${i + 1} von ${shots.size}"
                        export(context, shot.uri, Library.edit(context, shot.uri), insta = false, share = false)
                    }
                    if (shots.size == 1) Errands.SAVED else "${shots.size} Fotos in der Galerie gespeichert"
                }
            },
            onBack = ::close,
        )
    }
    page.sifting?.let { rest ->
        fun close() { page.sifting = null; page.decided.clear() }
        BackHandler(onBack = ::close)
        return SiftScreen(
            rest, page.decided.count { it.second }, page.decided.isNotEmpty(), view,
            onDecide = { t, keep ->
                // Zweimal schnell getippt: Das zweite gälte sonst schon dem nächsten Bild
                if (page.sifting?.firstOrNull() == t) {
                    if (keep) like(t, true) else note(t, null)
                    page.decided += t to keep
                    page.sifting = rest - t
                }
            },
            onUndo = {
                page.decided.removeLastOrNull()?.let { (t, kept) ->
                    if (kept) like(t, false) else note(t, t)
                    page.sifting = listOf(t) + page.sifting.orEmpty()
                }
            },
            onChosen = {
                val mine = shelves.find { it.finds.isNotEmpty() && it.id.endsWith(Shelves.MINE) }
                close()
                page.shelf = mine?.let(::OpenShelf)
            },
            onBack = ::close,
        )
    }

    BackHandler(onBack = onBack)
    val seen = here?.keys?.count { it in known || it in glances } ?: 0
    val waiting = here?.keys?.filter { it in glances }.orEmpty()
    TreasuresScreen(
        TreasuresUi(
            access, best?.let { page.order.sort(it, tints) }, seen, here?.size ?: 0, searching, waiting.size,
            enough = floor > 0f && here != null && seen >= here.size && waiting.none { (glances[it] ?: 0f) >= floor },
            shelves, today, page.order, best.orEmpty().count { it.uri !in liked },
        ),
        TreasuresActions(
            open = ::open,
            hide = { t -> note(t, null); if (t.uri in liked) like(t, false) },
            search = { thorough = false; searching = it },
            rest = { thorough = true; searching = true },
            order = { page.order = it },
            shelf = { page.shelf = OpenShelf(it) },
            sift = { page.decided.clear(); page.sifting = best.orEmpty().filter { it.uri !in liked } },
            allow = { allow.launch(Gallery.permissions) },
            settings = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) },
            back = onBack,
        ),
        page.grid, view,
    )
}
