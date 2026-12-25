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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Dieselbe Bearbeitung mit dem Look für alle ([look] = null: jedes behält seinen) und etwas heller oder dunkler. */
internal fun Edit.inSeries(look: Pair<Look, Float>?, light: Float): Edit {
    val e = if (look == null) this else use(look.first, look.second)
    return if (light == 0f) e else e.copy(tune = e.tune.with(Knob.EXPOSURE, e.tune[Knob.EXPOSURE] + light))
}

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
    private val edits = shots.map { s -> Library.edit(context, s.uri).let { if (stamp) it else it.copy(stamp = false) } }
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
            shots.map { s -> currentCoroutineContext().ensureActive(); tools.open(context, s.uri, side) }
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
        looks = withContext(Dispatchers.Default) { Feed.looks(all.mapIndexed { i, room -> edits[i].mood ?: Look.traits(PhotoStore.rgb(room.base(edits[i]))).mood }) }
        return true
    }

    internal suspend fun develop() {
        val r = rooms ?: return
        val now = wanted
        fun show(i: Int, b: Bitmap) { images = images.toMutableList().also { it[i] = b } }
        // Erst ohne Angleichen entwickeln: Gemessen wird, wie die Fotos mit dem Look aussehen
        val plain = r.mapIndexed { i, room -> room.render(edits[i].inSeries(now.first, 0f), border = false).also { if (!now.second) show(i, it) } }
        val add = if (now.second) withContext(Dispatchers.Default) { Feed.even(plain.map { Feed.tone(PhotoStore.rgb(it)) }) } else shots.map { 0f }
        if (now.second) r.forEachIndexed { i, room -> show(i, room.render(edits[i].inSeries(now.first, add[i]), border = false)) }
        light = add
        shown = now
    }

    /** Das Foto mit seiner eigenen Bearbeitung, klein, ohne den Look für alle. */
    internal suspend fun own(i: Int): Bitmap? = rooms?.get(i)?.render(edits[i], border = false)

    /** Entwickelt eins in voller Größe, eins nach dem anderen: Zusammen passen sie nicht in den Speicher. Festgehalten wird, was beim Antippen galt. */
    private fun maker(make: suspend (Int, Bitmap) -> Bitmap): suspend (Int) -> Bitmap {
        val all = edits.mapIndexed { i, e -> e.inSeries(chosen, light[i]) }
        return { i -> make(i, tools.open(context, shots[i].uri, 6000).render(all[i], border = false)) }
    }

    /** Läuft weiter, auch wenn man die Seite verlässt. [make] macht aus dem ganzen Foto, was gespeichert wird; [how] beschreibt es. */
    fun save(order: List<Int>, how: Any = Unit, make: suspend (Int, Bitmap) -> Bitmap = { _, b -> b }) {
        if (busy != null) return
        val one = maker(make)
        val state = listOf(order, how, chosen, light)
        out.saveAll(order.map { state to it }) { n -> tools.save(context, one(order[n])) }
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
    val out = rememberDelivery(listOf(side, shots.map { it.uri to Library.edit(context, it.uri).encode() }), tools.say)
    val s = remember { Series(context, scope, shots, tools, out, stamp) }
    LaunchedEffect(s) { if (!s.load(side)) onBack() }
    LaunchedEffect(s.loaded, s.wanted) { s.develop() }
    return s
}
