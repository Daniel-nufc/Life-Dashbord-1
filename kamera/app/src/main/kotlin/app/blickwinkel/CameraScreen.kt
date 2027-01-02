package app.blickwinkel

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Exposure
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Grid3x3
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PanoramaHorizontal
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.Coach
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Grid
import app.blickwinkel.composer.GuideView
import app.blickwinkel.composer.Hint
import app.blickwinkel.composer.LightGuard
import app.blickwinkel.composer.Line
import app.blickwinkel.composer.Motif
import app.blickwinkel.composer.Phase
import app.blickwinkel.composer.Tip
import app.blickwinkel.composer.Tour
import app.blickwinkel.composer.Wish
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

data class CameraUi(
    val view: GuideView,
    val motif: Motif? = null,
    val zoomRange: ClosedFloatingPointRange<Float> = 1f..10f,
    val auto: Boolean = true,
    val flash: Boolean = false,
    val capturing: Boolean = false,
    /** Welcher Vorschlag von wie vielen; null = es gibt nur einen. */
    /** Alle Vorschläge als kleine Bilder und welcher davon gerade gezeigt wird. */
    val choices: List<Choice> = emptyList(),
    val chosen: Int = 0,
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
    /** Vorbild, das durchscheinend über der Kamera liegt. */
    val ghost: Ghost? = null,
    /** Vorbilder, zu denen man von hier aus wechseln kann. */
    val poses: List<Template> = emptyList(),
    /** Kennungen der gemerkten Vorbilder. */
    val marked: Set<String> = emptySet(),
    /** Der Bildschirm leuchtet: Blitz für Selfies. */
    val glow: Boolean = false,
    val coach: Coach? = null,
    val solo: SoloView? = null,
    /** Selbstauslöser in Sekunden, 0 = aus, und wie viele davon noch fehlen; 0 = läuft nicht. */
    val timer: Int = 0,
    val count: Int = 0,
    val wish: Wish = Wish.ALL,
    /** Der Vorschlag ist auch enger oder mit mehr drumherum zu haben. */
    val closer: Boolean = false,
    val wider: Boolean = false,
    /** Nachtfoto bei wenig Licht; null = dieses Handy bietet es nicht an. [gathering]: Es entsteht gerade eins. */
    val night: Boolean? = null,
    val gathering: Boolean = false,
    /** Folgt der Zoom dem Gesicht, damit es so groß ist wie im Vorbild? null = hier gibt es das nicht. */
    val fitting: Boolean? = null,
    /** Gerade angetippte Stelle; null = keine. */
    val spot: Tapped? = null,
)

/** Hier wurde scharfgestellt (Anteile des Bilds). [ev]: so viel heller oder dunkler ist es von Hand; null = lässt sich gerade nicht ziehen. */
data class Tapped(val x: Float, val y: Float, val ev: Float? = 0f)

enum class GhostStyle(val title: String) { PHOTO("Foto"), PERSON("Person"), OUTLINE("Umriss") }

/** [person] und [outline] fehlen, wenn auf dem Vorbild niemand zu erkennen ist. [setup]: Rat zu Ort und Handy. */
data class Ghost(
    val title: String, val setup: String, val photo: ImageBitmap, val person: ImageBitmap?, val outline: ImageBitmap?,
    val style: GhostStyle = GhostStyle.PERSON, val strength: Float = 0.5f, val flip: Boolean = false,
    /** Porträt: nur Gesicht und Hände. */
    val near: Boolean = false, val id: String = "", val tip: String = "",
    /** Beide Hände sind im Bild: Das Handy muss irgendwo lehnen. [mirror]: Foto in den Spiegel, das Handy gehört zur Pose. */
    val both: Boolean = false, val mirror: Boolean = false,
) {
    val shown get() = if (person == null || outline == null) GhostStyle.PHOTO else style
    val image get() = when (shown) { GhostStyle.PHOTO -> photo; GhostStyle.PERSON -> person!!; GhostStyle.OUTLINE -> outline!! }
}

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
    val choose: (Int) -> Unit = {},
    /** Den Vorschlag enger (true) oder mit mehr drumherum. */
    val size: (Boolean) -> Unit = {},
    val zoom: (Float) -> Unit = {},
    val fit: () -> Unit = {},
    val flash: () -> Unit = {},
    val focus: (Float, Float) -> Unit = { _, _ -> },
    val ownFrame: (Frame) -> Unit = {},
    /** Rahmen von Hand verschieben (halbe Bildbreiten/-höhen) und vergrößern. */
    val adjust: (Float, Float, Float) -> Unit = { _, _, _ -> },
    val format: (Format) -> Unit = {},
    val flipCamera: () -> Unit = {},
    val pro: (Pro) -> Unit = {},
    val tour: () -> Unit = {},
    val grid: (Grid) -> Unit = {},
    /** Jetzt sofort (noch mal) suchen. */
    val search: () -> Unit = {},
    /** Von selbst suchen, sobald das Handy ruhig ist. */
    val auto: (Boolean) -> Unit = {},
    /** Wonach gesucht wird. */
    val wish: (Wish) -> Unit = {},
    val settings: () -> Unit = {},
    /** Wann es golden wird: kurz als Text, und die ganze Seite dazu. */
    val gold: () -> String = { "" },
    val light: () -> Unit = {},
    val go: (Place) -> Unit = {},
    /** Vorbild anders zeigen; null = weglegen. */
    val ghost: (Ghost?) -> Unit = {},
    /** Zu einem anderen Vorbild wechseln, und dessen kleines Bild. */
    val pose: (Template) -> Unit = {},
    /** Vorbild merken oder nicht mehr merken. */
    val mark: (String) -> Unit = {},
    val sample: suspend (Template) -> android.graphics.Bitmap? = { null },
    /** Sitzung ohne Helfer starten oder abbrechen. */
    val solo: () -> Unit = {},
    val motion: () -> Unit = {},
    val timer: (Int) -> Unit = {},
    val night: (Boolean) -> Unit = {},
    /** Langzeitfoto aus einem kurzen Video. */
    val long: () -> Unit = {},
    /** Bewegungsbild aus einem kurzen Video. */
    val moves: () -> Unit = {},
    /** Das letzte Foto bearbeiten. */
    val last: () -> Unit = {},
    /** Die angetippte Stelle heller oder dunkler, in Blenden. */
    val bright: (Float) -> Unit = {},
)

