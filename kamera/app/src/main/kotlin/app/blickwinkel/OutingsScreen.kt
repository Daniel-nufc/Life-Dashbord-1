package app.blickwinkel

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.FEW
import app.blickwinkel.composer.Highlights
import java.util.Locale

/** Alle Ausflüge aus der Galerie, die neuesten zuerst. [trips] null = wird noch gelesen. */
@Composable
fun OutingsScreen(
    access: Gallery.Access, trips: List<Outing>?, list: LazyListState, thumb: suspend (Media) -> Bitmap?,
    onOpen: (Outing) -> Unit, onAllow: () -> Unit, onSettings: () -> Unit, onBack: () -> Unit,
) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead("Ausflüge", onBack)
    if (access == Gallery.Access.NONE) {
        Notice("Darf ich deine Galerie sehen?", "Dann finde ich die Tage, an denen du viel fotografiert hast, und suche die besten Bilder heraus. Alles bleibt auf deinem Handy.", Modifier.weight(1f)) {
            ActionButton("Galerie erlauben", Modifier.fillMaxWidth(), strong = true, onClick = onAllow)
            QuietButton("Kein Fenster? Einstellungen öffnen", Modifier.padding(top = 6.dp), onClick = onSettings)
        }
        return@Column
    }
    if (trips.isNullOrEmpty()) Notice(
        if (trips == null) "Ich lese deine Galerie …" else "Noch kein Ausflug",
        if (trips == null) "" else "Sobald du an einem Tag mindestens $FEW Fotos machst, taucht er hier auf.", Modifier.weight(1f),
    )
    else LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { Text("Tippe etwas an. Ich suche die besten Fotos heraus, du machst daraus einen Beitrag.", Modifier.padding(horizontal = 4.dp)) }
        items(trips, { it.key }) { t ->
            Column(Modifier.fillMaxWidth().clip(Corner).clickable(onClickLabel = "Beste Fotos suchen", role = Role.Button) { onOpen(t) }) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    t.cover.chunked(if (t.year == null) 4 else 3).forEach { some ->
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp)) {
                            some.forEach { m ->
                                val image by produceState<Bitmap?>(null, m) { value = thumb(m) }
                                Box(Modifier.weight(1f).aspectRatio(if (t.year == null) 3f / 4 else 1f).background(Panel)) { image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(t.title, Modifier.weight(1f), style = Heading, fontSize = if (t.year == null) Heading.fontSize else 28.sp)
                    Text("${number(t.photos.size)} Fotos", style = Small)
                }
            }
        }
    }
    if (access == Gallery.Access.SOME) QuietButton("Ich sehe nur einen Teil. Alle Fotos freigeben", color = Yellow, onClick = onSettings)
}

private fun number(n: Int) = String.format(Locale.GERMANY, "%,d", n)

/** Die Auswahl aus einem Ausflug: Angekreuztes kommt in den Beitrag, in dieser Reihenfolge. [picks] null = wird noch gesucht. */
@Composable
fun OutingScreen(
    title: String, count: Int, progress: Float, picks: OutingPicks?, busy: String?, thumb: suspend (Media) -> Bitmap?,
    onToggle: (Media) -> Unit, onUse: (OutingUse) -> Unit, onBack: () -> Unit,
) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead(title, onBack)
    if (picks == null) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            CircularProgressIndicator({ progress }, color = Yellow, trackColor = Panel)
            Text("Ich suche die besten aus ${number(count)} Fotos, ${percentText(progress, false)} %", style = Heading)
            Text("Lass die App so lange offen.", style = Small)
        }
        return@Column
    }
    val order = picks.order
    val spare = picks.all.map { it.first }.filter { it !in order }
    LazyVerticalGrid(
        GridCells.Adaptive(108.dp), Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (chosen in listOf(true, false)) {
            val some = if (chosen) order else spare
            if (some.isNotEmpty()) item("kopf $chosen", { GridItemSpan(maxLineSpan) }) {
                Text(if (chosen) "Kommt hinein" else "Auch gut", Modifier.padding(horizontal = 4.dp).padding(top = if (chosen) 2.dp else 14.dp, bottom = 2.dp), style = Label)
            }
            itemsIndexed(some, { _, m -> m.uri.toString() }) { i, m ->
                val image by produceState<Bitmap?>(null, m) { value = thumb(m) }
                Box(
                    Modifier.animateItem().aspectRatio(3f / 4).clip(FrameCorner).background(Panel).toggleable(chosen, enabled = busy == null, role = Role.Checkbox) { onToggle(m) }
                        .semantics { if (chosen) stateDescription = "Nummer ${i + 1}" }.marked(chosen),
                ) {
                    image?.let { Image(it.asImageBitmap(), "Foto", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    if (chosen) Text("${i + 1}", Modifier.align(Alignment.TopStart).padding(10.dp).background(Yellow, FrameCorner).padding(horizontal = 8.dp, vertical = 1.dp), style = Label, color = Ink)
                }
            }
        }
    }
    Text(
        when {
            order.size < 2 -> "Tippe mindestens zwei Fotos an."
            order.size == Highlights.MOST && spare.isNotEmpty() -> "Mehr als ${Highlights.MOST} gehen nicht. Tippe eins an, um es herauszunehmen."
            else -> "Antippen nimmt ein Foto heraus oder dazu. Deine Originale bleiben, wie sie sind."
        },
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = Small,
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
        if (busy != null) ActionButton(busy, Modifier.fillMaxWidth(), enabled = false) {}
        else {
            ActionButton("Video", Modifier.weight(1f), enabled = order.size > 1) { onUse(OutingUse.FILM) }
            ActionButton("Karussell machen", Modifier.weight(2f), strong = true, enabled = order.size > 1) { onUse(OutingUse.POST) }
        }
    }
}
