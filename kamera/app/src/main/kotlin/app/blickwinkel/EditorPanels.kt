package app.blickwinkel

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.drawscope.Stroke as Pen
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.Air
import app.blickwinkel.composer.Bystanders
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Knob
import app.blickwinkel.composer.Leveling
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mix
import app.blickwinkel.composer.MixColor
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Tune
import app.blickwinkel.composer.Zone
import app.blickwinkel.composer.curveAt
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun Clean(w: Wiping, brush: Float, onBrush: (Float) -> Unit) {
    Text(
        if (w.busy) "Ich male die Stelle neu …" else if (w.people.isNotEmpty()) "Tipp an, wer weg soll. Alles andere übermalst du." else if (w.spots == 0) "Mal über das, was stört. Beim Loslassen ist es weg." else "Weg ist es. Den Filter siehst du in den anderen Werkzeugen.",
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), style = Label, color = Soft,
    )
    KnobSlider("Pinsel", brush, false, reset = 0.35f, onChange = onBrush)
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
internal fun Effects(canBlur: Boolean, canSplash: Boolean, lens: Boolean, onLens: (Boolean) -> Unit, edit: Edit, onEdit: (Edit) -> Unit) {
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
private fun Chips(modifier: Modifier = Modifier, content: @Composable () -> Unit) = OptionRow(modifier.padding(vertical = 1.dp), content)

@Composable
private fun KnobSlider(label: String, value: Float, signed: Boolean, enabled: Boolean = true, flat: Boolean = false, reset: Float = 0f, text: (Float) -> String = { percentText(it, signed) }, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().height(if (flat) 36.dp else 48.dp).padding(start = 16.dp, end = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Tight(1.15f) { Text(label, Modifier.width(80.dp), style = Label, maxLines = 1, softWrap = false) }
        Scale(value, onChange, label, Modifier.weight(1f), if (signed) -1f..1f else 0f..1f, if (signed) 0.5f else 0f, enabled)
        // Antippen setzt zurück
        Tight(1.1f) {
            Text(
                text(value), Modifier.width(48.dp).clip(Corner).clickable(enabled, onClickLabel = "Zurücksetzen") { onChange(reset) }.padding(vertical = if (flat) 8.dp else 14.dp, horizontal = 4.dp),
                style = Label, textAlign = TextAlign.End, maxLines = 1, softWrap = false,
            )
        }
    }
}

/** Versionen nebeneinander: antippen, fertig. Auto steht immer vorne; [ready] beginnt mit der Empfehlung, die trägt „Tipp“. */
@Composable
internal fun Ready(ready: List<Pair<Proposal, Bitmap>>?, hunt: Hunt, plain: Bitmap?, edit: Edit, onEdit: (Edit) -> Unit) {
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
                Picture(image, p.find?.let { it.name ?: motifText(it.motif) } ?: if (p.model) "Vorbild" else if (p.blur > 0f) "Tiefe" else if (p.close) "${p.look.title}, näher" else p.look.title, edit.matches(p), Modifier.size(84.dp, 112.dp), if (p.find != null) "Fund" else "Tipp".takeIf { p == best }, "Version wählen") { onEdit(edit.with(p)) }
            }
            // Ganz am Ende der Weg zurück zum unberührten Foto
            val untouched = Edit(look = Look.ORIGINAL, straight = false, mood = edit.mood, face = edit.face)
            Picture(plain, "Original", edit == untouched, Modifier.size(84.dp, 112.dp), label = "Alles auf Anfang") { onEdit(untouched) }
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
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Picture(image: Bitmap?, title: String, on: Boolean, size: Modifier, tag: String? = null, label: String, onHold: Pair<String, () -> Unit>? = null, onClick: () -> Unit) =
    Column(
        Modifier.whenOnShown(on).clip(Corner).semantics { selected = on }.combinedClickable(onClickLabel = label, onLongClickLabel = onHold?.first, onLongClick = onHold?.second, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(size.marked(on).padding(4.dp).background(Panel)) {
            image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (tag != null) Text(tag, Modifier.align(Alignment.TopStart).padding(5.dp).background(Yellow, FrameCorner).padding(horizontal = 6.dp, vertical = 1.dp), style = Small, color = Ink)
        }
        Text(title, Modifier.padding(top = 2.dp, bottom = 4.dp), style = Label, color = if (on) Yellow else Paper, maxLines = 1)
    }

@Composable
internal fun Looks(previews: Map<Look, Bitmap>, own: OwnFilters, edit: Edit, onEdit: (Edit) -> Unit) {
    var asked by remember { mutableStateOf<OwnFilter?>(null) }
    val size = Modifier.size(70.dp, 90.dp)
    @Composable
    fun one(l: Look) = Picture(previews[l], l.title, l == edit.look && edit.palette == null, size, label = "Filter wählen") { onEdit(edit.use(l)) }
    Pictures {
        one(Look.AUTO)
        // Farben von irgendeinem Bild holen, das einem gefällt
        Tile(Icons.Rounded.AddPhotoAlternate, "Aus Bild", "Bild aussuchen, dessen Farben du haben willst", size, own.busy, own.add)
        own.all.forEach { (f, image) ->
            Picture(image, f.name, edit.palette == f.palette, size, label = "Filter wählen", onHold = "Filter löschen" to { asked = f }) { onEdit(edit.use(f.palette)) }
        }
        Look.entries.forEach { if (it != Look.AUTO) one(it) }
    }
    KnobSlider("Stärke", edit.amount, false, !edit.plain, reset = 1f) { onEdit(edit.copy(amount = it)) }
    asked?.let { f ->
        AlertDialog(
            { asked = null }, confirmButton = { QuietButton("Löschen", color = Red) { asked = null; own.remove(f) } }, dismissButton = { QuietButton("Behalten") { asked = null } },
            title = { Text("„${f.name}“ löschen?") }, text = { Text("Fotos, die ihn schon benutzen, bleiben, wie sie sind.") }, containerColor = Panel, shape = Corner,
        )
    }
}

/** Werkzeuge, die mehr Platz brauchen als ein Regler. */
private enum class Tool(val title: String) { CURVE("Kurve"), MIXER("Mischer"), SPLIT("Einfärben") }

/** Licht und Farbe: links, wo es wirken soll, daneben die Regler, darunter ziehen. */
@Composable
internal fun Knobs(zones: List<Zone>, edit: Edit, onEdit: (Edit) -> Unit) {
    val knobs = Knob.entries.filter { it.group == Knob.Group.LIGHT || it.group == Knob.Group.COLOR }
    var knob by remember { mutableStateOf(knobs.first()) }
    var tool by remember { mutableStateOf<Tool?>(null) }
    var picked by remember { mutableStateOf<Zone?>(null) }
    // Nach dem Putzen kann ein Bereich fehlen
    val zone = picked?.takeIf { it in zones }
    val t = edit.tuneOf(zone)
    fun set(n: Tune) = onEdit(edit.withTune(zone, n))
    when (val x = tool) {
        null -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (zones.isNotEmpty()) Where(zones, zone, edit) { picked = it }
                Chips(Modifier.weight(1f)) {
                    knobs.filter { it.group == Knob.Group.LIGHT }.forEach { k -> Option(k.title, k == knob, t[k] != 0f) { knob = k } }
                    Option(Tool.CURVE.title, false, t.curve != Tune.FLAT) { tool = Tool.CURVE }
                    knobs.filter { it.group == Knob.Group.COLOR }.forEach { k -> Option(k.title, k == knob, t[k] != 0f) { knob = k } }
                    Option(Tool.MIXER.title, false, t.mix.isNotEmpty()) { tool = Tool.MIXER }
                    Option(Tool.SPLIT.title, false, t[Knob.SHADOW_COLOR] != 0f || t[Knob.LIGHT_COLOR] != 0f) { tool = Tool.SPLIT }
                }
            }
            KnobSlider(knob.title, t[knob], knob.signed) { set(t.with(knob, it)) }
        }
        else -> {
            val back: @Composable () -> Unit = { WordButton(Icons.AutoMirrored.Rounded.ArrowBack, if (zone == null) x.title else "${x.title}, ${zone.title}") { tool = null } }
            when (x) {
                Tool.CURVE -> Curve(t.curve, back) { set(t.copy(curve = it)) }
                Tool.MIXER -> Mixer(t, back, ::set)
                Tool.SPLIT -> Split(t, back, ::set)
            }
        }
    }
}

