package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import app.blickwinkel.composer.BodyFinder
import app.blickwinkel.composer.Caption
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.ModelFiles
import app.blickwinkel.composer.RgbImage
import app.blickwinkel.composer.cutOut
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CaptionFont(val title: String, val file: Int) {
    BOLD("Kräftig", R.font.barlow_condensed_extrabold), ELEGANT("Elegant", R.font.dm_serif_display), HAND("Handschrift", R.font.permanent_marker);

    fun face(context: Context): Typeface = checkNotNull(ResourcesCompat.getFont(context, file))
}

enum class CaptionInk(val title: String, val color: Int) { WHITE("Weiß", 0xFFFAFAF7.toInt()), BLACK("Schwarz", 0xFF16161A.toInt()), YELLOW("Gelb", 0xFFFFC233.toInt()) }

/** Was geschrieben steht und wo: Mitte und Breite in Anteilen des Bildes. */
data class CaptionStyle(val text: String, val font: CaptionFont, val ink: CaptionInk, val x: Float, val y: Float, val width: Float)

/** Umriss der Schrift, wie sie wirklich aussieht; ohne die Leerräume, die eine Schrift um sich herum hat. */
internal fun captionPath(text: String, face: Typeface): Pair<Path, RectF> {
    val path = Path()
    Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = 200f }.getTextPath(text, 0, text.length, 0f, 0f, path)
    return path to RectF().also { path.computeBounds(it, true) }
}

/** [cover]: deckend, wo etwas vor der Schrift steht. */
internal fun drawCaption(canvas: Canvas, w: Float, h: Float, cover: Bitmap, s: CaptionStyle, face: Typeface) {
    val (path, b) = captionPath(s.text, face)
    if (b.width() <= 0f) return
    val k = s.width * w / b.width()
    path.transform(Matrix().apply { setTranslate(-b.centerX(), -b.centerY()); postScale(k, k); postTranslate(s.x * w, s.y * h) })
    val whole = RectF(0f, 0f, w, h)
    val layer = canvas.saveLayer(whole, null)
    // Einen Hauch durchscheinend, dann gehört die Schrift ins Bild
    canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.ink.color; alpha = 246 })
    canvas.drawBitmap(cover, null, whole, Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
    canvas.restoreToCount(layer)
}

internal fun coverOf(c: Caption): Bitmap = Bitmap.createBitmap(IntArray(c.w * c.h) { (c.cover[it] * 255).roundToInt() shl 24 }, c.w, c.h, Bitmap.Config.ARGB_8888)

/** [photo] = null: wird vorbereitet. */
@Composable
fun CaptionScreen(
    photo: Bitmap?, cover: Bitmap?, style: CaptionStyle?, hint: String, busy: Boolean, onStyle: (CaptionStyle) -> Unit, onPlace: () -> Unit,
    onSave: () -> Unit, onShare: () -> Unit, onInstagram: () -> Unit, onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val now by rememberUpdatedState(style)
    val change by rememberUpdatedState(onStyle)
    val face = remember(style?.font) { style?.font?.face(context) }
    // Was darunter liegt, soll keine Berührungen bekommen
    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { detectTapGestures { } }.safeDrawingPadding().imePadding()) {
        BackHead("Schrift dahinter", onBack)
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), Alignment.Center) {
            if (photo == null || cover == null || style == null || face == null) CircularProgressIndicator(color = Yellow)
            else androidx.compose.foundation.Canvas(
                Modifier.aspectRatio(photo.width / photo.height.toFloat()).clipToBounds().semantics { contentDescription = "Foto mit Schrift" }.pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        now?.let { change(it.copy(x = (it.x + pan.x / size.width).coerceIn(0f, 1f), y = (it.y + pan.y / size.height).coerceIn(0f, 1f), width = (it.width * zoom).coerceIn(0.15f, 1.6f))) }
                    }
                },
            ) {
                drawIntoCanvas {
                    it.nativeCanvas.drawBitmap(photo, null, RectF(0f, 0f, size.width, size.height), Paint(Paint.FILTER_BITMAP_FLAG))
                    drawCaption(it.nativeCanvas, size.width, size.height, cover, style, face)
                }
            }
        }
        Text(hint, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = Small, color = Soft)
        if (style != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                BasicTextField(
                    style.text, { change(style.copy(text = it.replace("\n", "").take(MOST_LETTERS))) },
                    Modifier.weight(1f).clip(Corner).background(Panel).padding(horizontal = 14.dp, vertical = 13.dp).semantics { contentDescription = "Dein Wort" },
                    singleLine = true, textStyle = Label.copy(color = Paper), cursorBrush = SolidColor(Yellow),
                )
                ActionButton("Platz suchen", onClick = onPlace)
            }
            OptionRow(Modifier.padding(top = 8.dp)) { CaptionFont.entries.forEach { f -> Option(f.title, f == style.font) { change(style.copy(font = f)) } } }
            OptionRow(Modifier.padding(top = 6.dp)) { CaptionInk.entries.forEach { c -> Option(c.title, c == style.ink) { change(style.copy(ink = c)) } } }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
            val m = Modifier.weight(1f)
            val ready = photo != null && cover != null && !busy && !style?.text.isNullOrBlank()
            ActionButton("Speichern", m, enabled = ready, onClick = onSave)
            ActionButton("Teilen", m, enabled = ready, onClick = onShare)
            ActionButton("Instagram", m, strong = true, enabled = ready, onClick = onInstagram)
        }
    }
}

