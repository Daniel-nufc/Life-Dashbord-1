package app.blickwinkel

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Grid3x3
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.GuideView
import app.blickwinkel.composer.Hint
import app.blickwinkel.composer.Motif
import app.blickwinkel.composer.Phase
import kotlin.math.abs
import kotlin.math.max

val Yellow = Color(0xFFFFD60A)
val Green = Color(0xFF4ADE5B)
val Ink = Color(0xFF0B0B0C)

data class CameraUi(
    val view: GuideView,
    val motif: Motif? = null,
    val zoomRange: ClosedFloatingPointRange<Float> = 1f..10f,
    val auto: Boolean = true,
    val flash: Boolean = false,
    val capturing: Boolean = false,
    val hasMore: Boolean = false,
    val thumbnail: ImageBitmap? = null,
    val frozen: ImageBitmap? = null,
)

class CameraActions(
    val shoot: () -> Unit = {},
    val toggleAi: () -> Unit = {},
    val next: () -> Unit = {},
    val zoom: (Float) -> Unit = {},
    val flash: () -> Unit = {},
    val focus: (Float, Float) -> Unit = { _, _ -> },
    val ownFrame: (Frame) -> Unit = {},
    val openLast: () -> Unit = {},
)

fun hintText(hint: Hint) = when (hint) {
    Hint.POINT -> "Tippe auf den Stern oder zieh selbst einen Rahmen"
    Hint.HOLD_STILL -> "Motiv anpeilen und kurz still halten"
    Hint.SEARCHING -> "Ich suche deinen Ausschnitt …"
    Hint.LEFT -> "Handy nach links"
    Hint.RIGHT -> "Handy nach rechts"
    Hint.UP -> "Handy nach oben"
    Hint.DOWN -> "Handy nach unten"
    Hint.ZOOMING -> "Sitzt. Ich zoome ran …"
    Hint.STRAIGHTEN -> "Fast. Dreh das Handy noch gerade"
    Hint.LOOK_AROUND -> "Hier geht mehr. Dreh dich langsam weiter"
    Hint.READY -> "Perfekt. Abdrücken!"
}

fun motifText(m: Motif?) = when (m) {
    Motif.PERSON -> "Person"
    Motif.ANIMAL -> "Tier"
    Motif.SUNSET -> "Goldenes Licht"
    Motif.HORIZON -> "Weite Landschaft"
    Motif.DETAIL -> "Starkes Detail"
    Motif.STATUE -> "Statue"
    Motif.VEHICLE -> "Fahrzeug"
    Motif.BOAT -> "Boot"
    Motif.FOUNTAIN -> "Wasser"
    Motif.TOWER -> "Turm"
    Motif.BRIDGE -> "Brücke"
    Motif.BUILDING -> "Architektur"
    Motif.FLOWER -> "Blüten"
    Motif.FOOD -> "Essen"
    Motif.OBJECT -> "Blickfang"
    Motif.LIGHT -> "Lichter"
    Motif.TREE -> "Einzelner Baum"
    Motif.SUN -> "Gegenlicht"
    null -> "Dein Ausschnitt"
}

@Composable
fun CameraScreen(ui: CameraUi, actions: CameraActions, preview: @Composable () -> Unit) {
    var grid by remember { mutableStateOf(true) }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(if (ui.flash) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff, "Blitz", ui.flash, actions.flash)
            Text("Blickwinkel", Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            RoundButton(Icons.Rounded.Grid3x3, "Raster", grid, { grid = !grid })
        }
        // Vorschau genau im Fotoformat 3:4, damit Rahmen und Foto übereinstimmen
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), contentAlignment = Alignment.TopCenter) {
            val w = minOf(maxWidth, maxHeight * 3 / 4)
            Box(Modifier.size(w, w * 4 / 3).clip(RoundedCornerShape(18.dp)).background(Color(0xFF17171A))) {
                preview()
                if (ui.capturing) {
                    ui.frozen?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    ShutterFlash()
                } else {
                    Overlay(ui, grid, actions)
                    ZoomBar(ui, actions.zoom, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
                }
            }
        }
        val done = ui.view.hint == Hint.READY
        AnimatedContent(
            if (ui.capturing) null else ui.view.hint, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "hint",
        ) { hint ->
            Text(
                hint?.let(::hintText) ?: "Foto ist im Kasten …", Modifier.fillMaxWidth().padding(vertical = 12.dp),
                color = if (hint == null || hint == Hint.READY) Green else if (hint == Hint.POINT) Color.White.copy(alpha = 0.7f) else Yellow,
                fontSize = 17.sp, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp).padding(bottom = 18.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF1E1E22)).clickable(enabled = ui.thumbnail != null, onClickLabel = "Letztes Foto öffnen", onClick = actions.openLast)) {
                ui.thumbnail?.let { Image(it, "Letztes Foto", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Shutter(done, ui.capturing, actions.shoot)
            val guiding = ui.view.phase != Phase.IDLE
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoundButton(
                    if (guiding || ui.auto) Icons.Rounded.Close else Icons.Rounded.AutoAwesome,
                    if (guiding || ui.auto) "KI ausschalten" else "Ausschnitt suchen", !(guiding || ui.auto), actions.toggleAi, 56,
                )
            }
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit, size: Int = 48) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(if (size > 48) Color(0xFF1E1E22) else Color.Transparent).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (active) Yellow else Color.White, modifier = Modifier.size(24.dp)) }
}

