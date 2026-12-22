package app.blickwinkel

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.Fresh
import app.blickwinkel.composer.Look
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch

val Red = Color(0xFFFF6B5E)
private val Panel = Color(0xFF1E1E22)
private val Soft = Color.White.copy(alpha = 0.7f)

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
)

class SortActions(
    val back: () -> Unit = {},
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
    /** App-Einstellungen, dort lässt sich der volle Zugriff einschalten. */
    val settings: () -> Unit = {},
)

@Composable
private fun TopBar(title: String, onBack: () -> Unit, end: @Composable () -> Unit = { Spacer(Modifier.size(48.dp)) }) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", false, onBack)
        Text(title, Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, textAlign = TextAlign.Center)
        end()
    }

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) = Box(
    Modifier.height(40.dp).clip(CircleShape).background(if (on) Yellow else Panel).clickable(onClick = onClick).padding(horizontal = 14.dp),
    Alignment.Center,
) { Text(text, color = if (on) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }

@Composable
private fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Yellow, onClick: () -> Unit) =
    Button(onClick, modifier.height(50.dp), enabled, colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = if (color == Panel) Color.White else Color.Black)) {
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, textAlign = TextAlign.Center)
    }

/** Aufräumen: ein Bild nach dem anderen, links weg, rechts behalten. */
@Composable
fun SortScreen(ui: SortUi, picture: @Composable (Media) -> Bitmap?, motion: @Composable (Media) -> Boolean, actions: SortActions) {
    var choosing by remember { mutableStateOf(false) }
    var fewIsFine by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar("Aufräumen", actions.back) { RoundButton(Icons.Rounded.DeleteOutline, "Papierkorb", ui.trashed > 0, actions.openTrash) }
        if (ui.access == Gallery.Access.NONE) {
            Notice("Darf ich deine Galerie sehen?", "Dann zeige ich dir Fotos und Videos zum Durchwischen. Alles bleibt auf deinem Handy, und gelöscht wird nur, was du bestätigst.\n\nTippe im nächsten Fenster auf „Alle zulassen“.") {
                MainButton("Galerie erlauben", Modifier.fillMaxWidth(), onClick = actions.allow)
                TextButton(actions.settings, Modifier.padding(top = 6.dp)) { Text("Kein Fenster? Einstellungen öffnen", color = Color.White) }
            }
            return@Column
        }
        if (ui.access == Gallery.Access.SOME && !fewIsFine) {
            Notice("Ich sehe nur einen Teil deiner Galerie", "Android zeigt mir gerade nur einzelne Fotos. So gibst du alle frei:\n\n1. Einstellungen öffnen\n2. „Berechtigungen“ antippen\n3. „Fotos und Videos“ antippen\n4. „Immer alle zulassen“ wählen") {
                MainButton("Einstellungen öffnen", Modifier.fillMaxWidth(), onClick = actions.settings)
                TextButton({ fewIsFine = true }, Modifier.padding(top = 6.dp)) { Text("Mit diesen Fotos weitermachen", color = Color.White) }
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
            Pile.entries.forEach { p -> Chip(p.title, p == ui.pile) { actions.pile(p) } }
            if (ui.albums.size > 1) Chip(ui.album ?: "Alle Alben", ui.album != null) { choosing = true }
            Chip(ui.order.title, false) { actions.order(Order.entries[(ui.order.ordinal + 1) % Order.entries.size]) }
        }
        if (ui.access == Gallery.Access.SOME) Text(
            "Nur ein Teil deiner Galerie ist freigegeben. Tippe hier für alle.",
            Modifier.clickable { fewIsFine = false }.padding(horizontal = 20.dp, vertical = 6.dp), color = Yellow, fontSize = 14.sp, textAlign = TextAlign.Center,
        )
        val rest = ui.rest
        val now = rest?.firstOrNull()
        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), Alignment.Center) {
            when {
                rest == null -> CircularProgressIndicator(color = Yellow)
                now == null -> Notice("Hier bist du durch", if (ui.album != null) "Alles in „${ui.album}“ ist entschieden." else "Alles in „${ui.pile.title}“ ist entschieden.") {
                    if (ui.album != null && ui.total > 0) MainButton("Alle Alben zeigen", Modifier.padding(bottom = 10.dp)) { actions.album(null) }
                    MainButton("Behaltene noch mal zeigen", color = Panel, onClick = actions.startOver)
                }
                else -> {
                    // Das nächste liegt schon darunter
                    rest.getOrNull(1)?.let { key(it.uri) { Card(it, picture(it), motion(it), Modifier.fillMaxSize().graphicsLayer { scaleX = 0.95f; scaleY = 0.95f; alpha = 0.5f }) } }
                    key(now.uri) { Swipe({ actions.discard(now) }, { actions.keep(now) }) { Card(now, picture(now), motion(now), Modifier.fillMaxSize(), if (now.video) ({ actions.play(now) }) else null) } }
                }
            }
        }
        if (now != null) {
            Text(
                listOf(sizeText(now.size), SimpleDateFormat("d. MMMM yyyy", Locale.GERMANY).format(Date(now.time)), "noch ${rest.size}").joinToString("  ·  "),
                color = Soft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.SpaceEvenly, Alignment.Top) {
                Choice(Icons.Rounded.Close, "Weg", Red) { actions.discard(now) }
                Choice(Icons.AutoMirrored.Rounded.Undo, "Zurück", if (ui.canUndo) Color.White else Color.White.copy(alpha = 0.3f)) { if (ui.canUndo) actions.undo() }
                if (!now.video) Choice(Icons.Rounded.AutoFixHigh, "Überarbeiten", Yellow) { actions.revise(now) }
                Choice(Icons.Rounded.Check, "Behalten", Green) { actions.keep(now) }
            }
        }
        if (ui.queued > 0) MainButton(
            "${ui.queued} aussortiert (${sizeText(ui.queuedSize)}) in den Papierkorb", Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp), onClick = actions.toTrash,
        )
        else if (ui.trashed > 0) TextButton(actions.openTrash, Modifier.padding(bottom = 4.dp)) {
            Text("Papierkorb leeren macht ${sizeText(ui.trashedSize)} frei", color = Yellow, fontSize = 15.sp)
        }
    }
    if (choosing) AlbumDialog(ui, { choosing = false }, actions.album)
}

