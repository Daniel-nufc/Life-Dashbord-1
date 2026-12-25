package app.blickwinkel

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

/** Nimmt Fotos aus der App. Gefragt wurde schon; wo Android selbst noch einmal fragen muss, geschieht das hier. */
class Remover(val remove: (List<Shot>) -> Unit)

/** [onDone] kommt, wenn etwas weg ist. */
@Composable
fun rememberRemover(onDone: () -> Unit): Remover {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onDone)
    var waiting by remember { mutableStateOf<List<Gallery.Gone>>(emptyList()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val all = waiting
        waiting = emptyList()
        // Wurde die App dazwischen beendet, bleibt es notiert, und „Aufräumen“ sieht beim nächsten Öffnen nach
        if (all.isNotEmpty() || r.resultCode != Activity.RESULT_OK) Gallery.pending(context, emptyList())
        if (r.resultCode == Activity.RESULT_OK) scope.launch {
            val stuck = Gallery.stuck(context, all)
            Gallery.trashed(context, all.filter { it.uri !in stuck })
            done()
        }
    }
    return remember {
        Remover { shots ->
            scope.launch {
                val rest = Library.remove(context, shots)
                if (shots.any { s -> rest.none { it.uri == s.uri } }) done()
                if (rest.isNotEmpty()) try {
                    waiting = rest
                    Gallery.pending(context, rest)
                    ask.launch(IntentSenderRequest.Builder(Gallery.askTrash(context, rest).intentSender).build())
                } catch (e: Exception) {
                    waiting = emptyList()
                    Gallery.pending(context, emptyList())
                    Toast.makeText(context, "Das ließ sich nicht löschen.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
