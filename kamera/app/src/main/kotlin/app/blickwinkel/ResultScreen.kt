package app.blickwinkel

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FilterBAndW
import androidx.compose.material.icons.rounded.FilterFrames
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as Pen
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.Air
import app.blickwinkel.composer.Bystanders
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Knob
import app.blickwinkel.composer.Leveling
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mix
import app.blickwinkel.composer.MixColor
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Stroke
import app.blickwinkel.composer.Tune
import app.blickwinkel.composer.curveAt
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Tab(val title: String, val icon: ImageVector) {
    READY("Ideen", Icons.Rounded.Lightbulb), LOOK("Filter", Icons.Rounded.FilterBAndW), LIGHT("Licht", Icons.Rounded.WbSunny), COLOR("Farbe", Icons.Rounded.Palette),
    EFFECT("Effekte", Icons.Rounded.Grain), CROP("Schnitt", Icons.Rounded.Crop), CLEAN("Putzen", Icons.Rounded.AutoFixHigh), BORDER("Rahmen", Icons.Rounded.FilterFrames)
}

/** Filter aus eigenen Bildern: mit Vorschau, einen neuen holen, einen löschen. */
class OwnFilters(val all: List<Pair<OwnFilter, Bitmap?>> = emptyList(), val busy: Boolean = false, val add: () -> Unit = {}, val remove: (OwnFilter) -> Unit = {})

/** Störendes wegmalen. [photo]: das ganze Foto ohne Filter, schon Geputztes ist weg. [spots]: wie viele Stellen schon geputzt sind. */
class Wiping(
    val photo: Bitmap? = null, val busy: Boolean = false, val spots: Int = 0, val wipe: (List<Stroke>) -> Unit = {}, val undo: () -> Unit = {},
    /** Leute im Hintergrund, Lage im ganzen Foto; ein Tipp putzt sie weg. */
    val people: List<Frame> = emptyList(),
    /** Wird aufgerufen, sobald man das Werkzeug öffnet; erst dann lohnt es sich, nach Leuten zu suchen. */
    val open: () -> Unit = {},
)

/** Im fertigen Foto weitere Ausschnitte suchen. [start] = null: Es wurde schon gesucht. */
class Hunt(val busy: Boolean = false, val start: (() -> Unit)? = null)

class ResultActions(
    val back: () -> Unit = {},
    val save: () -> Unit = {},
    val share: () -> Unit = {},
    val instagram: () -> Unit = {},
    /** null = hier lässt sich nichts löschen. */
    val delete: (() -> Unit)? = null,
    val imported: Boolean = false,
    /** Auf diese Stelle im Foto scharfstellen; null = ohne Tiefenkarte gibt es keine Unschärfe. */
    val focus: ((Float, Float) -> Unit)? = null,
    /** Gibt es ein Motiv, das allein farbig bleiben kann? */
    val splash: Boolean = false,
    /** So viel Grad Aufrichten passt zu diesem Foto; null = nichts zu tun oder unbekannt. */
    val lean: Float? = null,
    val own: OwnFilters = OwnFilters(),
    val wiping: Wiping = Wiping(),
    val hunt: Hunt = Hunt(),
    val video: () -> Unit = {},
    val caption: () -> Unit = {},
    val carousel: () -> Unit = {},
    val double: () -> Unit = {},
)

