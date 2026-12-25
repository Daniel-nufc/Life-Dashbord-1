package app.blickwinkel

import android.content.Context
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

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
    suspend fun attempt(work: suspend () -> String?): String? = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("Blickwinkel", "Speichern", e)
        FAILED
    } catch (e: OutOfMemoryError) {
        NO_MEMORY
    }

    const val FAILED = "Speichern hat nicht geklappt. Ist noch Platz auf dem Handy?"
    const val NO_MEMORY = "Dafür reicht der Arbeitsspeicher gerade nicht."
    const val SAVED = "In der Galerie gespeichert"
    const val KNOWN = "Ist schon in deiner Galerie"

    fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}

/** Speichern und Teilen einer Seite: nie zwei Aufträge zugleich und nie zweimal dasselbe Bild. */
@Stable
class Delivery(private val context: Context, private val scope: CoroutineScope, private val say: (Context, String) -> Unit = Errands::toast) {
    var busy by mutableStateOf(false)
        private set
    private val kept = mutableSetOf<Any>()

    /** [what]: der Stand, der gespeichert wird. Läuft zu Ende, auch wenn man die Seite verlässt. */
    fun save(what: Any, work: suspend () -> String) {
        if (busy) return
        if (what in kept) return say(context, Errands.KNOWN)
        busy = true
        Errands.run(context, { busy = false }, say) { work().also { kept += what } }
    }

    /** Gehört zur Seite: Wer sie verlässt, will nicht mehr teilen. */
    fun share(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                Errands.attempt { work(); null }?.let { say(context, it) }
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun rememberDelivery(key: Any?, say: (Context, String) -> Unit = Errands::toast): Delivery {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(key) { Delivery(context, scope, say) }
}
