package app.blickwinkel

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Vorbilder zum Nachstellen: antippen, und das Foto liegt über der Kamera. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosesScreen(
    all: List<Template>,
    own: List<Template>,
    photo: suspend (Template) -> Bitmap?,
    /** Ein eigenes Vorbild wird gerade freigestellt. */
    busy: Boolean,
    onPick: (Template) -> Unit,
    onImport: () -> Unit,
    onDelete: (Template) -> Unit,
    onMotion: () -> Unit,
    go: (Place) -> Unit,
    /** Gemerkte Vorbilder und die, zu denen es schon ein Foto gibt. */
    marked: Set<String> = emptySet(),
    done: Set<String> = emptySet(),
    onMark: (Template) -> Unit = {},
) {
    var group by remember { mutableStateOf<PoseGroup?>(null) }
    var asked by remember { mutableStateOf<Template?>(null) }
    val grid = rememberLazyGridState()
    // Neue Gruppe: wieder von oben, sonst bleibt die Liste an der alten Überschrift hängen
    LaunchedEffect(group) { grid.scrollToItem(0) }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        PageHead("Posen")
        OptionRow(Modifier.padding(bottom = 8.dp)) {
            Option("Alle", group == null) { group = null }
            PoseGroup.entries.forEach { g -> Option(g.title, g == group) { group = g } }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(108.dp), Modifier.weight(1f).fillMaxWidth(), grid, verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            fun head(key: String, title: String, text: String? = null) = item(key, { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)) {
                    Text(title, style = Label, fontSize = Heading.fontSize * 0.9f)
                    if (text != null) Text(text, Modifier.padding(top = 2.dp), style = Small)
                }
            }

            // Ein gemerktes Vorbild steht zweimal da, einmal davon unter [key]
            fun tiles(list: List<Template>, key: String = "") = items(list, { key + it.id }) { t ->
                val image by produceState<Bitmap?>(null, t.id) { value = photo(t) }
                Box(
                    Modifier.aspectRatio(3f / 4).background(Panel)
                        .combinedClickable(onClickLabel = "Über die Kamera legen", onLongClickLabel = if (t.own && key.isEmpty()) "Löschen" else if (t.id in marked) "Nicht mehr merken" else "Merken", onLongClick = { if (t.own && key.isEmpty()) asked = t else onMark(t) }) { onPick(t) }
                        .semantics { contentDescription = t.title; if (t.id in done) stateDescription = "Schon nachgestellt" },
                    Alignment.BottomStart,
                ) {
                    image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    if (t.id in done) Icon(Icons.Rounded.Check, null, tint = Green, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).background(Ink.copy(alpha = 0.62f), Corner).padding(3.dp).size(16.dp))
                    if (!t.own) Text(t.title, Modifier.fillMaxWidth().background(Ink.copy(alpha = 0.62f)).padding(horizontal = 7.dp, vertical = 4.dp), style = Small, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (group == null) {
                // Noch keins da: groß erklären. Sonst ein Feld vorn in der Reihe
                if (own.isEmpty() && !busy) item("neu", { GridItemSpan(maxLineSpan) }) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().background(Panel, Corner).clip(Corner).clickable(onClickLabel = "Bild aussuchen", onClick = onImport).semantics { contentDescription = "Eigenes Vorbild" }.padding(14.dp),
                        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.AddPhotoAlternate, null, tint = Yellow, modifier = Modifier.size(38.dp))
                        Column {
                            Text("Ein Bild gesehen, das du so auch willst?", style = Label)
                            Text("Bei Pinterest speichern oder Bildschirmfoto machen, dann hier reinholen. Auch mehrere auf einmal.", Modifier.padding(top = 3.dp), style = Small)
                        }
                    }
                } else {
                    head("eigene", "Deine Vorbilder", "Zum Löschen lange drücken")
                    item("neu") {
                        Box(Modifier.aspectRatio(3f / 4).background(Panel).clickable(!busy, onClickLabel = "Bild aussuchen", onClick = onImport).semantics { contentDescription = "Eigenes Vorbild" }, Alignment.Center) {
                            if (busy) CircularProgressIndicator(color = Yellow)
                            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.AddPhotoAlternate, null, tint = Yellow, modifier = Modifier.size(34.dp))
                                Text("Eigenes Bild", Modifier.padding(top = 6.dp), style = Small, color = Paper)
                            }
                        }
                    }
                }
                tiles(own)
                val kept = (own + all).filter { it.id in marked }
                if (kept.isNotEmpty()) {
                    head("gemerkt", "Gemerkt")
                    tiles(kept, "gemerkt ")
                }
            }
            PoseGroup.entries.filter { group == null || it == group }.forEach { g ->
                // Hinter den Porträts kommen die Posen für den ganzen Körper
                if (group == null && g == PoseGroup.entries.first { !it.near }) item("allein", { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp).fillMaxWidth().background(Panel, Corner).padding(14.dp)) {
                        Text("Der ganze Körper, ohne Fotograf", style = Heading)
                        Text("Stell das Handy hin. Ich sage an, was du machst, drücke ab und suche die besten Bilder raus.", Modifier.padding(top = 4.dp))
                        ActionButton("Shooting starten", Modifier.fillMaxWidth().padding(top = 12.dp), strong = true, onClick = onMotion)
                    }
                }
                // Ist nur eine Gruppe gewählt, steht ihr Name schon oben
                if (group == null) head(g.name, g.title, "Lange drücken merkt ein Vorbild".takeIf { g.ordinal == 0 && marked.isEmpty() })
                tiles(all.filter { it.group == g })
            }
        }
        NavBar(Place.POSES, go)
    }
    asked?.let { t ->
        AlertDialog(
            { asked = null }, confirmButton = { QuietButton("Löschen", color = Red) { asked = null; onDelete(t) } }, dismissButton = { QuietButton("Behalten") { asked = null } },
            title = { Text("Vorbild löschen?") }, text = { Text("Das Bild in deiner Galerie bleibt, wie es ist.") }, containerColor = Panel, shape = Corner,
        )
    }
}

