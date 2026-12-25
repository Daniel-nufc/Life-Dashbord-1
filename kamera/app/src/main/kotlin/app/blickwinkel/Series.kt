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
    val save: suspend (Context, Bitmap) -> Unit = { c, b -> PhotoStore.save(c, b) },
    val say: (Context, String) -> Unit = { c, text -> Toast.makeText(c, text, Toast.LENGTH_LONG).show() },
)

/**
 * Mehrere Fotos, die zusammen gezeigt werden, im Feed oder in einem Beitrag: ein Look für alle und auf Wunsch gleich hell.
 * Ihre Bearbeitung unter „Fotos“ bleibt unberührt, nur die gespeicherten Kopien tragen den gemeinsamen Look.
 */
class Series(private val context: Context, private val scope: CoroutineScope, val shots: List<Shot>, private val tools: SeriesTools) {
    private val edits = shots.map { Library.edit(context, it.uri) }
    private var rooms by mutableStateOf<List<Darkroom>?>(null)
    private var light = shots.map { 0f }
    /** Wofür [images] und [light] schon stimmen: Solange noch entwickelt wird, lässt sich nichts speichern. */
    private var shown by mutableStateOf<Any?>(null)
    private var working by mutableStateOf<String?>(null)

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
    val busy get() = working ?: if (shown == wanted) null else "Einen Moment"

    private val chosen get() = look?.let { l -> looks.find { it.first == l } ?: (l to 0.9f) }
    internal val wanted get() = chosen to even
    internal val loaded get() = rooms != null

    fun change(look: Look?) { if (working == null) this.look = look }
    fun change(even: Boolean) { if (working == null) this.even = even }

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

    /** Entwickelt alle nacheinander in voller Größe: Zusammen passen sie nicht in den Speicher. */
    private suspend fun each(order: List<Int>, what: String, then: suspend (Int, Bitmap) -> Unit) {
        val now = chosen
        val add = light
        order.forEachIndexed { n, i ->
            working = "$what ${n + 1} von ${order.size}"
            then(i, tools.open(context, shots[i].uri, 6000).render(edits[i].inSeries(now, add[i]), border = false))
        }
    }

    /** Läuft weiter, auch wenn man die Seite verlässt. [make] macht aus dem ganzen Foto, was gespeichert wird. */
    fun save(order: List<Int>, make: suspend (Int, Bitmap) -> Bitmap = { _, b -> b }) {
        if (busy != null) return
        working = "Speichert"
        Errands.run(context, { working = null }, tools.say) {
            each(order, "Speichert") { i, b -> tools.save(context, make(i, b)) }
            "${order.size} Fotos in der Galerie gespeichert"
        }
    }

    fun share(order: List<Int>, app: String?, make: suspend (Int, Bitmap) -> Bitmap = { _, b -> b }) {
        if (busy != null) return
        working = "Bereitet vor"
        scope.launch {
            try {
                val out = mutableListOf<Uri>()
                Errands.attempt {
                    each(order, "Bereitet vor") { i, b -> out += PhotoStore.share(context, make(i, b)) }
                    sendPhotos(context, out, app)
                    null
                }?.let { tools.say(context, it) }
            } finally {
                working = null
            }
        }
    }
}

/** [side]: so groß werden die Vorschaubilder. */
@Composable
fun rememberSeries(shots: List<Shot>, side: Int, tools: SeriesTools, onBack: () -> Unit): Series {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = remember { Series(context, scope, shots, tools) }
    LaunchedEffect(s) { if (!s.load(side)) onBack() }
    LaunchedEffect(s.loaded, s.wanted) { s.develop() }
    return s
}
