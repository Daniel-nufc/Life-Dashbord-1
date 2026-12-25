package app.blickwinkel

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.LruCache
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Grid
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Splash
import app.blickwinkel.composer.Leveling
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Palette
import app.blickwinkel.composer.Phase
import app.blickwinkel.composer.Patch
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Stroke
import java.io.File
import java.util.Date
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    /** Aus einer anderen App geteiltes Bild, das ein Vorbild werden soll. */
    private var shared by mutableStateOf<Uri?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent?) {
        // Aus der Übersicht wieder geöffnet, liefert Android die alte Anfrage noch einmal
        if (intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (intent?.action == Intent.ACTION_SEND) IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { shared = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Journal(this).watchCrashes()
        // Nach dem Drehen oder Wiederherstellen nicht noch einmal
        if (savedInstanceState == null) take(intent)
        val black = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(black, black)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            BlickwinkelTheme { Root(shared) { shared = null } }
        }
    }
}

@Composable
private fun Root(shared: Uri?, onShared: () -> Unit) {
    val context = LocalContext.current
    fun allowed() = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    var denied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        denied = !it
    }
    val prefs = remember { context.getSharedPreferences("camera", Context.MODE_PRIVATE) }
    // Wer die App schon kennt, braucht die Erklärung nicht mehr
    var intro by remember { mutableStateOf(!granted && !prefs.contains("intro")) }
    LaunchedEffect(intro) { if (!granted && !intro) ask.launch(Manifest.permission.CAMERA) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { granted = allowed() } }

    when {
        granted -> CameraRoute(shared, onShared)
        intro -> IntroScreen("Kamera erlauben und los") {
            prefs.edit().putBoolean("intro", true).apply()
            intro = false
        }
        else -> Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), Arrangement.Center) {
            Notice("Ohne Kamera geht es nicht", "Blickwinkel braucht die Kamera, um deinen Ausschnitt zu finden. Alle Bilder bleiben auf deinem Handy.") {
                ActionButton(if (denied) "Einstellungen öffnen" else "Kamera erlauben", Modifier.fillMaxWidth(), strong = true) {
                    if (denied) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    else ask.launch(Manifest.permission.CAMERA)
                }
            }
        }
    }
}

/** Seiten, die über der Kamera aufgehen. */
private enum class Page { SETTINGS, HELP, LICENSES, LIGHT }