/** Fertiges Foto: Filter, eigene Regler, Zuschnitt und Rahmen. Das Original liegt schon in der Galerie und bleibt, wie es ist. */
@Composable
fun ResultScreen(
    photo: Bitmap?,
    /** Dasselbe Foto ohne Filter, gleich groß und gleich zugeschnitten; null = noch nicht gerechnet. */
    before: Bitmap?,
    previews: Map<Look, Bitmap>,
    /** Fertige Versionen mit Vorschaubild; null = wird noch gerechnet. */
    ready: List<Pair<Proposal, Bitmap>>?,
    edit: Edit,
    canStraighten: Boolean,
    busy: Boolean,
    /** Kurzer Hinweis über dem Foto. */
    note: String?,
    onEdit: (Edit) -> Unit,
    actions: ResultActions,
) {
    var tab by remember { mutableStateOf(Tab.READY) }
    var asked by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var lens by remember { mutableStateOf(true) }
    var brush by remember { mutableFloatStateOf(0.35f) }
    val focusing = tab == Tab.EFFECT && lens && actions.focus != null
    val done = !busy && photo != null
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", onClick = actions.back)
            Text(if (tab == Tab.CROP) "Ziehen und zoomen" else if (tab == Tab.CLEAN) "Mit zwei Fingern näher ran" else if (focusing) "Tipp an, was scharf sein soll" else note.orEmpty(), Modifier.weight(1f).padding(horizontal = 4.dp), style = Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            WordButton(Icons.Rounded.Dashboard, "Mehr daraus", menu = true) { if (done) more = true }
            if (actions.delete != null) IconButton(Icons.Rounded.DeleteOutline, "Löschen") { asked = true }
        }
        if (tab == Tab.CLEAN) WipeArea(actions.wiping, brushSize(brush), Modifier.weight(1f))
        else PhotoArea(photo, before, edit, tab == Tab.CROP, actions.focus.takeIf { focusing }, onEdit, Modifier.weight(1f))
        Column(Modifier.fillMaxWidth().height(166.dp), Arrangement.Center) {
            when (tab) {
                Tab.READY -> Ready(ready, actions.hunt, edit, onEdit)
                Tab.LOOK -> Looks(previews, actions.own, edit, onEdit)
                Tab.LIGHT -> Knobs(listOf(Knob.Group.LIGHT), listOf("Kurve"), edit, onEdit)
                Tab.COLOR -> Knobs(listOf(Knob.Group.COLOR), listOf("Mischer", "Einfärben"), edit, onEdit)
                Tab.EFFECT -> Effects(actions.focus != null, actions.splash, lens, { lens = it }, edit, onEdit)
                Tab.CROP -> Crop(edit, canStraighten, actions.lean, onEdit)
                Tab.CLEAN -> Clean(actions.wiping, brush) { brush = it }
                Tab.BORDER -> Borders(edit, onEdit)
            }
        }
        // Acht Werkzeuge, alle immer zu sehen
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp).height(54.dp)) {
            Tab.entries.forEach { t ->
                val on = t == tab
                Column(Modifier.weight(1f).fillMaxHeight().clip(Corner).selectable(on, role = Role.Tab) { tab = t }, Arrangement.Center, Alignment.CenterHorizontally) {
                    Icon(t.icon, null, tint = if (on) Yellow else Paper, modifier = Modifier.size(22.dp))
                    Text(t.title, Modifier.padding(top = 3.dp), style = Small, color = if (on) Yellow else Paper, maxLines = 1, softWrap = false)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
            val m = Modifier.weight(1f)
            ActionButton("Speichern", m, enabled = done, onClick = actions.save)
            ActionButton("Teilen", m, enabled = done, onClick = actions.share)
            ActionButton("Instagram", m, strong = true, enabled = done, onClick = actions.instagram)
        }
    }
    if (more) MoreDialog(actions) { more = false }
    if (asked) actions.delete?.let { DeleteDialog(actions.imported, { asked = false }, it) }
}

