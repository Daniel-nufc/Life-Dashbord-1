package app.blickwinkel

import android.animation.ValueAnimator
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Leveling
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Tilt
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay

/*
 * Direkt nach dem Auslösen: Das Foto liegt als Abzug auf dem Tisch und entwickelt sich einmal vor deinen Augen.
 * Darunter die fertigen Fassungen. Wer selbst Hand anlegen will, geht von hier in den Editor.
 */

/** Eine fertige Fassung. Antippen, und das Foto sieht genau so aus wie [edit]. [plain]: das unberührte Foto. */
class Version(val title: String, val image: Bitmap?, val edit: Edit, val plain: Boolean = false) {
    /** Sieht [e] so aus? Ob der Hintergrund weich ist, hat einen eigenen Schalter und zählt hier nicht. */
    fun fits(e: Edit) = edit.soft(e).same(e)
}

/** Der weiche Hintergrund im Abzug: Er bleibt beim Wechsel der Fassung und kommt so wieder, wie er war, auch mit eigener Stärke und Schärfe. */
internal class Backdrop {
    private var last: Edit? = null
    private var aside: Edit? = null

    /** Von [now] zu [v]. [original]: gerade liegt das Original da. Das ist immer ganz scharf, danach geht es weiter wie davor. */
    fun pick(v: Version, now: Edit, original: Boolean): Edit {
        if (!v.plain) return v.edit.soft(if (original && now.blur == 0f) aside ?: now else now)
        if (!original) aside = now
        return v.edit
    }

    fun flip(now: Edit): Edit {
        if (now.blur == 0f) return last?.let { now.soft(it) } ?: now.copy(blur = SOFT, focusX = null, focusY = null)
        last = now
        // Wer ihn auf dem Original ausschaltet, will ihn danach auch nicht zurück
        aside = null
        return now.copy(blur = 0f)
    }
}

/** So weich wird der Hintergrund, solange niemand am Regler zieht. */
internal const val SOFT = 0.6f

class RevealActions(
    val back: () -> Unit = {},
    /** Wohin es zurückgeht, als Wort auf dem Knopf. */
    val backTo: String = "Zur Kamera",
    val delete: () -> Unit = {},
    val save: () -> Unit = {},
    val instagram: () -> Unit = {},
    val doing: Doing? = null,
    /** In den Editor, mit genau diesem Stand. */
    val edit: () -> Unit = {},
    val pick: (Version) -> Unit = {},
    /** Den Hintergrund weich machen oder wieder scharf; null = hier bringt das nichts, oder es ist noch nicht heraus. */
    val soften: (() -> Unit)? = null,
    /** Teilen und speichern, wenn Vorbild und Foto nebeneinander liegen: dann beide zusammen. */
    val both: (Doing) -> Unit = {},
    /** Zurück in den Sucher mit dem nächsten Vorbild; null = hier gibt es keins. */
    val next: (() -> Unit)? = null,
    /** Das Entwickeln war zu sehen und kommt bei diesem Foto nicht noch einmal. */
    val played: () -> Unit = {},
)

/**
 * Was zur Wahl steht. „Auto“ und „Original“ immer vorn, dann die Empfehlung, wenn sie nicht selbst „Auto“ ist, dann der Rest.
 * [applied]: so ist das Foto gerade fertig geworden. Alle behalten seinen Ausschnitt, denn den hat man beim Fotografieren gewählt.
 * Enger ist nur eine, und die heißt auch so: „Näher“. Dazu, direkt hinter „Original“, der Rahmen aus dem Sucher, wenn beim Abdrücken noch
 * auf ihn gezielt wurde. In [ready] ist er der einzige Fund.
 */
internal suspend fun versionsOf(applied: Edit, ready: List<Pair<Proposal, Bitmap>>, whole: Bitmap, sample: suspend (Edit) -> Bitmap): List<Version> {
    val auto = ready.firstOrNull { (p, _) -> p.look == Look.AUTO && p.palette == null && p.find == null }?.first
    val own = applied.look == Look.AUTO && applied.palette == null
    val first = if (own) applied else if (auto != null) applied.lookOf(auto) else applied.use(Look.AUTO, 1f)
    val (aimed, usual) = ready.partition { it.first.find != null }
    return buildList {
        add(Version("Auto", sample(first), first))
        add(Version("Original", whole, Edit(look = Look.ORIGINAL, straight = false, mood = applied.mood, face = applied.face), plain = true))
        aimed.firstOrNull()?.first?.let { p -> applied.copy(format = p.format, cropX = p.cropX, cropY = p.cropY, cropZoom = p.cropZoom) }?.let { add(Version("Rahmen", sample(it), it)) }
        if (!own) add(Version(if (applied.palette != null) "Vorbild" else applied.look.title, sample(applied), applied))
        for ((p, _) in usual) if (p != auto && !(p.look == applied.look && p.palette == applied.palette)) applied.lookOf(p).let { add(Version(if (p.model) "Vorbild" else p.look.title, sample(it), it)) }
        usual.firstNotNullOfOrNull { (p, _) -> applied.nearer(p, whole.width, whole.height) }?.let { add(Version("Näher", sample(it), it)) }
    }
}

