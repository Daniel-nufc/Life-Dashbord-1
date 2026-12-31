package app.blickwinkel

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Burst
import app.blickwinkel.composer.Fireworks
import app.blickwinkel.composer.LightWriting
import app.blickwinkel.composer.LongShot
import app.blickwinkel.composer.RgbImage
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

val LongShot.Kind.title get() = when (this) {
    LongShot.Kind.SOFT -> "Seidig"
    LongShot.Kind.LIGHTS -> "Lichtspuren"
    LongShot.Kind.EMPTY -> "Ohne Leute"
    LongShot.Kind.BURST -> "Feuerwerk"
    LongShot.Kind.SHOW -> "Mehrere Raketen"
    LongShot.Kind.WRITE -> "Lichtschrift"
}

private val LongShot.Kind.hint get() = when (this) {
    LongShot.Kind.SOFT -> "Wasser und Wolken werden weich, alles Feste bleibt scharf."
    LongShot.Kind.LIGHTS -> "Lichter von Autos und Fahrrädern ziehen Linien. Am besten abends."
    LongShot.Kind.EMPTY -> "Wer durchs Bild läuft, verschwindet. Wer stehen bleibt, bleibt drauf."
    LongShot.Kind.BURST -> "Raketen ziehen lange Linien. Ich suche den schönsten Moment im Video."
    LongShot.Kind.SHOW -> "Die schönsten Momente aus dem Video in einem Bild."
    LongShot.Kind.WRITE -> "Schreib im Dunkeln mit Wunderkerze oder Handylicht in die Luft."
}

/**
 * Immer nur ein Video auf einmal auswerten: Wer zurückgeht und sofort neu anfängt, hätte sonst für ein paar Sekunden zwei Berechnungen
 * mit je einigen hundert MB im Speicher.
 */
internal val videoBench = Mutex()

/** Erst wählen: ein Video aufnehmen oder aus der Galerie holen. */
@Composable
fun LongStart(onRecord: () -> Unit, onPick: () -> Unit, onBack: () -> Unit) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead("Langzeit", onBack)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(18.dp)) {
        Text("Zehn Sekunden Video, ein Foto. Ein Stativ brauchst du nicht.", Modifier.padding(top = 8.dp), style = Title)
        listOf(LongShot.Kind.BURST, LongShot.Kind.WRITE, LongShot.Kind.LIGHTS, LongShot.Kind.SOFT, LongShot.Kind.EMPTY).forEach { k ->
            Column {
                Text(k.title, style = Heading)
                Text(k.hint, Modifier.padding(top = 2.dp))
            }
        }
        Text("Halt das Handy möglichst still und lass Häuser, Steine oder Bäume mit drauf. Daran richte ich die Bilder aus. Nur bei Feuerwerk und Lichtschrift geht es auch ohne.", style = Small)
    }
    Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
        ActionButton("Video aufnehmen", Modifier.fillMaxWidth(), strong = true, onClick = onRecord)
        ActionButton("Video aus der Galerie", Modifier.fillMaxWidth(), onClick = onPick)
    }
}

