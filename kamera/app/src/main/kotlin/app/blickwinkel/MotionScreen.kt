package app.blickwinkel

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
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
import app.blickwinkel.composer.LongShot
import app.blickwinkel.composer.MotionShot
import app.blickwinkel.composer.RgbImage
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

private val MotionShot.Amount.title get() = when (this) {
    MotionShot.Amount.FEW -> "Wenige"
    MotionShot.Amount.SOME -> "Mittel"
    MotionShot.Amount.MANY -> "Viele"
}

/** Woran es lag und was beim nächsten Mal hilft. */
internal val MotionShot.Trouble.text get() = when (this) {
    MotionShot.Trouble.SHORT -> "Das Video ist zu kurz. Film mindestens eine Sekunde."
    MotionShot.Trouble.SHAKY -> "Die Kamera hat sich zu viel bewegt. Halt sie still und schwenk nicht mit."
    MotionShot.Trouble.STILL -> "Ich sehe nichts, das sich bewegt. Geh näher ran oder nimm ein anderes Video."
    MotionShot.Trouble.PLACE -> "Die Bewegung bleibt auf der Stelle. Jemand muss einmal quer durchs Bild kommen."
    MotionShot.Trouble.BUSY -> "Hier bewegt sich fast alles. Such dir einen ruhigen Hintergrund."
}

/** Der Satz unter dem Foto: wie viele es sind, und ehrlich, wenn nicht mehr gehen. */
internal fun motionHint(shot: MotionShot, amount: MotionShot.Amount, cut: Boolean): String {
    val n = shot.count(amount)
    val less = MotionShot.Amount.entries.getOrNull(amount.ordinal - 1)
    // Passen mit der nächsten Stufe doch noch mehr hin, wäre der Satz falsch
    val full = (less != null && shot.count(less) >= n || amount == MotionShot.Amount.FEW && n < 3) && MotionShot.Amount.entries.none { shot.count(it) > n }
    return listOfNotNull(
        if (full) "Mehr als $n passen hier nicht nebeneinander." else "$n-mal im Bild.",
        "Das Video ist lang, ich habe zehn Sekunden aus der Mitte genommen.".takeIf { cut },
    ).joinToString(" ")
}

/** Erst wählen: ein Video aufnehmen oder aus der Galerie holen. */
@Composable
fun MotionStart(onRecord: () -> Unit, onPick: () -> Unit, onBack: () -> Unit) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead("Bewegungsbild", onBack)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(18.dp)) {
        Text("Ein kurzes Video, ein Foto: der ganze Sprung auf einmal.", Modifier.padding(top = 8.dp), style = Title)
        listOf(
            "Handy still halten" to "Nicht mitschwenken. Angelehnt oder abgestellt wird es am besten.",
            "Quer durchs Bild" to "Sprung, Wurf, Sprint oder Skateboard, von einer Seite zur anderen.",
            "Kurz filmen" to "Drei bis fünf Sekunden reichen. Von langen Videos nehme ich zehn Sekunden aus der Mitte.",
        ).forEach { (title, text) ->
            Column {
                Text(title, style = Heading)
                Text(text, Modifier.padding(top = 2.dp))
            }
        }
        Text("Am saubersten wird es, wenn sonst niemand durchs Bild läuft und sich die Kleidung vom Hintergrund abhebt.", style = Small)
    }
    Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
        ActionButton("Video aufnehmen", Modifier.fillMaxWidth(), strong = true, onClick = onRecord)
        ActionButton("Video aus der Galerie", Modifier.fillMaxWidth(), onClick = onPick)
    }
}

/** [state]: was gerade läuft, null = fertig. */
@Composable
fun MotionScreen(photo: Bitmap?, amount: MotionShot.Amount, hint: String, state: String?, /** Hat es nicht geklappt? Dann hier noch mal. */ onRetry: (() -> Unit)? = null, onAmount: (MotionShot.Amount) -> Unit, onSave: () -> Unit, onOther: () -> Unit, onBack: () -> Unit) =
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        BackHead("Bewegungsbild", onBack) { if (photo != null) QuietButton("Anderes Video", onClick = onOther) }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), Alignment.Center) {
            if (photo == null) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(color = Yellow)
                Text(state.orEmpty(), style = Heading)
            }
            else Image(photo.asImageBitmap(), "Bewegungsbild", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        if (photo != null) {
            Text(state ?: hint, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = Small, color = if (state == null) Soft else Yellow)
            OptionRow { MotionShot.Amount.entries.forEach { a -> Option(a.title, a == amount) { onAmount(a) } } }
            Row(Modifier.fillMaxWidth().padding(12.dp)) { ActionButton(if (onRetry != null) "Noch mal versuchen" else "Speichern und bearbeiten", Modifier.fillMaxWidth(), strong = true, enabled = state == null, onClick = onRetry ?: onSave) }
        }
    }

