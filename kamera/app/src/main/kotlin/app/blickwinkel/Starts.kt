package app.blickwinkel

import android.content.Context
import java.io.File

/**
 * Merkt sich, ob die App gleich nach dem Öffnen abstürzt. Nach zwei Abstürzen hintereinander startet sie einmal sparsam, ohne KI:
 * Ohne Updates gäbe es sonst keinen Weg mehr hinein. Fotografieren und die Fotos ansehen geht dann trotzdem.
 */
object Starts {
    /** Dieser Start ist der sparsame. */
    var careful = false
        internal set
    private var begun = false

    private fun file(context: Context) = File(context.filesDir, "starts")

    /** Einmal je Prozess: Drehen und Wiederkommen zählen nicht. */
    fun begin(context: Context) {
        if (begun) return
        begun = true
        val failed = runCatching { file(context).readText().toInt() }.getOrDefault(0)
        careful = failed >= ENOUGH
        write(context, failed + 1)
    }

    /** Die App lief eine Weile oder wurde ganz normal verlassen. Nach dem sparsamen Start genügt der nächste Absturz, um wieder sparsam zu starten. */
    fun well(context: Context) {
        if (begun) write(context, if (careful) ENOUGH - 1 else 0)
    }

    private fun write(context: Context, n: Int) {
        runCatching { file(context).writeText("$n") }
    }

    /** Für Tests: wie ein neuer Prozess. */
    internal fun forget() {
        begun = false
        careful = false
    }

    private const val ENOUGH = 2
    const val SURVIVED_MS = 20_000L
}
