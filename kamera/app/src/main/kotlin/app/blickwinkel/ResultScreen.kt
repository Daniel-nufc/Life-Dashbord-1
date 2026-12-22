package app.blickwinkel

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Knob
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mix
import app.blickwinkel.composer.MixColor
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Tune
import app.blickwinkel.composer.curveAt
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Tab(val title: String) { READY("Fertig"), LOOK("Filter"), LIGHT("Licht"), COLOR("Farbe"), EFFECT("Effekte"), CROP("Schnitt"), BORDER("Rahmen") }

private val Panel = Color(0xFF1E1E22)
private val Dim = Color.White.copy(alpha = 0.75f)

class ResultActions(
    val back: () -> Unit = {},
    val save: () -> Unit = {},
    val share: () -> Unit = {},
    val instagram: () -> Unit = {},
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
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        PhotoArea(photo, before, note, edit, tab == Tab.CROP, onEdit, Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), Arrangement.SpaceBetween) {
            Tab.entries.forEach { t ->
                Box(Modifier.height(44.dp).clip(CircleShape).clickable { tab = t }.padding(horizontal = 9.dp), Alignment.Center) {
                    Text(t.title, color = if (t == tab) Yellow else Dim, fontSize = 13.sp, fontWeight = if (t == tab) FontWeight.SemiBold else FontWeight.Medium)
                }
            }
        }
        Column(Modifier.fillMaxWidth().height(178.dp), Arrangement.Center) {
            when (tab) {
                Tab.READY -> Ready(ready, edit, onEdit)
                Tab.LOOK -> Looks(previews, edit, onEdit)
                Tab.LIGHT -> Knobs(listOf(Knob.Group.LIGHT), listOf("Kurve"), edit, onEdit)
                Tab.COLOR -> Knobs(listOf(Knob.Group.COLOR), listOf("Mischer", "Einfärben"), edit, onEdit)
                Tab.EFFECT -> Knobs(listOf(Knob.Group.EFFECT), emptyList(), edit, onEdit)
                Tab.CROP -> Crop(edit, canStraighten, onEdit)
                Tab.BORDER -> Borders(edit, onEdit)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
            val dark = ButtonDefaults.buttonColors(containerColor = Panel, contentColor = Color.White)
            val m = Modifier.weight(1f).height(50.dp)
            val tight = PaddingValues(horizontal = 4.dp)
            val ready = !busy && photo != null
            Button(actions.back, m, colors = dark, contentPadding = tight) { Text("Zurück", maxLines = 1) }
            Button(actions.save, m, enabled = ready, colors = dark, contentPadding = tight) { Text("Speichern", maxLines = 1, softWrap = false) }
            Button(actions.share, m, enabled = ready, colors = dark, contentPadding = tight) { Text("Teilen", maxLines = 1) }
            Button(actions.instagram, m, enabled = ready, colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Color.Black), contentPadding = tight) { Text("Insta", fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun PhotoArea(photo: Bitmap?, before: Bitmap?, note: String?, edit: Edit, cropping: Boolean, onEdit: (Edit) -> Unit, modifier: Modifier) {
    var split by remember { mutableFloatStateOf(0.5f) }
    val now by rememberUpdatedState(edit)
    val change by rememberUpdatedState(onEdit)
    Box(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).pointerInput(cropping) {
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
        val changed = edit.look != Look.ORIGINAL || !edit.tune.neutral
        if (photo == null) CircularProgressIndicator(color = Yellow)
        else if (before != null && changed && !cropping) Compare(before, photo, split, 6.dp) { split = it }
        else Image(photo.asImageBitmap(), "Dein Foto", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        (if (cropping) "Ziehen und zoomen" else note)?.let {
            Text(
                it, Modifier.align(Alignment.TopCenter).padding(6.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun Chip(text: String, on: Boolean, marked: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.height(40.dp).clip(CircleShape).background(if (on) Yellow else Panel).clickable(onClick = onClick).padding(horizontal = 14.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
    ) {
        Text(text, color = if (on) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        // Punkt: Dieser Regler ist verstellt
        if (marked) Box(Modifier.size(5.dp).background(if (on) Color.Black else Yellow, CircleShape))
    }
}

@Composable
private fun Chips(content: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun KnobSlider(label: String, value: Float, signed: Boolean, enabled: Boolean = true, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Text(label, Modifier.width(84.dp), color = Dim, fontSize = 13.sp, maxLines = 1)
        Slider(
            value, onChange, Modifier.weight(1f).semantics { contentDescription = label }, enabled = enabled,
            valueRange = (if (signed) -1f else 0f)..1f,
            colors = SliderDefaults.colors(thumbColor = Yellow, activeTrackColor = if (signed) Color(0xFF3A3A40) else Yellow, inactiveTrackColor = Color(0xFF3A3A40)),
        )
        // Antippen setzt zurück
        Text(
            (value * 100).roundToInt().let { if (signed && it > 0) "+$it" else "$it" },
            Modifier.width(40.dp).clickable(onClickLabel = "Zurücksetzen") { onChange(0f) }, color = Color.White, fontSize = 13.sp, textAlign = TextAlign.End,
        )
    }
}

/** Versionen nebeneinander: antippen, fertig. Auto steht immer vorne; [ready] beginnt mit der Empfehlung, die trägt „Tipp“. */
@Composable
private fun Ready(ready: List<Pair<Proposal, Bitmap>>?, edit: Edit, onEdit: (Edit) -> Unit) {
    when {
        ready == null -> Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Yellow)
            Text("Ich mache dir fertige Versionen …", color = Dim, fontSize = 14.sp)
        }
        ready.isEmpty() -> Text("Hier gibt es gerade keine Vorschläge. Schau bei „Filter“.", Modifier.fillMaxWidth().padding(24.dp), color = Dim, fontSize = 14.sp, textAlign = TextAlign.Center)
        else -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
            val best = ready.first().first
            ready.sortedByDescending { it.first.look == Look.AUTO }.forEach { (p, image) ->
                val on = edit.matches(p)
                val shape = RoundedCornerShape(12.dp)
                Column(Modifier.width(80.dp).clip(shape).clickable(onClickLabel = "Version wählen") { onEdit(edit.with(p)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(116.dp).clip(shape).background(Panel).border(2.5.dp, if (on) Yellow else Color.Transparent, shape)) {
                        Image(image.asImageBitmap(), null, Modifier.fillMaxSize().padding(if (on) 4.dp else 0.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                        if (p == best) Text(
                            "Tipp", Modifier.align(Alignment.TopStart).padding(7.dp).background(Yellow, CircleShape).padding(horizontal = 7.dp, vertical = 1.dp),
                            color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(p.look.title, Modifier.padding(vertical = 6.dp), color = if (on) Yellow else Dim, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Looks(previews: Map<Look, Bitmap>, edit: Edit, onEdit: (Edit) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
        Look.entries.forEach { l ->
            val on = l == edit.look
            Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Filter wählen") { onEdit(edit.copy(look = l)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                val shape = RoundedCornerShape(12.dp)
                Box(Modifier.size(66.dp, 86.dp).clip(shape).background(Panel).border(2.5.dp, if (on) Yellow else Color.Transparent, shape)) {
                    previews[l]?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(if (on) 4.dp else 0.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop) }
                }
                Text(l.title, Modifier.padding(vertical = 6.dp), color = if (on) Yellow else Dim, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
    KnobSlider("Stärke", edit.amount, false, edit.look != Look.ORIGINAL) { onEdit(edit.copy(amount = it)) }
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
        knobs.forEach { k -> Chip(k.title, k == knob, t[k] != 0f) { knob = k; tool = null } }
        extra.forEach { x ->
            val used = when (x) {
                "Kurve" -> t.curve != Tune.FLAT
                "Mischer" -> t.mix.isNotEmpty()
                else -> t[Knob.SHADOW_COLOR] != 0f || t[Knob.LIGHT_COLOR] != 0f
            }
            Chip(x, x == tool, used) { tool = x; knob = null }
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
        Modifier.fillMaxWidth().height(120.dp).padding(horizontal = 24.dp).semantics { contentDescription = "Kurve" }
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
            val c = Color.White.copy(alpha = 0.10f)
            drawLine(c, Offset(size.width * i / 4, 0f), Offset(size.width * i / 4, size.height))
            drawLine(c, Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4))
        }
        val path = Path()
        for (i in 0..80) {
            val p = Offset(size.width * i / 80, size.height * (1 - curveAt(points, i / 80f)))
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        drawPath(path, Yellow, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
        points.forEachIndexed { i, y -> drawCircle(Color.White, 6.dp.toPx(), Offset(size.width * i / 4, size.height * (1 - y))) }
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
                Modifier.size(34.dp).clip(CircleShape).border(2.dp, if (c == color) Color.White else Color.Transparent, CircleShape).padding(5.dp).clip(CircleShape)
                    .background(swatch(c)).clickable(onClickLabel = c.title) { color = c }.semantics { contentDescription = c.title },
                Alignment.Center,
            ) { if (c in t.mix) Box(Modifier.size(6.dp).background(Color.Black, CircleShape)) }
        }
    }
    val small = Modifier.height(29.dp)
    Column {
        Box(small) { KnobSlider("Farbton", m.hue, true) { set(t.with(color, m.copy(hue = it))) } }
        Box(small) { KnobSlider("Sättigung", m.saturation, true) { set(t.with(color, m.copy(saturation = it))) } }
        Box(small) { KnobSlider("Helligkeit", m.light, true) { set(t.with(color, m.copy(light = it))) } }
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
            Text(title, Modifier.clip(CircleShape).background(if (v == lights) Color(0xFF3A3A40) else Color.Transparent).clickable { lights = v }.padding(horizontal = 14.dp, vertical = 6.dp), color = Color.White, fontSize = 13.sp)
        }
    }
    KnobSlider("Farbton", t[hue], false) { set(t.with(hue, it)) }
    KnobSlider("Stärke", t[strength], false) { set(t.with(strength, it)) }
}

@Composable
private fun Crop(edit: Edit, canStraighten: Boolean, onEdit: (Edit) -> Unit) {
    Chips {
        Chip("Ganz", edit.format == null) { onEdit(edit.copy(format = null, cropX = 0f, cropY = 0f, cropZoom = 1f)) }
        Format.entries.forEach { f -> Chip(f.title, f == edit.format) { onEdit(edit.copy(format = f)) } }
    }
    Chips {
        if (canStraighten) Chip("Gerade", edit.straight) { onEdit(edit.copy(straight = !edit.straight)) }
        // Nach dem Spiegeln läuft die Drehung andersherum
        Chip("Drehen", edit.turns != 0) { onEdit(edit.copy(turns = Math.floorMod(edit.turns + (if (edit.flip) -1 else 1), 4))) }
        Chip("Spiegeln", edit.flip) { onEdit(edit.copy(flip = !edit.flip)) }
        Chip("Alles auf Anfang", false) { onEdit(Edit()) }
    }
}

@Composable
private fun Borders(edit: Edit, onEdit: (Edit) -> Unit) {
    Chips { Border.entries.forEach { b -> Chip(b.title, b == edit.border) { onEdit(edit.copy(border = b)) } } }
    Chips { Chip("Datum aufs Foto", edit.stamp) { onEdit(edit.copy(stamp = !edit.stamp)) } }
}
