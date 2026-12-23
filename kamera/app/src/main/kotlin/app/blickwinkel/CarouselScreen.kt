package app.blickwinkel

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Carousel
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Proposal
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CarouselKind(val title: String) { STRIP("Nahtlos"), CLOSER("Näher ran") }

/** Schneidet die Seiten aus. Nahtlose Seiten sind auf den Punkt gleich breit, sonst springt das Bild beim Wischen. */
internal fun pagesOf(photo: Bitmap, frames: List<Frame>): List<Bitmap> {
    val w = frames.minOf { (it.width * photo.width).toInt() }.coerceAtLeast(1)
    val even = frames.all { it.width == frames[0].width }
    val start = (frames[0].left * photo.width).toInt()
    return frames.mapIndexed { i, f ->
        val pw = if (even) w else (f.width * photo.width).toInt().coerceAtLeast(1)
        val ph = (pw / Carousel.PAGE).roundToInt().coerceIn(1, photo.height)
        val x = if (even) start + i * w else (f.left * photo.width).toInt()
        Bitmap.createBitmap(photo, x.coerceIn(0, photo.width - pw), (f.top * photo.height).toInt().coerceIn(0, photo.height - ph), pw, ph)
    }
}

/** [pages] = null: wird vorbereitet. [count]: Zahl der Seiten bei „Nahtlos“, [shift]: Lage des Streifens, null = lässt sich nicht verschieben. */
@Composable
fun CarouselScreen(
    pages: List<Bitmap>?, kind: CarouselKind, count: Int, shift: Float?, busy: Boolean, onKind: (CarouselKind) -> Unit, onCount: (Int) -> Unit, onShift: (Float) -> Unit,
    onSave: () -> Unit, onShare: () -> Unit, onInstagram: () -> Unit, onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val state = rememberPagerState { pages?.size ?: 1 }
    // Was darunter liegt, soll keine Berührungen bekommen
    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { detectTapGestures { } }.safeDrawingPadding()) {
        PageHead("Karussell") { QuietButton("Zurück", onClick = onBack) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            val w = minOf(maxWidth, maxHeight * Carousel.PAGE)
            if (pages == null) CircularProgressIndicator(color = Yellow)
            // Ohne Lücke zwischen den Seiten, genau wie bei Instagram
            else HorizontalPager(state, Modifier.size(w, w / Carousel.PAGE)) { i ->
                pages.getOrNull(i)?.let { Image(it.asImageBitmap(), "Seite ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
        }
        Text(
            if (pages == null) "Ich schneide die Seiten …" else "Seite ${state.currentPage.coerceAtMost(pages.size - 1) + 1} von ${pages.size}. Wisch zur Seite, so sieht es auf Instagram aus.",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = Small, color = Soft,
        )
        OptionRow { CarouselKind.entries.forEach { k -> Option(k.title, k == kind) { onKind(k) } } }
        if (kind == CarouselKind.STRIP) {
            OptionRow(Modifier.padding(top = 6.dp)) { (2..Carousel.MOST).forEach { n -> Option("$n Seiten", n == count) { onCount(n) } } }
            if (shift != null) Scale(shift, onShift, "Streifen verschieben", Modifier.padding(horizontal = 16.dp), -1f..1f)
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
            val m = Modifier.weight(1f)
            val ready = pages != null && !busy
            ActionButton("Speichern", m, enabled = ready, onClick = onSave)
            ActionButton("Teilen", m, enabled = ready, onClick = onShare)
            ActionButton("Instagram", m, strong = true, enabled = ready, onClick = onInstagram)
        }
    }
}

/** Das ganze Foto (mit Filter, ohne Zuschnitt) als Seiten zum Wischen. [hunt]: findet, worauf es am Ende hinausläuft. */
@Composable
internal fun CarouselRoute(uri: Uri, edit: Edit, hunt: suspend (Bitmap, Int) -> List<Proposal>?, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(CarouselKind.STRIP) }
    var count by remember { mutableIntStateOf(0) }
    /** null = die App sucht den Platz selbst. */
    var shift by remember { mutableStateOf<Float?>(null) }
    var busy by remember { mutableStateOf(false) }
    val plain = edit.copy(border = Border.NONE, format = null, cropX = 0f, cropY = 0f, cropZoom = 1f)
    /** Funde im Foto, der beste zuerst; null = noch nicht gesucht. */
    var finds by remember { mutableStateOf<List<Frame>?>(null) }
    val full by produceState<Bitmap?>(null, uri) {
        try {
            val room = Darkroom.open(context, uri, 6000)
            val b = room.render(plain)
            count = Carousel.pages(b.width, b.height)
            value = b
            val raw = room.whole(plain).first
            val k = 1600f / maxOf(raw.width, raw.height, 1600)
            val s = Bitmap.createScaledBitmap(raw, (raw.width * k).roundToInt().coerceAtLeast(1), (raw.height * k).roundToInt().coerceAtLeast(1), true)
            finds = hunt(s, maxOf(b.width, b.height)).orEmpty().map { it.format.cut(s.width, s.height, it.cropX, it.cropY, it.cropZoom) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (value != null) finds = emptyList()
            else {
                Toast.makeText(context, "Das Foto ließ sich nicht öffnen.", Toast.LENGTH_LONG).show()
                onBack()
            }
        } catch (e: OutOfMemoryError) {
            Toast.makeText(context, "Dafür reicht der Arbeitsspeicher gerade nicht.", Toast.LENGTH_LONG).show()
            onBack()
        }
    }
    LaunchedEffect(finds, kind) {
        if (kind == CarouselKind.CLOSER && finds?.isEmpty() == true) {
            Toast.makeText(context, "Hier steckt kein Detail, auf das es sich zu fahren lohnt.", Toast.LENGTH_LONG).show()
            kind = CarouselKind.STRIP
        }
    }
    val b = full
    val strip = remember(b, count, shift, finds) { b?.let { Carousel.strip(it.width, it.height, count, finds.orEmpty(), shift) } }
    val frames = when {
        b == null || strip == null -> null
        kind == CarouselKind.STRIP -> Carousel.cut(strip, count)
        else -> finds?.firstOrNull()?.let { Carousel.closer(b.width, b.height, it) }
    }
    val small = remember(b) { b?.let { val k = minOf(1f, 2400f / maxOf(it.width, it.height)); Bitmap.createScaledBitmap(it, (it.width * k).roundToInt().coerceAtLeast(1), (it.height * k).roundToInt().coerceAtLeast(1), true) } }
    val pages = remember(small, frames) { if (small == null || frames == null) null else pagesOf(small, frames) }
    // Wo der Streifen gerade liegt, damit der Regler dort anfängt
    val at = strip?.let { s -> if (s.width < 0.995f) 2 * s.left / (1 - s.width) - 1 else if (s.height < 0.995f) 2 * s.top / (1 - s.height) - 1 else null }

    fun finish(insta: Boolean, then: suspend (List<Bitmap>) -> Unit) {
        val photo = b ?: return
        val f = frames ?: return
        busy = true
        scope.launch {
            try {
                val out = withContext(Dispatchers.Default) {
                    if (!insta) pagesOf(photo, f)
                    // Erst den ganzen Streifen verkleinern und schärfen, dann schneiden: So bleibt die Naht unsichtbar
                    else if (kind == CarouselKind.STRIP) pagesOf(photo, f).let { p ->
                        val wide = Bitmap.createBitmap(photo, (f[0].left * photo.width).toInt().coerceIn(0, photo.width - p.size * p[0].width), (f[0].top * photo.height).toInt().coerceIn(0, photo.height - p[0].height), p.size * p[0].width, p[0].height)
                        val s = PhotoStore.forInstagram(wide, p.size * PhotoStore.INSTA_WIDTH)
                        List(p.size) { i -> Bitmap.createBitmap(s, i * (s.width / p.size), 0, s.width / p.size, s.height) }
                    }
                    else pagesOf(photo, f).map { PhotoStore.forInstagram(it) }
                }
                then(out)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "Speichern hat nicht geklappt. Ist noch Platz auf dem Handy?", Toast.LENGTH_LONG).show()
            } catch (e: OutOfMemoryError) {
                Toast.makeText(context, "Dafür reicht der Arbeitsspeicher gerade nicht.", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }
    CarouselScreen(
        pages, kind, count, at, busy, onKind = { kind = it }, onCount = { count = it; shift = null }, onShift = { shift = it },
        onSave = { finish(false) { PhotoStore.saveAll(context, it); Toast.makeText(context, "${it.size} Seiten in der Galerie gespeichert", Toast.LENGTH_SHORT).show() } },
        onShare = { finish(false) { sendPhotos(context, PhotoStore.shareAll(context, it), null) } },
        onInstagram = { finish(true) { sendPhotos(context, PhotoStore.shareAll(context, it), "com.instagram.android") } },
        onBack = onBack,
    )
}
