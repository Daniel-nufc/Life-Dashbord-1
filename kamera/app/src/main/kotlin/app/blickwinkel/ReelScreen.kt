package app.blickwinkel

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Das Foto als kurzes Video, läuft hier schon in Schleife. [maker] = null: wird vorbereitet. [part]: wie weit das Video gerechnet ist, null = gerade nicht. */
@Composable
fun ReelScreen(maker: ReelMaker?, cropped: Boolean, part: Float?, onSave: () -> Unit, onShare: () -> Unit, onInstagram: () -> Unit, onBack: () -> Unit, start: Float = 0f) {
    BackHandler(onBack = onBack)
    var time by remember(maker) { mutableFloatStateOf(start) }
    // Beim Rechnen steht die Vorschau, dann ist das Video schneller fertig
    val playing = maker != null && part == null && start == 0f
    LaunchedEffect(maker, playing) {
        if (maker == null || !playing) return@LaunchedEffect
        val begin = withFrameNanos { it }
        while (true) withFrameNanos { time = ((it - begin) / 1e9f) % (maker.reel.seconds + 0.6f) }
    }
    // Was darunter liegt, soll keine Berührungen bekommen
    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { detectTapGestures { } }.safeDrawingPadding()) {
        PageHead("Als Video") { QuietButton("Zurück", onClick = onBack) }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
            if (maker == null) CircularProgressIndicator(color = Yellow)
            else Canvas(Modifier.aspectRatio(9 / 16f, matchHeightConstraintsFirst = true).clipToBounds().semantics { contentDescription = "Vorschau des Videos" }) {
                scale(size.width / ReelMaker.WIDTH, size.height / ReelMaker.HEIGHT, androidx.compose.ui.geometry.Offset.Zero) { drawIntoCanvas { maker.draw(it.nativeCanvas, time) } }
            }
        }
        Text(
            if (part != null) "Ich rechne das Video … ${(100 * part).roundToInt()} %" else if (cropped) "Erst das ganze Bild, dann dein Ausschnitt." else "Mit einem Ausschnitt aus „Ideen“ fährt die Kamera auch hinein.",
            Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 16.dp), style = Label, color = Soft, maxLines = 1,
        )
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
            val m = Modifier.weight(1f)
            val ready = maker != null && part == null
            ActionButton("Speichern", m, enabled = ready, onClick = onSave)
            ActionButton("Teilen", m, enabled = ready, onClick = onShare)
            ActionButton("Instagram", m, strong = true, enabled = ready, onClick = onInstagram)
        }
    }
}
