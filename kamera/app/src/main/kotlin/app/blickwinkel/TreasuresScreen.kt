package app.blickwinkel

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame

/**
 * [found] = null: Die Galerie wird noch gelesen; sonst schon geordnet nach [order]. [seen] von [total] Fotos sind angesehen,
 * [waiting] davon kommen noch gründlich dran. [enough]: In den übrigen lohnt es sich kaum noch. [undecided]: noch nicht durchgesehen.
 */
data class TreasuresUi(
    val access: Gallery.Access, val found: List<Treasure>?, val seen: Int, val total: Int, val searching: Boolean, val waiting: Int = 0, val enough: Boolean = false,
    val shelves: List<Shelf> = emptyList(), val today: Treasure? = null, val order: Sorting = Sorting.BEST, val undecided: Int = 0,
    /** Sortiert sie schon nach dem eigenen Geschmack? */
    val learned: Boolean = false,
    /** Ordnet noch: so viele von so vielen angesehen. */
    val sorting: Pair<Int, Int>? = null,
)

class TreasuresActions(
    val open: (Treasure) -> Unit = {},
    val hide: (Treasure) -> Unit = {},
    val search: (Boolean) -> Unit = {},
    /** Auch da suchen, wo es sich kaum lohnt. */
    val rest: () -> Unit = {},
    val order: (Sorting) -> Unit = {},
    val shelf: (Shelf) -> Unit = {},
    val sift: () -> Unit = {},
    val allow: () -> Unit = {},
    val settings: () -> Unit = {},
    val back: () -> Unit = {},
)

/** Der fertige Ausschnitt, das ganze Foto in klein und wo der Ausschnitt darin liegt. */
class TreasureView(val done: Bitmap, val whole: Bitmap, val crop: Frame)

/** Starke Ausschnitte aus der ganzen Galerie: oben fertige Reihen, darunter alle Funde. In der Ecke sieht man, aus welchem Foto sie stammen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TreasuresScreen(ui: TreasuresUi, actions: TreasuresActions, grid: LazyGridState = rememberLazyGridState(), row: LazyListState = rememberLazyListState(), view: suspend (Treasure) -> TreasureView?) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    var asked by remember { mutableStateOf<Treasure?>(null) }
    BackHead("Schätze", actions.back)
    if (ui.access == Gallery.Access.NONE) {
        Notice("Darf ich deine Galerie sehen?", "Dann suche ich in deinen alten Fotos nach starken Ausschnitten. Alles bleibt auf deinem Handy, und deine Fotos ändern sich nicht.", Modifier.weight(1f)) {
            ActionButton("Galerie erlauben", Modifier.fillMaxWidth(), strong = true, onClick = actions.allow)
            QuietButton("Kein Fenster? Einstellungen öffnen", Modifier.padding(top = 6.dp), onClick = actions.settings)
        }
        return@Column
    }
    val found = ui.found
    val finished = found != null && ui.seen >= ui.total && ui.waiting == 0
    if (found.isNullOrEmpty()) Notice(
        if (finished && ui.total == 0) "Noch nichts zu durchsuchen" else if (finished) "Kein Schatz dabei" else "In alten Fotos steckt mehr",
        if (finished && ui.total == 0) "Schätze suche ich nur in scharfen Fotos mit genug Bildpunkten zum Heranzoomen. Davon ist hier noch keins."
        else if (finished) "Ich habe alle ${ui.total} Fotos durchsucht. Mach neue, dann schaue ich wieder nach."
        else "Ich schaue kurz über alle Fotos und suche in den besten ganz genau. Aus den Funden mache ich Reihen, die du gleich posten kannst.",
        Modifier.weight(1f),
    )
    else LazyVerticalGrid(
        GridCells.Adaptive(150.dp), Modifier.weight(1f).fillMaxWidth(), grid, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Alles in einem: Käme oben erst später etwas dazu, bliebe die Liste am alten Platz stehen und niemand sähe es
        item("kopf", { GridItemSpan(maxLineSpan) }) {
            Column {
                ui.today?.let { t -> Today(t, view) { actions.open(t) } }
                if (ui.shelves.isNotEmpty()) {
                    Text("Fertige Reihen", Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp), style = Heading)
                    LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(ui.shelves, { it.id }) { s -> Cover(s, Modifier.animateItem(), view) { actions.shelf(s) } } }
                }
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = if (ui.today == null && ui.shelves.isEmpty()) 0.dp else 20.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(if (found.size == 1) "1 Fund" else "${found.size} Funde", Modifier.weight(1f), style = Heading)
                    if (ui.undecided > 1) ActionButton("Durchsehen", onClick = actions.sift)
                }
                if (ui.sorting != null && ui.order == Sorting.BEST) Text("Ich sortiere noch, ${ui.sorting.first} von ${ui.sorting.second}", Modifier.padding(start = 4.dp, top = 2.dp), style = Small, color = Soft)
                else if (ui.learned && ui.order == Sorting.BEST) Text("Nach deinem Geschmack sortiert, gelernt beim Durchsehen", Modifier.padding(start = 4.dp, top = 2.dp), style = Small, color = Soft)
                if (found.size > 3) Row(Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                    Sorting.entries.forEach { o -> Option(o.title, ui.order == o) { actions.order(o) } }
                }
            }
        }
        items(found, { it.uri.toString() }) { t ->
            Column(Modifier.combinedClickable(onClickLabel = "Öffnen", onLongClickLabel = "Nicht mehr zeigen", onLongClick = { asked = t }) { actions.open(t) }) {
                Find(t, view, Modifier.fillMaxWidth().aspectRatio(t.ratio), name = if (t.title.isEmpty()) "Fund" else null)
                if (t.title.isNotEmpty()) Text(t.title, Modifier.padding(top = 5.dp), style = Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(dayText(t.time), Modifier.padding(top = if (t.title.isEmpty()) 5.dp else 0.dp), style = Small, color = Soft, maxLines = 1)
            }
        }
    }
    val left = ui.waiting + ui.total - ui.seen
    Text(
        when {
            found == null -> "Ich lese deine Galerie …"
            ui.searching && ui.seen >= ui.total -> "Alle angesehen. In den besten suche ich noch genau, lass die App offen."
            ui.searching -> "${ui.seen} von ${ui.total} Fotos angesehen. Lass die App offen."
            finished && ui.total == 0 -> "Keine passenden Fotos gefunden."
            finished -> "Alle ${ui.total} Fotos durchsucht."
            ui.enough -> "Alle ${ui.total} Fotos angesehen, das Beste ist gefunden."
            ui.seen > 0 -> "${ui.seen} von ${ui.total} Fotos angesehen."
            else -> if (ui.total == 1) "1 Foto ist groß genug" else "${ui.total} Fotos sind groß genug für einen Ausschnitt"
        },
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = Label, color = Soft,
    )
    if (ui.access == Gallery.Access.SOME) QuietButton("Ich sehe nur einen Teil. Alle Fotos freigeben", color = Yellow, onClick = actions.settings)
    if (ui.enough && !ui.searching && !finished) QuietButton(if (left == 1) "Auch noch in dem letzten suchen" else "Auch in den $left schwächeren suchen", Modifier.padding(bottom = 4.dp), color = Yellow, onClick = actions.rest)
    else if (!finished) ActionButton(
        if (ui.searching) "Anhalten" else if (ui.seen > 0) "Weiter suchen" else "Suchen", Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp),
        strong = !ui.searching, enabled = found != null,
    ) { actions.search(!ui.searching) }
    asked?.let { t ->
        AlertDialog(
            { asked = null },
            confirmButton = { QuietButton("Nicht mehr zeigen", color = Yellow) { asked = null; actions.hide(t) } },
            dismissButton = { QuietButton("Behalten") { asked = null } },
            title = { Text("Gefällt dir nicht?") }, text = { Text("Dein Foto bleibt in der Galerie, nur der Vorschlag verschwindet hier.") }, containerColor = Panel, shape = Corner,
        )
    }
}

internal val Treasure.ratio get() = if (edit.format == Format.SQUARE) 1f else 3f / 4

/** Ein Fund, und auf Wunsch in der Ecke das ganze Foto, aus dem er stammt. */
@Composable
internal fun Find(t: Treasure, view: suspend (Treasure) -> TreasureView?, modifier: Modifier, origin: Boolean = true, name: String? = t.title.ifEmpty { "Fund" }, scale: ContentScale = ContentScale.Crop, over: @Composable BoxScope.() -> Unit = {}) {
    val v by produceState<TreasureView?>(null, t) { value = view(t) }
    Box(modifier.clip(FrameCorner).background(Panel)) {
        v?.let { p ->
            Image(p.done.asImageBitmap(), name, Modifier.fillMaxSize(), contentScale = scale)
            if (origin) Image(
                p.whole.asImageBitmap(), "Daraus stammt es",
                Modifier.align(Alignment.BottomEnd).padding(6.dp).fillMaxWidth(if (p.whole.width > p.whole.height) 0.42f else 0.3f).aspectRatio(p.whole.width / p.whole.height.toFloat()).background(Ink).padding(2.dp).drawWithContent {
                    drawContent()
                    val c = p.crop
                    handStroke(handFrame(Rect(c.left * size.width, c.top * size.height, c.right * size.width, c.bottom * size.height), 1.dp.toPx()), 1f, Yellow, 1.5.dp)
                },
                contentScale = ContentScale.FillBounds,
            )
        }
        over()
    }
}

