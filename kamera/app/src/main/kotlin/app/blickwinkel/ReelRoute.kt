package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mood
import app.blickwinkel.composer.Show
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Das fertige Foto als kurzes Video. */
@Composable
internal fun ReelRoute(uri: Uri, edit: Edit, depth: suspend (Bitmap) -> Layers?, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(Motion.FRAME) }
    var done by remember { mutableStateOf<Bitmap?>(null) }
    val maker by produceState<ReelMaker?>(null, uri) {
        try {
            val room = Darkroom.open(context, uri, edit.side(3000))
            val finished = room.render(edit.copy(border = Border.NONE))
            val (whole, crop) = room.whole(edit)
            value = withContext(Dispatchers.Default) { ReelMaker(whole.within(3000), finished, crop) }
            done = finished
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Toast.makeText(context, "Das Foto ließ sich nicht öffnen.", Toast.LENGTH_LONG).show()
            onBack()
        } catch (e: OutOfMemoryError) {
            Toast.makeText(context, "Dafür reicht der Arbeitsspeicher gerade nicht.", Toast.LENGTH_LONG).show()
            onBack()
        }
    }
    // Die Tiefe wird erst gerechnet, wenn jemand die 3D-Bewegung antippt, und dann behalten
    var relief by remember { mutableStateOf<Pair<ReliefFilm, Boolean>?>(null) }
    LaunchedEffect(kind, done) {
        val photo = done ?: return@LaunchedEffect
        if (kind != Motion.DEPTH || relief != null) return@LaunchedEffect
        val layers = depth(photo)
        if (layers == null) {
            Toast.makeText(context, "Die Tiefe ließ sich hier nicht erkennen.", Toast.LENGTH_LONG).show()
            kind = Motion.FRAME
        } else relief = withContext(Dispatchers.Default) { ReliefFilm(photo, layers) to (layers.spread() < 0.2f) }
    }
    val film: Film? = if (kind == Motion.FRAME) maker else relief?.first
    val hint = when {
        kind == Motion.DEPTH -> if (relief?.second == true) "Alles ist gleich weit weg, wenig Bewegung." else "Das Motiv steht, drumherum bewegt es sich."
        (maker?.reel?.crop?.area ?: 0f) < 0.94f -> "Erst das ganze Bild, dann dein Ausschnitt."
        else -> "Mit einem Ausschnitt fährt die Kamera hinein."
    }
    val work = rememberFilmWork(uri to edit.encode())
    ReelScreen(
        film, kind, hint, work.part, onKind = { kind = it },
        onSave = { film?.let { work.save(kind, it) } }, onShare = { film?.let { work.share(scope, kind, it, null) } }, onInstagram = { film?.let { work.share(scope, kind, it, "com.instagram.android") } },
        onBack = onBack,
    )
}

/** Rechnet Videos und gibt sie weiter. Einmal gerechnet reicht für Speichern und Teilen; [key] sagt, welches gemeint ist. Bleibt wie [Delivery] über die Seite hinaus bestehen. */
class FilmWork(private val context: Context) {
    /** Wie weit das Video ist, 0 bis 1; null = gerade keins. */
    var part by mutableStateOf<Float?>(null)
        private set
    private val files = mutableMapOf<Any, File>()
    private val saved = mutableMapOf<Any, Uri>()

    private suspend fun file(key: Any, film: Film): File =
        files[key]?.takeIf { it.exists() } ?: PhotoStore.shareFile(context, "mp4").also { f -> film.write(f) { part = it } }.also { files[key] = it }

    /** Läuft weiter, auch wenn man die Seite verlässt. */
    fun save(key: Any, film: Film) {
        if (part != null) return
        part = 0f
        Errands.run(context, { part = null }) {
            if (saved[key]?.let { withContext(Dispatchers.IO) { Gallery.where(context, listOf(it)) }[it] } == Gallery.Where.GALLERY) Errands.KNOWN
            else {
                saved[key] = Film.save(context, file(key, film))
                Errands.SAVED
            }
        }
    }

    fun share(scope: CoroutineScope, key: Any, film: Film, app: String?) {
        if (part != null) return
        part = 0f
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                Errands.attempt(Errands.NOT_SHARED) {
                    sendPhoto(context, PhotoStore.shareUri(context, file(key, film)), app, "video/mp4")
                    null
                }?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
            } finally {
                part = null
            }
        }
    }
}

@Composable
fun rememberFilmWork(key: Any): FilmWork {
    val context = LocalContext.current.applicationContext
    return remember(key) { Errands.page("Video" to key) { FilmWork(context) } }
}

/** Wie die Fotos im gemeinsamen Video aufeinander folgen. */
private enum class Pace(val title: String, val hold: Float = 0f, val fade: Float = 0f) {
    REVEAL("Aufdecken"), CALM("Ruhig", 2f, Show.FADE),
    /** Mit hartem Schnitt: Bei gut einer Sekunde je Foto lägen sonst ein Drittel der Zeit zwei Gesichter übereinander. */
    QUICK("Zügig", 1.1f)
}

