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
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Grid3x3
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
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
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Grid
import app.blickwinkel.composer.GuideView
import app.blickwinkel.composer.Hint
import app.blickwinkel.composer.Line
import app.blickwinkel.composer.Motif
import app.blickwinkel.composer.Phase
import app.blickwinkel.composer.Tip
import app.blickwinkel.composer.Tour
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlinx.coroutines.delay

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
    val format: Format = Format.CLASSIC,
    val front: Boolean = false,
    val pro: Pro = Pro(),
    val limits: ProLimits = ProLimits(),
    val tip: Tip? = null,
    /** Genauer Name des Motivs, z. B. „Adventskranz“. */
    val name: String? = null,
    val tour: TourView? = null,
    /** Horizont und Linien, die ins Bild führen, bezogen auf den Rahmen. */
    val lines: List<Line> = emptyList(),
    /** Wo das Motiv im Rahmen sitzt; danach dreht sich die Goldene Spirale. */
    val heart: Pair<Float, Float>? = null,
    val grid: Grid = Grid.GOLDEN,
)

/** Laufender Rundumblick: wie viele Richtungen schon angeschaut und was dort zu finden war, das Schönste zuerst. */
data class TourView(val seen: Int, val names: List<String>)

/** Selbst eingestellte Aufnahmewerte; null = die App entscheidet. */
data class Pro(val ev: Float? = null, val iso: Int? = null, val time: Long? = null, val raw: Boolean = false) {
    val manual get() = iso != null || time != null
}

/** Was die Kamera kann; null = lässt sich nicht einstellen. Zeiten in Nanosekunden. */
data class ProLimits(val iso: ClosedFloatingPointRange<Float>? = null, val time: ClosedFloatingPointRange<Float>? = null, val raw: Boolean = false)

class CameraActions(
    val shoot: () -> Unit = {},
    val toggleAi: () -> Unit = {},
    val next: () -> Unit = {},
    val zoom: (Float) -> Unit = {},
    val flash: () -> Unit = {},
    val focus: (Float, Float) -> Unit = { _, _ -> },
    val ownFrame: (Frame) -> Unit = {},
    val openLibrary: () -> Unit = {},
    /** Rahmen von Hand verschieben (halbe Bildbreiten/-höhen) und vergrößern. */
    val adjust: (Float, Float, Float) -> Unit = { _, _, _ -> },
    val format: (Format) -> Unit = {},
    val flipCamera: () -> Unit = {},
    val pro: (Pro) -> Unit = {},
    val tour: () -> Unit = {},
    val grid: () -> Unit = {},
)

private enum class Sheet { NONE, POSES, PRO }

fun hintText(hint: Hint, tour: Boolean = false) = when (hint) {
    Hint.POINT -> "Tippe auf den Stern oder zieh selbst einen Rahmen"
    Hint.HOLD_STILL -> if (tour) "Kurz still halten" else "Motiv anpeilen und kurz still halten"
    Hint.SEARCHING -> "Ich suche deinen Ausschnitt …"
    Hint.LEFT -> "Handy nach links"
    Hint.RIGHT -> "Handy nach rechts"
    Hint.UP -> "Handy nach oben"
    Hint.DOWN -> "Handy nach unten"
    Hint.ZOOMING -> "Sitzt. Ich zoome ran …"
    Hint.STRAIGHTEN -> "Fast. Dreh das Handy noch gerade"
    Hint.LOOK_AROUND -> if (tour) "Gemerkt. Dreh dich langsam weiter" else "Hier geht mehr. Dreh dich langsam weiter"
    Hint.TAKEN -> "Das hast du schon. Dreh dich weiter"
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
    Motif.DECOR -> "Schönes Detail"
    null -> "Dein Ausschnitt"
}

