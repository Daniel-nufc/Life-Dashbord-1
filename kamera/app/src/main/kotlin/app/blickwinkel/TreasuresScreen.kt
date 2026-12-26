package app.blickwinkel

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame

/** [found] = null: Die Galerie wird noch gelesen. [seen] von [total] Fotos sind angesehen, [waiting] davon kommen noch gründlich dran. */
data class TreasuresUi(val access: Gallery.Access, val found: List<Treasure>?, val seen: Int, val total: Int, val searching: Boolean, val waiting: Int = 0)

/** Der fertige Ausschnitt, das ganze Foto in klein und wo der Ausschnitt darin liegt. */
class TreasureView(val done: Bitmap, val whole: Bitmap, val crop: Frame)

/** Starke Ausschnitte aus der ganzen Galerie. In der Ecke sieht man, aus welchem Foto sie stammen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TreasuresScreen(
    ui: TreasuresUi, view: suspend (Treasure) -> TreasureView?, onOpen: (Treasure) -> Unit, onHide: (Treasure) -> Unit,
    onSearch: (Boolean) -> Unit, onAllow: () -> Unit, onSettings: () -> Unit, onBack: () -> Unit,
) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    var asked by remember { mutableStateOf<Treasure?>(null) }
    BackHead("Schätze", onBack)
    if (ui.access == Gallery.Access.NONE) {
        Notice("Darf ich deine Galerie sehen?", "Dann suche ich in deinen alten Fotos nach starken Ausschnitten. Alles bleibt auf deinem Handy, und deine Fotos ändern sich nicht.", Modifier.weight(1f)) {
            ActionButton("Galerie erlauben", Modifier.fillMaxWidth(), strong = true, onClick = onAllow)
            QuietButton("Kein Fenster? Einstellungen öffnen", Modifier.padding(top = 6.dp), onClick = onSettings)
        }
        return@Column
    }
    val found = ui.found
    val finished = found != null && ui.seen >= ui.total && ui.waiting == 0
    if (found.isNullOrEmpty()) Notice(
        if (finished && ui.total == 0) "Noch nichts zu durchsuchen" else if (finished) "Kein Schatz dabei" else "In alten Fotos steckt mehr",
        if (finished && ui.total == 0) "Schätze suche ich nur in scharfen Fotos mit genug Bildpunkten zum Heranzoomen. Davon ist hier noch keins."
        else if (finished) "Ich habe alle ${ui.total} Fotos durchsucht. Mach neue, dann schaue ich wieder nach."
        else "Ich schaue kurz über alle Fotos und suche in den besten ganz genau. Du siehst nur Ausschnitte, die man sofort posten könnte, die stärksten kommen meist zuerst.",
        Modifier.weight(1f),
    )
    else LazyVerticalGrid(
        GridCells.Adaptive(150.dp), Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(found, { it.uri.toString() }) { t ->
            val v by produceState<TreasureView?>(null, t) { value = view(t) }
            Column(Modifier.combinedClickable(onClickLabel = "Öffnen", onLongClickLabel = "Nicht mehr zeigen", onLongClick = { asked = t }) { onOpen(t) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(if (t.edit.format == Format.SQUARE) 1f else 3f / 4).clip(FrameCorner).background(Panel)) {
                    v?.let { p ->
                        Image(p.done.asImageBitmap(), t.title.ifEmpty { "Fund" }, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        Image(
                            p.whole.asImageBitmap(), "Daraus stammt es",
                            Modifier.align(Alignment.BottomEnd).padding(6.dp).fillMaxWidth(if (p.whole.width > p.whole.height) 0.42f else 0.3f).aspectRatio(p.whole.width / p.whole.height.toFloat()).background(Ink).padding(2.dp).drawWithContent {
                                drawContent()
                                val c = p.crop
                                handStroke(handFrame(Rect(c.left * size.width, c.top * size.height, c.right * size.width, c.bottom * size.height), 1.dp.toPx()), 1f, Yellow, 1.5.dp)
                            },
                            contentScale = ContentScale.FillBounds,
                        )
                    }
                }
                if (t.title.isNotEmpty()) Text(t.title, Modifier.padding(top = 5.dp), style = Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(dayText(t.time), Modifier.padding(top = if (t.title.isEmpty()) 5.dp else 0.dp), style = Small, color = Soft, maxLines = 1)
            }
        }
    }
    Text(
        when {
            found == null -> "Ich lese deine Galerie …"
            ui.searching && ui.seen >= ui.total -> if (ui.waiting == 1) "Alle angesehen. Bei einem schaue ich noch genau hin." else "Alle angesehen. Bei den besten ${ui.waiting} schaue ich noch genau hin."
            ui.searching -> "${ui.seen} von ${ui.total} Fotos angesehen. Lass die App offen."
            finished && ui.total == 0 -> "Keine passenden Fotos gefunden."
            finished -> "Alle ${ui.total} Fotos durchsucht."
            ui.seen > 0 -> "${ui.seen} von ${ui.total} Fotos angesehen."
            else -> if (ui.total == 1) "1 Foto ist groß genug" else "${ui.total} Fotos sind groß genug für einen Ausschnitt"
        },
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = Label, color = Soft,
    )
    if (ui.access == Gallery.Access.SOME) QuietButton("Ich sehe nur einen Teil. Alle Fotos freigeben", color = Yellow, onClick = onSettings)
    if (!finished) ActionButton(
        if (ui.searching) "Anhalten" else if (ui.seen > 0) "Weiter suchen" else "Suchen", Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp),
        strong = !ui.searching, enabled = found != null,
    ) { onSearch(!ui.searching) }
    asked?.let { t ->
        AlertDialog(
            { asked = null },
            confirmButton = { QuietButton("Nicht mehr zeigen", color = Yellow) { asked = null; onHide(t) } },
            dismissButton = { QuietButton("Behalten") { asked = null } },
            title = { Text("Gefällt dir nicht?") }, text = { Text("Dein Foto bleibt in der Galerie, nur der Vorschlag verschwindet hier.") }, containerColor = Panel, shape = Corner,
        )
    }
}