/** Vom Video bis zum gespeicherten Foto; [onDone] öffnet es im Editor. */
@Composable
internal fun MotionRoute(
    read: (Context, Uri) -> Clip = ::VideoClip,
    save: suspend (Context, Bitmap) -> Uri = { c, b -> PhotoStore.saveShot(c, b, "Bewegung") },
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
    var shot by remember { mutableStateOf<MotionShot?>(null) }
    var amount by remember { mutableStateOf(MotionShot.Amount.SOME) }
    var state by remember { mutableStateOf<String?>("Ich lese das Video …") }
    val made = remember { mutableStateMapOf<MotionShot.Amount, Bitmap>() }
    var again by remember { mutableIntStateOf(0) }
    // Es rechnet immer nur einer: Sonst schreibt der abgelöste noch in die Anzeige des neuen
    val turnstile = remember { Mutex() }
    // Beendet Android die App beim Filmen, darf das Video beim Wiederkommen noch nicht weg sein
    var filming by rememberSaveable { mutableStateOf(false) }
    var shown by remember { mutableStateOf<Bitmap?>(null) }

    fun clear() {
        shot = null
        shown = null
        amount = MotionShot.Amount.SOME
        made.clear()
    }
    fun use(uri: Uri?) {
        if (uri == null) return
        clear()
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
            val result = withContext(Dispatchers.Default) { videoBench.withLock {
                val c = withContext(Dispatchers.IO) { read(context, uri) }
                open = c
                val job = currentCoroutineContext()
                val small = mutableListOf<RgbImage>()
                if (c.count >= LongShot.LEAST) c.each(LongShot.SIDE) { i, b ->
                    job.ensureActive()
                    small += b
                    state = "Ich lese das Video, ${percent((i + 1) / c.count)}"
                }
                MotionShot.of(small) { p ->
                    job.ensureActive()
                    state = "Ich suche die Bewegung, ${percent(p)}"
                }.also { r -> r.shot?.let { MotionShot.Amount.entries.forEach(it::count) } }
            } }
            shot = result.shot
            clip = open
            result.trouble?.let {
                toast(context, it.text)
                from = null
            } ?: awaitCancellation()
        } catch (e: Throwable) {
            failed(e, "Das Video ließ sich nicht öffnen.")
            from = null
        } finally {
            clip = null
            open?.let { c -> withContext(NonCancellable + Dispatchers.IO) { synchronized(c) { c.close() } } }
        }
    }
    LaunchedEffect(clip, amount, again) {
        made[amount]?.let { shown = it }
        turnstile.withLock {
            val c = clip ?: return@LaunchedEffect
            val s = shot ?: return@LaunchedEffect
            val a = amount
            made[a]?.let {
                shown = it
                state = null
                return@LaunchedEffect
            }
            try {
                state = "Ich setze das Foto zusammen …"
                withContext(Dispatchers.Default) {
                    val job = currentCoroutineContext()
                    s.preview(a).bitmap().let { job.ensureActive(); shown = it }
                    var print: MotionShot.Print? = null
                    synchronized(c) {
                        // Ging es inzwischen zurück, ist das Video schon zu
                        job.ensureActive()
                        c.some(s.needs(a), FULL) { i, b ->
                            job.ensureActive()
                            val p = print ?: s.Print(a, b.width, b.height).also { print = it }
                            p.add(i, b.pixels)
                        }
                    }
                    print!!.image().bitmap().let { job.ensureActive(); made[a] = it; shown = it }
                }
                state = null
            } catch (e: Throwable) {
                failed(e, "Das hat nicht geklappt. Versuch es mit einem kürzeren Video.")
                state = null
            }
        }
    }
    if (from == null) MotionStart(::start, ::choose, onBack)
    else MotionScreen(
        shown, amount, shot?.let { motionHint(it, amount, clip?.cut == true) }.orEmpty(), state, { again++; Unit }.takeIf { state == null && made[amount] == null && clip != null }, { amount = it },
        onSave = {
            made[amount]?.let { b ->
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
        onOther = { from = null; clear() }, onBack = onBack,
    )
}
