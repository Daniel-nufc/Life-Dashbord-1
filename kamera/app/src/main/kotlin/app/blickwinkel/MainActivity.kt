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
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Grid
import app.blickwinkel.composer.Leveling
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Phase
import app.blickwinkel.composer.Proposal
import kotlin.math.max
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val black = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(black, black)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Yellow, background = Ink, surface = Ink)) { Root() }
        }
    }
}

@Composable
private fun Root() {
    val context = LocalContext.current
    fun allowed() = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    var denied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        denied = !it
    }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { granted = allowed() } }

    if (granted) CameraRoute()
    else Column(Modifier.fillMaxSize().background(Ink).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("Ohne Kamera geht es nicht", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(
            "Blickwinkel braucht die Kamera, um deinen Ausschnitt zu finden. Alle Bilder bleiben auf deinem Handy.",
            Modifier.padding(vertical = 16.dp), color = Color.White.copy(alpha = 0.75f), textAlign = TextAlign.Center,
        )
        Button(
            {
                if (denied) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                else ask.launch(Manifest.permission.CAMERA)
            },
            colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Color.Black),
        ) { Text(if (denied) "Einstellungen öffnen" else "Kamera erlauben") }
    }
}

@Composable
private fun CameraRoute() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val androidView = LocalView.current
    val scope = rememberCoroutineScope()
    val engine = remember { CameraEngine(context.applicationContext, scope) }
    var open by remember { mutableStateOf<Uri?>(null) }

    DisposableEffect(engine) { onDispose { engine.close() } }
    LaunchedEffect(engine, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            engine.pose.displayRotation = androidView.display?.rotation ?: 0
            engine.pose.start()
            try {
                awaitCancellation()
            } finally {
                engine.pose.stop()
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

    val prefs = remember { context.getSharedPreferences("camera", Context.MODE_PRIVATE) }
    var grid by remember { mutableStateOf(Grid.entries.find { it.name == prefs.getString("grid", null) } ?: Grid.GOLDEN) }
    var library by remember { mutableStateOf(false) }
    var cleanup by remember { mutableStateOf(false) }
    LaunchedEffect(engine) { engine.showLast(Library.all(context).firstOrNull()?.uri) }
    val uri = open
    if (uri != null) {
        ResultRoute(uri, engine.frozen?.asAndroidBitmap(), engine::propose) {
            open = null
            engine.restart()
        }
        return
    }
    if (cleanup) {
        CleanupRoute(engine::freshen) { cleanup = false }
        return
    }
    if (library) {
        LibraryRoute({ open = it }, { cleanup = true }) {
            library = false
            scope.launch { engine.showLast(Library.all(context).firstOrNull()?.uri) }
            engine.restart()
        }
        return
    }

    // Läuft im Takt des Bildschirms, nur solange die Kamera sichtbar ist
    LaunchedEffect(engine) { while (true) withFrameNanos { engine.frame() } }
    val thumb by produceState<ImageBitmap?>(null, engine.lastPhoto) {
        value = engine.lastPhoto?.let { runCatching { Darkroom.open(context, it, 256).render(Library.edit(context, it), border = false).asImageBitmap() }.getOrNull() }
    }
    var rebind by remember { mutableIntStateOf(0) }
    CameraScreen(
        CameraUi(engine.view, engine.motif, engine.zoomRange, engine.auto, engine.flash, engine.capturing, engine.hasMore, thumb, engine.frozen, engine.format, engine.front, engine.pro, engine.limits, engine.tip, engine.motifName, engine.tourView, engine.lines, engine.heart, grid),
        remember(engine) {
            CameraActions(
                shoot = {
                    androidView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    engine.shoot { open = it }
                },
                toggleAi = engine::toggleAi,
                next = engine::nextSuggestion,
                zoom = engine::zoomTo,
                flash = engine::toggleFlash,
                focus = { x, y -> engine.tapFocus(x, y) },
                ownFrame = engine::lockOwn,
                openLibrary = { library = true },
                adjust = engine::adjust,
                format = engine::changeFormat,
                flipCamera = { if (engine.flipCamera()) rebind++ },
                pro = { if (engine.changePro(it)) rebind++ },
                tour = engine::toggleTour,
                grid = {
                    grid = grid.next()
                    prefs.edit().putString("grid", grid.name).apply()
                },
            )
        },
    ) {
        val pv = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
        AndroidView({ pv }, Modifier.fillMaxSize())
        LaunchedEffect(pv, rebind) { engine.bind(owner, pv) }
    }
}

/** Fertige Vorschaubilder der Bibliothek, je knapp 1 MB. */
private val thumbs = LruCache<String, Bitmap>(60)

@Composable
private fun LibraryRoute(onOpen: (Uri) -> Unit, onCleanup: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shots by remember { mutableStateOf<List<Shot>?>(null) }
    LaunchedEffect(Unit) { shots = Library.all(context) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            Library.import(context, uri)
            // Ein fremdes Foto kommt erst mal unverändert herein
            if (Library.edit(context, uri) == Edit()) Library.saveEdit(context, uri, Edit(look = Look.ORIGINAL))
            onOpen(uri)
        }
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
        onBack = onBack,
        onCleanup = onCleanup,
    )
}