private enum class Sheet { NONE, TOOLS, GHOST, PRO, GRID, TIMER, SEARCH }

/** Selbstauslöser, 0 = aus. */
val TIMERS = listOf(0, 3, 10)

val Wish.title get() = when (this) { Wish.ALL -> "Alles"; Wish.LIFE -> "Mensch und Tier"; Wish.DETAIL -> "Details"; Wish.WIDE -> "Weite" }

private val Wish.hint get() = when (this) {
    Wish.ALL -> "Was am stärksten aussieht, ob klein oder groß."
    Wish.LIFE -> "Nur Menschen und Tiere. Von selbst sucht die App so lange, bis jemand da ist."
    Wish.DETAIL -> "Kleine und ferne Dinge, mindestens doppelt herangeholt."
    Wish.WIDE -> "Viel Umgebung und Himmel, gern mit dem Ultraweit."
}

fun hintText(hint: Hint, tour: Boolean = false, wish: Wish = Wish.ALL) = when (hint) {
    Hint.POINT -> "Tippe „${wish.short}“ oder zieh selbst"
    Hint.HOLD_STILL -> if (tour) "Kurz still halten" else "Motiv anpeilen und kurz still halten"
    Hint.SEARCHING -> "Ich suche deinen Ausschnitt …"
    Hint.WIDER -> "Kurz still, ich schaue weiter …"
    Hint.LEFT -> "Handy nach links"
    Hint.RIGHT -> "Handy nach rechts"
    Hint.UP -> "Handy nach oben"
    Hint.DOWN -> "Handy nach unten"
    Hint.ALMOST -> "Fast. Punkt in den Kreis"
    Hint.ZOOMING -> "Sitzt. Ich zoome ran …"
    Hint.STRAIGHTEN -> "Fast. Dreh das Handy noch gerade"
    Hint.LOOK_AROUND -> if (tour) "Gemerkt. Dreh dich weiter" else if (wish == Wish.LIFE) "Niemand da. Dreh dich weiter" else "Hier geht mehr. Dreh dich weiter"
    Hint.TAKEN -> "Das hast du schon. Dreh dich weiter"
    Hint.READY -> "Perfekt. Abdrücken!"
}

