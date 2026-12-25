package app.blickwinkel

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.Collage
import app.blickwinkel.composer.Feed
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** „Heute“, „Gestern“, „12. Oktober“ und bei älteren Fotos mit Jahr. */
internal fun dayText(time: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    return when (day) {
        today -> "Heute"
        today.minusDays(1) -> "Gestern"
        else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "d. MMMM" else "d. MMMM yyyy", Locale.GERMANY))
    }
}

/** Großer Knopf mit gezeichnetem Zeichen, Name und einem Satz, was dahinter liegt. */
@Composable
private fun RowScope.Way(title: String, text: String, mark: DrawScope.() -> Unit, onClick: () -> Unit) = Column(
    Modifier.weight(1f).fillMaxHeight().clip(Corner).background(Panel).clickable(role = Role.Button, onClick = onClick).padding(10.dp),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(34.dp), mark)
        Text(title, style = Label, fontSize = 16.sp)
    }
    Text(text, Modifier.padding(top = 4.dp), style = Small, color = Soft)
}

/** Drei mal drei Felder, eins davon gelb. */
private fun DrawScope.gridMark() {
    val gap = size.width * 0.08f
    val w = (size.width - 2 * gap) / 3
    for (i in 0 until 9) drawRect(if (i == 4) Yellow else Soft, Offset((i % 3) * (w + gap), (i / 3) * (w + gap)), Size(w, w))
}

private const val LONG_TEXT = "Weiches Wasser, Lichtspuren, Plätze ohne Leute"

/** Lichtspuren: drei Bögen, der unterste gelb. */
private fun DrawScope.trailMark() {
    for (i in 0..2) drawPath(
        Path().apply {
            moveTo(0f, size.height * (0.3f + 0.25f * i))
            cubicTo(size.width * 0.4f, size.height * (0.1f + 0.25f * i), size.width * 0.6f, size.height * (0.55f + 0.2f * i), size.width, size.height * (0.25f + 0.25f * i))
        },
        if (i == 2) Yellow else Soft, style = Stroke(size.width * 0.09f, cap = StrokeCap.Round),
    )
}

/** Kontaktbogen: alle Fotos mit ihrer Bearbeitung, dicht nebeneinander und nach Tagen geordnet. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    shots: List<Shot>?,
    thumb: suspend (Shot) -> Bitmap?,
    onOpen: (Shot) -> Unit,
    onDelete: (Shot) -> Unit,
    onImport: () -> Unit,
    onCollage: (List<Shot>) -> Unit,
    onFeed: (List<Shot>) -> Unit,
    onTreasures: () -> Unit,
    onLong: () -> Unit,
    go: (Place) -> Unit,
) {
    // Auswahl für Collage oder Feed, in der Reihenfolge des Antippens; null = normal öffnen
    var picked by remember { mutableStateOf<List<Shot>?>(null) }
    var feed by remember { mutableStateOf(false) }
    val most = if (feed) Feed.MOST else Collage.MOST
    BackHandler(picked != null) { picked = null }
    var asked by remember { mutableStateOf<Shot?>(null) }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        PageHead(if (picked == null) "Fotos" else "2 bis $most Fotos") {
            if (picked != null) QuietButton("Abbrechen") { picked = null }
            else {
                if ((shots?.size ?: 0) > 1) WordButton(Icons.Rounded.AutoAwesomeMosaic, "Collage") { feed = false; picked = emptyList() }
                WordButton(Icons.Rounded.AddPhotoAlternate, "Galerie", onClick = onImport)
            }
        }
        if (picked == null) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
            // Der Weg zu den Schätzen: das Zeichen der App, denn genau das passiert dort
            Way("Schätze suchen", "Starke Ausschnitte in alten Fotos", { searchMark(1f) }, onTreasures)
            if ((shots?.size ?: 0) > 1) Way("Feed planen", "Neun Fotos, ein Look, wie im Profil", { gridMark() }) { feed = true; picked = emptyList() }
            else Way("Langzeit", LONG_TEXT, { trailMark() }, onLong)
        }
        if (picked == null && (shots?.size ?: 0) > 1) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 6.dp).height(IntrinsicSize.Min)) { Way("Langzeit", LONG_TEXT, { trailMark() }, onLong) }
        val days = remember(shots) { shots.orEmpty().groupBy { dayText(it.time) } }
        if (shots != null && shots.isEmpty()) Notice(
            "Noch ist hier nichts", "Mach dein erstes Foto, oder hol eins aus der Galerie und bearbeite es hier. Das Original bleibt dabei, wie es ist.", Modifier.weight(1f),
        ) {
            ActionButton("Zur Kamera", Modifier.fillMaxWidth(), strong = true) { go(Place.CAMERA) }
            ActionButton("Aus der Galerie holen", Modifier.fillMaxWidth().padding(top = 8.dp), onClick = onImport)
        }
        else LazyVerticalGrid(
            GridCells.Adaptive(108.dp), Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            days.forEach { (day, all) ->
                item(day, { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(day, Modifier.weight(1f), style = Label, fontSize = Heading.fontSize * 0.85f)
                        Text(if (all.size == 1) "1 Foto" else "${all.size} Fotos", style = Small)
                    }
                }
                items(all, { it.uri.toString() }) { s ->
                    val image by produceState<Bitmap?>(null, s) { value = thumb(s) }
                    val at = picked?.indexOf(s) ?: -1
                    Box(
                        Modifier.aspectRatio(3f / 4).background(Panel).combinedClickable(
                            onClickLabel = if (picked == null) "Öffnen" else "Auswählen", onLongClickLabel = if (picked == null) "Löschen" else null,
                            onLongClick = if (picked == null) ({ asked = s }) else null,
                        ) { picked?.let { p -> picked = if (s in p) p - s else if (p.size < most) p + s else p } ?: onOpen(s) }.marked(at >= 0),
                        Alignment.Center,
                    ) {
                        image?.let { Image(it.asImageBitmap(), "Foto", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        if (at >= 0) Text("${at + 1}", Modifier.align(Alignment.TopStart).padding(10.dp).background(Yellow, FrameCorner).padding(horizontal = 8.dp, vertical = 1.dp), style = Label, color = Ink)
                    }
                }
            }
        }
        val p = picked
        if (p == null) NavBar(Place.PHOTOS, go)
        else ActionButton(if (feed) "Feed ansehen" else "Collage machen", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), strong = true, enabled = p.size >= 2) {
            picked = null
            if (feed) onFeed(p) else onCollage(p)
        }
    }
    asked?.let { s -> DeleteDialog(s.imported, { asked = null }) { onDelete(s) } }
}

@Composable
internal fun DeleteDialog(imported: Boolean, onClose: () -> Unit, onDelete: () -> Unit) = AlertDialog(
    onClose,
    confirmButton = {
        QuietButton(if (imported) "Entfernen" else "Löschen", color = Red) {
            onClose()
            onDelete()
        }
    },
    dismissButton = { QuietButton("Behalten", onClick = onClose) },
    title = { Text(if (imported) "Foto entfernen?" else "Foto löschen?") },
    text = { Text(if (imported) "Es bleibt in deiner Galerie, nur die Bearbeitung hier ist weg." else "Das Original und eine RAW-Datei dazu werden auch aus deiner Galerie gelöscht. Schon gespeicherte Bearbeitungen bleiben.") },
    containerColor = Panel, shape = Corner,
)
