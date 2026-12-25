package app.blickwinkel

import android.content.Context
import android.net.Uri
import android.util.Log
import android.util.LruCache
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Arbeit, die zu Ende gehen soll, auch wenn man die Seite schon verlassen hat: Speichern zum Beispiel. */
object Errands {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Macht [work] fertig und zeigt danach dessen Text; [after] kommt immer, auch nach einem Fehler. */
    fun run(context: Context, after: () -> Unit = {}, say: (Context, String) -> Unit = ::toast, work: suspend () -> String?): Job {
        val app = context.applicationContext
        return scope.launch {
            val text = attempt { work() }
            after()
            text?.let { say(app, it) }
        }
    }

    /** Führt [work] aus; geht etwas schief, kommt ein verständlicher Satz zurück. Ein Abbruch ist kein Fehler und wird weitergereicht. */
    suspend fun attempt(failed: String = FAILED, work: suspend () -> String?): String? = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("Blickwinkel", "Speichern", e)
        failed
    } catch (e: OutOfMemoryError) {
        NO_MEMORY
    }

    private val pages = LruCache<Any, Any>(24)

    /** Etwas, das bleibt, wenn man die Seite [key] verlässt und wiederkommt. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> page(key: Any, make: () -> T): T = pages[key] as T? ?: make().also { pages.put(key, it) }

    /** Für Tests: alles vergessen. */
    internal fun clear() = pages.evictAll()

    const val FAILED = "Speichern hat nicht geklappt. Ist noch Platz auf dem Handy?"
    const val NOT_SHARED = "Teilen hat nicht geklappt. Versuch es noch mal."
    const val NO_MEMORY = "Dafür reicht der Arbeitsspeicher gerade nicht."
    const val SAVED = "In der Galerie gespeichert"
    const val KNOWN = "Ist schon in deiner Galerie"

    fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}

/**
 * Speichern und Teilen einer Seite: nie zwei Aufträge zugleich und nie zweimal dasselbe Bild. Bleibt über die Seite hinaus bestehen,
 * siehe [Errands.page]: Wer während des Speicherns zurückgeht und sie neu öffnet, sieht, dass es noch läuft, statt eine zweite Datei anzulegen.
 * [there]: Liegt diese Datei noch in der Galerie?
 */
@Stable
class Delivery(
    private val context: Context, private val say: (Context, String) -> Unit = Errands::toast,
    private val there: suspend (Uri) -> Boolean = { u -> withContext(Dispatchers.IO) { Gallery.where(context, listOf(u)) }[u] == Gallery.Where.GALLERY },
) {
    /** Was gerade läuft; null = nichts. */
    var working by mutableStateOf<String?>(null)
        private set
    val busy get() = working != null
    private val kept = mutableMapOf<Any, Uri>()

    /** [what]: der Stand, der gespeichert wird. Läuft zu Ende, auch wenn man die Seite verlässt. */
    fun save(what: Any, work: suspend () -> Uri) = saveAll(listOf(what)) { work() }

    /** Mehrere nacheinander. Bricht es mittendrin ab, macht der nächste Versuch dort weiter. */
    fun saveAll(all: List<Any>, noun: String = "Fotos", work: suspend (Int) -> Uri) {
        if (busy) return
        working = "Speichert"
        Errands.run(context, { working = null }, say) {
            var fresh = 0
            all.forEachIndexed { i, what ->
                if (all.size > 1) working = "Speichert ${i + 1} von ${all.size}"
                if (kept[what]?.let { there(it) } != true) {
                    kept[what] = work(i)
                    fresh++
                }
            }
            if (fresh == 0) Errands.KNOWN else if (all.size == 1) Errands.SAVED else "${all.size} $noun in der Galerie gespeichert"
        }
    }

    /** Gehört zur Seite ([scope]): Wer sie verlässt, will nicht mehr teilen. */
    fun share(scope: CoroutineScope, work: suspend (step: (String) -> Unit) -> Unit) {
        if (busy) return
        working = "Bereitet vor"
        // Sofort anfangen: Wird die Seite im selben Moment zugemacht, bliebe „Bereitet vor“ sonst stehen
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                Errands.attempt(Errands.NOT_SHARED) { work { working = it }; null }?.let { say(context, it) }
            } finally {
                working = null
            }
        }
    }
}

/** [key]: welche Seite mit welchen Fotos. */
@Composable
fun rememberDelivery(key: Any, say: (Context, String) -> Unit = Errands::toast): Delivery {
    val context = LocalContext.current.applicationContext
    return remember(key) { Errands.page("Speichern" to key) { Delivery(context, say) } }
}
