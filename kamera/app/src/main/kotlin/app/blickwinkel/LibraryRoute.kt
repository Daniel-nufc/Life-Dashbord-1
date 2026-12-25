package app.blickwinkel

import android.graphics.Bitmap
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Fertige Vorschaubilder der Bibliothek, je knapp 1 MB. */
internal val thumbs = LruCache<String, Bitmap>(60)

/** [fit]: welcher Teil eines Fotos in ein Seitenverhältnis passt, [piece]: was in der Collage nicht abgeschnitten werden darf. */
@Composable
internal fun LibraryRoute(piece: suspend (Bitmap) -> Piece, fit: suspend (Bitmap, Float) -> Frame, onOpen: (Uri) -> Unit, onTreasures: () -> Unit, go: (Place) -> Unit) {
    BackHandler { go(Place.CAMERA) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shots by remember { mutableStateOf<List<Shot>?>(null) }
    fun refresh() = scope.launch { shots = Library.all(context) }
    LaunchedEffect(Unit) { shots = Library.all(context) }
    var picked by remember { mutableStateOf<List<Shot>?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MOST_AT_ONCE)) { all ->
        if (all.isNotEmpty()) scope.launch {
            busy = "Einen Moment"
            try {
                all.forEach { Library.import(context, it) }
                shots = Library.all(context)
                all.forEach { Library.welcome(context, it) }
                if (all.size == 1) onOpen(all[0]) else Toast.makeText(context, "${all.size} Fotos geholt", Toast.LENGTH_SHORT).show()
            } finally {
                busy = null
            }
        }
    }
    val remover = rememberRemover { refresh() }
    // Was gerade aus den gewählten Fotos entsteht
    var making by remember { mutableStateOf<Pair<Together, List<Shot>>?>(null) }
    fun done() { making = null }
    making?.let { (what, all) ->
        when (what) {
            Together.POST -> return PostRoute(all, fit, onBack = ::done)
            Together.FILM -> return ShowRoute(all, fit, ::done)
            Together.COLLAGE -> return CollageRoute(all, piece, ::done)
            Together.FEED -> return FeedRoute(all, onBack = ::done)
            else -> Unit
        }
    }

    /** Alle fertig bearbeitet und in voller Größe, eins nach dem anderen. */
    suspend fun each(all: List<Shot>, what: String, share: Boolean): List<Uri> = all.mapIndexed { i, s ->
        busy = "$what ${i + 1} von ${all.size}"
        export(context, s.uri, Library.edit(context, s.uri), insta = false, share = share)
    }

    fun make(what: Together) {
        val all = picked.orEmpty()
        when (what) {
            Together.SAVE -> {
                busy = "Speichert"
                Errands.run(context, { busy = null; picked = null }) {
                    val fresh = each(all, "Speichert", share = false).zip(all).count { (out, s) -> out != s.uri }
                    if (fresh == 0) "Ist schon in deiner Galerie" else if (fresh == 1) Errands.SAVED else "$fresh Fotos in der Galerie gespeichert"
                }
            }
            Together.SHARE -> scope.launch {
                try {
                    Errands.attempt {
                        sendPhotos(context, each(all, "Bereitet vor", share = true), null)
                        null
                    }?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                } finally {
                    busy = null
                }
            }
            else -> making = what to all
        }
    }
    LibraryScreen(
        shots,
        thumb = { s ->
            val e = Library.edit(context, s.uri)
            val key = "${s.uri} ${e.encode()}"
            thumbs[key] ?: runCatching { Darkroom.open(context, s.uri, 420).render(e, border = false) }.getOrNull()?.also { thumbs.put(key, it) }
        },
        picked, { picked = it }, busy,
        onOpen = { if (busy == null) onOpen(it.uri) },
        onImport = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onTogether = ::make, onTreasures = onTreasures, go = go,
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
                        Library.copyLook(context, all.first().uri, all.drop(1).map { it.uri })
                        done()
                        picked = null
                        // Neue Liste, damit die Vorschaubilder neu entstehen
                        refresh()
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
private fun CollageRoute(shots: List<Shot>, piece: suspend (Bitmap) -> Piece, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by remember { mutableStateOf(Format.STORY) }
    var paper by remember { mutableStateOf(Paperstock.WHITE) }
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<Any?>(null) }
    val pieces by produceState<List<Piece>?>(null) {
        val all = shots.mapNotNull { s ->
            try {
                piece(Darkroom.open(context, s.uri, 1800).render(Library.edit(context, s.uri), border = false))
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                null
            } catch (e: Exception) {
                null
            }
        }
        if (all.size >= 2) value = all
        else {
            Toast.makeText(context, "Diese Fotos lassen sich nicht mehr öffnen.", Toast.LENGTH_LONG).show()
            onBack()
        }
    }
    val image by produceState<Bitmap?>(null, pieces, format, paper) { value = pieces?.let { withContext(Dispatchers.Default) { drawCollage(it, format, paper, COLLAGE_WIDTH) } } }

    fun share(app: String?) {
        val b = image ?: return
        if (busy) return
        busy = true
        scope.launch {
            try {
                Errands.attempt {
                    sendPhoto(context, PhotoStore.share(context, if (app == null) b else PhotoStore.forInstagram(b)), app)
                    null
                }?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
            } finally {
                busy = false
            }
        }
    }
    CollageScreen(
        image, shots.size, format, paper, busy, { format = it }, { paper = it },
        onSave = {
            val b = image
            val now = format to paper
            if (b != null && !busy) {
                busy = true
                Errands.run(context, { busy = false }) {
                    if (saved == now) "Ist schon in deiner Galerie"
                    else {
                        PhotoStore.save(context, b)
                        saved = now
                        Errands.SAVED
                    }
                }
            }
        },
        onShare = { share(null) }, onInstagram = { share("com.instagram.android") }, onBack = onBack,
    )
}

/** Eine Collage, so breit in Bildpunkten: genug für Instagram und zum Ausdrucken in klein. */
private const val COLLAGE_WIDTH = 1620