@Composable
private fun CameraRoute(shared: Uri?, onShared: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val androidView = LocalView.current
    val scope = rememberCoroutineScope()
    val engine = remember { CameraEngine(context.applicationContext, scope) }
    var open by remember { mutableStateOf<Uri?>(null) }
    // Hier gemerkt, damit man nach dem Ansehen eines Fundes wieder bei den Schätzen landet
    var digging by remember { mutableStateOf(false) }
    var long by remember { mutableStateOf(false) }

    DisposableEffect(engine) { onDispose { engine.close() } }
    LaunchedEffect(engine, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            engine.pose.displayRotation = androidView.display?.rotation ?: 0
            engine.pose.start()
            try {
                awaitCancellation()
            } finally {
                engine.pose.stop()
                engine.stopSolo()
                engine.forgetShots()
            }
        }
    }
    LaunchedEffect(engine.message) {
        engine.message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        engine.message = null
    }
    LaunchedEffect(engine.view.phase) {
        when (engine.view.phase) {
            Phase.READY -> androidView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            Phase.ZOOMING -> androidView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            else -> Unit
        }
    }

    LaunchedEffect(engine.match?.ready) { if (engine.match?.ready == true && engine.solo == null) androidView.performHapticFeedback(HapticFeedbackConstants.CONFIRM) }

    val prefs = remember { context.getSharedPreferences("camera", Context.MODE_PRIVATE) }
    var ghost by remember { mutableStateOf<Ghost?>(null) }
    var cutting by remember { mutableStateOf(false) }
    var own by remember { mutableStateOf<List<Template>>(emptyList()) }
    val templates = remember { Templates.builtIn(context) }
    var grid by remember { mutableStateOf(Grid.entries.find { it.name == prefs.getString("grid", null) } ?: Grid.GOLDEN) }
    var place by remember { mutableStateOf(Place.CAMERA) }
    var page by remember { mutableStateOf<Page?>(null) }
    var city by remember { mutableStateOf(City.pick(prefs.getString("city", null), ZoneId.systemDefault())) }
    fun changeGrid(g: Grid) {
        grid = g
        prefs.edit().putString("grid", g.name).apply()
    }
    fun changeAuto(on: Boolean) {
        engine.changeAuto(on)
        prefs.edit().putBoolean("auto", on).apply()
    }
    fun go(to: Place) {
        if (to == Place.CAMERA) {
            scope.launch { engine.showLast(Library.all(context).firstOrNull()?.uri) }
            engine.restart()
        }
        place = to
    }

    fun useTemplate(t: Template) {
        scope.launch {
            val s = Templates.stencil(context, t) ?: return@launch
            val style = GhostStyle.entries.find { it.name == prefs.getString("ghost", null) } ?: GhostStyle.PERSON
            ghost = Ghost(t.title, t.setup, s.photo.asImageBitmap(), s.person?.asImageBitmap(), s.outline?.asImageBitmap(), style, prefs.getFloat("strength", 0.5f))
            engine.useTemplate(t)
            place = Place.CAMERA
        }
    }

    fun changeGhost(g: Ghost?) {
        if (g == null) engine.useTemplate(null)
        else {
            if (g.flip != ghost?.flip) engine.useTemplate(engine.template, g.flip)
            prefs.edit().putString("ghost", g.style.name).putFloat("strength", g.strength).apply()
        }
        ghost = g
    }

    fun addTemplate(uri: Uri) {
        if (cutting) return
        cutting = true
        page = null
        place = Place.POSES
        scope.launch {
            try {
                // Antwortet die andere App nicht, darf das Hereinholen nicht für immer klemmen
                val load = scope.async(Dispatchers.IO) { runCatching { Templates.add(context, uri, engine.files) } }
                val t = withTimeoutOrNull(30_000) { load.await() }?.getOrThrow() ?: error("keine Antwort")
                own = withContext(Dispatchers.IO) { Templates.own(context) }
                useTemplate(t)
            } catch (e: Throwable) { // auch ein zu großes Bild
                if (e is CancellationException) throw e
                Toast.makeText(context, "Das Bild ließ sich nicht öffnen.", Toast.LENGTH_LONG).show()
            } finally {
                cutting = false
            }
        }
    }
    // Ein zweites geteiltes Bild wartet, bis das erste fertig ist
    LaunchedEffect(shared, cutting) {
        if (!cutting) shared?.let {
            open = null
            engine.stopSolo()
            addTemplate(it)
            onShared()
        }
    }
    // Der Rundumblick legt das Vorbild weg
    LaunchedEffect(engine.template) { if (engine.template == null) ghost = null }
    LaunchedEffect(engine) { own = withContext(Dispatchers.IO) { Templates.own(context) } }
    LaunchedEffect(engine) { engine.recover(); Library.sweep(context) }
    LaunchedEffect(engine) { if (!prefs.getBoolean("auto", true)) engine.changeAuto(false) }
    LaunchedEffect(engine) { engine.showLast(Library.all(context).firstOrNull()?.uri) }
    val uri = open
    if (uri != null) {
        ResultRoute(uri, engine.frozen?.asAndroidBitmap(), engine::propose, engine::layers, engine::like, engine::erase, engine::hunt, engine::bystanders) {
            open = null
            engine.restart()
        }
        return
    }
    engine.picks?.let { shots ->
        var busy by remember { mutableStateOf(false) }
        PickScreen(
            shots, busy,
            onKeep = { chosen ->
                busy = true
                scope.launch {
                    try {
                        // Das beste gleich zum Bearbeiten öffnen, die anderen liegen unter „Fotos“
                        open = engine.keepPicks(chosen).firstOrNull()
                        if (chosen.size > 1) Toast.makeText(context, "Die anderen findest du unter „Fotos“", Toast.LENGTH_LONG).show()
                    } catch (e: Exception) {
                        Toast.makeText(context, "Speichern hat nicht geklappt. Ist noch Platz auf dem Handy?", Toast.LENGTH_LONG).show()
                    } finally {
                        busy = false
                    }
                }
            },
            onAgain = { scope.launch { engine.dropPicks(); if (engine.moved) engine.startMotion() } },
            onDiscard = { scope.launch { engine.dropPicks() } },
        )
        return
    }
    when (page) {
        Page.SETTINGS -> {
            BackHandler { page = null }
            val journal = remember { Journal(context) }
            SettingsScreen(
                engine.auto, ::changeAuto, grid, ::changeGrid, versionOf(context), remember { journal.summary() },
                onHelp = { page = Page.HELP },
                onReport = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, journal.report(versionOf(context)))
                    context.startActivity(Intent.createChooser(send, null))
                },
                onLicenses = { page = Page.LICENSES },
                onBack = { page = null },
            )
            return
        }
        Page.HELP -> {
            BackHandler { page = Page.SETTINGS }
            IntroScreen("Verstanden") { page = Page.SETTINGS }
            return
        }
        Page.LICENSES -> {
            BackHandler { page = Page.SETTINGS }
            TextScreen("Lizenzen", remember { context.assets.open("lizenzen.txt").bufferedReader().use { it.readText() } }) { page = Page.SETTINGS }
            return
        }
        Page.LIGHT -> {
            BackHandler { page = null }
            val now by produceState(Instant.now()) { while (true) { delay(15_000); value = Instant.now() } }
            LightScreen(city, { city = it; prefs.edit().putString("city", it.name).apply() }, now) { page = null }
            return
        }
        null -> Unit
    }
    if (place == Place.SORT) {
        CleanupRoute(engine::freshen, ::go, engine::best)
        return
    }
    if (place == Place.PHOTOS) {
        if (digging) TreasuresRoute(engine::treasure, { open = it }) { digging = false }
        else if (long) {
            BackHandler { long = false }
            LongRoute(onDone = {
                // Aus dem Video kennt niemand die Lage des Handys
                PhotoStore.learnTilt(context, it)
                long = false
                open = it
            }) { long = false }
        }
        else LibraryRoute(engine::piece, { open = it }, { digging = true }, { long = true }, ::go)
        return
    }

    if (place == Place.POSES) {
        BackHandler { go(Place.CAMERA) }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::addTemplate) }
        PosesScreen(
            templates, own, { t -> thumbs[t.id] ?: Templates.photo(context, t)?.let { b -> Bitmap.createScaledBitmap(b, 360, 480, true) }?.also { thumbs.put(t.id, it) } }, cutting,
            onPick = ::useTemplate,
            onImport = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onDelete = { t ->
                if (engine.template?.id == t.id) changeGhost(null)
                scope.launch { own = withContext(Dispatchers.IO) { Templates.remove(context, t); Templates.own(context) } }
            },
            onMotion = { place = Place.CAMERA; changeGhost(null); engine.startMotion() },
            go = ::go,
        )
        return
    }

    DisposableEffect(engine) {
        engine.watching = true
        onDispose { engine.watching = false }
    }
    // Läuft im Takt des Bildschirms, nur solange die Kamera sichtbar ist
    LaunchedEffect(engine) { while (true) withFrameNanos { engine.frame() } }
    val thumb by produceState<ImageBitmap?>(null, engine.lastPhoto) {
        value = engine.lastPhoto?.let { runCatching { Darkroom.open(context, it, 256).render(Library.edit(context, it), border = false).asImageBitmap() }.getOrNull() }
    }
    var rebind by remember { mutableIntStateOf(0) }
    CameraScreen(
        CameraUi(engine.view, engine.motif, engine.zoomRange, engine.auto, engine.flash, engine.capturing, engine.place, thumb, engine.frozen, engine.format, engine.front, engine.pro, engine.limits, engine.tip, engine.motifName, engine.tourView, engine.lines, engine.heart, grid, ghost, engine.match, engine.solo),
        remember(engine) {
            CameraActions(
                shoot = {
                    androidView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    engine.shoot { open = it }
                },
                next = engine::nextSuggestion,
                zoom = engine::zoomTo,
                flash = engine::toggleFlash,
                focus = { x, y -> engine.tapFocus(x, y) },
                ownFrame = engine::lockOwn,
                adjust = engine::adjust,
                format = engine::changeFormat,
                flipCamera = { if (engine.flipCamera()) rebind++ },
                pro = { if (engine.changePro(it)) rebind++ },
                tour = engine::toggleTour,
                grid = ::changeGrid,
                search = engine::searchNow,
                auto = ::changeAuto,
                settings = { page = Page.SETTINGS },
                gold = { goldText(Instant.now(), city) },
                light = { page = Page.LIGHT },
                go = ::go,
                ghost = ::changeGhost,
                motion = { changeGhost(null); engine.startMotion() },
                solo = { if (engine.solo == null) engine.startSolo() else engine.stopSolo() },
            )
        },
    ) {
        val pv = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
        AndroidView({ pv }, Modifier.fillMaxSize())
        LaunchedEffect(pv, rebind) { engine.bind(owner, pv) }
    }
}