@Composable
private fun ResultRoute(uri: Uri, placeholder: Bitmap?, propose: suspend (Bitmap, Format) -> List<Proposal>, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var edit by remember(uri) { mutableStateOf(Library.edit(context, uri)) }
    var busy by remember { mutableStateOf(false) }
    var isNew by remember(uri) { mutableStateOf(Library.isNew(context, uri)) }
    val canStraighten = remember(uri) { PhotoStore.tiltOf(context, uri)?.let(Leveling::of) != null }
    val raw by produceState<Bitmap?>(null, uri) {
        value = try {
            PhotoStore.load(context, uri, 1600)
        } catch (e: Exception) { // gelöscht oder Leseerlaubnis weg
            Toast.makeText(context, "Das Foto ist nicht mehr da.", Toast.LENGTH_LONG).show()
            onBack()
            null
        }
    }
    val previews by produceState(emptyMap<Look, Bitmap>(), raw, edit.straight, edit.format, edit.turns, edit.flip) {
        val r = raw ?: return@produceState
        val b = PhotoStore.cut(if (edit.straight) PhotoStore.straighten(r, PhotoStore.tiltOf(context, uri)) else r, edit)
        val small = Bitmap.createScaledBitmap(b, 200, max(1, 200 * b.height / b.width), true)
        for (l in Look.entries) value = value + (l to PhotoStore.applyLook(small, l))
    }
    // 4:5 füllt im Feed am meisten Platz; wer beim Fotografieren etwas anderes gewählt hat, bekommt das
    val target = remember(uri) { edit.format.takeIf { it != Format.CLASSIC } ?: Format.POST }
    val ready by produceState<List<Pair<Proposal, Bitmap>>?>(null, raw, edit.straight, edit.turns, edit.flip) {
        value = null
        val r = raw ?: return@produceState
        val turned = Edit(straight = edit.straight, turns = edit.turns, flip = edit.flip)
        val b = PhotoStore.cut(if (turned.straight) PhotoStore.straighten(r, PhotoStore.tiltOf(context, uri)) else r, turned)
        val small = Bitmap.createScaledBitmap(b, max(1, b.width / 3), max(1, b.height / 3), true)
        val found = propose(b, target)
        // Neue Aufnahme: den passendsten Filter gleich anlegen, außer man hat schon selbst einen gewählt
        if (isNew && found.isNotEmpty()) {
            if (edit.look == Look.AUTO && edit.amount == 1f) edit = edit.lookOf(found.first())
            isNew = false
            Library.saveEdit(context, uri, edit)
            Library.chosen(context, uri)
        }
        value = found.map { p -> p to PhotoStore.applyLook(PhotoStore.cut(small, Edit().with(p)), p.look, p.amount) }
    }
    var shown by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var before by remember(uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(raw) {
        val r = raw ?: return@LaunchedEffect
        val room = Darkroom(r, PhotoStore.tiltOf(context, uri), PhotoStore.info(context, uri))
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

    /** Volle Auflösung; ganz ohne Bearbeitung ist das Original schon die beste Datei. */
    suspend fun export(insta: Boolean, share: Boolean): Uri {
        val e = edit
        if (!insta && e.copy(straight = e.straight && canStraighten) == Edit(look = Look.ORIGINAL, straight = false, amount = e.amount)) return uri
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

    fun send(out: Uri, app: String?) {
        val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, out).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            context.startActivity(if (app == null) Intent.createChooser(send, null) else send.setPackage(app))
        } catch (e: ActivityNotFoundException) {
            if (app == null) return
            Toast.makeText(context, "Instagram ist nicht installiert.", Toast.LENGTH_SHORT).show()
            send(out, null)
        }
    }

    ResultScreen(
        shown ?: placeholder, before, previews, ready, edit, canStraighten, busy || shown == null,
        note = ready.let { r -> if (isNew && r == null) "Ich suche den passenden Filter …" else r?.firstOrNull()?.first?.mood?.let { "Erkannt: ${it.title}" } },
        onEdit = { edit = it },
        actions = ResultActions(
            back = onBack,
            save = { run { Toast.makeText(context, if (it == uri) "Ist schon in deiner Galerie" else "In der Galerie gespeichert", Toast.LENGTH_SHORT).show() } },
            share = { run(share = true) { send(it, null) } },
            instagram = { run(insta = true, share = true) { send(it, "com.instagram.android") } },
        ),
    )
}