@Composable
private fun AlbumDialog(ui: SortUi, onClose: () -> Unit, onPick: (String?) -> Unit) = AlertDialog(
    onClose,
    confirmButton = { TextButton(onClose) { Text("Schließen", color = Color.White) } },
    title = { Text("Welches Album?") },
    text = {
        LazyColumn {
            fun row(name: String?, count: Int, size: Long) = item(name ?: "*") {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onClose(); onPick(name) }.padding(horizontal = 8.dp, vertical = 13.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Text(name ?: "Alle Alben", Modifier.weight(1f), color = if (name == ui.album) Yellow else Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$count  ·  ${sizeText(size)}", color = Soft, fontSize = 14.sp)
                }
            }
            row(null, ui.albums.sumOf { it.count }, ui.albums.sumOf { it.size })
            ui.albums.forEach { row(it.name, it.count, it.size) }
        }
    },
    containerColor = Panel,
)

@Composable
private fun Notice(title: String, text: String, action: @Composable () -> Unit) =
    Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(text, Modifier.padding(vertical = 14.dp), color = Soft, textAlign = TextAlign.Center, fontSize = 15.sp)
        action()
    }

@Composable
private fun Choice(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) =
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = label, onClick = onClick).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(54.dp).background(Panel, CircleShape), Alignment.Center) { Icon(icon, null, tint = color, modifier = Modifier.size(26.dp)) }
        Text(label, Modifier.padding(top = 4.dp), color = color, fontSize = 13.sp, maxLines = 1)
    }

