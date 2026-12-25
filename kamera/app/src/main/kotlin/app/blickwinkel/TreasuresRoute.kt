package app.blickwinkel

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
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
import kotlinx.coroutines.withContext

/** Ohne erkanntes Ding heißt alles „weite Landschaft“, auch ein Sessel; dann lieber gar kein Name. */
internal fun titleOf(p: Proposal): String = p.find?.let { f -> f.name ?: f.motif.takeIf { it != Motif.HORIZON }?.let(::motifText) }.orEmpty()

/** Sucht in der ganzen Galerie nach Schätzen. [dig]: ein Foto durchsuchen, siehe [CameraEngine.treasure]. */
@Composable
fun TreasuresRoute(dig: suspend (Bitmap, Int) -> Pair<Proposal, Float>?, onOpen: (Uri) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var access by remember { mutableStateOf(Gallery.access(context)) }
    var photos by remember { mutableStateOf<List<Media>?>(null) }
    /** Alles schon Durchsuchte, auch ohne Fund. */
    var known by remember { mutableStateOf<Map<Uri, Treasure?>>(emptyMap()) }
    var searching by remember { mutableStateOf(false) }

    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { access = Gallery.access(context) }
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { access = Gallery.access(context) } }
    LaunchedEffect(access) {
        if (access == Gallery.Access.NONE) return@LaunchedEffect
        val all = Gallery.photos(context, Treasures.MIN_SIDE)
        known = withContext(Dispatchers.IO) { Treasures.load(context) }
        // Eigene Aufnahmen hat die App schon beim Fotografieren zugeschnitten. Gemischt, damit nicht erst hundertmal derselbe Tag kommt
        photos = all.filter { !it.own }.shuffled()
    }
    LaunchedEffect(searching, photos) {
        val all = photos ?: return@LaunchedEffect
        if (!searching) return@LaunchedEffect
        // Nur solange man zuschaut: Im Hintergrund würde es das Handy unbemerkt heiß machen
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                var worked = 0
                var failed = 0
                for (m in all) {
                    if (m.uri in known) continue
                    val side = runCatching { PhotoStore.longSide(context, m.uri) }.getOrDefault(0)
                    val found = if (side < Treasures.MIN_SIDE || Library.isImported(context, m.uri)) null else {
                        worked++
                        val photo = try {
                            PhotoStore.load(context, m.uri, 1600)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) { // beschädigt oder gerade gelöscht
                            null
                        }
                        // Genau so gerade, wie das Foto nachher im Editor steht, sonst verrutscht der Ausschnitt
                        val tilt = photo?.let { PhotoStore.guessTilt(it) }
                        val best = try {
                            photo?.let { dig(PhotoStore.level(it, tilt, Edit()), side) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // Ein einzelnes Problemfoto hält die Suche nicht auf; geht gar nichts, ist es nicht das Foto
                            if (++failed == 3) throw e
                            continue
                        }
                        failed = 0
                        best?.let { (p, worth) ->
                            tilt?.let { PhotoStore.rememberTilt(context, m.uri, it) }
                            Treasure(m.uri, m.time, worth, titleOf(p), Edit().with(p))
                        }
                    }
                    withContext(Dispatchers.IO) { Treasures.note(context, m.uri, found) }
                    known = known + (m.uri to found)
                    if (worked >= Treasures.BATCH) break
                }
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

    val here = remember(photos) { photos?.mapTo(HashSet()) { it.uri } }
    TreasuresScreen(
        // Was inzwischen gelöscht wurde, zählt nicht mehr
        TreasuresUi(access, here?.let { h -> Treasures.best(known.values.filter { it != null && it.uri in h }) }, here?.count { it in known } ?: 0, here?.size ?: 0, searching),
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
