package app.blickwinkel

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.blickwinkel.composer.Collage
import app.blickwinkel.composer.Feed
import app.blickwinkel.composer.Show
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** „Heute“, „Gestern“, „12. Oktober“ und bei älteren Fotos mit Jahr. */
internal fun dayText(time: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    return when (day) {
        today -> "Heute"
        today.minusDays(1) -> "Gestern"
        else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "d. MMMM" else "d. MMMM yyyy", Locale.GERMANY))
    }
}

/** Großer Knopf mit gezeichnetem Zeichen, Name und einem Satz, was dahinter liegt. */
@Composable
private fun RowScope.Way(title: String, text: String, mark: DrawScope.() -> Unit, onClick: () -> Unit) = Column(
    Modifier.weight(1f).fillMaxHeight().clip(Corner).background(Panel).clickable(role = Role.Button, onClick = onClick).padding(10.dp),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(34.dp), mark)
        Text(title, style = Label, fontSize = 16.sp)
    }
    Text(text, Modifier.padding(top = 4.dp), style = Small, color = Soft)
}

/** Dasselbe in einer schmalen Zeile. */
@Composable
private fun FlatWay(title: String, text: String?, mark: DrawScope.() -> Unit, modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.padding(bottom = 6.dp).clip(Corner).background(Panel).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Canvas(Modifier.size(22.dp), mark)
    Tight(1.2f) {
        Text(title, style = Label, fontSize = 16.sp, maxLines = 1)
        if (text != null) Text(text, Modifier.weight(1f), style = Small, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
    }
}

/** Was sich hier entdecken lässt: groß, was am häufigsten zu einem Beitrag führt. */
@Composable
private fun Ways(find: Bitmap?, finds: Int, missions: String, onTreasures: () -> Unit, onOutings: () -> Unit, onMissions: () -> Unit, onVideo: () -> Unit) = Column(Modifier.fillMaxWidth()) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        // Mit Funden zeigt die Kachel gleich den von heute, sonst das Zeichen der App, denn genau das passiert dort
        if (find == null) Way("Schätze suchen", "Starke Ausschnitte in alten Fotos", { searchMark(1f) }, onTreasures)
        else Row(Modifier.weight(1f).fillMaxHeight().clip(Corner).background(Panel).clickable(role = Role.Button, onClick = onTreasures), verticalAlignment = Alignment.CenterVertically) {
            // Das Bild füllt nur, was da ist: Zählte es mit, wäre die Kachel so hoch, wie das Foto Bildpunkte hat
            Box(Modifier.width(66.dp).fillMaxHeight()) { Image(find.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
            Column(Modifier.padding(10.dp)) {
                Text("Schätze", style = Label, fontSize = 16.sp)
                Text("Dein Fund heute", Modifier.padding(top = 4.dp), style = Small, color = Yellow)
                Text(if (finds == 1) "1 Fund" else "$finds Funde", style = Small, color = Soft)
            }
        }
        Way("Ausflüge", "Ein Tag oder dein Jahr als Beitrag", { stackMark() }, onOutings)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
        FlatWay("Aus Videos", null, { filmMark() }, Modifier.weight(1f), onVideo)
        FlatWay("Aufträge", missions, { tickMark() }, Modifier.weight(1f), onMissions)
    }
}

/** Alles, was mit einem Video beginnt, an einer Stelle und mit je einem Satz dazu. */
@Composable
private fun VideoDialog(onClose: () -> Unit, onMoments: () -> Unit, onShort: () -> Unit, onLiving: () -> Unit, onMoves: () -> Unit) = AlertDialog(
    onClose,
    confirmButton = { QuietButton("Schließen", onClick = onClose) },
    title = { Text("Was soll daraus werden?") },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            @Composable fun way(title: String, text: String, mark: DrawScope.() -> Unit, onClick: () -> Unit) = Row(
                Modifier.fillMaxWidth().clip(Corner).clickable(role = Role.Button) { onClose(); onClick() }.padding(vertical = 11.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(30.dp), mark)
                Column {
                    Text(title, style = Label, fontSize = 16.sp)
                    Text(text, style = Small, color = Soft)
                }
            }
            way("Beste Momente", "Die stärksten Fotos aus einem Video", { filmMark() }, onMoments)
            way("Kurzfilm", "Mehrere Videos zu einem kurzen", { cutMark() }, onShort)
            way("Lebendes Foto", "Ein Foto, in dem sich nur eine Stelle bewegt", { waveMark() }, onLiving)
            way("Bewegungsbild", "Ein Sprung oder Lauf in einem Bild", { leapMark() }, onMoves)
        }
    },
    containerColor = Panel, shape = Corner,
)

