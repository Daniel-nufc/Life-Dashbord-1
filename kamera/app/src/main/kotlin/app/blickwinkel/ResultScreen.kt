package app.blickwinkel

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.Look

/** Alles, was man am fertigen Foto einstellen kann. */
data class Edit(
    val look: Look = Look.AUTO,
    val amount: Float = 1f,
    val straight: Boolean = true,
    val border: Border = Border.NONE,
)

/** Fertiges Foto: Look, Stärke und Rahmen wählen, speichern oder teilen. Das Original liegt schon in der Galerie. */
@Composable
fun ResultScreen(
    photo: Bitmap?,
    original: Bitmap?,
    previews: Map<Look, Bitmap>,
    edit: Edit,
    canStraighten: Boolean,
    busy: Boolean,
    onEdit: (Edit) -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    var compare by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(16.dp).pointerInput(Unit) {
                detectTapGestures(onPress = {
                    compare = true
                    tryAwaitRelease()
                    compare = false
                })
            },
            contentAlignment = Alignment.Center,
        ) {
            val image = if (compare) original ?: photo else photo
            if (image != null) Image(image.asImageBitmap(), "Dein Foto", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            else CircularProgressIndicator(color = Yellow)
            Text(
                if (compare) "Vorher" else "Halten für Vorher", Modifier.align(Alignment.TopCenter).padding(8.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            )
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
            Look.entries.forEach { l ->
                val on = l == edit.look
                Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Look wählen") { onEdit(edit.copy(look = l)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    val shape = RoundedCornerShape(12.dp)
                    Box(Modifier.size(66.dp, 86.dp).clip(shape).background(Color(0xFF1E1E22)).border(2.5.dp, if (on) Yellow else Color.Transparent, shape)) {
                        previews[l]?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(if (on) 4.dp else 0.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop) }
                    }
                    Text(l.title, Modifier.padding(vertical = 6.dp), color = if (on) Yellow else Color.White.copy(alpha = 0.75f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text("Stärke", color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
            Slider(
                edit.amount, { onEdit(edit.copy(amount = it)) }, Modifier.weight(1f).semantics { contentDescription = "Stärke" }, enabled = edit.look != Look.ORIGINAL,
                colors = SliderDefaults.colors(thumbColor = Yellow, activeTrackColor = Yellow, inactiveTrackColor = Color(0xFF3A3A40)),
            )
            if (canStraighten) Box(
                Modifier.height(40.dp).clip(CircleShape).background(if (edit.straight) Yellow else Color(0xFF1E1E22)).clickable(onClickLabel = "Geradestellen an oder aus") { onEdit(edit.copy(straight = !edit.straight)) }.padding(horizontal = 14.dp),
                Alignment.Center,
            ) { Text("Gerade", color = if (edit.straight) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
        }
        Row(Modifier.padding(vertical = 8.dp).background(Color(0xFF1E1E22), CircleShape).padding(4.dp)) {
            Border.entries.forEach { b ->
                val on = b == edit.border
                Box(Modifier.height(44.dp).clip(CircleShape).background(if (on) Color(0xFF3A3A40) else Color.Transparent).clickable { onEdit(edit.copy(border = b)) }.padding(horizontal = 14.dp), Alignment.Center) {
                    Text(b.title, color = if (on) Color.White else Color.White.copy(alpha = 0.7f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(10.dp)) {
            val dark = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E1E22), contentColor = Color.White)
            val m = Modifier.weight(1f).height(52.dp)
            val tight = PaddingValues(horizontal = 8.dp)
            Button(onBack, m, colors = dark, contentPadding = tight) { Text("Kamera") }
            Button(onSave, m, enabled = !busy && photo != null, colors = dark, contentPadding = tight) { Text("Speichern", maxLines = 1) }
            Button(onShare, m, enabled = !busy && photo != null, colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Color.Black), contentPadding = tight) { Text("Teilen", fontWeight = FontWeight.SemiBold) }
        }
    }
}
