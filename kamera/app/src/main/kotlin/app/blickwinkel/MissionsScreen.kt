package app.blickwinkel

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.Mission

/** Der Stand für die Zeile unter „Fotos“. */
internal fun missionText(w: MissionWeek) = when {
    w.done == 0 -> "Drei Ideen für diese Woche"
    w.complete -> "Alle drei geschafft"
    else -> "${w.done} von ${w.missions.size} geschafft"
}

/** Drei Foto-Aufgaben für diese Woche. [looking]: Die App sieht sich gerade neue Fotos an. */
@Composable
fun MissionsScreen(
    week: MissionWeek, looking: Boolean, thumb: suspend (Uri) -> Bitmap?, onToggle: (Mission) -> Unit, onOpen: (Uri) -> Unit, onCamera: () -> Unit, onBack: () -> Unit,
) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead("Aufträge", onBack)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp)) {
        Column(Modifier.padding(horizontal = 4.dp).padding(bottom = 6.dp)) {
            Text(if (week.complete) "Alle drei geschafft. Stark!" else "${week.done} von ${week.missions.size} diese Woche", style = Heading, fontSize = 24.sp, lineHeight = 29.sp)
            Text(if (week.complete) "Neue Aufträge gibt es am Montag." else "Fotografier einfach. Passt ein Foto, hake ich den Auftrag ab.", Modifier.padding(top = 4.dp))
        }
        if (week.late.isNotEmpty()) Text("Von letzter Woche noch geschafft: ${week.late.joinToString { "„${it.title}“" }}", Modifier.padding(horizontal = 4.dp).padding(bottom = 6.dp), style = Label, color = Soft)
        week.missions.forEach { m -> key(m.id) { MissionCard(m, week.ticks[m.id], thumb, { onToggle(m) }, onOpen) } }
        if (looking) Row(Modifier.padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Yellow, trackColor = Panel, strokeWidth = 2.dp)
            Text("Ich sehe mir deine neuen Fotos an", style = Label, color = Soft)
        }
        else if (week.total > week.done) Text("Insgesamt ${week.total} geschafft", Modifier.padding(horizontal = 4.dp, vertical = 6.dp), style = Label, color = Soft)
    }
    ActionButton("Zur Kamera", Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 8.dp, bottom = 10.dp), strong = !week.complete, onClick = onCamera)
}

@Composable
private fun MissionCard(m: Mission, tick: Tick?, thumb: suspend (Uri) -> Bitmap?, onToggle: () -> Unit, onOpen: (Uri) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(Corner).background(Panel).padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 4.dp), Arrangement.spacedBy(14.dp),
) {
    val photo = tick?.photo
    val image by produceState<Bitmap?>(null, photo) { value = photo?.let { thumb(it) } }
    Column(Modifier.weight(1f)) {
        Text(m.title, style = Heading)
        if (tick == null) Text(m.tip, Modifier.padding(top = 4.dp))
        else Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Icon(Icons.Rounded.Check, null, tint = Green, modifier = Modifier.size(20.dp))
            Text("Geschafft", style = Label, fontSize = 16.sp, color = Green)
        }
        // Um den eigenen Rand nach links gerückt, damit das Wort unter den anderen steht
        QuietButton(if (tick == null) "Selbst abhaken" else if (photo == null) "Rückgängig" else "Stimmt nicht", Modifier.offset(x = (-12).dp), color = if (tick == null) Yellow else Soft, onClick = onToggle)
    }
    if (photo != null) image?.let {
        Image(it.asImageBitmap(), "Dein Foto", Modifier.padding(bottom = 10.dp).size(90.dp, 120.dp).clip(FrameCorner).clickable(onClickLabel = "Öffnen", role = Role.Button) { onOpen(photo) }, contentScale = ContentScale.Crop)
    }
}
