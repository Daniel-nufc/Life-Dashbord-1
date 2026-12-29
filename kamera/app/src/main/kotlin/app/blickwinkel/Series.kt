package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.blickwinkel.composer.Feed
import app.blickwinkel.composer.Knob
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mood
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Welche Stimmung das Foto hat; was die KI schon erkannt hat, gilt. */
internal suspend fun moodOf(room: Darkroom, e: Edit): Mood = e.mood ?: Look.traits(PhotoStore.rgb(room.base(e).within(800))).mood

/** Dieselbe Bearbeitung mit dem Look für alle ([look] = null: jedes behält seinen) und etwas heller oder dunkler. */
internal fun Edit.inSeries(look: Pair<Look, Float>?, light: Float): Edit {
    val e = if (look == null) this else use(look.first, look.second)
    return if (light == 0f) e else e.copy(tune = e.tune.with(Knob.EXPOSURE, e.tune[Knob.EXPOSURE] + light))
}

/**
 * So geht ein Foto in etwas Gemeinsames ein. Nie bearbeitete, etwa die aus einem Ausflug, bekommen dafür „Auto“: Sonst käme der Beitrag
 * ganz ohne Filter heraus. Das gilt nur dort, unter „Fotos“ bleibt es, wie es ist. Ein selbst gewähltes Original bleibt eins.
 */
internal fun shared(context: Context, uri: Uri): Edit = Library.edit(context, uri).let { if (Library.isPlain(context, uri)) it.use(Look.AUTO, 0.9f) else it }

/** Filter, die zu Fotos mit diesen Stimmungen passen; „Auto“ steht vorn, das Original ganz hinten. */
internal fun looksOf(moods: List<Mood>): List<Pair<Look, Float>> = Feed.looks(moods).filter { it.first != Look.ORIGINAL } + (Look.ORIGINAL to 1f)

/** Öffnen, speichern, melden. In Tests ausgetauscht. */
class SeriesTools(
    val open: suspend (Context, Uri, Int) -> Darkroom = { c, uri, side -> Darkroom.open(c, uri, side) },
    val save: suspend (Context, Bitmap) -> Uri = { c, b -> PhotoStore.save(c, b) },
    val say: (Context, String) -> Unit = { c, text -> Toast.makeText(c, text, Toast.LENGTH_LONG).show() },
)

/**
 * Mehrere Fotos, die zusammen gezeigt werden, im Feed oder in einem Beitrag: ein Look für alle und auf Wunsch gleich hell.
 * Ihre Bearbeitung unter „Fotos“ bleibt unberührt, nur die gespeicherten Kopien tragen den gemeinsamen Look.
 */
class Series(private val context: Context, private val scope: CoroutineScope, val shots: List<Shot>, private val tools: SeriesTools, private val out: Delivery, stamp: Boolean = true) {
    // Wo zugeschnitten wird, bliebe vom Datum in der Ecke nur ein halbes
    private val edits = shots.map { s -> shared(context, s.uri).let { if (stamp) it else it.copy(stamp = false) } }
    /** Ein Foto entwickelt immer nur einer: Seine Zwischenstände gehören zu genau einem Look. */
    private val desk = Mutex()
    private var rooms by mutableStateOf<List<Darkroom>?>(null)
    private var light = shots.map { 0f }
    /** Wofür [images] und [light] schon stimmen: Solange noch entwickelt wird, lässt sich nichts speichern. */
    private var shown by mutableStateOf<Any?>(null)

    var look by mutableStateOf<Look?>(null)
        private set
    var even by mutableStateOf(false)
        private set
    /** Filter, die zu diesen Fotos passen. */
    var looks by mutableStateOf(listOf(Look.AUTO to 0.9f))
        private set
    /** Fertig entwickelt, noch ohne Rahmen; null = kommt gleich. */
    var images by mutableStateOf<List<Bitmap?>>(shots.map { null })
        private set
    /** Was gerade läuft; null = alles steht bereit. */
    val busy get() = out.working ?: if (shown == wanted) null else "Einen Moment"

    private val chosen get() = look?.let { l -> looks.find { it.first == l } ?: (l to 0.9f) }
    internal val wanted get() = chosen to even
    internal val loaded get() = rooms != null