/**
 * Ein Video aus mehreren Fotos, jedes mit seiner Bearbeitung und dem Ausschnitt, der hochkant am besten passt.
 * [words]: was dabei steht, abschaltbar. [reveal]: Es sind Schätze, das Video zeigt erst das ganze alte Foto und dann, was darin steckt.
 */
@Composable
internal fun ShowRoute(shots: List<Shot>, fit: suspend (Bitmap, Float) -> Frame, reveal: Boolean = false, tools: SeriesTools = SeriesTools(), words: ShowWords? = null, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val edits = remember { shots.map { shared(context, it.uri).copy(stamp = false) } }
    val work = rememberFilmWork(shots.indices.map { shots[it].uri to edits[it].encode() })
    var pace by remember { mutableStateOf(if (reveal) Pace.REVEAL else Pace.CALM) }
    var written by remember { mutableStateOf(words != null) }
    /** null = jedes behält seinen. */
    var look by remember { mutableStateOf<Look?>(null) }
    var looks by remember { mutableStateOf<List<Pair<Look, Float>>?>(null) }
    /** Der Ausschnitt je Foto, einmal gesucht: Am Filter liegt er nicht. */
    val cuts = remember { mutableMapOf<Int, Frame>() }
    var ready by remember { mutableIntStateOf(0) }
    /** Eins nach dem anderen zurechtlegen; geht eins nicht auf, ist die Seite zu Ende. */
    suspend fun <T> each(side: Int, make: suspend (Int, Darkroom, Edit) -> T): List<T>? {
        ready = 0
        var all: List<T>? = null
        val text = Errands.attempt {
            val moods = mutableListOf<Mood>()
            val chosen = look?.let { l -> looks?.find { it.first == l } ?: (l to 0.9f) }
            all = shots.mapIndexed { i, s ->
                val room = tools.open(context, s.uri, edits[i].side(side))
                if (looks == null) moods += withContext(Dispatchers.Default) { moodOf(room, edits[i]) }
                make(i, room, edits[i].inSeries(chosen, 0f)).also { ready++ }
            }
            if (looks == null) looks = looksOf(moods)
            null
        }
        if (text != null) {
            Toast.makeText(context, if (text == Errands.FAILED) "Eins dieser Fotos lässt sich nicht mehr öffnen." else text, Toast.LENGTH_LONG).show()
            onBack()
        }
        return all
    }
    // Beides zusammen wäre viel Speicher: Es liegt immer nur da, was die gewählte Art braucht
    val photos by produceState<List<Bitmap>?>(null, pace == Pace.REVEAL, look) {
        value = null
        if (pace != Pace.REVEAL) value = each(2600) { i, room, e ->
            val b = room.render(e, border = false)
            val f = cuts.getOrPut(i) { fit(b, Film.WIDTH / Film.HEIGHT.toFloat()) }
            withContext(Dispatchers.Default) { PhotoStore.cutOut(b, f, ShowFilm.PHOTO_WIDTH) }
        }
    }
    val parts by produceState<List<ReelMaker>?>(null, pace == Pace.REVEAL, look) {
        value = null
        if (pace == Pace.REVEAL) value = each(DONE) { _, room, e ->
            val done = room.render(e, border = false)
            val (whole, crop) = room.whole(e)
            // Groß ist immer nur eins offen. Liegen bleiben das ganze Foto, bei vielen etwas kleiner, und der fertige Ausschnitt so scharf, wie das Video ist
            withContext(Dispatchers.Default) { ReelMaker(whole.within(if (shots.size > 5) 2000 else 2600), done.within(DONE), crop) }
        }
    }
    val film = remember(photos, parts, pace, written) {
        if (pace == Pace.REVEAL) parts?.let(::RevealFilm) else photos?.let { ShowFilm(it, pace.hold, pace.fade, words.takeIf { written }, if (written) CaptionFont.BOLD.face(context) else null) }
    }
    val key = Triple(pace, look, written)
    FilmScreen(
        "Video aus ${shots.size} Fotos", film, 0.5f, if (film == null) "Ich lege die Fotos zurecht, ${minOf(ready + 1, shots.size)} von ${shots.size}" else "${film.seconds.roundToInt()} Sekunden, hochkant für Story oder Reel", work.part,
        onSave = { film?.let { work.save(key, it) } }, onShare = { film?.let { work.share(scope, key, it, null) } }, onInstagram = { film?.let { work.share(scope, key, it, "com.instagram.android") } }, onBack = onBack,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                Pace.entries.filter { it != Pace.REVEAL || reveal }.forEach { p -> Option(p.title, pace == p) { if (work.part == null) pace = p } }
                if (words != null) Option("Mit Monaten", written) { if (work.part == null) written = !written }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Option("Wie jetzt", look == null) { if (work.part == null) look = null }
                (looks ?: listOf(Look.AUTO to 0.9f)).forEach { (l, _) -> Option(l.title, l == look) { if (work.part == null) look = l } }
            }
        }
    }
}

/** So lang bleibt die lange Seite des fertigen Ausschnitts beim „Aufdecken“: Das Video ist 1080 mal 1920 Punkte groß. */
private const val DONE = 1920
