package app.blickwinkel

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PhotoAlbum
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Fresh
import app.blickwinkel.composer.Look
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class SortUi(
    val access: Gallery.Access = Gallery.Access.ALL,
    val pile: Pile = Pile.PHOTOS,
    val order: Order = Order.BIG,
    /** null = wird noch geladen. */
    val rest: List<Media>? = null,
    val canUndo: Boolean = false,
    val queued: Int = 0,
    val queuedSize: Long = 0,
    val trashed: Int = 0,
    val trashedSize: Long = 0,
    val albums: List<Album> = emptyList(),
    /** null = alle Alben. */
    val album: String? = null,
    /** Alle Dateien dieses Stapels, auch die in anderen Alben. */
    val total: Int = 0,
    /** So viele genau gleiche Kopien des vordersten Fotos gibt es noch. */
    val copies: Int = 0,
    /** Das vorderste Foto sieht aus wie ein aussortiertes (false) oder behaltenes (true), ist aber eine andere Datei. */
    val similar: Boolean? = null,
    /** Offen, wenn oben „Doppelte“ gewählt ist. */
    val doubles: DoublesUi? = null,
    /** Unter „Doppelte“ die fast gleichen statt der genau gleichen. */
    val series: SeriesUi? = null,
)

class SortActions(
    val go: (Place) -> Unit = {},
    val allow: () -> Unit = {},
    val pile: (Pile) -> Unit = {},
    val order: (Order) -> Unit = {},
    val keep: (Media) -> Unit = {},
    val discard: (Media) -> Unit = {},
    val undo: () -> Unit = {},
    val revise: (Media) -> Unit = {},
    val play: (Media) -> Unit = {},
    val toTrash: () -> Unit = {},
    val openTrash: () -> Unit = {},
    val startOver: () -> Unit = {},
    val album: (String?) -> Unit = {},
    val doubles: () -> Unit = {},
    /** Unter „Doppelte“ zu den fast gleichen wechseln oder zurück. */
    val close: (Boolean) -> Unit = {},
    val series: SeriesActions = SeriesActions(),
    /** Dieses Bild mit allen Kopien behalten oder doch nicht. */
    val spare: (Gallery.Double) -> Unit = {},
    val trashDoubles: (List<Gallery.Double>) -> Unit = {},
    /** Zeigen, was aussortiert ist. */
    val showQueue: () -> Unit = {},
    val small: suspend (Media) -> Bitmap? = { null },
    /** App-Einstellungen, dort lässt sich der volle Zugriff einschalten. */
    val settings: () -> Unit = {},
)

/** Aufräumen: ein Bild nach dem anderen, links weg, rechts behalten. */
@Composable
fun SortScreen(ui: SortUi, picture: @Composable (Media) -> Bitmap?, motion: @Composable (Media) -> Boolean, actions: SortActions) {
    var choosing by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    var fewIsFine by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        PageHead("Aufräumen") { WordButton(Icons.Rounded.DeleteOutline, if (ui.trashed > 0) "Papierkorb ${ui.trashed}" else "Papierkorb", ui.trashed > 0, onClick = actions.openTrash) }
        Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { SortBody(ui, picture, motion, actions, fewIsFine, { fewIsFine = it }, { sorting = true }) { choosing = true } }
        NavBar(Place.SORT, actions.go)
    }
    if (sorting) OrderDialog(ui.order, { sorting = false }, actions.order)
    if (choosing) AlbumDialog(ui, { choosing = false }, actions.album)
}