private fun versionOf(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

/** Fertige Vorschaubilder der Bibliothek, je knapp 1 MB. */
private val thumbs = LruCache<String, Bitmap>(60)

@Composable
private fun LibraryRoute(piece: suspend (Bitmap) -> Piece, onOpen: (Uri) -> Unit, onTreasures: () -> Unit, onLong: () -> Unit, go: (Place) -> Unit) {
    BackHandler { go(Place.CAMERA) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shots by remember { mutableStateOf<List<Shot>?>(null) }
    LaunchedEffect(Unit) { shots = Library.all(context) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                Library.import(context, uri)
                // Ein fremdes Foto kommt erst mal ohne Filter herein, nur gerade gerückt
                if (Library.edit(context, uri) == Edit()) {
                    PhotoStore.learnTilt(context, uri)
                    Library.saveEdit(context, uri, Edit(look = Look.ORIGINAL))
                }
                onOpen(uri)
            }
        }
    }
    var laid by remember { mutableStateOf<List<Shot>?>(null) }
    laid?.let {
        CollageRoute(it, piece) { laid = null }
        return
    }
    var planned by remember { mutableStateOf<List<Shot>?>(null) }
    planned?.let {
        FeedRoute(it) { planned = null }
        return
    }
    LibraryScreen(
        shots,
        thumb = { s ->
            val e = Library.edit(context, s.uri)
            val key = "${s.uri} ${e.encode()}"
            thumbs[key] ?: runCatching { Darkroom.open(context, s.uri, 420).render(e, border = false) }.getOrNull()?.also { thumbs.put(key, it) }
        },
        onOpen = { onOpen(it.uri) },
        onDelete = { s ->
            scope.launch {
                Library.remove(context, s)
                shots = Library.all(context)
            }
        },
        onImport = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onCollage = { laid = it },
        onFeed = { planned = it },
        onTreasures = onTreasures,
        onLong = onLong,
        go = go,
    )
}

