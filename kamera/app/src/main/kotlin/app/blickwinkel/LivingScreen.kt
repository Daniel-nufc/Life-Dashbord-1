package app.blickwinkel

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as Sheet
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as Pen
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.LivingShot
import app.blickwinkel.composer.LongShot
import app.blickwinkel.composer.RgbImage
import app.blickwinkel.composer.Stroke
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Woran es lag und was beim nächsten Mal hilft. */
internal val LivingShot.Trouble.text get() = when (this) {
    LivingShot.Trouble.SHORT -> "Das Video ist zu kurz. Film etwa fünf Sekunden."
    LivingShot.Trouble.SHAKY -> "Die Kamera hat sich zu viel bewegt. Lehn das Handy an und schwenk nicht mit."
    LivingShot.Trouble.STILL -> "Ich sehe nichts, das sich bewegt. Nimm Wasser, eine Flamme oder etwas im Wind."
    LivingShot.Trouble.ONCE -> "Hier bewegt sich nur kurz etwas. Nimm etwas, das die ganze Zeit weitergeht."
    LivingShot.Trouble.BUSY -> "Hier bewegt sich fast alles. Nimm etwas Festes mit ins Bild."
}

/** Die Bilder für den bewegten Teil; [box] sagt, wo sie im Film liegen, 0..1. */
internal interface Pictures {
    val box: RectF

    fun at(index: Int): Bitmap
}

/** Die kleinen Bilder, für die Vorschau beim Malen. */
internal class SmallPictures(private val shot: LivingShot) : Pictures {
    override val box = RectF(0f, 0f, 1f, 1f)
    private val made = HashMap<Int, Bitmap>()
    override fun at(index: Int) = made.getOrPut(index) { shot.small(index).bitmap() }
}

/**
 * Die großen Bilder einer Runde, aber nur der Teil [part] (in Punkten, der ganze Film hat [width] mal [height]) und als JPEG:
 * Unverpackt bräuchten hundert davon 800 MB.
 */
internal class Stock(private val part: Rect, private val width: Int, private val height: Int) {
    private val box = RectF(part.left / width.toFloat(), part.top / height.toFloat(), part.right / width.toFloat(), part.bottom / height.toFloat())
    private val packed = HashMap<Int, ByteArray>()

    fun put(index: Int, px: IntArray) {
        val b = Bitmap.createBitmap(px, part.top * width + part.left, width, part.width(), part.height(), Bitmap.Config.ARGB_8888)
        packed[index] = ByteArrayOutputStream().also { check(b.compress(Bitmap.CompressFormat.JPEG, 95, it)) }.toByteArray()
        b.recycle()
    }

    /** [half]: halb so groß, das reicht für die Vorschau und geht viel schneller. */
    fun open(half: Boolean) = object : Pictures {
        override val box = this@Stock.box

        // Im Übergang liegen zwei übereinander, und das Handy zeichnet öfter, als neue Bilder kommen
        private val last = ArrayDeque<Pair<Int, Bitmap>>()

        override fun at(index: Int): Bitmap = last.find { it.first == index }?.second ?: run {
            val data = packed.getValue(index)
            val b = checkNotNull(BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = if (half) 2 else 1 }))
            last.addLast(index to b)
            // Beim Rechnen des Videos sofort weg damit. In der Vorschau zeichnet das Handy vielleicht noch daran
            if (last.size > 2) last.removeFirst().second.let { if (!half) it.recycle() }
            b
        }
    }
}

