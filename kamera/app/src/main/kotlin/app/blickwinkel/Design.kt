package app.blickwinkel

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Gestaltung „Kontaktbogen“: Früher lagen alle Bilder eines Films klein nebeneinander auf einem Bogen, am Rand standen
 * gelbe Bildnummern, und das beste wurde mit Fettstift umrandet. Genau das macht diese App auch.
 *
 * - Das Foto ist der Star: neutrale dunkle Flächen, kaum Rundungen, keine Verläufe.
 * - Bernstein (Farbe der Filmrand-Schrift) heißt „gewählt“ oder „hier tippen“, Rot „weg“, Grün „passt“. Sonst keine Farben.
 * - Werkzeuge sind genau und gerade, nur die eigene Auswahl ist von Hand markiert.
 */
val Yellow = Color(0xFFFFC233)
val Green = Color(0xFF5FDD7A)
val Red = Color(0xFFFF5F4A)

/** Grundfläche, darauf liegende Flächen, Trennlinien. */
val Ink = Color(0xFF0F0F0E)
val Panel = Color(0xFF1D1D1B)
val Edge = Color(0xFF353532)
val Paper = Color(0xFFF5F3EE)
val Soft = Color(0xFFB4B1A8)

val Corner = RoundedCornerShape(6.dp)
val FrameCorner = RoundedCornerShape(3.dp)

/** Schmal für Beschriftungen, Zahlen und Knöpfe; normal breit zum Lesen. Barlow ist an Beschriftungen auf Schildern und Technik angelehnt. */
val Narrow = FontFamily(Font(R.font.barlow_semi_medium, FontWeight.Medium), Font(R.font.barlow_semi_semibold, FontWeight.SemiBold))
val Reading = FontFamily(Font(R.font.barlow_medium, FontWeight.Medium), Font(R.font.barlow_semibold, FontWeight.SemiBold))

val Title = TextStyle(fontFamily = Narrow, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 34.sp, color = Paper)
val Heading = TextStyle(fontFamily = Narrow, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 25.sp, color = Paper)
val Label = TextStyle(fontFamily = Narrow, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 19.sp, color = Paper)
val Small = TextStyle(fontFamily = Narrow, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 16.sp, color = Soft)
val Body = TextStyle(fontFamily = Reading, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 23.sp, color = Soft)

@Composable
fun BlickwinkelTheme(content: @Composable () -> Unit) {
    val base = Typography()
    fun TextStyle.own() = copy(fontFamily = Reading)
    MaterialTheme(
        darkColorScheme(primary = Yellow, onPrimary = Ink, background = Ink, surface = Ink, onSurface = Paper, onSurfaceVariant = Soft),
        typography = base.copy(
            headlineSmall = Heading, bodyLarge = base.bodyLarge.own(), bodyMedium = base.bodyMedium.own().copy(fontSize = 16.sp, lineHeight = 23.sp), labelLarge = Label,
        ),
    ) { CompositionLocalProvider(LocalTextStyle provides Body) { content() } }
}

/** Von Hand gezogener Strich um [r]: leicht schief, die Enden laufen übereinander, wie mit Fettstift. */
fun handFrame(r: Rect, wobble: Float) = Path().apply {
    val w = wobble
    moveTo(r.left + r.width * 0.10f, r.top - w * 0.2f)
    quadraticTo(r.center.x, r.top + w * 0.9f, r.right + w * 0.2f, r.top + w * 0.1f)
    quadraticTo(r.right - w * 0.9f, r.center.y, r.right - w * 0.1f, r.bottom + w * 0.3f)
    quadraticTo(r.center.x, r.bottom - w * 0.8f, r.left - w * 0.2f, r.bottom - w * 0.1f)
    quadraticTo(r.left + w * 0.9f, r.center.y, r.left + w * 0.3f, r.top - w * 0.5f)
    quadraticTo(r.left + r.width * 0.2f, r.top + w * 0.9f, r.left + r.width * 0.36f, r.top + w * 0.6f)
}

