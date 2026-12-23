package app.blickwinkel

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

data class DoublesUi(
    /** null = es wird noch gesucht. */
    val all: List<Gallery.Double>? = null,
    /** Von diesen (nach Inhalt) bleiben alle Kopien. */
    val spared: Set<String> = emptySet(),
    val done: Int = 0,
    val of: Int = 0,
)

/** Genau gleiche Dateien aus der ganzen Galerie. Von jedem Bild bleibt eins übrig. */
@Composable
fun ColumnScope.DoublesBody(ui: DoublesUi, picture: suspend (Media) -> Bitmap?, onSpare: (Gallery.Double) -> Unit, onTrash: (List<Gallery.Double>) -> Unit) {
    val all = ui.all
    if (all == null) Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = Yellow)
        Text(if (ui.of == 0) "Ich schaue deine Galerie durch …" else "${ui.done} von ${ui.of} Dateien verglichen", Modifier.padding(top = 16.dp), color = Soft)
    }
    else if (all.isEmpty()) Box(Modifier.weight(1f), Alignment.Center) { Notice("Nichts doppelt", "Jedes Foto und Video gibt es genau einmal.") }
    else {
        val chosen = all.filter { it.id !in ui.spared }
        val extra = chosen.flatMap { it.extra }
        LazyVerticalGrid(
            GridCells.Adaptive(108.dp), Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            item("kopf", { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("Von jedem Bild bleibt eins", style = Heading)
                    Text("Nur genau gleiche Dateien. Tippe eins an, wenn du alle Kopien davon behalten willst.", Modifier.padding(top = 2.dp))
                    if (extra.any { it.chat }) Text("Manche Kopien gehören zu einem Chat. Dort fehlt das Bild danach.", Modifier.padding(top = 6.dp), color = Yellow, style = Label)
                }
            }
            items(all, { it.keep.uri.toString() }) { d ->
                val image by produceState<Bitmap?>(null, d.keep.uri) { value = picture(d.keep) }
                val on = d.id !in ui.spared
                Box(
                    Modifier.aspectRatio(1f).background(Panel).clickable(onClickLabel = if (on) "Alle behalten" else "Kopien aussortieren") { onSpare(d) }
                        .semantics { contentDescription = "${d.extra.size + 1}× ${d.keep.name}"; selected = on },
                    Alignment.BottomStart,
                ) {
                    image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer { alpha = if (on) 1f else 0.3f }, contentScale = ContentScale.Crop) }
                    Text(
                        if (on) "${d.extra.size + 1}×  ·  ${sizeText(d.size)}" else "Alle bleiben", Modifier.fillMaxWidth().background(Ink.copy(alpha = 0.72f)).padding(horizontal = 7.dp, vertical = 4.dp),
                        style = Small, color = if (on) Paper else Green, maxLines = 1,
                    )
                }
            }
        }
        ActionButton(
            if (extra.isEmpty()) "Nichts ausgewählt" else "${extra.size} ${if (extra.size == 1) "Kopie" else "Kopien"} in den Papierkorb, ${sizeText(extra.sumOf { it.size })}",
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), strong = true, enabled = extra.isNotEmpty(),
        ) { onTrash(chosen) }
    }
}

/** Was schon aussortiert ist, bevor es in den Papierkorb geht. Antippen holt es zurück. */
@Composable
fun QueueScreen(all: List<Gallery.Gone>, picture: suspend (Uri) -> Bitmap?, onKeep: (Gallery.Gone) -> Unit, onTrash: () -> Unit, onBack: () -> Unit) =
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        BackHead("Aussortiert", onBack)
        Text("Tippe an, was doch bleiben soll.", Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp))
        LazyVerticalGrid(
            GridCells.Adaptive(108.dp), Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(all, { it.uri.toString() }) { g ->
                val image by produceState<Bitmap?>(null, g.uri) { value = picture(g.uri) }
                Box(
                    Modifier.aspectRatio(1f).background(Panel).clickable(onClickLabel = "Doch behalten") { onKeep(g) }.semantics { contentDescription = "Aussortiert, ${sizeText(g.size)}" },
                    Alignment.BottomStart,
                ) {
                    image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    Text(sizeText(g.size), Modifier.fillMaxWidth().background(Ink.copy(alpha = 0.72f)).padding(horizontal = 7.dp, vertical = 4.dp), style = Small, color = Paper, maxLines = 1)
                }
            }
        }
        ActionButton("${all.size} in den Papierkorb (${sizeText(all.sumOf { it.size })})", Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), strong = true, onClick = onTrash)
    }