/** Was die App mit dem Foto gemacht hat, in Worten, und nur das. [width] × [height]: das unbearbeitete Foto. */
internal fun storyOf(e: Edit, width: Int, height: Int, tilt: Tilt?): String {
    val lying = PhotoStore.lying(width, height, tilt, e)
    val level = Leveling.of(lying) != null
    val side = e.turns % 2 == 1
    return listOfNotNull(
        "Gedreht".takeIf { e.turns != 0 || e.tilt != 0f },
        "Gerade gerückt".takeIf { level && e.tilt == 0f && abs(lying.roll) in 0.15f..Leveling.MAX_ROLL },
        "Linien senkrecht".takeIf { level && abs(lying.pitch) in 0.4f..<35f },
        "Gespiegelt".takeIf { e.flip },
        "Zugeschnitten".takeIf { PhotoStore.frameOf(if (side) height else width, if (side) width else height, e)?.let { it.width * it.height < 0.98f } == true },
        "Geputzt".takeIf { e.spots.isNotEmpty() },
        "Hintergrund weich".takeIf { e.blur > 0f },
        if (e.plain || e.amount < 0.02f) null else if (e.palette != null) "Farben vom Vorbild" else if (e.look == Look.AUTO) "Farben automatisch" else e.look.title,
        "Gesicht heller".takeIf { !e.plain && (e.face?.gain(e.look == Look.AUTO && e.palette == null, e.amount) ?: 0f) > 0.03f },
        "Angepasst".takeIf { !e.tune.neutral || e.zones.isNotEmpty() || e.air != null || e.splash > 0f || e.border != Border.NONE || e.stamp },
    ).joinToString(" · ").ifEmpty { "Genau so, wie es aufgenommen wurde" }
}

/** Gerät und Tag; ohne Kameradaten lieber nichts als etwas Falsches. */
internal fun takenText(info: PhotoStore.Info, device: String = PhotoStore.deviceName()) =
    if (info.details.isEmpty()) null else "$device · ${SimpleDateFormat("d. MMMM yyyy", Locale.GERMANY).format(info.date)}"