/** Was man aus dem fertigen Foto noch machen kann. */
@Composable
private fun MoreDialog(actions: ResultActions, onClose: () -> Unit) = AlertDialog(
    onClose, confirmButton = { QuietButton("Schließen", onClick = onClose) }, title = { Text("Mehr daraus machen") }, containerColor = Panel, shape = Corner,
    text = {
        Column {
            @Composable
            fun line(icon: ImageVector, title: String, text: String, act: () -> Unit) = Row(
                Modifier.fillMaxWidth().clip(Corner).clickable { onClose(); act() }.padding(vertical = 11.dp, horizontal = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
            ) {
                Icon(icon, null, tint = Yellow, modifier = Modifier.size(28.dp))
                Column {
                    Text(title, style = Label, fontSize = 17.sp, color = Paper)
                    Text(text, style = Small, color = Soft)
                }
            }
            line(Icons.Rounded.Title, "Schrift dahinter", "Ein Wort, das hinter deinem Motiv steht", actions.caption)
            line(Icons.Rounded.Layers, "Doppelbelichtung", "Ein zweites Foto in der Silhouette", actions.double)
            line(Icons.Rounded.ViewCarousel, "Karussell", "Ein Foto auf mehreren Seiten zum Wischen", actions.carousel)
            line(Icons.Rounded.Movie, "Video", "Ausschnitt finden oder 3D-Bewegung", actions.video)
        }
    },
)

@Composable
private fun PhotoArea(photo: Bitmap?, before: Bitmap?, edit: Edit, cropping: Boolean, focus: ((Float, Float) -> Unit)?, onEdit: (Edit) -> Unit, modifier: Modifier) {
    var split by remember { mutableFloatStateOf(0.5f) }
    val now by rememberUpdatedState(edit)
    val change by rememberUpdatedState(onEdit)
    Box(
        modifier.fillMaxWidth().padding(horizontal = 12.dp).pointerInput(cropping) {
            if (cropping) detectTransformGestures { _, pan, zoom, _ ->
                val e = now
                change(
                    e.copy(
                        cropZoom = (e.cropZoom * zoom).coerceIn(1f, Edit.MAX_CROP_ZOOM),
                        cropX = (e.cropX - 2.5f * pan.x / size.width).coerceIn(-1f, 1f),
                        cropY = (e.cropY - 2.5f * pan.y / size.height).coerceIn(-1f, 1f),
                    ),
                )
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        // Ohne Filter und Regler gibt es nichts zu vergleichen
        val changed = !edit.plain || !edit.tune.neutral || edit.blur > 0f
        if (photo == null) CircularProgressIndicator(color = Yellow)
        else if (focus != null) FocusPicker(photo, focus)
        else if (before != null && changed && !cropping) Compare(before, photo, split) { split = it }
        else Image(photo.asImageBitmap(), "Dein Foto", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

/** Das Foto zum Antippen; ein Stiftrahmen zeigt kurz, worauf scharfgestellt wird. */
@Composable
private fun FocusPicker(photo: Bitmap, focus: (Float, Float) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
    val s = minOf(maxWidth / photo.width.toFloat(), maxHeight / photo.height.toFloat())
    val pick by rememberUpdatedState(focus)
    var at by remember { mutableStateOf<Offset?>(null) }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(at) {
        if (at == null) return@LaunchedEffect
        fade.snapTo(1f)
        fade.animateTo(0f, tween(500, delayMillis = 900))
    }
    Box(
        Modifier.size(s * photo.width.toFloat(), s * photo.height.toFloat()).clip(FrameCorner).semantics { contentDescription = "Schärfe setzen" }.pointerInput(Unit) {
            detectTapGestures {
                at = it
                pick(it.x / size.width, it.y / size.height)
            }
        }.drawWithContent {
            drawContent()
            val r = 30.dp.toPx()
            at?.let { if (fade.value > 0f) handStroke(handFrame(Rect(it, r), 2.dp.toPx()), 1f, Yellow.copy(alpha = fade.value), 2.5.dp) }
        },
    ) { Image(photo.asImageBitmap(), "Dein Foto", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
}

/** Pinseldicke auf dem Bildschirm. */
private fun brushSize(v: Float) = (7 + 33 * v).dp

/** Das ganze Foto zum Drübermalen: ein Finger malt, zwei Finger zoomen und schieben. Loslassen putzt. */
@Composable
private fun WipeArea(w: Wiping, brush: Dp, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 12.dp).clipToBounds(), Alignment.Center) {
    val photo = w.photo
    LaunchedEffect(Unit) { w.open() }
    if (photo == null) {
        CircularProgressIndicator(color = Yellow)
        return@BoxWithConstraints
    }
    val fit = minOf(maxWidth / photo.width.toFloat(), maxHeight / photo.height.toFloat())
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    // Der Strich bleibt stehen, bis die Stelle geputzt ist
    val path = remember { mutableStateListOf<Offset>() }
    val now by rememberUpdatedState(w)
    val radius by rememberUpdatedState(with(LocalDensity.current) { brush.toPx() } / 2)
    LaunchedEffect(w.busy, photo) { if (!w.busy) path.clear() }
    Box(
        Modifier.size(fit * photo.width.toFloat(), fit * photo.height.toFloat()).semantics { contentDescription = "Wegmalen" }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var two = false
                val busy = now.busy
                fun at(p: Offset) = Offset(size.width / 2f, size.height / 2f).let { m -> (p - m - shift) / zoom + m }
                if (!busy) {
                    path.clear()
                    path += at(down.position)
                }
                while (true) {
                    val e = awaitPointerEvent()
                    val fingers = e.changes.count { it.pressed }
                    if (fingers > 1) {
                        // Zwei Finger: doch kein Strich
                        if (!two && !busy) path.clear()
                        two = true
                        val m = Offset(size.width / 2f, size.height / 2f)
                        val z = (zoom * e.calculateZoom()).coerceIn(1f, 6f)
                        val c = e.calculateCentroid(useCurrent = false) - m
                        val moved = c + e.calculatePan() - (c - shift) * (z / zoom)
                        zoom = z
                        shift = Offset(moved.x.coerceIn(-m.x * (z - 1), m.x * (z - 1)), moved.y.coerceIn(-m.y * (z - 1), m.y * (z - 1)))
                    } else if (!two && !busy) e.changes.firstOrNull { it.id == down.id }?.let { path += at(it.position) }
                    e.changes.forEach { it.consume() }
                    if (fingers == 0) break
                }
                if (two || busy || path.isEmpty()) return@awaitEachGesture
                // Kurz auf jemanden getippt: ganz weg mit ihm
                val tap = path.all { (it - path[0]).getDistance() * zoom < viewConfiguration.touchSlop }
                val x = path[0].x / size.width
                val y = path[0].y / size.height
                val who = if (tap) now.people.filter { x in it.left..it.right && y in it.top..it.bottom }.minByOrNull { it.area } else null
                now.wipe(listOf(if (who != null) Bystanders.stroke(who, size.width / size.height.toFloat()) else Stroke(path.map { it.x / size.width to it.y / size.height }, radius / zoom / size.width)))
            }
        },
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y }) {
            Image(photo.asImageBitmap(), "Dein Foto", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Canvas(Modifier.fillMaxSize()) {
                if (!w.busy) for (p in w.people) {
                    val r = Rect(p.left * size.width, p.top * size.height, p.right * size.width, p.bottom * size.height).inflate(3.dp.toPx() / zoom)
                    drawPath(handFrame(r, 2.dp.toPx() / zoom), Yellow, style = Pen(2.dp.toPx() / zoom, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                if (path.isEmpty()) return@Canvas
                val line = Path().apply { path.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
                // Ein einzelner Tipp ist auch ein Strich
                if (path.size == 1) line.lineTo(path[0].x + 0.1f, path[0].y)
                drawPath(line, Yellow, 0.55f, Pen(2 * radius / zoom, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        if (w.busy) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Paper)
    }
}

@Composable
private fun Clean(w: Wiping, brush: Float, onBrush: (Float) -> Unit) {
    Text(
        if (w.busy) "Ich male die Stelle neu …" else if (w.people.isNotEmpty()) "Tipp an, wer weg soll. Alles andere übermalst du." else if (w.spots == 0) "Mal über das, was stört. Beim Loslassen ist es weg." else "Weg ist es. Den Filter siehst du in den anderen Werkzeugen.",
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), style = Label, color = Soft,
    )
    KnobSlider("Pinsel", brush, false, onChange = onBrush)
    // Der Platz bleibt frei, damit nichts springt
    Row(Modifier.height(48.dp).padding(horizontal = 4.dp)) {
        if (w.busy) return@Row
        val shape = w.photo?.let { it.width / it.height.toFloat() }
        if (w.people.size > 1 && shape != null) QuietButton("Alle ${w.people.size} weg", color = Yellow) { w.wipe(w.people.map { Bystanders.stroke(it, shape) }) }
        if (w.spots > 0) QuietButton("Letzten Strich zurück", color = Yellow, onClick = w.undo)
    }
}

/** Unschärfe und alles, was alte Filme ausmacht. */
@Composable
private fun Effects(canBlur: Boolean, canSplash: Boolean, lens: Boolean, onLens: (Boolean) -> Unit, edit: Edit, onEdit: (Edit) -> Unit) {
    val knobs = Knob.entries.filter { it.group == Knob.Group.EFFECT }
    var knob by remember { mutableStateOf(knobs.first()) }
    /** Nebel, Schnee, Strahlen oder „Nur Motiv farbig“; null = einer der Regler. */
    var air by remember { mutableStateOf<Air?>(null) }
    var splashing by remember { mutableStateOf(false) }
    val blurring = lens && canBlur
    fun open(a: Air? = null, splash: Boolean = false) {
        air = a
        splashing = splash
        onLens(false)
    }
    Chips {
        if (canBlur) Option("Unschärfe", blurring, edit.blur > 0f) { onLens(true) }
        // Antippen zeigt gleich, was passiert; mit dem Regler oder der Prozentzahl geht es wieder weg
        if (canBlur) Air.entries.forEach { a ->
            Option(a.title, a == air && !blurring, edit.air == a) {
                open(a)
                if (edit.air != a) onEdit(edit.weather(a, 0.6f))
            }
        }
        if (canSplash) Option("Nur Motiv farbig", splashing && !blurring, edit.splash > 0f) {
            open(splash = true)
            if (edit.splash == 0f) onEdit(edit.copy(splash = 1f))
        }
        knobs.forEach { k -> Option(k.title, k == knob && !blurring && air == null && !splashing, edit.tune[k] != 0f) { knob = k; open() } }
    }
    val a = air
    if (blurring) KnobSlider("Unschärfe", edit.blur, false) { onEdit(edit.copy(blur = it)) }
    else if (a != null) KnobSlider("Stärke", if (edit.air == a) edit.airAmount else 0f, false) { onEdit(edit.weather(a, it)) }
    else if (splashing) KnobSlider("Stärke", edit.splash, false) { onEdit(edit.copy(splash = it)) }
    else KnobSlider(knob.title, edit.tune[knob], knob.signed) { onEdit(edit.copy(tune = edit.tune.with(knob, it))) }
}

@Composable
private fun Chips(content: @Composable () -> Unit) = OptionRow(Modifier.padding(vertical = 5.dp), content)

@Composable
private fun KnobSlider(label: String, value: Float, signed: Boolean, enabled: Boolean = true, flat: Boolean = false, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().height(if (flat) 27.dp else 44.dp).padding(start = 16.dp, end = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(label, Modifier.width(80.dp), style = Label, maxLines = 1, softWrap = false)
        Scale(value, onChange, label, Modifier.weight(1f), if (signed) -1f..1f else 0f..1f, if (signed) 0.5f else 0f, enabled)
        // Antippen setzt zurück
        Text(
            percentText(value, signed), Modifier.width(44.dp).clip(Corner).clickable(onClickLabel = "Zurücksetzen") { onChange(0f) }.padding(vertical = if (flat) 2.dp else 10.dp, horizontal = 4.dp), style = Label, textAlign = TextAlign.End,
        )
    }
}

/** Versionen nebeneinander: antippen, fertig. Auto steht immer vorne; [ready] beginnt mit der Empfehlung, die trägt „Tipp“. */
@Composable
private fun Ready(ready: List<Pair<Proposal, Bitmap>>?, hunt: Hunt, edit: Edit, onEdit: (Edit) -> Unit) {
    when {
        ready == null -> Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Yellow)
            Text("Ich mache dir fertige Versionen …", style = Label, color = Soft)
        }
        ready.isEmpty() -> Text("Hier gibt es gerade keine Vorschläge. Schau bei „Filter“.", Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center)
        else -> Pictures {
            val best = ready.first().first
            @Composable
            fun search() = hunt.start?.let { start -> Tile(Icons.Rounded.ImageSearch, "Im Foto suchen", "Weitere Ausschnitte in diesem Foto suchen", Modifier.size(84.dp, 112.dp), hunt.busy, start) }
            // Funde stehen direkt hinter Auto, sonst sieht man sie nicht
            ready.sortedByDescending { (p, _) -> if (p.find != null) 1 else if (p.look == Look.AUTO && !p.model) 2 else 0 }.forEachIndexed { i, (p, image) ->
                if (i == 1) search()
                Picture(image, p.find?.let { it.name ?: motifText(it.motif) } ?: if (p.model) "Vorbild" else if (p.blur > 0f) "Tiefe" else p.look.title, edit.matches(p), Modifier.size(84.dp, 112.dp), if (p.find != null) "Fund" else "Tipp".takeIf { p == best }, "Version wählen") { onEdit(edit.with(p)) }
            }
        }
    }
}

/** Ein Knopf in derselben Form wie die Bilder daneben. */
@Composable
private fun Tile(icon: ImageVector, title: String, label: String, size: Modifier, busy: Boolean, onClick: () -> Unit) =
    Column(Modifier.clip(Corner).clickable(enabled = !busy, onClickLabel = label, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(size.padding(4.dp).background(Panel), Alignment.Center) {
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = Yellow) else Icon(icon, null, Modifier.size(28.dp), tint = Yellow)
        }
        Text(title, Modifier.padding(top = 2.dp, bottom = 4.dp), style = Label, color = Yellow, maxLines = 1)
    }

@Composable
private fun Pictures(content: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { content() }

/** Kleines Bild mit Namen; das gewählte ist mit dem Stift umrandet. */
@Composable
internal fun Picture(image: Bitmap?, title: String, on: Boolean, size: Modifier, tag: String? = null, label: String, onClick: () -> Unit) =
    Column(Modifier.clip(Corner).selectable(on, onClick = onClick).semantics { onClick(label, null) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(size.marked(on).padding(4.dp).background(Panel)) {
            image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (tag != null) Text(tag, Modifier.align(Alignment.TopStart).padding(5.dp).background(Yellow, FrameCorner).padding(horizontal = 6.dp, vertical = 1.dp), style = Small, color = Ink)
        }
        Text(title, Modifier.padding(top = 2.dp, bottom = 4.dp), style = Label, color = if (on) Yellow else Paper, maxLines = 1)
    }

@Composable
private fun Looks(previews: Map<Look, Bitmap>, own: OwnFilters, edit: Edit, onEdit: (Edit) -> Unit) {
    var asked by remember { mutableStateOf<OwnFilter?>(null) }
    val size = Modifier.size(70.dp, 90.dp)
    @Composable
    fun one(l: Look) = Picture(previews[l], l.title, l == edit.look && edit.palette == null, size, label = "Filter wählen") { onEdit(edit.use(l)) }
    Pictures {
        one(Look.AUTO)
        // Farben von irgendeinem Bild holen, das einem gefällt
        Tile(Icons.Rounded.AddPhotoAlternate, "Aus Bild", "Bild aussuchen, dessen Farben du haben willst", size, own.busy, own.add)
        own.all.forEach { (f, image) ->
            val on = edit.palette == f.palette
            Picture(image, f.name, on, size, label = if (on) "Filter löschen" else "Filter wählen") { if (on) asked = f else onEdit(edit.use(f.palette)) }
        }
        Look.entries.forEach { if (it != Look.AUTO) one(it) }
    }
    KnobSlider("Stärke", edit.amount, false, !edit.plain) { onEdit(edit.copy(amount = it)) }
    asked?.let { f ->
        AlertDialog(
            { asked = null }, confirmButton = { QuietButton("Löschen", color = Red) { asked = null; own.remove(f) } }, dismissButton = { QuietButton("Behalten") { asked = null } },
            title = { Text("„${f.name}“ löschen?") }, text = { Text("Fotos, die ihn schon benutzen, bleiben, wie sie sind.") }, containerColor = Panel, shape = Corner,
        )
    }
}

/** Oben ein Regler auswählen, darunter ziehen. [extra]: eigene Werkzeuge neben den einfachen Reglern. */
@Composable
private fun Knobs(groups: List<Knob.Group>, extra: List<String>, edit: Edit, onEdit: (Edit) -> Unit) {
    val knobs = Knob.entries.filter { it.group in groups }
    var knob by remember(groups) { mutableStateOf<Knob?>(knobs.first()) }
    var tool by remember(groups) { mutableStateOf<String?>(null) }
    val t = edit.tune
    fun set(n: Tune) = onEdit(edit.copy(tune = n))
    Chips {
        knobs.forEach { k -> Option(k.title, k == knob, t[k] != 0f) { knob = k; tool = null } }
        extra.forEach { x ->
            val used = when (x) {
                "Kurve" -> t.curve != Tune.FLAT
                "Mischer" -> t.mix.isNotEmpty()
                else -> t[Knob.SHADOW_COLOR] != 0f || t[Knob.LIGHT_COLOR] != 0f
            }
            Option(x, x == tool, used) { tool = x; knob = null }
        }
    }
    knob?.let { k -> KnobSlider(k.title, t[k], k.signed) { set(t.with(k, it)) } }
    when (tool) {
        "Kurve" -> Curve(t.curve) { set(t.copy(curve = it)) }
        "Mischer" -> Mixer(t, ::set)
        "Einfärben" -> Split(t, ::set)
    }
}

/** Gradationskurve mit fünf Punkten; der nächste Punkt folgt dem Finger. Doppelt tippen setzt zurück. */
@Composable
private fun Curve(points: List<Float>, onChange: (List<Float>) -> Unit) {
    val now by rememberUpdatedState(points)
    val change by rememberUpdatedState(onChange)
    Canvas(
        Modifier.fillMaxWidth().height(112.dp).padding(horizontal = 24.dp).semantics { contentDescription = "Kurve" }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val i = (down.position.x / size.width * 4).roundToInt().coerceIn(0, 4)
                    while (true) {
                        val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        val y = (1 - e.position.y / size.height).coerceIn(0f, 1f)
                        if (abs(e.position.y - down.position.y) > viewConfiguration.touchSlop / 2) {
                            // Punkte bleiben der Reihe nach, sonst kippt das Bild ins Negative
                            val lo = if (i > 0) now[i - 1] else 0f
                            val hi = if (i < 4) now[i + 1] else 1f
                            change(now.toMutableList().also { it[i] = y.coerceIn(lo, hi) })
                        }
                        e.consume()
                        if (!e.pressed) break
                    }
                }
            },
    ) {
        drawRect(Panel)
        for (i in 1..3) {
            val c = Paper.copy(alpha = 0.10f)
            drawLine(c, Offset(size.width * i / 4, 0f), Offset(size.width * i / 4, size.height))
            drawLine(c, Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4))
        }
        val path = Path()
        for (i in 0..80) {
            val p = Offset(size.width * i / 80, size.height * (1 - curveAt(points, i / 80f)))
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        drawPath(path, Yellow, style = Pen(2.5.dp.toPx(), cap = StrokeCap.Round))
        points.forEachIndexed { i, y -> drawCircle(Paper, 6.dp.toPx(), Offset(size.width * i / 4, size.height * (1 - y))) }
    }
}

private fun swatch(c: MixColor) = when (c) {
    MixColor.RED -> Color(0xFFE5483B)
    MixColor.ORANGE -> Color(0xFFF0903A)
    MixColor.YELLOW -> Color(0xFFF2CF3B)
    MixColor.GREEN -> Color(0xFF57B85A)
    MixColor.AQUA -> Color(0xFF35BFB8)
    MixColor.BLUE -> Color(0xFF3F86E8)
    MixColor.PURPLE -> Color(0xFF9560E0)
    MixColor.PINK -> Color(0xFFE75A9E)
}

@Composable
private fun Mixer(t: Tune, set: (Tune) -> Unit) {
    var color by remember { mutableStateOf(MixColor.ORANGE) }
    val m = t.mix[color] ?: Mix()
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.SpaceBetween) {
        MixColor.entries.forEach { c ->
            Box(
                Modifier.size(34.dp).clip(CircleShape).border(2.dp, if (c == color) Paper else Color.Transparent, CircleShape).padding(5.dp).clip(CircleShape)
                    .background(swatch(c)).clickable(onClickLabel = c.title) { color = c }.semantics { contentDescription = c.title },
                Alignment.Center,
            ) { if (c in t.mix) Box(Modifier.size(6.dp).background(Color.Black, CircleShape)) }
        }
    }
    Column {
        KnobSlider("Farbton", m.hue, true, flat = true) { set(t.with(color, m.copy(hue = it))) }
        KnobSlider("Sättigung", m.saturation, true, flat = true) { set(t.with(color, m.copy(saturation = it))) }
        KnobSlider("Helligkeit", m.light, true, flat = true) { set(t.with(color, m.copy(light = it))) }
    }
}

/** Schatten und Lichter getrennt einfärben: links der Farbton, darunter die Stärke. */
@Composable
private fun Split(t: Tune, set: (Tune) -> Unit) {
    var lights by remember { mutableStateOf(false) }
    val hue = if (lights) Knob.LIGHT_HUE else Knob.SHADOW_HUE
    val strength = if (lights) Knob.LIGHT_COLOR else Knob.SHADOW_COLOR
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        listOf(false to "Schatten", true to "Lichter").forEach { (v, title) ->
            Option(title, v == lights) { lights = v }
        }
    }
    KnobSlider("Farbton", t[hue], false) { set(t.with(hue, it)) }
    KnobSlider("Stärke", t[strength], false) { set(t.with(strength, it)) }
}

@Composable
private fun Crop(edit: Edit, canStraighten: Boolean, lean: Float?, onEdit: (Edit) -> Unit) {
    Chips {
        Option("Ganz", edit.format == null) { onEdit(edit.copy(format = null, cropX = 0f, cropY = 0f, cropZoom = 1f)) }
        Format.entries.forEach { f -> Option(f.title, f == edit.format) { onEdit(edit.copy(format = f)) } }
    }
    Chips {
        if (canStraighten) Option("Gerade", edit.straight) { onEdit(edit.copy(straight = !edit.straight)) }
        if (lean != null) Option("Linien senkrecht", edit.lifted(lean) == lean) { onEdit(edit.copy(upright = if (edit.lifted(lean) == lean) 0f else lean)) }
        // Nach dem Spiegeln läuft die Drehung andersherum
        Option("Drehen", edit.turns != 0) { onEdit(edit.copy(turns = Math.floorMod(edit.turns + (if (edit.flip) -1 else 1), 4))) }
        Option("Spiegeln", edit.flip) { onEdit(edit.copy(flip = !edit.flip)) }
        Option("Alles auf Anfang", false) { onEdit(Edit(mood = edit.mood)) }
    }
    KnobSlider("Aufrichten", edit.lifted(lean) / Leveling.MAX_PITCH, true) { onEdit(edit.copy(upright = it * Leveling.MAX_PITCH)) }
}

@Composable
private fun Borders(edit: Edit, onEdit: (Edit) -> Unit) {
    Chips { Border.entries.forEach { b -> Option(b.title, b == edit.border) { onEdit(edit.copy(border = b)) } } }
    Chips { Option("Datum aufs Foto", edit.stamp) { onEdit(edit.copy(stamp = !edit.stamp)) } }
}