@Composable
fun CameraScreen(ui: CameraUi, actions: CameraActions, preview: @Composable () -> Unit) {
    var gridName by remember { mutableStateOf(false) }
    LaunchedEffect(gridName, ui.grid) {
        if (gridName) delay(1400)
        gridName = false
    }
    var sheet by remember { mutableStateOf(Sheet.NONE) }
    var pose by remember { mutableStateOf<Pose?>(null) }
    var mirrored by remember { mutableStateOf(false) }
    fun toggle(s: Sheet) {
        sheet = if (sheet == s) Sheet.NONE else s
    }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (ui.front) Spacer(Modifier.size(48.dp))
            else RoundButton(if (ui.flash) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff, "Blitz", ui.flash, actions.flash)
            Text("Blickwinkel", Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            RoundButton(Icons.Rounded.Grid3x3, "Hilfslinien", ui.grid != Grid.OFF, {
                gridName = true
                actions.grid()
            })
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
                    Overlay(ui, pose, mirrored, actions)
                    if (gridName) Text(
                        ui.grid.title, Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 18.dp, vertical = 10.dp),
                        color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    )
                    // Bei einer Pose steht dort schon ihr eigener Rat
                    if (pose == null && ui.tip != null && ui.view.phase in setOf(Phase.GUIDING, Phase.ZOOMING, Phase.READY)) Text(
                        ui.tip.text,
                        Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = if (sheet == Sheet.NONE) 72.dp else 190.dp)
                            .background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 14.dp, vertical = 8.dp),
                        color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    ui.tour?.let { TourCard(it, Modifier.align(Alignment.TopCenter)) }
                    val bottom = Modifier.align(Alignment.BottomCenter)
                    when (sheet) {
                        Sheet.NONE -> ZoomBar(ui, actions.zoom, bottom.padding(bottom = 14.dp))
                        Sheet.POSES -> PoseSheet(pose, mirrored, { pose = it }, { mirrored = !mirrored }, bottom)
                        Sheet.PRO -> ProSheet(ui, actions.pro, bottom)
                    }
                }
            }
        }
        Row(Modifier.padding(top = 10.dp).background(Color(0xFF17171A), CircleShape).padding(horizontal = 4.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
            Tool(ui.format.title, "Format", ui.format != Format.CLASSIC) { actions.format(Format.entries[(ui.format.ordinal + 1) % Format.entries.size]) }
            Tool("Posen", "Posen", sheet == Sheet.POSES || pose != null) { toggle(Sheet.POSES) }
            Tool("Profi", "Profi", sheet == Sheet.PRO || ui.pro != Pro()) { toggle(Sheet.PRO) }
            Tool("Selfie", "Selfie-Kamera", ui.front, actions.flipCamera)
            Tool(if (ui.tour == null) "Rundum" else "Fertig", "Rundumblick", ui.tour != null, actions.tour)
        }
        val done = ui.view.hint == Hint.READY
        AnimatedContent(
            if (ui.capturing) null else ui.view.hint, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "hint",
        ) { hint ->
            Text(
                hint?.let { hintText(it, ui.tour != null) } ?: "Foto ist im Kasten …", Modifier.fillMaxWidth().padding(vertical = 10.dp),
                color = if (hint == null || hint == Hint.READY) Green else if (hint == Hint.POINT) Color.White.copy(alpha = 0.7f) else Yellow,
                fontSize = 17.sp, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp).padding(bottom = 18.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF1E1E22)).clickable(onClickLabel = "Deine Fotos öffnen", onClick = actions.openLibrary).semantics { contentDescription = "Deine Fotos" }, Alignment.Center) {
                ui.thumbnail?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    ?: Icon(Icons.Rounded.PhotoLibrary, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(24.dp))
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
internal fun RoundButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit, size: Int = 48) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(if (size > 48) Color(0xFF1E1E22) else Color.Transparent).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (active) Yellow else Color.White, modifier = Modifier.size(24.dp)) }
}