/** Ein Vorschlag, wie er als Foto aussähe. [image] = null: Das Bild kommt gleich. */
data class Choice(val name: String, val image: ImageBitmap?)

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
fun CameraScreen(ui: CameraUi, actions: CameraActions, camera: @Composable () -> Unit) = Box(Modifier.fillMaxSize()) {
    Viewfinder(ui, actions, camera)
    // Warmes Weiß schmeichelt der Haut mehr als kaltes
    // Schluckt auch Berührungen: Was darunter liegt, sieht man gerade nicht
    if (ui.glow) Box(Modifier.fillMaxSize().background(GLOW).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
}

private val GLOW = Color(0xFFFFF3E4)

/** Zeit, um nach dem Auslösen die Haltung mit beiden Händen einzunehmen. */
internal const val BOTH_SECONDS = 5

@Composable
private fun Viewfinder(ui: CameraUi, actions: CameraActions, camera: @Composable () -> Unit) {
    // Zieht beim Wechsel zu „Allein“ mit um; sonst würde die Kamera neu starten
    val latest by rememberUpdatedState(camera)
    val preview = remember { movableContentOf { latest() } }
    var sheet by remember { mutableStateOf(Sheet.NONE) }
    val ghost = ui.ghost
    BackHandler(ghost != null && sheet == Sheet.NONE && ui.solo == null) { if (ui.count > 0) actions.shoot() else actions.ghost(null) }
    BackHandler(sheet != Sheet.NONE) { sheet = if (sheet == Sheet.TOOLS || sheet == Sheet.GHOST) Sheet.NONE else Sheet.TOOLS }
    if (ui.solo != null) {
        SoloScreen(ui.solo, ghost, actions.solo, preview)
        return
    }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            val m = Modifier.weight(1f)
            TopTool(if (ui.flash) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff, if (ui.flash) "Blitz an" else "Blitz aus", if (ui.front) "Blitz vom Bildschirm" else "Blitz", ui.flash, m, onClick = actions.flash)
            TopTool(Icons.Rounded.AspectRatio, ui.format.title, "Format", ui.format != Format.CLASSIC, m) { actions.format(Format.entries[(ui.format.ordinal + 1) % Format.entries.size]) }
            TopTool(Icons.Rounded.Cameraswitch, "Selfie", "Selfie-Kamera", ui.front, m, onClick = actions.flipCamera)
            val used = sheet != Sheet.NONE || ui.pro != Pro() || ui.tour != null || ui.timer > 0
            TopTool(if (sheet == Sheet.NONE) Icons.Rounded.Tune else Icons.Rounded.Close, "Werkzeuge", "Werkzeuge", used, m) { sheet = if (sheet == Sheet.NONE) Sheet.TOOLS else Sheet.NONE }
        }
        var slider by remember { mutableStateOf(false) }
        val close = { sheet = Sheet.NONE; actions.ghost(null) }
        // Vorschau genau im Fotoformat 3:4, damit Rahmen und Foto übereinstimmen
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            val w = minOf(maxWidth, maxHeight * 3 / 4)
            // Auf dem Weg zum Rahmen bleibt das Bild frei: keine Zoomleiste, und der Tipp steht darunter, wenn dort Platz ist
            val leading = ghost == null && (ui.view.phase == Phase.GUIDING || ui.view.phase == Phase.ZOOMING)
            val tip = ui.tip?.takeIf { ghost == null && sheet == Sheet.NONE && !ui.capturing && (leading || ui.view.phase == Phase.READY) }
            val free = maxHeight - w * 4 / 3
            val tall = if (tip == Tip.NIGHT) 48.dp else 34.dp
            val below = free >= maxOf(44.dp, tall)
            // Der Regler sitzt direkt unter dem Bild, wenn dort Platz ist
            slider = ghost != null && ui.count == 0 && free >= 48.dp
            if (ghost != null && slider) GhostBar(ghost, actions.ghost, close, Modifier.align(Alignment.TopCenter).padding(top = w * 4 / 3))
            if (tip != null && below) Advice(tip, actions, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = (free - tall) / 2))
            Box(Modifier.size(w, w * 4 / 3).clipToBounds().background(Panel)) {
                preview()
                if (ui.capturing) {
                    ui.frozen?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    ShutterFlash()
                } else {
                    if (ghost != null) GhostImage(ghost)
                    Overlay(ui, actions)
                    if (ghost != null) {
                        // Oben, nah an der Linse: Wer es liest, schaut trotzdem in die Kamera
                        PoseHint(ghost, ui.coach, Modifier.align(Alignment.TopCenter))
                        // Solange noch niemand da ist, zählt der Ort
                        val lean = ghost.both && ui.front && ui.count == 0
                        if ((ui.coach == null || lean && !ui.coach.ready) && sheet == Sheet.NONE) OnPhoto(if (lean) "Handy anlehnen, ${if (ui.timer > 0) ui.timer else BOTH_SECONDS} Sekunden Timer" else ghost.setup, Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 68.dp))
                    } else if (tip != null && !below) Advice(tip, actions, Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = if (leading) 12.dp else 68.dp))
                    ui.tour?.let { TourCard(it, actions.tour, Modifier.align(Alignment.TopCenter)) }
                    val bottom = Modifier.align(Alignment.BottomCenter)
                    when (sheet) {
                        Sheet.NONE -> androidx.compose.animation.AnimatedVisibility(!leading, bottom, fadeIn(tween(250)), fadeOut(tween(150))) { ZoomBar(ui, actions, Modifier.padding(bottom = 12.dp)) }
                        Sheet.TOOLS -> ToolSheet(ui, actions, bottom, { sheet = it })
                        Sheet.GHOST -> if (ghost != null) GhostSheet(ghost, ui.poses, ghost.id in ui.marked, actions, { sheet = Sheet.NONE }, bottom)
                        Sheet.PRO -> ProSheet(ui, actions.pro, { sheet = Sheet.NONE }, bottom)
                        Sheet.GRID -> SheetBox("Hilfslinien", { sheet = Sheet.NONE }, bottom) {
                            OptionRow { Grid.entries.forEach { g -> Option(if (g == Grid.OFF) "Aus" else g.title, g == ui.grid) { actions.grid(g) } } }
                        }
                        Sheet.SEARCH -> SheetBox("Wonach suchen?", { sheet = Sheet.NONE }, bottom) {
                            OptionRow { Wish.entries.forEach { w -> Option(w.title, w == ui.wish) { actions.wish(w) } } }
                            Text(ui.wish.hint, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), style = Small)
                            OptionRow { Switch("Von selbst suchen", ui.auto) { actions.auto(!ui.auto) } }
                        }
                        Sheet.TIMER -> SheetBox("Timer", { sheet = Sheet.NONE }, bottom) {
                            OptionRow { TIMERS.forEach { t -> Option(timerText(t), t == ui.timer) { actions.timer(t) } } }
                            Text("Auch die Lautstärketaste und eine Bluetooth-Fernbedienung lösen aus.", Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), style = Small)
                        }
                    }
                    // Groß genug, um es aus ein paar Metern zu lesen; ein Tipp bricht ab
                    if (ui.count > 0) Box(Modifier.fillMaxSize().clickable(onClickLabel = "Abbrechen", onClick = actions.shoot), Alignment.Center) {
                        Text("${ui.count}", style = Title, fontSize = 220.sp, lineHeight = 220.sp, color = Yellow)
                    }
                }
            }
        }
        if (ui.count > 0) Text("Tippe, um abzubrechen", Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), style = Heading, color = Yellow, textAlign = TextAlign.Center)
        else if (ghost != null) { if (!slider) GhostBar(ghost, actions.ghost, close) }
        // Solange sucht die App nicht, „kurz still halten“ wäre dann falsch
        else if (ui.spot?.ev != null && ui.view.phase == Phase.IDLE && !ui.capturing) Text(
            "Sonne ziehen: heller oder dunkler", Modifier.semantics { liveRegion = LiveRegionMode.Polite }.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), style = Heading, textAlign = TextAlign.Center,
        )
        else AnimatedContent(
            if (ui.capturing) null else ui.view.hint, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "hint",
        ) { hint ->
            val color = if (hint == null || hint == Hint.READY) Green else if (hint == Hint.POINT || hint == Hint.HOLD_STILL) Paper else Yellow
            // Bräche der Satz um, würde das Sucherbild darüber jedes Mal kleiner
            Tight(1.1f) {
                Text(
                    hint?.let { hintText(it, ui.tour != null, ui.wish) } ?: if (ui.gathering) "Halt still, ich sammle Licht …" else "Foto ist im Kasten …", Modifier.semantics { liveRegion = LiveRegionMode.Polite }.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                    style = Heading, color = color, textAlign = TextAlign.Center,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), Alignment.Center) {
                if (ghost != null) PoseButton(ghost, sheet == Sheet.GHOST) { sheet = if (sheet == Sheet.GHOST) Sheet.NONE else Sheet.GHOST }
                else LastPhoto(ui.thumbnail) { if (!ui.gathering) actions.last() }
            }
            Shutter(if (ghost != null) ui.coach?.ready == true else ui.view.hint == Hint.READY, ui.capturing, actions.shoot)
            Box(Modifier.weight(1f), Alignment.Center) { if (ghost?.person != null && !ghost.mirror) SoloButton(!ui.capturing && ui.count == 0, actions.solo) else if (ghost == null) SearchButton(ui, actions.search) }
        }
        // Beim Nachtfoto würde die Aufnahme sonst abbrechen
        NavBar(Place.CAMERA) { if (!ui.gathering) actions.go(it) }
    }
}

@Composable
private fun TopTool(icon: ImageVector, text: String, label: String, on: Boolean, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) = Column(
    modifier.fillMaxHeight().clip(Corner).clickable(enabled, onClickLabel = label, onClick = onClick).semantics { contentDescription = label; stateDescription = text }.graphicsLayer { alpha = if (enabled) 1f else 0.35f },
    Arrangement.Center, Alignment.CenterHorizontally,
) {
    val color = if (on) Yellow else Paper
    Icon(icon, null, tint = color, modifier = Modifier.size(23.dp))
    Text(text, Modifier.padding(top = 2.dp), style = Small, color = color, maxLines = 1)
}

/** Text direkt auf dem Foto. */
@Composable
internal fun OnPhoto(text: String, modifier: Modifier) =
    Text(text, modifier.background(Ink.copy(alpha = 0.72f), Corner).padding(horizontal = 12.dp, vertical = 7.dp), style = Label, textAlign = TextAlign.Center)

