package app.blickwinkel

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Look
import kotlinx.coroutines.launch

/** Seitenverhältnisse, die ein Beitrag aus mehreren Fotos haben kann; alle Seiten müssen gleich sein. */
enum class PostShape(val title: String, val ratio: Float) { TALL("4:5", 4f / 5), CLASSIC("3:4", 3f / 4), SQUARE("1:1", 1f), WIDE("Quer 4:3", 4f / 3) }

/** Womit ein Beitrag anfängt: die Form, bei der von allen Fotos am wenigsten wegfällt. Quer wird er nur, wenn es alle sind, auf Instagram wird das klein. [ratios]: Breite durch Höhe. */
internal fun shapeFor(ratios: List<Float>): PostShape =
    if (ratios.isNotEmpty() && ratios.all { it > 1.2f }) PostShape.WIDE
    // Bei Gleichstand das höhere: Es ist im Feed am größten
    else listOf(PostShape.CLASSIC, PostShape.TALL, PostShape.SQUARE).maxBy { s -> ratios.sumOf { minOf(it / s.ratio, s.ratio / it).toDouble() } }

/** Lage des Ausschnitts entlang der Seite, an der etwas wegfällt, 0..1; null = es fällt nichts Nennenswertes weg. */
internal val Frame.slide: Float? get() = if (width < 0.97f) left / (1 - width) else if (height < 0.97f) top / (1 - height) else null

internal fun Frame.slid(at: Float) = if (width < height) copy(left = at * (1 - width)) else copy(top = at * (1 - height))

/** Mehrere Fotos zum Wischen in einem Beitrag. [pages]: null = kommt noch. [slide]: Lage des Ausschnitts je Seite, null = nichts zu verschieben. [onFirst]: diese Seite ganz nach vorn. */
@Composable
fun PostScreen(
    pages: List<Bitmap?>, slide: List<Float?>, shape: PostShape, looks: List<Pair<Look, Float>>, look: Look?, even: Boolean, busy: String?,
    onSlide: (Int, Float) -> Unit, onShape: (PostShape) -> Unit, onLook: (Look?) -> Unit, onEven: (Boolean) -> Unit,
    onSave: () -> Unit, onShare: () -> Unit, onInstagram: () -> Unit, onBack: () -> Unit, onFirst: (Int) -> Unit = {},
) {
    BackHandler(onBack = onBack)
    val state = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val ready = busy == null && pages.none { it == null }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        val now = state.currentPage.coerceIn(pages.indices)
        BackHead("Karussell", onBack) { Text("Seite ${now + 1} von ${pages.size}", Modifier.padding(end = 16.dp), style = Label) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            val w = minOf(maxWidth, maxHeight * shape.ratio)
            HorizontalPager(state, Modifier.size(w, w / shape.ratio)) { i ->
                Box(Modifier.fillMaxSize().background(Panel), Alignment.Center) {
                    pages.getOrNull(i)?.let { Image(it.asImageBitmap(), "Seite ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: CircularProgressIndicator(color = Yellow)
                }
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            val at = slide[now]
            if (at != null) Text("Ausschnitt", style = Label)
            if (at != null) Scale(at, { onSlide(now, it) }, "Ausschnitt verschieben", Modifier.weight(1f), enabled = busy == null)
            else Text(if (now < pages.size - 1) "Wisch zur nächsten Seite" else "Das ist die letzte Seite", Modifier.weight(1f), style = Small)
            // Das erste Bild entscheidet, ob jemand wischt: Das soll man selbst bestimmen können
            if (now > 0) QuietButton("Als erstes", color = Yellow) {
                if (busy == null) {
                    onFirst(now)
                    scope.launch { state.animateScrollToPage(0) }
                }
            }
        }
        OptionRow {
            PostShape.entries.forEach { s -> Option(s.title, s == shape) { if (busy == null) onShape(s) } }
            Switch("Gleich hell", even) { onEven(!even) }
        }
        OptionRow(Modifier.padding(top = 4.dp)) {
            Option("Wie jetzt", look == null) { onLook(null) }
            looks.forEach { (l, _) -> Option(l.title, l == look) { onLook(l) } }
        }
        if (busy != null && pages.none { it == null }) ActionButton(busy, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), enabled = false) {}
        else Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
            val m = Modifier.weight(1f)
            ActionButton("Speichern", m, enabled = ready, onClick = onSave)
            ActionButton("Teilen", m, enabled = ready, onClick = onShare)
            ActionButton("Instagram", m, strong = true, enabled = ready, onClick = onInstagram)
        }
    }
}

/** [fit]: welcher Teil eines Fotos in dieses Seitenverhältnis passt. */
@Composable
internal fun PostRoute(shots: List<Shot>, fit: suspend (Bitmap, Float) -> Frame, tools: SeriesTools = SeriesTools(), onBack: () -> Unit) {
    val series = rememberSeries(shots, 1080, tools, stamp = false, onBack)
    /** null = noch keine gewählt, dann richtet sie sich nach den Fotos. */
    var chosen by remember { mutableStateOf<PostShape?>(null) }
    val shape = chosen ?: PostShape.CLASSIC
    /** Welches Foto auf welcher Seite steht. */
    var order by remember { mutableStateOf(shots.indices.toList()) }
    val cuts = remember { mutableStateMapOf<Pair<Int, PostShape>, Frame>() }
    LaunchedEffect(series.loaded, chosen) {
        if (!series.loaded) return@LaunchedEffect
        if (chosen == null) chosen = shapeFor(shots.indices.mapNotNull { series.own(it) }.map { it.width / it.height.toFloat() })
        else for (i in shots.indices) if (i to shape !in cuts) series.own(i)?.let { cuts[i to shape] = fit(it, shape.ratio) }
    }
    val frames = shots.indices.map { cuts[it to shape] }
    val pages = series.images.zip(frames).map { (b, f) -> remember(b, f) { if (b == null || f == null) null else PhotoStore.cutOut(b, f) } }
    // Festhalten, was beim Antippen galt: Die Reihe wird erst nach und nach fertig
    fun cut(): suspend (Int, Bitmap) -> Bitmap = frames.toList().let { all -> { i, b -> PhotoStore.cutOut(b, all[i]!!) } }
    PostScreen(
        order.map { pages[it] }, order.map { frames[it]?.slide }, shape, series.looks, series.look, series.even, series.busy,
        onSlide = { page, at -> (order[page] to shape).let { k -> cuts[k]?.let { cuts[k] = it.slid(at) } } }, onShape = { chosen = it }, onLook = series::change, onEven = series::change,
        // Die letzte Seite zuerst, dann steht in der Galerie die erste vorn
        onSave = { series.save(order.reversed(), { shape to frames[it] }, cut()) }, onShare = { series.share(order, null, cut()) },
        onInstagram = { cut().let { c -> series.share(order, "com.instagram.android") { i, b -> PhotoStore.forInstagram(c(i, b)) } } },
        onBack = onBack, onFirst = { page -> order = listOf(order[page]) + (order - order[page]) },
    )
}
