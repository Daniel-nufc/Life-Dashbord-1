package app.blickwinkel

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.DisplayOrientedMeteringPointFactory
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionSessionConfig
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import app.blickwinkel.composer.Act
import app.blickwinkel.composer.Body
import app.blickwinkel.composer.BodyFinder
import app.blickwinkel.composer.Coach
import app.blickwinkel.composer.Collage
import app.blickwinkel.composer.Composer
import app.blickwinkel.composer.Critic
import app.blickwinkel.composer.Director
import app.blickwinkel.composer.Eraser
import app.blickwinkel.composer.FaceLight
import app.blickwinkel.composer.FaceReader
import app.blickwinkel.composer.Footage
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Fresh
import app.blickwinkel.composer.Guide
import app.blickwinkel.composer.GuideView
import app.blickwinkel.composer.Highlight
import app.blickwinkel.composer.Highlights
import app.blickwinkel.composer.Hint
import app.blickwinkel.composer.Judges
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Lens
import app.blickwinkel.composer.LightGuard
import app.blickwinkel.composer.LightLevel
import app.blickwinkel.composer.Line
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.ModelFiles
import app.blickwinkel.composer.Moment
import app.blickwinkel.composer.Moments
import app.blickwinkel.composer.Motif
import app.blickwinkel.composer.Motion
import app.blickwinkel.composer.Palette
import app.blickwinkel.composer.Patch
import app.blickwinkel.composer.PeopleFinder
import app.blickwinkel.composer.Phase
import app.blickwinkel.composer.Portrait
import app.blickwinkel.composer.PortraitFinder
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.RgbImage
import app.blickwinkel.composer.Seen
import app.blickwinkel.composer.Session
import app.blickwinkel.composer.Stroke
import app.blickwinkel.composer.Suggestion
import app.blickwinkel.composer.Tilt
import app.blickwinkel.composer.Tip
import app.blickwinkel.composer.Tour
import app.blickwinkel.composer.Wish
import app.blickwinkel.composer.align
import app.blickwinkel.composer.balanced
import app.blickwinkel.composer.bestShot
import app.blickwinkel.composer.coach
import app.blickwinkel.composer.readRgb
import app.blickwinkel.composer.FaceZoom
import app.blickwinkel.composer.looksFor
import app.blickwinkel.composer.nightly
import app.blickwinkel.composer.rank
import app.blickwinkel.composer.sightedCrop
import app.blickwinkel.composer.tipFor
import app.blickwinkel.composer.turnBetween
import app.blickwinkel.composer.varied
import app.blickwinkel.composer.withAuto
import app.blickwinkel.composer.View
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Stand einer Sitzung ohne Helfer: Ansage, Runde (ab 0), Countdown und wie viele Bilder es schon gibt. */
data class SoloView(val text: String, val round: Int, val rounds: Int, val count: Int? = null, val shots: Int = 0)

/** Ein Bild daraus, noch nicht in der Galerie. */
class SoloShot(val file: File, val image: Bitmap, val tilt: Tilt?, val template: String? = null, val flip: Boolean = false, val format: Format = Format.CLASSIC, val picked: Boolean = false) {
    /** Adresse in der Galerie, sobald es dort liegt. */
    var saved: Uri? = null
}

/** Verbindet Kamera, Bewegungssensor und Ausschnitt-Suche. Alle öffentlichen Funktionen auf dem Haupt-Thread aufrufen. */
class CameraEngine(private val context: Context, private val scope: CoroutineScope, private val journal: Journal = Journal(context)) {
    val pose = PoseTracker(context)
    private val guide = Guide()
    private val worker = Executors.newSingleThreadExecutor()
    private val wantFrame = AtomicBoolean(false)

    @Volatile
    private var composer: Composer? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null
    private var previewView: PreviewView? = null
    @Volatile
    private var searchId = 0
    /** Beobachtbar, weil der Fernblick später dazukommt. */
    private var suggestions by mutableStateOf<List<Suggestion>>(emptyList())
    private var suggestionPose: FloatArray? = null
    private var suggestionZoom = 1f
    private var suggestionIndex = 0
    private var scouted: Found? = null
    /** Wie oft hintereinander nichts vom Gewünschten zu sehen war. */
    private var misses = 0
    private var scoutCount = 0
    /** Die laufende Suche hat jemand angetippt. */
    private var insisted = false
    private var widened = false

    /** Was der normale Blick gefunden hat, während das Ultraweit noch sucht. */
    private var near: Found? = null

    /** Diese Suche ist noch nicht fertig, die Linse aber schon auf dem Weg ins Ultraweit. */
    private var early = -1

    /** Ende der letzten Suche. Nur im Bilder-Faden benutzt. */
    private var searchedAt = 0L

    /** Ein ferner Vorschlag, bei dem sich am Ziel ein zweiter Blick lohnt. */
    private var distant = false
    @Volatile
    private var closer = false
    private var tour: Tour<Found>? = null

    @Volatile
    private var sentZoom = 0f
    private var shotId = 0
    private val guard = LightGuard()
    /** null = die Kamera hat noch keinen Wert von uns. */
    private var sentEv: Int? = null
    private var sentAt = 0L
    private var measuredAt = 0L

    @Volatile
    private var light: LightLevel? = null
    private var usedLight: LightLevel? = null

    /** Regelt die Kamera die Helligkeit gerade noch nach? */
    @Volatile
    private var adjusting = false

    var view by mutableStateOf(GuideView(Phase.IDLE, Hint.HOLD_STILL, 1f))
        private set
    var motif by mutableStateOf<Motif?>(null)
        private set
    /** Genauer Name des Motivs, falls bekannt. */
    var motifName by mutableStateOf<String?>(null)
        private set
    /** Funde des laufenden Rundumblicks; null = keiner läuft. */
    var tourView by mutableStateOf<TourView?>(null)
        private set
    var zoomRange by mutableStateOf(1f..10f)
        private set
    var auto by mutableStateOf(true)
        private set
    var flash by mutableStateOf(false)
        private set
    /** Der Bildschirm leuchtet gerade weiß und hell: der Blitz der Selfie-Kamera. */
    var glow by mutableStateOf(false)
        private set
    var capturing by mutableStateOf(false)
        private set
    /** Standbild vom Moment des Auslösens, bis das Foto fertig ist. */
    var frozen by mutableStateOf<ImageBitmap?>(null)
        private set
    var lastPhoto by mutableStateOf<Uri?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var format by mutableStateOf(Format.CLASSIC)
        private set
    var front by mutableStateOf(false)
        private set
    var pro by mutableStateOf(Pro())
        private set
    var limits by mutableStateOf(ProLimits())
        private set

    /** Horizont und Linien, die ins Bild führen, bezogen auf den Rahmen. */
    var lines by mutableStateOf<List<Line>>(emptyList())
        private set
    /** Wo das Motiv im Rahmen sitzt. */
    var heart by mutableStateOf<Pair<Float, Float>?>(null)
        private set

    /** Wohin gerade getippt wurde; null = nirgends oder schon eine Weile her. Solange sucht die App nicht von selbst, sonst nähme sie die Schärfe gleich wieder weg. */
    var spot by mutableStateOf<Tapped?>(null)
        private set
    private var spotAt = 0L
    /** Lage des Handys beim Antippen. */
    private var spotPose: FloatArray? = null

    /** Fotos, bei denen beim Abdrücken noch auf den Rahmen gezielt wurde, und wo er liegt. */
    private val sights = LinkedHashMap<Uri, Proposal>()

    /** Kleiner Rat zum aktuellen Vorschlag. */
    var tip by mutableStateOf<Tip?>(null)
        private set

    /** Letzte Werte der Automatik: Ausgangspunkt, wenn man nur einen davon selbst einstellt. */
    @Volatile
    private var autoIso = 100
    @Volatile
    private var autoTime = 10_000_000L
    /** ISO und Zeit, mit denen aufgenommen wird. */
    private val exposed get() = balanced(pro.iso, pro.time, autoIso, autoTime, limits.iso, limits.time)
    /** Zoom, mit dem die Kamera gerade wirklich aufnimmt. */
    @Volatile
    private var realZoom = 0f
    /** Ab welchem Zoom welche Linse übernimmt. */
    private var steps = STEPS
    /** Darf die Suche von selbst zum Ultraweit wechseln? Ohne schaut sie nur bei „Weite“ hindurch. */
    var ultra = false

    /** Vorbild, das über der Kamera liegt; null = normal suchen. */
    var template by mutableStateOf<Template?>(null)
        private set
    /** Vorbild seitenverkehrt benutzen? */
    var flipped by mutableStateOf(false)
        private set
    /** Wie gut die Haltung gerade zum Vorbild passt; null = niemand zu sehen. */
    var match by mutableStateOf<Coach?>(null)
        private set
    private var cued = 0L
    /** Läuft „Allein“? Dann steht hier die aktuelle Ansage. */
    var solo by mutableStateOf<SoloView?>(null)
        private set
    /** Fertige Bilder einer Sitzung, das beste zuerst; bis zur Auswahl liegen sie nur im Zwischenspeicher. */
    var picks by mutableStateOf<List<SoloShot>?>(null)
        private set

    /** Womit verglichen wird: aus der Nähe Gesicht und Hände, sonst der ganze Körper. */
    private class Target(val body: Body?, val face: Portrait?, val away: Boolean, val mirror: Boolean, val both: Boolean)

    private fun Template.target(flip: Boolean) = if (!known) null else Target(
        body?.let { if (flip) it.mirrored() else it }, portrait?.let { if (flip) it.mirrored() else it }, away, mirror, both,
    )

    @Volatile
    private var target: Target? = null
    private var trackedAt = 0L
    private var finder: BodyFinder? = null
    private var faceFinder: PortraitFinder? = null
    private var reader: FaceReader? = null
    private val looking = Mutex()
    private var closed = false
    private var session: Director? = null
    private var voice: Voice? = null
    private val soloShots = mutableListOf<Take>()
    private var burst: Job? = null

    /** Der Nachtmodus des Handys, falls es ihn anderen Apps gibt. */
    @Volatile private var extensions: ExtensionsManager? = null

    /** Ob es den Nachtmodus gibt und wie weit er heranzoomt, für die Selfie-Kamera (true) und hinten. */
    private val nights = mutableMapOf<Boolean, Boolean>()
    private val nightReach = mutableMapOf<Boolean, ClosedFloatingPointRange<Float>>()
    private var hasNight by mutableStateOf(false)
    private var wantsNight by mutableStateOf(false)
    private var owner: LifecycleOwner? = null

    /** Soll bei wenig Licht der Nachtmodus ran? null = diese Kamera hat keinen. */
    val night: Boolean? get() = if (hasNight) wantsNight else null

    /** Der Nachtmodus sammelt gerade Licht, das Handy muss still bleiben. */
    var gathering by mutableStateOf(false)
        private set

    fun changeNight(on: Boolean) {
        wantsNight = on
        // Der Tipp hat seinen Zweck erfüllt, ruhig halten bleibt wichtig
        if (on && tip == Tip.NIGHT) tip = Tip.HOLD
    }

    /** Das Nachtfoto sammelt sekundenlang Licht: Wer sich bewegt, würde verwischen. Beim Selfie hält man selbst still. */
    private val still get() = !moving() && (front || motif != Motif.PERSON)

    private var sorting: Job? = null

    /** Der Selbstauslöser läuft: Bis zum Foto bleibt alles, wie es ist, nichts wird neu gesucht. Nur bei Porträt-Vorbildern folgt der Zoom noch bis kurz davor. */
    var holding = false
        private set

    /** [seconds]: So lange zählt er. */
    fun hold(on: Boolean, seconds: Int = 0) {
        holding = on
        settleAt = SystemClock.uptimeMillis() + seconds * 1000L - SETTLE_MS
        if (!on) return
        // Auch was gerade läuft, darf nichts mehr verstellen: Sonst zoomt ein spätes Ergebnis noch während des Zählens
        searchId++
        wantFrame.set(false)
        early = -1
        val s = spot
        val searching = guide.phase == Phase.SEARCHING || guide.phase == Phase.STEADY
        if (s == null) {
            if (searching) restart()
            return
        }
        // Was angetippt ist, muss bis zum Foto scharf bleiben, auch bei zehn Sekunden. Danach lässt es [frame] los
        val (x, y) = if (searching) stopSearch(s.x, s.y) else s.x to s.y
        startFocus(x, y, ON_SPOT, null)
        if (searching) keepSpot(x, y, s.ev)
    }

    /** Nur solange die Kamera zu sehen ist, wird die Haltung verfolgt. */
    @Volatile
    var watching = false
        set(on) {
            field = on
            if (!on) match = null else follow.rest(SystemClock.uptimeMillis())
        }

