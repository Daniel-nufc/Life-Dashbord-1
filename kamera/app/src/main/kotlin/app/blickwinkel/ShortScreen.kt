package app.blickwinkel

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Critic
import app.blickwinkel.composer.Cutter
import app.blickwinkel.composer.Cutter.Pace
import app.blickwinkel.composer.Feed
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Order
import app.blickwinkel.composer.Take
import app.blickwinkel.composer.Toning
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Erst wählen: die Videos aus der Galerie. */
@Composable
fun ShortStart(onPick: () -> Unit, onBack: () -> Unit) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead("Kurzfilm", onBack)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(18.dp)) {
        Text("Aus deinen Videos wird ein Reel.", Modifier.padding(top = 8.dp), style = Title)
        listOf(
            "Bis zu ${Cutter.MOST} Videos" to "Zum Beispiel alles von einem Ausflug. Was wackelt oder zu dunkel ist, lasse ich weg.",
            "Ich suche die besten Stellen" to "Ruhig, scharf, und es passiert etwas. Daraus werden 8 bis 30 Sekunden.",
            "Hochkant und ruhig" to "Der Ausschnitt folgt dem Motiv, das Wackeln wird geglättet, ein Filter passt für alles.",
        ).forEach { (title, text) ->
            Column {
                Text(title, style = Heading)
                Text(text, Modifier.padding(top = 2.dp))
            }
        }
        Text("Deine Videos bleiben, wie sie sind. Musik legst du am besten in Instagram darüber.", style = Small)
    }
    ActionButton("Videos wählen", Modifier.fillMaxWidth().padding(12.dp), strong = true, onClick = onPick)
}

/** Solange noch nichts zu sehen ist. [part]: wie weit, 0..1. */
@Composable
fun ShortWait(text: String, part: Float, onBack: () -> Unit) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead("Kurzfilm", onBack)
    Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        CircularProgressIndicator({ part }, color = Yellow, trackColor = Panel)
        Text(text, style = Heading, textAlign = TextAlign.Center)
        Text("Lass die App so lange offen.", style = Small)
    }
}

/** Was sich am Film ändern lässt. [used]: diese Stellen aus [all] sind dabei. [loud] = null: Die Videos haben keinen Ton. */
@Composable
internal fun ShortChoices(
    all: List<Take>, used: Set<Take>, pace: Pace, looks: List<Pair<Look, Float>>, look: Look, loud: Boolean?,
    onTake: (Take) -> Unit, onPace: (Pace) -> Unit, onLook: (Look) -> Unit, onLoud: () -> Unit,
) = Column(Modifier.fillMaxWidth()) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
        all.forEachIndexed { i, t ->
            val on = t in used
            val image = remember(t) { t.image.bitmap().asImageBitmap() }
            Box(Modifier.size(45.dp, 80.dp).clip(FrameCorner).background(Panel).toggleable(on, role = Role.Checkbox) { onTake(t) }.marked(on)) {
                Image(image, "Stelle ${i + 1}, Video ${t.film + 1} bei ${clock(t.from)}", Modifier.fillMaxSize().alpha(if (on) 1f else 0.35f), contentScale = ContentScale.Crop)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Option("Ruhig", pace == Pace.CALM) { onPace(Pace.CALM) }
        Option("Zügig", pace == Pace.QUICK) { onPace(Pace.QUICK) }
        if (loud != null) Switch("Ton", loud, onLoud)
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        looks.forEach { (l, _) -> Option(l.title, l == look) { onLook(l) } }
    }
}

