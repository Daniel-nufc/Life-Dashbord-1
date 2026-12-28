package app.blickwinkel

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Was sich aus einer Reihe machen lässt. */
private val uses = listOf(Together.FILM, Together.COLLAGE, Together.FEED, Together.SAVE)

/** Eine Reihe: Angetipptes kommt hinein, in der Reihenfolge der Nummern. [order]: das Gewählte, so wie es im Beitrag stünde. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShelfScreen(
    shelf: Shelf, order: List<Treasure>, busy: String?, view: suspend (Treasure) -> TreasureView?,
    onToggle: (Treasure) -> Unit, onOpen: (Treasure) -> Unit, onUse: (Together) -> Unit, onBack: () -> Unit,
) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead(shelf.title, onBack)
    LazyVerticalGrid(
        GridCells.Adaptive(108.dp), Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(shelf.finds, { it.uri.toString() }) { t ->
            val at = order.indexOf(t)
            Find(
                t, view,
                Modifier.aspectRatio(3f / 4).combinedClickable(
                    enabled = busy == null, role = Role.Checkbox, onClickLabel = if (at < 0) "Dazunehmen" else "Herausnehmen", onLongClickLabel = "Öffnen", onLongClick = { onOpen(t) },
                ) { onToggle(t) }.semantics { contentDescription = "${t.title.ifEmpty { "Fund" }}, ${dayText(t.time)}"; selected = at >= 0; if (at >= 0) stateDescription = "Nummer ${at + 1}" }.marked(at >= 0),
                origin = false, name = null,
            ) { if (at >= 0) Text("${at + 1}", Modifier.align(Alignment.TopStart).padding(10.dp).background(Yellow, FrameCorner).padding(horizontal = 8.dp, vertical = 1.dp), style = Label, color = Ink) }
        }
    }
    Text(
        when {
            shelf.finds.size < 2 -> "Behalte beim Durchsehen noch mehr, dann wird daraus ein Beitrag."
            order.size < 2 -> "Tippe mindestens zwei Bilder an."
            order.size == Shelf.MOST && shelf.finds.size > Shelf.MOST -> "Mehr als ${Shelf.MOST} gehen nicht. Tippe eins an, um es herauszunehmen."
            else -> "Antippen: rein oder raus. Lange drücken: öffnen."
        },
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = Small,
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
        if (busy != null) ActionButton(busy, Modifier.fillMaxWidth(), enabled = false) {}
        else {
            ActionButton("Karussell machen", Modifier.fillMaxWidth(), strong = true, enabled = order.size in Together.POST.count) { onUse(Together.POST) }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(6.dp)) {
                uses.forEach { u -> Box(Modifier.weight(1f)) { Tight { ActionButton(u.title, Modifier.fillMaxSize(), enabled = order.size in u.count) { onUse(u) } } } }
            }
        }
    }
}

/** Funde einzeln durchgehen: nach rechts behalten, nach links weg. [rest]: was noch kommt, das nächste zuerst; [kept]: so viele sind schon behalten. */
@Composable
fun SiftScreen(rest: List<Treasure>, kept: Int, canUndo: Boolean, view: suspend (Treasure) -> TreasureView?, onDecide: (Treasure, Boolean) -> Unit, onUndo: () -> Unit, onChosen: () -> Unit, onBack: () -> Unit) =
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        BackHead("Durchsehen", onBack)
        val now = rest.firstOrNull()
        if (now == null) {
            Notice(
                "Alle durchgesehen", if (kept == 0) "Behalten hast du diesmal nichts. Deine Fotos liegen alle noch in der Galerie." else if (kept == 1) "Ein Bild hast du behalten. Es liegt in „Deine Auswahl“." else "$kept Bilder hast du behalten. Sie liegen in „Deine Auswahl“, daraus machst du gleich einen Beitrag.",
                Modifier.weight(1f),
            ) {
                if (kept > 0) ActionButton("Deine Auswahl ansehen", Modifier.fillMaxWidth(), strong = true, onClick = onChosen)
                if (canUndo) QuietButton("Das letzte zurückholen", Modifier.padding(top = 6.dp), onClick = onUndo)
            }
            return@Column
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            // Das nächste liegt schon darunter
            rest.getOrNull(1)?.let { key(it.uri) { Find(it, view, Modifier.fillMaxSize().graphicsLayer { scaleX = 0.95f; scaleY = 0.95f; alpha = 0.5f }, origin = false, scale = ContentScale.Fit) } }
            key(now.uri) { Swipe({ onDecide(now, false) }, { onDecide(now, true) }) { Find(now, view, Modifier.fillMaxSize(), scale = ContentScale.Fit) } }
        }
        Text(
            listOfNotNull(now.title.ifEmpty { null }, dayText(now.time), "noch ${rest.size}").joinToString("  ·  "),
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = Label, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
            val m = Modifier.weight(1f)
            Choice(Icons.Rounded.Close, "Weg", Red, m) { onDecide(now, false) }
            Choice(Icons.AutoMirrored.Rounded.Undo, "Zurück", Paper, m, canUndo, onUndo)
            Choice(Icons.Rounded.Check, "Behalten", Green, m) { onDecide(now, true) }
        }
    }