private const val MOST_LETTERS = 18

/** Steht jemand im Bild, wird er genau freigestellt: Die Tiefenkarte allein lässt Haare und Finger ausfransen. null = niemand da, oder es klappt nicht. */
private fun person(context: Context, img: RgbImage): FloatArray? = try {
    val files = ModelFiles { name -> context.assets.openFd(name).use { fd -> FileInputStream(fd.fileDescriptor).channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length) } }
    if (BodyFinder(files, 4).use { it.find(img) } == null) null else Caption.matte(cutOut(files, img), img.width, img.height)
} catch (e: Throwable) {
    // Dann eben nur nach der Tiefe, wie bisher
    null
}

/** Schrift hinter dem Motiv des fertigen Fotos. */
@Composable
internal fun CaptionRoute(uri: Uri, edit: Edit, depth: suspend (Bitmap) -> Layers?, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var done by remember { mutableStateOf<Bitmap?>(null) }
    var small by remember { mutableStateOf<Bitmap?>(null) }
    val out = rememberDelivery(listOf("Schrift", uri, edit.encode()))
    var style by remember { mutableStateOf<CaptionStyle?>(null) }
    /** Selbst verschoben: Dann bleibt die Schrift, wo sie ist, auch wenn sich das Wort ändert. */
    var moved by remember { mutableStateOf(false) }
    val caption by produceState<Caption?>(null, uri) {
        try {
            val room = Darkroom.open(context, uri, 4000)
            val full = room.render(edit.copy(border = Border.NONE))
            val k = minOf(1f, 1300f / maxOf(full.width, full.height))
            val s = Bitmap.createScaledBitmap(full, (full.width * k).roundToInt().coerceAtLeast(1), (full.height * k).roundToInt().coerceAtLeast(1), true)
            val layers = depth(s)
            if (layers == null) {
                Toast.makeText(context, "Vorne und hinten ließ sich hier nicht erkennen.", Toast.LENGTH_LONG).show()
                return@produceState onBack()
            }
            val c = withContext(Dispatchers.Default) { PhotoStore.rgb(s).let { Caption.of(it, layers, person(context, it)) } }
            done = full
            small = s
            value = c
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
    val cover = remember(caption) { caption?.let(::coverOf) }

    suspend fun placed(s: CaptionStyle, ink: Boolean): CaptionStyle {
        val c = caption ?: return s
        if (s.text.isBlank()) return s
        val face = s.font.face(context)
        val spot = withContext(Dispatchers.Default) { captionPath(s.text, face).second.let { b -> c.place(b.width() / b.height().coerceAtLeast(1f), s.text.length) } }
        return s.copy(x = spot.x, y = spot.y, width = spot.width, ink = if (!ink || s.ink == CaptionInk.YELLOW) s.ink else if (spot.white) CaptionInk.WHITE else CaptionInk.BLACK)
    }
    LaunchedEffect(caption) {
        if (caption == null || style != null) return@LaunchedEffect
        // Der Monat passt immer und ist gleich ein schönes Beispiel
        val word = SimpleDateFormat("MMMM", Locale.GERMANY).format(withContext(Dispatchers.IO) { PhotoStore.info(context, uri).date }).uppercase(Locale.GERMANY)
        style = placed(CaptionStyle(word, CaptionFont.BOLD, CaptionInk.WHITE, 0.5f, 0.3f, 0.9f), true)
    }

    /** null = noch nicht fertig geladen. */
    fun made(insta: Boolean): (suspend () -> Bitmap)? {
        val photo = done ?: return null
        val over = cover ?: return null
        val s = style ?: return null
        return {
            val b = withContext(Dispatchers.Default) { photo.copy(Bitmap.Config.ARGB_8888, true).also { drawCaption(Canvas(it), it.width.toFloat(), it.height.toFloat(), over, s, s.font.face(context)) } }
            if (insta) PhotoStore.forInstagram(b) else b
        }
    }
    fun share(app: String?) {
        val make = made(app != null) ?: return
        out.share(scope) { sendPhoto(context, PhotoStore.share(context, make()), app) }
    }
    fun save() {
        val make = made(false) ?: return
        out.save(style ?: return) { PhotoStore.save(context, make()) }
    }
    CaptionScreen(
        small, cover, style,
        when {
            caption == null -> "Ich schaue, was vorne steht …"
            caption?.useful == false -> "Hier steht nichts klar im Vordergrund. Die Schrift liegt dann einfach auf dem Bild."
            else -> "Mit einem Finger schieben, mit zweien größer oder kleiner."
        },
        out.busy,
        onStyle = { new ->
            val old = style
            style = new
            if (old != null && (old.x != new.x || old.y != new.y || old.width != new.width)) moved = true
            else if (!moved && old != null && (old.text != new.text || old.font != new.font)) scope.launch {
                val p = placed(new, false)
                // Inzwischen weitergetippt: Dann gilt der nächste Durchgang
                if (style == new) style = p
            }
        },
        onPlace = {
            moved = false
            scope.launch { style?.let { s -> placed(s, true).let { if (style == s) style = it } } }
        },
        onSave = ::save, onShare = { share(null) }, onInstagram = { share("com.instagram.android") },
        onBack = onBack,
    )
}