@Composable
internal fun RevealScreen(
    /** Das fertige Foto und deckungsgleich dasselbe ohne Filter. */
    photo: Bitmap?,
    before: Bitmap?,
    /** Das ganze, unberührte Foto; liegt da, solange der Finger auf dem Bild ist. */
    original: Bitmap?,
    /** Bis das Foto fertig ist: das stehen gebliebene Sucherbild. */
    waiting: Bitmap?,
    /** null = wird noch gerechnet. */
    versions: List<Version>?,
    edit: Edit,
    story: String,
    taken: String?,
    /** [photo] ist fertig und darf sich zeigen. */
    developed: Boolean,
    /** Hat es sich hier schon einmal entwickelt? Dann liegt es gleich fertig da. */
    played: Boolean,
    busy: Boolean,
    actions: RevealActions,
    /** Das Vorbild, nach dem fotografiert wurde, so gespiegelt, wie es im Sucher lag. */
    model: Bitmap? = null,
    still: Boolean = !ValueAnimator.areAnimatorsEnabled(),
) {
    val part = remember { Animatable(if (played) 1f else 0f) }
    val come = remember { Animatable(if (played || still) 1f else 0f) }
    var hint by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    /** Dein Foto und das Vorbild nebeneinander. */
    var side by remember { mutableStateOf(false) }
    /** So hoch ist der Abzug allein. Nebeneinander bleibt der Platz, sonst springen die Knöpfe unter dem Finger weg. */
    var tall by remember { mutableIntStateOf(0) }
    /** Der Finger liegt auf dem Bild. */
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { come.animateTo(1f, tween(420, easing = LinearOutSlowInEasing)) }
    LaunchedEffect(developed) {
        if (!developed || part.value == 1f) return@LaunchedEffect
        actions.played()
        if (still) part.snapTo(1f) else part.animateTo(1f, tween(DEVELOP_MS, delayMillis = 200))
        hint = true
        delay(HINT_MS)
        hint = false
    }
    val done = developed && photo != null && before != null
    val on = versions?.indexOfFirst { it.fits(edit) } ?: -1

    /** Die nächste fertige Fassung in dieser Richtung. Das Original wird übersprungen: Das zeigt schon der Finger auf dem Bild. */
    fun step(by: Int) {
        val all = versions ?: return
        var i = on + by
        while (i in all.indices && all[i].plain) i += by
        if (!busy && i in all.indices) actions.pick(all[i])
    }

    @Composable
    fun head() = Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        WordButton(Icons.AutoMirrored.Rounded.ArrowBack, actions.backTo, onClick = actions.back)
        Spacer(Modifier.weight(1f))
        WordButton(Icons.Rounded.DeleteOutline, "Löschen") { asked = true }
    }

    @Composable
    fun table(modifier: Modifier) = BoxWithConstraints(modifier, Alignment.Center) {
        val next by rememberUpdatedState { by: Int -> step(by) }
        val ready by rememberUpdatedState(done && part.value == 1f)
        val gestures = Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (!ready) return@awaitEachGesture
                var resting = true
                val slid = withTimeoutOrNull(HOLD_MS) { awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume() }.also { resting = false } }
                if (slid != null) {
                    var x = 0f
                    val whole = horizontalDrag(slid.id) { x += it.positionChange().x; it.consume() }
                    if (whole && abs(x) > SWIPE.toPx()) next(if (x < 0) 1 else -1)
                } else if (resting) try {
                    held = true
                    hint = false
                    do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
                } finally {
                    held = false
                }
            }
        }
        val under = if (held && original != null) original else if (!done) waiting else if (part.value < 1f) before else photo
        if (side && model != null && done) Row(Modifier.fillMaxWidth().heightIn(min = with(LocalDensity.current) { tall.toDp() }), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            for ((b, name) in listOf(model to "Vorbild", photo!! to "Du")) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.background(Paper, FrameCorner).padding(5.dp)) {
                    Image(b.asImageBitmap(), name, Modifier.fillMaxWidth().aspectRatio(b.width / b.height.toFloat()), contentScale = ContentScale.Crop)
                }
                Text(name, Modifier.padding(top = 6.dp), style = Label)
            }
        } else if (under == null) CircularProgressIndicator(color = Yellow)
        // Wer sich im Editor einen Rahmen ausgesucht hat, bekommt keinen zweiten darum
        else Print(
            under, photo.takeIf { done && !held && part.value < 1f }, part.value, if (held && original != null) "Original" else "Dein Foto",
            if (edit.border == Border.NONE) 9.dp else 0.dp, gestures.onSizeChanged { tall = it.height }.graphicsLayer { alpha = come.value; scaleX = 0.96f + 0.04f * come.value; scaleY = scaleX },
        ) {
            AnimatedVisibility(hint && !edit.same(ORIGINAL), Modifier.align(Alignment.BottomCenter).padding(12.dp), fadeIn(), fadeOut()) { OnPhoto("Halten zeigt das Original", Modifier) }
        }
    }

    @Composable
    fun blurring() = Option("Unschärfe", edit.blur > 0f) { if (!busy) actions.soften?.invoke() }

    @Composable
    fun words() = Column(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 20.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        // Solange das Original daliegt, darf hier nicht stehen, was die App gemacht hat
        if (done && (!busy || actions.doing != null)) Text(if (held) "Original" else story, style = Label, textAlign = TextAlign.Center)
        else Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(15.dp), color = Yellow, strokeWidth = 2.dp)
            Text(if (done) "Einen Moment noch …" else "Dein Foto wird entwickelt …", style = Label)
        }
        if (model == null && taken != null) Text(taken, Modifier.padding(top = 2.dp), style = Small, textAlign = TextAlign.Center)
        if (model != null && done) Tight(1.1f) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Option("Vergleichen", side) { side = !side }
                actions.next?.let { Option("Nächste Pose", false) { if (!busy) it() } }
                // Kommt erst nach zwei, drei Sekunden; der Platz ist schon da, damit die anderen nicht unter dem Finger wegrücken
                if (actions.soften != null) blurring() else Box(Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics { }) { Option("Unschärfe", false) {} }
            }
        }
        AnimatedVisibility(model == null && done && actions.soften != null) { Tight(1.1f) { blurring() } }
    }

    @Composable
    fun reel(size: Modifier) = Box(Modifier.fillMaxWidth(), Alignment.Center) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 3.dp), Arrangement.spacedBy(6.dp)) {
            // Leere Plätze halten die Stelle frei, damit nachher nichts springt
            if (versions == null) repeat(5) { Column { Box(size.padding(4.dp).background(Panel)); Text("", Modifier.padding(top = 2.dp, bottom = 4.dp), style = Label) } }
            else versions.forEachIndexed { i, v -> Picture(v.image, v.title, i == on, size, label = "Fassung wählen") { if (!busy) actions.pick(v) } }
        }
    }

    @Composable
    fun buttons(modifier: Modifier) = Tight(1.1f) {
        Row(modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
            val m = Modifier.weight(1f)
            val free = done && !busy
            ActionButton("Bearbeiten", m, enabled = free, onClick = actions.edit)
            // Es geht genau das hinaus, was gerade zu sehen ist
            val pair = side && model != null
            ActionButton(if (actions.doing == Doing.SAVE) Doing.SAVE.text else if (pair) "Beide sichern" else "Speichern", m, enabled = free) { if (pair) actions.both(Doing.SAVE) else actions.save() }
            ActionButton(if (actions.doing == Doing.INSTAGRAM) Doing.INSTAGRAM.text else "Instagram", m, strong = true, enabled = free) { if (pair) actions.both(Doing.INSTAGRAM) else actions.instagram() }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        val large = minOf(maxWidth, maxHeight) >= 600.dp
        val tile = if (large) Modifier.size(84.dp, 108.dp) else Modifier.size(64.dp, 82.dp)
        if (maxWidth > maxHeight) Row(Modifier.fillMaxSize()) {
            if (large) Column(Modifier.weight(1f).fillMaxHeight().padding(24.dp), Arrangement.Center) {
                table(Modifier.weight(1f, fill = false).fillMaxWidth())
                Spacer(Modifier.size(14.dp))
                words()
            } else table(Modifier.weight(1f).fillMaxHeight().padding(10.dp))
            Column(Modifier.width(if (large) 420.dp else 344.dp).fillMaxHeight()) {
                head()
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp, Alignment.Bottom)) {
                    if (!large) words()
                    reel(tile)
                }
                buttons(Modifier.fillMaxWidth())
            }
        } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            head()
            // Die Zeile gehört zum Abzug und bleibt dicht darunter, auch wenn der nicht die ganze Höhe braucht
            Column(Modifier.weight(1f), Arrangement.Center) {
                table(Modifier.weight(1f, fill = false).fillMaxWidth().padding(horizontal = if (large) 40.dp else 16.dp, vertical = 4.dp))
                Spacer(Modifier.size(if (large) 14.dp else 8.dp))
                words()
            }
            Spacer(Modifier.size(if (large) 14.dp else 8.dp))
            reel(tile)
            buttons(Modifier.widthIn(max = 560.dp).fillMaxWidth())
        }
    }
    if (asked) DeleteDialog(1, 0, { asked = false }, actions.delete)
}