/** Jeden Tag ein anderer Fund, groß genug, dass man Lust bekommt. */
@Composable
private fun Today(t: Treasure, view: suspend (Treasure) -> TreasureView?, onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(Corner).background(Panel).clickable(onClickLabel = "Öffnen", role = Role.Button, onClick = onOpen).padding(10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Find(t, view, Modifier.weight(1f).aspectRatio(t.ratio), origin = false, name = null)
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        Text("Fund des Tages", style = Label, color = Yellow)
        Text(t.title.ifEmpty { "Aus deinen Fotos" }, style = Heading, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(dayText(t.time), style = Small)
        Text("Morgen kommt ein anderer.", Modifier.padding(top = 8.dp), style = Small)
    }
}

/** Deckblatt einer Reihe: links das stärkste Bild, rechts zwei weitere. */
@Composable
private fun Cover(s: Shelf, modifier: Modifier, view: suspend (Treasure) -> TreasureView?, onOpen: () -> Unit) = Column(modifier.width(186.dp).clip(FrameCorner).clickable(onClickLabel = "Reihe ansehen", role = Role.Button, onClick = onOpen)) {
    Row(Modifier.fillMaxWidth().aspectRatio(1.13f), Arrangement.spacedBy(3.dp)) {
        Find(s.finds.first(), view, Modifier.weight(2f).fillMaxSize(), origin = false, name = null)
        if (s.finds.size > 1) Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            for (i in 1..2) s.finds.getOrNull(i)?.let { Find(it, view, Modifier.weight(1f).fillMaxSize(), origin = false, name = null) }
        }
    }
    Text(s.title, Modifier.padding(top = 6.dp), style = Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(if (s.finds.size == 1) "1 Bild" else "${s.finds.size} Bilder", style = Small)
}
