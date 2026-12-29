package app.blickwinkel

import android.graphics.Bitmap
import android.content.Context
import android.net.Uri
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Layers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Fertige Vorschaubilder der Bibliothek, je knapp 1 MB. */
internal val thumbs = LruCache<String, Bitmap>(60)

/** Nie alle sichtbaren zugleich: Für einen engen Ausschnitt wird das Foto groß geladen. */
private val hands = Semaphore(3)

/** Was auf der Seite „Fotos“ noch läuft. Bleibt bestehen, wenn man sie verlässt: Sonst zeigte sie danach weder den Fortschritt noch die neuen Fotos. */
private object LibraryWork {
    var busy by mutableStateOf<String?>(null)
    /** Zählt hoch, wenn sich Fotos oder Bearbeitungen geändert haben: Dann entstehen Liste und Vorschaubilder neu. */
    var version by mutableIntStateOf(0)
}

/** [fit]: welcher Teil eines Fotos in ein Seitenverhältnis passt, [piece]: was in der Collage nicht abgeschnitten werden darf. */
@Composable
internal fun LibraryRoute(piece: suspend (Bitmap) -> Piece, fit: suspend (Bitmap, Float) -> Frame, depth: suspend (Bitmap) -> Layers?, arriving: Boolean, onOpen: (Uri) -> Unit, onTreasures: () -> Unit, onMoments: () -> Unit, onOutings: () -> Unit, missions: MissionWatch, onMissions: () -> Unit, go: (Place) -> Unit, onMoves: () -> Unit = {}, onLiving: () -> Unit = {}, onShort: () -> Unit = {}) {
    BackHandler { go(Place.CAMERA) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shots by remember { mutableStateOf<List<Shot>?>(null) }
    suspend fun list(): List<Shot> = runCatching {
        // Nach einem Umzug hat Android vielleicht gerade wieder Fotos gefunden: erst ihre Bearbeitung zurückholen
        withContext(Dispatchers.IO) { Moving.settleNow(context) }
        Library.all(context)
    }.getOrElse {
        if (it is CancellationException) throw it
        Errands.toast(context, "Die Galerie antwortet gerade nicht. Öffne die App noch mal.")
        shots.orEmpty()
    }
    fun refresh() = scope.launch { shots = list() }
    var picked by remember { mutableStateOf<List<Shot>?>(null) }
    val work = LibraryWork
    LaunchedEffect(work.version) { shots = list() }
    var here by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { here = false } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MOST_AT_ONCE)) { all ->
        // Läuft auch weiter, wenn man inzwischen fotografiert: Sonst kämen die letzten schief und mit Filter herein
        if (all.isNotEmpty()) Errands.run(context, { work.busy = null }) {
            all.forEachIndexed { i, u ->
                work.busy = if (all.size == 1) "Holt das Foto" else "Holt ${i + 1} von ${all.size}"
                Library.import(context, u)
                Library.welcome(context, u)
            }
            work.version++
            if (all.size == 1 && here) null.also { onOpen(all[0]) } else if (all.size == 1) "Das Foto liegt unter „Fotos“" else "${all.size} Fotos geholt"
        }
    }
    val remover = rememberRemover { refresh() }
    // Was gerade aus den gewählten Fotos entsteht
    var making by remember { mutableStateOf<Pair<Together, List<Shot>>?>(null) }
    fun done() { making = null }
    making?.let { (what, all) ->
        when (what) {
            Together.POST -> return PostRoute(all, fit, onBack = ::done)
            Together.FILM -> return ShowRoute(all, fit, onBack = ::done)
            Together.COLLAGE -> return CollageRoute(all, piece, ::done)
            Together.FEED -> return FeedRoute(all, onBack = ::done)
            else -> Unit
        }
    }

    fun make(what: Together) {
        val all = picked.orEmpty()
        when (what) {
            Together.SAVE -> {
                work.busy = "Speichert"
                Errands.run(context, { work.busy = null; picked = null }) { saveEach(context, all) { work.busy = it } }
            }
            Together.SHARE -> scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    Errands.attempt(Errands.NOT_SHARED) {
                        val out = each(context, all, "Bereitet vor", share = true) { work.busy = it }
                        if (out.any { it != null }) sendPhotos(context, out.filterNotNull(), null)
                        out.count { it == null }.takeIf { it > 0 }?.let(::failed)
                    }?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                } finally {
                    work.busy = null
                }
            }
            else -> making = what to all
        }
    }
    // Neue Fotos schon hier ansehen, aber erst nach den Vorschaubildern
    missions.WhileOpen(pause = 1500)
    val find by produceState<Pair<Bitmap, Int>?>(null) { value = Treasures.findOfDay(context) }
    LibraryScreen(
        shots,
        thumb = { s ->
            val e = Library.edit(context, s.uri)
            val key = "${s.uri} ${e.encode()}"
            thumbs[key] ?: runCatching { hands.withPermit { Darkroom.open(context, s.uri, e.side(480, 2400)).render(e, border = false) } }.getOrNull()?.also { thumbs.put(key, it) }
        },
        picked, { picked = it }, work.busy ?: "Holt deine Bilder".takeIf { arriving },
        onOpen = { if (work.busy == null) onOpen(it.uri) },
        onImport = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onTogether = ::make, onTreasures = onTreasures, onMoments = onMoments, onOutings = onOutings, go = go, version = work.version, missions = missionText(missions.week), onMissions = onMissions, onMoves = onMoves, onLiving = onLiving, onShort = onShort, find = find?.first, finds = find?.second ?: 0,
    )
    making?.let { (what, all) ->
        when (what) {
            Together.DELETE -> DeleteDialog(all.count { !it.imported }, all.count { it.imported }, ::done) {
                picked = null
                remover.remove(all)
            }
            Together.LOOK -> AlertDialog(
                ::done,
                confirmButton = {
                    QuietButton("Übernehmen", color = Yellow) {
                        done()
                        val from = all.first().uri
                        val to = all.drop(1).map { it.uri }
                        work.busy = "Überträgt den Look"
                        Errands.run(context, { work.busy = null; picked = null }) {
                            // Nebel oder „Nur Himmel“ brauchen die Karte des Fotos, und die entsteht sonst erst im Editor
                            if (Library.edit(context, from).needsLayers) to.forEachIndexed { i, u ->
                                work.busy = "Überträgt ${i + 1} von ${to.size}"
                                Library.learnLayers(context, u, depth)
                            }
                            Library.copyLook(context, from, to)
                            thumbs.evictAll()
                            work.version++
                            null
                        }
                    }
                },
                dismissButton = { QuietButton("Abbrechen", onClick = ::done) },
                title = { Text("Gleicher Look für alle?") },
                text = { Text((if (all.size == 2) "Das zweite Foto bekommt" else "Die anderen ${all.size - 1} Fotos bekommen") + " Filter und Regler vom ersten. Zuschnitt und Geputztes bleiben, wie sie sind.") },
                containerColor = Panel, shape = Corner,
            )
            else -> Unit
        }
    }
}