/** Auswahl, wo die Regler wirken: im ganzen Foto oder nur in einem Bereich. */
@Composable
private fun Where(zones: List<Zone>, zone: Zone?, edit: Edit, onPick: (Zone?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(start = 6.dp)) {
        WordButton(Icons.Rounded.CenterFocusStrong, zone?.title ?: "Überall", on = zone != null, menu = true) { open = true }
        DropdownMenu(open, { open = false }, containerColor = Panel, shape = Corner) {
            (listOf<Zone?>(null) + zones).forEach { z ->
                val used = !edit.tuneOf(z).neutral
                DropdownMenuItem(
                    { Text(z?.let { "Nur ${it.title}" } ?: "Überall", style = Label, fontSize = 16.sp, color = if (z == zone) Yellow else Paper) },
                    { open = false; onPick(z) }, trailingIcon = if (used) ({ Box(Modifier.size(6.dp).background(Yellow, CircleShape)) }) else null,
                )
            }
        }
    }
}

/** Gradationskurve mit fünf Punkten; der nächste Punkt folgt dem Finger. „Zurücksetzen“ macht sie wieder gerade. */
@Composable
private fun Curve(points: List<Float>, back: @Composable () -> Unit, onChange: (List<Float>) -> Unit) {
    val now by rememberUpdatedState(points)
    val change by rememberUpdatedState(onChange)
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), Arrangement.SpaceBetween) {
        back()
        if (points != Tune.FLAT) QuietButton("Zurücksetzen", color = Yellow) { onChange(Tune.FLAT) }
    }
    Canvas(
        Modifier.fillMaxWidth().height(114.dp).padding(horizontal = 24.dp).semantics { contentDescription = "Kurve" }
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
private fun Mixer(t: Tune, back: @Composable () -> Unit, set: (Tune) -> Unit) {
    var color by remember { mutableStateOf(MixColor.ORANGE) }
    val m = t.mix[color] ?: Mix()
    Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        back()
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            MixColor.entries.forEach { c ->
                Box(
                    Modifier.size(44.dp, 48.dp).clip(CircleShape).selectable(c == color) { color = c }.semantics { contentDescription = c.title }, Alignment.Center,
                ) {
                    Box(Modifier.size(34.dp).border(2.dp, if (c == color) Paper else Color.Transparent, CircleShape).padding(5.dp).background(swatch(c), CircleShape), Alignment.Center) {
                        if (c in t.mix) Box(Modifier.size(6.dp).background(Color.Black, CircleShape))
                    }
                }
            }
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
private fun Split(t: Tune, back: @Composable () -> Unit, set: (Tune) -> Unit) {
    var lights by remember { mutableStateOf(false) }
    val hue = if (lights) Knob.LIGHT_HUE else Knob.SHADOW_HUE
    val strength = if (lights) Knob.LIGHT_COLOR else Knob.SHADOW_COLOR
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        back()
        listOf(false to "Schatten", true to "Lichter").forEach { (v, title) ->
            Option(title, v == lights) { lights = v }
        }
    }
    KnobSlider("Farbton", t[hue], false) { set(t.with(hue, it)) }
    KnobSlider("Stärke", t[strength], false) { set(t.with(strength, it)) }
}

/** [wide]: Das Foto liegt quer. */
@Composable
internal fun Crop(edit: Edit, canStraighten: Boolean, lean: Float?, wide: Boolean, onEdit: (Edit) -> Unit) {
    Chips {
        Option("Ganz", edit.format == null) { onEdit(edit.shaped(null, wide)) }
        Format.entries.forEach { f -> Option(f.title, f == edit.format) { onEdit(edit.shaped(f, wide)) } }
        // Beim Quadrat gäbe es nichts zu sehen; aus dem ganzen Foto wird das übliche 3:4
        if (wide && edit.format != Format.SQUARE) Switch("Hochkant", edit.tall) { onEdit(edit.copy(format = edit.format ?: Format.CLASSIC, tall = !edit.tall)) }
    }
    Chips {
        if (canStraighten) Switch("Gerade", edit.straight) { onEdit(edit.copy(straight = !edit.straight)) }
        if (lean != null) Switch("Linien senkrecht", edit.lifted(lean) != 0f) { onEdit(edit.copy(upright = if (edit.lifted(lean) != 0f) 0f else lean)) }
        Option("Drehen", false, edit.turns != 0) { onEdit(edit.turned()) }
        Switch("Spiegeln", edit.flip) { onEdit(edit.mirrored()) }
    }
    KnobSlider("Neigen", edit.tilt / Edit.MAX_TILT, true, flat = true, text = { degrees(it * Edit.MAX_TILT) }) { onEdit(edit.copy(tilt = it * Edit.MAX_TILT)) }
    KnobSlider("Aufrichten", edit.lifted(lean) / Leveling.MAX_PITCH, true, flat = true) { onEdit(edit.copy(upright = it * Leveling.MAX_PITCH)) }
}

@Composable
internal fun Borders(edit: Edit, onEdit: (Edit) -> Unit) {
    Chips { Border.entries.forEach { b -> Option(b.title, b == edit.border) { onEdit(edit.copy(border = b)) } } }
    Chips { Switch("Datum aufs Foto", edit.stamp) { onEdit(edit.copy(stamp = !edit.stamp)) } }
}

/** „+1,5°“ */
private fun degrees(v: Float) = "%+.1f°".format(java.util.Locale.GERMANY, v).let { if (it.drop(1) == "0,0°") "0°" else it }