/** Das lebende Foto: [still] steht, darüber bewegt sich nur, was in [area] liegt. Läuft so oft herum, dass es für Instagram lang genug ist. */
internal class LivingFilm(private val still: Bitmap, area: LivingShot.Area, val loop: LivingShot.Loop, override val fps: Int, private val pictures: Pictures) : Film() {
    override val width = still.width
    override val height = still.height
    override val seconds = loop.round * loop.times(fps, SECONDS) / fps.toFloat()
    private val mask = area.bitmap(android.graphics.Color.BLACK, 1f)
    private val whole = RectF(0f, 0f, width.toFloat(), height.toFloat())
    private val box = pictures.box.let { RectF(it.left * width, it.top * height, it.right * width, it.bottom * height) }
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val over = Paint(Paint.FILTER_BITMAP_FLAG)
    private val cut = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }

    /** Das wievielte Bild der Runde bei [t] Sekunden dran ist. */
    fun step(t: Float) = floor(t * fps + 0.01f).toInt() % loop.round

    @Synchronized
    override fun draw(c: Sheet, t: Float) {
        val look = loop.at(step(t))
        c.drawBitmap(still, null, whole, null)
        c.save()
        c.clipRect(box)
        c.saveLayer(box, null)
        c.drawBitmap(pictures.at(look.frame), null, box, smooth)
        if (look.share > 0f) {
            over.alpha = (255 * look.share).roundToInt()
            c.drawBitmap(pictures.at(look.over), null, box, over)
        }
        c.drawBitmap(mask, null, whole, cut)
        c.restore()
        c.restore()
    }

    companion object {
        /** So lang wird das Video mindestens. */
        const val SECONDS = 6f
    }
}

/** Der Bereich als Bild: [color], so deckend, wie er sich bewegt, höchstens [most]. */
private fun LivingShot.Area.bitmap(color: Int, most: Float) =
    Bitmap.createBitmap(IntArray(v.size) { (255 * most * v[it]).roundToInt() shl 24 or (color and 0xFFFFFF) }, width, height, Bitmap.Config.ARGB_8888)

/** Größe des fertigen Films: höchstens Full HD, hochkant oder quer, und gerade Zahlen, sonst nimmt sie der Baustein im Handy nicht. */
internal fun filmSize(w: Int, h: Int): Pair<Int, Int> {
    val k = min(1f, min(Film.HEIGHT / max(w, h).toFloat(), Film.WIDTH / min(w, h).toFloat()))
    return (w * k / 2).roundToInt() * 2 to (h * k / 2).roundToInt() * 2
}

/** Welcher Teil des Films sich bewegt, in Punkten, mit etwas Luft. */
internal fun LivingShot.Area.bounds(w: Int, h: Int): Rect {
    val on = v.indices.filter { v[it] > 0f }
    if (on.isEmpty()) return Rect(0, 0, w, h)
    val l = on.minOf { it % width } - 1
    val t = on.first() / width - 1
    val r = on.maxOf { it % width } + 2
    val b = on.last() / width + 2
    return Rect(floor(l * w / width.toFloat()).toInt().coerceAtLeast(0), floor(t * h / height.toFloat()).toInt().coerceAtLeast(0), ceil(r * w / width.toFloat()).toInt().coerceAtMost(w), ceil(b * h / height.toFloat()).toInt().coerceAtMost(h))
}

/** Erst wählen: ein Video aufnehmen oder aus der Galerie holen. */
@Composable
fun LivingStart(onRecord: () -> Unit, onPick: () -> Unit, onBack: () -> Unit) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead("Lebendes Foto", onBack)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(18.dp)) {
        Text("Ein Foto, auf dem sich nur eins bewegt, endlos.", Modifier.padding(top = 8.dp), style = Title)
        listOf(
            "Handy still halten" to "Nicht mitschwenken. Angelehnt oder abgestellt wird es am besten.",
            "Etwas, das immer weitergeht" to "Wasser, Flamme, Dampf, Fahne, Haare im Wind, Autos oder Lichter.",
            "Fünf Sekunden filmen" to "Von langen Videos nehme ich vier Sekunden aus der Mitte.",
        ).forEach { (title, text) ->
            Column {
                Text(title, style = Heading)
                Text(text, Modifier.padding(top = 2.dp))
            }
        }
        Text("Drumherum sollte es ruhig sein. Ich schlage einen Bereich vor, du kannst ihn mit dem Finger ändern.", style = Small)
    }
    Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
        ActionButton("Video aufnehmen", Modifier.fillMaxWidth(), strong = true, onClick = onRecord)
        ActionButton("Video aus der Galerie", Modifier.fillMaxWidth(), onClick = onPick)
    }
}

/**
 * Hier malt man, was sich bewegen soll. [film] = null: Das Video wird noch gelesen, [state] sagt, wie weit es ist.
 * [moves]: Der Finger malt „Bewegt“, sonst „Steht“. [changed]: Der Bereich ist nicht mehr der vorgeschlagene.
 */
