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

/** Arbeit, die zu Ende gehen soll, auch wenn man die Seite schon verlassen hat: Speichern zum Beispiel. */
object Errands {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Macht [work] fertig und zeigt danach dessen Text; [after] kommt immer, auch nach einem Fehler. */
    fun run(context: Context, after: () -> Unit = {}, say: (Context, String) -> Unit = { c, text -> Toast.makeText(c, text, Toast.LENGTH_LONG).show() }, work: suspend () -> String?): Job {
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
}
