package app.blickwinkel

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FilterBAndW
import androidx.compose.material.icons.rounded.FilterFrames
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as Pen
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.Bystanders
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Knob
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Stroke
import app.blickwinkel.composer.Zone
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private enum class Tab(val title: String, val icon: ImageVector) {
    READY("Ideen", Icons.Rounded.Lightbulb), LOOK("Filter", Icons.Rounded.FilterBAndW), TUNE("Regler", Icons.Rounded.Tune), CROP("Zuschnitt", Icons.Rounded.Crop),
    CLEAN("Putzen", Icons.Rounded.AutoFixHigh), EFFECT("Effekte", Icons.Rounded.Grain), BORDER("Rahmen", Icons.Rounded.FilterFrames)
}

/** Was gerade läuft; das Wort steht so lange auf dem gedrückten Knopf. */
enum class Doing(val text: String) { SAVE("Speichert …"), SHARE("Macht fertig …"), INSTAGRAM("Macht fertig …") }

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
    val doing: Doing? = null,
    /** null = nichts zurückzunehmen. */
    val undo: (() -> Unit)? = null,
    val redo: (() -> Unit)? = null,
    /** null = hier lässt sich nichts löschen. */
    val delete: (() -> Unit)? = null,
    val imported: Boolean = false,
    /** Auf diese Stelle im Foto scharfstellen; null = ohne Tiefenkarte gibt es keine Unschärfe. */
    val focus: ((Float, Float) -> Unit)? = null,
    /** Gibt es ein Motiv, das allein farbig bleiben kann? */
    val splash: Boolean = false,
    /** So viel Grad Aufrichten passt zu diesem Foto; null = nichts zu tun oder unbekannt. */
    val lean: Float? = null,
    /** Welche Bereiche sich einzeln einstellen lassen. */
    val zones: List<Zone> = emptyList(),
    val own: OwnFilters = OwnFilters(),
    val wiping: Wiping = Wiping(),
    val hunt: Hunt = Hunt(),
    val video: () -> Unit = {},
    val caption: () -> Unit = {},
    val carousel: () -> Unit = {},
    val double: () -> Unit = {},
    /** Der Hinweis zum Filter war lange genug zu lesen. */
    val told: () -> Unit = {},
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
    val wiper = remember { Wiper() }
    val focusing = tab == Tab.EFFECT && lens && actions.focus != null
    val done = !busy && photo != null
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", onClick = actions.back)
            StepButton(Icons.AutoMirrored.Rounded.Undo, "Rückgängig", actions.undo)
            StepButton(Icons.AutoMirrored.Rounded.Redo, "Wiederholen", actions.redo)
            Spacer(Modifier.weight(1f))
            WordButton(Icons.Rounded.Dashboard, "Mehr daraus", menu = true) { if (done) more = true }
            if (actions.delete != null) IconButton(Icons.Rounded.DeleteOutline, "Löschen") { asked = true }
        }
        // Quer geschnitten passt es ohnehin in keine Story, dann liegt auch nichts darüber
        val story = tab == Tab.CROP && edit.format == Format.STORY && edit.border == Border.NONE && photo != null && photo.height > photo.width
        val hint = when {
            story -> "Oben und unten liegt bei Instagram Text darüber"
            tab == Tab.CROP -> if (edit.format == null && edit.cropZoom == 1f) "Mit zwei Fingern näher ran" else "Ziehen und zoomen"
            tab == Tab.CLEAN -> "Mit zwei Fingern näher ran"
            focusing -> "Tipp an, was scharf sein soll"
            // Wofür der Filter passt, will man nur bei den Filtern wissen; dass noch gesucht wird, überall
            else -> note?.takeIf { tab == Tab.READY || tab == Tab.LOOK || it.endsWith("…") }
        }
        Box(Modifier.weight(1f)) {
            if (tab == Tab.CLEAN) WipeArea(actions.wiping, brushSize(brush), Modifier.fillMaxSize())
            else PhotoArea(photo, before, actions.wiping.photo, wiper, edit, tab == Tab.CROP, story, actions.focus.takeIf { focusing }, onEdit, Modifier.fillMaxSize())
            Hint(hint, Modifier.align(Alignment.BottomCenter)) { if (hint == note && hint?.endsWith("…") == false) actions.told() }
        }
        Column(Modifier.fillMaxWidth().height(176.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.15f)), Arrangement.Center) {
            when (tab) {
                Tab.READY -> Ready(ready, actions.hunt, actions.wiping.photo, edit, onEdit)
                Tab.LOOK -> Looks(previews, actions.own, edit, onEdit)
                Tab.TUNE -> Knobs(actions.zones, edit, onEdit)
                Tab.EFFECT -> Effects(actions.focus != null, actions.splash, lens, { lens = it }, edit, onEdit)
                Tab.CROP -> Crop(edit, canStraighten, actions.lean, actions.wiping.photo?.let { edit.wide(it.width, it.height) } == true, onEdit)
                Tab.CLEAN -> Clean(actions.wiping, brush) { brush = it }
                Tab.BORDER -> Borders(edit, onEdit)
            }
        }
        // Sieben Werkzeuge, alle immer zu sehen
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp).height(54.dp)) {
            Tab.entries.forEach { t ->
                val on = t == tab
                Column(Modifier.weight(1f).fillMaxHeight().clip(Corner).selectable(on, role = Role.Tab) { tab = t }, Arrangement.Center, Alignment.CenterHorizontally) {
                    Icon(t.icon, null, tint = if (on) Yellow else Paper, modifier = Modifier.size(22.dp))
                    Tight { Text(t.title, Modifier.padding(top = 3.dp), style = Small, color = if (on) Yellow else Paper, maxLines = 1, softWrap = false) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
            val m = Modifier.weight(1f)
            @Composable
            fun act(what: Doing, text: String, strong: Boolean = false, act: () -> Unit) = ActionButton(if (actions.doing == what) what.text else text, m, strong, done, onClick = act)
            act(Doing.SAVE, "Speichern", act = actions.save)
            act(Doing.SHARE, "Teilen", act = actions.share)
            act(Doing.INSTAGRAM, "Instagram", true, actions.instagram)
        }
    }
    if (more) MoreDialog(actions) { more = false }
    if (asked) actions.delete?.let { DeleteDialog(if (actions.imported) 0 else 1, if (actions.imported) 1 else 0, { asked = false }, it) }
}

/** Einen Schritt zurück oder vor; ohne Schritte blass, damit er seinen Platz behält. */
@Composable
private fun StepButton(icon: ImageVector, label: String, act: (() -> Unit)?) =
    Box(Modifier.size(48.dp).clip(Corner).clickable(act != null, onClickLabel = label) { act?.invoke() }, Alignment.Center) {
        Icon(icon, label, tint = if (act == null) Soft.copy(alpha = 0.4f) else Paper, modifier = Modifier.size(24.dp))
    }

/** Kurzer Satz unten auf dem Foto; nach ein paar Sekunden ist er gelesen und gibt das Bild frei. */
@Composable
private fun Hint(text: String?, modifier: Modifier, onSeen: () -> Unit) {
    // Beim Ausblenden steht noch der alte Satz da, kein leerer Kasten
    val last = remember { arrayOf("") }
    if (text != null) last[0] = text
    var seen by remember(text) { mutableStateOf(false) }
    LaunchedEffect(text) {
        delay(HINT_MS)
        seen = true
        onSeen()
    }
    AnimatedVisibility(text != null && (!seen || text.endsWith("…")), modifier, fadeIn(), fadeOut()) { OnPhoto(last[0], Modifier.padding(16.dp)) }
}

private const val HINT_MS = 3500L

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

/** Der Vorher-Nachher-Wischer: zeigt beim Öffnen einmal kurz, was sich getan hat, und wartet dann links am Rand. */
@Stable
private class Wiper {
    var split by mutableFloatStateOf(0f)
    var shown by mutableStateOf(false)
}

/** [whole]: das unbearbeitete Foto, noch nicht zugeschnitten. Nur daran ist zu sehen, wohin sich der Ausschnitt schieben lässt. */
@Composable
private fun PhotoArea(photo: Bitmap?, before: Bitmap?, whole: Bitmap?, wiper: Wiper, edit: Edit, cropping: Boolean, story: Boolean, focus: ((Float, Float) -> Unit)?, onEdit: (Edit) -> Unit, modifier: Modifier) {
    val now by rememberUpdatedState(edit)
    val seen by rememberUpdatedState(photo)
    val wide = whole?.width ?: 3
    val high = whole?.height ?: 4
    // Beim Drehen und Aufrichten ein feines Gitter, an dem man sieht, ob es gerade ist; gleich danach ist es wieder weg
    val grid = remember { Animatable(0f) }
    val lying = edit.tilt to edit.upright
    var known by remember { mutableStateOf(lying) }
    LaunchedEffect(lying) {
        if (lying == known) return@LaunchedEffect
        known = lying
        grid.snapTo(1f)
        grid.animateTo(0f, tween(400, delayMillis = 900))
    }
    val change by rememberUpdatedState(onEdit)
    Box(
        modifier.fillMaxWidth().padding(horizontal = 12.dp).pointerInput(cropping, wide, high) {
            if (cropping) detectTransformGestures { center, pan, zoom, _ ->
                val at = seen?.let { spot(Size(size.width.toFloat(), size.height.toFloat()), it, now, wide, high) } ?: return@detectTransformGestures
                change(now.dragged((center.x - at.left) / at.width, (center.y - at.top) / at.height, pan.x / at.width, pan.y / at.height, zoom, wide, high))
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        // Ohne Filter und Regler gibt es nichts zu vergleichen
        val changed = !edit.plain || !edit.tune.neutral || edit.zones.isNotEmpty() || edit.blur > 0f || edit.air != null || edit.splash > 0f
        LaunchedEffect(photo != null && before != null && changed && !cropping) {
            if (photo == null || before == null || !changed || cropping || wiper.shown) return@LaunchedEffect
            wiper.shown = true
            try {
                animate(1f, 0f, animationSpec = tween(1100, delayMillis = 350)) { v, _ -> wiper.split = v }
            } finally {
                // Unterbrochen, etwa durch einen anderen Reiter: „Vorher“ darf nicht liegen bleiben
                wiper.split = 0f
            }
        }
        if (photo == null) CircularProgressIndicator(color = Yellow)
        else if (focus != null) FocusPicker(photo, focus)
        else if (before != null && changed && !cropping) Compare(before, photo, wiper.split) { wiper.split = it }
        else Image(photo.asImageBitmap(), "Dein Foto", Modifier.fillMaxSize().then(if (story) Modifier.storyEdges(photo) else Modifier).then(if (cropping) Modifier.levelGrid({ grid.value }) { spot(it, photo, edit, wide, high) } else Modifier), contentScale = ContentScale.Fit)
    }
}

/** Wo auf dem Bildschirm das Foto selbst liegt, ohne seinen Rahmen. [photo]: wie gezeigt, [width] × [height]: das unbearbeitete. */
private fun spot(area: Size, photo: Bitmap, edit: Edit, width: Int, height: Int): Rect {
    val s = minOf(area.width / photo.width, area.height / photo.height)
    val f = edit.window(width, height)
    val shape = f.width / f.height * if (edit.turns % 2 == 1) height / width.toFloat() else width / height.toFloat()
    // Beim Rahmen zählt nur das Seitenverhältnis
    val i = PhotoStore.inside(edit.border, (1000 * shape).roundToInt(), 1000)
    val left = (area.width - photo.width * s) / 2
    val top = (area.height - photo.height * s) / 2
    return Rect(Offset(left + i.left * photo.width * s, top + i.top * photo.height * s), Size(i.width * photo.width * s, i.height * photo.height * s))
}

/** Waagerechte und senkrechte Linien, dunkel unterlegt, damit man sie auch vor hellem Himmel sieht. */
private fun Modifier.levelGrid(strength: () -> Float, place: (Size) -> Rect) = drawWithContent {
    drawContent()
    val v = strength()
    if (v <= 0f) return@drawWithContent
    val r = place(size)
    val step = minOf(r.width, r.height) / 6
    fun line(a: Offset, b: Offset) {
        drawLine(Ink.copy(alpha = 0.3f * v), a, b, 2.5.dp.toPx())
        drawLine(Paper.copy(alpha = 0.6f * v), a, b, 1.dp.toPx())
    }
    // Von der Mitte aus, dann liegt eine Linie genau dort, wo man hinschaut
    var d = 0f
    while (d < maxOf(r.width, r.height) / 2) {
        for (sign in if (d == 0f) listOf(1) else listOf(-1, 1)) {
            if (d < r.width / 2) line(Offset(r.center.x + sign * d, r.top), Offset(r.center.x + sign * d, r.bottom))
            if (d < r.height / 2) line(Offset(r.left, r.center.y + sign * d), Offset(r.right, r.center.y + sign * d))
        }
        d += step
    }
}

/** Oben und unten liegen in Storys und Reels Name, Knöpfe und Text von Instagram über dem Bild. Da sollte nichts Wichtiges sein. */
private fun Modifier.storyEdges(photo: Bitmap) = drawWithContent {
    drawContent()
    val s = minOf(size.width / photo.width, size.height / photo.height)
    val w = photo.width * s
    val h = photo.height * s
    val at = Offset((size.width - w) / 2, (size.height - h) / 2)
    val top = h * STORY_TOP
    val bottom = h * STORY_BOTTOM
    val shade = Ink.copy(alpha = 0.45f)
    drawRect(shade, at, Size(w, top))
    drawRect(shade, Offset(at.x, at.y + h - bottom), Size(w, bottom))
    for (y in listOf(at.y + top, at.y + h - bottom)) drawLine(Yellow, Offset(at.x, y), Offset(at.x + w, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
}

/** Von 1920 Punkten Höhe verdeckt Instagram oben etwa 250, unten etwa 340. */
private const val STORY_TOP = 250f / 1920
private const val STORY_BOTTOM = 340f / 1920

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