/** Was der Rundumblick bisher gefunden hat. */
@Composable
private fun TourCard(tour: TourView, modifier: Modifier) = Column(
    modifier.padding(12.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text("Rundumblick ${tour.seen} von ${Tour.STOPS}", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
    Text(
        tour.names.take(3).joinToString(" · ").ifEmpty { "Ich merke mir alles Schöne" },
        color = Yellow, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

@Composable
private fun Tool(text: String, label: String, on: Boolean, onClick: () -> Unit) = Box(
    Modifier.height(40.dp).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick).padding(horizontal = 11.dp).semantics { contentDescription = label },
    Alignment.Center,
) { Text(text, color = if (on) Yellow else Color.White.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }

@Composable
private fun SheetBox(modifier: Modifier, content: @Composable () -> Unit) =
    Column(modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.62f)).pointerInput(Unit) { detectTapGestures { } }.padding(vertical = 8.dp)) { content() }

@Composable
private fun SheetChip(text: String, on: Boolean, onClick: () -> Unit) = Box(
    Modifier.height(36.dp).clip(CircleShape).background(if (on) Yellow else Color.White.copy(alpha = 0.12f)).clickable(onClick = onClick).padding(horizontal = 12.dp),
    Alignment.Center,
) { Text(text, color = if (on) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1) }

@Composable
private fun PoseSheet(pose: Pose?, mirrored: Boolean, onPose: (Pose?) -> Unit, onMirror: () -> Unit, modifier: Modifier) {
    var group by remember { mutableStateOf(pose?.group ?: PoseGroup.STAND) }
    SheetBox(modifier) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp)) {
            if (pose != null) {
                SheetChip("Ohne", false) { onPose(null) }
                SheetChip("Spiegeln", mirrored, onMirror)
            }
            PoseGroup.entries.forEach { g -> SheetChip(g.title, g == group) { group = g } }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp).padding(top = 8.dp), Arrangement.spacedBy(6.dp)) {
            POSES.filter { it.group == group }.forEach { p ->
                val on = p === pose
                Column(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = if (on) 0.18f else 0.06f)).clickable(onClickLabel = "Pose wählen") { onPose(if (on) null else p) }.padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PoseIcon(p, mirrored, if (on) Yellow else Color.White, Modifier.size(58.dp, 66.dp))
                    Text(p.title, color = if (on) Yellow else Color.White, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

private enum class ProKnob(val title: String) { EV("Helligkeit"), ISO("ISO"), TIME("Zeit") }

internal fun timeText(nanos: Long): String {
    val s = nanos / 1e9
    return if (s >= 0.4) "%.1f s".format(java.util.Locale.GERMANY, s) else "1/${Math.round(1 / s)}"
}

@Composable
private fun ProSheet(ui: CameraUi, onPro: (Pro) -> Unit, modifier: Modifier) {
    var knob by remember { mutableStateOf(ProKnob.EV) }
    val p = ui.pro
    SheetBox(modifier) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp)) {
            SheetChip("Helligkeit " + (p.ev?.let { "%+.1f".format(java.util.Locale.GERMANY, it) } ?: "Auto"), knob == ProKnob.EV) { knob = ProKnob.EV }
            if (ui.limits.iso != null) SheetChip("ISO " + (p.iso ?: "Auto"), knob == ProKnob.ISO) { knob = ProKnob.ISO }
            if (ui.limits.time != null) SheetChip("Zeit " + (p.time?.let(::timeText) ?: "Auto"), knob == ProKnob.TIME) { knob = ProKnob.TIME }
            if (ui.limits.raw) SheetChip("RAW", p.raw) { onPro(p.copy(raw = !p.raw)) }
        }
        // ISO und Zeit verdoppeln sich von Stufe zu Stufe, darum läuft der Regler logarithmisch
        fun log(r: ClosedFloatingPointRange<Float>) = ln(r.start)..ln(r.endInclusive)
        val range = when (knob) {
            ProKnob.EV -> -2f..2f
            ProKnob.ISO -> log(ui.limits.iso ?: 50f..3200f)
            ProKnob.TIME -> log(ui.limits.time ?: 1e5f..1e8f)
        }
        val value = when (knob) {
            ProKnob.EV -> p.ev
            ProKnob.ISO -> p.iso?.let { ln(it.toFloat()) }
            ProKnob.TIME -> p.time?.let { ln(it.toFloat()) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Slider(
                value ?: ((range.start + range.endInclusive) / 2),
                {
                    onPro(
                        when (knob) {
                            // Helligkeit gibt es nur, solange die Kamera selbst belichtet
                            ProKnob.EV -> p.copy(ev = Math.round(it * 10) / 10f, iso = null, time = null)
                            ProKnob.ISO -> p.copy(iso = Math.round(exp(it)), ev = null)
                            ProKnob.TIME -> p.copy(time = exp(it).toLong(), ev = null)
                        },
                    )
                },
                Modifier.weight(1f).semantics { contentDescription = knob.title }, valueRange = range,
                colors = SliderDefaults.colors(thumbColor = Yellow, activeTrackColor = Color(0xFF77777C), inactiveTrackColor = Color(0xFF77777C)),
            )
            SheetChip("Auto", value == null) { onPro(when (knob) { ProKnob.EV -> p.copy(ev = null); ProKnob.ISO -> p.copy(iso = null); ProKnob.TIME -> p.copy(time = null) }) }
        }
    }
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
private fun Overlay(ui: CameraUi, pose: Pose?, mirrored: Boolean, actions: CameraActions) {
    val measurer = rememberTextMeasurer()
    val loop = rememberInfiniteTransition(label = "loop")
    val dash by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing)), label = "dash")
    val sweep by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "sweep")
    var own by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    // Sitzt der Ausschnitt, wachsen die gefundenen Linien nacheinander ins Bild
    val shown = ui.view.phase == Phase.READY && ui.lines.isNotEmpty()
    val grow by animateFloatAsState(if (shown) 1f else 0f, if (shown) tween(1500) else tween(150), label = "linien")
    val act by rememberUpdatedState(actions)
    val view by rememberUpdatedState(ui)

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val start = down.position
                var end = start
                val v = view.view
                // Auf den Rahmen gefasst: verschieben. Sonst zieht der Finger einen neuen auf.
                val grabbed = v.phase == Phase.GUIDING && v.size < 0.95f &&
                    abs(start.x / size.width * 2 - 1 - v.x) < v.size && abs(start.y / size.height * 2 - 1 - v.y) < v.size
                var moving = false
                var pinched = false
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.changes.count { it.pressed } >= 2) {
                        pinched = true
                        own = null
                        val z = event.calculateZoom()
                        // Mit Rahmen: seine Größe ändern. Ohne: ganz normal zoomen.
                        if (z != 1f) if (view.view.phase == Phase.GUIDING) act.adjust(0f, 0f, z) else act.zoom((view.view.zoom * z).coerceIn(view.zoomRange))
                        event.changes.forEach { it.consume() }
                        continue
                    }
                    val e = event.changes.firstOrNull { it.id == down.id } ?: break
                    val step = e.positionChange()
                    if (step != Offset.Zero) end = e.position
                    if ((end - start).getDistance() > viewConfiguration.touchSlop) moving = true
                    if (moving && !pinched) {
                        if (grabbed) act.adjust(step.x * 2 / size.width, step.y * 2 / size.height, 1f) else own = start to end
                        e.consume()
                    }
                    if (!e.pressed) break
                }
                val drawn = own?.let { (a, b) -> drawnFrame(a, b, size.width.toFloat(), size.height.toFloat()) }
                own = null
                if (drawn != null) act.ownFrame(drawn) else if (!moving && !pinched) act.focus(start.x / size.width, start.y / size.height)
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width * ui.format.keepWidth
            val h = size.height * ui.format.keepHeight
            val inside = Rect(Offset((size.width - w) / 2, (size.height - h) / 2), Size(w, h))
            outside(inside)
            // Beim Suchen und Führen dezent, damit der gelbe Rahmen auffällt
            grid(inside, ui.grid, ui.heart, if (ui.view.phase == Phase.READY) 0.5f else 0.3f)
            if (grow > 0f && ui.grid != Grid.OFF) leading(ui, grow, dash)
            pose?.let { p ->
                val box = if (p.group == PoseGroup.CLOSE) Rect(inside.left, inside.top + h * 0.12f, inside.right, inside.bottom)
                else Rect(inside.left + w * 0.05f, inside.top + h * 0.14f, inside.right - w * 0.05f, inside.bottom - h * 0.06f)
                pose(p, mirrored, box, Color.White.copy(alpha = 0.9f))
            }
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
        if (pose != null && ui.view.phase != Phase.GUIDING) Text(
            pose.tip, Modifier.align(Alignment.TopCenter).padding(10.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 14.dp, vertical = 7.dp),
            color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        )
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