/** Der Rat zum Vorschlag. Beim Nachtfoto ist er gleich der Schalter dafür. */
@Composable
private fun Advice(tip: Tip, actions: CameraActions, modifier: Modifier) =
    if (tip != Tip.NIGHT) OnPhoto(tip.text, modifier)
    else Box(modifier) {
        Over({ actions.night(true) }) {
            Icon(Icons.Rounded.NightsStay, null, tint = Yellow, modifier = Modifier.size(22.dp))
            Text(tip.text, style = Label, color = Yellow)
        }
    }

@Composable
private fun LastPhoto(image: ImageBitmap?, onClick: () -> Unit) = Column(
    Modifier.width(88.dp).clip(Corner).clickable(onClickLabel = "Letztes Foto öffnen", onClick = onClick).semantics { contentDescription = "Letztes Foto" }, horizontalAlignment = Alignment.CenterHorizontally,
) {
    Box(Modifier.size(45.dp, 60.dp).clip(FrameCorner).background(Panel), Alignment.Center) {
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Rounded.PhotoLibrary, null, tint = Soft, modifier = Modifier.size(22.dp))
    }
    Text("Letztes", Modifier.padding(top = 4.dp), style = Small, color = Paper)
}

/** Der Knopf für die Suche: ein Bild, um das sich der Stift zieht. Beim Suchen läuft der Strich immer wieder herum. */
@Composable
private fun SearchButton(ui: CameraUi, onClick: () -> Unit) {
    val searching = ui.view.phase == Phase.SEARCHING || ui.view.hint == Hint.WIDER
    val turn by rememberInfiniteTransition(label = "suche").animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "suche")
    Column(
        Modifier.width(88.dp).clip(Corner).clickable(enabled = !ui.capturing, onClickLabel = "Ausschnitt suchen", onClick = onClick).semantics { contentDescription = "Ausschnitt suchen" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(60.dp)) { searchMark(if (searching) turn else 1f) }
        Text(if (searching) "Sucht …" else if (ui.view.phase == Phase.IDLE || ui.view.phase == Phase.STEADY) ui.wish.short else "Neu suchen", Modifier.padding(top = 4.dp), style = Small, color = Paper, maxLines = 1)
    }
}

/** Zeichen der App: eine Landschaft, ein Teil davon mit dem Stift umrandet. */
fun DrawScope.searchMark(part: Float) {
    val u = size.minDimension / 60
    drawRoundRect(Panel, cornerRadius = CornerRadius(3 * u))
    drawPath(Path().apply { moveTo(6 * u, 44 * u); lineTo(21 * u, 25 * u); lineTo(30 * u, 36 * u); lineTo(37 * u, 29 * u); lineTo(54 * u, 44 * u); close() }, Soft)
    drawCircle(Soft, 4 * u, Offset(42 * u, 17 * u))
    handStroke(handFrame(Rect(17 * u, 9 * u, 51 * u, 51 * u), 3 * u), part, Yellow, 3.dp)
}

/** Steht unter dem Knopf, damit man sieht, dass nicht nach allem gesucht wird. */
private val Wish.short get() = when (this) { Wish.ALL -> "Suchen"; Wish.LIFE -> "Leben"; Wish.DETAIL -> "Details"; Wish.WIDE -> "Weite" }

fun timerText(seconds: Int) = if (seconds == 0) "Aus" else "$seconds Sekunden"

/** Oben, womit man anders fotografiert, darunter, was sich am Sucher einstellen lässt. */
@Composable
private fun ToolSheet(ui: CameraUi, actions: CameraActions, modifier: Modifier, open: (Sheet) -> Unit) = Column(
    modifier.fillMaxWidth().background(Ink.copy(alpha = 0.92f)).pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState()).padding(horizontal = 8.dp).padding(bottom = 8.dp),
) {
    fun leave(then: () -> Unit) {
        open(Sheet.NONE)
        then()
    }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Aufnehmen", Modifier.weight(1f), style = Small)
        WordButton(Icons.Rounded.Settings, "Einstellungen") { leave(actions.settings) }
    }
    Row {
        val w = Modifier.weight(1f)
        BigTool(Icons.Rounded.PanoramaHorizontal, "Rundumblick", if (ui.tour == null) "Ganzer Raum" else "Läuft", ui.tour != null, w) { leave(actions.tour) }
        BigTool(Icons.Rounded.MotionPhotosOn, "Langzeit", "Feuerwerk", false, w) { leave(actions.long) }
        BigTool(Icons.AutoMirrored.Rounded.DirectionsRun, "Bewegung", "Sprung, Wurf", false, w) { leave(actions.moves) }
        BigTool(Icons.AutoMirrored.Rounded.DirectionsWalk, "Shooting", "Mit Ansage", false, w) { leave(actions.motion) }
    }
    Text("Einstellen", Modifier.padding(start = 8.dp, top = 8.dp), style = Small)
    Row {
        val w = Modifier.weight(1f)
        BigTool(Icons.Rounded.Timer, "Timer", if (ui.timer == 0) "Aus" else "${ui.timer} s", ui.timer > 0, w) { open(Sheet.TIMER) }
        BigTool(Icons.Rounded.Grid3x3, "Linien", ui.grid.short, false, w) { open(Sheet.GRID) }
        BigTool(Icons.Rounded.Exposure, "Profi", if (ui.pro == Pro()) "ISO, RAW" else "Eingestellt", ui.pro != Pro(), w) { open(Sheet.PRO) }
        BigTool(Icons.Rounded.CenterFocusStrong, "Suche", if (ui.wish != Wish.ALL) ui.wish.title else if (ui.auto) "Von selbst" else "Auf Tippen", ui.wish != Wish.ALL, w) { open(Sheet.SEARCH) }
    }
    if (ui.night != null) Row(
        Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp).fillMaxWidth().clip(Corner).background(Panel).toggleable(ui.night, role = Role.Switch, onValueChange = actions.night).padding(horizontal = 14.dp, vertical = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.NightsStay, null, tint = if (ui.night) Yellow else Paper, modifier = Modifier.size(24.dp))
        Text("Nachtfoto", Modifier.weight(1f), style = Label)
        Text(if (ui.night) "Bei wenig Licht" else "Aus", style = Small, color = if (ui.night) Yellow else Soft, maxLines = 1)
    }
    Row(
        Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp).fillMaxWidth().clip(Corner).background(Panel).clickable { leave(actions.light) }.padding(horizontal = 14.dp, vertical = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.WbTwilight, null, tint = Yellow, modifier = Modifier.size(24.dp))
        Text("Goldenes Licht", Modifier.weight(1f), style = Label)
        Text(remember { actions.gold() }, style = Small, maxLines = 1)
    }
}

