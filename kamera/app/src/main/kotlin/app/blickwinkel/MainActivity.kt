package app.blickwinkel

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.blickwinkel.composer.Grid
import app.blickwinkel.composer.Phase
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Womit die App aufgehen soll: lange aufs App-Symbol gedrückt, oder Android fragt nach einer Kamera. */
enum class Door(val place: Place) { CAMERA(Place.CAMERA), SELFIE(Place.CAMERA), POSES(Place.POSES), SORT(Place.SORT) }

/** Aus einer anderen App geteilt: Bilder zum Bearbeiten, eins als Vorbild für eine Pose oder ein Video für „Beste Momente“. Oder nur ein Ziel: [door]. */
class Shared(val images: List<Uri>, val edit: Boolean, val film: Boolean = false, val door: Door? = null) {
    companion object {
        const val OPEN = "app.blickwinkel.OPEN"

        fun of(intent: Intent): Shared? {
            val door = when (intent.action) {
                MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA -> Door.CAMERA
                OPEN -> Door.entries.find { it.name == intent.getStringExtra("ziel") }
                else -> null
            }
            if (door != null) return Shared(emptyList(), false, door = door)
            val images = when (intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                Intent.ACTION_EDIT -> listOfNotNull(intent.data)
                else -> return null
            }
            val by = intent.component?.className.orEmpty()
            return if (images.isEmpty()) null else Shared(images, intent.action != Intent.ACTION_SEND || by.endsWith(".Bearbeiten"), by.endsWith(".Momente"))
        }
    }
}

/** Tasten, mit denen man auch ohne den Bildschirm auslöst. [shutter] gibt es nur, solange der Sucher offen ist; false = die Taste behält ihre übliche Wirkung. */
class Keys {
    var shutter: (() -> Boolean)? = null
    private var held = false

    /** Auch das Loslassen verschlucken, sonst erscheint trotzdem der Lautstärkeregler. */
    fun down(code: Int, repeats: Int): Boolean {
        if (code !in TRIGGERS) return false
        if (repeats > 0) return held
        held = shutter?.invoke() == true
        return held
    }

    fun up(code: Int): Boolean = code in TRIGGERS && held.also { held = false }

    private companion object {
        /** Bluetooth-Fernbedienungen für Selfies melden sich als Lautstärketaste. */
        val TRIGGERS = setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_CAMERA)
    }
}

class MainActivity : ComponentActivity() {
    /** Was andere Apps geteilt haben, der Reihe nach: Ein zweites bricht das erste nicht ab. */
    private val shared = mutableStateListOf<Shared>()
    private val keys = Keys()

    override fun onKeyDown(code: Int, event: KeyEvent) = keys.down(code, event.repeatCount) || super.onKeyDown(code, event)

    override fun onKeyUp(code: Int, event: KeyEvent) = keys.up(code) || super.onKeyUp(code, event)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    override fun onStop() {
        super.onStop()
        Starts.well(this)
        // Auch die Fotos von eben sollen nach einer neuen Nummerierung wiederzufinden sein
        lifecycleScope.launch(Dispatchers.IO) { Moving.remember(applicationContext) }
    }

    private fun take(intent: Intent?) {
        // Aus der Übersicht wieder geöffnet, liefert Android die alte Anfrage noch einmal
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        Shared.of(intent)?.let { shared += it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Journal(this).watchCrashes()
        Starts.begin(this)
        Moving.check(this)
        lifecycleScope.launch { delay(Starts.SURVIVED_MS); Starts.well(this@MainActivity) }
        // Nach dem Drehen oder Wiederherstellen nicht noch einmal
        if (savedInstanceState == null) take(intent)
        val black = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(black, black)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            BlickwinkelTheme { Root(shared.firstOrNull(), keys) { shared.removeAt(0) } }
        }
    }
}

