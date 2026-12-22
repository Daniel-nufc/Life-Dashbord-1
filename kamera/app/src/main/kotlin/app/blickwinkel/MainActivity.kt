package app.blickwinkel

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import app.blickwinkel.composer.Developer
import app.blickwinkel.composer.Leveling
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Phase
import kotlin.math.max
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.conflate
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

    val uri = open
    if (uri != null) {
        ResultRoute(uri, engine.frozen?.asAndroidBitmap()) {
            open = null
            engine.restart()
        }
        return
    }

    // Läuft im Takt des Bildschirms, nur solange die Kamera sichtbar ist
    LaunchedEffect(engine) { while (true) withFrameNanos { engine.frame() } }
    val thumb by produceState<ImageBitmap?>(null, engine.lastPhoto) {
        value = engine.lastPhoto?.let { runCatching { PhotoStore.load(context, it, 256).asImageBitmap() }.getOrNull() }
    }
    CameraScreen(
        CameraUi(engine.view, engine.motif, engine.zoomRange, engine.auto, engine.flash, engine.capturing, engine.hasMore, thumb, engine.frozen),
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
                focus = { x, y -> engine.meter(x, y, keep = false) },
                ownFrame = engine::lockOwn,
                openLast = { open = engine.lastPhoto },
            )
        },
    ) {
        val pv = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
        AndroidView({ pv }, Modifier.fillMaxSize())
        LaunchedEffect(pv) { engine.bind(owner, pv) }
    }
}

@Composable
private fun ResultRoute(uri: Uri, placeholder: Bitmap?, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var edit by remember(uri) { mutableStateOf(Edit()) }
    var busy by remember { mutableStateOf(false) }
    val details = remember(uri) { PhotoStore.details(context, uri) }
    val tilt = remember(uri) { PhotoStore.tiltOf(context, uri) }
    val canStraighten = remember(tilt) { tilt?.let(Leveling::of) != null }
    val raw by produceState<Bitmap?>(null, uri) {
        value = try {
            PhotoStore.load(context, uri, 1600)
        } catch (e: java.io.IOException) {
            Toast.makeText(context, "Das Foto ist nicht mehr da.", Toast.LENGTH_LONG).show()
            onBack()
            null
        }
    }
    val base by produceState<Bitmap?>(null, raw, edit.straight) {
        value = raw?.let { if (edit.straight) PhotoStore.straighten(it, tilt) else it }
    }
    val previews by produceState(emptyMap<Look, Bitmap>(), base) {
        val b = base ?: return@produceState
        val small = Bitmap.createScaledBitmap(b, 200, max(1, 200 * b.height / b.width), true)
        for (l in Look.entries) value = value + (l to PhotoStore.applyLook(small, l))
    }
    var shown by remember(uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(uri) {
        var forPhoto: Bitmap? = null
        var forLook: Look? = null
        var dev: Developer? = null
        // Beim Ziehen am Regler immer nur den neuesten Stand rechnen
        snapshotFlow { base to edit }.conflate().collect { (b, e) ->
            if (b == null) return@collect
            if (b !== forPhoto || e.look != forLook) {
                dev = if (e.look == Look.ORIGINAL) null else PhotoStore.prepare(b, e.look)
                forPhoto = b
                forLook = e.look
            }
            val done = dev?.let { PhotoStore.develop(b, it, e.amount) } ?: b
            shown = PhotoStore.addBorder(done, e.border, PhotoStore.deviceName(), details)
        }
    }

    /** Volle Auflösung; ganz ohne Bearbeitung ist das Original schon die beste Datei. */
    suspend fun export(): Uri {
        val e = edit
        val straighten = e.straight && canStraighten
        if (e.look == Look.ORIGINAL && e.border == Border.NONE && !straighten) return uri
        var full = PhotoStore.load(context, uri, 6000)
        if (straighten) full = PhotoStore.straighten(full, tilt)
        return PhotoStore.save(context, PhotoStore.addBorder(PhotoStore.applyLook(full, e.look, e.amount), e.border, PhotoStore.deviceName(), details))
    }

    fun run(then: (Uri) -> Unit) {
        busy = true
        scope.launch {
            try {
                then(export())
            } catch (e: Exception) {
                Toast.makeText(context, "Speichern hat nicht geklappt. Ist noch Platz auf dem Handy?", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    ResultScreen(
        shown ?: placeholder, raw, previews, edit, canStraighten, busy || shown == null, { edit = it }, onBack,
        onSave = { run { Toast.makeText(context, "In der Galerie gespeichert", Toast.LENGTH_SHORT).show() } },
        onShare = {
            run { out ->
                val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, out)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(Intent.createChooser(send, null))
            }
        },
    )
}