@Composable
private fun CollageRoute(shots: List<Shot>, piece: suspend (Bitmap) -> Piece, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by remember { mutableStateOf(Format.STORY) }
    var paper by remember { mutableStateOf(Paperstock.WHITE) }
    var busy by remember { mutableStateOf(false) }
    val pieces by produceState<List<Piece>?>(null) {
        val all = shots.mapNotNull { s -> currentCoroutineContext().ensureActive(); runCatching { piece(Darkroom.open(context, s.uri, 1800).render(Library.edit(context, s.uri), border = false)) }.getOrNull() }
        currentCoroutineContext().ensureActive()
        if (all.size >= 2) value = all
        else {
            Toast.makeText(context, "Diese Fotos lassen sich nicht mehr öffnen.", Toast.LENGTH_LONG).show()
            onBack()
        }
    }
    val image by produceState<Bitmap?>(null, pieces, format, paper) { value = pieces?.let { withContext(Dispatchers.Default) { drawCollage(it, format, paper, COLLAGE_WIDTH) } } }

    fun finish(then: suspend (Bitmap) -> Unit) {
        val b = image ?: return
        busy = true
        scope.launch {
            try {
                then(b)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Toast.makeText(context, "Speichern hat nicht geklappt. Ist noch Platz auf dem Handy?", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }
    CollageScreen(
        image, shots.size, format, paper, busy, { format = it }, { paper = it },
        onSave = { finish { PhotoStore.save(context, it); Toast.makeText(context, "Liegt in deiner Galerie", Toast.LENGTH_SHORT).show() } },
        onShare = { finish { sendPhoto(context, PhotoStore.share(context, it), null) } },
        onInstagram = { finish { sendPhoto(context, PhotoStore.share(context, PhotoStore.forInstagram(it)), "com.instagram.android") } },
        onBack = onBack,
    )
}

/** Eine Collage, so breit in Bildpunkten: genug für Instagram und zum Ausdrucken in klein. */
private const val COLLAGE_WIDTH = 1620

internal fun sendPhoto(context: Context, out: Uri, app: String?, type: String = "image/jpeg") =
    send(context, Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, out), app)

internal fun sendPhotos(context: Context, all: List<Uri>, app: String?) =
    send(context, Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(all)), app)

private fun send(context: Context, send: Intent, app: String?) {
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(if (app == null) Intent.createChooser(send, null) else send.setPackage(app))
    } catch (e: ActivityNotFoundException) {
        if (app == null) return
        Toast.makeText(context, "Instagram ist nicht installiert.", Toast.LENGTH_SHORT).show()
        send(context, send.setPackage(null), null)
    }
}

