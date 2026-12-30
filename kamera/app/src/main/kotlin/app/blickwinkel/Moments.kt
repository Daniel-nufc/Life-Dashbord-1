package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Footage
import app.blickwinkel.composer.Moment
import app.blickwinkel.composer.Tilt
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ein Fund zum Ansehen: fertig zugeschnitten und mit Filter. [tilt]: wie schief das Bild im Video steht. */
class Still(val second: Float, val image: Bitmap, val edit: Edit, val tilt: Tilt?)

/**
 * Sucht die besten Einzelbilder eines Videos und speichert, was gefällt. Lebt länger als die Seite: Wer einen Fund bearbeitet
 * und zurückkommt, will nicht noch einmal warten.
 * [dig]: siehe [CameraEngine.moments].
 */
@Stable
class MomentHunt(
    private val context: Context, private val scope: CoroutineScope, private val dig: suspend (Footage, (Float) -> Unit) -> List<Moment>,
    private val read: (Context, Uri) -> Scan = ::VideoScan,
    private val save: suspend (Context, Bitmap) -> Uri = { c, b -> PhotoStore.saveShot(c, b, "Moment") },
    private val say: (Context, String) -> Unit = Errands::toast,
) {
    /** Wie weit die Suche ist, 0..1; null = es läuft keine. */
    var progress by mutableStateOf<Float?>(null)
        private set
    /** null = noch kein Video. */
    var found by mutableStateOf<List<Still>?>(null)
        private set
    val picked = mutableStateListOf<Still>()
    /** Schon gespeicherte: Sie liegen unter „Fotos“ und kommen nicht ein zweites Mal dorthin. */
    val saved = mutableStateListOf<Still>()
    var saving by mutableStateOf<String?>(null)
        private set
    private var video: Uri? = null
    /** Die Seite wurde verlassen, und das Gefilmte darf weg. */
    private var left = false
    private var job: Job? = null
    /** Was aus welchem Video schon gespeichert ist, auch wenn man es später noch einmal aussucht. */
    private val kept = HashSet<Pair<Uri, Float>>()

    fun start(uri: Uri) {
        stop()
        left = false
        video = uri
        progress = 0f
        job = scope.launch {
            val me = currentCoroutineContext()[Job]
            // Eine abgebrochene Suche schreibt nichts mehr, auch wenn sie noch kurz ausläuft
            fun mine() = job === me && video == uri
            var film: Scan? = null
            try {
                withContext(Dispatchers.IO) { film = read(context, uri) }
                val work = currentCoroutineContext()
                val all = film!!.let { f -> dig(f) { p -> work.ensureActive(); scope.launch { if (mine() && progress != null) progress = p } }.let { all -> all.mapNotNull { still(f, it) }.also { if (it.isEmpty() && all.isNotEmpty()) throw IOException("keine Bilder") } } }
                found = all
                saved += all.filter { uri to it.second in kept }
                if (all.isEmpty()) say(context, "In diesem Video habe ich kein gutes Foto gefunden.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                if (mine()) say(context, Errands.NO_MEMORY)
            } catch (e: Exception) {
                if (mine()) say(context, "Das Video ließ sich nicht lesen.")
            } finally {
                film?.close()
                if (mine()) progress = null
            }
        }
    }

    /** null = dieses eine Bild ist nicht lesbar; die anderen Funde bleiben. */
    private suspend fun still(film: Scan, m: Moment): Still? = withContext(Dispatchers.Default) {
        val small = film.small(m.second, 1300) ?: return@withContext null
        val tilt = film.tilt(m.second)
        val edit = Edit().with(m.proposal)
        Still(m.second, PhotoStore.applyLook(PhotoStore.cut(PhotoStore.leveled(small, tilt, edit), edit), edit.look, edit.amount, mood = edit.mood, face = edit.face), edit, tilt)
    }

    fun toggle(s: Still) {
        if (saving == null && s !in saved && !picked.remove(s)) picked += s
    }

    /** Aus diesem Video wird gerade noch gespeichert. */
    private var reading: Uri? = null

    /** Legt die Gewählten in voller Größe unter „Fotos“, bearbeitbar wie jede Aufnahme. Ein einzelner öffnet sich gleich, siehe [onOne]. */
    fun keep(onOne: (Uri) -> Unit) {
        val uri = video ?: return
        val all = picked.sortedBy { it.second }
        if (saving != null || all.isEmpty()) return
        saving = "Speichert"
        reading = uri
        // Läuft zu Ende, auch wenn man inzwischen weitergeht
        Errands.run(context, { saving = null; reading = null; if (left) PhotoStore.dropMomentFile(context, uri) }, say) {
            var last: Uri? = null
            val again = try {
                withContext(Dispatchers.IO) { read(context, uri) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@run GONE
            }
            again.use { film ->
                all.forEachIndexed { i, s ->
                    if (all.size > 1) saving = "Speichert ${i + 1} von ${all.size}"
                    val b = withContext(Dispatchers.IO) { film.full(s.second) } ?: return@run GONE
                    last = save(context, b).also { at ->
                        s.tilt?.let { PhotoStore.rememberTilt(context, at, it) }
                        Library.saveEdit(context, at, s.edit)
                        Library.chosen(context, at)
                    }
                    kept += uri to s.second
                    if (video == uri) {
                        saved += s
                        picked -= s
                    }
                }
            }
            if (all.size == 1 && video == uri) null.also { onOne(last!!) } else if (all.size == 1) "Das Foto liegt unter „Fotos“" else "${all.size} Fotos liegen unter „Fotos“"
        }
    }

    private companion object {
        const val GONE = "Das Video lässt sich nicht mehr lesen. Liegt es noch in der Galerie?"
    }

    /** Suche abbrechen und alles vergessen. */
    fun stop() {
        job?.cancel()
        video = null
        progress = null
        found = null
        picked.clear()
        saved.clear()
    }

    /** Die Seite ist zu: Auch das eben Gefilmte kann weg. Läuft noch das Speichern, erst danach. */
    fun leave() {
        stop()
        left = true
        PhotoStore.dropMomentFiles(context, keep = reading)
    }
}

/** „0:07“ */
internal fun clock(second: Float) = second.toInt().let { String.format(Locale.GERMANY, "%d:%02d", it / 60, it % 60) }

@Composable
fun MomentsRoute(hunt: MomentHunt, onOpen: (Uri) -> Unit, onBack: () -> Unit) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(hunt::start) }
    fun choose() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    val context = LocalContext.current
    var own by rememberSaveable { mutableStateOf<String?>(null) }
    var storing by remember { mutableStateOf(false) }
    val film = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        // Manche Kamera-Apps melden „abgebrochen“, obwohl das Video da ist
        own?.let(Uri::parse)?.takeIf { ok || (PhotoStore.momentFileOf(context, it)?.length() ?: 0) > 0 }?.let(hunt::start)
    }
    fun record() {
        val to = PhotoStore.shareUri(context, PhotoStore.momentFile(context))
        own = to.toString()
        // Ohne Kamera-Erlaubnis oder ohne Kamera-App geht nur die Galerie
        runCatching { film.launch(to) }.onFailure { Errands.toast(context, "Filmen geht hier nicht. Nimm ein Video aus der Galerie.") }
    }
    fun leave() {
        hunt.leave()
        onBack()
    }
    var asking by remember { mutableStateOf(false) }
    fun back() {
        if (storing) return
        // Selbst Gefilmtes gäbe es nach dem Verlassen nirgends mehr
        if (PhotoStore.momentFiles(context).isEmpty()) return leave()
        if (hunt.saving != null) Errands.toast(context, "Einen Moment, ich speichere noch.") else asking = true
    }
    if (asking) DropFilmDialog({ asking = false }, onDrop = { asking = false; leave() }) {
        asking = false
        storing = true
        Errands.run(context, { storing = false }) {
            val all = PhotoStore.momentFiles(context)
            // Erst wenn es sicher in der Galerie liegt, darf das Original weg
            for (f in all) Film.save(context, f).also { f.delete() }
            leave()
            if (all.size == 1) "Das Video liegt in der Galerie." else "${all.size} Videos liegen in der Galerie."
        }
    }
    BackHandler(onBack = ::back)
    MomentsScreen(hunt.progress, hunt.found, hunt.picked, hunt.saved, if (storing) "Speichert das Video" else hunt.saving, hunt::toggle, { hunt.keep(onOpen) }, ::choose, ::record, ::back)
}

