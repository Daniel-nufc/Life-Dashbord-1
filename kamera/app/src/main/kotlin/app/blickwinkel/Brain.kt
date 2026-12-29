package app.blickwinkel

import app.blickwinkel.composer.Composer
import app.blickwinkel.composer.Flair
import app.blickwinkel.composer.ModelFiles
import app.blickwinkel.composer.Models
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/**
 * Die KI-Modelle, einmal für die ganze App. Baut Android den Bildschirm neu auf, werden sie weiterbenutzt
 * und liegen nicht doppelt im Speicher.
 */
object Brain {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loading: Deferred<Composer>? = null

    /** Wie nah es jemand mag, siehe [Likes]. */
    @Volatile
    var near = 0f

    /** Welche Filter jemand nimmt, siehe [Likes]. */
    @Volatile
    var flair = Flair()

    /** Lädt sie beim ersten Mal; alle anderen warten mit. Nach einem Fehler gibt es beim nächsten Aufruf einen neuen Versuch. */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun load(files: ModelFiles): Composer = synchronized(this) {
        loading?.takeUnless { it.isCompleted && it.getCompletionExceptionOrNull() != null } ?: scope.async { Composer(Models(files), { flair }) { near } }.also { loading = it }
    }.await()
}