/** So viele Fotos lassen sich auf einmal hereinholen. */
private const val MOST_AT_ONCE = 50

@Composable
internal fun CollageRoute(shots: List<Shot>, piece: suspend (Bitmap) -> Piece, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by remember { mutableStateOf(Format.STORY) }
    var paper by remember { mutableStateOf(Paperstock.WHITE) }
    val edits = remember { shots.map { shared(context, it.uri).copy(stamp = false) } }
    val out = rememberDelivery(listOf("Collage", shots.indices.map { shots[it].uri to edits[it].encode() }))
    val pieces by produceState<List<Piece>?>(null) {
        val all = shots.indices.mapNotNull { i ->
            try {
                // Das größte Feld ist rund 1500 Punkte breit
                piece(Darkroom.open(context, shots[i].uri, edits[i].side(PIECE)).render(edits[i], border = false).within(PIECE))
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                null
            } catch (e: Exception) {
                null
            }
        }
        if (all.size >= 2) {
            value = all
            if (all.size < shots.size) Toast.makeText(context, if (shots.size - all.size == 1) "Ein Foto ließ sich nicht mehr öffnen und fehlt hier." else "${shots.size - all.size} Fotos ließen sich nicht mehr öffnen und fehlen hier.", Toast.LENGTH_LONG).show()
        }
        else {
            Toast.makeText(context, "Diese Fotos lassen sich nicht mehr öffnen.", Toast.LENGTH_LONG).show()
            onBack()
        }
    }
    /** Das Bild und wofür es steht: Beim Umschalten ist kurz noch das alte zu sehen. */
    val image by produceState<Pair<Any, Bitmap>?>(null, pieces, format, paper) { value = pieces?.let { (format to paper) to withContext(Dispatchers.Default) { drawCollage(it, format, paper, COLLAGE_WIDTH) } } }

    fun share(app: String?) {
        val b = image?.second ?: return
        out.share(scope) { sendPhoto(context, PhotoStore.share(context, if (app == null) b else PhotoStore.forInstagram(b)), app) }
    }
    CollageScreen(
        image?.second, pieces?.size ?: shots.size, format, paper, out.busy, { format = it }, { paper = it },
        onSave = { image?.let { (now, b) -> out.save(now) { PhotoStore.save(context, b) } } },
        onShare = { share(null) }, onInstagram = { share("com.instagram.android") }, onBack = onBack,
    )
}

/** Eine Collage, so breit in Bildpunkten: genug für Instagram und zum Ausdrucken in klein. */
private const val COLLAGE_WIDTH = 1620
private const val PIECE = 2100

/** Alle fertig bearbeitet und in voller Größe, eins nach dem anderen. null = ging nicht, etwa weil das Foto gelöscht ist; die anderen kommen trotzdem. */
private suspend fun each(context: Context, all: List<Shot>, what: String, share: Boolean, step: (String) -> Unit): List<Uri?> = all.mapIndexed { i, s ->
    step("$what ${i + 1} von ${all.size}")
    var out: Uri? = null
    Errands.attempt { out = export(context, s.uri, Library.edit(context, s.uri), insta = false, share = share); null }
    out
}

private fun failed(n: Int) = if (n == 1) "1 Foto ließ sich nicht öffnen oder speichern." else "$n Fotos ließen sich nicht öffnen oder speichern."

/** Speichert alle in die Galerie und sagt, was daraus wurde. [step]: was gerade läuft. */
internal suspend fun saveEach(context: Context, all: List<Shot>, step: (String) -> Unit): String {
    // Das letzte zuerst, dann steht in der Galerie das zuerst gewählte vorn
    val order = all.reversed()
    val out = each(context, order, "Speichert", share = false, step)
    val fresh = out.zip(order).count { (u, s) -> u != null && u != s.uri }
    val lost = out.count { it == null }
    val text = if (fresh == 0) Errands.KNOWN else if (fresh == 1) Errands.SAVED else "$fresh Fotos in der Galerie gespeichert"
    return if (lost == 0) text else if (lost == all.size) failed(lost) else "$text. ${failed(lost)}"
}