@Composable
fun DropFilmDialog(onClose: () -> Unit, onDrop: () -> Unit, onKeep: () -> Unit) = AlertDialog(
    onClose,
    confirmButton = { QuietButton("In die Galerie", color = Yellow, onClick = onKeep) },
    dismissButton = { QuietButton("Verwerfen", onClick = onDrop) },
    title = { Text("Was wird aus dem Video?") },
    text = { Text("Du hast es nur für diese Seite gefilmt. Verworfen ist es weg, gespeicherte Fotos daraus bleiben.") },
    containerColor = Panel, shape = Corner,
)

@Composable
fun MomentsScreen(
    progress: Float?, found: List<Still>?, picked: List<Still>, saved: List<Still>, saving: String?,
    onToggle: (Still) -> Unit, onKeep: () -> Unit, onPick: () -> Unit, onFilm: () -> Unit, onBack: () -> Unit,
) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead("Beste Momente", onBack) { if (progress == null && !found.isNullOrEmpty() && saving == null) QuietButton("Anderes Video", onClick = onPick) }
    if (progress != null) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            CircularProgressIndicator({ progress }, color = Yellow, trackColor = Panel)
            Text("Ich suche die besten Bilder, ${percentText(progress, false)} %", style = Heading)
            Text("Lass die App so lange offen.", style = Small)
        }
        return@Column
    }
    if (found.isNullOrEmpty()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
            Text("Film einfach drauflos. Das Foto suche ich.", Modifier.padding(top = 8.dp), style = Title)
            Text("Ich gehe das ganze Video durch und nehme die Augenblicke, in denen es scharf ist, die Augen offen sind und das Bild gut aufgebaut ist. Zuschnitt und Filter sind gleich dabei.")
            Text("Am besten in 4K filmen und langsam bewegen. Videos aus der Galerie bleiben, wie sie sind.", style = Small)
        }
        Text("Frisch gefilmt braucht keinen Speicher: Beim Verlassen der Seite frage ich, ob das Video weg kann.", Modifier.padding(horizontal = 16.dp), style = Small)
        Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(8.dp)) {
            ActionButton("Jetzt filmen", Modifier.weight(1f), enabled = saving == null, onClick = onFilm)
            ActionButton("Video wählen", Modifier.weight(1f), enabled = saving == null, strong = true, onClick = onPick)
        }
        return@Column
    }
    LazyVerticalGrid(
        GridCells.Adaptive(150.dp), Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(found, { _, s -> s.second }) { i, s ->
            val on = s in picked
            val done = s in saved
            Column {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(4f / 5).clip(FrameCorner).background(Panel)
                        .toggleable(on, enabled = !done && saving == null, role = Role.Checkbox) { onToggle(s) }.marked(on),
                ) { Image(s.image.asImageBitmap(), "Bild ${i + 1} bei ${clock(s.second)}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                Text(if (done) "Gespeichert" else clock(s.second), Modifier.padding(top = 4.dp).clearAndSetSemantics { }, style = Small, color = if (done) Yellow else Soft)
            }
        }
    }
    Text(if (picked.isEmpty()) "Tippe an, was du behalten willst." else "Gespeichert wird in voller Größe. Bearbeiten geht danach.", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = Small)
    ActionButton(
        saving ?: if (picked.size > 1) "${picked.size} Fotos speichern" else "Speichern und ansehen",
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp), strong = true, enabled = saving == null && picked.isNotEmpty(), onClick = onKeep,
    )
}