/** Das Foto auf Papier. Liegt [over] mit an, ist es bis zur Kante [part] schon entwickelt. */
@Composable
private fun BoxWithConstraintsScope.Print(under: Bitmap, over: Bitmap?, part: Float, name: String, margin: Dp, modifier: Modifier, on: @Composable BoxScope.() -> Unit) {
    val s = minOf((maxWidth - margin * 2) / under.width.toFloat(), (maxHeight - margin * 2) / under.height.toFloat())
    Box(modifier.background(Paper, FrameCorner).padding(margin).size(s * under.width.toFloat(), s * under.height.toFloat()).semantics { contentDescription = name }) {
        Image(under.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        if (over != null) Image(
            over.asImageBitmap(), null,
            Modifier.fillMaxSize().drawWithContent {
                val x = size.width * part
                clipRect(right = x) { this@drawWithContent.drawContent() }
                if (part > 0f) drawLine(Paper, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
            },
            contentScale = ContentScale.FillBounds,
        )
        on()
    }
}

private val ORIGINAL = Edit(look = Look.ORIGINAL, straight = false)
private const val DEVELOP_MS = 900
private const val HINT_MS = 3500L
/** So lange muss der Finger ruhen, bis das Original erscheint. */
private const val HOLD_MS = 160L
private val SWIPE = 40.dp