/** Kurzes Aufblitzen im Moment des Auslösens. */
@Composable
private fun ShutterFlash() {
    val fade = remember { Animatable(0.85f) }
    LaunchedEffect(Unit) { fade.animateTo(0f, tween(260)) }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }.background(Color.White))
}

@Composable
private fun Shutter(ready: Boolean, busy: Boolean, onClick: () -> Unit) {
    val inner by animateFloatAsState(if (busy) 0.78f else 1f, label = "shutter")
    Box(
        Modifier.size(82.dp).clip(CircleShape).border(4.dp, if (ready) Green else Yellow, CircleShape)
            .clickable(enabled = !busy, onClickLabel = "Foto machen", onClick = onClick)
            .semantics { contentDescription = "Auslöser" },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size((64 * inner).dp).background(if (busy) Color.LightGray else Color.White, CircleShape)) }
}

@Composable
private fun ZoomBar(ui: CameraUi, onZoom: (Float) -> Unit, modifier: Modifier) {
    val min = ui.zoomRange.start
    val steps = remember(ui.zoomRange) {
        (listOf(min) + listOf(1f, 2f, 3f, 5f, 10f)).filter { it in ui.zoomRange }.distinctBy { (it * 10).toInt() }.sorted()
    }
    val z = ui.view.zoom
    val active = steps.lastOrNull { it <= z * 1.02f } ?: steps.first()
    fun label(v: Float) = if (abs(v - Math.round(v)) < 0.05f) "${Math.round(v)}" else "%.1f".format(java.util.Locale.GERMANY, v)
    Row(modifier.background(Color.Black.copy(alpha = 0.35f), CircleShape).padding(4.dp), Arrangement.spacedBy(2.dp)) {
        steps.forEach { s ->
            val on = s == active
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(if (on) Color.Black.copy(alpha = 0.55f) else Color.Transparent).clickable(onClickLabel = "Zoom") { onZoom(s) },
                contentAlignment = Alignment.Center,
            ) { Text(if (on) label(z) + "×" else label(s), color = if (on) Yellow else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
    }
}

@Composable
private fun Overlay(ui: CameraUi, grid: Boolean, actions: CameraActions) {
    val measurer = rememberTextMeasurer()
    val loop = rememberInfiniteTransition(label = "loop")
    val dash by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing)), label = "dash")
    val sweep by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "sweep")
    var own by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    val act by rememberUpdatedState(actions)

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val start = down.position
                var end = start
                while (true) {
                    val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (e.positionChange() != Offset.Zero) end = e.position
                    val moved = (end - start).getDistance() > viewConfiguration.touchSlop
                    if (moved) {
                        own = start to end
                        e.consume()
                    }
                    if (!e.pressed) break
                }
                val drawn = own?.let { (a, b) -> drawnFrame(a, b, size.width.toFloat(), size.height.toFloat()) }
                val dragged = own != null
                own = null
                if (drawn != null) act.ownFrame(drawn) else if (!dragged) act.focus(start.x / size.width, start.y / size.height)
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (grid) grid()
            level(ui.view.rollDegrees)
            val drag = own
            if (drag != null) {
                drawnFrame(drag.first, drag.second, size.width, size.height)?.let { f ->
                    frameBox(Offset(f.left * size.width, f.top * size.height), Size(f.width * size.width, f.height * size.height), 1f, Yellow)
                    drawCircle(Yellow, 9.dp.toPx(), Offset(f.right * size.width, f.bottom * size.height))
                }
            } else {
                guide(ui, measurer, dash, sweep)
            }
        }
        if (ui.hasMore && ui.view.phase == Phase.GUIDING) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(10.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))
                    .clickable(onClick = actions.next).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Anderer Vorschlag", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.size(6.dp))
                Icon(Icons.Rounded.SkipNext, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Aus einer Wischbewegung wird ein Rahmen im Fotoformat; zu kleine Rahmen zählen nicht. */
internal fun drawnFrame(a: Offset, b: Offset, w: Float, h: Float): Frame? {
    val s = max(abs(b.x - a.x) / w, abs(b.y - a.y) / h).coerceAtMost(1f)
    if (s < 0.08f) return null
    val left = if (b.x >= a.x) a.x / w else a.x / w - s
    val top = if (b.y >= a.y) a.y / h else a.y / h - s
    return Frame(left.coerceIn(0f, 1f - s), top.coerceIn(0f, 1f - s), s, s)
}

private fun DrawScope.grid() {
    val c = Color.White.copy(alpha = 0.28f)
    for (i in 1..2) {
        drawLine(c, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1.dp.toPx())
        drawLine(c, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1.dp.toPx())
    }
}

/** Wasserwaage: Linie folgt dem Horizont und wird grün, wenn das Handy gerade ist. */
private fun DrawScope.level(roll: Float) {
    if (roll.isNaN() || abs(roll) > 25f) return
    val color = if (abs(roll) < 1f) Green else Yellow
    rotate(-roll, center) {
        val half = size.width * 0.17f
        val gap = 14.dp.toPx()
        drawLine(color, center - Offset(half, 0f), center - Offset(gap, 0f), 1.5.dp.toPx())
        drawLine(color, center + Offset(gap, 0f), center + Offset(half, 0f), 1.5.dp.toPx())
    }
}

private fun DrawScope.frameBox(topLeft: Offset, s: Size, alpha: Float, color: Color) {
    val r = CornerRadius(12.dp.toPx())
    // Leichter Schein, damit der Rahmen auch vor hellem Himmel sichtbar ist
    drawRoundRect(color.copy(alpha = 0.16f * alpha), topLeft, s, r, Stroke(12.dp.toPx()))
    drawRoundRect(Color.Black.copy(alpha = 0.25f * alpha), topLeft, s, r, Stroke(5.dp.toPx()))
    drawRoundRect(color.copy(alpha = alpha), topLeft, s, r, Stroke(3.dp.toPx()))
}

private fun DrawScope.guide(ui: CameraUi, measurer: TextMeasurer, dash: Float, sweep: Float) {
    val v = ui.view
    val arm = 9.dp.toPx()
    val cross = if (v.phase == Phase.READY) Green else Yellow
    drawLine(cross, center - Offset(0f, arm), center + Offset(0f, arm), 2.dp.toPx(), StrokeCap.Round)
    drawLine(cross, center - Offset(arm, 0f), center + Offset(arm, 0f), 2.dp.toPx(), StrokeCap.Round)

    if (v.phase == Phase.SEARCHING) {
        val y = size.height * sweep
        val band = size.height * 0.16f
        drawRect(
            Brush.verticalGradient(listOf(Color.Transparent, Yellow.copy(alpha = 0.22f), Color.Transparent), y - band, y + band),
            Offset(0f, y - band), Size(size.width, 2 * band),
        )
        drawLine(Yellow.copy(alpha = 0.7f), Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx())
        return
    }
    if (v.phase == Phase.IDLE || v.phase == Phase.STEADY) return

    val target = Offset(center.x * (1 + v.x), center.y * (1 + v.y))
    val label = motifText(ui.motif)
    fun text(at: Offset, color: Color, centered: Boolean) {
        val t = measurer.measure(label, TextStyle(color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
        val x = if (centered) at.x - t.size.width / 2 else at.x
        val p = Offset(x.coerceIn(8f, max(8f, size.width - t.size.width - 8f)), at.y)
        val pad = 6.dp.toPx()
        drawRoundRect(Color.Black.copy(alpha = 0.4f * color.alpha), p - Offset(pad, pad / 2), Size(t.size.width + 2 * pad, t.size.height + pad), CornerRadius(pad))
        drawText(t, topLeft = p)
    }
    // Kurz bevor der Rahmen das Bild füllt, wird er zum Punkt
    val fill = ((v.size - 0.75f) / 0.2f).coerceIn(0f, 1f)
    if (fill < 1f) {
        val grow = 1f + 0.35f * (1 - v.appear)
        val s = Size(size.width * v.size * grow, size.height * v.size * grow)
        val a = v.appear * (1 - fill)
        frameBox(target - Offset(s.width / 2, s.height / 2), s, a, Yellow)
        // Unter dem Rahmen, außer dort liegt die Zoom-Leiste
        val below = target.y + s.height / 2 + 8.dp.toPx()
        val labelY = if (below > size.height - 92.dp.toPx()) target.y - s.height / 2 - 30.dp.toPx() else below
        text(Offset(target.x, labelY), Yellow.copy(alpha = a), true)
        if ((target - center).getDistance() > 16.dp.toPx()) {
            val seg = 9.dp.toPx()
            drawLine(
                Yellow.copy(alpha = a), center, center + (target - center) * v.appear, 3.dp.toPx(), StrokeCap.Round,
                PathEffect.dashPathEffect(floatArrayOf(seg, seg), -dash * 2 * seg),
            )
        }
    }
    if (fill > 0f) {
        val c = (if (v.phase == Phase.READY) Green else Yellow).copy(alpha = fill)
        drawCircle(Color.Black.copy(alpha = 0.35f * fill), 9.dp.toPx(), target)
        drawCircle(c, 6.dp.toPx(), target)
        if (v.phase != Phase.READY) drawLine(c, center, target, 2.dp.toPx(), StrokeCap.Round)
        text(target + Offset(16.dp.toPx(), -9.dp.toPx()), c, false)
        if (v.phase == Phase.READY) drawRoundRect(c, Offset.Zero, size, CornerRadius(18.dp.toPx()), Stroke(5.dp.toPx()))
    }
}
