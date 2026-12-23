package app.blickwinkel

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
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

/** Kontaktbogen: alle Fotos mit ihrer Bearbeitung, dicht nebeneinander und nach Tagen geordnet. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    shots: List<Shot>?,
    thumb: suspend (Shot) -> Bitmap?,
    onOpen: (Shot) -> Unit,
    onDelete: (Shot) -> Unit,
    onImport: () -> Unit,
    go: (Place) -> Unit,
) {
    var asked by remember { mutableStateOf<Shot?>(null) }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        PageHead("Fotos") { WordButton(Icons.Rounded.AddPhotoAlternate, "Aus der Galerie", onClick = onImport) }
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
                    Box(
                        Modifier.aspectRatio(3f / 4).background(Panel).combinedClickable(onClickLabel = "Öffnen", onLongClickLabel = "Löschen", onLongClick = { asked = s }) { onOpen(s) },
                        Alignment.Center,
                    ) { image?.let { Image(it.asImageBitmap(), "Foto", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                }
            }
        }
        NavBar(Place.PHOTOS, go)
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