/** Das fertige Foto als kurzes Video. */
@Composable
private fun ReelRoute(uri: Uri, edit: Edit, depth: suspend (Bitmap) -> Layers?, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(Motion.FRAME) }
    var done by remember { mutableStateOf<Bitmap?>(null) }
    val maker by produceState<ReelMaker?>(null, uri) {
        try {
            val room = Darkroom.open(context, uri, 3000)
            val finished = room.render(edit.copy(border = Border.NONE))
            val (whole, crop) = room.whole(edit)
            value = withContext(Dispatchers.Default) { ReelMaker(whole, finished, crop) }
            done = finished
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Toast.makeText(context, "Das Foto ließ sich nicht öffnen.", Toast.LENGTH_LONG).show()
            onBack()
        } catch (e: OutOfMemoryError) {
            Toast.makeText(context, "Dafür reicht der Arbeitsspeicher gerade nicht.", Toast.LENGTH_LONG).show()
            onBack()
        }
    }
    // Die Tiefe wird erst gerechnet, wenn jemand die 3D-Bewegung antippt, und dann behalten
    var relief by remember { mutableStateOf<Pair<ReliefFilm, Boolean>?>(null) }
    LaunchedEffect(kind, done) {
        val photo = done ?: return@LaunchedEffect
        if (kind != Motion.DEPTH || relief != null) return@LaunchedEffect
        val layers = depth(photo)
        if (layers == null) {
            Toast.makeText(context, "Die Tiefe ließ sich hier nicht erkennen.", Toast.LENGTH_LONG).show()
            kind = Motion.FRAME
        } else relief = withContext(Dispatchers.Default) { ReliefFilm(photo, layers) to (layers.spread() < 0.2f) }
    }
    val film: Film? = if (kind == Motion.FRAME) maker else relief?.first
    val hint = when {
        kind == Motion.DEPTH -> if (relief?.second == true) "Hier ist alles etwa gleich weit weg, die Bewegung bleibt klein." else "Das Motiv steht, drumherum bewegt es sich."
        (maker?.reel?.crop?.area ?: 0f) < 0.94f -> "Erst das ganze Bild, dann dein Ausschnitt."
        else -> "Mit einem Ausschnitt aus „Ideen“ fährt die Kamera auch hinein."
    }
    var part by remember { mutableStateOf<Float?>(null) }
    // Einmal gerechnet reicht für Speichern und Teilen
    val files = remember { mutableMapOf<Motion, File>() }
    val saved = remember { mutableSetOf<Motion>() }

    fun make(then: suspend (File) -> Unit) {
        val m = film ?: return
        val now = kind
        if (part != null) return
        part = 0f
        scope.launch {
            try {
                val f = files[now]?.takeIf { it.exists() } ?: PhotoStore.shareFile(context, "mp4").also { f -> m.write(f) { part = it } }
                files[now] = f
                then(f)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "Das Video hat nicht geklappt. Ist noch Platz auf dem Handy?", Toast.LENGTH_LONG).show()
            } catch (e: OutOfMemoryError) {
                Toast.makeText(context, "Dafür reicht der Arbeitsspeicher gerade nicht.", Toast.LENGTH_LONG).show()
            } finally {
                part = null
            }
        }
    }
    ReelScreen(
        film, kind, hint, part, onKind = { kind = it },
        onSave = {
            make {
                val before = kind in saved
                if (!before) Film.save(context, it)
                Toast.makeText(context, if (before) "Ist schon in deiner Galerie" else "In der Galerie gespeichert", Toast.LENGTH_SHORT).show()
                saved += kind
            }
        },
        onShare = { make { sendPhoto(context, PhotoStore.shareUri(context, it), null, "video/mp4") } },
        onInstagram = { make { sendPhoto(context, PhotoStore.shareUri(context, it), "com.instagram.android", "video/mp4") } },
        onBack = onBack,
    )
}

private enum class Extra { VIDEO, CAPTION, CAROUSEL, DOUBLE }

