package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Feed
import app.blickwinkel.composer.Knob
import app.blickwinkel.composer.Look
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Dieselbe Bearbeitung mit dem Look für alle ([look] = null: jedes behält seinen) und etwas heller oder dunkler. */
internal fun Edit.inFeed(look: Pair<Look, Float>?, light: Float): Edit {
    val e = if (look == null) this else use(look.first, look.second)
    return if (light == 0f) e else e.copy(tune = e.tune.with(Knob.EXPOSURE, e.tune[Knob.EXPOSURE] + light))
}

/**
 * Bis zu neun Fotos, wie sie im Profil nebeneinander stehen: drei pro Reihe, hochkant 3:4, das neueste oben links.
 * [images] schon in der gezeigten Reihenfolge; null = wird noch entwickelt. [onSwap] vertauscht zwei Plätze.
 */
@Composable
fun FeedScreen(
    images: List<Bitmap?>, looks: List<Pair<Look, Float>>, look: Look?, even: Boolean, busy: String?,
    onLook: (Look?) -> Unit, onEven: (Boolean) -> Unit, onMix: () -> Unit, onSwap: (Int, Int) -> Unit,
    onSave: () -> Unit, onShare: () -> Unit, onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var held by remember { mutableStateOf<Int?>(null) }
    val ready = busy == null && images.none { it == null }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        PageHead("Feed planen") { QuietButton("Zurück", onClick = onBack) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(2.dp)) {
            images.indices.chunked(Feed.ROW).forEach { row ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
                    row.forEach { i ->
                        Box(
                            Modifier.weight(1f).aspectRatio(3f / 4).background(Panel).clickable(onClickLabel = if (held == null) "Zum Tauschen wählen" else "Hierhin tauschen") {
                                val h = held
                                held = if (h == null) i else null
                                if (h != null && h != i) onSwap(h, i)
                            }.marked(held == i),
                            Alignment.Center,
                        ) {
                            val b = images[i]
                            if (b == null) CircularProgressIndicator(color = Yellow)
                            else Image(b.asImageBitmap(), "Foto auf Platz ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    }
                    repeat(Feed.ROW - row.size) { Box(Modifier.weight(1f)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(
                    if (held == null) "Tippe zwei Fotos an, um sie zu tauschen. Poste das letzte zuerst, dann steht es im Profil genau so." else "Mit welchem Foto soll es tauschen?",
                    Modifier.weight(1f), style = Small, color = Soft,
                )
                WordButton(Icons.Rounded.Shuffle, "Mischen") { held = null; if (ready) onMix() }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Ein Look für alle", Modifier.weight(1f), style = Label)
            Option("Gleich hell", even) { onEven(!even) }
        }
        OptionRow {
            Option("Wie jetzt", look == null) { onLook(null) }
            looks.forEach { (l, _) -> Option(l.title, l == look) { onLook(l) } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
            ActionButton("Teilen", Modifier.weight(1f), enabled = ready, onClick = onShare)
            ActionButton(busy ?: "Alle speichern", Modifier.weight(2f), strong = true, enabled = ready, onClick = onSave)
        }
    }
}

/** Die Bearbeitung in der Bibliothek bleibt unberührt; nur die gespeicherten Kopien tragen den gemeinsamen Look. */
@Composable
internal fun FeedRoute(
    shots: List<Shot>, open: suspend (Context, Uri, Int) -> Darkroom = { c, uri, side -> Darkroom.open(c, uri, side) },
    save: suspend (Context, Bitmap) -> Unit = { c, b -> PhotoStore.save(c, b) },
    toast: (Context, String) -> Unit = { c, text -> Toast.makeText(c, text, Toast.LENGTH_LONG).show() }, onBack: () -> Unit,
) {
    val context = LocalContext.current
    fun say(text: String) = toast(context, text)
    val scope = rememberCoroutineScope()
    var order by remember { mutableStateOf(shots.indices.toList()) }
    var look by remember { mutableStateOf<Look?>(null) }
    var even by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    val edits = remember { shots.map { Library.edit(context, it.uri) } }
    val rooms by produceState<List<Darkroom>?>(null) {
        value = runCatching { shots.map { s -> currentCoroutineContext().ensureActive(); open(context, s.uri, 520) } }.getOrElse { e ->
            if (e is CancellationException) throw e
            say("Eins dieser Fotos lässt sich nicht mehr öffnen.")
            onBack()
            null
        }
    }
    val looks by produceState(listOf(Look.AUTO to 0.9f), rooms) {
        rooms?.let { r -> value = withContext(Dispatchers.Default) { Feed.looks(r.mapIndexed { i, room -> edits[i].mood ?: Look.traits(PhotoStore.rgb(room.base(edits[i]))).mood }) } }
    }
    val chosen = look?.let { l -> looks.find { it.first == l } ?: (l to 0.9f) }
    var light by remember { mutableStateOf(shots.map { 0f }) }
    var images by remember { mutableStateOf<List<Bitmap?>>(shots.map { null }) }
    // Wofür [images] und [light] schon stimmen: Solange noch entwickelt wird, lässt sich nichts speichern
    var shown by remember { mutableStateOf<Any?>(null) }
    val wanted = chosen to even
    LaunchedEffect(rooms, wanted) {
        val r = rooms ?: return@LaunchedEffect
        // Erst ohne Angleichen entwickeln: Gemessen wird, wie die Fotos mit dem Look aussehen
        val plain = r.mapIndexed { i, room -> room.render(edits[i].inFeed(chosen, 0f), border = false).also { b -> if (!even) images = images.toMutableList().also { it[i] = b } } }
        val add = if (even) withContext(Dispatchers.Default) { Feed.even(plain.map { Feed.tone(PhotoStore.rgb(it)) }) } else shots.map { 0f }
        if (even) r.forEachIndexed { i, room ->
            val b = room.render(edits[i].inFeed(chosen, add[i]), border = false)
            images = images.toMutableList().also { it[i] = b }
        }
        light = add
        shown = wanted
    }

    /** Das letzte zuerst: So steht in der Galerie und beim Posten am Ende das oben links vorne. */
    fun finish(what: String, then: suspend (Bitmap) -> Unit, last: () -> Unit) {
        val all = order.reversed().map { shots[it].uri to edits[it].inFeed(chosen, light[it]) }
        scope.launch {
            try {
                all.forEachIndexed { n, (uri, e) ->
                    busy = "$what ${n + 1} von ${all.size}"
                    then(open(context, uri, 6000).render(e))
                }
                last()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say("Speichern hat nicht geklappt. Ist noch Platz auf dem Handy?")
            } catch (e: OutOfMemoryError) {
                say("Dafür reicht der Arbeitsspeicher gerade nicht.")
            } finally {
                busy = null
            }
        }
    }
    FeedScreen(
        order.map { images[it] }, looks, look, even, busy ?: if (shown == wanted) null else "Einen Moment",
        onLook = { if (busy == null) look = it }, onEven = { if (busy == null) even = it },
        onMix = {
            scope.launch {
                val now = order
                val best = withContext(Dispatchers.Default) { Feed.mix(now.mapNotNull { images[it] }.map { Feed.tone(PhotoStore.rgb(it)) }) }
                if (order == now && best.size == now.size) order = best.map { now[it] }
            }
        },
        onSwap = { a, b -> if (busy == null) order = order.toMutableList().also { it[a] = order[b]; it[b] = order[a] } },
        onSave = { finish("Speichert", { save(context, it) }) { say("${shots.size} Fotos liegen in deiner Galerie") } },
        onShare = {
            val out = mutableListOf<Uri>()
            finish("Bereitet vor", { out += PhotoStore.share(context, it) }) { sendPhotos(context, out, null) }
        },
        onBack = onBack,
    )
}