@Composable
private fun Card(m: Media, image: Bitmap?, motion: Boolean, modifier: Modifier, onPlay: (() -> Unit)? = null) =
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFF17171A)), Alignment.Center) {
        if (image != null) Image(image.asImageBitmap(), m.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else CircularProgressIndicator(color = Color.White.copy(alpha = 0.3f))
        if (onPlay != null) Box(Modifier.size(72.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).clip(CircleShape).clickable(onClickLabel = "Video ansehen", onClick = onPlay), Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, "Video ansehen", tint = Color.White, modifier = Modifier.size(40.dp))
        }
        val badges = listOfNotNull("Favorit".takeIf { m.favorite }, "Bewegungsfoto".takeIf { motion }, "%d:%02d".format(m.seconds / 60, m.seconds % 60).takeIf { m.video })
        if (badges.isNotEmpty()) Text(
            badges.joinToString("  ·  "), Modifier.align(Alignment.TopEnd).padding(12.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
            color = Color.White, fontSize = 13.sp,
        )
    }

/** Karte zum Wegwischen. Erst ab einem Viertel der Breite zählt es, sonst springt sie zurück. */
@Composable
private fun Swipe(onLeft: () -> Unit, onRight: () -> Unit, content: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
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
        if (strength > 0.05f) Text(
            if (x.value < 0) "WEG" else "BEHALTEN",
            Modifier.align(if (x.value < 0) Alignment.TopEnd else Alignment.TopStart).padding(24.dp).graphicsLayer { alpha = strength }
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).border(3.dp, if (x.value < 0) Red else Green, RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
            color = if (x.value < 0) Red else Green, fontSize = 24.sp, fontWeight = FontWeight.Bold,
        )
    }
}

data class ReviseUi(
    val media: Media,
    val before: Bitmap? = null,
    val after: Bitmap? = null,
    /** null = die KI schaut noch. */
    val fresh: Fresh? = null,
    val edit: Edit = Edit(),
    val motion: Boolean = false,
    val busy: Boolean = false,
    /** Fertig gespeichert und geprüft, jetzt entscheidet der Mensch über das Original. */
    val saved: Refresher.Saved? = null,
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
        TopBar("Überarbeiten", actions.back)
        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), Alignment.Center) {
            val a = ui.after
            val b = ui.before
            var split by remember { mutableFloatStateOf(0.5f) }
            if (a == null || b == null) CircularProgressIndicator(color = Yellow) else Compare(b, a, split) { split = it }
        }
        val f = ui.fresh
        f?.mood?.let { Text("Passend für: ${it.title}", Modifier.padding(bottom = 8.dp), color = Soft, fontSize = 14.sp) }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
            if (f == null) Text("Ich schaue, was zu dem Foto passt …", Modifier.padding(vertical = 10.dp), color = Soft)
            else {
                // Auto steht immer vorne, auch wenn etwas anderes empfohlen und schon gewählt ist
                f.looks.sortedByDescending { it.first == Look.AUTO }.forEach { (look, amount) -> Chip(look.title, ui.edit.look == look) { actions.edit(ui.edit.copy(look = look, amount = amount)) } }
                Chip("Ohne Filter, nur kleiner", ui.edit.look == Look.ORIGINAL) { actions.edit(ui.edit.copy(look = Look.ORIGINAL)) }
                // Dahinter alle übrigen Filter, falls keiner der vier gefällt
                Look.entries.filter { l -> l != Look.ORIGINAL && f.looks.none { it.first == l } }.forEach { l ->
                    Chip(l.title, ui.edit.look == l) { actions.edit(ui.edit.copy(look = l, amount = 0.85f)) }
                }
            }
        }
        f?.crop?.let { c ->
            val on = ui.edit.cropZoom > 1.001f
            Row(Modifier.padding(top = 8.dp)) {
                Chip(if (on) "Zuschnitt an" else "Zuschnitt ausprobieren", on) { actions.edit(if (on) ui.edit.copy(cropX = 0f, cropY = 0f, cropZoom = 1f) else ui.edit.copy(cropX = c.x, cropY = c.y, cropZoom = c.zoom)) }
            }
        }
        if (ui.motion) Text(
            "Das ist ein Bewegungsfoto. Im neuen Foto ist nur noch das Standbild.", Modifier.padding(horizontal = 24.dp).padding(top = 8.dp), color = Yellow, fontSize = 14.sp, textAlign = TextAlign.Center,
        )
        MainButton(
            if (ui.busy) "Wird gespeichert und geprüft …" else "Neues Foto speichern", Modifier.fillMaxWidth().padding(16.dp),
            enabled = !ui.busy && ui.after != null && f != null, onClick = actions.save,
        )
    }
    ui.saved?.let { ReplaceDialog(ui.media, it, ui.motion, actions) }
}