@Composable
private fun BigTool(icon: ImageVector, title: String, state: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(Corner).clickable(onClickLabel = title, onClick = onClick).semantics { contentDescription = title; stateDescription = state }.padding(vertical = 9.dp, horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Icon(icon, null, tint = if (on) Yellow else Paper, modifier = Modifier.size(26.dp))
    // Vier nebeneinander: Hier bleibt die Schrift normal groß, sonst stünde nur das halbe Wort da
    Tight {
        Text(title, Modifier.padding(top = 5.dp), style = Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(state, style = Small, color = if (on) Yellow else Soft, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** Was der Rundumblick bisher gefunden hat. */
@Composable
private fun TourCard(tour: TourView, onDone: () -> Unit, modifier: Modifier) = Row(
    modifier.fillMaxWidth().background(Ink.copy(alpha = 0.78f)).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text("Rundumblick ${tour.seen} von ${Tour.STOPS}", style = Small)
        Text(tour.names.take(3).joinToString(", ").ifEmpty { "Ich merke mir alles Schöne" }, style = Label, fontSize = 16.sp, color = Yellow)
    }
    QuietButton("Fertig", onClick = onDone)
}

/** Werkzeug über dem unteren Teil der Vorschau, mit Namen und „Fertig“. */
@Composable
private fun SheetBox(title: String, onDone: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) =
    Column(modifier.fillMaxWidth().background(Ink.copy(alpha = 0.82f)).pointerInput(Unit) { detectTapGestures { } }.padding(bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = Label, fontSize = 17.sp)
            QuietButton("Fertig", color = Yellow, onClick = onDone)
        }
        content()
    }

@Composable
internal fun OptionRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(6.dp)) { content() }

/** Das Vorbild, durchscheinend genau über dem Kamerabild. */
@Composable
private fun GhostImage(g: Ghost) = Image(
    g.image, null, Modifier.fillMaxSize().graphicsLayer {
        alpha = if (g.shown == GhostStyle.OUTLINE) (1.7f * g.strength).coerceAtMost(1f) else g.strength
        scaleX = if (g.flip) -1f else 1f
    },
    contentScale = ContentScale.FillBounds,
)

/** Direkt unter dem Bild: wie stark das Vorbild durchscheint, mit dem Daumen zu erreichen. */
@Composable
private fun GhostBar(g: Ghost, onGhost: (Ghost) -> Unit, close: () -> Unit, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(Icons.Rounded.VisibilityOff, "Vorbild ausblenden") { onGhost(g.copy(strength = 0f)) }
    Scale(g.strength, { onGhost(g.copy(strength = it)) }, "Deckkraft", Modifier.weight(1f))
    IconButton(Icons.Rounded.Visibility, "Vorbild ganz zeigen") { onGhost(g.copy(strength = 1f)) }
    IconButton(Icons.Rounded.Close, "Vorbild weglegen", onClick = close)
}

/** Das Vorbild als kleines Bild neben dem Auslöser. Antippen: ein anderes nehmen oder es anders zeigen. */
@Composable
private fun PoseButton(g: Ghost, on: Boolean, onClick: () -> Unit) = Column(
    Modifier.width(88.dp).clip(Corner).clickable(onClickLabel = "Vorbild wechseln oder anpassen", onClick = onClick).semantics { contentDescription = "Vorbild wechseln" }, horizontalAlignment = Alignment.CenterHorizontally,
) {
    Image(g.photo, null, Modifier.size(45.dp, 60.dp).clip(FrameCorner).graphicsLayer { scaleX = if (g.flip) -1f else 1f }, contentScale = ContentScale.Crop)
    Text("Vorbild", Modifier.padding(top = 4.dp), style = Small, color = if (on) Yellow else Paper)
}

@Composable
private fun GhostSheet(g: Ghost, poses: List<Template>, marked: Boolean, actions: CameraActions, onDone: () -> Unit, modifier: Modifier) = SheetBox(g.title, onDone, modifier) {
    if (g.tip.isNotEmpty()) Text(g.tip + "\n" + g.setup, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), style = Small)
    if (poses.isNotEmpty()) LazyRow(
        Modifier.fillMaxWidth().padding(bottom = 10.dp), rememberLazyListState((poses.indexOfFirst { it.id == g.id } - 1).coerceAtLeast(0)), PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(poses, { it.id }) { t ->
            val image by produceState<ImageBitmap?>(null, t.id) { value = actions.sample(t)?.asImageBitmap() }
            Box(Modifier.size(72.dp, 96.dp).marked(t.id == g.id).clickable(onClickLabel = "Vorbild nehmen") { actions.pose(t) }.padding(4.dp).background(Panel).semantics { contentDescription = t.title }) {
                image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
        }
    }
    OptionRow {
        GhostStyle.entries.filter { it == GhostStyle.PHOTO || g.person != null }.forEach { m -> Option(m.title, m == g.shown) { actions.ghost(g.copy(style = m)) } }
        Switch("Spiegeln", g.flip) { actions.ghost(g.copy(flip = !g.flip)) }
        Switch("Merken", marked) { actions.mark(g.id) }
    }
}

/** Was an der Haltung noch fehlt. */
@Composable
private fun PoseHint(g: Ghost, coach: Coach?, modifier: Modifier) = Text(
    when {
        g.person == null -> "Leg dein Bild genau darüber"
        coach == null -> if (g.near) "Komm mit dem Gesicht ins Bild" else "Stell dich ins Vorbild"
        coach.ready -> "Passt. Abdrücken!"
        else -> coach.cue ?: if (g.near) "Fast. Noch genauer ins Vorbild" else "Fast. Noch genauer hineinstellen"
    },
    modifier.semantics { liveRegion = LiveRegionMode.Polite }.fillMaxWidth().background(Ink.copy(alpha = 0.72f)).padding(horizontal = 12.dp, vertical = 8.dp), style = Heading, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
    color = if (coach?.ready == true) Green else if (coach == null) Paper else Yellow,
)

@Composable
private fun SoloButton(enabled: Boolean, onClick: () -> Unit) = Column(
    Modifier.width(88.dp).clip(Corner).clickable(enabled, onClickLabel = "Ohne Helfer fotografieren", onClick = onClick).semantics { contentDescription = "Allein fotografieren" },
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Box(Modifier.size(60.dp).background(Panel, FrameCorner), Alignment.Center) { Icon(Icons.Rounded.RecordVoiceOver, null, tint = Yellow, modifier = Modifier.size(30.dp)) }
    Text("Allein", Modifier.padding(top = 4.dp), style = Small, color = Paper)
}

/** Während einer Sitzung steht das Handy ein paar Meter weg: nur das Bild, die Ansage ganz groß und ein Knopf zum Aufhören. */
@Composable
private fun SoloScreen(solo: SoloView, ghost: Ghost?, onStop: () -> Unit, preview: @Composable () -> Unit) {
    BackHandler(onBack = onStop)
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Runde ${solo.round + 1} von ${solo.rounds}", Modifier.weight(1f), style = Heading)
            Text(if (solo.shots == 1) "1 Bild" else "${solo.shots} Bilder", style = Label, color = Soft)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            val w = minOf(maxWidth, maxHeight * 3 / 4)
            Box(Modifier.size(w, w * 4 / 3).clipToBounds().background(Panel), Alignment.Center) {
                preview()
                if (ghost != null && solo.count == null) GhostImage(ghost)
                if (solo.count != null) Text("${solo.count}", style = Title, fontSize = 220.sp, lineHeight = 220.sp, color = Yellow)
                if (solo.shots > 0) key(solo.shots) { ShutterFlash() }
            }
        }
        Text(solo.text, Modifier.fillMaxWidth().heightIn(min = 104.dp).padding(horizontal = 16.dp, vertical = 12.dp), style = Title, textAlign = TextAlign.Center)
        ActionButton("Aufhören", Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp), onClick = onStop)
    }
}