@Composable
private fun ColumnScope.SortBody(
    ui: SortUi, picture: @Composable (Media) -> Bitmap?, motion: @Composable (Media) -> Boolean, actions: SortActions, fewIsFine: Boolean, onFew: (Boolean) -> Unit, onOrder: () -> Unit, onAlbums: () -> Unit,
) {
        if (ui.access == Gallery.Access.NONE) {
            Notice("Darf ich deine Galerie sehen?", "Dann zeige ich dir Fotos und Videos zum Durchwischen. Alles bleibt auf deinem Handy, und gelöscht wird nur, was du bestätigst.\n\nTippe im nächsten Fenster auf „Alle zulassen“.") {
                ActionButton("Galerie erlauben", Modifier.fillMaxWidth(), strong = true, onClick = actions.allow)
                QuietButton("Kein Fenster? Einstellungen öffnen", Modifier.padding(top = 6.dp), onClick = actions.settings)
            }
            return
        }
        if (ui.access == Gallery.Access.SOME && !fewIsFine) {
            Notice("Ich sehe nur einen Teil deiner Galerie", "Android zeigt mir gerade nur einzelne Fotos. So gibst du alle frei:\n\n1. Einstellungen öffnen\n2. „Berechtigungen“ antippen\n3. „Fotos und Videos“ antippen\n4. „Immer alle zulassen“ wählen") {
                ActionButton("Einstellungen öffnen", Modifier.fillMaxWidth(), strong = true, onClick = actions.settings)
                QuietButton("Mit diesen Fotos weitermachen", Modifier.padding(top = 6.dp), onClick = { onFew(true) })
            }
            return
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(20.dp)) {
            Pile.entries.forEach { p -> TabWord(p.title, ui.doubles == null && p == ui.pile) { actions.pile(p) } }
            TabWord("Doppelte", ui.doubles != null, onClick = actions.doubles)
        }
        if (ui.doubles != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                Option("Fast gleich", ui.series != null) { actions.close(true) }
                Option("Genau gleich", ui.series == null) { actions.close(false) }
            }
            if (ui.series == null) return DoublesBody(ui.doubles, actions.small, actions.spare, actions.trashDoubles)
            SeriesBody(ui.series, picture, actions.small, actions.series)
            return Waiting(ui, actions)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (ui.albums.size > 1) WordButton(Icons.Rounded.PhotoAlbum, ui.album ?: "Alle Alben", ui.album != null, Modifier.weight(1f, fill = false), true, onAlbums)
            WordButton(Icons.Rounded.SwapVert, ui.order.title, menu = true, onClick = onOrder)
        }
        if (ui.access == Gallery.Access.SOME) Text(
            "Nur ein Teil deiner Galerie ist freigegeben. Tippe hier für alle.",
            Modifier.clickable { onFew(false) }.padding(horizontal = 20.dp, vertical = 6.dp), color = Yellow, style = Label, textAlign = TextAlign.Center,
        )
        val rest = ui.rest
        val now = rest?.firstOrNull()
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), Alignment.Center) {
            when {
                rest == null -> CircularProgressIndicator(color = Yellow)
                now == null -> Notice("Hier bist du durch", if (ui.album != null) "Alles in „${ui.album}“ ist entschieden." else "Alles in „${ui.pile.title}“ ist entschieden.") {
                    if (ui.album != null && ui.total > 0) ActionButton("Alle Alben zeigen", Modifier.padding(bottom = 10.dp), strong = true) { actions.album(null) }
                    ActionButton("Behaltene noch mal zeigen", onClick = actions.startOver)
                }
                else -> {
                    // Das nächste liegt schon darunter
                    rest.getOrNull(1)?.let { key(it.uri) { Card(it, picture(it), motion(it), Modifier.fillMaxSize().graphicsLayer { scaleX = 0.95f; scaleY = 0.95f; alpha = 0.5f }) } }
                    key(now.uri) { Swipe({ actions.discard(now) }, { actions.keep(now) }) { Card(now, picture(now), motion(now), Modifier.fillMaxSize(), if (now.video) ({ actions.play(now) }) else null) } }
                }
            }
        }
        if (now != null) {
            if (ui.copies > 0) Text("${ui.copies + 1}× auf dem Handy, gilt für alle", Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp), color = Yellow, style = Label, textAlign = TextAlign.Center)
            else if (ui.similar != null) Text("Sieht aus wie eins, das du ${if (ui.similar) "behalten" else "aussortiert"} hast.", Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp), color = Yellow, style = Label, textAlign = TextAlign.Center)
            Text(
                listOf(sizeText(now.size), SimpleDateFormat("d. MMMM yyyy", Locale.GERMANY).format(Date(now.time)), "noch ${rest.size}").joinToString("  ·  "),
                style = Label, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
                val m = Modifier.weight(1f)
                Choice(Icons.Rounded.Close, "Weg", Red, m) { actions.discard(now) }
                Choice(Icons.AutoMirrored.Rounded.Undo, "Zurück", Paper, m, ui.canUndo, actions.undo)
                if (now.still) Choice(Icons.Rounded.Edit, "Überarbeiten", Yellow, Modifier.weight(1.4f)) { actions.revise(now) }
                Choice(Icons.Rounded.Check, "Behalten", Green, m) { actions.keep(now) }
            }
        }
        Waiting(ui, actions)
}