/** [state]: was gerade läuft, null = fertig. */
@Composable
fun LongScreen(photo: Bitmap?, kind: LongShot.Kind?, state: String?, /** Was mit diesem Video geht. */ kinds: List<LongShot.Kind> = LongShot.Kind.entries.filter { !it.fire && it != LongShot.Kind.WRITE }, /** Das Video war länger als das Stück, das zählt. */ cut: Boolean = false, /** Dreht das Bild um, null = geht hier nicht. */ onMirror: (() -> Unit)? = null, /** Hat es nicht geklappt? Dann hier noch mal. */ onRetry: (() -> Unit)? = null, onKind: (LongShot.Kind) -> Unit, onSave: () -> Unit, onOther: () -> Unit, onBack: () -> Unit) =
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        BackHead("Langzeit", onBack) { if (photo != null || kind != null) QuietButton("Anderes Video", onClick = onOther) }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), Alignment.Center) {
            if (photo == null && onRetry != null) Text("Das hat nicht geklappt.", style = Heading)
            else if (photo == null) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(color = Yellow)
                Text(state.orEmpty(), style = Heading)
            }
            else Image(photo.asImageBitmap(), "Langzeitfoto", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        if (kind != null && (photo != null || onRetry != null)) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(state ?: if (onMirror != null && cut) "Fehlt ein Stück? Kürz das Video auf zwölf Sekunden." else if (onMirror != null) "Seitenverkehrt? Dann tipp auf „Spiegeln“." else kind.hint, Modifier.weight(1f).padding(vertical = 8.dp), style = Small, color = if (state == null) Soft else Yellow)
                if (onMirror != null) QuietButton("Spiegeln", onClick = onMirror)
            }
            OptionRow { kinds.forEach { k -> Option(k.title, k == kind) { onKind(k) } } }
            Row(Modifier.fillMaxWidth().padding(12.dp)) { ActionButton(if (onRetry != null) "Noch mal versuchen" else "Speichern und ansehen", Modifier.fillMaxWidth(), strong = true, enabled = state == null, onClick = onRetry ?: onSave) }
        }
    }

/** Lässt die Kamera-App filmen, höchstens zwölf Sekunden, und erlaubt ihr ausdrücklich, in unsere Datei zu schreiben. */
internal object FilmShort : ActivityResultContracts.CaptureVideo() {
    override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context, input)
        .putExtra(MediaStore.EXTRA_DURATION_LIMIT, 12)
        .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