private enum class ProKnob(val title: String) { EV("Helligkeit"), ISO("ISO"), TIME("Zeit") }

internal fun timeText(nanos: Long): String {
    val s = nanos / 1e9
    return if (s >= 0.4) "%.1f s".format(java.util.Locale.GERMANY, s) else "1/${Math.round(1 / s)}"
}

@Composable
private fun ProSheet(ui: CameraUi, onPro: (Pro) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    var knob by remember { mutableStateOf(ProKnob.EV) }
    val p = ui.pro
    SheetBox("Profi", onDone, modifier) {
        OptionRow {
            Option("Helligkeit " + (p.ev?.let { "%+.1f".format(java.util.Locale.GERMANY, it) } ?: "Auto"), knob == ProKnob.EV) { knob = ProKnob.EV }
            if (ui.limits.iso != null) Option("ISO " + (p.iso ?: "Auto"), knob == ProKnob.ISO) { knob = ProKnob.ISO }
            if (ui.limits.time != null) Option("Zeit " + (p.time?.let(::timeText) ?: "Auto"), knob == ProKnob.TIME) { knob = ProKnob.TIME }
            if (ui.limits.raw) Switch("RAW", p.raw) { onPro(p.copy(raw = !p.raw)) }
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
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Scale(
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
                knob.title, Modifier.weight(1f), range, zero = if (knob == ProKnob.EV) 0.5f else 0f,
            )
            Option("Auto", value == null) { onPro(when (knob) { ProKnob.EV -> p.copy(ev = null); ProKnob.ISO -> p.copy(iso = null); ProKnob.TIME -> p.copy(time = null) }) }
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
        Modifier.size(80.dp).clip(CircleShape).border(3.5.dp, if (ready) Green else Paper, CircleShape)
            .clickable(enabled = !busy, onClickLabel = "Foto machen", onClick = onClick)
            .semantics { contentDescription = "Auslöser" },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size((64 * inner).dp).background(if (busy) Soft else Paper, CircleShape)) }
}

@Composable
private fun ZoomBar(ui: CameraUi, actions: CameraActions, modifier: Modifier) {
    val min = ui.zoomRange.start
    val steps = remember(ui.zoomRange, ui.front, ui.fitting != null) {
        (listOf(min) + listOf(1f, 2f, 3f, 5f, 10f)).filter { it in ui.zoomRange && !((ui.front || ui.fitting != null) && it > 3f) }.distinctBy { (it * 10).toInt() }.sorted()
    }
    val z = ui.view.zoom
    val active = steps.lastOrNull { it <= z * 1.02f } ?: steps.first()
    fun label(v: Float) = if (v in 0.95f..1.105f || abs(v - Math.round(v)) < 0.05f) "${Math.round(v)}" else "%.1f".format(java.util.Locale.GERMANY, v)
    Row(modifier.background(Ink.copy(alpha = 0.6f), Corner).padding(2.dp), Arrangement.spacedBy(2.dp)) {
        ui.fitting?.let { on ->
            Box(Modifier.height(44.dp).clip(Corner).clickable(onClickLabel = "Zoom passend zum Vorbild", onClick = actions.fit).semantics { selected = on }.padding(horizontal = 10.dp), Alignment.Center) {
                Text("Auto", color = if (on) Yellow else Paper, style = Label, maxLines = 1)
            }
        }
        steps.forEach { s ->
            val on = s == active
            Box(
                Modifier.size(44.dp).clip(Corner).clickable(onClickLabel = "Zoom") { actions.zoom(s) },
                contentAlignment = Alignment.Center,
            ) { Text(if (on) label(z) + "×" else label(s), color = if (on && ui.fitting != true) Yellow else Paper, style = Label, maxLines = 1) }
        }
    }
}