/** Was schon aussortiert ist oder im Papierkorb liegt. */
@Composable
private fun ColumnScope.Waiting(ui: SortUi, actions: SortActions) {
        if (ui.queued > 0) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 6.dp), Arrangement.spacedBy(6.dp)) {
            ActionButton("Ansehen", onClick = actions.showQueue)
            ActionButton("${ui.queued} in den Papierkorb (${sizeText(ui.queuedSize)})", Modifier.weight(1f), strong = true, onClick = actions.toTrash)
        }
        else if (ui.trashed > 0) QuietButton("Papierkorb leeren macht ${sizeText(ui.trashedSize)} frei", color = Yellow, onClick = actions.openTrash)
}

@Composable
private fun OrderDialog(now: Order, onClose: () -> Unit, onPick: (Order) -> Unit) = AlertDialog(
    onClose,
    confirmButton = { QuietButton("Schließen", onClick = onClose) },
    title = { Text("In welcher Reihenfolge?") },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Order.entries.forEach { o ->
                Column(Modifier.fillMaxWidth().clip(Corner).clickable { onClose(); onPick(o) }.padding(horizontal = 8.dp, vertical = 11.dp)) {
                    Text(o.title, color = if (o == now) Yellow else Paper, style = Heading)
                    Text(o.hint, style = Label, color = Soft)
                }
            }
        }
    },
    containerColor = Panel, shape = Corner,
)