@Composable
internal fun LivingScreen(
    film: LivingFilm?, area: LivingShot.Area?, moves: Boolean, changed: Boolean, hint: String, state: String?, ready: Boolean,
    onMoves: (Boolean) -> Unit, onPaint: (Stroke) -> Unit, onReset: () -> Unit, onNext: () -> Unit, onOther: () -> Unit, onBack: () -> Unit,
) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead("Lebendes Foto", onBack) { if (film != null) QuietButton("Anderes Video", onClick = onOther) }
    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), Alignment.Center) {
        if (film == null || area == null) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CircularProgressIndicator(color = Yellow)
            Text(state.orEmpty(), style = Heading)
        }
        else PaintArea(film, area, moves, onPaint)
    }
    if (film != null) {
        Text(state ?: hint, Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 16.dp, vertical = 8.dp), style = Small, color = if (state == null) Soft else Yellow)
        OptionRow {
            Option("Bewegt", moves) { onMoves(true) }
            Option("Steht", !moves) { onMoves(false) }
            if (changed) QuietButton("Zurücksetzen", onClick = onReset)
        }
        Row(Modifier.fillMaxWidth().padding(12.dp)) { ActionButton("Weiter", Modifier.fillMaxWidth(), strong = true, enabled = ready, onClick = onNext) }
    }
}

