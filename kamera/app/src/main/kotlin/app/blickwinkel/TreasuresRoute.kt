package app.blickwinkel

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.blickwinkel.composer.Motif
import app.blickwinkel.composer.Proposal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Ohne erkanntes Ding heißt alles „weite Landschaft“, auch ein Sessel; dann lieber gar kein Name. */
internal fun titleOf(p: Proposal): String = p.find?.let { f -> f.name ?: f.motif.takeIf { it != Motif.HORIZON }?.let(::motifText) }.orEmpty()

/** Dreimal hintereinander ein Fehler: Dann liegt es nicht am Foto. Klappt danach wieder eins, lag es am Foto, und das kommt nicht noch mal dran. */
private class Luck(private val drop: (List<Media>) -> Unit) {
    private val odd = mutableListOf<Media>()
    fun bad(m: Media, e: Exception) {
        odd += m
        if (odd.size >= 3) throw e
    }
    fun good() {
        if (odd.isNotEmpty()) drop(odd.toList())
        odd.clear()
    }
}

/** Sucht in der ganzen Galerie nach Schätzen. [glance]: ein Vorschaubild kurz ansehen, null = lohnt nicht; [dig]: ein Foto gründlich durchsuchen, siehe [CameraEngine.treasure]. */
@Composable
fun TreasuresRoute(glance: suspend (Bitmap) -> Float?, dig: suspend (Bitmap, Int) -> Pair<Proposal, Float>?, onOpen: (Uri) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var access by remember { mutableStateOf(Gallery.access(context)) }
    var photos by remember { mutableStateOf<List<Media>?>(null) }
    /** Alles schon Durchsuchte, auch ohne Fund. */
    var known by remember { mutableStateOf<Map<Uri, Treasure?>>(emptyMap()) }
    /** Kurz angesehen und gut genug, um gründlich zu suchen. */
    var glances by remember { mutableStateOf<Map<Uri, Float>>(emptyMap()) }
    var searching by remember { mutableStateOf(false) }

    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { access = Gallery.access(context) }
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { access = Gallery.access(context) } }
    LaunchedEffect(access) {
        if (access == Gallery.Access.NONE) return@LaunchedEffect
        val all = Gallery.photos(context, Treasures.MIN_SIDE)
        val memory = withContext(Dispatchers.IO) { Treasures.load(context) }
        known = memory.found
        glances = memory.glances
        // Eigene Aufnahmen hat die App schon beim Fotografieren zugeschnitten. Gemischt, damit nicht erst hundertmal derselbe Tag kommt
        photos = all.filter { !it.own }.shuffled()
    }
    LaunchedEffect(searching, photos) {
        val all = photos ?: return@LaunchedEffect
        if (!searching) return@LaunchedEffect
        // Nur solange man zuschaut: Im Hintergrund würde es das Handy unbemerkt heiß machen
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                // Nach „Anhalten“ schreibt niemand mehr etwas, sonst gälte das gerade offene Foto für immer als leer
                fun note(all: List<Media>, found: Treasure? = null) {
                    ensureActive()
                    all.forEach { Treasures.note(context, it.uri, found) }
                    known = known + all.map { it.uri to found }
                    glances = glances - all.mapTo(HashSet()) { it.uri }
                }
                val looks = Luck { note(it) }
                val digs = Luck { note(it) }
                // Lesen geht nebeneinander, aber nicht beliebig viel auf einmal
                val reading = Dispatchers.IO.limitedParallelism(6)
                val power = context.getSystemService(PowerManager::class.java)
                val cool = Dig(all, Treasures.Memory(known, glances)).run(
                    look = { batch ->
                        val (old, new) = batch.partition { Library.isImported(context, it.uri) }
                        note(old)
                        val small = coroutineScope {
                            new.map { m -> async(reading) { m to (runCatching { Print.thumbnail(context, m.uri) }.getOrNull() ?: runCatching { PhotoStore.load(context, m.uri, 512) }.getOrNull()) } }
                        }
                        small.associate { job ->
                            val (m, b) = job.await()
                            val worth = try {
                                b?.let { glance(it) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                looks.bad(m, e)
                                return@associate m to null
                            }
                            if (b != null) looks.good()
                            if (worth == null) note(listOf(m)) else {
                                ensureActive()
                                Treasures.glanced(context, m.uri, worth)
                                glances = glances + (m.uri to worth)
                            }
                            m to worth
                        }
                    },
                    search = { m ->
                        // Inzwischen selbst geöffnet und vielleicht schon bearbeitet: Finger weg
                        if (Library.isImported(context, m.uri)) null.also { note(listOf(m)) } else try {
                            val side = PhotoStore.longSide(context, m.uri)
                            val photo = if (side < Treasures.MIN_SIDE) null else try {
                                PhotoStore.load(context, m.uri, 1600)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) { // beschädigt oder gerade gelöscht
                                null
                            }
                            // Genau so gerade, wie das Foto nachher im Editor steht, sonst verrutscht der Ausschnitt
                            val tilt = photo?.let { PhotoStore.guessTilt(it) }
                            val best = photo?.let { dig(PhotoStore.level(it, tilt, Edit()), side) }
                            ensureActive()
                            val found = best?.let { (p, worth) ->
                                tilt?.let { PhotoStore.rememberTilt(context, m.uri, it) }
                                Treasure(m.uri, m.time, worth, titleOf(p), Edit().with(p))
                            }
                            if (photo != null) digs.good()
                            note(listOf(m), found)
                            found != null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            digs.bad(m, e)
                            null
                        }
                    },
                    skip = { note(it) },
                    hot = { power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE },
                )
                if (cool) listOf(looks, digs).forEach { it.good() }
                if (!cool) Toast.makeText(context, "Dein Handy ist warm geworden. Lass es kurz abkühlen und such dann weiter.", Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "Die Suche hat nicht geklappt. Versuch es noch mal.", Toast.LENGTH_LONG).show()
            } catch (e: OutOfMemoryError) {
                Toast.makeText(context, "Dafür reicht der Arbeitsspeicher gerade nicht.", Toast.LENGTH_LONG).show()
            }
            searching = false
        }
    }

    val here = remember(photos) { photos?.associate { it.uri to it.dated } }
    TreasuresScreen(
        // Was inzwischen gelöscht wurde, zählt nicht mehr
        TreasuresUi(access, here?.let { h -> Treasures.best(known.values.filter { it != null && it.uri in h }) { h[it] == true } }, here?.keys?.count { it in known || it in glances } ?: 0, here?.size ?: 0, searching, here?.keys?.count { it in glances } ?: 0),
        view = { t ->
            try {
                val room = Darkroom.open(context, t.uri, 1000)
                val (whole, crop) = room.whole(t.edit)
                TreasureView(room.render(t.edit, border = false), withContext(Dispatchers.Default) { Bitmap.createScaledBitmap(whole, 240, (240 * whole.height / whole.width).coerceAtLeast(1), true) }, crop)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        },
        onOpen = { t ->
            // Beim zweiten Öffnen bleibt, was man inzwischen selbst daran geändert hat
            if (!Library.isImported(context, t.uri)) {
                Library.import(context, t.uri)
                Library.saveEdit(context, t.uri, t.edit)
                Library.chosen(context, t.uri)
            }
            searching = false
            onOpen(t.uri)
        },
        onHide = { t ->
            Treasures.note(context, t.uri, null)
            known = known + (t.uri to null)
        },
        onSearch = { searching = it },
        onAllow = { allow.launch(Gallery.permissions) },
        onSettings = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) },
        onBack = onBack,
    )
}