@Composable
private fun Root(shared: Shared?, keys: Keys, onShared: () -> Unit) {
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
        granted -> CameraRoute(shared, keys, onShared)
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

/** Das nächste Vorbild nach [now], am liebsten eins, das noch nicht in [done] ist. */
internal fun after(now: Template, all: List<Template>, done: Set<String>): Template? {
    val i = all.indexOfFirst { it.id == now.id }
    val rest = all.drop(i + 1) + all.take(maxOf(i, 0))
    return rest.firstOrNull { it.id !in done } ?: rest.firstOrNull()
}

/** Ein geöffnetes Foto. [fresh]: eben erst entstanden, dann zeigt es sich zuerst als Abzug statt im Editor. */
private class Opened(val uri: Uri, val fresh: Boolean = false)

/** Seiten, die über der Kamera aufgehen. */
private enum class Page { SETTINGS, HELP, LICENSES, LIGHT, CHECK }

@Composable
private fun CameraRoute(shared: Shared?, keys: Keys, onShared: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val androidView = LocalView.current
    val scope = rememberCoroutineScope()
    val engine = remember { CameraEngine(context.applicationContext, scope) }
    var open by remember { mutableStateOf<Opened?>(null) }
    // Hier gemerkt, damit man nach dem Ansehen eines Fundes wieder bei den Schätzen landet
    var digging by remember { mutableStateOf(false) }
    // Genauso bei den besten Momenten aus einem Video. Übersteht auch, dass Android die App beim Filmen aufräumt
    var filming by rememberSaveable { mutableStateOf(false) }
    // Und bei den Ausflügen
    var trips by rememberSaveable { mutableStateOf(false) }
    // Und bei den Aufträgen
    var tasks by rememberSaveable { mutableStateOf(false) }
    val missions = remember { MissionWatch(context.applicationContext, engine::sees) }
    val hunt = remember { MomentHunt(context.applicationContext, scope, engine::moments) }
    // Beim Filmen für „Langzeit“ ist eine andere Kamera-App vorn. Räumt Android derweil auf, geht es danach trotzdem hier weiter
    var long by rememberSaveable { mutableStateOf(false) }
    // Und für „Bewegungsbild“
    var moves by rememberSaveable { mutableStateOf(false) }
    // Und für „Lebendes Foto“
    var living by rememberSaveable { mutableStateOf(false) }
    var short by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(engine) { onDispose { engine.close() } }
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
    var rebind by remember { mutableIntStateOf(0) }
    /** Die Selfie-Kamera kam mit dem Vorbild und geht auch wieder mit ihm. */
    var lent by remember { mutableStateOf<Boolean?>(null) }
    fun styleKey(near: Boolean) = if (near) "ghostnah" else "ghost"
    var cutting by remember { mutableStateOf(false) }
    var own by remember { mutableStateOf<List<Template>>(emptyList()) }
    val templates = remember { Templates.builtIn(context) }
    var marked by remember { mutableStateOf(prefs.getString(MARKED, null)?.split(' ').orEmpty().toSet()) }
    fun mark(id: String) {
        marked = if (id in marked) marked - id else marked + id
        prefs.edit().putString(MARKED, marked.joinToString(" ").ifEmpty { null }).apply()
    }
    // Zählt hoch, wenn aus einer anderen App Fotos dazugekommen sind
    var arrivals by remember { mutableIntStateOf(0) }
    var grid by remember { mutableStateOf(Grid.entries.find { it.name == prefs.getString("grid", null) } ?: Grid.GOLDEN) }
    var place by rememberSaveable { mutableStateOf(Place.CAMERA) }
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
    var onward by remember { mutableStateOf(prefs.getBoolean("onward", false)) }
    var timer by remember { mutableIntStateOf(prefs.getInt("timer", 0)) }
    // So viele Sekunden fehlen noch bis zum Foto; 0 = der Timer läuft nicht
    var count by remember { mutableIntStateOf(0) }
    var counting by remember { mutableStateOf<Job?>(null) }
    fun take() {
        // Die Bestätigung in der Hand nur, wenn wirklich eins entsteht
        if (engine.shoot { if (onward) engine.restart() else open = Opened(it, fresh = true) }) androidView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }
    fun stopCounting() {
        counting?.cancel()
        counting = null
        count = 0
        engine.hold(false)
    }
    /** Auslöser gedrückt, auf dem Bildschirm oder mit der Lautstärketaste. Mit Timer startet er erst das Zählen, ein zweiter Druck bricht ab. */
    fun press() {
        if (counting != null) return stopCounting()
        // Sind beide Hände auf dem Vorbild, lehnt das Handy irgendwo, und man muss erst hinkommen
        // (steht man schon richtig, kommt der Druck von einer Fernbedienung)
        val wait = if (timer == 0 && engine.front && engine.template?.both == true && engine.match?.ready != true) BOTH_SECONDS else timer
        if (wait == 0 || engine.capturing) return take()
        engine.hold(true, wait)
        counting = scope.launch {
            // Aus ein paar Metern hört man besser, als man liest. Ist der Medienton leise, bleibt es still
            val tones = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 90) }.getOrNull()
            try {
                for (n in wait downTo 1) {
                    count = n
                    androidView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    tones?.startTone(ToneGenerator.TONE_PROP_BEEP, 130)
                    delay(1000)
                }
                // Der hohe Ton heißt: jetzt
                tones?.startTone(ToneGenerator.TONE_PROP_BEEP2, 300)
                take()
                counting = null
                stopCounting()
                delay(400)
            } finally {
                tones?.release()
            }
        }
    }
    fun go(to: Place) {
        if (to == Place.CAMERA) {
            scope.launch { engine.showLast(Library.last(context)) }
            engine.restart()
        }
        place = to
    }

    LaunchedEffect(engine, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            engine.pose.displayRotation = androidView.display?.rotation ?: 0
            engine.pose.start()
            engine.wake()
            try {
                awaitCancellation()
            } finally {
                stopCounting()
                engine.pose.stop()
                engine.stopSolo()
            }
        }
    }
    // Im geteilten Bildschirm dreht sich das Fenster, ohne dass die App es verlässt
    val turned = LocalConfiguration.current
    LaunchedEffect(turned) { engine.pose.displayRotation = androidView.display?.rotation ?: 0 }
    suspend fun sample(t: Template): Bitmap? = thumbs[t.id] ?: Templates.photo(context, t)?.let { b -> Bitmap.createScaledBitmap(b, 360, 480, true) }?.also { thumbs.put(t.id, it) }

    fun useTemplate(t: Template) {
        scope.launch {
            val s = Templates.stencil(context, t) ?: return@launch
            val style = GhostStyle.entries.find { it.name == prefs.getString(styleKey(t.near), null) } ?: if (t.near) GhostStyle.PHOTO else GhostStyle.PERSON
            // Mitten in der Aufnahme ließe sich die Kamera nicht wechseln
            snapshotFlow { engine.capturing }.first { !it }
            val before = engine.template
            engine.useTemplate(t)
            // Ausgeblendet oder ganz verdeckt soll kein neues Vorbild anfangen
            ghost = Ghost(t.title, t.setup, s.photo.asImageBitmap(), s.person?.asImageBitmap(), s.outline?.asImageBitmap(), style, prefs.getFloat("strength", 0.5f).coerceIn(0.25f, 0.75f), near = t.near, id = t.id, tip = t.tip, both = t.both, mirror = t.mirror)
            // Porträts hält man selbst. Wer die Kamera danach von Hand wechselt, behält sie auch beim nächsten Vorbild derselben Art
            if (before == null) lent = null
            val front = engine.front
            if (before?.selfie != t.selfie && front != t.selfie && engine.flipCamera()) {
                if (lent == null) lent = front
                rebind++
            }
            place = Place.CAMERA
        }
    }

    fun changeGhost(g: Ghost?) {
        if (engine.capturing) return
        if (g == null) {
            engine.useTemplate(null)
            if (lent == !engine.front && engine.flipCamera()) rebind++
            lent = null
        } else {
            if (g.flip != ghost?.flip) engine.useTemplate(engine.template, g.flip)
            prefs.edit().putString(styleKey(g.near), g.style.name).putFloat("strength", g.strength).apply()
        }
        ghost = g
    }

    /** Eins: gleich über die Kamera damit. Mehrere auf einmal kommen in die Sammlung unter „Posen“. */
    fun addTemplates(uris: List<Uri>) {
        if (cutting || uris.isEmpty()) return
        cutting = true
        page = null
        place = Place.POSES
        scope.launch {
            try {
                var failed = 0
                for (uri in uris) try {
                    // Antwortet die andere App nicht, darf das Hereinholen nicht für immer klemmen
                    val load = scope.async(Dispatchers.IO) { runCatching { Templates.add(context, uri, engine.files) } }
                    val t = withTimeoutOrNull(30_000) { load.await() }?.getOrThrow() ?: run {
                        // Kommt es doch noch an, soll es auch zu sehen sein
                        scope.launch { load.join(); own = withContext(Dispatchers.IO) { Templates.own(context) } }
                        error("keine Antwort")
                    }
                    own = withContext(Dispatchers.IO) { Templates.own(context) }
                    if (uris.size == 1) useTemplate(t)
                } catch (e: Throwable) { // auch ein zu großes Bild
                    if (e is CancellationException) throw e
                    failed++
                }
                if (failed > 0) Toast.makeText(context, if (uris.size == 1) "Das Bild ließ sich nicht öffnen." else "Nicht alle Bilder ließen sich öffnen.", Toast.LENGTH_LONG).show()
            } finally {
                cutting = false
            }
        }
    }
    // Ein zweites geteiltes Bild wartet, bis das erste fertig ist
    LaunchedEffect(shared, cutting) {
        val s = shared ?: return@LaunchedEffect
        if (cutting) return@LaunchedEffect
        open = null
        engine.stopSolo()
        if (s.door != null) {
            page = null
            long = false
            moves = false
            living = false
            short = false
            digging = false
            trips = false
            tasks = false
            filming = false
            hunt.stop()
            if (s.door.place == Place.CAMERA && ghost != null) changeGhost(null)
            go(s.door.place)
            if (engine.front != (s.door == Door.SELFIE) && s.door.place == Place.CAMERA && engine.flipCamera()) rebind++
        } else if (s.film) {
            page = null
            long = false
            moves = false
            living = false
            short = false
            digging = false
            trips = false
            tasks = false
            place = Place.PHOTOS
            filming = true
            hunt.start(s.images[0])
        } else if (s.edit) {
            page = null
            long = false
            moves = false
            living = false
            short = false
            digging = false
            trips = false
            tasks = false
            filming = false
            hunt.stop()
            place = Place.PHOTOS
            val all = s.images.mapNotNull { uri ->
                try {
                    // Antwortet die andere App nicht, sollen die nächsten Bilder trotzdem drankommen
                    val load = scope.async(Dispatchers.IO) { runCatching { Library.adopt(context, uri) } }
                    withTimeoutOrNull(60_000) { load.await() }?.getOrThrow()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) { // auch ein zu großes Bild
                    null
                }
            }
            if (all.size < s.images.size) Toast.makeText(context, if (s.images.size == 1) "Das Bild ließ sich nicht öffnen." else "Nicht alle Bilder ließen sich öffnen.", Toast.LENGTH_LONG).show()
            arrivals++
            if (all.size == 1) open = Opened(all[0])
        } else {
            filming = false
            digging = false
            trips = false
            tasks = false
            hunt.stop()
            long = false
            moves = false
            living = false
            short = false
            addTemplates(s.images.take(1))
        }
        onShared()
    }
    // Der Rundumblick legt das Vorbild weg
    LaunchedEffect(engine.template) { if (engine.template == null) ghost = null }
    LaunchedEffect(engine) { own = withContext(Dispatchers.IO) { Templates.own(context) } }
    LaunchedEffect(engine) { engine.recover(); if (!Starts.careful) Library.sweep(context) }
    LaunchedEffect(engine) {
        engine.ultra = prefs.getBoolean("ultra", false)
        if (!prefs.getBoolean("auto", true)) engine.changeAuto(false)
    }
    LaunchedEffect(engine) { engine.changeNight(prefs.getBoolean("night", false)) }
    LaunchedEffect(engine) { engine.showLast(Library.last(context)) }
    val opened = open
    if (opened != null) {
        fun close() {
            open = null
            Errands.run(context, say = { c, t -> Errands.toast(c, t) }) { if (Library.settled(context)) null else "Dein Handy ist voll. Die letzte Bearbeitung ließ sich nicht merken." }
            // Vielleicht wurde das Foto gerade gelöscht
            scope.launch { engine.showLast(Library.last(context)) }
            engine.restart()
        }
        // Gleich weiter mit der nächsten Pose derselben Art, am liebsten einer, die noch fehlt
        val now = engine.template?.takeIf { opened.fresh && place == Place.CAMERA }
        val following by produceState<Template?>(null, opened, own) { value = now?.let { t -> after(t, (own + templates).filter(t::like), Library.posed(context)) } }
        ResultRoute(opened.uri, engine.frozen?.asAndroidBitmap(), { photo, format -> engine.propose(photo, format, opened.uri) }, engine::layers, engine::like, engine::erase, engine::hunt, engine::bystanders, if (!opened.fresh) null else if (place == Place.CAMERA) "Zur Kamera" else "Zurück", following?.let { t -> { close(); useTemplate(t) } }, onBack = ::close)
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
                        open = engine.keepPicks(chosen).firstOrNull()?.let { Opened(it, fresh = true) }
                        if (chosen.size > 1) Toast.makeText(context, if (chosen.size == 2) "Das andere findest du unter „Fotos“" else "Die anderen findest du unter „Fotos“", Toast.LENGTH_LONG).show()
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
    if (long) {
        BackHandler { long = false }
        LongRoute(onDone = {
            // Aus dem Video kennt niemand die Lage des Handys
            PhotoStore.learnTilt(context, it)
            long = false
            open = Opened(it, fresh = true)
        }) { long = false }
        return
    }
    if (moves) {
        BackHandler { moves = false }
        MotionRoute(onDone = {
            PhotoStore.learnTilt(context, it)
            moves = false
            open = Opened(it, fresh = true)
        }) { moves = false }
        return
    }
    if (living) {
        BackHandler { living = false }
        LivingRoute { living = false }
        return
    }
    if (short) {
        BackHandler { short = false }
        ShortRoute(engine::critic) { short = false }
        return
    }
    when (page) {
        Page.SETTINGS -> {
            BackHandler { page = null }
            val journal = remember { Journal(context) }
            var reach by remember { mutableStateOf(Likes.reach(context)) }
            var habit by remember { mutableStateOf(Likes.habit(context)) }
            var flair by remember { mutableStateOf(Likes.flair(context)) }
            var ultra by remember { mutableStateOf(engine.ultra) }
            var securing by remember { mutableStateOf<String?>(null) }
            val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { to ->
                if (to != null) {
                    securing = "Sichert"
                    Errands.run(context, { securing = null }) { Backup.save(context.applicationContext, to) }
                }
            }
            val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { from ->
                if (from != null) {
                    securing = "Liest ein"
                    Errands.run(context, { securing = null }) {
                        Errands.attempt("Das Einlesen hat nicht geklappt. Ist noch Platz auf dem Handy?") {
                            Backup.load(context.applicationContext, from).also {
                                Likes.apply(context)
                                // Damit überall gleich gilt, was dazugekommen ist
                                (context as? android.app.Activity)?.takeIf { !it.isDestroyed }?.recreate()
                            }
                        }
                    }
                }
            }
            fun choose(read: Boolean) = if (read) restore.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) else backup.launch("Blickwinkel-Sicherung-${LocalDate.now()}.zip")
            var reading by rememberSaveable { mutableStateOf(false) }
            val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                if (Gallery.access(context) == Gallery.Access.ALL) choose(reading)
                else Errands.toast(context, "Erlaube erst alle Fotos: Handy-Einstellungen, Apps, Blickwinkel.")
            }
            /** Ohne Zugriff auf alle Fotos zeigt Android alte Aufnahmen nach einer Neuinstallation nicht, und nichts fände sein Foto. */
            fun secure(read: Boolean) {
                reading = read
                if (Gallery.access(context) == Gallery.Access.ALL) choose(read) else allow.launch(Gallery.permissions)
            }
            SettingsScreen(
                engine.auto, ::changeAuto, grid, ::changeGrid, onward, { onward = it; prefs.edit().putBoolean("onward", it).apply() }, versionOf(context), remember { journal.summary() },
                reach, { reach = it; Likes.set(context, it) }, habit, { Likes.forget(context); habit = Likes.habit(context) },
                ultra, { ultra = it; engine.ultra = it; prefs.edit().putBoolean("ultra", it).apply() },
                onButton = { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) } },
                onHelp = { page = Page.HELP },
                onReport = { shareReport(context, journal) },
                onLicenses = { page = Page.LICENSES },
                onBack = { page = null },
                onSave = { secure(false) },
                onRead = { secure(true) },
                working = securing,
                onCheck = { page = Page.CHECK },
                flair = flair, onForgetFlair = { Likes.forgetFlair(context); flair = Likes.flair(context) },
            )
            return
        }
        Page.HELP -> {
            BackHandler { page = Page.SETTINGS }
            IntroScreen("Verstanden") { page = Page.SETTINGS }
            return
        }
        Page.CHECK -> {
            BackHandler { page = Page.SETTINGS }
            val journal = remember { Journal(context) }
            var turn by remember { mutableIntStateOf(0) }
            val all by produceState<List<Finding>?>(null, turn) {
                value = null
                value = Check.run(context, engine.eye, engine.files) { engine.brain() }.also { journal.add("Selbsttest", Check.line(it)) }
            }
            CheckScreen(all, { turn++ }, { shareReport(context, journal) }) { page = Page.SETTINGS }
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
        if (digging) TreasuresRoute(engine::glance, engine::treasure, engine::view, engine::fit, engine::piece, { open = Opened(it) }) { digging = false }
        else if (filming) MomentsRoute(hunt, { open = Opened(it, fresh = true) }) { filming = false }
        else if (trips) OutingsRoute(engine::highlights, engine::fit) { trips = false }
        else if (tasks) MissionsRoute(missions, { open = Opened(it) }, { tasks = false; go(Place.CAMERA) }) { tasks = false }
        else key(arrivals) { LibraryRoute(engine::piece, engine::fit, engine::layers, shared?.edit == true, { open = Opened(it) }, { digging = true }, { filming = true }, { trips = true }, missions, { tasks = true }, ::go, { moves = true }, { living = true }) { short = true } }
        return
    }

    if (place == Place.POSES) {
        BackHandler { go(Place.CAMERA) }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(12), ::addTemplates)
        val done by produceState(emptySet<String>()) { value = Library.posed(context) }
        PosesScreen(
            templates, own, ::sample, cutting,
            onPick = ::useTemplate,
            onImport = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onDelete = { t ->
                if (engine.template?.id == t.id) changeGhost(null)
                if (t.id in marked) mark(t.id)
                scope.launch { own = withContext(Dispatchers.IO) { Templates.remove(context, t); Templates.own(context) } }
            },
            onMotion = { place = Place.CAMERA; changeGhost(null); engine.startMotion() },
            go = ::go,
            marked = marked, done = done, onMark = { mark(it.id) },
        )
        return
    }

    DisposableEffect(engine) {
        engine.watching = true
        // Während einer Sitzung ohne Helfer regeln die Tasten weiter die Lautstärke der Ansagen
        keys.shutter = { (engine.solo == null).also { if (it) press() } }
        onDispose {
            keys.shutter = null
            stopCounting()
            engine.watching = false
            engine.leave()
        }
    }
    // Läuft im Takt des Bildschirms, nur solange die Kamera sichtbar ist
    LaunchedEffect(engine) { while (true) withFrameNanos { engine.frame() } }
    val thumb by produceState<ImageBitmap?>(null, engine.lastPhoto) {
        value = engine.lastPhoto?.let { runCatching { Darkroom.open(context, it, 256).render(Library.edit(context, it), border = false).asImageBitmap() }.getOrNull() }
    }
    val near = remember(ghost?.near, own) { ghost?.let { g -> own + templates.filter { it.near == g.near } }.orEmpty() }
    // Zum Leuchten gehört auch die Helligkeit; danach gilt wieder die eingestellte
    DisposableEffect(engine.glow) {
        fun shine(v: Float) = (context as? android.app.Activity)?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = v } }
        if (engine.glow) shine(1f)
        // Auch wenn gleich darauf das Ergebnis aufgeht und es den Sucher nicht mehr gibt
        onDispose { shine(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    }
    CameraScreen(
        CameraUi(engine.view, engine.motif, engine.zoomRange, engine.auto, engine.flash, engine.capturing, engine.choices, engine.chosen, thumb, engine.frozen, engine.format, engine.front, engine.pro, engine.limits, engine.tip, engine.motifName, engine.tourView, engine.lines, engine.heart, grid, ghost, near, marked, engine.glow, engine.match, engine.solo, timer, count, engine.wish, engine.tighter != null, engine.looser != null, engine.night, engine.gathering, engine.fitting.takeIf { engine.eye != CameraEngine.Eye.SIMPLE && engine.template?.let { it.near && it.portrait != null } == true }, engine.spot),
        remember(engine) {
            CameraActions(
                shoot = ::press,
                choose = engine::choose,
                size = engine::changeSize,
                zoom = engine::zoomTo,
                fit = engine::fitZoom,
                flash = engine::toggleFlash,
                focus = { x, y -> engine.tapFocus(x, y) },
                bright = engine::brighten,
                ownFrame = engine::lockOwn,
                adjust = engine::adjust,
                format = engine::changeFormat,
                flipCamera = { if (engine.flipCamera()) rebind++ },
                pro = { if (engine.changePro(it)) rebind++ },
                tour = engine::toggleTour,
                grid = ::changeGrid,
                search = engine::searchNow,
                auto = ::changeAuto,
                wish = engine::changeWish,
                settings = { page = Page.SETTINGS },
                gold = { goldText(Instant.now(), city) },
                light = { page = Page.LIGHT },
                go = ::go,
                ghost = ::changeGhost,
                pose = ::useTemplate,
                mark = ::mark,
                sample = ::sample,
                motion = { changeGhost(null); engine.startMotion() },
                solo = { if (engine.solo == null) engine.startSolo() else engine.stopSolo() },
                night = { engine.changeNight(it); prefs.edit().putBoolean("night", it).apply() },
                timer = { timer = it; prefs.edit().putInt("timer", it).apply() },
                long = { long = true },
                moves = { moves = true },
                // Mit „Weiter fotografieren“ hat man es noch gar nicht fertig gesehen
                last = { engine.lastPhoto?.let { open = Opened(it, fresh = Library.isNew(context, it) && !Library.isImported(context, it)) } ?: go(Place.PHOTOS) },
            )
        },
    ) {
        val pv = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
        AndroidView({ pv }, Modifier.fillMaxSize())
        LaunchedEffect(pv, rebind) { engine.bind(owner, pv) }
    }
}

private fun versionOf(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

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

private fun shareReport(context: Context, journal: Journal) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, journal.report(versionOf(context)))
    context.startActivity(Intent.createChooser(send, null))
}