/** Nach einer Sitzung: Kontaktstreifen mit allen Bildern, die besten zuerst. Was nicht gewählt ist, verschwindet. [shots] leer = wird noch sortiert. */
@Composable
fun PickScreen(shots: List<SoloShot>, busy: Boolean, onKeep: (List<SoloShot>) -> Unit, onAgain: () -> Unit, onDiscard: () -> Unit) {
    var chosen by remember(shots) { mutableStateOf(shots.filter { it.picked }.ifEmpty { shots.take(1) }.toSet()) }
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    BackHandler { leaving = onDiscard }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        PageHead("Such dir die besten aus")
        if (shots.isEmpty()) Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Yellow)
            Text("Ich lege die schärfsten nach vorn …", style = Label, color = Soft)
        }
        else {
            val pager = rememberPagerState { shots.size }
            val scope = rememberCoroutineScope()
            val now = shots[pager.currentPage.coerceIn(shots.indices)]
            fun toggle(s: SoloShot) { chosen = if (s in chosen) chosen - s else chosen + s }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), pageSpacing = 8.dp) { i ->
                Image(shots[i].image.asImageBitmap(), "Bild ${i + 1}", Modifier.fillMaxSize().padding(horizontal = 16.dp), contentScale = ContentScale.Fit)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Text(if (pager.currentPage == 0) "Mein Favorit" else "Bild ${pager.currentPage + 1} von ${shots.size}", Modifier.weight(1f), style = Label, color = if (pager.currentPage == 0) Yellow else Soft)
                Option(if (now in chosen) "Dabei" else "Dieses auch nehmen", now in chosen) { toggle(now) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(6.dp)) {
                shots.forEachIndexed { i, s ->
                    Box(Modifier.height(88.dp).aspectRatio(3f / 4).clip(FrameCorner).marked(s in chosen).clickable(onClickLabel = "Groß ansehen") { scope.launch { pager.animateScrollToPage(i) } }.padding(4.dp).background(if (i == pager.currentPage) Paper else Panel).padding(if (i == pager.currentPage) 2.dp else 0.dp)) {
                        Image(s.image.asImageBitmap(), "Kleines Bild ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
                ActionButton("Noch mal", Modifier.weight(1f)) { leaving = onAgain }
                val n = chosen.size
                ActionButton(if (busy) "Moment …" else if (n == 0) "Keins gewählt" else if (n == 1) "1 behalten" else "$n behalten", Modifier.weight(1.6f), strong = true, enabled = n > 0 && !busy) { onKeep(shots.filter { it in chosen }) }
            }
            Text("Die anderen Bilder werden nicht gespeichert.", Modifier.fillMaxWidth().padding(bottom = 10.dp), style = Small, textAlign = TextAlign.Center)
        }
    }
    leaving?.let { then ->
        AlertDialog(
            { leaving = null }, confirmButton = { QuietButton("Wegwerfen", color = Red) { leaving = null; then() } }, dismissButton = { QuietButton("Zurück zur Auswahl") { leaving = null } },
            title = { Text("Alle Bilder wegwerfen?") }, text = { Text("Von diesem Shooting bleibt dann nichts übrig.") }, containerColor = Panel, shape = Corner,
        )
    }
}