@Composable
private fun Overlay(ui: CameraUi, actions: CameraActions) {
    val measurer = rememberTextMeasurer()
    val loop = rememberInfiniteTransition(label = "loop")
    val dash by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing)), label = "dash")
    val sweep by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "sweep")
    var own by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    // Sitzt der Ausschnitt, wachsen die gefundenen Linien nacheinander ins Bild
    val shown = ui.view.phase == Phase.READY && ui.lines.isNotEmpty()
    val grow by animateFloatAsState(if (shown) 1f else 0f, if (shown) tween(1200) else tween(150), label = "linien")
    // und treten danach zurück, damit das Bild frei ist
    val quiet by animateFloatAsState(if (shown) 0f else 1f, if (shown) tween(900, 2600) else tween(150), label = "linien weg")
    val act by rememberUpdatedState(actions)
    val view by rememberUpdatedState(ui)
    // Zum Ausblenden muss die Stelle noch einen Moment bekannt sein
    val spotted = remember { arrayOfNulls<Tapped>(1) }
    ui.spot?.let { spotted[0] = it }
    val lit by animateFloatAsState(if (ui.spot != null) 1f else 0f, tween(if (ui.spot != null) 120 else 400), label = "stelle")

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val start = down.position
                var end = start
                val v = view.view
                // Auf der Sonne angesetzt: heller oder dunkler. Überall sonst bleibt es beim Rahmen
                val from = view.spot?.takeIf { (sunAt(it, Size(size.width.toFloat(), size.height.toFloat())) - start).getDistance() < 28.dp.toPx() }?.ev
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
                        if (from != null) act.bright(LightGuard.pull(from, (start.y - end.y) / SUN_STEP.toPx())) else if (grabbed) act.adjust(step.x * 2 / size.width, step.y * 2 / size.height, 1f) else if (view.ghost == null) own = start to end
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
            val v = ui.view
            val guiding = v.phase == Phase.GUIDING || v.phase == Phase.ZOOMING
            // Beim Führen liegen die Hilfslinien im Rahmen und wachsen beim Zoomen mit ihm auf volle Größe
            if (ui.ghost == null) if (guiding) grid(target(ui, inside), ui.grid, ui.heart, 0.4f * v.appear) else grid(inside, ui.grid, ui.heart, 0.3f)
            if (grow > 0f && quiet > 0f && ui.grid != Grid.OFF) leading(ui, grow, quiet)
            if (levelShown(ui)) level(v.rollDegrees)
            val drag = own
            if (drag != null) {
                drawnFrame(drag.first, drag.second, size.width, size.height)?.let { f ->
                    frameBox(Offset(f.left * size.width, f.top * size.height), Size(f.width * size.width, f.height * size.height), 1f, Yellow)
                    drawCircle(Yellow, 9.dp.toPx(), Offset(f.right * size.width, f.bottom * size.height))
                }
            } else {
                guide(ui, inside, measurer, dash, sweep)
                if (lit > 0f) spotted[0]?.let { spot(it, lit) }
            }
        }
        // Bricht bei großer Schrift um, statt dass sich die Knöpfe überdecken
        if (ui.view.phase == Phase.GUIDING || ui.view.phase == Phase.READY) FlowRow(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween, Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (ui.closer) Over({ actions.size(true) }) { Text("Näher", style = Label) }
                if (ui.wider) Over({ actions.size(false) }) { Text("Weiter weg", style = Label) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                // Drei passen groß neben die Knöpfe, mehr nur etwas kleiner
                val wide = if (ui.choices.size > 3) 42.dp else 48.dp
                ui.choices.forEachIndexed { i, c ->
                    val on = i == ui.chosen
                    val shape = c.image?.let { it.width / it.height.toFloat() } ?: 0.75f
                    Box(
                        Modifier.width(minOf(wide, wide * 4 / 3 * shape)).aspectRatio(shape).clip(FrameCorner).background(Panel)
                            .selectable(on, role = Role.RadioButton) { actions.choose(i) }.semantics { contentDescription = "Vorschlag ${i + 1}: ${c.name}" }.marked(on),
                    ) { c.image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                }
            }
        }
    }
}

/** So weit zieht man für eine Blende. */
private val SUN_STEP = 44.dp

/** Mitte der Sonne: neben der angetippten Stelle, am rechten Rand links davon, und immer ganz im Bild. */
private fun Density.sunAt(s: Tapped, size: Size): Offset {
    val edge = 24.dp.toPx()
    val aside = 58.dp.toPx()
    val x = s.x * size.width
    return Offset(if (x + aside + edge < size.width) x + aside else x - aside, (s.y * size.height - (s.ev ?: 0f) * SUN_STEP.toPx()).coerceIn(edge, size.height - edge))
}

/** Ring, wo getippt wurde, und daneben die Sonne auf ihrer Bahn. */
private fun DrawScope.spot(s: Tapped, alpha: Float) {
    val c = Offset(s.x * size.width, s.y * size.height)
    fun strokes(draw: (Color, Float) -> Unit) {
        // Dunkler Saum, damit es auch vor hellem Himmel zu sehen ist
        draw(Color.Black.copy(alpha = 0.35f * alpha), 4.dp.toPx())
        draw(Paper.copy(alpha = alpha), 2.dp.toPx())
    }
    strokes { color, width -> drawCircle(color, 32.dp.toPx(), c, style = Stroke(width)) }
    if (s.ev == null) return
    val sun = sunAt(s, size)
    val gap = 16.dp.toPx()
    val top = max(6.dp.toPx(), c.y - LightGuard.MAX_PULL * SUN_STEP.toPx() - gap)
    val bottom = min(size.height - 6.dp.toPx(), c.y - LightGuard.MIN_EV * SUN_STEP.toPx() + gap)
    if (sun.y - gap > top) strokes { color, width -> drawLine(color, Offset(sun.x, top), Offset(sun.x, sun.y - gap), width / 2) }
    if (sun.y + gap < bottom) strokes { color, width -> drawLine(color, Offset(sun.x, sun.y + gap), Offset(sun.x, bottom), width / 2) }
    drawCircle(Color.Black.copy(alpha = 0.35f * alpha), 14.dp.toPx(), sun)
    drawCircle(Yellow.copy(alpha = alpha), 5.dp.toPx(), sun)
    for (i in 0..7) rotate(45f * i, sun) { drawLine(Yellow.copy(alpha = alpha), sun - Offset(0f, 8.dp.toPx()), sun - Offset(0f, 11.dp.toPx()), 2.dp.toPx(), StrokeCap.Round) }
}

/** Knopf mitten auf dem Sucherbild. */
@Composable
private fun Over(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) = Row(
    Modifier.heightIn(min = 48.dp).clip(Corner).background(Ink.copy(alpha = 0.72f)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content,
)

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
        drawPath(path, Paper.copy(alpha = alpha), style = Stroke(1.dp.toPx()))
    }
}