/** Vorher links, Nachher rechts, der Strich folgt dem Finger. Ganz am Rand verschwindet er. */
@Composable
internal fun Compare(before: Bitmap, after: Bitmap, split: Float, corner: Dp = 16.dp, onSplit: (Float) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
    val s = minOf(maxWidth / after.width.toFloat(), maxHeight / after.height.toFloat())
    val move by rememberUpdatedState(onSplit)
    val grip = with(LocalDensity.current) { 200.dp.toPx() }
    Box(
        Modifier.size(s * after.width.toFloat(), s * after.height.toFloat()).clip(RoundedCornerShape(corner)).semantics { contentDescription = "Vorher und Nachher" }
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
                if (split > 0f && split < 1f) drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                drawCircle(Color.White, 11.dp.toPx(), Offset(x, size.height * 0.5f))
            },
            contentScale = ContentScale.FillBounds,
        )
        val tag = Modifier.padding(10.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 12.dp, vertical = 5.dp)
        if (split > 0.25f) Text("Vorher", Modifier.align(Alignment.BottomStart).then(tag), color = Color.White, fontSize = 13.sp)
        if (split > 0f && split < 0.75f) Text("Nachher", Modifier.align(Alignment.BottomEnd).then(tag), color = Yellow, fontSize = 13.sp)
    }
}

/** Das Original geht nur weg, wenn das ausdrücklich angekreuzt wurde. */
@Composable
private fun ReplaceDialog(m: Media, new: Refresher.Saved, motion: Boolean, actions: ReviseActions) {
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
                if (motion) Text("Das Original ist ein Bewegungsfoto. Das kurze Video darin wäre weg.", Modifier.padding(top = 8.dp), color = Yellow)
                Row(Modifier.padding(top = 12.dp).clip(RoundedCornerShape(10.dp)).clickable { sure = !sure }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(sure, { sure = it }, colors = CheckboxDefaults.colors(checkedColor = Yellow, checkmarkColor = Color.Black))
                    Text("Ich habe verglichen. Das neue ist besser, das Original darf weg.", fontSize = 15.sp)
                }
            }
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                MainButton("Original aussortieren", Modifier.fillMaxWidth(), enabled = sure) { actions.decide(true) }
                MainButton("Beide behalten", Modifier.fillMaxWidth(), color = Color(0xFF34343A)) { actions.decide(false) }
                TextButton(actions.discardNew, Modifier.fillMaxWidth()) { Text("Neues Foto verwerfen", color = Color.White) }
            }
        },
        containerColor = Panel,
    )
}

/** Was die App in den Papierkorb gelegt hat. Erst das Leeren macht Speicher frei. */
@Composable
fun TrashScreen(all: List<Gallery.Gone>, onRestore: () -> Unit, onEmpty: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        TopBar("Papierkorb", onBack)
        val size = sizeText(all.sumOf { it.size })
        if (all.isEmpty()) Notice("Der Papierkorb ist leer", "Was du links wegwischst, landet nach deiner Bestätigung hier.") {}
        else Notice(
            if (all.size == 1) "1 Datei, $size" else "${all.size} Dateien, $size",
            "Der Platz wird erst frei, wenn du den Papierkorb leerst. Sonst löscht Android alles von selbst nach ${Gallery.TRASH_DAYS} Tagen.",
        ) {
            MainButton("Endgültig löschen, $size frei", Modifier.fillMaxWidth(), onClick = onEmpty)
            MainButton("Alles wiederherstellen", Modifier.fillMaxWidth().padding(top = 10.dp), color = Panel, onClick = onRestore)
        }
    }
}