@Composable
private fun ResultRoute(uri: Uri, placeholder: Bitmap?, propose: suspend (Bitmap, Format) -> List<Proposal>, depth: suspend (Bitmap) -> Layers?, like: suspend (Bitmap, Template, Boolean) -> Proposal?, erase: suspend (Bitmap, Stroke) -> Patch?, hunt: suspend (Bitmap, Int) -> List<Proposal>?, bystanders: suspend (Bitmap) -> List<Frame>, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var edit by remember(uri) { mutableStateOf(Library.edit(context, uri)) }
    var busy by remember { mutableStateOf(false) }
    var isNew by remember(uri) { mutableStateOf(Library.isNew(context, uri)) }
    val canStraighten = remember(uri) { PhotoStore.tiltOf(context, uri)?.let { Leveling.of(it.wanted(straight = true, upright = 0f)) } != null }
    val lean = remember(uri) { PhotoStore.tiltOf(context, uri)?.lean }
    // Am Regler ziehen soll nicht bei jedem Schritt alle Vorschläge neu rechnen
    var upright by remember(uri) { mutableStateOf(edit.upright) }
    LaunchedEffect(uri, edit.upright) {
        if (upright != edit.upright) delay(500)
        upright = edit.upright
    }
    val raw by produceState<Bitmap?>(null, uri) {
        value = try {
            PhotoStore.load(context, uri, 1600)
        } catch (e: Exception) { // gelöscht oder Leseerlaubnis weg
            Toast.makeText(context, "Das Foto ist nicht mehr da.", Toast.LENGTH_LONG).show()
            onBack()
            null
        }
    }
    // Das ganze Foto ohne Filter, aber ohne das schon Weggeputzte. Darauf bauen alle Vorschläge auf
    val cleaned by produceState<Pair<Bitmap, List<Spot>>?>(null, raw, edit.spots) {
        val spots = edit.spots
        value = raw?.let { r -> withContext(Dispatchers.IO) { PatchStore.apply(context, uri, r, spots) } to spots }
    }
    val pic = cleaned?.first
    // Einmal gerechnet und gemerkt
    val layers by produceState<Layers?>(null, pic) {
        val (r, spots) = cleaned ?: return@produceState
        val known = withContext(Dispatchers.IO) { DepthStore.load(context, uri, spots) }
        // Karten von vor 2.3 wissen noch nicht, was das Motiv ist
        value = known?.takeIf { it.subject != null } ?: depth(r)?.also { withContext(Dispatchers.IO) { DepthStore.save(context, uri, it, spots) } } ?: known
    }
    val previews by produceState(emptyMap<Look, Bitmap>(), pic, edit.straight, upright, edit.format, edit.turns, edit.flip, edit.mood) {
        val r = pic ?: return@produceState
        val b = PhotoStore.cut(PhotoStore.level(r, PhotoStore.tiltOf(context, uri), edit.copy(upright = upright)), edit)
        val small = Bitmap.createScaledBitmap(b, 200, max(1, 200 * b.height / b.width), true)
        for (l in Look.entries) value = value + (l to PhotoStore.applyLook(small, l, mood = edit.mood))
    }
    var own by remember { mutableStateOf(Library.filters(context)) }
    val ownPreviews by produceState(emptyMap<OwnFilter, Bitmap>(), pic, own, edit.straight, upright, edit.format, edit.turns, edit.flip) {
        val r = pic ?: return@produceState
        if (own.isEmpty()) return@produceState
        val b = PhotoStore.cut(PhotoStore.level(r, PhotoStore.tiltOf(context, uri), edit.copy(upright = upright)), edit)
        val small = Bitmap.createScaledBitmap(b, 200, max(1, 200 * b.height / b.width), true)
        for (f in own) value = value + (f to PhotoStore.applyLook(small, Look.AUTO, palette = f.palette))
    }
    var learning by remember { mutableStateOf(false) }
    val learn = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { from ->
        if (from != null) scope.launch {
            learning = true
            try {
                val f = Library.addFilter(context, withContext(Dispatchers.Default) { Palette.of(PhotoStore.rgb(PhotoStore.load(context, from, 700))) })
                own = Library.filters(context)
                edit = edit.use(f.palette)
                Toast.makeText(context, "Gespeichert als „${f.name}“. Noch mal antippen, um ihn zu löschen.", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Toast.makeText(context, "Das Bild ließ sich nicht öffnen.", Toast.LENGTH_LONG).show()
            } finally {
                learning = false
            }
        }
    }
    // 4:5 füllt im Feed am meisten Platz; wer beim Fotografieren etwas anderes gewählt hat, bekommt das
    val target = remember(uri) { edit.format.takeIf { it != Format.CLASSIC } ?: Format.POST }
    val ready by produceState<List<Pair<Proposal, Bitmap>>?>(null, pic, edit.straight, upright, edit.turns, edit.flip) {
        value = null
        val r = pic ?: return@produceState
        val turned = Edit(straight = edit.straight, upright = upright, turns = edit.turns, flip = edit.flip)
        val b = PhotoStore.cut(PhotoStore.level(r, PhotoStore.tiltOf(context, uri), turned), turned)
        val small = Bitmap.createScaledBitmap(b, max(1, b.width / 3), max(1, b.height / 3), true)
        // Mit Vorbild fotografiert: Zuschnitt und Farben von dort stehen ganz vorn
        val model = Library.template(context, uri)?.let { (id, flip) -> withContext(Dispatchers.IO) { Templates.find(context, id) }?.let { like(b, it, flip) } }
        val found = listOfNotNull(model) + propose(b, target)
        // Neue Aufnahme: den passendsten Filter gleich anlegen, außer man hat schon selbst einen gewählt
        if (isNew && found.isNotEmpty()) {
            if (edit.look == Look.AUTO && edit.palette == null && edit.amount == 1f) edit = edit.lookOf(found.first())
            isNew = false
            Library.saveEdit(context, uri, edit)
            Library.chosen(context, uri)
        }
        value = found.map { p -> p to PhotoStore.applyLook(PhotoStore.cut(small, Edit().with(p)), p.look, p.amount, p.palette, p.mood) }
    }
    // „Auto“ richtet sich nach dem Erkannten. Fotos, die schon mit dem alten „Auto“ bearbeitet sind, ändern sich nicht von selbst
    LaunchedEffect(ready, edit.look, edit.palette) {
        val seen = ready?.firstNotNullOfOrNull { it.first.mood }
        if (seen != null && edit.mood == null && (edit.look != Look.AUTO || edit.palette != null)) edit = edit.copy(mood = seen)
    }
    // Auf Knopfdruck: Was steckt noch in diesem Foto?
    var finds by remember(pic, edit.straight, upright, edit.turns, edit.flip) { mutableStateOf<List<Pair<Proposal, Bitmap>>?>(null) }
    var hunting by remember { mutableIntStateOf(0) }
    var huntId by remember { mutableIntStateOf(0) }
    // Gedreht, gespiegelt oder geputzt: Eine laufende Suche passt nicht mehr zum Bild
    LaunchedEffect(pic, edit.straight, upright, edit.turns, edit.flip) { hunting = 0 }

    fun startHunt() {
        val r = pic ?: return
        if (hunting != 0) return
        val id = ++huntId
        hunting = id
        val turned = Edit(straight = edit.straight, upright = upright, turns = edit.turns, flip = edit.flip)
        scope.launch {
            val b = PhotoStore.cut(PhotoStore.level(r, PhotoStore.tiltOf(context, uri), turned), turned)
            val found = hunt(b, PhotoStore.longSide(context, uri))
            val shown = found?.map { p -> p to PhotoStore.applyLook(PhotoStore.cut(b, Edit().with(p)), p.look, p.amount, mood = p.mood) }
            if (hunting != id) return@launch
            hunting = 0
            finds = shown
            if (found == null) Toast.makeText(context, "Die Suche hat nicht geklappt. Versuch es noch mal.", Toast.LENGTH_LONG).show()
            else if (found.isEmpty()) Toast.makeText(context, "Mehr steckt hier nicht drin. So wie es ist, ist es am stärksten.", Toast.LENGTH_LONG).show()
        }
    }

    // Hebt sich das Motiv klar ab, gibt es die Empfehlung noch einmal mit unscharfem Hintergrund
    val deep by produceState<Pair<Proposal, Bitmap>?>(null, ready, layers) {
        value = null
        val l = layers?.takeIf { it.clear } ?: return@produceState
        val r = pic ?: return@produceState
        val p = ready?.firstOrNull { !it.first.model }?.first?.copy(blur = 0.6f) ?: return@produceState
        val small = Bitmap.createScaledBitmap(r, max(1, r.width / 3), max(1, r.height / 3), true)
        val turned = Edit(straight = edit.straight, upright = upright, turns = edit.turns, flip = edit.flip)
        value = p to Darkroom(small, PhotoStore.tiltOf(context, uri), PhotoStore.Info("", Date()), layers = l).render(turned.with(p))
    }
    var shown by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var before by remember(uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(raw, layers) {
        val r = raw ?: return@LaunchedEffect
        val room = Darkroom(r, PhotoStore.tiltOf(context, uri), PhotoStore.info(context, uri), layers = layers) { b, spots -> PatchStore.apply(context, uri, b, spots) }
        // Beim Ziehen am Regler immer nur den neuesten Stand rechnen
        snapshotFlow { edit }.conflate().collect {
            // Erst beide rechnen, dann zusammen zeigen, sonst passen die Hälften kurz nicht zueinander
            val after = room.render(it)
            val plain = room.before(it)
            shown = after
            before = plain
        }
    }
    // Jede Änderung merken; das Original bleibt unberührt
    LaunchedEffect(uri) { snapshotFlow { edit }.drop(1).collect { Library.saveEdit(context, uri, it) } }

    var wiping by remember { mutableStateOf(false) }
    LaunchedEffect(uri) { withContext(Dispatchers.IO) { PatchStore.tidy(context, uri, edit.spots) } }

    // Wer schon weg ist, wird nicht noch einmal markiert: gesucht wird im geputzten Foto
    var cleaning by remember { mutableStateOf(false) }
    // Die alten Markierungen bleiben, bis die neuen da sind: Wer gleich den Nächsten antippt, soll ihn auch treffen
    var people by remember(uri) { mutableStateOf(emptyList<Frame>()) }
    LaunchedEffect(pic, cleaning) { if (cleaning) pic?.let { people = bystanders(it) } }

    fun wipe(strokes: List<Stroke>) {
        if (wiping) return
        wiping = true
        scope.launch {
            // Erst am Ende übernehmen, sonst rechnet nach jeder Stelle alles andere neu
            val fresh = mutableListOf<Spot>()
            try {
                // Groß gerechnet, damit die Stelle auch im gespeicherten Foto scharf ist
                // Ein Strich quer durchs ganze Bild braucht viel Umgebung, dafür reicht etwas weniger Auflösung
                val long = strokes.maxOf { s -> s.points.let { p -> max(p.maxOf { it.first } - p.minOf { it.first }, p.maxOf { it.second } - p.minOf { it.second }) } }
                val large = PhotoStore.load(context, uri, if (long > 0.3f) 2600 else 4000)
                var clean = withContext(Dispatchers.IO) { PatchStore.apply(context, uri, large, edit.spots) }
                for ((i, stroke) in strokes.withIndex()) {
                    val patch = erase(clean, stroke)
                    if (patch == null) {
                        Toast.makeText(context, "Das ist zu viel auf einmal. Mal nur über das, was stört.", Toast.LENGTH_LONG).show()
                        break
                    }
                    val spot = withContext(Dispatchers.IO) { PatchStore.save(context, uri, patch) }
                    // Der Nächste wird schon ohne den Vorigen gerechnet
                    if (i < strokes.lastIndex) clean = withContext(Dispatchers.IO) { PatchStore.apply(context, uri, clean, listOf(spot)) }
                    fresh += spot
                    people = people.filter { p -> stroke.points.none { (x, y) -> x in p.left..p.right && y in p.top..p.bottom } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "Das hat nicht geklappt. Versuch es noch mal.", Toast.LENGTH_LONG).show()
            } catch (e: OutOfMemoryError) {
                Toast.makeText(context, "Dafür reicht der Arbeitsspeicher gerade nicht.", Toast.LENGTH_LONG).show()
            } finally {
                if (fresh.isNotEmpty()) edit = edit.copy(spots = edit.spots + fresh)
                wiping = false
            }
        }
    }

    /** Volle Auflösung; ganz ohne Bearbeitung ist das Original schon die beste Datei. */
    suspend fun export(insta: Boolean, share: Boolean): Uri {
        val e = edit
        if (!insta && e.copy(straight = e.straight && canStraighten, mood = null) == Edit(look = Look.ORIGINAL, straight = false, amount = e.amount)) return uri
        if (share) return PhotoStore.share(context, Darkroom.open(context, uri, 6000, insta).render(e))
        // Zweimal auf Speichern getippt: eine Kopie genügt
        if (Library.isSaved(context, uri, e)) return uri
        return PhotoStore.save(context, Darkroom.open(context, uri, 6000).render(e)).also { Library.saved(context, uri, e, it) }
    }

    fun run(insta: Boolean = false, share: Boolean = false, then: (Uri) -> Unit) {
        busy = true
        scope.launch {
            try {
                then(export(insta, share))
            } catch (e: Exception) {
                Toast.makeText(context, "Speichern hat nicht geklappt. Ist noch Platz auf dem Handy?", Toast.LENGTH_LONG).show()
            } catch (e: OutOfMemoryError) {
                Toast.makeText(context, "Das Foto ist zu groß für den Arbeitsspeicher.", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    fun send(out: Uri, app: String?) = sendPhoto(context, out, app)

    var making by remember(uri) { mutableStateOf<Extra?>(null) }
    fun extra(e: Extra) = if (wiping || isNew) Toast.makeText(context, "Einen Moment, das Foto ist noch nicht fertig.", Toast.LENGTH_SHORT).show() else making = e
    ResultScreen(
        shown ?: placeholder, before, previews, ready?.let { r -> r.take(1) + listOfNotNull(deep) + r.drop(1) + finds.orEmpty() }, edit, canStraighten, busy || shown == null,
        note = ready.let { r -> if (isNew && r == null) "Ich suche den passenden Filter …" else r?.firstNotNullOfOrNull { it.first.mood }?.let { "Erkannt: ${it.title}" } },
        onEdit = { edit = it },
        actions = ResultActions(
            back = onBack,
            save = { run { Toast.makeText(context, if (it == uri) "Ist schon in deiner Galerie" else "In der Galerie gespeichert", Toast.LENGTH_SHORT).show() } },
            share = { run(share = true) { send(it, null) } },
            delete = {
                scope.launch {
                    Library.all(context).firstOrNull { it.uri == uri }?.let { Library.remove(context, it) }
                    onBack()
                }
            },
            imported = remember(uri) { Library.isImported(context, uri) },
            focus = raw?.takeIf { layers != null }?.let { r ->
                { x, y -> edit.original(x, y, r.width, r.height).let { (u, v) -> edit = edit.copy(focusX = u, focusY = v, blur = if (edit.blur > 0f) edit.blur else 0.6f) } }
            },
            splash = layers?.let(Splash::useful) == true,
            lean = lean,
            own = OwnFilters(
                own.map { it to ownPreviews[it] }, learning,
                add = { learn.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                remove = { f ->
                    Library.removeFilter(context, f)
                    own = Library.filters(context)
                },
            ),
            hunt = Hunt(hunting != 0, if (finds == null) ::startHunt else null),
            wiping = Wiping(
                pic, wiping, edit.spots.size, ::wipe, people = people, open = { cleaning = true },
                undo = {
                    val last = edit.spots.lastOrNull()
                    if (last != null) {
                        edit = edit.copy(spots = edit.spots.dropLast(1))
                        scope.launch(Dispatchers.IO) { PatchStore.remove(context, uri, last) }
                    }
                },
            ),
            instagram = { run(insta = true, share = true) { send(it, "com.instagram.android") } },
            // Erst, wenn alles feststeht, sonst zeigen sie noch den alten Stand
            video = { extra(Extra.VIDEO) }, caption = { extra(Extra.CAPTION) }, carousel = { extra(Extra.CAROUSEL) }, double = { extra(Extra.DOUBLE) },
        ),
    )
    // Liegt darüber, damit man danach im selben Werkzeug weitermacht
    when (making) {
        Extra.VIDEO -> ReelRoute(uri, edit, depth) { making = null }
        Extra.CAPTION -> CaptionRoute(uri, edit, depth) { making = null }
        Extra.CAROUSEL -> CarouselRoute(uri, edit, hunt) { making = null }
        Extra.DOUBLE -> DoubleRoute(uri, edit, depth) { making = null }
        null -> Unit
    }
}