    /** Einblenden statt kopieren: Die Modelle sind zusammen über 200 MB groß (dafür unkomprimiert in der APK). */
    val files = ModelFiles { name ->
        context.assets.openFd(name).use { fd -> FileInputStream(fd.fileDescriptor).channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length) }
    }

    /** Wie die Vorschläge als Foto aussähen, je Rahmen. */
    private var pictures by mutableStateOf<Map<Frame, ImageBitmap>>(emptyMap())

    /** Alle Vorschläge aus dieser Suche als kleine Bilder zum Antippen; leer, wenn es nur einen gibt. */
    val choices get() = if (suggestions.size > 1) suggestions.map { Choice(it.name ?: motifText(it.motif), pictures[it.frame]) } else emptyList()
    val chosen get() = suggestionIndex

    /** Statt des Vorschlags selbst gerade zu sehen: der engere oder der weitere. */
    private var variant by mutableStateOf<Suggestion?>(null)

    /** Was aus dieser Suche schon zu sehen war; daraus lernt [Likes], sobald eins davon fotografiert ist. */
    private val viewed = mutableListOf<Suggestion>()

    /** Der Rahmen ist nicht mehr der vorgeschlagene: von Hand geändert oder am Ziel nachgebessert. */
    private var touched by mutableStateOf(false)

    /** Wohin es von hier aus näher heran und weiter weg geht. */
    val tighter get() = shown?.let { s -> if (variant == null || variant === s) s.closer else s.takeIf { variant === it.wider } }
    val looser get() = shown?.let { s -> if (variant == null || variant === s) s.wider else s.takeIf { variant === it.closer } }

    private val shown get() = suggestions.getOrNull(suggestionIndex)?.takeIf { !touched && template == null }

    init {
        if (!Starts.careful) scope.launch(Dispatchers.Default) {
            try {
                Likes.apply(context)
                composer = Brain.load(files)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) { // auch fehlende Systembibliothek: Kamera soll trotzdem laufen
                log("KI-Modelle", e)
                withContext(Dispatchers.Main) { message = "Die KI konnte nicht geladen werden. Du kannst den Rahmen selbst ziehen." }
            }
        }
    }

    /** Die KI. Ging sie vorhin nicht, etwa weil der Arbeitsspeicher voll war, bekommt sie der Sucher hiermit auch. */
    suspend fun brain(): Composer = composer ?: Brain.load(files).also { composer = it }

    /** Die KI, sobald sie geladen ist: Wer gleich nach dem Start abdrückt, soll trotzdem Vorschläge bekommen. null = sie fehlt. */
    private suspend fun ai(): Composer? = composer ?: if (Starts.careful) null else try {
        brain()
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        null
    } catch (e: Throwable) {
        null
    }

    private var leaving: Job? = null

    /**
     * Der Sucher ist zu: Nach einer Weile ruht auch die Kamera, sonst läuft sie im Editor mit, macht warm und braucht Akku.
     * Wer gleich zurückkommt, soll nicht auf sie warten.
     */
    fun leave() {
        showing = false
        leaving?.cancel()
        leaving = scope.launch(Dispatchers.Main) {
            delay(REST_MS)
            while (capturing || session != null) delay(500)
            wantFrame.set(false)
            camera = null
            capture = null
            runCatching { ProcessCameraProvider.awaitInstance(context).unbindAll() }.onFailure { log("Kamera ausruhen", it) }
        }
    }

    /** Nach einer Pause hat CameraX Zoom und Helligkeit zurückgestellt, und der Lagesensor zählt von vorn: Alte Ziele zeigen dann woandershin. */
    fun wake() {
        guide.forget()
        if (!capturing && session == null) restart()
        sentZoom = 0f
        sentEv = null
        sendExposure(pro.ev ?: guard.ev)
        catchUp()
    }

    /** Der Sucher ist offen. */
    private var showing = false
    private var binding = false
    private var restarting: Job? = null

    /** Kamera neu starten, wenn sie hängt oder gar nicht erst anging: Sonst wartet jedes weitere Foto hinter dem hängenden. */
    private fun again() {
        val o = owner ?: return
        val pv = previewView ?: return
        if (!showing || binding || restarting?.isActive == true) return
        restarting = scope.launch(Dispatchers.Main) { bind(o, pv) }
    }

    suspend fun bind(owner: LifecycleOwner, pv: PreviewView) {
        leaving?.cancel()
        showing = true
        previewView = pv
        this.owner = owner
        binding = true
        try {
            connect(owner, pv, ProcessCameraProvider.awaitInstance(context))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // Der Kameradienst antwortet nicht. Fotos ansehen und bearbeiten geht trotzdem
            log("Kameradienst", e)
            eye = Eye.DEAD
            message = NO_CAMERA
        } finally {
            binding = false
        }
    }

    /** Die Kamera läuft nur mit Vorschau und Foto. Dann gibt es keine Bilder für die Suche. */
    private var simple = false

    /** Wie es der Kamera zuletzt ging, für den Selbsttest. */
    var eye = Eye.NEW
        private set

    enum class Eye { NEW, GOOD, SIMPLE, BUSY, DEAD }

    private fun connect(owner: LifecycleOwner, pv: PreviewView, provider: ProcessCameraProvider) {
        val fourThree = AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)
        fun selector(strategy: ResolutionStrategy) =
            ResolutionSelector.Builder().setAspectRatioStrategy(fourThree).setResolutionStrategy(strategy).build()

        val side = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val formats = runCatching { ImageCapture.getImageCaptureCapabilities(provider.getCameraInfo(side)).supportedOutputFormats }.getOrDefault(emptySet())
        val rawPossible = ImageCapture.OUTPUT_FORMAT_RAW_JPEG in formats
        if (pro.raw && !rawPossible) pro = pro.copy(raw = false)
        val best = when {
            pro.raw -> ImageCapture.OUTPUT_FORMAT_RAW_JPEG
            ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR in formats -> ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR
            else -> ImageCapture.OUTPUT_FORMAT_JPEG
        }

        // Erst mit dem besten Format versuchen; manche Geräte schaffen das nicht zusammen mit der Analyse.
        // Geht auch das nicht, bleibt wenigstens das Fotografieren.
        for ((output, plain) in listOf(best to false, ImageCapture.OUTPUT_FORMAT_JPEG to false, ImageCapture.OUTPUT_FORMAT_JPEG to true).distinct()) {
            val preview = Preview.Builder()
                .setResolutionSelector(selector(ResolutionStrategy(android.util.Size(1440, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)))
                .also(::watchLight).build()
                .also { it.surfaceProvider = pv.surfaceProvider }
            val cap = ImageCapture.Builder()
                // Sofort auslösen: Scharfgestellt ist schon, und auf langes Nachmessen wartet niemand gern
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setResolutionSelector(if (plain) ResolutionSelector.Builder().setAspectRatioStrategy(fourThree).build() else selector(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY))
                .setJpegQuality(97)
                .setFlashMode(if (flash && !front) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
                .setOutputFormat(output)
                .build()
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    selector(ResolutionStrategy(android.util.Size(1440, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)),
                )
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setOutputImageRotationEnabled(true)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(worker, ::analyze)
            try {
                provider.unbindAll()
                val cam = if (plain) provider.bindToLifecycle(owner, side, preview, cap) else provider.bindToLifecycle(owner, side, preview, cap, analysis)
                simple = plain
                if (plain) message = "Die Suche geht hier gerade nicht, fotografieren schon."
                camera = cam
                capture = cap
                if (output != ImageCapture.OUTPUT_FORMAT_RAW_JPEG && pro.raw) {
                    pro = pro.copy(raw = false)
                    message = "RAW klappt mit dieser Kamera nicht. Ich nehme normale Fotos auf."
                }
                guide.lens = lensOf(cam)
                steps = stepsOf(cam)
                limits = limitsOf(cam, rawPossible)
                zoomRange = 1f..1f
                cam.cameraInfo.cameraState.observe(owner) { s ->
                    val code = s?.error?.code
                    // Beim Schließen verschwindet der Fehler, behoben ist er erst, wenn sie wirklich läuft
                    if (camera === cam) when {
                        code == CameraState.ERROR_CAMERA_IN_USE || code == CameraState.ERROR_MAX_CAMERAS_IN_USE -> eye = Eye.BUSY
                        code != null -> eye = Eye.DEAD
                        s?.type == CameraState.Type.OPEN -> eye = if (plain) Eye.SIMPLE else Eye.GOOD
                    }
                }
                cam.cameraInfo.zoomState.observe(owner) { z ->
                    if (camera === cam && z != null && z.maxZoomRatio > z.minZoomRatio) zoomRange = z.minZoomRatio..z.maxZoomRatio
                }
                sentZoom = 0f
                if (guide.baseZoom == 1f && guide.phase == Phase.IDLE) guide.reset(SystemClock.uptimeMillis(), home)
                sentEv = null
                applyManual()
                sendExposure(pro.ev ?: guard.ev)
                findNight(provider, side)
                return
            } catch (e: Exception) {
                log("Kamera starten (Format $output${if (plain) ", einfach" else ""})", e)
            }
        }
        camera = null
        capture = null
        eye = Eye.DEAD
        message = NO_CAMERA
    }

    /** Fragt Android im Hintergrund, je Kamera einmal: Das kann dauern und darf den Start nicht aufhalten. */
    private fun findNight(provider: ProcessCameraProvider, side: CameraSelector) {
        val selfie = front
        hasNight = nights[selfie] == true
        if (selfie in nights || Starts.careful) return
        scope.launch {
            val found = try {
                withContext(Dispatchers.Default) {
                    (extensions ?: ExtensionsManager.getInstance(context, provider).also { extensions = it }).isExtensionAvailable(side, ExtensionMode.NIGHT)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("Nachtmodus suchen", e)
                return@launch
            }
            nights[selfie] = found
            if (front == selfie) hasNight = found
        }
    }

    /**
     * Ein Foto mit dem Nachtmodus des Handys. Der lässt keine Bildersuche nebenher zu, darum wird die Kamera nur zum Auslösen umgeschaltet
     * und danach wieder zurück. null = hat nicht geklappt, die Kamera läuft dann wieder wie vorher.
     */
    private suspend fun nightShot(turned: Int, meta: ImageCapture.Metadata, zoom: Float, spot: Pair<Float, Float>?, tapped: Tapped?): Take? {
        val owner = owner ?: return null
        val manager = extensions ?: return null
        val side = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val shape = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)).build()
        val file = File(File(context.cacheDir, "serie"), "${shotId}_nacht.jpg")
        return try {
            withTimeoutOrNull(NIGHT_MS) {
                withContext(Dispatchers.IO) {
                    file.parentFile?.deleteRecursively()
                    file.parentFile?.mkdirs()
                }
                val provider = ProcessCameraProvider.awaitInstance(context)
                val preview = Preview.Builder().setResolutionSelector(shape).build().also { it.surfaceProvider = previewView?.surfaceProvider }
                // Anders als sonst wartet die Kamera hier auf Schärfe und Helligkeit, sie ist ja gerade erst gestartet
                val cap = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).setResolutionSelector(shape).setJpegQuality(97).setTargetRotation(turned).build()
                camera = null
                capture = null
                provider.unbindAll()
                val cam = provider.bindToLifecycle(owner, side, ExtensionSessionConfig(ExtensionMode.NIGHT, manager, listOf(preview, cap)))
                // Kommt der Nachtmodus nicht so weit heran, wäre es ein anderes Foto
                val reach = cam.cameraInfo.zoomState.value?.let { it.minZoomRatio..it.maxZoomRatio } ?: return@withTimeoutOrNull null
                nightReach[front] = reach
                if (!reaches(reach, zoom)) return@withTimeoutOrNull null
                cam.cameraControl.setZoomRatio(zoom.coerceIn(reach))
                spot?.let { sharpen(cam, it, tapped != null) }
                // Nicht jeder Nachtmodus lässt sich heller oder dunkler stellen; dann gilt eben seine eigene Helligkeit
                tapped?.ev?.takeIf { it != 0f }?.let { ev -> runCatching { evIndex(cam, ev)?.let { cam.cameraControl.setExposureCompensationIndex(it) } } }
                delay(NIGHT_SETTLE_MS)
                take(cap, file, meta)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Nachtfoto", e)
            null
        } finally {
            withContext(NonCancellable) {
                val away = leaving?.isActive == true
                // Der Sucher kann inzwischen neu aufgebaut sein
                previewView?.let { bind(owner, it) }
                // Wer den Sucher inzwischen verlassen hat, dem soll die Kamera nicht weiterlaufen
                if (away) leave()
            }
        }
    }

    private fun reaches(reach: ClosedFloatingPointRange<Float>, zoom: Float) = zoom <= reach.endInclusive * 1.02f && zoom >= reach.start * 0.98f

    /** Scharf auf eine Stelle (Anteile des Bilds), auch wenn die Vorschau nach dem Umschalten noch nicht steht. [tapped]: dort auch richtig hell. */
    private fun sharpen(cam: Camera, spot: Pair<Float, Float>, tapped: Boolean) {
        val display = previewView?.display ?: return
        val point = DisplayOrientedMeteringPointFactory(display, cam.cameraInfo, 1f, 1f).createPoint(spot.first, spot.second)
        cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point, if (tapped) ON_SPOT else FocusMeteringAction.FLAG_AF).disableAutoCancel().build())
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun limitsOf(cam: Camera, raw: Boolean): ProLimits = runCatching {
        val info = Camera2CameraInfo.from(cam.cameraInfo)
        val manual = info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true
        if (!manual) return ProLimits(raw = raw)
        val iso = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val time = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        ProLimits(
            iso?.let { it.lower.toFloat()..it.upper.toFloat() },
            // Länger als eine halbe Sekunde verwackelt aus der Hand immer
            time?.let { it.lower.toFloat()..minOf(it.upper, 500_000_000L).toFloat() },
            raw,
        )
    }.getOrDefault(ProLimits(raw = raw))

    /** Neue Werte aus dem Profi-Feld. Liefert true, wenn die Kamera dafür neu starten muss. */
    fun changePro(p: Pro): Boolean {
        val restart = p.raw != pro.raw
        // Ein Neustart mitten in der Aufnahme würde das Foto verlieren
        if (restart && capturing) return false
        pro = p
        // Die Schärfe bleibt an der angetippten Stelle, aber die Sonne gibt es nur, solange die App über die Helligkeit wacht
        spot = spot?.copy(ev = if (p.manual || p.ev != null) null else 0f)
        applyManual()
        exposure(0f)
        return restart
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun applyManual() {
        val control = Camera2CameraControl.from(camera?.cameraControl ?: return)
        val options = CaptureRequestOptions.Builder().apply {
            if (pro.manual) {
                setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                val (iso, time) = exposed
                setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
                setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, time)
            }
        }.build()
        control.setCaptureRequestOptions(options)
    }

    fun changeFormat(f: Format) {
        format = f
        guide.forget()
        // Ein neues Format braucht einen neuen Vorschlag, ein selbst gezogener Rahmen bleibt
        val busy = guide.phase == Phase.SEARCHING || guide.phase == Phase.STEADY || near != null || scouted != null
        if (suggestions.isNotEmpty() || busy) restart()
    }

    /** Zwischen Haupt- und Selfie-Kamera wechseln. Liefert true, wenn danach [bind] nötig ist. */
    fun flipCamera(): Boolean {
        if (capturing || session != null) return false
        front = !front
        flash = false
        pro = Pro()
        zoomTo(home)
        fitZoom()
        // Bis die neue Kamera läuft, sucht und fotografiert die alte nicht mehr
        wantFrame.set(false)
        camera = null
        capture = null
        return true
    }

    /** Lage der Kamera. Die Selfie-Kamera blickt aus dem Bildschirm heraus, und ihre Vorschau ist gespiegelt. */
    private fun poseAt(nanos: Long): FloatArray? = pose.at(nanos)?.also { r -> if (front) for (i in intArrayOf(2, 5, 8)) r[i] = -r[i] }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun watchLight(b: Preview.Builder) {
        Camera2Interop.Extender(b).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                if (!pro.manual) {
                    result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { autoIso = it }
                    result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { autoTime = it }
                }
                result.get(CaptureResult.CONTROL_ZOOM_RATIO)?.let { realZoom = it }
                val state = result.get(CaptureResult.CONTROL_AE_STATE)
                adjusting = state == CaptureResult.CONTROL_AE_STATE_SEARCHING || state == CaptureResult.CONTROL_AE_STATE_PRECAPTURE
            }
        })
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun lensOf(cam: Camera): Lens = runCatching {
        val info = Camera2CameraInfo.from(cam.cameraInfo)
        val size = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)!!
        val focal = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)!!.first()
        // Foto im Format 4:3 aus dem Sensor geschnitten
        val long = minOf(maxOf(size.width, size.height), minOf(size.width, size.height) * 4 / 3)
        Lens(long * 3 / 4 / 2 / focal, long / 2 / focal)
    }.getOrNull()?.takeIf { it.tanX in 0.4f..0.75f } ?: Lens.DEFAULT

    /** Brennweite durch Sensorgröße jeder Linse, verglichen mit der Hauptkamera: So viel Zoom hat sie von sich aus. */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun stepsOf(cam: Camera): List<Float> = runCatching {
        fun reach(i: CameraInfo) = Camera2CameraInfo.from(i).let { c ->
            c.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)!!.first() / c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)!!.let { maxOf(it.width, it.height) }
        }
        val main = reach(cam.cameraInfo)
        cam.cameraInfo.physicalCameraInfos.map { reach(it) / main }.filter { it > 1.5f }
    }.getOrDefault(emptyList()).let { (it + STEPS).sorted() }

    /** Einmal pro Bildschirmbild. */
    fun frame() {
        val now = SystemClock.uptimeMillis()
        val r = poseAt(SystemClock.elapsedRealtimeNanos() - PREVIEW_DELAY_NANOS) ?: UPRIGHT
        // Während das Foto entsteht, darf sich nichts mehr bewegen – vor allem nicht der Zoom
        if (capturing) return
        guardLight(now)
        if (!holding && composer != null && !simple && camera != null && session == null && (spot == null || insisted || tour != null) && guide.wantsSearch(now)) search(now)
        // Nicht aus dem letzten Bild: Ein Knopf kann dazwischen alles auf Anfang gestellt haben, das ist kein verlorenes Ziel
        val before = guide.phase
        view = guide.update(r, now)
        // Gezoomt oder weggeschwenkt: Dort liegt jetzt etwas anderes. Zählt der Timer, läuft wenigstens die Zeit nicht ab
        if (spot != null && (view.zoom != sentZoom || !holding && now - spotAt > SPOT_MS || spotPose?.let { turnBetween(it, r) > SPOT_DEGREES } == true)) letGo()
        if (distant && spot == null && !holding && !wantFrame.get() && guide.settled(now)) {
            distant = false
            if (wish != Wish.WIDE) {
                closer = true
                wantFrame.set(true)
            }
        }
        // Nach der Zoomfahrt schaut eine andere Linse: auf das Motiv (nicht auf ein Blatt davor) neu scharfstellen
        if (view.phase == Phase.READY && before != Phase.READY && spot == null) heart.let { h -> focus(h?.first ?: 0.5f, h?.second ?: 0.5f) }
        if (view.phase == Phase.IDLE && before == Phase.GUIDING) {
            if (widened) guide.reset(now, home)
            clearTarget()
        }
        follow.next(guide.zoom, now)?.let { z ->
            guide.reset(now, z)
            view = view.copy(zoom = guide.zoom)
        }
        if (view.zoom != sentZoom) {
            camera?.cameraControl?.setZoomRatio(view.zoom.coerceIn(zoomRange))
            sentZoom = view.zoom
            sentAt = now
        } else if (now - sentAt > CHECK_MS) checkSettings(now)
    }

    /** Hat die Kamera Zoom und Helligkeit wirklich? Kommt ein Auftrag zu früh nach dem Start, wirft sie ihn weg. */
    private fun checkSettings(now: Long) {
        sentAt = now
        val info = camera?.cameraInfo ?: return
        val real = info.zoomState.value?.zoomRatio ?: return
        val wanted = view.zoom.coerceIn(zoomRange)
        if (abs(real / wanted - 1) > 0.02f) camera?.cameraControl?.setZoomRatio(wanted)
        val ev = sentEv ?: return
        if (info.exposureState.isExposureCompensationSupported && info.exposureState.exposureCompensationIndex != ev) camera?.cameraControl?.setExposureCompensationIndex(ev)
    }

    private fun search(now: Long) {
        searchId++
        motif = null
        closer = false
        guide.searchStarted(now)
        wantFrame.set(true)
    }

    private fun analyze(proxy: ImageProxy) {
        val now = SystemClock.uptimeMillis()
        // Während einer Suche wartet schon das nächste Bild. Es ist so alt wie die Suche lang war und zeigt vielleicht noch eine andere Linse
        if (now - searchedAt < STALE_MS) {
            proxy.close()
            return
        }
        if (now - measuredAt > 90) {
            measuredAt = now
            light = proxy.lightLevel()
        }
        if (!wantFrame.compareAndSet(true, false)) {
            val want = target
            if ((want != null || session is Motion) && watching && now - trackedAt > TRACK_MS) {
                trackedAt = now
                if (want != null) track(proxy, want) else watch(proxy)
            } else proxy.close()
            return
        }
        val id = searchId
        val started = SystemClock.uptimeMillis()
        val zoom = sentZoom
        val r = poseAt(SystemClock.elapsedRealtimeNanos() - PREVIEW_DELAY_NANOS) ?: UPRIGHT
        val mirrored = front
        val img = proxy.use { it.toRgb(mirrored) }
        if (closer) {
            closer = false
            lookCloser(img, id, r, zoom)
            searchedAt = SystemClock.uptimeMillis()
            return
        }
        val result = try {
            // Vom Weitwinkel aus ist es weiter bis dorthin, wo das Teleobjektiv noch scharf ist
            composer?.search(img, (minOf(6f, zoomRange.endInclusive) / zoom).coerceIn(1.5f, 8f), format = format, wish = wish, zoom = zoom) { scope.launch(Dispatchers.Main) { goEarly(id, zoom) } }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Suche", e)
            null
        }
        val found = result?.list.orEmpty()
        searchedAt = SystemClock.uptimeMillis()
        journal.add(Journal.SEARCH, "${SystemClock.uptimeMillis() - started} ms, ${found.size} Vorschläge" + found.firstOrNull()?.let { ", ${it.name ?: it.motif}, Zoom %.1f".format(Locale.GERMANY, it.frame.zoom) + (if (it.weak) ", schwach" else "") + if (zoom < 0.95f) ", Ultraweit" else "" }.orEmpty())
        val shape = format
        val picture = { f: Frame -> picture(img, shape.crop(f)) }
        val all = Found(found, r, zoom, search = result?.takeIf { !mirrored && zoom > 0.95f }, granted = result?.granted != false, picture = picture, pictures = found.associate { it.frame to picture(it.frame) })
        scope.launch(Dispatchers.Main) {
            if (id == early) {
                early = -1
                arrived(all)
                return@launch
            }
            // Kurz „suchen“ zeigen, damit das Auge mitkommt; beim zweiten Blick steht es schon da
            if (!widened) delay((MIN_SEARCH_MS - (SystemClock.uptimeMillis() - started)).coerceAtLeast(0))
            if (id != searchId || guide.phase != Phase.SEARCHING) return@launch
            if (found.isEmpty()) {
                val at = SystemClock.uptimeMillis()
                if (!keepNear()) if (widened) backToNormal(at) else guide.reset(at)
                return@launch
            }
            present(all)
        }
    }

    private fun picture(img: RgbImage, f: Frame): ImageBitmap {
        val high = f.height * img.height / (f.width * img.width)
        val w = minOf(PICTURE_WIDTH, (PICTURE_WIDTH * 4 / 3 / high).roundToInt())
        return img.resample(f, w, (w * high).roundToInt()).bitmap().asImageBitmap()
    }

    /** Vergleicht die Person im Bild mit dem Vorbild. */
    private fun track(proxy: ImageProxy, want: Target) {
        val mirrored = front
        val alone = session != null
        val taken = SystemClock.uptimeMillis()
        val zoom = sentZoom
        var seen: Portrait? = null
        val c = try {
            if (want.face != null) {
                val me = proxy.use { it.toRgb(mirrored, 2) }.let { (faceFinder ?: PortraitFinder(files).also { finder -> faceFinder = finder }).track(it) }
                seen = me
                me?.let { coach(want.face, it, mirrored || want.mirror, held = !alone && !(mirrored && want.both), glass = want.mirror, zooms = fitting && follow.helps(zoom, zoomRange.endInclusive)) }
            } else {
                val me = proxy.use { it.toRgb(mirrored, 3) }.let { (finder ?: BodyFinder(files).also { finder -> this.finder = finder }).track(it) }
                me?.let { coach(want.body!!, it, want.away, mirrored || want.mirror, alone) }
            }
        } catch (e: Throwable) {
            log("Haltung", e)
            target = null
            scope.launch(Dispatchers.Main) {
                match = null
                fitting = false
                stopSolo()
                message = "Die Haltung lässt sich hier nicht erkennen. Das Vorbild kannst du trotzdem benutzen."
            }
            return
        }
        scope.launch(Dispatchers.Main) {
            if (target !== want) return@launch
            val now = SystemClock.uptimeMillis()
            // Solange die App selbst heranzoomt, ist „Handy näher ran“ der falsche Rat
            if (want.face != null && fitting && fit(want.face, seen, zoom, taken, c?.ready == true)) return@launch
            // Eine Ansage bleibt kurz stehen, sonst flackert sie an der Grenze zwischen zweien
            if (c?.cue == match?.cue || c == null || match == null || c.ready || now - cued > CUE_MS) {
                if (c?.cue != match?.cue) cued = now
                match = c
            }
            val s = session ?: return@launch
            s.update(now, c, voice?.speaking == true)?.let(::perform)
        }
    }

    /** Zoomt die App bei einem Porträt-Vorbild selbst so weit heran, dass das Gesicht so groß ist wie dort? Wer selbst zoomt, schaltet es ab. */
    var fitting by mutableStateOf(true)
        private set
    private val follow = FaceZoom()
    /** Seit wann die Kamera einen anderen Zoom meldet als bestellt; 0 = tut sie nicht. */
    private var oddSince = 0L
    /** Kurz vor dem Ende des Timers steht der Zoom. Vorher darf er noch folgen, denn oft lehnt das Handy, und man setzt sich erst hin. */
    private var settleAt = 0L

    fun fitZoom() {
        fitting = true
        follow.begin(SystemClock.uptimeMillis())
    }

    /** Wahr = Was auf diesem Bild zu messen war, gilt nicht: Der Zoom fährt oder ist gerade erst angekommen. */
    private fun fit(want: Portrait, me: Portrait?, zoom: Float, taken: Long, ready: Boolean): Boolean {
        if (zoom != sentZoom) return true
        // Direkt nach dem Start zeigt die Kamera manchmal noch einen anderen Zoom. Meldet sie auf Dauer etwas anderes, zählt der Auftrag
        val odd = realZoom > 0 && abs(realZoom / zoom.coerceIn(zoomRange) - 1) > 0.03f
        if (!odd) oddSince = 0 else if (oddSince == 0L) oddSince = taken
        if (odd && taken - oddSince < ODD_MS && follow.aim == null) return true
        // Beim Auslösen, an einer angetippten Stelle, beim Zählen und wenn schon alles passt, bewegt sich nichts
        val free = !capturing && spot == null && burst?.isActive != true && solo?.count == null && !ready && !(holding && taken > settleAt)
        return when (follow.see(want, me, zoom, taken, home, zoomRange.endInclusive, free)) {
            FaceZoom.Step.STILL -> false
            // Erst eine Messung: nichts Neues anzeigen, die Sitzung „Allein“ aber weiter füttern
            FaceZoom.Step.SOON -> session == null
            FaceZoom.Step.MOVING -> {
                if (follow.aim != null) match = match?.copy(cue = "Moment, ich zoome", ready = false)
                true
            }
        }
    }

    /** Ohne Vorbild: nur schauen, ob jemand da ist. */
    private fun watch(proxy: ImageProxy) {
        val img = proxy.use { it.toRgb(front, 3) }
        val seen = try {
            (finder ?: BodyFinder(files).also { finder = it }).track(img) != null
        } catch (e: Throwable) {
            log("Shooting", e)
            scope.launch(Dispatchers.Main) {
                stopSolo()
                message = "Ich kann gerade niemanden erkennen. Versuch es noch mal."
            }
            return
        }
        scope.launch(Dispatchers.Main) {
            val s = session as? Motion ?: return@launch
            s.update(SystemClock.uptimeMillis(), null, voice?.speaking == true, seen)?.let(::perform)
        }
    }

    /** Vorbild über die Kamera legen; null = wieder normal. */
    fun useTemplate(t: Template?, flip: Boolean = false) {
        stopSolo()
        // Herangezoomt wurde nur für das Porträt
        val leaving = template?.near == true && t?.near != true
        if (t?.id != template?.id) fitZoom()
        template = t
        flipped = flip
        target = t?.target(flip)
        match = null
        searchId++
        guide.forget()
        val zoom = if (widened || leaving) home else guide.baseZoom
        clearTarget()
        guide.reset(SystemClock.uptimeMillis(), zoom)
    }

    /** „Allein“: Das Handy steht irgendwo, die App sagt laut an und löst selbst aus. Startet nur auf Knopfdruck. */
    fun startSolo() {
        val t = template ?: return
        if (session != null || capturing) return
        if (target == null) {
            message = "Auf diesem Vorbild erkenne ich keine Haltung. Nimm für „Allein“ ein anderes."
            return
        }
        moved = false
        begin { Session(t.tip, t.away, t.near) }
    }

    /** Die letzte Sitzung war „Shooting“; „Noch mal“ beginnt sie gleich wieder. */
    var moved = false
        private set

    /** „Shooting“: ohne Vorbild, dafür mit Ansagen zum Laufen, Umdrehen, Lachen. Startet nur auf Knopfdruck. */
    fun startMotion() {
        if (session != null || capturing) return
        if (tour != null) stopTour()
        useTemplate(null)
        moved = true
        begin { Motion() }
    }

    private var starting: Job? = null

    /** Nach einer Pause ruht die Kamera und wacht gerade erst auf: kurz warten statt absagen. */
    private fun begin(make: () -> Director) {
        if (capture != null) return start(make)
        if (starting?.isActive == true) return
        starting = scope.launch(Dispatchers.Main) {
            withTimeoutOrNull(WAKE_MS) { while (capture == null) delay(50) }
            if (capture == null) message = "Die Kamera startet noch. Versuch es gleich noch mal."
            else if (watching && session == null && !capturing) start(make)
        }
    }

    private fun start(make: () -> Director) {
        if (pro.raw) {
            message = "Allein geht nicht mit RAW. Schalte es unter Werkzeuge, Profi aus."
            return
        }
        val v = Voice(context)
        voice = v
        if (v.mute) message = "Dein Handy ist stumm. Mach den Ton an, dann hörst du meine Ansagen."
        soloShots.clear()
        // Beim Fotografieren ohne Helfer steht das Bild: keine Suche, kein Zoom, keine Schärfe auf einen festen Punkt
        searchId++
        wantFrame.set(false)
        guide.reset(SystemClock.uptimeMillis(), if (widened) home else guide.baseZoom)
        clearTarget()
        val s = make()
        session = s
        solo = SoloView("", 0, s.rounds)
        perform(s.begin(SystemClock.uptimeMillis()))
    }

    private fun perform(act: Act) {
        val s = session ?: return
        fun show(text: String, count: Int? = null) {
            solo = SoloView(text, s.round.coerceAtMost(s.rounds - 1), s.rounds, count, soloShots.size)
        }
        when (act) {
            is Act.Say -> {
                show(act.text)
                voice?.say(act.text)
            }
            is Act.Count -> {
                show("Halten", act.left)
                voice?.beep()
            }
            Act.Shoot -> burst = scope.launch(Dispatchers.Main) {
                voice?.beep(last = true)
                repeat(s.burst) {
                    if (session !== s) return@launch
                    soloTake(s.round)
                    if (session === s) show(if (s is Motion) "Mach weiter" else "Weiter halten")
                }
                if (session === s) perform(s.shot(SystemClock.uptimeMillis()))
            }
            Act.Done -> {
                voice?.say("Fertig. Komm gucken.")
                stopSolo()
            }
            Act.GiveUp -> {
                message = if (soloShots.isEmpty()) "Ich habe niemanden im Bild gesehen. Stell das Handy etwas weiter weg oder höher." else "Du warst nicht mehr im Bild, darum habe ich aufgehört."
                stopSolo()
            }
        }
    }

    private suspend fun soloTake(round: Int) {
        val cap = capture ?: return
        try {
            val folder = File(context.filesDir, SOLO_FOLDER).apply { mkdirs() }
            val turns = turnTo(cap, poseAt(SystemClock.elapsedRealtimeNanos()))
            val meta = ImageCapture.Metadata().apply { isReversedHorizontal = front }
            if (front && flash) {
                glow = true
                delay(GLOW_MS)
            }
            withTimeoutOrNull(SHOT_TIMEOUT_MS) { take(cap, File(folder, "${System.currentTimeMillis()}.jpg"), meta) }?.let {
                it.zoom = sentZoom
                it.front = front
                it.template = template?.id
                it.flip = flipped
                it.format = format
                it.round = round
                it.turns = turns
                soloShots += it
                withContext(Dispatchers.IO) { runCatching { it.note() } }
            }
        } catch (e: ImageCaptureException) {
            log("Allein", e)
        } finally {
            glow = false
        }
    }

    /** Sitzung beenden; was schon aufgenommen ist, kommt zur Auswahl. */
    fun stopSolo() {
        if (session == null) return
        session = null
        solo = null
        // Den letzten Satz noch ausreden lassen
        voice?.let { v -> scope.launch(Dispatchers.Main) { delay(3000); v.close() } }
        voice = null
        val running = burst
        burst = null
        if (soloShots.isEmpty() && running == null) return
        if (soloShots.isNotEmpty()) picks = emptyList()
        sorting = scope.launch(Dispatchers.Main) {
            // Das Bild, das gerade entsteht, gehört noch dazu
            running?.join()
            val all = soloShots.toList()
            soloShots.clear()
            if (all.isEmpty()) message = "Die Kamera hat kein Bild geliefert. Ist noch Platz auf dem Handy?" else sort(all)
        }
    }

    /** Bevor das Handy voll ist, höchstens einmal am Tag. Reicht es kaum noch für Fotos, bei jedem Start. */
    private fun warnOfSpace() {
        val free = context.filesDir.usableSpace
        if (free >= FEW_SPACE) return
        val prefs = context.getSharedPreferences("camera", Context.MODE_PRIVATE)
        val today = LocalDate.now().toEpochDay()
        if (free >= LITTLE_SPACE && prefs.getLong("spaceDay", 0) == today) return
        prefs.edit().putLong("spaceDay", today).apply()
        message = "Nur noch ${sizeText(free)} frei. Unter „Aufräumen“ schaffst du Platz."
    }

    /** Eine Sitzung, die Android mittendrin beendet hat, kommt beim nächsten Start doch noch zur Auswahl. */
    fun recover() {
        if (Starts.careful) message = CAREFUL else warnOfSpace()
        if (session != null || picks != null || sorting?.isActive == true) return
        sorting = scope.launch(Dispatchers.Main) {
            // Jetzt schon anlegen: Bei ganz vollem Speicher ginge es nicht mehr
            withContext(Dispatchers.IO) { File(context.filesDir, RESCUE_FOLDER).mkdirs() }
            // Vielleicht stürzt die App an genau diesen Bildern ab: Dann kommen sie ungesehen in die Galerie
            if (Starts.careful) withContext(Dispatchers.IO) { setAside(File(context.filesDir, SOLO_FOLDER).listFiles { f -> f.extension == "jpg" }.orEmpty().toList()) }
            catchUp()
            val all = withContext(Dispatchers.IO) { File(context.filesDir, SOLO_FOLDER).listFiles { f -> f.extension == "jpg" && f.length() > 0 }.orEmpty().sortedBy { it.name }.map(Take::read) }
            if (all.isNotEmpty() && session == null) sort(all)
        }
    }

    /** Lesbare Bilder samt Angaben für [rescue] zurücklegen, unlesbare wegwerfen. */
    private fun setAside(files: List<File>) {
        val folder = File(context.filesDir, RESCUE_FOLDER).apply { mkdirs() }
        for (f in files) {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { runCatching { BitmapFactory.decodeFile(f.path, it) } }
            val to = File(folder, f.name)
            if (size.outWidth > 0) { if (f.renameTo(to)) Take.noteOf(f).renameTo(Take.noteOf(to)) } else {
                f.delete()
                Take.noteOf(f).delete()
            }
        }
    }

    private var rescuing: Job? = null

    /** Aufnahmen, die bei vollem Speicher nicht mehr in die Galerie gepasst haben, kommen dorthin, sobald wieder Platz ist. */
    private fun catchUp() {
        if (rescuing?.isActive != true) rescuing = scope.launch(Dispatchers.Main) { rescue() }
    }

    private suspend fun rescue() {
        val all = withContext(Dispatchers.IO) { File(context.filesDir, RESCUE_FOLDER).listFiles { f -> f.extension == "jpg" && f.length() > 0 }.orEmpty().sortedBy { it.name }.map(Take::read) }
        if (all.isEmpty()) return
        // Fürs Geraderücken muss die Linse bekannt sein
        withTimeoutOrNull(SHOT_TIMEOUT_MS) { while (camera == null) delay(100) }
        var there = 0
        for ((i, t) in all.withIndex()) {
            val uri = try {
                // In einem Zug, sonst käme es nach einer Unterbrechung doppelt
                withContext(NonCancellable) {
                    PhotoStore.publish(context, t.file, "Blickwinkel_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.GERMANY).format(Date(t.file.lastModified())) + "_${i + 1}").also {
                        withContext(Dispatchers.IO) { t.file.delete(); Take.noteOf(t.file).delete() }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                log("Foto nachreichen", e)
                if (context.filesDir.usableSpace < LITTLE_SPACE) break else continue
            }
            there++
            if (!Starts.careful) try {
                PhotoStore.place(context, uri, t.pose?.let { Tilt.of(it, guide.lens, t.zoom, t.turns) }?.copy(room = t.room), t.format)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                log("Nachgereichtes Foto", e)
            }
        }
        if (there == 0) return
        // Das neueste, nicht das nachgereichte
        Library.last(context)?.let { lastPhoto = it }
        message = if (there == 1) "Ein Foto von vorhin liegt jetzt unter „Fotos“." else "$there Fotos von vorhin liegen jetzt unter „Fotos“."
    }

    /** Das schärfste Bild mit der besten Haltung nach vorn. */
    private suspend fun sort(all: List<Take>) {
        picks = emptyList()
        val found = try {
            compare(all)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Bilder vergleichen", e)
            emptyList()
        }
        picks = found.ifEmpty { null }
        if (found.isNotEmpty()) return
        // Nicht bei jedem Start wieder daran scheitern
        withContext(Dispatchers.IO) { setAside(all.map { it.file }) }
        message = "Die Bilder ließen sich nicht vergleichen."
        catchUp()
    }

    private suspend fun compare(all: List<Take>): List<SoloShot> = withContext(Dispatchers.Default) {
        val model = all.first().template?.let { Templates.find(context, it) }
        val want = model?.target(all.first().flip)
        val images = all.mapNotNull { t -> runCatching { t to PhotoStore.load(t.file, PICK_SIDE) }.getOrNull() }
        val match = try {
            if (want?.face != null) PortraitFinder(files, 4).use { f -> images.map { (t, b) -> f.find(PhotoStore.rgb(b))?.let { me -> coach(want.face, me, t.front || want.mirror, false).match } ?: 0f } }
            else BodyFinder(files, 4).use { f -> images.map { (t, b) -> f.find(PhotoStore.rgb(b))?.let { me -> if (want == null) 1f else coach(want.body!!, me, want.away, t.front || want.mirror, true).match } ?: 0f } }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Auswahl", e)
            images.map { 0f }
        }
        val (sharp, closed) = try {
            judge(images.size) { PhotoStore.half(images[it].first.file) }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Augen", e)
            images.map { 0f } to images.map { 0f }
        }
        val order = rank(match, sharp, closed)
        // In Bewegung zählt Abwechslung: das beste jeder Ansage liegt vorn und ist schon gewählt
        val moving = want == null && images.any { it.first.round > 0 }
        val picks = if (moving) order.distinctBy { images[it].first.round }.take(MOTION_PICKS) else order.take(1)
        (if (moving) varied(order, images.map { it.first.round }) else order).map { i ->
            images[i].let { (t, b) -> SoloShot(t.file, b, t.pose?.takeIf { model?.near != true }?.let { Tilt.of(it, guide.lens, t.zoom, t.turns) }, t.template, t.flip, t.format, i in picks) }
        }
    }

    /** Ausgewählte Bilder in die Galerie legen, den Rest wegwerfen. Liefert die Adressen in derselben Reihenfolge. */
    suspend fun keepPicks(chosen: List<SoloShot>): List<Uri> {
        val name = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.GERMANY).format(Date())
        val out = chosen.mapIndexed { i, s ->
            // Klappt es beim dritten nicht mehr, sind die ersten schon in der Galerie und kommen nicht doppelt dazu
            s.saved ?: PhotoStore.publish(context, s.file, "Blickwinkel_${name}_${i + 1}").also { uri ->
                s.saved = uri
                withContext(Dispatchers.IO) { s.file.delete() }
                PhotoStore.place(context, uri, s.tilt?.copy(room = 1f), s.format)
                s.template?.let { Library.saveTemplate(context, uri, it, s.flip) }
            }
        }
        dropPicks()
        journal.add(Journal.SHOT, "Allein, ${out.size} behalten")
        out.firstOrNull()?.let { lastPhoto = it }
        return out
    }

    suspend fun dropPicks() {
        picks = null
        sorting?.cancel()
        withContext(Dispatchers.IO) { File(context.filesDir, SOLO_FOLDER).deleteRecursively() }
    }

    /** Zuschnitt und Farben wie auf dem Vorbild. */
    suspend fun like(photo: Bitmap, t: Template, flip: Boolean): Proposal? = withContext(Dispatchers.Default) {
        try {
            val model = Templates.photo(context, t) ?: return@withContext null
            val img = PhotoStore.rgb(photo)
            val upright = kotlin.math.abs(photo.width / photo.height.toFloat() - Format.CLASSIC.ratio) < 0.03f
            val want = if (upright) t.target(flip) else null
            val (x, y, zoom) = when {
                want?.face != null -> PortraitFinder(files, 4).use { it.find(img) }?.let { align(want.face, it) }
                want != null -> BodyFinder(files, 4).use { it.find(img) }?.let { align(want.body!!, it) }
                else -> null
            } ?: Triple(0f, 0f, 1f)
            val colors = Palette.of(PhotoStore.rgb(model))
            Proposal(Look.AUTO, Edit.OWN_AMOUNT * if (t.near) colors.gentle else 1f, Format.CLASSIC, x, y, zoom, model = true, palette = colors)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Wie das Vorbild", e)
            null
        }
    }

    private var eraser: Eraser? = null
    private val erasing = Mutex()

    /** Störendes wegputzen; null, wenn der Strich zu viel verdeckt. [photo] möglichst groß, gerechnet wird nur rund um die Stelle. */
    suspend fun erase(photo: Bitmap, stroke: Stroke): Patch? = withContext(Dispatchers.Default) {
        erasing.withLock {
            check(!closed)
            (eraser ?: Eraser(files, 4).also { eraser = it }).erase(photo.width, photo.height, stroke) { x, y, w, h -> IntArray(w * h).also { photo.getPixels(it, 0, w, x, y, w, h) } }
        }
    }

    /** Zweiter Blick am Ziel. Man kann jederzeit abdrücken; nur wenn sich wirklich etwas Neues zeigt, geht es noch ein Stück weiter. */
    private fun lookCloser(img: RgbImage, id: Int, r: FloatArray, zoom: Float) {
        val s = try {
            composer?.closer(img, minOf(MAX_SHARP, zoomRange.endInclusive) / zoom, format)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Zweiter Blick", e)
            null
        } ?: return
        scope.launch(Dispatchers.Main) {
            if (id != searchId || capturing || guide.phase != Phase.READY || guide.zoom != zoom) return@launch
            if (guide.taken(s, r, zoom, SystemClock.uptimeMillis())) return@launch
            lines = s.lines
            heart = s.heart
            motif = s.motif
            motifName = s.name
            tip = Tip.HIDDEN
            touched = true
            guide.refine(s.frame, r, zoomRange.endInclusive, SystemClock.uptimeMillis())
            aim(s)
            exposure(s.exposure)
        }
    }

    /** [search]: Daraus lässt sich noch der Fernblick rechnen, sobald etwas angezeigt wird. */
    private class Found(
        val list: List<Suggestion>, val pose: FloatArray, val zoom: Float, val at: Long = SystemClock.uptimeMillis(), val search: Composer.Search? = null, val granted: Boolean = true,
        val picture: (Frame) -> ImageBitmap, val pictures: Map<Frame, ImageBitmap>,
    ) {
        fun only(fresh: List<Suggestion>) = Found(fresh, pose, zoom, at, search, granted, picture, pictures)
        val best get() = list.first()
    }

    /** Zeigt den besten Vorschlag – oder schaut weiter, wenn hier noch nichts Gutes ist. */
    private fun present(all: Found) {
        val now = SystemClock.uptimeMillis()
        // Was gerade erst fotografiert wurde, kommt nicht gleich noch mal, auch nicht näher oder weiter weg
        var fresh = all.list.filterNot { guide.taken(it, all.pose, all.zoom, now) }
        // Im Dunkeln rauscht das Ultraweit stark: dann nur, was die normale Linse aufnehmen kann
        if (widened && !front && autoTime > DIM_TIME && autoIso > DIM_ISO) fresh = fresh.filter { it.frame.zoom * all.zoom > 0.97f }
        if (fresh.isEmpty() && keepNear()) return
        if (fresh.isEmpty() && insisted && all.list.isNotEmpty()) {
            // Ausdrücklich danach gefragt, aber alles schon gezeigt: von vorn, und das auch sagen
            guide.forget()
            fresh = all.list
            message = "Hier finde ich nichts Neues mehr. Schwenk ein Stück weiter."
        }
        if (fresh.isEmpty()) {
            backToNormal(now)
            guide.lookAround(now, taken = true)
            return
        }
        val f = all.only(fresh)
        // Ultraweit sieht nach Weitwinkel aus und lässt Häuser kippen: nur auf Wunsch. Sonst geht es höchstens zurück auf 1x
        val wide = if (ultra || wish == Wish.WIDE) zoomRange.start else home
        tour?.let { t ->
            if (f.granted) t.add(f, f.best, f.best.name ?: motifText(f.best.motif))
            tourView = TourView(t.seen, t.names)
            if (t.done) finishTour() else guide.lookAround(now)
            return
        }
        // Das Motiv passt nicht ganz ins Bild oder es gibt nur Umgebung: mit dem Ultraweit noch mal schauen. Wer selbst herangezoomt hat, meint genau das hier
        if (!widened && f.zoom > wide * 1.1f && (f.granted && f.best.cutOff && wish != Wish.DETAIL || (wish == Wish.WIDE || ultra && wish == Wish.ALL && f.best.wantsWide) && canWiden(f.zoom))) {
            widened = true
            near = f
            guide.lookWider(now, wide)
            return
        }
        val first = near?.takeIf { widened && now - it.at < NEAR_MS }
        if (first != null && wish != Wish.WIDE && (!f.granted || !f.best.beats(first.best)) && keepNear()) return
        near = null
        if (!f.granted) {
            // Niemand zu sehen: von selbst weiter Ausschau halten, auf Knopfdruck das Übliche zeigen
            if (auto && !insisted) {
                backToNormal(now)
                // Bleibt das Handy liegen, sucht es immer seltener: Das spart Akku
                guide.lookAround(now, pause = (4_000L shl misses++).coerceAtMost(20_000L).also { misses = misses.coerceAtMost(3) })
                return
            }
            message = if (wish == Wish.LIFE) "Hier sehe ich keinen Menschen und kein Tier." else "Hier finde ich kein Detail."
        }
        val best = scouted?.takeIf { it.best.score > f.best.score } ?: f
        if (auto && !insisted && best.best.weak && scoutCount < MAX_SCOUTS) {
            scouted = best
            scoutCount++
            backToNormal(now)
            guide.lookAround(now)
            return
        }
        scouted = null
        scoutCount = 0
        misses = 0
        offer(best, first)
    }

    private fun canWiden(zoom: Float) = !front && zoom > zoomRange.start * 1.1f && zoom < HOME * 1.05f

    /** Kein Motiv im normalen Blick: Der zweite Blick kommt sicher. Also schon jetzt umschalten, während die Vorschläge aus dem ersten noch entstehen. */
    private fun goEarly(id: Int, zoom: Float) {
        if (id != searchId || guide.phase != Phase.SEARCHING || widened || tour != null || wish == Wish.DETAIL || wish == Wish.LIFE || !ultra && wish != Wish.WIDE || !canWiden(zoom)) return
        early = id
        widened = true
        guide.lookWider(SystemClock.uptimeMillis(), zoomRange.start)
    }

    /** Der normale Blick ist fertig, die Linse schon weiter: Fund merken, das Ultraweit sucht noch. */
    private fun arrived(all: Found) {
        val now = SystemClock.uptimeMillis()
        val fresh = all.list.filterNot { guide.taken(it, all.pose, all.zoom, now) }
        if (!widened || fresh.isEmpty()) return
        near = all.only(fresh)
        if (fresh.first().wantsWide || wish == Wish.WIDE) return
        // Doch ein klares Motiv: Das gilt sofort
        searchId++
        wantFrame.set(false)
        keepNear()
    }

    private fun backToNormal(now: Long) {
        near = null
        if (!widened) return
        widened = false
        guide.reset(now, home)
    }

    /** Das Ultraweit hat nichts Besseres gezeigt: zurück zum Fund aus dem normalen Blick, falls es einen gibt. */
    private fun keepNear(): Boolean {
        val now = SystemClock.uptimeMillis()
        val f = near?.takeIf { widened && now - it.at < NEAR_MS } ?: return false
        near = null
        guide.reset(now, f.zoom)
        // „widened“ bleibt an, damit derselbe Fund nicht gleich wieder nach dem Ultraweit fragt
        present(f)
        return true
    }

    /** [other]: was der normale Blick vorher gefunden hatte. Sein bester Fund kommt als weiterer Vorschlag dazu. */
    private fun offer(f: Found, other: Found? = null) {
        insisted = false
        val before = other?.takeIf { it !== f }?.let { o -> guide.carry(o.best.frame, o.pose, o.zoom, f.pose, f.zoom)?.let { o.best.copy(frame = it, closer = null, wider = null, rank = Float.NaN) } }
        pictures = f.pictures + listOfNotNull(before?.let { b -> other?.pictures?.get(other.best.frame)?.let { b.frame to it } })
        suggestions = f.list + listOfNotNull(before?.takeIf { b -> f.list.none { it.frame.overlap(b.frame) > 0.4f } })
        suggestionPose = f.pose
        suggestionZoom = f.zoom
        suggestionIndex = 0
        variant = null
        viewed.clear()
        show(f.best, f.pose, f.zoom)
        (f.takeIf { it.search != null } ?: other)?.let(::lookFar)
    }

    /** Der erste Vorschlag steht schon da. Jetzt in Ruhe den Fernblick rechnen und als nächsten einreihen. */
    private fun lookFar(l: Found) {
        val search = l.search ?: return
        // Kamera gerade geschlossen: nichts mehr anfangen
        if (worker.isShutdown) return
        val id = searchId
        worker.execute {
            val started = SystemClock.uptimeMillis()
            val s = try {
                search.far()
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                log("Fernblick", e)
                null
            }
            searchedAt = SystemClock.uptimeMillis()
            journal.add(Journal.SEARCH, "Fernblick ${searchedAt - started} ms")
            val small = s?.let { l.picture(it.frame) }
            if (s != null && small != null) scope.launch(Dispatchers.Main) {
                val pose = suggestionPose
                if (id != searchId || pose == null || suggestions.isEmpty() || guide.taken(s, l.pose, l.zoom, SystemClock.uptimeMillis())) return@launch
                val here = if (pose === l.pose) s else {
                    val f = guide.carry(s.frame, l.pose, l.zoom, pose, suggestionZoom) ?: return@launch
                    if (suggestions.any { it.frame.overlap(f) > 0.4f }) return@launch
                    s.copy(frame = f)
                }
                pictures += here.frame to small
                suggestions += here
            }
        }
    }

    /** Rundumblick starten; läuft er schon, sofort zum besten Fund führen. */
    fun toggleTour() {
        if (tour != null) return finishTour()
        if (capturing || composer == null) return
        useTemplate(null)
        searchId++
        guide.forget()
        guide.reset(SystemClock.uptimeMillis(), home)
        clearTarget()
        tour = Tour()
        tourView = TourView(0, emptyList())
        guide.auto = true
    }

    private fun finishTour() {
        val best = tour?.best
        searchId++
        guide.reset(SystemClock.uptimeMillis())
        clearTarget()
        best?.let(::offer)
    }

    private fun stopTour() {
        tour = null
        tourView = null
        // Mit Vorbild steht der Ausschnitt schon fest
        guide.auto = auto && template == null
    }

    private fun show(s: Suggestion, r: FloatArray, zoom: Float) {
        viewed += s
        touched = false
        motif = s.motif
        motifName = s.name
        lines = s.lines
        heart = s.heart
        val pitch = Math.toDegrees(asin((-r[8]).coerceIn(-1f, 1f)).toDouble()).toFloat()
        tip = tipFor(s, s.frame.zoom * zoom, pitch, exposed.second / 1e9f).let { if ((it == null || it == Tip.HOLD) && night == false && still && nightly(autoIso, autoTime)) Tip.NIGHT else it }
        guide.lock(s.frame, r, zoom, zoomRange.endInclusive, SystemClock.uptimeMillis())
        // Ist das Motiv schon klar, wäre ein zweiter Blick nur dasselbe Foto von näher dran
        distant = s.frame.zoom > DISTANT && s.open && !front
        aim(s)
        // Heller Himmel: etwas dunkler, sonst wird er weiß
        exposure(s.exposure)
    }

    /** Auf eins der kleinen Bilder getippt: dorthin führen. */
    fun choose(index: Int) {
        val r = suggestionPose ?: return
        val s = suggestions.getOrNull(index) ?: return
        suggestionIndex = index
        variant = null
        show(s, r, suggestionZoom)
    }

    /** Denselben Vorschlag enger ([nearer]) oder mit mehr drumherum. */
    fun changeSize(nearer: Boolean) {
        val r = suggestionPose ?: return
        val to = (if (nearer) tighter else looser) ?: return
        variant = to
        show(to, r, suggestionZoom)
    }

    /** Selbst gezogener Rahmen (Anteile des Vorschaubilds). */
    fun lockOwn(frame: Frame) {
        searchId++
        stopTour()
        forgetShown()
        distant = false
        lines = emptyList()
        heart = null
        motif = null
        motifName = null
        tip = null
        val r = poseAt(SystemClock.elapsedRealtimeNanos() - PREVIEW_DELAY_NANOS) ?: UPRIGHT
        guide.lock(frame, r, guide.zoom, zoomRange.endInclusive, SystemClock.uptimeMillis())
        exposure(0f)
        focus(frame.centerX, frame.centerY)
    }

    fun adjust(dx: Float, dy: Float, scale: Float) {
        // Wer selbst Hand anlegt, will nicht mehr umgelenkt werden: auch ein laufender zweiter Blick zählt nicht mehr
        distant = false
        touched = true
        lines = emptyList()
        searchId++
        guide.adjust(dx, dy, scale, zoomRange.endInclusive)
    }

    /** Auf „Suchen“ getippt: hier und jetzt (noch mal) schauen, auch wenn die Automatik aus ist. */
    fun searchNow() {
        if (capturing) return
        searchId++
        val now = SystemClock.uptimeMillis()
        // Was gerade gezeigt wurde, war offenbar nicht das Richtige
        if (suggestions.isNotEmpty()) {
            suggestionPose?.let { r -> suggestions.forEach { guide.reject(it, r, suggestionZoom, now) } }
            guide.reject(motif, now)
        }
        val zoom = if (widened) home else guide.baseZoom
        clearTarget()
        insisted = true
        guide.reset(now, zoom)
        guide.requestSearch(now)
        message = when {
            Starts.careful -> CAREFUL
            simple -> "Die Suche geht hier gerade nicht, fotografieren schon."
            composer == null -> "Einen Moment, die Bilderkennung lädt noch."
            else -> return
        }
    }

    /** Wonach die Suche schaut. Gilt, bis die App zugeht: Wer morgen wiederkommt, soll nicht rätseln, warum sie nur noch Tiere findet. */
    var wish by mutableStateOf(Wish.ALL)
        private set

    fun changeWish(w: Wish) {
        if (wish == w) return
        wish = w
        guide.forget()
        // Ein selbst gezogener Rahmen bleibt
        if (tour != null || template != null || capturing || suggestions.isEmpty() && (guide.phase == Phase.GUIDING || guide.phase == Phase.READY)) return
        restart()
    }

    fun changeAuto(on: Boolean) {
        auto = on
        if (tour != null || template != null) return
        guide.auto = on
        if (on || guide.phase == Phase.READY) return
        searchId++
        val zoom = if (widened) home else guide.baseZoom
        clearTarget()
        guide.reset(SystemClock.uptimeMillis(), zoom)
    }

    /** Der normale Blick. Hinten einen Hauch enger als die ganze Linse: Aus dem Rest entsteht beim Auslösen die Reserve fürs Aufrichten. */
    private val home get() = if (front) 1f else HOME

    fun zoomTo(wanted: Float) {
        val ratio = if (wanted == 1f) home else wanted
        fitting = false
        searchId++
        guide.reset(SystemClock.uptimeMillis(), ratio.coerceIn(zoomRange))
        clearTarget()
    }

    /** Nach dem Foto wieder von vorn. */
    fun restart() {
        searchId++
        frozen = null
        guide.reset(SystemClock.uptimeMillis(), if (widened) home else guide.baseZoom)
        clearTarget()
    }

    private fun forgetShown() {
        suggestions = emptyList()
        pictures = emptyMap()
        variant = null
        viewed.clear()
    }

    private fun clearTarget() {
        follow.rest(SystemClock.uptimeMillis())
        insisted = false
        stopTour()
        scouted = null
        scoutCount = 0
        misses = 0
        widened = false
        near = null
        early = -1
        distant = false
        lines = emptyList()
        heart = null
        motif = null
        motifName = null
        tip = null
        spot = null
        forgetShown()
        exposure(0f)
        camera?.cameraControl?.cancelFocusAndMetering()
    }

    /** Fertige Versionen für ein eigenes Foto. Wurde beim Abdrücken noch auf den Rahmen gezielt, steht am Ende auch der. */
    suspend fun propose(photo: Bitmap, format: Format, uri: Uri): List<Proposal> {
        val found = propose(photo, format)
        // Nur einmal: Danach kann das Foto gedreht oder gespiegelt sein, und der Rahmen läge falsch
        val sight = sights.remove(uri) ?: return found
        val auto = found.firstOrNull { it.look == Look.AUTO && it.palette == null }
        return found + if (auto == null) sight else sight.copy(amount = auto.amount, mood = auto.mood, face = auto.face)
    }

    /** Den Rahmen, der beim Abdrücken zu sehen war, für das fertige Foto merken. [seen]: wo er in dem Bild liegt, das die Kamera aufgenommen hat. */
    private fun keepSight(uri: Uri, seen: Frame, turns: Int, format: Format, motif: Motif?) {
        val edit = Library.edit(context, uri)
        // So wird das Foto gleich gezeigt, mit genau diesem Geradestellen
        val lie = PhotoStore.lying(if (turns % 2 == 1) 4 else 3, if (turns % 2 == 1) 3 else 4, PhotoStore.tiltOf(context, uri), edit)
        val c = sightedCrop(seen, turns, lie, format) ?: return
        if (sights.size >= SIGHTS) sights.remove(sights.keys.first())
        sights[uri] = Proposal(Look.AUTO, 1f, format, c.x, c.y, c.zoom, find = Suggestion(c.frame, 0f, motif ?: Motif.OBJECT, name = "Rahmen"))
    }

    /** Vier fertige Versionen für ein Foto; leer, wenn die KI fehlt. */
    suspend fun propose(photo: Bitmap, format: Format): List<Proposal> = withContext(Dispatchers.Default) {
        val k = 900f / maxOf(photo.width, photo.height)
        val small = Bitmap.createScaledBitmap(photo, (photo.width * k).roundToInt().coerceAtLeast(1), (photo.height * k).roundToInt().coerceAtLeast(1), true)
        try {
            val img = PhotoStore.rgb(small)
            ai()?.propose(img, format).orEmpty().lit(img)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Versionen", e)
            emptyList()
        }
    }

    /** Was steckt noch in diesem Foto? [side]: lange Seite des Originals in Pixeln, so weit lässt sich hineinzoomen. Null = Fehler. */
    suspend fun hunt(photo: Bitmap, side: Int): List<Proposal>? = withContext(Dispatchers.Default) {
        try {
            val img = PhotoStore.rgb(photo)
            ai()?.finds(img, (side / 1300f).coerceIn(1.5f, Edit.MAX_CROP_ZOOM))?.lit(img, each = true)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Suche im Foto", e)
            null
        }
    }

    /** Kurzer Blick auf ein Vorschaubild: wie gut die Chancen auf einen starken Ausschnitt stehen, null = lohnt nicht. */
    suspend fun glance(small: Bitmap): Float? = withContext(Dispatchers.Default) {
        checkNotNull(ai()) { "Die KI fehlt" }.glance(PhotoStore.rgb(with(Gallery) { small.soft() }))
    }

    /** Wie ein Ausschnitt wirkt, null ohne KI; siehe [Impressions]. */
    suspend fun view(small: Bitmap, frame: Frame): View? = withContext(Dispatchers.Default) { ai()?.view(PhotoStore.rgb(small), frame) }

    /** Der eine starke Ausschnitt in einem alten Foto mit seiner Note, null = hier ist keiner. [side] wie bei [hunt]. */
    suspend fun treasure(photo: Bitmap, side: Int): Pair<Proposal, Float>? = withContext(Dispatchers.Default) {
        val img = PhotoStore.rgb(photo)
        checkNotNull(ai()) { "Die KI fehlt" }.treasure(img, (side / 1300f).coerceIn(1.5f, Edit.MAX_CROP_ZOOM))?.let { (p, note) -> listOf(p).lit(img, each = true).first() to note }
    }

    /**
     * Dieselben Vorschläge mit Licht auf den Gesichtern dieses Fotos. Klappt das nicht, bleiben sie, wie sie sind.
     * [each]: Jeder zeigt eine andere Stelle, dann zählt nur, wer darin zu sehen ist.
     */
    private suspend fun List<Proposal>.lit(img: RgbImage, each: Boolean = false): List<Proposal> {
        val faces = (if (isEmpty()) null else facesIn(img)) ?: return this
        val whole = FaceLight.of(img, faces)
        return map { p -> p.copy(face = if (each) FaceLight.of(img, faces, p.format.cut(img.width, img.height, p.cropX, p.cropY, p.cropZoom)) ?: FaceLight.NONE else whole) }
    }

    private suspend fun facesIn(img: RgbImage): List<Frame>? = try {
        looking.withLock { faces()?.read(img) }?.map { it.box }
    } catch (e: Throwable) {
        if (e is CancellationException) throw e
        log("Licht aufs Gesicht", e)
        null
    }

    /** Die besten Einzelbilder eines Videos. */
    suspend fun moments(film: Footage, step: (Float) -> Unit): List<Moment> = withContext(Dispatchers.Default) {
        val composer = checkNotNull(ai()) { "Die KI fehlt" }
        // Die Sperre nur je Bild: Fotografieren geht auch, während ein Video durchsucht wird
        Moments(composer) { img -> runBlocking { looking.withLock { faces()?.read(img).orEmpty() } } }.find(film, step = step)
    }

    /** Beurteilt die Stellen für einen Kurzfilm. */
    suspend fun critic(): Critic {
        val composer = checkNotNull(ai()) { "Die KI fehlt" }
        return Judges(composer) { img -> runBlocking { looking.withLock { faces()?.read(img).orEmpty() } } }
    }

    /** Fehlt das Vorschaubild, dann aus dem Foto selbst. Null, wenn sich gar nichts öffnen lässt. */
    private suspend fun small(uri: Uri): Bitmap? = try {
        Print.thumbnail(context, uri)
    } catch (e: Exception) {
        try { PhotoStore.load(context, uri, 512) } catch (e: Exception) { null }
    }

    /** Die besten Fotos eines Ausflugs, die zusammen etwas hermachen, und wie viele davon gleich vorgeschlagen werden. Aus einer Serie das Bild mit offenen Augen. Aus einem Jahr möglichst etwas aus jedem Monat. */
    suspend fun highlights(trip: Outing, step: (Float) -> Unit): Pair<List<Pair<Media, Highlight>>, Int> = withContext(Dispatchers.Default) {
        val composer = checkNotNull(ai()) { "Die KI fehlt" }
        val photos = trip.photos
        val year = trip.year?.let { photos.map { Outings.day(it.time).monthValue }.let { m -> Highlights.Year(m::get) { i -> photos[i].favorite } } }
        val found = Highlights.find(composer, photos.map { it.time }, { i -> small(photos[i].uri)?.let { b -> PhotoStore.rgb(with(Gallery) { b.soft() }) } }, year) { p ->
            ensureActive()
            step(0.85f * p)
        }
        found.all.mapIndexed { i, h ->
            ensureActive()
            step(0.85f + 0.15f * i / found.all.size)
            // Von einer langen Reihe genügen die Bilder rund um das schärfste
            val near = h.twins.sortedBy { abs(it - h.index) }.take(5)
            val at = if (near.size < 2 || year != null && photos[h.index].favorite) h.index else near[best(near.map { photos[it] })]
            photos[at] to h
        } to found.suggested
    }

    /** Was auf einem Foto zu sehen ist, für die Aufträge; null, wenn es sich nicht öffnen lässt. Ein Vorschaubild reicht nicht: Der Vogel darauf wäre nur ein Punkt. */
    suspend fun sees(uri: Uri): Seen? = withContext(Dispatchers.Default) {
        val composer = checkNotNull(ai()) { "Die KI fehlt" }
        val photo = try {
            PhotoStore.load(context, uri, 1600)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // beschädigt oder gelöscht
            return@withContext null
        }
        composer.sees(PhotoStore.rgb(photo))
    }

    /** Welcher Teil eines Fotos in dieses Seitenverhältnis passt; ohne KI die Mitte. */
    suspend fun fit(photo: Bitmap, ratio: Float): Frame = withContext(Dispatchers.Default) {
        val k = minOf(1f, 900f / maxOf(photo.width, photo.height))
        val small = Bitmap.createScaledBitmap(photo, (photo.width * k).roundToInt().coerceAtLeast(1), (photo.height * k).roundToInt().coerceAtLeast(1), true)
        val found = try {
            ai()?.fit(PhotoStore.rgb(small), ratio)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("Ausschnitt anpassen", e)
            null
        }
        found ?: Collage.cover(photo.width, photo.height, ratio, 0.5f, 0.5f)
    }

    /** Leute im Hintergrund; leer, wenn da niemand ist oder die KI fehlt. */
    suspend fun bystanders(photo: Bitmap): List<Frame> = withContext(Dispatchers.Default) {
        try {
            // Selten gebraucht, darum danach gleich wieder aus dem Speicher
            PeopleFinder(files, 4).use { it.bystanders(PhotoStore.rgb(photo)) }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Leute im Hintergrund", e)
            emptyList()
        }
    }

    /** Was in der Collage nicht abgeschnitten werden darf: bei Menschen das Gesicht, sonst etwa die Mitte. */
    suspend fun piece(photo: Bitmap): Piece = withContext(Dispatchers.Default) {
        val head = try {
            BodyFinder(files, 4).use { it.find(PhotoStore.rgb(photo)) }?.joints?.take(5)?.filter { it.score > 0.3f }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Collage", e)
            null
        }
        if (head.isNullOrEmpty()) Piece(photo) else Piece(photo, head.map { it.x }.average().toFloat(), head.map { it.y }.average().toFloat())
    }

    /** Nah und fern im Foto; null, wenn die KI fehlt. */
    suspend fun layers(photo: Bitmap): Layers? = withContext(Dispatchers.Default) {
        val k = 700f / maxOf(photo.width, photo.height)
        val small = Bitmap.createScaledBitmap(photo, (photo.width * k).roundToInt().coerceAtLeast(1), (photo.height * k).roundToInt().coerceAtLeast(1), true)
        try {
            ai()?.layers(PhotoStore.rgb(small))
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Tiefe", e)
            null
        }
    }

    /** Filter und Zuschnitt für ein altes Foto; ohne KI nur die Filter. */
    suspend fun freshen(photo: Bitmap): Fresh = withContext(Dispatchers.Default) {
        val img = PhotoStore.rgb(photo)
        try {
            ai()?.freshen(img)?.copy(face = facesIn(img)?.let { FaceLight.of(img, it) })
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Auffrischen", e)
            null
        } ?: Look.traits(img).let { Fresh(withAuto(looksFor(it.mood, it)), null, it.mood) }
    }

    /** Das neueste Foto der Bibliothek als kleines Vorschaubild. */
    fun showLast(uri: Uri?) {
        lastPhoto = uri
    }

    fun toggleFlash() {
        flash = !flash
        capture?.flashMode = if (flash && !front) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
    }

    /** Auf eine Stelle getippt: dort scharf und dort richtig hell. */
    fun tapFocus(x: Float, y: Float) {
        if (capturing) return
        // Eine Suche, die von selbst läuft, würde die Schärfe gleich wieder woandershin legen. Eine angetippte bleibt
        val searching = (guide.phase == Phase.SEARCHING || guide.phase == Phase.STEADY) && !insisted && tour == null
        val (atX, atY) = if (searching) stopSearch(x, y) else x to y
        startFocus(atX, atY, ON_SPOT, SPOT_MS)
        // Selbst eingestellte Werte gehen vor, dann gibt es keine Sonne zum Ziehen
        keepSpot(atX, atY, if (pro.manual || pro.ev != null) null else 0f)
    }

    /** Diese Stelle gilt ab jetzt, mit [ev] von Hand. */
    private fun keepSpot(x: Float, y: Float, ev: Float?) {
        follow.rest(SystemClock.uptimeMillis())
        spot = Tapped(x, y, ev)
        spotAt = SystemClock.uptimeMillis()
        spotPose = poseAt(SystemClock.elapsedRealtimeNanos() - PREVIEW_DELAY_NANOS)
        val wanted = pro.ev ?: ev ?: 0f
        guard.aim(wanted, spotAt, byHand = true)
        sendExposure(wanted)
    }

    /** Die angetippte Stelle gilt nicht mehr, und mit ihr weder ihre Schärfe noch ihre Helligkeit: Von Hand darf nur gelten, was auch zu sehen ist. */
    private fun letGo() {
        if (spot == null) return
        spot = null
        camera?.cameraControl?.cancelFocusAndMetering()
        if (pro.manual || pro.ev != null) return
        guard.release(SystemClock.uptimeMillis())
        sendExposure(guard.ev)
    }

    /** Laufende Suche abbrechen, ohne die Stelle zu verlieren: Vom Ultraweit geht es dabei zurück auf den normalen Blick. Liefert, wo sie dort liegt. */
    private fun stopSearch(x: Float, y: Float): Pair<Float, Float> {
        wantFrame.set(false)
        val old = sentZoom
        restart()
        val zoom = guide.zoom
        if (old <= 0f || zoom == old) return x to y
        // Sofort, sonst hielte [frame] es für einen neuen Zoom
        camera?.cameraControl?.setZoomRatio(zoom.coerceIn(zoomRange))
        sentZoom = zoom
        sentAt = SystemClock.uptimeMillis()
        fun at(v: Float) = (0.5f + (v - 0.5f) * zoom / old).coerceIn(0f, 1f)
        return at(x) to at(y)
    }

    /** An der Sonne neben der angetippten Stelle gezogen. Überwacht wird das Licht weiter: Brennt viel aus, geht es wieder herunter. */
    fun brighten(ev: Float) {
        val s = spot?.takeIf { it.ev != null } ?: return
        spot = s.copy(ev = ev)
        spotAt = SystemClock.uptimeMillis()
        guard.aim(ev, spotAt, byHand = true)
        sendExposure(ev)
    }

    /** Scharf auf das Motiv im Vorschlag, nicht auf die Mitte: Dort hängt vielleicht gerade ein Zweig davor. */
    private fun aim(s: Suggestion) = focus(s.frame.left + (s.heart?.first ?: 0.5f) * s.frame.width, s.frame.top + (s.heart?.second ?: 0.5f) * s.frame.height)

    /**
     * Nur die Schärfe. Die Helligkeit kommt immer vom ganzen Bild: Auf ein dunkles Motiv
     * gemessen, würde alles andere ausbrennen. Menschen und Tiere bleiben nicht stehen: Da stellt die Kamera nach zwei Sekunden wieder laufend scharf.
     */
    private fun focus(x: Float, y: Float) {
        letGo()
        startFocus(x, y, FocusMeteringAction.FLAG_AF, if (moving() || motif == Motif.PERSON) ALIVE_MS else null)
    }

    /** [keep]: so lange (ms) bleibt die Schärfe dort, null = bis zum nächsten Mal. */
    private fun startFocus(x: Float, y: Float, flags: Int, keep: Long?) {
        val pv = previewView ?: return
        if (pv.width == 0) return
        val point = pv.meteringPointFactory.createPoint(x * pv.width, y * pv.height)
        val action = FocusMeteringAction.Builder(point, flags).apply { if (keep == null) disableAutoCancel() else setAutoCancelDuration(keep, TimeUnit.MILLISECONDS) }.build()
        camera?.cameraControl?.startFocusAndMetering(action)
    }

    /** Ausgangswert für ein neues Ziel; danach passt [LightGuard] weiter auf. */
    private fun exposure(ev: Float) {
        // Eine selbst gewählte Helligkeit geht vor und darf auch hell sein
        val wanted = pro.ev ?: ev
        guard.aim(wanted, SystemClock.uptimeMillis(), byHand = pro.ev != null)
        sendExposure(wanted)
    }

    private fun sendExposure(ev: Float) {
        val cam = camera ?: return
        val index = evIndex(cam, ev) ?: return
        if (index == sentEv) return
        sentEv = index
        cam.cameraControl.setExposureCompensationIndex(index)
    }

    /** Die Stufe dieser Kamera für [ev] Blenden; null, wenn sie das nicht kann. */
    private fun evIndex(cam: Camera, ev: Float): Int? {
        val state = cam.cameraInfo.exposureState
        if (!state.isExposureCompensationSupported) return null
        return (ev / state.exposureCompensationStep.toFloat()).roundToInt().coerceIn(state.exposureCompensationRange.lower, state.exposureCompensationRange.upper)
    }

    /** Jede Messung nur einmal verwenden, den letzten Wert aber behalten. */
    private fun guardLight(now: Long) {
        val l = light ?: return
        if (pro.manual || pro.ev != null) return
        if (l === usedLight) return
        usedLight = l
        val ev = guard.update(l, now)
        // Die Sonne zeigt, was wirklich gilt
        spot?.let { if (it.ev != null && it.ev != ev) spot = it.copy(ev = ev) }
        sendExposure(ev)
    }

    /** Springt die Helligkeit gerade noch (Linsenwechsel, aus dem Schatten ins Licht)? Dann ganz kurz warten. */
    private suspend fun settleLight() {
        if (pro.manual || pro.ev != null) return
        withTimeoutOrNull(MAX_SETTLE_MS) {
            while (adjusting || light?.let(guard::isFarTooBright) == true) {
                guardLight(SystemClock.uptimeMillis())
                delay(30)
            }
        }
    }

    /** Tiere und Kinder warten nicht, bis der Zoom sich gerührt hat. */
    private fun moving() = wish == Wish.LIFE || motif == Motif.ANIMAL

    /** Quer gehaltenes Handy: Foto auch quer speichern. Liefert die Vierteldrehungen. */
    private fun turnTo(cap: ImageCapture, r: FloatArray?): Int {
        val turns = r?.takeIf { pose.displayRotation == Surface.ROTATION_0 }?.let(Tilt::quarterTurns)?.takeIf { it != 2 } ?: 0
        cap.targetRotation = when (turns) {
            1 -> Surface.ROTATION_90
            3 -> Surface.ROTATION_270
            else -> pose.displayRotation
        }
        return turns
    }

    /** false = es entsteht kein Foto. */
    fun shoot(onSaved: (Uri) -> Unit): Boolean {
        if (capturing || session != null) return false
        val cap = capture
        if (cap == null) {
            message = "Die Kamera startet noch. Drück gleich noch mal ab."
            again()
            return false
        }
        // Halbe RAW-Dateien blieben in der Galerie liegen
        if (pro.raw && context.filesDir.usableSpace < LITTLE_SPACE) {
            pro = pro.copy(raw = false)
            message = "Für RAW fehlt der Platz, es ist jetzt aus. Drück noch mal ab."
            again()
            return false
        }
        capturing = true
        val pressed = SystemClock.uptimeMillis()
        // Eine laufende Suche darf Schärfe und Belichtung jetzt nicht mehr verstellen
        searchId++
        wantFrame.set(false)
        // Sofort sichtbar: Das Bild bleibt genau so stehen, wie es beim Drücken aussah
        frozen = previewView?.bitmap?.asImageBitmap()
        val zoom = sentZoom
        val r = poseAt(SystemClock.elapsedRealtimeNanos() - PREVIEW_DELAY_NANOS)
        val turns = turnTo(cap, r)
        val shot = ++shotId
        val dark = night == true && still && !flash && !pro.raw && !pro.manual && pro.ev == null && nightly(autoIso, autoTime) && nightReach[front]?.let { reaches(it, zoom) } != false
        gathering = dark
        // Nah am Vorbild ist das Handy mit Absicht so geneigt: nichts gerade rücken, das Gesicht soll liegen wie dort
        val model = template
        val turned = flipped
        val posed = model?.near == true
        /** Das Foto liegt in der Galerie. Was danach noch hakt, ist kein misslungenes Foto mehr. */
        var landed = false
        val tapped = spot
        // Selbst angetippt geht vor. Sonst füllt der Vorschlag am Ziel das Bild, dann liegt das Motiv genau hier
        val sharp = tapped?.let { it.x to it.y } ?: heart?.takeIf { view.phase == Phase.READY }
        // Fürs Geraderücken ein kleines Stück weiter aufnehmen, als der Sucher zeigt. Dann geht dabei nichts verloren
        val wider = if (dark || moving() || posed) zoom else r?.let { Tilt.of(it, guide.lens, zoom, turns) }?.let { stepBack(zoom, it.cost, steps, zoomRange.start) } ?: zoom
        fun finish() {
            if (shot != shotId) return
            if (wider != zoom) camera?.cameraControl?.setZoomRatio(zoom)
            glow = false
            capturing = false
            gathering = false
        }
        scope.launch(Dispatchers.Main) {
            delay(if (dark) SHOT_TIMEOUT_MS + NIGHT_MS else SHOT_TIMEOUT_MS)
            if (shot != shotId || !capturing || landed) return@launch
            shotId++
            glow = false
            capturing = false
            gathering = false
            restart()
            message = "Die Kamera hing und startet neu. Drück gleich noch mal ab."
            again()
        }
        val name = "Blickwinkel_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.GERMANY).format(Date())
        // Selfies so speichern, wie man sich in der Vorschau gesehen hat
        val meta = ImageCapture.Metadata().apply { isReversedHorizontal = front }
        val format = format
        val lens = guide.lens
        val subject = motif
        val taken = shown?.let { variant ?: it }?.takeIf { view.phase == Phase.READY }
        val seen = viewed.toList()
        // Zu früh abgedrückt ist kein Fehler: Der Rahmen wird unter dem Foto als Fassung angeboten
        val aiming = template == null && (view.phase == Phase.GUIDING || view.phase == Phase.ZOOMING)
        val how = when {
            template != null -> "mit Vorbild, Zoom %.1f von %.1f%s".format(Locale.GERMANY, zoom, zoomRange.endInclusive, if (fitting) " auto" else "")
            view.phase != Phase.READY && view.phase != Phase.GUIDING -> "frei, Zoom %.1f".format(Locale.GERMANY, zoom)
            suggestions.isEmpty() -> "eigener Rahmen"
            else -> "Vorschlag ${suggestionIndex + 1}, ${motifName ?: motif}, " + if (view.phase == Phase.READY) "getroffen" else "unterwegs"
        }

        suspend fun done(uri: Uri, pose: FloatArray?) {
            fun lie(p: FloatArray?) = p?.takeIf { !posed }?.let { Tilt.of(it, lens, wider, turns) }
            // Wo der Rahmen im aufgenommenen Bild liegt, auch wenn die Hand seit dem Drücken gewandert ist
            val aimed = if (aiming && shot == shotId) (pose ?: r)?.let { guide.sighted(it, wider) } else null
            // Solange das Bild noch im Sucher steht, richtet es die App schon auf
            // Ohne Lage bliebe der Rand stehen, der nur als Reserve gedacht war
            PhotoStore.place(context, uri, (lie(pose) ?: if (wider != zoom) lie(r) else null)?.copy(room = wider / zoom), format)
            aimed?.let { keepSight(uri, it, turns, format, subject) }
            val current = shot == shotId
            finish()
            val free = SystemClock.uptimeMillis() - pressed
            model?.let { Library.saveTemplate(context, uri, it.id, turned) }
            taken?.let { Likes.learn(context, it, seen) }
            pose?.let { guide.remember(it, zoom, subject, SystemClock.uptimeMillis()) }
            journal.add(Journal.SHOT, "$how, nach $free ms wieder frei")
            lastPhoto = uri
            // Kommt das Foto erst nach dem Zeitlimit, soll es nicht plötzlich aufspringen
            if (current) onSaved(uri)
        }

        fun failed(e: Exception) {
            log("Foto", e)
            if (shot != shotId || !capturing) return
            finish()
            restart()
            message = if (context.filesDir.usableSpace < LITTLE_SPACE) FULL else "Das Foto hat nicht geklappt. Drück noch mal ab."
        }
        scope.launch(Dispatchers.Main) {
            if (front && flash) {
                // Kurz vorher an, damit sich die Belichtung darauf einstellt. Danach ist der Hinweis auf zu wenig Licht nicht mehr wahr
                glow = true
                delay(GLOW_MS)
            }
            settleLight()
            if (wider != zoom) {
                camera?.cameraControl?.setZoomRatio(wider)
                withTimeoutOrNull(STEP_BACK_MS) { while (abs(realZoom / wider - 1) > 0.01f) delay(15) }
            }
            if (shot != shotId) return@launch
            if (pro.raw) {
                shootRaw(cap, name, meta, r, { uri, p -> landed = true; scope.launch(Dispatchers.Main) { done(uri, p) } }) { if (!landed) failed(it) }
                return@launch
            }
            try {
                val quiet = if (dark) nightShot(cap.targetRotation, meta, zoom, sharp, tapped) else null
                // Die Kamera ist neu gestartet: Fürs normale Foto muss sie erst wieder dorthin
                val now = if (dark && quiet == null) checkNotNull(capture) { "Kamera weg" }.also {
                    it.targetRotation = cap.targetRotation
                    camera?.let { cam -> cam.cameraControl.setZoomRatio(zoom); sharp?.let { sharpen(cam, it, tapped != null) } }
                    delay(NIGHT_SETTLE_MS)
                } else cap
                if (dark) journal.add("Nachtfoto", if (quiet != null) "geklappt" else "ging nicht, normal fotografiert")
                val (file, pose) = quiet?.let { it.file to (it.pose ?: r) } ?: series(now, meta, wider, r)
                if (shot == shotId) gathering = false
                val uri = try {
                    // Die anderen Bilder der Reihe brauchen nur Platz
                    withContext(Dispatchers.IO) { file.parentFile?.listFiles()?.forEach { if (it != file) it.delete() } }
                    PhotoStore.publish(context, file, name)
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    log("Foto ablegen", e)
                    val kept = withContext(Dispatchers.IO) {
                        val to = File(File(context.filesDir, RESCUE_FOLDER).apply { mkdirs() }, "${System.currentTimeMillis()}.jpg")
                        file.renameTo(to).also { if (it) runCatching { Take(to, pose).also { t -> t.zoom = wider; t.turns = turns; t.format = format; t.room = wider / zoom }.note() } }
                    }
                    if (!kept) throw IllegalStateException(e)
                    landed = true
                    finish()
                    restart()
                    message = if (context.filesDir.usableSpace < LITTLE_SPACE) "Handy voll. Dein Foto ist sicher. Schaff unter „Aufräumen“ Platz." else "Das Foto ist sicher und kommt gleich in die Galerie."
                    return@launch
                }
                landed = true
                done(uri, pose)
                catchUp()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            }
        }
        return true
    }

    private class Take(val file: File, val pose: FloatArray?) {
        var zoom = 1f
        var front = false
        var template: String? = null
        var flip = false
        var format = Format.CLASSIC
        var round = 0
        var turns = 0
        /** Reserve am Rand fürs Geraderücken, siehe [Tilt.room]. */
        var room = 1f

        /** Angaben neben das Bild legen, damit eine Sitzung auch dann nicht verloren ist, wenn Android die App beendet. */
        fun note() = noteOf(file).writeText(listOf(zoom, front, template.orEmpty(), flip, format.name, pose?.joinToString(",").orEmpty(), round, turns, room).joinToString("\n"))

        companion object {
            fun noteOf(file: File) = File(file.path + ".txt")

            fun read(file: File): Take = runCatching {
                val all = noteOf(file).readLines()
                val (zoom, front, template, flip, format) = all
                Take(file, all.getOrNull(5)?.ifEmpty { null }?.split(',')?.map { it.toFloat() }?.takeIf { it.size == 9 }?.toFloatArray()).also {
                    it.zoom = zoom.toFloat(); it.front = front.toBoolean(); it.template = template.ifEmpty { null }; it.flip = flip.toBoolean(); it.format = Format.valueOf(format)
                    it.round = all.getOrNull(6)?.toIntOrNull() ?: 0
                    it.turns = all.getOrNull(7)?.toIntOrNull() ?: 0
                    it.room = all.getOrNull(8)?.toFloatOrNull() ?: 1f
                }
            }.getOrElse { Take(file, null) }
        }
    }

    /** Der Gesichtsleser verträgt immer nur eine Aufgabe. */
    private suspend fun judge(count: Int, quick: Boolean = false, load: suspend (Int) -> RgbImage) = looking.withLock { PhotoStore.judge(count, faces(), quick, load) }

    /** Das beste aus einer Reihe fast gleicher Fotos der Galerie: scharf und mit offenen Augen. */
    suspend fun best(photos: List<Media>): Int = withContext(Dispatchers.Default) {
        try {
            val (sharp, closed) = judge(photos.size) { i -> PhotoStore.load(context, photos[i].uri, 1800).let { b -> PhotoStore.rgb(b).also { b.recycle() } } }
            rank(photos.map { 0f }, sharp, closed).first()
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log("Beste der Serie", e)
            0
        }
    }

    /** Erst beim ersten Bild mit Menschen nötig; fehlt etwas, zählt nur die Schärfe. */
    private fun faces(): FaceReader? = if (closed || Starts.careful) null else reader ?: try {
        FaceReader(files).also { reader = it }
    } catch (e: Throwable) {
        log("Gesichter", e)
        null
    }

    /** Nimmt bis zu drei Bilder kurz hintereinander auf und liefert das beste. Es reicht, wenn das erste gelingt. */
    private suspend fun series(cap: ImageCapture, meta: ImageCapture.Metadata, zoom: Float, before: FloatArray?): Pair<File, FloatArray?> {
        val folder = File(context.cacheDir, "serie")
        withContext(Dispatchers.IO) {
            folder.deleteRecursively()
            folder.mkdirs()
        }
        val takes = mutableListOf(take(cap, File(folder, "${shotId}_0.jpg"), meta))
        // Mit Blitz oder langer Belichtung würde eine Serie stören
        val single = (flash && !front) || exposed.second > 70_000_000L
        val end = SystemClock.uptimeMillis() + SERIES_MS
        while (!single && takes.size < SERIES) {
            val left = end - SystemClock.uptimeMillis()
            if (left < 100) break
            takes += try {
                withTimeoutOrNull(left) { take(cap, File(folder, "${shotId}_${takes.size}.jpg"), meta) }
            } catch (e: ImageCaptureException) {
                log("Serie", e)
                null
            } ?: break
        }
        val first = takes[0].pose
        val best = if (takes.size == 1) 0 else withContext(Dispatchers.Default) {
            try {
                val turns = takes.map { t -> t.pose?.let { p -> first?.let { turnBetween(it, p) } } ?: 0f }
                val (sharp, closed) = judge(takes.size, quick = true) { PhotoStore.half(takes[it].file) }
                bestShot(sharp, turns, zoom, closed)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                log("Schärfe", e)
                0
            }
        }
        return takes[best].file to (takes[best].pose ?: before)
    }

    private suspend fun take(cap: ImageCapture, file: File, meta: ImageCapture.Metadata): Take = suspendCancellableCoroutine { cont ->
        var pose: FloatArray? = null
        val options = ImageCapture.OutputFileOptions.Builder(file).setMetadata(meta).build()
        cap.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onCaptureStarted() {
                pose = poseAt(SystemClock.elapsedRealtimeNanos())
            }

            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                if (cont.isActive) cont.resume(Take(file, pose))
            }

            override fun onError(e: ImageCaptureException) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        })
    }

    /** RAW und JPEG gehen direkt in die Galerie; bearbeitet wird das JPEG. */
    private fun shootRaw(cap: ImageCapture, name: String, meta: ImageCapture.Metadata, before: FloatArray?, done: (Uri, FloatArray?) -> Unit, failed: (Exception) -> Unit) {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        fun options(type: String) = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver, images,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, type)
                put(MediaStore.MediaColumns.RELATIVE_PATH, PhotoStore.FOLDER)
            },
        )
        var pose = before
        val whole = HashSet<Boolean>()
        cap.takePicture(options("image/x-adobe-dng").build(), options("image/jpeg").setMetadata(meta).build(), ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onCaptureStarted() {
                pose = poseAt(SystemClock.elapsedRealtimeNanos()) ?: pose
            }

            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                whole += result.imageFormat == ImageFormat.RAW_SENSOR
                if (result.imageFormat == ImageFormat.RAW_SENSOR) return
                result.savedUri?.let { done(it, pose) } ?: failed(IllegalStateException("Foto ohne Adresse"))
            }

            override fun onError(e: ImageCaptureException) {
                // Was abgebrochen ist, liegt sonst als halbe Datei in der Galerie
                scope.launch(Dispatchers.Main) {
                    if (true !in whole) withContext(Dispatchers.IO) { PhotoStore.dropHalf(context, "$name.dng") }
                    // Das JPEG entsteht getrennt davon und ist vielleicht noch unterwegs
                    withTimeoutOrNull(JPEG_LATE_MS) { while (false !in whole) delay(100) }
                    if (false in whole) message = "Das Foto ist da, aber die RAW-Datei hat nicht geklappt." else {
                        failed(e)
                        delay(SHOT_TIMEOUT_MS)
                        if (false !in whole) withContext(Dispatchers.IO) { PhotoStore.dropHalf(context, "$name.jpg") }
                    }
                }
            }
        })
    }

    fun close() {
        pose.stop()
        session = null
        voice?.close()
        worker.execute {
            finder?.close()
            finder = null
            faceFinder?.close()
            faceFinder = null
            // Nicht mitten in einer Auswertung wegnehmen
            runBlocking {
                looking.withLock {
                    closed = true
                    reader?.close()
                    reader = null
                }
                erasing.withLock {
                    eraser?.close()
                    eraser = null
                }
            }
        }
        worker.shutdown()
    }

    /** Grobe Stichprobe reicht: jeder 12. Bildpunkt in beide Richtungen. */
    private fun ImageProxy.lightLevel(): LightLevel {
        val plane = planes[0]
        val buf = plane.buffer
        val columns = width / 12
        return LightLevel.measure(columns * (height / 12)) {
            val o = it / columns * 12 * plane.rowStride + it % columns * 12 * plane.pixelStride
            ((buf.get(o).toInt() and 255) shl 16) or ((buf.get(o + 1).toInt() and 255) shl 8) or (buf.get(o + 2).toInt() and 255)
        }
    }

    /** [step]: so vielfach verkleinert. */
    private fun ImageProxy.toRgb(mirrored: Boolean, step: Int = 1): RgbImage =
        planes[0].let { readRgb(it.buffer, width, height, it.rowStride, it.pixelStride, step, mirrored) }

    private fun log(what: String, e: Throwable) {
        Log.e(TAG, what, e)
        journal.add("Fehler", "$what: ${Journal.trace(e)}")
    }

    private companion object {
        const val TAG = "Blickwinkel"
        const val MIN_SEARCH_MS = 1100L
        const val STALE_MS = 60L

        /** So lange gilt der Fund aus dem normalen Blick, während das Ultraweit sucht. */
        const val NEAR_MS = 12_000L

        /** Belichtung und ISO zusammen darüber: zu dunkel fürs Ultraweit. */
        const val DIM_TIME = 25_000_000L
        const val DIM_ISO = 1000
        const val MAX_SCOUTS = 3

        /** Ab dieser Vergrößerung zeigt ein zweiter Blick mehr als der erste. */
        const val DISTANT = 2.2f

        /** Darüber wird auch das Teleobjektiv matschig. */
        const val MAX_SHARP = 8f
        const val MAX_SETTLE_MS = 700L
        /** Länger soll man auf das Foto nicht warten; der Zoom gilt dann trotzdem schon. */
        const val STEP_BACK_MS = 350L
        /** Galaxy S25: Hauptkamera und dreifaches Tele. */
        val STEPS = listOf(1f, 3f)
        /** Reicht, um einen Blick von 7 Grad nach oben ganz aufzurichten. Weitwinkel wirkt es damit auch weniger. */
        const val HOME = 1.1f
        const val ODD_MS = 2000L
        /** Eine Zoomfahrt dauert höchstens etwa 0,7 Sekunden. */
        const val SETTLE_MS = 1200L
        const val SHOT_TIMEOUT_MS = 8000L

        /** So groß sind die kleinen Bilder der Vorschläge, auch auf einem scharfen Bildschirm noch genau genug. */
        const val PICTURE_WIDTH = 150

        /** So lange darf der Nachtmodus mit allem Umschalten brauchen, und so lange braucht er, um sich auf Zoom und Licht einzustellen. */
        const val NIGHT_MS = 12_000L
        const val NIGHT_SETTLE_MS = 700L

        /** So lange bleibt die Kamera nach dem Verlassen des Suchers noch wach. */
        /** So lange darf die Kamera zum Aufwachen brauchen. */
        const val WAKE_MS = 5000L
        const val REST_MS = 12_000L
        const val CHECK_MS = 700L
        const val SERIES = 3

        /** Abstand zwischen zwei Blicken auf die Haltung. */
        const val TRACK_MS = 140L
        const val GLOW_MS = 450L
        /** So lange bleibt eine Ansage zur Haltung mindestens stehen. */
        const val CUE_MS = 600L

        /** So viele verschiedene Bilder sind nach „Shooting“ schon gewählt. */
        const val MOTION_PICKS = 4
        const val SOLO_FOLDER = "allein"
        const val JPEG_LATE_MS = 3000L
        /** Darunter wird es eng: Ein Foto braucht mit seiner Reihe und der Kopie in der Galerie bis zu 100 MB. */
        const val LITTLE_SPACE = 200_000_000L
        const val FEW_SPACE = 2_000_000_000L

        /** So lange gilt eine angetippte Stelle, bevor die App wieder von selbst sucht. */
        const val SPOT_MS = 6000L
        /** So weit darf sich das Handy dabei drehen. */
        const val SPOT_DEGREES = 15f
        /** Beim Antippen zählt dort beides, Schärfe und Helligkeit. */
        const val ON_SPOT = FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE

        /** So lange hält die Schärfe auf Menschen und Tieren, bevor sie ihnen wieder folgt. */
        const val ALIVE_MS = 2000L

        /** Mit „Weiter fotografieren“ kommen mehrere Fotos zusammen, bevor man sie ansieht. */
        const val SIGHTS = 20
        const val FULL = "Dein Handy ist voll. Unter „Aufräumen“ schaffst du Platz."
        const val NO_CAMERA = "Die Kamera startet nicht. Schließ andere Kamera-Apps und drück dann ab."
        const val CAREFUL = "Nach dem Absturz diesmal ohne Suche. Schließ die App ganz und öffne sie neu."
        const val PICK_SIDE = 1100

        /** So lange darf die Serie nach dem ersten Bild höchstens dauern. */
        const val SERIES_MS = 900L

        /** So viel hinkt das Vorschaubild dem Sensor ungefähr hinterher. */
        const val PREVIEW_DELAY_NANOS = 60_000_000L

        /** Ersatz ohne Bewegungssensor: Handy aufrecht. */
        val UPRIGHT = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
    }
}

/**
 * Mit welchem Zoom aufgenommen wird, damit beim Geraderücken ([cost]: so viel bleibt übrig) nichts vom Sucherbild verloren geht.
 * Nie so weit, dass eine andere Linse übernimmt ([steps]): Die sähe anders aus.
 */
internal fun stepBack(zoom: Float, cost: Float, steps: List<Float>, least: Float): Float {
    // Bei genau 1x schaut sicher die Hauptkamera, beim Tele ist die Grenze nicht so genau bekannt
    val floor = steps.lastOrNull { it <= zoom * 1.005f }?.let { if (it == 1f) it else it * 1.01f } ?: least
    val wider = maxOf(zoom * cost.coerceIn(MIN_ROOM, 1f), floor)
    return if (wider < zoom * 0.99f) wider else zoom
}

private const val MIN_ROOM = 0.8f

/** Hier warten Fotos, die nicht mehr in die Galerie passten. */
private const val RESCUE_FOLDER = "gerettet"

internal fun rescued(context: Context) = File(context.filesDir, RESCUE_FOLDER).listFiles { f -> f.extension == "jpg" && f.length() > 0 }?.size ?: 0