/** Vom Video bis zum gespeicherten Foto; [onDone] öffnet es im Editor. */
@Composable
internal fun LongRoute(
    read: (Context, Uri) -> Clip = ::VideoClip,
    save: suspend (Context, Bitmap) -> Uri = { c, b -> PhotoStore.saveShot(c, b) },
    toast: (Context, String) -> Unit = { c, text -> Toast.makeText(c, text, Toast.LENGTH_LONG).show() },
    first: Uri? = null, onDone: suspend (Uri) -> Unit, onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val film = remember { PhotoStore.filmFile(context) }
    var from by remember { mutableStateOf(first) }
    // Zweimal dasselbe Video ist trotzdem ein neuer Anlauf
    var turn by remember { mutableIntStateOf(0) }
    var clip by remember { mutableStateOf<Clip?>(null) }
    var shot by remember { mutableStateOf<LongShot?>(null) }
    var bursts by remember { mutableStateOf(emptyList<Burst>()) }
    // Die Bilder für eine Lichtschrift, und ob sie seitenverkehrt ist
    var writing by remember { mutableStateOf<LongShot?>(null) }
    var written by remember { mutableStateOf(false) }
    var backwards by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf<LongShot.Kind?>(null) }
    var state by remember { mutableStateOf<String?>("Ich lese das Video …") }
    val made = remember { mutableStateMapOf<LongShot.Kind, Bitmap>() }
    var again by remember { mutableIntStateOf(0) }
    // Es rechnet immer nur einer: Sonst schreibt der abgelöste noch in die Anzeige des neuen
    val turnstile = remember { Mutex() }
    // Beendet Android die App beim Filmen, darf das Video beim Wiederkommen noch nicht weg sein
    var filming by rememberSaveable { mutableStateOf(false) }
    var shown by remember { mutableStateOf<Bitmap?>(null) }

    fun use(uri: Uri?) {
        if (uri == null) return
        shot = null
        writing = null
        bursts = emptyList()
        kind = null
        shown = null
        made.clear()
        from = uri
        turn++
    }
    val record = rememberLauncherForActivityResult(FilmShort) { filming = false; if (it || film.length() > 0) use(PhotoStore.shareUri(context, film)) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { use(it) }
    fun start() = try {
        film.delete()
        filming = true
        record.launch(PhotoStore.shareUri(context, film))
    } catch (e: ActivityNotFoundException) {
        filming = false
        toast(context, "Keine App zum Filmen gefunden. Nimm ein Video aus der Galerie.")
    }
    fun choose() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    // Das aufgenommene Video war nur Mittel zum Zweck und soll keinen Platz wegnehmen
    DisposableEffect(Unit) { onDispose { if (!filming) film.delete() } }

    fun failed(e: Throwable, text: String) {
        if (e is CancellationException) throw e
        toast(context, if (e is OutOfMemoryError) "Dafür reicht der Arbeitsspeicher gerade nicht." else text)
    }
    LaunchedEffect(from, turn) {
        val uri = from ?: return@LaunchedEffect
        state = "Ich lese das Video …"
        var open: Clip? = null
        try {
            withContext(Dispatchers.Default) { videoBench.withLock {
                val c = withContext(Dispatchers.IO) { read(context, uri) }
                open = c
                val job = currentCoroutineContext()
                val small = mutableListOf<RgbImage>()
                if (c.count >= LongShot.LEAST) c.each(LongShot.SIDE) { i, b ->
                    job.ensureActive()
                    small += b
                    state = "Ich lese das Video, ${percent((i + 1) / c.count)}"
                }
                val laid = LongShot.of(small) { p ->
                    job.ensureActive()
                    state = "Ich lege die Bilder aufeinander, ${percent(p)}"
                }
                state = "Ich suche nach Lichtern …"
                val path = LightWriting.find(small, laid) { job.ensureActive() }
                job.ensureActive()
                val found = Fireworks.find(small, c.fps.toFloat(), laid)
                job.ensureActive()
                shot = laid
                // Vor einer Stadt blinkt auch mal etwas anderes: Lässt sich das Video normal verrechnen, muss es deutlich Feuerwerk sein, damit es zuerst kommt
                bursts = if (laid == null || Fireworks.maybe(found)) found else emptyList()
                // Nicht sicher erkannt, aber dunkel mit Funken: Dann ist es wenigstens antippbar
                val way = path ?: if (laid == null && bursts.isNotEmpty()) LightWriting.guess(small) else null
                written = path != null
                backwards = way?.backwards == true
                writing = way?.let { LightWriting.lay(small, laid, it) { job.ensureActive() } }
                job.ensureActive()
                kind = if (path != null) LongShot.Kind.WRITE else if (bursts.isNotEmpty() && (laid == null || laid.best == LongShot.Kind.LIGHTS && Fireworks.sure(found))) LongShot.Kind.BURST else laid?.best
            } }
            clip = open
            if (kind == null) {
                toast(context, "Die Bilder passen nicht aufeinander. Halt das Handy stiller und nimm etwas Festes mit ins Bild.")
                from = null
            } else awaitCancellation()
        } catch (e: Throwable) {
            failed(e, "Das Video ließ sich nicht öffnen.")
            from = null
        } finally {
            clip = null
            open?.let { c -> withContext(NonCancellable + Dispatchers.IO) { synchronized(c) { c.close() } } }
        }
    }
    LaunchedEffect(clip, kind, again) {
        made[kind]?.let { shown = it }
        turnstile.withLock {
            val c = clip ?: return@LaunchedEffect
            val k = kind ?: return@LaunchedEffect
            made[k]?.let {
                shown = it
                state = null
                return@LaunchedEffect
            }
            try {
                state = "Ich rechne es in voller Größe …"
                withContext(Dispatchers.Default) {
                    val job = currentCoroutineContext()
                    var stack: LongShot.Stack? = null
                    val s = if (k.fire) null else (if (k == LongShot.Kind.WRITE) writing else shot) ?: return@withContext
                    // Die Schrift gleich lesbar zeigen
                    fun RgbImage.right() = bitmap().let { if (k == LongShot.Kind.WRITE && backwards) it.mirrored() else it }
                    s?.preview(k)?.right()?.let { job.ensureActive(); shown = it }
                    synchronized(c) {
                        // Ging es inzwischen zurück, ist das Video schon zu
                        job.ensureActive()
                        if (s != null) c.each(FULL, all = k == LongShot.Kind.LIGHTS || k == LongShot.Kind.WRITE) { i, b ->
                            job.ensureActive()
                            val t = stack ?: s.Stack(k, b.width, b.height).also { stack = it }
                            t.add(i, b.pixels)
                            state = "Ich rechne es in voller Größe, ${percent((i + 1) / c.count)}"
                        } else {
                            val parts = if (k == LongShot.Kind.BURST) bursts.take(1) else bursts.sortedBy { it.from }
                            state = "Ich lege die Funken übereinander …"
                            val sky = Fireworks.still(parts.map { p -> mutableListOf<RgbImage>().also { l -> c.span(p.from, p.to, SKY) { b -> job.ensureActive(); l += b } } }) { job.ensureActive() }
                            sky.preview(k).bitmap().let { job.ensureActive(); shown = it }
                            var i = 0
                            for (p in parts) c.span(p.from, p.to, FULL) { b ->
                                job.ensureActive()
                                val t = stack ?: sky.Stack(k, b.width, b.height).also { stack = it }
                                t.add(i++, b.pixels)
                                state = "Ich rechne es in voller Größe, ${percent(i / sky.count.toFloat())}"
                            }
                        }
                    }
                    stack!!.image().right().let { job.ensureActive(); made[k] = it; shown = it }
                }
                state = null
            } catch (e: Throwable) {
                failed(e, "Das hat nicht geklappt. Versuch es mit einem kürzeren Video.")
                state = null
            }
        }
    }
    if (from == null) LongStart(::start, ::choose, onBack)
    else LongScreen(
        shown, kind, state, onRetry = { again++; Unit }.takeIf { state == null && kind != null && made[kind] == null && clip != null }, onKind = { kind = it },
        kinds = LongShot.Kind.entries.filter { k -> if (k.fire) bursts.size > if (k == LongShot.Kind.SHOW) 1 else 0 else if (k == LongShot.Kind.WRITE) writing != null else shot != null }.sortedBy { if (it == LongShot.Kind.WRITE) !written else it.fire != (shot == null || Fireworks.sure(bursts)) }.sortedBy { !(written && it == LongShot.Kind.WRITE) },
        cut = clip?.cut == true, onMirror = { made[LongShot.Kind.WRITE]?.mirrored()?.let { made[LongShot.Kind.WRITE] = it; shown = it }; Unit }.takeIf { state == null && kind == LongShot.Kind.WRITE && made[LongShot.Kind.WRITE] != null },
        onSave = {
            val k = kind
            val b = made[k]
            if (b != null) {
                state = "Ich speichere …"
                scope.launch {
                    try {
                        onDone(save(context, b))
                    } catch (e: Throwable) {
                        failed(e, "Speichern hat nicht geklappt. Ist noch Platz auf dem Handy?")
                    }
                    state = null
                }
            }
        },
        onOther = { from = null; shot = null; writing = null; bursts = emptyList(); kind = null; shown = null; made.clear() }, onBack = onBack,
    )
}

internal fun percent(p: Float) = "${(100 * p).roundToInt().coerceAtMost(100)} %"

/** So groß wird das fertige Foto höchstens; ein 4K-Video wird dafür etwas verkleinert, das nimmt gleich Rauschen mit weg. */
internal const val FULL = 2880

/** So groß werden die Bilder vom Feuerwerk ausgerichtet: Es sind bis zu 140, alle auf einmal im Speicher. */
private const val SKY = 360

private fun Bitmap.mirrored(): Bitmap = Bitmap.createBitmap(this, 0, 0, width, height, android.graphics.Matrix().apply { setScale(-1f, 1f) }, true)

internal fun RgbImage.bitmap(): Bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