    fun change(look: Look?) { if (!out.busy) this.look = look }
    fun change(even: Boolean) { if (!out.busy) this.even = even }

    /** false = eins der Fotos gibt es nicht mehr. */
    internal suspend fun load(side: Int): Boolean {
        val all = try {
            // Alle bleiben offen liegen: Bei vielen wird ein enger Ausschnitt darum hier nicht ganz so scharf, gespeichert schon
            val most = if (shots.size > 5) 1600 else 2400
            shots.mapIndexed { i, s -> currentCoroutineContext().ensureActive(); tools.open(context, s.uri, edits[i].side(side, most)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            tools.say(context, "Eins dieser Fotos lässt sich nicht mehr öffnen.")
            return false
        } catch (e: OutOfMemoryError) {
            tools.say(context, Errands.NO_MEMORY)
            return false
        }
        rooms = all
        looks = withContext(Dispatchers.Default) { looksOf(all.mapIndexed { i, room -> moodOf(room, edits[i]) }) }
        return true
    }

    internal suspend fun develop() {
        val r = rooms ?: return
        val now = wanted
        suspend fun render(i: Int, light: Float) = desk.withLock { r[i].render(edits[i].inSeries(now.first, light), border = false) }
        fun show(i: Int, b: Bitmap) { images = images.toMutableList().also { it[i] = b } }
        // Erst ohne Angleichen entwickeln: Gemessen wird, wie die Fotos mit dem Look aussehen
        val plain = r.indices.map { i -> render(i, 0f).also { if (!now.second) show(i, it) } }
        val add = if (now.second) withContext(Dispatchers.Default) { Feed.even(plain.map { Feed.tone(PhotoStore.rgb(it)) }) } else shots.map { 0f }
        if (now.second) for (i in r.indices) show(i, render(i, add[i]))
        light = add
        shown = now
    }

    /** Das Foto mit seiner eigenen Bearbeitung, klein, ohne den Look für alle. */
    internal suspend fun own(i: Int): Bitmap? = rooms?.get(i)?.let { room -> desk.withLock { room.render(edits[i], border = false) } }

    /** Entwickelt eins in voller Größe, eins nach dem anderen: Zusammen passen sie nicht in den Speicher. Festgehalten wird, was beim Antippen galt. */
    private fun maker(make: suspend (Int, Bitmap) -> Bitmap): suspend (Int) -> Bitmap {
        val all = edits.mapIndexed { i, e -> e.inSeries(chosen, light[i]) }
        return { i -> make(i, tools.open(context, shots[i].uri, 6000).render(all[i], border = false)) }
    }

    /**
     * Läuft weiter, auch wenn man die Seite verlässt. [make] macht aus dem ganzen Foto, was gespeichert wird; [how] beschreibt es je Foto.
     * Was genau so schon in der Galerie liegt, kommt nicht noch einmal dazu, auch wenn sich nur die Reihenfolge oder ein anderes geändert hat.
     */
    fun save(order: List<Int>, how: (Int) -> Any = {}, make: suspend (Int, Bitmap) -> Bitmap = { _, b -> b }) {
        if (busy != null) return
        val one = maker(make)
        out.saveAll(order.map { listOf(it, how(it), chosen, light[it]) }) { n -> tools.save(context, one(order[n])) }
    }

    fun share(order: List<Int>, app: String?, make: suspend (Int, Bitmap) -> Bitmap = { _, b -> b }) {
        if (busy != null) return
        val one = maker(make)
        out.share(scope) { step ->
            val files = order.mapIndexed { n, i ->
                step("Bereitet vor ${n + 1} von ${order.size}")
                PhotoStore.share(context, one(i))
            }
            sendPhotos(context, files, app)
        }
    }
}

/** [side]: so groß werden die Vorschaubilder. */
@Composable
fun rememberSeries(shots: List<Shot>, side: Int, tools: SeriesTools, stamp: Boolean = true, onBack: () -> Unit): Series {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val out = rememberDelivery(listOf(side, shots.map { it.uri to shared(context, it.uri).encode() }), tools.say)
    val s = remember { Series(context, scope, shots, tools, out, stamp) }
    LaunchedEffect(s) { if (!s.load(side)) onBack() }
    LaunchedEffect(s.loaded, s.wanted) { s.develop() }
    return s
}