/** Was beim gewählten Format nicht aufs Foto kommt, ist abgedunkelt. */
private fun DrawScope.outside(r: Rect) {
    val c = Color.Black.copy(alpha = 0.6f)
    if (r.top > 0.5f) {
        drawRect(c, Offset.Zero, Size(size.width, r.top))
        drawRect(c, Offset(0f, r.bottom), Size(size.width, size.height - r.bottom))
    }
    if (r.left > 0.5f) {
        drawRect(c, Offset.Zero, Size(r.left, size.height))
        drawRect(c, Offset(r.right, 0f), Size(size.width - r.right, size.height))
    }
}

private fun DrawScope.grid(r: Rect, grid: Grid, heart: Pair<Float, Float>?, alpha: Float) {
    // Dunkler Saum, damit die Linien auch vor hellem Himmel zu sehen sind
    for (l in grid.lines(r.width / r.height, heart)) {
        val path = Path().apply {
            l.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(r.left + x * r.width, r.top + y * r.height) else lineTo(r.left + x * r.width, r.top + y * r.height) }
        }
        drawPath(path, Color.Black.copy(alpha = alpha * 0.35f), style = Stroke(2.5.dp.toPx()))
        drawPath(path, Color.White.copy(alpha = alpha), style = Stroke(1.dp.toPx()))
    }
}