/** Horizont und Linien, die das Auge ins Bild führen: zeichnen sich kurz ein und verschwinden wieder. Sie wandern mit dem Bild mit. */
private fun DrawScope.leading(ui: CameraUi, grow: Float, alpha: Float) {
    val v = ui.view
    fun at(x: Float, y: Float) = Offset(center.x * (1 + v.x) + (x - 0.5f) * size.width * v.size, center.y * (1 + v.y) + (y - 0.5f) * size.height * v.size)
    ui.lines.forEachIndexed { i, l ->
        val part = (grow * ui.lines.size - i).coerceIn(0f, 1f)
        if (part == 0f) return@forEachIndexed
        val a = at(l.x1, l.y1)
        val b = a + (at(l.x2, l.y2) - a) * part
        drawLine(Color.Black.copy(alpha = 0.3f * alpha), a, b, 4.dp.toPx(), StrokeCap.Round)
        drawLine(Paper.copy(alpha = 0.9f * alpha), a, b, 2.dp.toPx(), StrokeCap.Round)
    }
}

/** Die Wasserwaage kommt nur, wenn sie etwas zu sagen hat. Beim Führen stünde sie dem Weg zum Rahmen im Weg. */
internal fun levelShown(ui: CameraUi) = when {
    ui.ghost != null -> abs(ui.view.rollDegrees) > 1.5f
    ui.view.phase == Phase.IDLE || ui.view.phase == Phase.STEADY -> true
    ui.view.phase == Phase.READY -> abs(ui.view.rollDegrees) > 1f
    else -> ui.view.hint == Hint.STRAIGHTEN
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

/** Wo der Ausschnitt gerade liegt, schon im gewählten Format. */
private fun DrawScope.target(ui: CameraUi, inside: Rect): Rect {
    val v = ui.view
    val c = Offset(center.x * (1 + v.x), center.y * (1 + v.y))
    // Beim Erscheinen gleitet der Rahmen von etwas größer auf seine Größe
    val s = v.size * (1f + 0.35f * (1 - v.appear))
    return Rect(c - Offset(inside.width * s / 2, inside.height * s / 2), Size(inside.width * s, inside.height * s))
}

/** Feine Linie rundum, kräftige Ecken: gut zu sehen, ohne viel vom Bild zu verdecken. */
private fun DrawScope.frameBox(topLeft: Offset, s: Size, alpha: Float, color: Color) {
    val r = CornerRadius(4.dp.toPx())
    drawRoundRect(Color.Black.copy(alpha = 0.3f * alpha), topLeft, s, r, Stroke(4.dp.toPx()))
    drawRoundRect(color.copy(alpha = alpha), topLeft, s, r, Stroke(1.5.dp.toPx()))
    val arm = min(24.dp.toPx(), min(s.width, s.height) * 0.28f)
    val b = Rect(topLeft, s)
    val corners = Path().apply {
        for ((x, dx) in listOf(b.left to arm, b.right to -arm)) for ((y, dy) in listOf(b.top to arm, b.bottom to -arm)) {
            moveTo(x + dx, y); lineTo(x, y); lineTo(x, y + dy)
        }
    }
    drawPath(corners, color.copy(alpha = alpha), style = Stroke(4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Ein Zeichen für jede Lage: suchen = Lichtstreifen, führen = Punkt in den Ring bringen, fertig = grüner Rahmen und sonst nichts. */
private fun DrawScope.guide(ui: CameraUi, inside: Rect, measurer: TextMeasurer, dash: Float, sweep: Float) {
    val v = ui.view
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
    if (v.phase == Phase.READY) {
        val i = 6.dp.toPx()
        val r = Rect(inside.left + i, inside.top + i, inside.right - i, inside.bottom - i)
        handStroke(handFrame(r, 5.dp.toPx()), 1f, Green, 4.5.dp)
        return
    }

    val box = target(ui, inside)
    // Kurz bevor der Rahmen das Bild füllt, tritt er zurück; Punkt und Ring bleiben bis zum Schluss
    val a = v.appear * (1 - ((v.size - 0.8f) / 0.18f).coerceIn(0f, 1f))
    if (a > 0f) {
        // Alles außerhalb etwas dunkler: So sieht man das spätere Foto schon jetzt
        clipRect(box.left, box.top, box.right, box.bottom, ClipOp.Difference) { drawRect(Color.Black.copy(alpha = 0.38f * a), inside.topLeft, inside.size) }
        frameBox(box.topLeft, box.size, a, Yellow)
        if (box.center in inside) {
            val t = measurer.measure(ui.name ?: motifText(ui.motif), Label.copy(color = Yellow.copy(alpha = a)))
            val pad = 6.dp.toPx()
            // Unter dem Rahmen, wenn dort noch Platz ist
            val below = box.bottom + 8.dp.toPx()
            val y = if (below > size.height - 34.dp.toPx()) max(pad, box.top - 30.dp.toPx()) else below
            val p = Offset((box.center.x - t.size.width / 2).coerceIn(2 * pad, max(2 * pad, size.width - t.size.width - 2 * pad)), y)
            drawRoundRect(Ink.copy(alpha = 0.78f * a), p - Offset(pad, pad / 2), Size(t.size.width + 2 * pad, t.size.height + pad), CornerRadius(pad))
            drawText(t, topLeft = p)
        }
    }

    // Der weiße Punkt in der Mitte muss in den Ring. Liegt das Ziel außerhalb, wartet der Ring am Bildrand
    val edge = 22.dp.toPx()
    val ring = Offset(box.center.x.coerceIn(edge, size.width - edge), box.center.y.coerceIn(edge, size.height - edge))
    val way = ring - center
    val far = way.getDistance()
    val radius = 11.dp.toPx()
    drawCircle(Color.Black.copy(alpha = 0.35f * v.appear), radius, ring, style = Stroke(4.5.dp.toPx()))
    drawCircle(Yellow.copy(alpha = v.appear), radius, ring, style = Stroke(2.5.dp.toPx()))
    val gap = 13.dp.toPx()
    val from = 12.dp.toPx()
    val to = far - radius - 5.dp.toPx()
    var d = from + dash * gap
    while (d < to) {
        // An beiden Enden sanft ein- und ausblenden, dann ruckelt nichts
        val soft = min(1f, min(d - from, to - d) / gap)
        val p = center + way / far * d
        drawCircle(Color.Black.copy(alpha = 0.3f * soft * v.appear), 3.5.dp.toPx(), p)
        drawCircle(Yellow.copy(alpha = soft * v.appear), 2.2.dp.toPx(), p)
        d += gap
    }
    drawCircle(Color.Black.copy(alpha = 0.35f * v.appear), 6.5.dp.toPx(), center)
    drawCircle(Paper.copy(alpha = v.appear), 5.dp.toPx(), center)
}
