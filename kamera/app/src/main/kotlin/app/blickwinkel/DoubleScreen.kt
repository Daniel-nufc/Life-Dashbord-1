package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.DoubleExposure
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.RgbImage
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [photo] = null: wird vorbereitet. [filled]: Ein zweites Foto ist schon gewählt. */
@Composable
fun DoubleScreen(
    photo: Bitmap?, filled: Boolean, style: DoubleExposure.Style, hint: String, busy: Boolean, onStyle: (DoubleExposure.Style) -> Unit, onPick: () -> Unit,
    onSave: () -> Unit, onShare: () -> Unit, onInstagram: () -> Unit, onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val now by rememberUpdatedState(style)
    val change by rememberUpdatedState(onStyle)
    // Was darunter liegt, soll keine Berührungen bekommen
    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { detectTapGestures { } }.safeDrawingPadding()) {
        BackHead("Doppelbelichtung", onBack)
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), Alignment.Center) {
            if (photo == null) CircularProgressIndicator(color = Yellow)
            else Image(
                photo.asImageBitmap(), "Doppelbelichtung",
                Modifier.aspectRatio(photo.width / photo.height.toFloat()).pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        now.let { change(it.copy(x = (it.x + 2 * pan.x / size.width).coerceIn(-1f, 1f), y = (it.y + 2 * pan.y / size.height).coerceIn(-1f, 1f), zoom = (it.zoom * zoom).coerceIn(1f, MOST_ZOOM))) }
                    }
                },
            )
        }
        Text(hint, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = Small, color = Soft)
        ActionButton(if (filled) "Anderes zweites Foto" else "Zweites Foto wählen", Modifier.fillMaxWidth().padding(horizontal = 12.dp), strong = !filled, enabled = photo != null, onClick = onPick)
        if (filled) {
            OptionRow(Modifier.padding(top = 8.dp)) { DoubleExposure.Ground.entries.forEach { g -> Option(g.title, g == style.ground) { change(style.copy(ground = g)) } } }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text("Stärke", Modifier.width(80.dp), style = Label)
                Scale(style.amount, { change(style.copy(amount = it)) }, "Stärke", Modifier.weight(1f))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
            val m = Modifier.weight(1f)
            val ready = photo != null && filled && !busy
            ActionButton("Speichern", m, enabled = ready, onClick = onSave)
            ActionButton("Teilen", m, enabled = ready, onClick = onShare)
            ActionButton("Instagram", m, strong = filled, enabled = ready, onClick = onInstagram)
        }
    }
}

private const val MOST_ZOOM = 4f

/** Das fertige Foto in groß und klein und die Silhouette darin. */
private class Exposure(val full: Bitmap, val small: Bitmap, val blend: DoubleExposure)

/** Ein zweites Foto in der Silhouette des fertigen Fotos. */
@Composable
internal fun DoubleRoute(
    uri: Uri, edit: Edit, depth: suspend (Bitmap) -> Layers?,
    open: suspend (Context, Uri, Int) -> Darkroom = { c, u, side -> Darkroom.open(c, u, side) },
    load: suspend (Context, Uri) -> Bitmap = { c, u -> PhotoStore.load(c, u, 2000) },
    save: suspend (Context, Bitmap) -> Uri = { c, b -> PhotoStore.save(c, b) },
    toast: (Context, String) -> Unit = { c, text -> Toast.makeText(c, text, Toast.LENGTH_LONG).show() },
    first: Uri? = null, onBack: () -> Unit,
) {
    val context = LocalContext.current
    fun say(text: String) = toast(context, text)
    var style by remember { mutableStateOf(DoubleExposure.Style()) }
    val scope = rememberCoroutineScope()
    val out = rememberDelivery(listOf("Doppelt", uri, edit.encode()), toast)
    var from by remember { mutableStateOf(first) }
    /** Woher [second] kommt; [from] ist beim Wechseln schon einen Moment weiter. */
    var loaded by remember { mutableStateOf<Uri?>(null) }
    var second by remember { mutableStateOf<RgbImage?>(null) }
    var shown by remember { mutableStateOf<Bitmap?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) from = it }

    /** Läuft, bis es klappt oder klar ist, warum nicht. */
    suspend fun <T> attempt(failed: String, work: suspend () -> T): T? = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        say(failed)
        null
    } catch (e: OutOfMemoryError) {
        say("Dafür reicht der Arbeitsspeicher gerade nicht.")
        null
    }

    val made by produceState<Exposure?>(null, uri) {
        value = attempt("Das Foto ließ sich nicht öffnen.") {
            val full = open(context, uri, 4000).render(edit.copy(border = Border.NONE, stamp = false))
            val k = minOf(1f, 1300f / maxOf(full.width, full.height))
            val small = Bitmap.createScaledBitmap(full, (full.width * k).roundToInt().coerceAtLeast(1), (full.height * k).roundToInt().coerceAtLeast(1), true)
            val layers = depth(small)
            val blend = layers?.let { withContext(Dispatchers.Default) { DoubleExposure(PhotoStore.rgb(small), it) } }
            if (blend?.useful == true) Exposure(full, small, blend)
            else null.also { say("Hier hebt sich kein Motiv klar ab. Am besten klappt es mit einer Person vor ruhigem Hintergrund.") }
        }
        if (value == null) onBack()
    }
    LaunchedEffect(from) {
        val u = from ?: return@LaunchedEffect
        attempt("Das Bild ließ sich nicht öffnen.") { load(context, u).let { b -> withContext(Dispatchers.Default) { PhotoStore.rgb(b) } } }?.let {
            second = it
            loaded = u
            style = style.copy(x = 0f, y = 0f, zoom = 1f)
        }
    }
    LaunchedEffect(made) {
        val m = made ?: return@LaunchedEffect
        // Beim Schieben immer nur den neuesten Stand rechnen
        snapshotFlow { second to style }.conflate().collect { (b, s) -> shown = if (b == null) m.small else PhotoStore.double(m.small, m.blend, b, s) }
    }

    /** null = noch nicht fertig geladen. */
    fun work(insta: Boolean): (suspend () -> Bitmap)? {
        val m = made ?: return null
        val b = second ?: return null
        val s = style
        return { PhotoStore.double(m.full, m.blend, b, s).let { if (insta) PhotoStore.forInstagram(it) else it } }
    }
    fun share(app: String?) {
        val make = work(app != null) ?: return
        out.share(scope) { sendPhoto(context, PhotoStore.share(context, make()), app) }
    }
    fun keep() {
        val make = work(false) ?: return
        out.save(style to loaded) { save(context, make()) }
    }
    DoubleScreen(
        shown, second != null, style,
        if (shown == null) "Ich suche die Silhouette …" else if (second == null) "Dein Motiv wird zum Fenster in ein anderes Foto. Wald, Stadt oder Meer passen gut." else "Mit einem Finger schieben, mit zweien größer oder kleiner.",
        out.busy, { style = it }, { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onSave = ::keep, onShare = { share(null) }, onInstagram = { share("com.instagram.android") },
        onBack = onBack,
    )
}
