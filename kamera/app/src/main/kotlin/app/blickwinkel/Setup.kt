package app.blickwinkel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Grid
import app.blickwinkel.composer.Habit
import app.blickwinkel.composer.Flair
import app.blickwinkel.composer.Reach

/** Kopf einer Unterseite mit Weg zurück. */
@Composable
fun BackHead(title: String, onBack: () -> Unit, end: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    IconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", onClick = onBack)
    Text(title, Modifier.weight(1f).padding(start = 4.dp), style = Heading)
    end()
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Edge))

@Composable
private fun Entry(title: String, text: String, onClick: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp)) {
    Text(title, style = Label, fontSize = Heading.fontSize * 0.9f)
    Text(text, Modifier.padding(top = 2.dp))
}

@Composable
private fun Toggle(title: String, text: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = Label, fontSize = Heading.fontSize * 0.9f)
        Text(text, Modifier.padding(top = 2.dp))
    }
    Switch(on, null, colors = SwitchDefaults.colors(checkedThumbColor = Ink, checkedTrackColor = Yellow, uncheckedThumbColor = Soft, uncheckedTrackColor = Panel, uncheckedBorderColor = Edge))
}

/** [numbers]: was die App über sich selbst gezählt hat, nur auf diesem Handy. */
@Composable
fun SettingsScreen(
    auto: Boolean, onAuto: (Boolean) -> Unit, grid: Grid, onGrid: (Grid) -> Unit, onward: Boolean, onOnward: (Boolean) -> Unit, version: String, numbers: String?,
    reach: Reach, onReach: (Reach) -> Unit, habit: Habit, onForget: () -> Unit, ultra: Boolean, onUltra: (Boolean) -> Unit,
    onButton: () -> Unit, onHelp: () -> Unit, onReport: () -> Unit, onLicenses: () -> Unit, onBack: () -> Unit,
    onSave: () -> Unit = {}, onRead: () -> Unit = {}, working: String? = null, flair: Flair = Flair(), onForgetFlair: () -> Unit = {}, onCheck: () -> Unit = {},
) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead("Einstellungen", onBack)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Toggle("Von selbst suchen", "Die Suche startet, sobald du das Handy ruhig hältst. Aus: nur, wenn du auf „Suchen“ tippst.", auto, onAuto)
        Line()
        Toggle("Ultraweit von selbst", "Aus: Die Suche bleibt bei 1x und näher, das wirkt natürlicher. An: Findet sie nichts Klares, schaut sie auch mit 0,6x.", ultra, onUltra)
        Line()
        Column(Modifier.padding(vertical = 14.dp)) {
            Text("Wie nah ran", Modifier.padding(horizontal = 16.dp), style = Label, fontSize = Heading.fontSize * 0.9f)
            if (reach == Reach.LEARN) Text(Likes.summary(habit), Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp))
            OptionRow(Modifier.padding(top = 10.dp)) {
                Reach.entries.forEach { r -> Option(r.title, r == reach) { onReach(r) } }
            }
            if (reach == Reach.LEARN && habit.count > 0) QuietButton("Gelerntes vergessen", Modifier.padding(start = 4.dp), Soft, onForget)
        }
        Line()
        Column(Modifier.padding(vertical = 14.dp)) {
            Text("Deine Filter", Modifier.padding(horizontal = 16.dp), style = Label, fontSize = Heading.fontSize * 0.9f)
            Text(Likes.summary(flair), Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp))
            if (flair.count > 0) QuietButton("Filter vergessen", Modifier.padding(start = 4.dp), Soft, onForgetFlair)
        }
        Line()
        Column(Modifier.padding(vertical = 14.dp)) {
            Text("Nach dem Foto", Modifier.padding(horizontal = 16.dp), style = Label, fontSize = Heading.fontSize * 0.9f)
            OptionRow(Modifier.padding(top = 10.dp)) {
                Option("Gleich ansehen", !onward) { onOnward(false) }
                Option("Weiter fotografieren", onward) { onOnward(true) }
            }
        }
        Line()
        Column(Modifier.padding(vertical = 14.dp)) {
            Text("Hilfslinien", Modifier.padding(horizontal = 16.dp), style = Label, fontSize = Heading.fontSize * 0.9f)
            OptionRow(Modifier.padding(top = 10.dp)) { Grid.entries.forEach { g -> Option(if (g == Grid.OFF) "Aus" else g.title, g == grid) { onGrid(g) } } }
        }
        Line()
        Entry("Mit der Seitentaste starten", "Handy-Einstellungen, „Erweiterte Funktionen“, „Funktionstaste“, „Zweimal drücken“: dort Blickwinkel wählen.", onButton)
        Line()
        Entry("So geht’s", "In drei Schritten zum Foto", onHelp)
        Line()
        Column(Modifier.padding(vertical = 14.dp)) {
            Text("Sichern", Modifier.padding(horizontal = 16.dp), style = Label, fontSize = Heading.fontSize * 0.9f)
            Text("Für ein neues Handy: Bearbeitungen, eigene Filter und Posen, Schätze und Einstellungen in einer Datei. Die Fotos selbst sind nicht dabei.", Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp))
            if (working != null) Text(working, Modifier.padding(horizontal = 16.dp, vertical = 14.dp), color = Yellow, style = Label)
            else Row(Modifier.padding(start = 4.dp)) {
                QuietButton("Jetzt sichern", color = Yellow, onClick = onSave)
                QuietButton("Einlesen", onClick = onRead)
            }
        }
        Line()
        Entry("Selbsttest", "Prüft Motivsuche, Kamera, Galerie und Speicher und sagt, was zu tun ist, wenn etwas hakt.", onCheck)
        Line()
        Entry("Bericht teilen", (numbers ?: "Noch keine Suche gezählt.") + " Hilft beim Verbessern, wenn etwas hakt. Ohne Fotos und ohne Ort, und nur, wenn du ihn selbst verschickst.", onReport)
        Line()
        Entry("Lizenzen", "Schrift und Bilderkennung aus freien Projekten", onLicenses)
        Line()
        Text("Blickwinkel $version. Die App hat keinen Zugang zum Internet, deine Fotos bleiben auf dem Handy.", Modifier.padding(16.dp), style = Small)
    }
}

