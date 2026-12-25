package app.blickwinkel

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Feed
import app.blickwinkel.composer.Look
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bis zu neun Fotos, wie sie im Profil nebeneinander stehen: drei pro Reihe, hochkant 3:4, das neueste oben links.
 * [images] schon in der gezeigten Reihenfolge; null = wird noch entwickelt. [onSwap] vertauscht zwei Plätze.
 */
@Composable
fun FeedScreen(
    images: List<Bitmap?>, looks: List<Pair<Look, Float>>, look: Look?, even: Boolean, busy: String?,
    onLook: (Look?) -> Unit, onEven: (Boolean) -> Unit, onMix: () -> Unit, onSwap: (Int, Int) -> Unit,
    onSave: () -> Unit, onShare: () -> Unit, onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var held by remember { mutableStateOf<Int?>(null) }
    val ready = busy == null && images.none { it == null }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        BackHead("Feed planen", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(2.dp)) {
            images.indices.chunked(Feed.ROW).forEach { row ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
                    row.forEach { i ->
                        Box(
                            Modifier.weight(1f).aspectRatio(3f / 4).background(Panel).clickable(onClickLabel = if (held == null) "Zum Tauschen wählen" else "Hierhin tauschen") {
                                val h = held
                                held = if (h == null) i else null
                                if (h != null && h != i) onSwap(h, i)
                            }.marked(held == i),
                            Alignment.Center,
                        ) {
                            val b = images[i]
                            if (b == null) CircularProgressIndicator(color = Yellow)
                            else Image(b.asImageBitmap(), "Foto auf Platz ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    }
                    repeat(Feed.ROW - row.size) { Box(Modifier.weight(1f)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(
                    if (held == null) "Tippe zwei Fotos an, um sie zu tauschen. Poste das letzte zuerst, dann steht es im Profil genau so." else "Mit welchem Foto soll es tauschen?",
                    Modifier.weight(1f), style = Small, color = Soft,
                )
                WordButton(Icons.Rounded.Shuffle, "Mischen") { held = null; if (ready) onMix() }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Ein Look für alle", Modifier.weight(1f), style = Label)
            Switch("Gleich hell", even) { onEven(!even) }
        }
        OptionRow {
            Option("Wie jetzt", look == null) { onLook(null) }
            looks.forEach { (l, _) -> Option(l.title, l == look) { onLook(l) } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
            ActionButton(busy ?: "Alle speichern", Modifier.weight(2f), strong = true, enabled = ready, onClick = onSave)
            ActionButton("Teilen", Modifier.weight(1f), enabled = ready, onClick = onShare)
        }
    }
}

@Composable
internal fun FeedRoute(shots: List<Shot>, tools: SeriesTools = SeriesTools(), onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val series = rememberSeries(shots, 520, tools, onBack = onBack)
    var order by remember { mutableStateOf(shots.indices.toList()) }
    FeedScreen(
        order.map { series.images[it] }, series.looks, series.look, series.even, series.busy, onLook = series::change, onEven = series::change,
        onMix = {
            scope.launch {
                val now = order
                val best = withContext(Dispatchers.Default) { Feed.mix(now.mapNotNull { series.images[it] }.map { Feed.tone(PhotoStore.rgb(it)) }) }
                if (order == now && best.size == now.size) order = best.map { now[it] }
            }
        },
        onSwap = { a, b -> order = order.toMutableList().also { it[a] = order[b]; it[b] = order[a] } },
        // Das letzte zuerst: So steht in der Galerie und beim Posten am Ende das oben links vorne
        onSave = { series.save(order.reversed()) }, onShare = { series.share(order.reversed(), null) },
        onBack = onBack,
    )
}