/** Ein Stapel Abzüge, der oberste gelb. */
private fun DrawScope.stackMark() {
    val s = size.width
    drawRect(Soft, Offset(s * 0.3f, 0f), Size(s * 0.7f, s * 0.7f))
    drawRect(Panel, Offset(s * 0.1f, s * 0.12f), Size(s * 0.78f, s * 0.78f))
    drawRect(Yellow, Offset(0f, s * 0.24f), Size(s * 0.76f, s * 0.76f))
}

/** Ein Kästchen mit Haken, wie auf einer Liste. */
private fun DrawScope.tickMark() {
    val s = size.width
    drawRect(Soft, Offset(s * 0.07f, s * 0.17f), Size(s * 0.76f, s * 0.76f), style = Stroke(s * 0.1f))
    val tick = Path().apply { moveTo(s * 0.26f, s * 0.48f); lineTo(s * 0.46f, s * 0.7f); lineTo(s * 0.95f, s * 0.08f) }
    // Erst breit in der Farbe der Fläche: So liegt der Haken vor dem Kästchen
    drawPath(tick, Panel, style = Stroke(s * 0.3f))
    drawPath(tick, Yellow, style = Stroke(s * 0.15f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Ein Ball im Bogen, zuletzt gelb. */
private fun DrawScope.leapMark() {
    val s = size.width
    listOf(0.12f to 0.78f, 0.36f to 0.34f, 0.8f to 0.42f).forEachIndexed { i, (x, y) -> drawCircle(if (i == 2) Yellow else Soft, s * (0.11f + 0.04f * i), Offset(s * x, s * y)) }
}

/** Ein Foto, darin eine gelbe Welle. */
private fun DrawScope.waveMark() {
    val s = size.width
    drawRect(Soft, Offset(s * 0.06f, s * 0.12f), Size(s * 0.88f, s * 0.76f), style = Stroke(s * 0.1f))
    val wave = Path().apply { moveTo(s * 0.2f, s * 0.56f); quadraticTo(s * 0.35f, s * 0.3f, s * 0.5f, s * 0.5f); quadraticTo(s * 0.65f, s * 0.7f, s * 0.8f, s * 0.44f) }
    drawPath(wave, Yellow, style = Stroke(s * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Drei Stücke Film hintereinander, das mittlere gelb. */
private fun DrawScope.cutMark() {
    val s = size.width
    for (i in 0 until 3) drawRect(if (i == 1) Yellow else Soft, Offset(s * (0.02f + 0.34f * i), s * if (i == 1) 0.08f else 0.2f), Size(s * 0.28f, s * if (i == 1) 0.84f else 0.6f))
}

/** Ein Streifen Film, das mittlere Bild gelb. */
private fun DrawScope.filmMark() {
    val w = size.width
    val h = size.height
    drawRect(Soft, Offset(0f, h * 0.12f), Size(w, h * 0.76f))
    for (i in 0 until 5) for (y in floatArrayOf(0.17f, 0.76f)) drawRect(Panel, Offset(w * (0.06f + 0.2f * i), h * y), Size(w * 0.09f, h * 0.07f))
    for (i in 0 until 3) drawRect(if (i == 1) Yellow else Panel, Offset(w * (0.06f + 0.31f * i), h * 0.31f), Size(w * 0.26f, h * 0.38f))
}

/** Was sich mit ausgewählten Fotos machen lässt, und mit wie vielen. Oben entsteht etwas Neues, unten ändert sich etwas an ihnen. */
enum class Together(val title: String, val count: IntRange) {
    POST("Karussell", 2..10), FILM("Video", 2..Show.MOST), COLLAGE("Collage", 2..Collage.MOST), FEED("Feed", 2..Feed.MOST),
    LOOK("Gleicher Look", 2..Int.MAX_VALUE), SAVE("Speichern", 1..Int.MAX_VALUE), SHARE("Teilen", 1..Int.MAX_VALUE), DELETE("Löschen", 1..Int.MAX_VALUE),
}

/** Der Satz über den Knöpfen: was gerade noch fehlt oder zu viel ist. */
internal fun pickHint(n: Int) = when {
    n == 0 -> "Tippe die Fotos in der Reihenfolge an, in der sie stehen sollen."
    n == 1 -> "Noch eins, dann gehen auch Karussell, Video, Collage und Feed."
    n > Together.POST.count.last -> "Karussell und Video gehen bis ${Together.POST.count.last} Fotos."
    n > Together.FEED.count.last -> "Der Feed zeigt höchstens ${Together.FEED.count.last} Fotos."
    n > Together.COLLAGE.count.last -> "Eine Collage geht bis ${Together.COLLAGE.count.last} Fotos."
    else -> "Das erste gibt bei „Gleicher Look“ den Ton an."
}

@Composable
private fun TogetherBar(n: Int, busy: String?, onDo: (Together) -> Unit) = Column(Modifier.fillMaxWidth().background(Ink).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
    if (busy != null) ActionButton(busy, Modifier.fillMaxWidth(), enabled = false) {}
    else {
        Text(pickHint(n), Modifier.padding(horizontal = 4.dp), style = Small)
        Together.entries.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(6.dp)) {
                row.forEach { t -> Box(Modifier.weight(1f)) { Tight { ActionButton(t.title, Modifier.fillMaxSize(), enabled = n in t.count) { onDo(t) } } } }
            }
        }
    }
}

/** Kontaktbogen: alle Fotos mit ihrer Bearbeitung, dicht nebeneinander und nach Tagen geordnet. [picked]: Auswahl in der Reihenfolge des Antippens, null = normal öffnen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    shots: List<Shot>?,
    thumb: suspend (Shot) -> Bitmap?,
    picked: List<Shot>?,
    onPicked: (List<Shot>?) -> Unit,
    busy: String? = null,
    onOpen: (Shot) -> Unit,
    onImport: () -> Unit,
    onTogether: (Together) -> Unit,
    onTreasures: () -> Unit,
    onMoments: () -> Unit,
    onOutings: () -> Unit,
    go: (Place) -> Unit,
    /** Ändert sich, wenn Vorschaubilder neu entstehen müssen. */
    version: Int = 0,
    /** Stand der Aufträge in Worten. */
    missions: String = "",
    onMissions: () -> Unit = {},
    onMoves: () -> Unit = {},
    onLiving: () -> Unit = {},
    onShort: () -> Unit = {},
    /** Der Fund des Tages aus den Schätzen, und wie viele es gibt. */
    find: Bitmap? = null,
    finds: Int = 0,
) {
    BackHandler(picked != null) { if (busy == null) onPicked(null) }
    var video by remember { mutableStateOf(false) }
    if (video) VideoDialog({ video = false }, onMoments, onShort, onLiving, onMoves)
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        PageHead(if (picked == null) "Fotos" else if (picked.isEmpty()) "Auswählen" else "${picked.size} gewählt") {
            if (picked != null) QuietButton("Abbrechen") { if (busy == null) onPicked(null) }
            else {
                if (!shots.isNullOrEmpty()) WordButton(Icons.Rounded.Checklist, "Auswählen") { onPicked(emptyList()) }
                WordButton(Icons.Rounded.AddPhotoAlternate, "Galerie", onClick = onImport)
            }
        }
        val days = remember(shots) { shots.orEmpty().groupBy { dayText(it.time) } }
        // Nach dem Auswählen kommen die Kacheln oben zurück. Die Liste bliebe sonst an „Heute“ hängen, und sie wären weg
        val grid = rememberLazyGridState()
        var chose by remember { mutableStateOf(false) }
        LaunchedEffect(picked == null) {
            if (picked != null) chose = true
            else if (chose) { chose = false; if (grid.firstVisibleItemIndex <= 1) grid.scrollToItem(0) }
        }
        val ways = @Composable { Ways(find, finds, missions, onTreasures, onOutings, onMissions) { video = true } }
        if (shots != null && shots.isEmpty()) {
            ways()
            Notice(
            "Noch ist hier nichts", "Mach dein erstes Foto, oder hol eins aus der Galerie und bearbeite es hier. Das Original bleibt dabei, wie es ist.", Modifier.weight(1f),
        ) {
            ActionButton("Zur Kamera", Modifier.fillMaxWidth(), strong = true) { go(Place.CAMERA) }
            ActionButton("Aus der Galerie holen", Modifier.fillMaxWidth().padding(top = 8.dp), onClick = onImport)
            }
        }
        else LazyVerticalGrid(
            GridCells.Adaptive(108.dp), Modifier.weight(1f).fillMaxWidth(), grid, verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            // Rollt mit weg: So gehört der ganze Schirm den Fotos
            if (picked == null) item("wege", { GridItemSpan(maxLineSpan) }) { ways() }
            days.forEach { (day, all) ->
                item(day, { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(day, Modifier.weight(1f), style = Label, fontSize = Heading.fontSize * 0.85f)
                        Text(if (all.size == 1) "1 Foto" else "${all.size} Fotos", style = Small)
                    }
                }
                items(all, { it.uri.toString() }) { s ->
                    val image by produceState<Bitmap?>(null, s, version) { value = thumb(s) }
                    val at = picked?.indexOf(s) ?: -1
                    fun tap() { if (busy == null) onPicked(picked.orEmpty().let { p -> if (s in p) p - s else p + s }) }
                    Box(
                        Modifier.aspectRatio(3f / 4).background(Panel).combinedClickable(
                            onClickLabel = if (picked == null) "Öffnen" else "Auswählen", onLongClickLabel = "Auswählen", onLongClick = ::tap,
                        ) { if (picked == null) onOpen(s) else tap() }.semantics { if (picked != null) { selected = at >= 0; if (at >= 0) stateDescription = "Nummer ${at + 1}" } }.marked(at >= 0),
                        Alignment.Center,
                    ) {
                        image?.let { Image(it.asImageBitmap(), "Foto", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        if (at >= 0) Text("${at + 1}", Modifier.align(Alignment.TopStart).padding(10.dp).background(Yellow, FrameCorner).padding(horizontal = 8.dp, vertical = 1.dp), style = Label, color = Ink)
                    }
                }
            }
        }
        if (picked == null && busy != null) Text(busy, Modifier.fillMaxWidth().background(Panel).padding(12.dp), style = Label, color = Yellow, textAlign = TextAlign.Center)
        if (picked == null) NavBar(Place.PHOTOS, go) else TogetherBar(picked.size, busy, onTogether)
    }
}

/** [own] Fotos dieser App kommen in den Papierkorb, die [imported] aus der Galerie werden nur hier vergessen. */
@Composable
internal fun DeleteDialog(own: Int, imported: Int, onClose: () -> Unit, onDelete: () -> Unit) {
    val what = if (own + imported == 1) "Foto" else "${own + imported} Fotos"
    val gone = "In den Papierkorb, auch eine RAW-Datei dazu. 30 Tage lang kannst du ${if (own == 1) "es" else "sie"} unter „Aufräumen“ zurückholen."
    val stays = "Aus der Galerie geholte Fotos bleiben dort, nur ihre Bearbeitung hier ist weg."
    AlertDialog(
        onClose,
        confirmButton = {
            QuietButton(if (own == 0) "Entfernen" else "Löschen", color = Red) {
                onClose()
                onDelete()
            }
        },
        dismissButton = { QuietButton("Behalten", onClick = onClose) },
        title = { Text(if (own == 0) "$what entfernen?" else "$what löschen?") },
        text = { Text(listOfNotNull(gone.takeIf { own > 0 }, stays.takeIf { imported > 0 }).joinToString("\n\n")) },
        containerColor = Panel, shape = Corner,
    )
}