/** Gestrichelte Linien, die das Auge ins Bild führen, mit Pfeil nach innen; der Horizont ohne Pfeil. Sie wandern mit dem Bild mit. */
private fun DrawScope.leading(ui: CameraUi, grow: Float, dash: Float) {
    val v = ui.view
    fun at(x: Float, y: Float) = Offset(center.x * (1 + v.x) + (x - 0.5f) * size.width * v.size, center.y * (1 + v.y) + (y - 0.5f) * size.height * v.size)
    val seg = 7.dp.toPx()
    ui.lines.forEachIndexed { i, l ->
        val part = (grow * ui.lines.size - i).coerceIn(0f, 1f)
        if (part == 0f) return@forEachIndexed
        val a = at(l.x1, l.y1)
        val b = a + (at(l.x2, l.y2) - a) * part
        val effect = PathEffect.dashPathEffect(floatArrayOf(seg, seg), if (l.level) 0f else -dash * 2 * seg)
        drawLine(Color.Black.copy(alpha = 0.35f), a, b, 4.5.dp.toPx(), StrokeCap.Round, effect)
        drawLine(Color.White, a, b, 2.5.dp.toPx(), StrokeCap.Round, effect)
        if (!l.level && (b - a).getDistance() > 1f) {
            val back = (a - b) / (b - a).getDistance() * 13.dp.toPx()
            for (side in floatArrayOf(-0.5f, 0.5f)) {
                val tip = b + Offset(back.x - side * 1.2f * back.y, back.y + side * 1.2f * back.x)
                drawLine(Color.Black.copy(alpha = 0.35f), b, tip, 4.5.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White, b, tip, 2.5.dp.toPx(), StrokeCap.Round)
            }
        }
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
    val label = ui.name ?: motifText(ui.motif)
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
