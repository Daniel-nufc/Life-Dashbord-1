package app.blickwinkel

import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CleanupRoute(freshen: suspend (Bitmap) -> Fresh, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    var access by remember { mutableStateOf(Gallery.access(context)) }
    var pile by remember { mutableStateOf(Pile.PHOTOS) }
    var order by remember { mutableStateOf(Order.BIG) }
    /** Noch nicht Entschiedenes aus allen Alben. */
    var open by remember { mutableStateOf<List<Media>?>(null) }
    var album by remember { mutableStateOf<String?>(null) }
    val history = remember { mutableStateListOf<Media>() }
    var queue by remember { mutableStateOf(Gallery.queue(context)) }
    var trash by remember { mutableStateOf(Gallery.trash(context)) }
    var reload by remember { mutableIntStateOf(0) }
    var revising by remember { mutableStateOf<Media?>(null) }
    var inTrash by remember { mutableStateOf(false) }
    val pictures = remember { LruCache<String, Bitmap>(6) }
    val albums = remember(open) { Gallery.albums(open.orEmpty()) }
    val rest = remember(open, album) { album.let { a -> if (a == null) open else open?.filter { it.album == a } } }

    fun refresh() {
        queue = Gallery.queue(context)
        trash = Gallery.trash(context)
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
        if (access == Gallery.Access.NONE) return@LaunchedEffect
        Gallery.clean(context)
        refresh()
        open = runCatching { Gallery.open(context, pile, order) }.getOrDefault(emptyList())
    }

    // Android fragt selbst noch einmal nach; erst bei Ja wird die Merkliste geändert
    var after by remember { mutableStateOf<(() -> Unit)?>(null) }
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) after?.invoke()
        after = null
        refresh()
    }
    fun ask(then: () -> Unit, request: () -> PendingIntent) = try {
        after = then
        system.launch(IntentSenderRequest.Builder(request().intentSender).build())
    } catch (e: Exception) {
        after = null
        Toast.makeText(context, "Das hat nicht geklappt. Versuch es noch mal.", Toast.LENGTH_LONG).show()
    }

    fun decide(m: Media, keep: Boolean) {
        // Ein zweiter Tipp während der Bewegung darf das nächste Bild nicht treffen
        if (rest?.firstOrNull() != m) return
        if (keep) Gallery.keep(context, m.uri) else Gallery.discard(context, m.uri, m.size)
        history += m
        open = open?.minus(m)
        refresh()
    }

    val current = revising
    when {
        current != null -> ReviseRoute(current, freshen, { revising = null }) { replace ->
            revising = null
            decide(current, keep = !replace)
        }
        inTrash -> {
            BackHandler { inTrash = false }
            TrashScreen(
                trash,
                onRestore = { trash.let { all -> ask({ Gallery.forget(context, all); reload++ }) { Gallery.askRestore(context, all) } } },
                onEmpty = { trash.let { all -> ask({ Gallery.forget(context, all); Toast.makeText(context, "${sizeText(all.sumOf { it.size })} frei gemacht", Toast.LENGTH_LONG).show() }) { Gallery.askDelete(context, all) } } },
                onBack = { inTrash = false },
            )
        }
        else -> {
            BackHandler(onBack = onBack)
            SortScreen(
                SortUi(access, pile, order, rest, history.isNotEmpty(), queue.size, queue.sumOf { it.size }, trash.size, trash.sumOf { it.size }, albums, album, open?.size ?: 0),
                picture = { m ->
                    produceState(pictures[m.uri.toString()], m.uri) { if (value == null) value = Gallery.picture(context, m)?.also { pictures.put(m.uri.toString(), it) } }.value
                },
                motion = { m -> produceState(false, m.uri) { value = !m.video && Gallery.isMotionPhoto(context, m.uri) }.value },
                SortActions(
                    back = onBack, allow = { allow.launch(Gallery.permissions) }, pile = { pile = it; album = null }, order = { order = it },
                    keep = { decide(it, true) }, discard = { decide(it, false) },
                    undo = {
                        history.removeLastOrNull()?.let { m ->
                            Gallery.undo(context, m.uri)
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
                    toTrash = {
                        queue.let { all ->
                            ask({
                                Gallery.trashed(context, all)
                                history.clear()
                            }) { Gallery.askTrash(context, all) }
                        }
                    },
                    openTrash = { inTrash = true },
                    album = { album = it },
                    settings = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) },
                    startOver = {
                        Gallery.startOver(context)
                        reload++
                    },
                ),
            )
        }
    }
}

/** [onDone]: true = Original aussortieren, false = beide behalten. */
@Composable
private fun ReviseRoute(m: Media, freshen: suspend (Bitmap) -> Fresh, onBack: () -> Unit, onDone: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ui by remember(m) { mutableStateOf(ReviseUi(m, edit = Edit(straight = false))) }
    BackHandler { if (!ui.busy) onBack() }
    LaunchedEffect(m) {
        val raw = Gallery.picture(context, m)
        if (raw == null) {
            Toast.makeText(context, "Das Foto lässt sich nicht öffnen.", Toast.LENGTH_LONG).show()
            return@LaunchedEffect onBack()
        }
        ui = ui.copy(before = raw, motion = Gallery.isMotionPhoto(context, m.uri))
        launch {
            val k = 900f / maxOf(raw.width, raw.height, 900)
            val f = freshen(Bitmap.createScaledBitmap(raw, maxOf(8, (raw.width * k).toInt()), maxOf(8, (raw.height * k).toInt()), true))
            ui = ui.copy(fresh = f, edit = f.looks.first().let { (look, amount) -> ui.edit.copy(look = look, amount = amount) })
        }
        val room = Darkroom(raw, null, PhotoStore.Info("", Date(m.time)))
        snapshotFlow { ui.edit }.conflate().collect { e ->
            val after = room.render(e)
            ui = ui.copy(before = room.base(e), after = after)
        }
    }
    ReviseScreen(
        ui,
        ReviseActions(
            back = { if (!ui.busy) onBack() },
            edit = { if (!ui.busy) ui = ui.copy(edit = it) },
            save = {
                ui = ui.copy(busy = true)
                scope.launch {
                    val problem = try {
                        ui = ui.copy(saved = Refresher.save(context, m, ui.edit))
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
                ui.saved?.let { Gallery.keep(context, it.uri) }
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