@Composable
private fun AlbumDialog(ui: SortUi, onClose: () -> Unit, onPick: (String?) -> Unit) = AlertDialog(
    onClose,
    confirmButton = { QuietButton("Schließen", onClick = onClose) },
    title = { Text("Welches Album?") },
    text = {
        LazyColumn {
            fun row(name: String?, count: Int, size: Long) = item(name ?: "*") {
                Row(
                    Modifier.fillMaxWidth().clip(Corner).clickable { onClose(); onPick(name) }.padding(horizontal = 8.dp, vertical = 13.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Text(name ?: "Alle Alben", Modifier.weight(1f), color = if (name == ui.album) Yellow else Paper, style = Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$count  ·  ${sizeText(size)}", style = Label, color = Soft)
                }
            }
            row(null, ui.albums.sumOf { it.count }, ui.albums.sumOf { it.size })
            ui.albums.forEach { row(it.name, it.count, it.size) }
        }
    },
    containerColor = Panel, shape = Corner,
)

@Composable
internal fun Choice(icon: ImageVector, label: String, color: Color, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Column(
        modifier.clip(Corner).background(Panel).clickable(enabled, onClickLabel = label, onClick = onClick).graphicsLayer { alpha = if (enabled) 1f else 0.35f }.padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(28.dp))
        Tight(1.15f) { Text(label, Modifier.padding(top = 3.dp), style = Label, maxLines = 1, softWrap = false) }
    }

@Composable
private fun Card(m: Media, image: Bitmap?, motion: Boolean, modifier: Modifier, onPlay: (() -> Unit)? = null) =
    Box(modifier.clip(FrameCorner).background(Panel), Alignment.Center) {
        if (image != null) Image(image.asImageBitmap(), m.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else CircularProgressIndicator(color = Paper.copy(alpha = 0.3f))
        if (onPlay != null) Box(Modifier.size(72.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).clip(CircleShape).clickable(onClickLabel = "Video ansehen", onClick = onPlay), Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, "Video ansehen", tint = Paper, modifier = Modifier.size(40.dp))
        }
        val badges = listOfNotNull("Favorit".takeIf { m.favorite }, "RAW".takeIf { m.raw }, "Bewegungsfoto".takeIf { motion }, "%d:%02d".format(m.seconds / 60, m.seconds % 60).takeIf { m.video })
        if (badges.isNotEmpty()) Text(
            badges.joinToString("  ·  "), Modifier.align(Alignment.TopEnd).padding(12.dp).background(Ink.copy(alpha = 0.72f), Corner).padding(horizontal = 12.dp, vertical = 5.dp),
            style = Label,
        )
    }

/** Karte zum Wegwischen. Erst ab einem Viertel der Breite zählt es, sonst springt sie zurück. */
@Composable
internal fun Swipe(onLeft: () -> Unit, onRight: () -> Unit, content: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val w = constraints.maxWidth.toFloat()
    val x = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val left by rememberUpdatedState(onLeft)
    val right by rememberUpdatedState(onRight)
    Box(
        Modifier.fillMaxSize().semantics { contentDescription = "Wischkarte" }.pointerInput(Unit) {
            fun settle() = scope.launch {
                val v = x.value
                if (abs(v) < w * 0.25f) x.animateTo(0f, spring())
                else {
                    x.animateTo(if (v < 0) -w * 1.4f else w * 1.4f, tween(170))
                    if (v < 0) left() else right()
                    // Angenommen heißt: Die Karte ist jetzt weg. Sonst kommt sie zurück
                    delay(500)
                    x.animateTo(0f, spring())
                }
            }
            detectDragGestures(onDragEnd = { settle() }, onDragCancel = { settle() }) { change, d ->
                change.consume()
                scope.launch { x.snapTo(x.value + d.x) }
            }
        }.graphicsLayer {
            translationX = x.value
            rotationZ = x.value / w * 9f
        },
    ) {
        content()
        val strength = (abs(x.value) / (w * 0.25f)).coerceIn(0f, 1f)
        if (strength > 0.05f) Canvas(Modifier.fillMaxSize()) { if (x.value < 0) crossOut(strength) else keeper(strength) }
    }
}

/** Durchgestrichen wie auf dem Kontaktbogen: zwei schnelle rote Striche. */
private fun DrawScope.crossOut(part: Float) {
    val a = size.minDimension * 0.24f
    fun stroke(s: Float) = Path().apply {
        moveTo(center.x - s * a, center.y - a * 1.05f)
        quadraticTo(center.x + s * a * 0.12f, center.y - a * 0.1f, center.x + s * a * 1.05f, center.y + a)
    }
    handStroke(stroke(1f), (part * 2).coerceAtMost(1f), Red, 9.dp)
    if (part > 0.5f) handStroke(stroke(-1f), part * 2 - 1, Red, 9.dp)
}

private fun DrawScope.keeper(part: Float) {
    val i = 18.dp.toPx()
    handStroke(handFrame(Rect(i, i, size.width - i, size.height - i), 12.dp.toPx()), part, Green, 8.dp)
}

data class ReviseUi(
    val media: Media,
    val before: Bitmap? = null,
    val after: Bitmap? = null,
    /** null = die KI schaut noch. */
    val fresh: Fresh? = null,
    val edit: Edit = Edit(),
    val motion: Boolean = false,
    /** Was sonst noch am Original hängt und im neuen Foto fehlt. */
    val lost: List<String> = emptyList(),
    val busy: Boolean = false,
    /** Fertig gespeichert und geprüft, jetzt entscheidet der Mensch über das Original. */
    val saved: Refresher.Saved? = null,
    /** Genau gleiche Kopien des Originals, sie gehen mit ihm. */
    val copies: Int = 0,
)

class ReviseActions(
    val back: () -> Unit = {},
    val edit: (Edit) -> Unit = {},
    val save: () -> Unit = {},
    /** true = Original aussortieren. Nur nach ausdrücklicher Bestätigung. */
    val decide: (Boolean) -> Unit = {},
    /** Das neue Foto wieder verwerfen. */
    val discardNew: () -> Unit = {},
)

/** Vorher und Nachher in einem Bild, der Strich lässt sich ziehen. */
@Composable
fun ReviseScreen(ui: ReviseUi, actions: ReviseActions) {
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        BackHead("Überarbeiten", actions.back)
        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), Alignment.Center) {
            val a = ui.after
            val b = ui.before
            var split by remember { mutableFloatStateOf(0.5f) }
            if (a == null || b == null) CircularProgressIndicator(color = Yellow) else Compare(b, a, split) { split = it }
        }
        val f = ui.fresh
        f?.mood?.let { Text("Filter passt zu: ${it.title}", Modifier.align(Alignment.Start).padding(start = 16.dp, bottom = 8.dp), style = Label, color = Soft) }
        OptionRow {
            if (f == null) Text("Ich schaue, was zu dem Foto passt …", Modifier.padding(vertical = 10.dp), color = Soft)
            else {
                // Auto steht immer vorne, auch wenn etwas anderes empfohlen und schon gewählt ist
                f.looks.sortedByDescending { it.first == Look.AUTO }.forEach { (look, amount) -> Option(look.title, ui.edit.look == look) { actions.edit(ui.edit.use(look, amount)) } }
                Option("Ohne Filter, nur kleiner", ui.edit.look == Look.ORIGINAL) { actions.edit(ui.edit.use(Look.ORIGINAL)) }
                // Dahinter alle übrigen Filter, falls keiner der vier gefällt
                Look.entries.filter { l -> l != Look.ORIGINAL && f.looks.none { it.first == l } }.forEach { l ->
                    Option(l.title, ui.edit.look == l) { actions.edit(ui.edit.use(l, 0.85f)) }
                }
            }
        }
        f?.crop?.let { c ->
            val on = ui.edit.cropZoom > 1.001f
            Row(Modifier.align(Alignment.Start).padding(start = 16.dp, top = 6.dp)) {
                Switch("Zuschnitt", on) { actions.edit(if (on) ui.edit.copy(cropX = 0f, cropY = 0f, cropZoom = 1f) else ui.edit.copy(cropX = c.x, cropY = c.y, cropZoom = c.zoom)) }
            }
        }
        if (ui.motion) Text(
            "Das ist ein Bewegungsfoto. Im neuen Foto ist nur noch das Standbild.", Modifier.padding(horizontal = 24.dp).padding(top = 8.dp), color = Yellow, style = Label, textAlign = TextAlign.Center,
        )
        ActionButton(
            if (ui.busy) "Wird gespeichert und geprüft …" else "Neues Foto speichern", Modifier.fillMaxWidth().padding(16.dp), strong = true,
            enabled = !ui.busy && ui.after != null && f != null, onClick = actions.save,
        )
    }
    ui.saved?.let { ReplaceDialog(ui.media, it, ui.motion, ui.lost, ui.copies, actions) }
}