/** Von den Videos bis zum fertigen Film. [critic]: siehe [CameraEngine.critic]. */
@Composable
internal fun ShortRoute(
    critic: suspend () -> Critic,
    read: (Context, Uri) -> Recording = ::VideoTape,
    times: (Context, List<Uri>) -> List<Long?> = VideoTape::times,
    toast: (Context, String) -> Unit = { c, text -> Toast.makeText(c, text, Toast.LENGTH_LONG).show() },
    first: List<Uri> = emptyList(), onBack: () -> Unit,
) {
    val context = LocalContext.current
    var from by remember { mutableStateOf(first) }
    // Zweimal dieselben Videos ist trotzdem ein neuer Anlauf
    var turn by remember { mutableIntStateOf(0) }
    var source by remember { mutableStateOf<Source?>(null) }
    var pace by remember { mutableStateOf(Pace.CALM) }
    var look by remember { mutableStateOf(Look.AUTO) }
    var loud by remember { mutableStateOf(false) }
    // Welche Stellen es gibt und welche davon dabei sind
    var choice by remember { mutableStateOf<Pair<Source, List<Take>>?>(null) }
    var used by remember { mutableStateOf<Set<Take>>(emptySet()) }
    // Was fertig geschnitten ist und gezeigt wird; bleibt stehen, bis das Neue fertig ist
    var shown by remember { mutableStateOf<List<Scene>>(emptyList()) }
    var film by remember { mutableStateOf<ShortFilm?>(null) }
    var looks by remember { mutableStateOf<List<Pair<Look, Float>>>(emptyList()) }
    var state by remember { mutableStateOf<Pair<String, Float>?>("Ich öffne die Videos" to 0f) }

    fun clear() {
        source = null
        choice = null
        used = emptySet()
        shown = emptyList()
        film = null
        looks = emptyList()
        look = Look.AUTO
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Cutter.MOST)) { uris ->
        if (uris.isNotEmpty()) {
            clear()
            from = uris.take(Cutter.MOST)
            turn++
        }
    }
    fun failed(e: Throwable, text: String) {
        if (e is CancellationException) throw e
        Journal(context).add("Kurzfilm", Journal.trace(e))
        toast(context, if (e is OutOfMemoryError) Errands.NO_MEMORY else text)
    }
    fun restart(text: String? = null) {
        text?.let { toast(context, it) }
        clear()
        from = emptyList()
    }

    LaunchedEffect(from, turn) {
        if (from.isEmpty()) return@LaunchedEffect
        state = "Ich öffne die Videos" to 0f
        try {
            val uris = from
            val s = withContext(Dispatchers.Default) { videoBench.withLock {
                val job = currentCoroutineContext()
                val order = withContext(Dispatchers.IO) { Cutter.order(times(context, uris)) }
                val tapes = withContext(Dispatchers.IO) {
                    order.map { i ->
                        job.ensureActive()
                        try { read(context, uris[i]) } catch (e: Exception) { if (e is CancellationException) throw e; Journal(context).add("Kurzfilm", "Video ${i + 1}: " + Journal.trace(e)); null }
                    }.toMutableList()
                }
                val cutter = Cutter(critic())
                val shares = Cutter.shares(tapes.map { it?.seconds ?: 0f })
                val scans = tapes.mapIndexed { i, t ->
                    try {
                        t?.let { cutter.scan(it, shares[i]) { p -> job.ensureActive(); state = "Ich sehe mir die Videos an" to (i + p) / tapes.size } }
                    } catch (e: Exception) {
                        // Mitten drin kaputt: ohne dieses Video weiter
                        if (e is CancellationException) throw e
                        Journal(context).add("Kurzfilm", "Ansehen, Video ${i + 1}: " + Journal.trace(e))
                        tapes[i] = null
                        null
                    }
                }
                Source(cutter, tapes, scans, Order.fps(tapes.filterNotNull().map { it.fps }))
            } }
            val lost = s.tapes.count { it == null }
            when {
                lost == s.tapes.size -> restart("Diese Videos lassen sich nicht lesen. Nimm andere aus der Galerie.")
                s.tapes.all { it == null || it.seconds < 1.5f } -> restart("Das ist zu kurz. Nimm Videos ab drei Sekunden.")
                else -> {
                    if (lost > 0) toast(context, if (lost == 1) "Ein Video lässt sich nicht lesen, ich nehme die anderen." else "$lost Videos lassen sich nicht lesen, ich nehme die anderen.")
                    source = s
                }
            }
        } catch (e: Throwable) {
            failed(e, "Das hat nicht geklappt. Versuch es mit weniger Videos.")
            restart()
        }
    }
    LaunchedEffect(source, pace) {
        val s = source ?: return@LaunchedEffect
        try {
            state = "Ich suche die besten Stellen" to 0f
            val c = s.choices[pace] ?: withContext(Dispatchers.Default) { videoBench.withLock {
                val job = currentCoroutineContext()
                s.cutter.takes(s.scans, s.tapes, pace) { p -> job.ensureActive(); state = "Ich suche die besten Stellen" to p }
            } }.also { s.choices[pace] = it }
            if (c.chosen.isEmpty()) return@LaunchedEffect restart("Hier finde ich keine gute Stelle. Nimm Videos, die hell und ruhig sind.")
            used = c.chosen.toSet()
            choice = s to (c.chosen + c.spare).sortedWith(compareBy({ it.film }, { it.from }))
        } catch (e: Throwable) {
            failed(e, "Das hat nicht geklappt. Versuch es mit anderen Videos.")
            restart()
        }
    }
    LaunchedEffect(choice, used) {
        val (s, all) = choice ?: return@LaunchedEffect
        try {
            val want = all.filter { it in used }
            val missing = want.filter { s.scenes[it] == null }
            val bad = mutableSetOf<Take>()
            if (missing.isNotEmpty()) withContext(Dispatchers.Default) { videoBench.withLock {
                val job = currentCoroutineContext()
                missing.forEachIndexed { i, t ->
                    fun step(p: Float) {
                        job.ensureActive()
                        state = "Ich schneide Stelle ${i + 1} von ${missing.size}" to (i + p) / missing.size
                    }
                    try {
                        s.scenes[t] = Scene.of(s.cutter.plan(s.tapes[t.film]!!, t) { step(0.7f * it) }, s.tapes, s.fps) { step(0.7f) }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Journal(context).add("Kurzfilm", "Schneiden: " + Journal.trace(e))
                        bad += t
                    }
                }
            } }
            if (bad.isNotEmpty()) {
                if (bad.size == want.size) return@LaunchedEffect restart("Keine Stelle ließ sich schneiden. Versuch es mit anderen Videos.")
                toast(context, if (bad.size == 1) "Eine Stelle ließ sich nicht schneiden, ich lasse sie weg." else "${bad.size} Stellen ließen sich nicht schneiden, ich lasse sie weg.")
                used = used - bad
                return@LaunchedEffect
            }
            val scenes = want.map { s.scenes.getValue(it) }
            looks = withContext(Dispatchers.Default) { Feed.looks(want.map { Look.traits(it.image).mood }, 5).filter { it.first != Look.ORIGINAL } + (Look.ORIGINAL to 1f) }
            shown = scenes
            // Derselbe Film wie eben: Dann ändert sich nichts mehr, und niemand räumt die Anzeige auf
            if (film?.scenes == scenes) state = null
        } catch (e: Throwable) {
            failed(e, "Eine Stelle ließ sich nicht schneiden. Versuch es mit anderen Videos.")
            restart()
        }
    }
    LaunchedEffect(shown, looks, look, loud) {
        val s = source ?: return@LaunchedEffect
        if (shown.isEmpty()) return@LaunchedEffect
        // Gibt es den Filter nach einem anderen Tempo nicht mehr zur Wahl, bleibt er trotzdem
        val amount = looks.find { it.first == look }?.second ?: 0.8f
        film = withContext(Dispatchers.Default) { ShortFilm(shown, s.tapes, s.fps, Toning.of(look, amount, shown.map { it.cut.take.image }), loud, look) { Journal(context).add("Kurzfilm", "Ton: " + Journal.trace(it)) } }
        if (shown.map { it.cut.take }.toSet() == used) state = null
    }

    if (from.isEmpty()) return ShortStart({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }, onBack)
    val now = film
    val takes = choice?.second
    if (now == null || takes == null) return ShortWait("${state?.first ?: "Gleich fertig"}, ${percent(state?.second ?: 1f)}", state?.second ?: 1f, onBack)
    val here = rememberCoroutineScope()
    val work = rememberFilmWork("Kurzfilm" to from)
    val idle = work.part == null
    // Vom gezeigten Film, nicht von den Knöpfen: Eben Angetipptes ist vielleicht noch nicht darin
    val key = now.key
    FilmScreen(
        "Kurzfilm", now, 0.4f, state?.let { "${it.first}, ${percent(it.second)}" } ?: "${now.seconds.roundToInt()} Sekunden. Stelle antippen: weg oder wieder dazu.", work.part,
        onSave = { work.save(key, now) }, onShare = { work.share(here, key, now, null) }, onInstagram = { work.share(here, key, now, "com.instagram.android") }, onBack = onBack,
    ) {
        ShortChoices(
            takes, used, pace, looks, look, loud.takeIf { source?.tapes?.any { t -> t?.loud == true } == true },
            onTake = { t ->
                if (idle) when {
                    t !in used -> used = used + t
                    used.size > 1 -> used = used - t
                    else -> toast(context, "Eine Stelle muss bleiben.")
                }
            },
            onPace = { if (idle) pace = it }, onLook = { if (idle) look = it }, onLoud = { if (idle) loud = !loud },
        )
    }
}

/** Die gelesenen Videos, schon in der Reihenfolge des Films, und was daraus fertig geschnitten ist. */
private class Source(val cutter: Cutter, val tapes: List<Recording?>, val scans: List<Cutter.Scan?>, val fps: Int) {
    val scenes = java.util.concurrent.ConcurrentHashMap<Take, Scene>()

    /** Je Tempo nur einmal suchen: So bleiben es beim Hin und Her dieselben Stellen, und nichts wird doppelt geschnitten. */
    val choices = java.util.concurrent.ConcurrentHashMap<Pace, Cutter.Choice>()
}