fun DrawScope.handStroke(path: Path, part: Float, color: Color, width: Dp) {
    val m = PathMeasure().apply { setPath(path, false) }
    val seen = Path()
    m.getSegment(0f, m.length * part, seen, true)
    drawPath(seen, color, style = Stroke(width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Markiert die Auswahl. Der Strich zieht sich beim Antippen einmal herum. */
fun Modifier.marked(on: Boolean, inset: Dp = 2.dp): Modifier = composed {
    val part by animateFloatAsState(if (on) 1f else 0f, tween(if (on) 380 else 90), label = "strich")
    drawWithContent {
        drawContent()
        if (part > 0f) {
            val i = inset.toPx()
            val path = handFrame(Rect(i, i, size.width - i, size.height - i), 3.dp.toPx())
            handStroke(path, part, Color.Black.copy(alpha = 0.35f), 5.dp)
            handStroke(path, part, Yellow, 3.dp)
        }
    }
}

/** Strich unter dem gewählten Wort. */
fun Modifier.underlined(on: Boolean): Modifier = composed {
    val part by animateFloatAsState(if (on) 1f else 0f, tween(if (on) 240 else 90), label = "unterstrich")
    drawWithContent {
        drawContent()
        if (part > 0f) {
            val y = size.height - 5.dp.toPx()
            val x = 2.dp.toPx()
            handStroke(Path().apply { moveTo(x, y + 1.dp.toPx()); quadraticTo(size.width * 0.45f, y - 2.5.dp.toPx(), size.width - x, y) }, part, Yellow, 3.dp)
        }
    }
}

/** Die vier Orte der App. Sie stehen immer unten, an derselben Stelle. */
enum class Place(val title: String) { PHOTOS("Fotos"), CAMERA("Kamera"), POSES("Posen"), SORT("Aufräumen") }

@Composable
fun NavBar(now: Place, go: (Place) -> Unit) = Row(Modifier.fillMaxWidth().height(50.dp), verticalAlignment = Alignment.CenterVertically) {
    Place.entries.forEach { p ->
        val on = p == now
        Box(Modifier.weight(1f).fillMaxHeight().selectable(on, role = Role.Tab) { if (!on) go(p) }, Alignment.Center) {
            Tight { Text(p.title, Modifier.underlined(on).padding(vertical = 10.dp), style = Label, fontSize = 17.sp, color = if (on) Paper else Soft, maxLines = 1, softWrap = false) }
        }
    }
}

/** Kopf einer Seite: großer Titel links, höchstens eine Aktion rechts. */
@Composable
fun PageHead(title: String, note: String? = null, end: @Composable RowScope.() -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = Title)
        if (note != null) Text(note, style = Small, color = Soft)
    }
    end()
}

@Composable
fun IconButton(icon: ImageVector, label: String, on: Boolean = false, onClick: () -> Unit) =
    Box(Modifier.size(48.dp).clip(Corner).clickable(onClickLabel = label, onClick = onClick), Alignment.Center) {
        Icon(icon, label, tint = if (on) Yellow else Paper, modifier = Modifier.size(24.dp))
    }

/** Symbol mit Wort daneben, für Aktionen, die man sofort verstehen soll. [menu]: Der Pfeil zeigt, dass es etwas auszuwählen gibt. */
@Composable
fun WordButton(icon: ImageVector, text: String, on: Boolean = false, modifier: Modifier = Modifier, menu: Boolean = false, onClick: () -> Unit) = Row(
    modifier.height(48.dp).clip(Corner).clickable(onClick = onClick).padding(horizontal = 10.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
) {
    Icon(icon, null, tint = if (on) Yellow else Paper, modifier = Modifier.size(22.dp))
    Text(text, Modifier.weight(1f, fill = false), style = Label, color = if (on) Yellow else Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (menu) Icon(Icons.Rounded.ExpandMore, null, tint = Soft, modifier = Modifier.size(18.dp))
}

/** [strong]: der eine wichtigste Knopf der Seite. */
@Composable
fun ActionButton(text: String, modifier: Modifier = Modifier, strong: Boolean = false, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) = Box(
    // Solange er nichts tut, soll er auch nicht leuchten
    modifier.heightIn(min = 50.dp).clip(Corner).background(if (!enabled) Panel else if (danger) Red else if (strong) Yellow else Panel).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 5.dp, vertical = 8.dp),
    Alignment.Center,
) { Text(text, style = Label, fontSize = 16.sp, color = if (!enabled) Paper.copy(alpha = 0.38f) else if (strong || danger) Ink else Paper, textAlign = TextAlign.Center) }

/** Für enge Stellen, an denen jedes Wort ganz zu lesen sein muss: Hier wächst die Schrift höchstens bis [most] mit. */
@Composable
fun Tight(most: Float = 1f, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, minOf(d.fontScale, most)), content = content)
}