/** Vorher links, Nachher rechts, der Strich folgt dem Finger. Ganz am Rand verschwindet er. */
@Composable
internal fun Compare(before: Bitmap, after: Bitmap, split: Float, onSplit: (Float) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
    val s = minOf(maxWidth / after.width.toFloat(), maxHeight / after.height.toFloat())
    val move by rememberUpdatedState(onSplit)
    val grip = with(LocalDensity.current) { 200.dp.toPx() }
    Box(
        Modifier.size(s * after.width.toFloat(), s * after.height.toFloat()).clip(FrameCorner).semantics { contentDescription = "Vorher und Nachher" }
            // Am Rand soll der Strich zu greifen sein, ohne dass Android „Zurück“ versteht
            .systemGestureExclusion { c -> Rect(0f, (c.size.height - grip) / 2, c.size.width.toFloat(), (c.size.height + grip) / 2) }.pointerInput(Unit) {
            fun at(x: Float) = (x / size.width).let { if (it < 0.04f) 0f else if (it > 0.96f) 1f else it }
            awaitEachGesture {
                val d = awaitFirstDown()
                move(at(d.position.x))
                do {
                    val e = awaitPointerEvent()
                    e.changes.forEach { move(at(it.position.x)); it.consume() }
                } while (e.changes.any { it.pressed })
            }
        },
    ) {
        Image(after.asImageBitmap(), "Nachher", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Image(
            before.asImageBitmap(), "Vorher",
            Modifier.fillMaxSize().drawWithContent {
                val x = size.width * split
                clipRect(right = x) { this@drawWithContent.drawContent() }
                if (split > 0f && split < 1f) drawLine(Paper, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                drawCircle(Paper, 11.dp.toPx(), Offset(x, size.height * 0.5f))
            },
            contentScale = ContentScale.FillBounds,
        )
        val tag = Modifier.padding(10.dp).background(Ink.copy(alpha = 0.72f), Corner).padding(horizontal = 12.dp, vertical = 5.dp)
        // Ruht der Strich am Rand, sagt das Wort daneben, was er tut
        if (split == 0f) Text("Vorher", Modifier.align(Alignment.CenterStart).padding(start = 8.dp).then(tag), color = Paper, style = Label)
        if (split > 0.25f) Text("Vorher", Modifier.align(Alignment.BottomStart).then(tag), color = Paper, style = Label)
        if (split > 0f && split < 0.75f) Text("Nachher", Modifier.align(Alignment.BottomEnd).then(tag), color = Yellow, style = Label)
    }
}

/** Das Original geht nur weg, wenn das ausdrücklich angekreuzt wurde. */
@Composable
private fun ReplaceDialog(m: Media, new: Refresher.Saved, motion: Boolean, lost: List<String>, copies: Int, actions: ReviseActions) {
    var sure by remember { mutableStateOf(false) }
    AlertDialog(
        // Danebentippen darf nichts entscheiden
        {},
        title = { Text("Neues Foto ist gespeichert") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Original ${sizeText(m.size)}, neu ${sizeText(new.size)}." + (if (new.size < m.size) " Ohne das Original sparst du ${sizeText(m.size - new.size)}." else " Das neue ist nicht kleiner."),
                )
                new.loss?.let { Text("Das neue Foto hat $it. Zum Posten und für den Bildschirm reicht das.", Modifier.padding(top = 8.dp)) }
                if (copies > 0) Text("Das Original liegt ${copies + 1}× auf dem Handy. Alle Kopien davon gehen mit weg.", Modifier.padding(top = 8.dp), color = Yellow)
                if (motion) Text("Das Original ist ein Bewegungsfoto. Das kurze Video darin wäre weg.", Modifier.padding(top = 8.dp), color = Yellow)
                for (l in lost) Text(l, Modifier.padding(top = 8.dp), color = Yellow)
                Row(Modifier.padding(top = 12.dp).clip(Corner).clickable { sure = !sure }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(sure, { sure = it }, colors = CheckboxDefaults.colors(checkedColor = Yellow, checkmarkColor = Color.Black))
                    Text("Ich habe verglichen. Das neue ist besser, das Original darf weg.")
                }
            }
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                ActionButton("Original aussortieren", Modifier.fillMaxWidth(), strong = true, enabled = sure) { actions.decide(true) }
                ActionButton("Beide behalten", Modifier.fillMaxWidth()) { actions.decide(false) }
                QuietButton("Neues Foto verwerfen", Modifier.fillMaxWidth(), onClick = actions.discardNew)
            }
        },
        containerColor = Panel, shape = Corner,
    )
}

