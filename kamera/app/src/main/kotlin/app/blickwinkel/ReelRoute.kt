package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Layers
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
            val room = Darkroom.open(context, uri, 3000)
            val finished = room.render(edit.copy(border = Border.NONE))
            val (whole, crop) = room.whole(edit)
            value = withContext(Dispatchers.Default) { ReelMaker(whole, finished, crop) }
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
private enum class Pace(val title: String) { REVEAL("Aufdecken"), CALM("Ruhig"), QUICK("Zügig") }

/**
 * Ein Video aus mehreren Fotos, jedes mit seiner Bearbeitung und dem Ausschnitt, der hochkant am besten passt.
 * [reveal]: Es sind Schätze, das Video zeigt erst das ganze alte Foto und dann, was darin steckt.
 */
@Composable
internal fun ShowRoute(shots: List<Shot>, fit: suspend (Bitmap, Float) -> Frame, reveal: Boolean = false, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val work = rememberFilmWork(shots.map { it.uri to Library.edit(context, it.uri).encode() })
    var pace by remember { mutableStateOf(if (reveal) Pace.REVEAL else Pace.CALM) }
    var ready by remember { mutableIntStateOf(0) }
    /** Eins nach dem anderen zurechtlegen; geht eins nicht auf, ist die Seite zu Ende. */
    suspend fun <T> each(side: Int, make: suspend (Darkroom, Edit) -> T): List<T>? {
        ready = 0
        var all: List<T>? = null
        val text = Errands.attempt {
            all = shots.map { s -> make(Darkroom.open(context, s.uri, side), Library.edit(context, s.uri).copy(stamp = false)).also { ready++ } }
            null
        }
        if (text != null) {
            Toast.makeText(context, if (text == Errands.FAILED) "Eins dieser Fotos lässt sich nicht mehr öffnen." else text, Toast.LENGTH_LONG).show()
            onBack()
        }
        return all
    }
    // Beides zusammen wäre viel Speicher: Es liegt immer nur da, was die gewählte Art braucht
    val photos by produceState<List<Bitmap>?>(null, pace == Pace.REVEAL) {
        value = null
        if (pace != Pace.REVEAL) value = each(2600) { room, e ->
            val b = room.render(e, border = false)
            val f = fit(b, Film.WIDTH / Film.HEIGHT.toFloat())
            withContext(Dispatchers.Default) { PhotoStore.cutOut(b, f, ShowFilm.PHOTO_WIDTH) }
        }
    }
    val parts by produceState<List<ReelMaker>?>(null, pace == Pace.REVEAL) {
        value = null
        // Hier bleibt jedes Foto ganz im Speicher, viele darum etwas kleiner
        if (pace == Pace.REVEAL) value = each(if (shots.size > 5) 2000 else 2600) { room, e ->
            val done = room.render(e, border = false)
            val (whole, crop) = room.whole(e)
            withContext(Dispatchers.Default) { ReelMaker(whole, done, crop) }
        }
    }
    val film = remember(photos, parts, pace) { if (pace == Pace.REVEAL) parts?.let(::RevealFilm) else photos?.let { ShowFilm(it, if (pace == Pace.QUICK) 1.1f else 2f) } }
    FilmScreen(
        "Video aus ${shots.size} Fotos", film, 0.5f, if (film == null) "Ich lege die Fotos zurecht, ${minOf(ready + 1, shots.size)} von ${shots.size}" else "${film.seconds.roundToInt()} Sekunden, hochkant für Story oder Reel", work.part,
        onSave = { film?.let { work.save(pace, it) } }, onShare = { film?.let { work.share(scope, pace, it, null) } }, onInstagram = { film?.let { work.share(scope, pace, it, "com.instagram.android") } }, onBack = onBack,
    ) {
        Pace.entries.filter { it != Pace.REVEAL || reveal }.forEach { p -> Option(p.title, pace == p) { if (work.part == null) pace = p } }
    }
}
