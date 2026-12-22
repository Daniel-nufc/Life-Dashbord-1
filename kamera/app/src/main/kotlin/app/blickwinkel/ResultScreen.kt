package app.blickwinkel

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.Look

/** Fertiges Foto: Look und Rahmen wählen, speichern oder teilen. Das Original liegt schon in der Galerie. */
@Composable
fun ResultScreen(
    photo: Bitmap?,
    previews: Map<Look, Bitmap>,
    look: Look,
    border: Border,
    busy: Boolean,
    onLook: (Look) -> Unit,
    onBorder: (Border) -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            if (photo != null) Image(photo.asImageBitmap(), "Dein Foto", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            else CircularProgressIndicator(color = Yellow)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
            Look.entries.forEach { l ->
                val on = l == look
                Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Look wählen") { onLook(l) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    val shape = RoundedCornerShape(12.dp)
                    Box(Modifier.size(66.dp, 86.dp).clip(shape).background(Color(0xFF1E1E22)).border(2.5.dp, if (on) Yellow else Color.Transparent, shape)) {
                        previews[l]?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(if (on) 4.dp else 0.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop) }
                    }
                    Text(l.title, Modifier.padding(vertical = 6.dp), color = if (on) Yellow else Color.White.copy(alpha = 0.75f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        Row(Modifier.padding(vertical = 8.dp).background(Color(0xFF1E1E22), CircleShape).padding(4.dp)) {
            Border.entries.forEach { b ->
                val on = b == border
                Box(Modifier.height(44.dp).clip(CircleShape).background(if (on) Color(0xFF3A3A40) else Color.Transparent).clickable { onBorder(b) }.padding(horizontal = 14.dp), Alignment.Center) {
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