/** Behaltenes noch einmal zeigen? [where]: nur aus diesem Album oder Stapel. */
@Composable
fun AgainDialog(count: Int, where: String, onClose: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onClose,
    confirmButton = { QuietButton("Noch mal zeigen", color = Yellow) { onClose(); onYes() } },
    dismissButton = { QuietButton("Abbrechen", onClick = onClose) },
    title = { Text(if (count == 1) "1 Behaltenes noch mal zeigen?" else "$count Behaltene noch mal zeigen?") },
    text = { Text("Du entscheidest dann neu über alles, was du in „$where“ behalten hast. Gelöscht wird dadurch nichts.") },
    containerColor = Panel, shape = Corner,
)

/** Was die App in den Papierkorb gelegt hat. Erst das Leeren macht Speicher frei. Angetipptes lässt sich einzeln zurückholen. */
@Composable
fun TrashScreen(all: List<Gallery.Gone>, picture: suspend (Uri) -> Bitmap?, onRestore: (List<Gallery.Gone>) -> Unit, onEmpty: () -> Unit, onBack: () -> Unit) {
    var picked by remember { mutableStateOf(emptySet<Uri>()) }
    val chosen = all.filter { it.uri in picked }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        BackHead("Papierkorb", onBack)
        if (all.isEmpty()) return@Column Notice("Der Papierkorb ist leer", "Was du links wegwischst, landet nach deiner Bestätigung hier.") {}
        val size = sizeText(all.sumOf { it.size })
        Text(if (all.size == 1) "1 Datei, $size" else "${all.size} Dateien, $size", Modifier.padding(horizontal = 16.dp), style = Heading)
        Text("Tippe an, was zurück soll. Der Platz wird erst frei, wenn du den Papierkorb leerst, sonst löscht Android alles von selbst nach ${Gallery.TRASH_DAYS} Tagen.", Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 12.dp))
        LazyVerticalGrid(
            GridCells.Adaptive(84.dp), Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(all, { it.uri.toString() }) { g ->
                val image by produceState<Bitmap?>(null, g.uri) { value = picture(g.uri) }
                val on = g.uri in picked
                Box(
                    Modifier.aspectRatio(1f).background(Panel).clickable(onClickLabel = "Zum Zurückholen wählen") { picked = if (on) picked - g.uri else picked + g.uri }
                        .semantics { contentDescription = "Im Papierkorb, ${sizeText(g.size)}"; selected = on }.marked(on),
                ) { image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
            }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
            ActionButton(if (chosen.isEmpty()) "Alles zurückholen" else "${chosen.size} zurückholen", Modifier.fillMaxWidth(), strong = chosen.isNotEmpty()) { onRestore(chosen.ifEmpty { all }); picked = emptySet() }
            ActionButton("Alles endgültig löschen, $size frei", Modifier.fillMaxWidth(), danger = true, enabled = chosen.isEmpty(), onClick = onEmpty)
        }
    }
}