@Composable
fun TextScreen(title: String, text: String, onBack: () -> Unit) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead(title, onBack)
    Text(text, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp))
}

/** Kurze Erklärung beim ersten Start und unter Einstellungen. */
@Composable
fun IntroScreen(button: String, onDone: () -> Unit) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding().padding(horizontal = 24.dp)) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.Center) {
        Spacer(Modifier.height(24.dp))
        Text("Halt drauf.\nDen Ausschnitt finde ich.", style = Title)
        Spacer(Modifier.height(28.dp))
        Step(0, "Weit draufhalten", "Zeig mir die ganze Szene und halt kurz still. Es muss noch nicht gut aussehen.")
        Step(1, "Der Linie folgen", "Der gelbe Rahmen ist dein Foto. Beweg das Handy dorthin, ich zoome ran.")
        Step(2, "Abdrücken", "Ist der Rahmen grün, passt alles. Filter und Zuschnitt schlage ich danach vor.")
    }
    ActionButton(button, Modifier.fillMaxWidth().padding(vertical = 16.dp), strong = true, onClick = onDone)
}

@Composable
private fun Step(n: Int, title: String, text: String) = Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
    Canvas(Modifier.size(84.dp, 112.dp)) { scene(n) }
    Column(Modifier.weight(1f).widthIn(max = 420.dp)) {
        Text(title, style = Heading)
        Text(text, Modifier.padding(top = 4.dp))
    }
}

/** Dieselbe kleine Landschaft in drei Schritten: ganz, mit Weg zum Rahmen, und der fertige Ausschnitt. */
private fun DrawScope.scene(n: Int) {
    val w = size.width
    val h = size.height
    drawRoundRect(Panel, cornerRadius = CornerRadius(3.dp.toPx()))
    val zoom = if (n == 2) 1.75f else 1f
    val cx = if (n == 2) 0.68f else 0.5f
    val cy = if (n == 2) 0.62f else 0.5f
    fun at(x: Float, y: Float) = Offset(((x - cx) * zoom + 0.5f) * w, ((y - cy) * zoom + 0.5f) * h)
    val inner = Path().apply { addRect(Rect(Offset.Zero, size)) }
    drawContext.canvas.save()
    drawContext.canvas.clipPath(inner)
    drawPath(Path().apply { moveTo(at(-0.3f, 0.7f)); lineTo(at(0.2f, 0.42f)); lineTo(at(0.42f, 0.58f)); lineTo(at(0.75f, 0.36f)); lineTo(at(1.3f, 0.7f)); close() }, Edge)
    drawRect(Soft.copy(alpha = 0.35f), at(-0.5f, 0.7f), Size(w * 2 * zoom, h * zoom))
    // Ein Baum am Horizont
    drawLine(Paper, at(0.7f, 0.72f), at(0.7f, 0.6f), 2.dp.toPx() * zoom)
    drawCircle(Paper, 0.075f * w * zoom, at(0.7f, 0.56f))
    drawContext.canvas.restore()
    if (n == 1) {
        val r = Rect(0.44f * w, 0.4f * h, 0.94f * w, 0.84f * h)
        drawRoundRect(Yellow, r.topLeft, r.size, CornerRadius(2.dp.toPx()), Stroke(2.5.dp.toPx()))
        val dash = 4.dp.toPx()
        drawLine(Yellow, Offset(0.16f * w, 0.2f * h), r.center, 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
    }
    if (n == 2) {
        val i = 5.dp.toPx()
        handStroke(handFrame(Rect(i, i, w - i, h - i), 3.dp.toPx()), 1f, Green, 3.dp)
    }
}

private fun Path.moveTo(o: Offset) = moveTo(o.x, o.y)
private fun Path.lineTo(o: Offset) = lineTo(o.x, o.y)
