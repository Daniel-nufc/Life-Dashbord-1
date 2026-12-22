package app.blickwinkel

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Kontaktbogen: alle Fotos mit ihrer Bearbeitung. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    shots: List<Shot>?,
    thumb: suspend (Shot) -> Bitmap?,
    onOpen: (Shot) -> Unit,
    onDelete: (Shot) -> Unit,
    onImport: () -> Unit,
    onBack: () -> Unit,
    onCleanup: () -> Unit = {},
) {
    var asked by remember { mutableStateOf<Shot?>(null) }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.Rounded.PhotoCamera, "Zur Kamera", false, onBack)
            Text("Deine Fotos", Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, textAlign = TextAlign.Center)
            RoundButton(Icons.Rounded.AddPhotoAlternate, "Foto aus der Galerie holen", false, onImport)
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF1E1E22))
                .clickable(onClickLabel = "Galerie aufräumen", onClick = onCleanup).padding(16.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.CleaningServices, null, tint = Yellow)
            Column {
                Text("Galerie aufräumen", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text("Durchwischen, Platz schaffen, alte Fotos auffrischen", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            }
        }
        if (shots != null && shots.isEmpty()) Text(
            "Noch keine Fotos. Mach eins oder hol dir oben rechts ein Bild aus der Galerie.",
            Modifier.fillMaxSize().padding(40.dp), color = Color.White.copy(alpha = 0.75f), textAlign = TextAlign.Center,
        )
        else LazyVerticalGrid(
            GridCells.Adaptive(108.dp), Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(shots.orEmpty(), key = { it.uri.toString() }) { s ->
                val image by produceState<Bitmap?>(null, s) { value = thumb(s) }
                Box(
                    Modifier.aspectRatio(3f / 4).clip(RoundedCornerShape(8.dp)).background(Color(0xFF17171A))
                        .combinedClickable(onClickLabel = "Öffnen", onLongClickLabel = "Löschen", onLongClick = { asked = s }) { onOpen(s) },
                    Alignment.Center,
                ) { image?.let { Image(it.asImageBitmap(), "Foto", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
            }
        }
    }
    asked?.let { s ->
        AlertDialog(
            { asked = null },
            confirmButton = {
                TextButton({
                    asked = null
                    onDelete(s)
                }) { Text(if (s.imported) "Entfernen" else "Löschen", color = Yellow) }
            },
            dismissButton = { TextButton({ asked = null }) { Text("Behalten", color = Color.White) } },
            title = { Text(if (s.imported) "Foto entfernen?" else "Foto löschen?") },
            text = { Text(if (s.imported) "Es bleibt in deiner Galerie, nur die Bearbeitung hier ist weg." else "Das Original und eine RAW-Datei dazu werden auch aus deiner Galerie gelöscht. Schon gespeicherte Bearbeitungen bleiben.") },
            containerColor = Color(0xFF1E1E22),
        )
    }
}