@Composable
fun QuietButton(text: String, modifier: Modifier = Modifier, color: Color = Paper, onClick: () -> Unit) =
    Box(modifier.heightIn(min = 48.dp).clip(Corner).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp), Alignment.Center) { Text(text, style = Label, color = color, textAlign = TextAlign.Center) }

/** Eine von mehreren Möglichkeiten. [changed]: kleiner Punkt, hier ist etwas verstellt. Zu treffen ist sie etwas höher, als sie aussieht. */
@Composable
fun Option(text: String, on: Boolean, changed: Boolean = false, onClick: () -> Unit) = Box(Modifier.whenOnShown(on).height(48.dp).clip(Corner).selectable(on, onClick = onClick), Alignment.Center) {
    Row(
        Modifier.height(40.dp).widthIn(min = 44.dp).background(if (on) Paper else Panel, Corner).padding(horizontal = 12.dp),
        Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        Text(text, style = Label, color = if (on) Ink else Paper, maxLines = 1)
        if (changed) Box(Modifier.size(6.dp).background(if (on) Ink else Yellow, RoundedCornerShape(3.dp)))
    }
}

/** An oder aus, unabhängig von den anderen: Ein gelber Haken zeigt, dass es an ist. */
@Composable
fun Switch(text: String, on: Boolean, onClick: () -> Unit) = Box(Modifier.height(48.dp).clip(Corner).toggleable(on, role = Role.Checkbox) { onClick() }, Alignment.Center) {
    Row(
        Modifier.height(40.dp).background(Panel, Corner).border(1.5.dp, if (on) Yellow else Edge, Corner).padding(horizontal = 12.dp),
        Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (on) Icon(Icons.Rounded.Check, null, tint = Yellow, modifier = Modifier.size(18.dp))
        Text(text, style = Label, color = if (on) Yellow else Paper, maxLines = 1)
    }
}

/** Rollt eine Reihe so, dass das Gewählte zu sehen ist. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.whenOnShown(on: Boolean): Modifier = composed {
    val into = remember { BringIntoViewRequester() }
    LaunchedEffect(on) { if (on) into.bringIntoView() }
    bringIntoViewRequester(into)
}

/** Reiter mit Strich darunter. */
@Composable
fun TabWord(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.height(46.dp).selectable(on, role = Role.Tab, onClick = onClick), Alignment.Center) {
        Text(text, Modifier.underlined(on).padding(vertical = 10.dp), style = Label, color = if (on) Paper else Soft, maxLines = 1, overflow = TextOverflow.Clip)
    }

/** Regler wie die Skala an einem Objektiv: feine Striche, ein bernsteinfarbener Zeiger. [zero]: Lage des langen Nullstrichs, 0..1. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Scale(value: Float, onChange: (Float) -> Unit, label: String, modifier: Modifier = Modifier, range: ClosedFloatingPointRange<Float> = 0f..1f, zero: Float = 0f, enabled: Boolean = true) {
    val alpha = if (enabled) 1f else 0.35f
    Slider(
        value, onChange, modifier.semantics { contentDescription = label }, enabled, valueRange = range,
        thumb = { Box(Modifier.size(20.dp, 34.dp), Alignment.Center) { Box(Modifier.width(3.dp).fillMaxHeight().background(Yellow.copy(alpha = alpha), RoundedCornerShape(2.dp))) } },
        track = { s ->
            val at = ((s.value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
            Canvas(Modifier.fillMaxWidth().height(34.dp)) {
                val n = 40
                for (i in 0..n) {
                    val p = i / n.toFloat()
                    val lit = p in minOf(at, zero)..maxOf(at, zero) && at != zero
                    val h = size.height * (if (abs(p - zero) < 0.5f / n) 0.72f else if (i % 5 == 0) 0.46f else 0.26f)
                    drawLine((if (lit) Yellow else Soft).copy(alpha = alpha * (if (lit) 0.9f else 0.5f)), Offset(p * size.width, center.y - h / 2), Offset(p * size.width, center.y + h / 2), 1.5.dp.toPx())
                }
            }
        },
    )
}

/** Leere Seite oder Frage: sagt, was los ist, und bietet den nächsten Schritt an. */
@Composable
fun Notice(title: String, text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) =
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), Arrangement.Center) {
        Text(title, style = Heading, fontSize = 24.sp, lineHeight = 29.sp)
        Text(text, Modifier.padding(top = 10.dp, bottom = 20.dp))
        action()
    }

fun percentText(v: Float, signed: Boolean) = (v * 100).roundToInt().let { if (signed && it > 0) "+$it" else "$it" }
