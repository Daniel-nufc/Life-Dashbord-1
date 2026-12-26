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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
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

/** Was im Video passiert. */
enum class Motion(val title: String) { FRAME("Ausschnitt finden"), DEPTH("3D-Bewegung") }

/** Das Foto als kurzes Video, läuft hier schon in Schleife. [film] = null: wird vorbereitet. [part]: wie weit das Video gerechnet ist, null = gerade nicht. */
@Composable
fun ReelScreen(film: Film?, kind: Motion, hint: String, part: Float?, onKind: (Motion) -> Unit, onSave: () -> Unit, onShare: () -> Unit, onInstagram: () -> Unit, onBack: () -> Unit, start: Float = 0f) =
    // Die 3D-Bewegung geht nahtlos von vorn los, die andere braucht eine kleine Pause
    FilmScreen("Als Video", film, if (kind == Motion.FRAME) 0.6f else 0f, hint, part, onSave, onShare, onInstagram, onBack, start) {
        Motion.entries.forEach { m -> Option(m.title, m == kind) { if (part == null) onKind(m) } }
    }

/** Vorschau, die schon läuft, darunter [choices] und die Knöpfe. [pause]: so lange steht das Ende, bevor es von vorn losgeht. */
@Composable
fun FilmScreen(
    title: String, film: Film?, pause: Float, hint: String, part: Float?, onSave: () -> Unit, onShare: () -> Unit, onInstagram: () -> Unit, onBack: () -> Unit, start: Float = 0f, choices: @Composable () -> Unit,
) {
    BackHandler(onBack = onBack)
    var time by remember(film) { mutableFloatStateOf(start) }
    // Beim Rechnen steht die Vorschau, dann ist das Video schneller fertig
    val playing = film != null && part == null && start == 0f
    LaunchedEffect(film, playing) {
        if (film == null || !playing) return@LaunchedEffect
        val begin = withInfiniteAnimationFrameNanos { it }
        while (true) withInfiniteAnimationFrameNanos { time = ((it - begin) / 1e9f) % (film.seconds + pause) }
    }
    // Was darunter liegt, soll keine Berührungen bekommen
    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { detectTapGestures { } }.safeDrawingPadding()) {
        BackHead(title, onBack)
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
            if (film == null) CircularProgressIndicator(color = Yellow)
            else Canvas(Modifier.aspectRatio(film.width / film.height.toFloat(), matchHeightConstraintsFirst = true).clipToBounds().semantics { contentDescription = "Vorschau des Videos" }) {
                scale(size.width / film.width, size.height / film.height, androidx.compose.ui.geometry.Offset.Zero) { drawIntoCanvas { film.draw(it.nativeCanvas, time) } }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            choices()
        }
        Text(
            if (part != null) "Ich rechne das Video … ${(100 * part).roundToInt()} %" else hint,
            Modifier.fillMaxWidth().heightIn(min = 28.dp).padding(horizontal = 16.dp), style = Label, color = Soft,
        )
        // „Instagram“ soll auch bei großer Schrift in eine Zeile passen
        Tight(1.25f) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
                val m = Modifier.weight(1f)
                val ready = film != null && part == null
                ActionButton("Speichern", m, enabled = ready, onClick = onSave)
                ActionButton("Teilen", m, enabled = ready, onClick = onShare)
                ActionButton("Instagram", m, strong = true, enabled = ready, onClick = onInstagram)
            }
        }
    }
}