/** Die laufende Vorschau. Gelb zeigt, was sich bewegt: kurz nach jeder Änderung und solange der Finger darauf liegt. */
@Composable
private fun PaintArea(film: LivingFilm, area: LivingShot.Area, moves: Boolean, onPaint: (Stroke) -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    val current by rememberUpdatedState(film)
    LaunchedEffect(Unit) {
        val begin = withInfiniteAnimationFrameNanos { it }
        while (true) withInfiniteAnimationFrameNanos { step = current.step((it - begin) / 1e9f % 3600) }
    }
    val tint = remember(area) { area.bitmap(Yellow.toArgb(), 0.55f).asImageBitmap() }
    var down by remember { mutableStateOf(false) }
    var showing by remember { mutableStateOf(true) }
    LaunchedEffect(area, down) {
        showing = true
        if (!down) {
            delay(1800)
            showing = false
        }
    }
    val shown by animateFloatAsState(if (showing) 1f else 0f, tween(250), label = "bereich")
    val path = remember { mutableStateListOf<Offset>() }
    val radius = with(LocalDensity.current) { 22.dp.toPx() }
    val paint by rememberUpdatedState(onPaint)
    Canvas(
        Modifier.aspectRatio(film.width / film.height.toFloat(), matchHeightConstraintsFirst = true).clipToBounds().semantics { contentDescription = "Vorschau zum Malen" }.pointerInput(Unit) {
            awaitEachGesture {
                val first = awaitFirstDown()
                down = true
                path.clear()
                path += first.position
                try {
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == first.id } ?: break
                        path += c.position
                        c.consume()
                        if (!c.pressed) break
                    }
                    // Nur getippt: Dann wollte man bloß den Bereich sehen
                    if (path.any { (it - path[0]).getDistance() > viewConfiguration.touchSlop }) paint(Stroke(path.map { it.x / size.width to it.y / size.height }, radius / size.width))
                } finally {
                    path.clear()
                    down = false
                }
            }
        },
    ) {
        scale(size.width / film.width, size.height / film.height, Offset.Zero) { drawIntoCanvas { film.draw(it.nativeCanvas, step / film.fps.toFloat()) } }
        if (shown > 0f) drawTint(tint, shown)
        if (path.size > 1) {
            val line = Path().apply { path.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
            drawPath(line, if (moves) Yellow else Paper, 0.55f, Pen(1.6f * radius, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTint(tint: ImageBitmap, alpha: Float) =
    drawImage(tint, dstSize = IntSize(ceil(size.width).toInt(), ceil(size.height).toInt()), alpha = alpha, filterQuality = FilterQuality.Low)

/** Alles, was zum Rechnen und Zeigen in voller Größe nötig ist. */
private class Ready(val still: Bitmap, val area: LivingShot.Area, val loop: LivingShot.Loop, val fps: Int, val stock: Stock) {
    /** Unter dieser Nummer merkt sich die App, was schon gespeichert ist; die Bilder selbst soll sie nicht festhalten. */
    val number = System.nanoTime()

    /** Anfang und Ende passen nicht genau, der Übergang ist zu sehen. */
    val rough get() = loop.fade > 0.17f * fps

    fun film(swing: Boolean, half: Boolean) = LivingFilm(still, area, loop.copy(swing = swing), fps, stock.open(half))
}

/** Vom Video bis zum fertigen Endlos-Film. */
@Composable
internal fun LivingRoute(
    read: (Context, Uri) -> Clip = { c, u -> VideoClip(c, u, fluent = true) },
    toast: (Context, String) -> Unit = { c, text -> Toast.makeText(c, text, Toast.LENGTH_LONG).show() },
    first: Uri? = null, onBack: () -> Unit,
) {
    val context = LocalContext.current
    val source = remember { PhotoStore.filmFile(context) }
    var from by remember { mutableStateOf(first) }
    // Zweimal dasselbe Video ist trotzdem ein neuer Anlauf
    var turn by remember { mutableIntStateOf(0) }
    var clip by remember { mutableStateOf<Clip?>(null) }
    var shot by remember { mutableStateOf<LivingShot?>(null) }
    var area by remember { mutableStateOf<LivingShot.Area?>(null) }
    var moves by remember { mutableStateOf(true) }
    var state by remember { mutableStateOf<String?>("Ich lese das Video …") }
    // Welche Runde läuft und welches Bild steht, und zu welchem Bereich das gehört
    var loop by remember { mutableStateOf<Pair<LivingShot.Area, LivingShot.Loop>?>(null) }
    var still by remember { mutableStateOf<Pair<Int, Bitmap>?>(null) }
    // Die Seite mit dem fertigen Film
    var making by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf<Ready?>(null) }
    var swing by remember { mutableStateOf(false) }
    // Beendet Android die App beim Filmen, darf das Video beim Wiederkommen noch nicht weg sein
    var filming by rememberSaveable { mutableStateOf(false) }

    fun clear() {
        shot = null
        area = null
        loop = null
        still = null
        making = false
        ready = null
        swing = false
        moves = true
    }
    fun use(uri: Uri?) {
        if (uri == null) return
        clear()
        from = uri
        turn++
    }
    val record = rememberLauncherForActivityResult(FilmShort) { filming = false; if (it || source.length() > 0) use(PhotoStore.shareUri(context, source)) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { use(it) }
    fun start() = try {
        source.delete()
        filming = true
        record.launch(PhotoStore.shareUri(context, source))
    } catch (e: ActivityNotFoundException) {
        filming = false
        toast(context, "Keine App zum Filmen gefunden. Nimm ein Video aus der Galerie.")
    }
    fun choose() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    // Das aufgenommene Video war nur Mittel zum Zweck und soll keinen Platz wegnehmen
    DisposableEffect(Unit) { onDispose { if (!filming) source.delete() } }

    fun failed(e: Throwable, text: String) {
        if (e is CancellationException) throw e
        toast(context, if (e is OutOfMemoryError) "Dafür reicht der Arbeitsspeicher gerade nicht." else text)
    }

    /** Holt die Bilder [which] in Filmgröße. Ging es inzwischen zurück oder zu einem anderen Video, ist dieses schon zu. */
    fun big(c: Clip, s: LivingShot, which: Collection<Int>, job: kotlin.coroutines.CoroutineContext, step: (Int, IntArray, Int, Int) -> Unit) = synchronized(c) {
        job.ensureActive()
        if (clip !== c) throw CancellationException()
        // Was am Rand wegfällt, holt ein größeres Bild wieder herein, falls das Video es hergibt
        c.some(which.map { s.first + it }, ceil(Film.HEIGHT * s.zoom).toInt()) { i, b ->
            job.ensureActive()
            val (w, h) = filmSize(b.width, b.height)
            step(i - s.first, s.big(i - s.first, b.pixels, b.width, b.height, w, h), w, h)
        }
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
                LivingShot.of(small, c.fps) { p ->
                    job.ensureActive()
                    state = "Ich suche, was sich bewegt, ${percent(p)}"
                }
            } }
            shot = result.shot
            area = result.shot?.suggestion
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
    // Bei jeder Änderung des Bereichs: Wo läuft es jetzt am besten rund, und welches Bild bleibt dafür stehen?
    LaunchedEffect(clip, area) {
        val c = clip ?: return@LaunchedEffect
        val s = shot ?: return@LaunchedEffect
        val a = area ?: return@LaunchedEffect
        if (a.empty) {
            state = null
            return@LaunchedEffect
        }
        try {
            state = "Ich suche die beste Schleife …"
            withContext(Dispatchers.Default) {
                val job = currentCoroutineContext()
                val l = s.loop(a)
                val k = s.still(a)
                job.ensureActive()
                if (still?.first != k) big(c, s, listOf(k), job) { _, px, w, h -> still = k to Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888) }
                loop = a to l
            }
            state = null
        } catch (e: Throwable) {
            failed(e, "Das hat nicht geklappt. Versuch es mit einem anderen Video.")
            // Gibt es noch nichts zu zeigen, geht es zurück an den Anfang
            if (still == null) {
                from = null
                clear()
            }
            state = null
        }
    }
    LaunchedEffect(making) {
        if (!making) return@LaunchedEffect
        val c = clip
        val s = shot
        val (a, l) = loop ?: (null to null)
        val b = still?.second
        if (c == null || s == null || a == null || l == null || b == null) {
            making = false
            return@LaunchedEffect
        }
        try {
            // Nichts geändert: Dann gibt es den Film schon, und gespeichert ist er vielleicht auch
            if (ready?.let { it.area === a && it.loop === l && it.still === b } == true) return@LaunchedEffect
            ready = null
            state = "Ich hole die Bilder in voller Größe …"
            ready = withContext(Dispatchers.Default) { videoBench.withLock {
                val job = currentCoroutineContext()
                val stock = Stock(a.bounds(b.width, b.height), b.width, b.height)
                var n = 0
                big(c, s, l.needs.toList(), job) { i, px, _, _ ->
                    stock.put(i, px)
                    state = "Ich hole die Bilder in voller Größe, ${percent(++n / (l.length + l.fade).toFloat())}"
                }
                Ready(b, a, l, s.fps, stock)
            } }
        } catch (e: Throwable) {
            making = false
            failed(e, "Das hat nicht geklappt. Versuch es mit einem kürzeren Video.")
        } finally {
            state = null
        }
    }
    if (making) {
        val r = ready
        // Wer zurückgeht, will nichts mehr teilen. Gespeichert wird trotzdem zu Ende
        val here = rememberCoroutineScope()
        val work = rememberFilmWork("Lebendes Foto" to (r?.number ?: 0L))
        val light = remember(r, swing) { r?.film(swing, half = true) }
        fun full() = r?.film(swing, half = false)
        FilmScreen(
            "Lebendes Foto", light, 0f, if (light == null) state.orEmpty() else "${light.seconds.roundToInt()} Sekunden, läuft endlos" + (if (!swing && r?.rough == true) ". Doppelt zu sehen? Nimm „Hin und zurück“." else ""), work.part,
            onSave = { full()?.let { work.save(swing, it) } }, onShare = { full()?.let { work.share(here, swing, it, null) } }, onInstagram = { full()?.let { work.share(here, swing, it, "com.instagram.android") } },
            onBack = { making = false },
        ) {
            Option("Endlos", !swing) { if (work.part == null) swing = false }
            Option("Hin und zurück", swing) { if (work.part == null) swing = true }
        }
        return
    }
    if (from == null) {
        LivingStart(::start, ::choose, onBack)
        return
    }
    val s = shot
    val a = area
    val pictures = remember(s) { s?.let(::SmallPictures) }
    val film = remember(a, loop, still) {
        val l = loop?.second
        val b = still?.second
        if (s == null || a == null || l == null || b == null || pictures == null) null else LivingFilm(b, a, l, s.fps, pictures)
    }
    LivingScreen(
        film, a, moves, s != null && a !== s.suggestion,
        when {
            a == null || s == null || !a.empty && s.alive(a) -> "Nur das Gelbe bewegt sich. Tippen zeigt es, malen ändert es."
            a.empty -> "Nichts ist ausgewählt. Mal an, was sich bewegen soll."
            else -> "Hier war im Video alles ruhig. Mal etwas anderes an."
        },
        state, state == null && a != null && !a.empty && loop?.first === a, { moves = it }, { stroke -> area = area?.paint(stroke, moves) }, { area = s?.suggestion }, { making = true },
        onOther = { from = null; clear() }, onBack = onBack,
    )
}
