package app.blickwinkel

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Kurzes Tagebuch der App, nur auf diesem Handy: wie lange die Suche dauert, welche Vorschläge zu Fotos werden, was schiefging.
 * Keine Fotos, keine Orte. Es verlässt das Handy nur, wenn man den Bericht selbst teilt.
 */
class Journal(private val file: File) {
    constructor(context: Context) : this(File(context.filesDir, "tagebuch.txt"))

    @Synchronized
    fun add(kind: String, text: String, now: Long = System.currentTimeMillis()) {
        runCatching {
            file.appendText("$now\t$kind\t${text.replace(Regex("[\t\r\n]+"), " | ").take(MAX_LINE)}\n")
            if (file.length() > MAX_BYTES) file.writeText(file.readLines().takeLast(KEEP).joinToString("\n", postfix = "\n"))
        }
    }

    private fun entries() = runCatching { file.readLines() }.getOrDefault(emptyList()).map { it.split('\t', limit = 3) }.filter { it.size == 3 }

    /** Eine Zeile für die Einstellungen; null, solange nichts gezählt ist. */
    @Synchronized
    fun summary(): String? {
        val all = entries()
        val searches = all.filter { it[1] == SEARCH }
        if (searches.isEmpty()) return null
        val times = searches.mapNotNull { it[2].substringBefore(' ').toIntOrNull() }.sorted()
        val shots = all.count { it[1] == SHOT }
        val followed = all.count { it[1] == SHOT && it[2].startsWith("Vorschlag") }
        return (if (searches.size == 1) "1 Suche" else "${searches.size} Suchen") + ", im Mittel %.1f Sekunden. ".format(Locale.GERMANY, (times.getOrNull(times.size / 2) ?: 0) / 1000f) +
            (if (shots == 0) "Noch kein Foto gezählt." else "$followed von $shots Fotos nach einem Vorschlag.")
    }

    @Synchronized
    fun report(version: String): String {
        val time = SimpleDateFormat("dd.MM. HH:mm:ss", Locale.GERMANY)
        return buildString {
            appendLine("Blickwinkel $version, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
            appendLine(summary() ?: "Noch keine Suche gezählt.")
            appendLine()
            entries().takeLast(150).forEach { (t, kind, text) -> appendLine("${time.format(Date(t.toLongOrNull() ?: 0))} $kind: $text") }
        }
    }

    /** Stürzt die App ab, steht der Grund danach im Bericht. Android beendet sie trotzdem ganz normal. */
    fun watchCrashes() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        if (before is Watcher) return
        Thread.setDefaultUncaughtExceptionHandler(Watcher(this, before))
    }

    private class Watcher(val journal: Journal, val before: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            journal.add("Absturz", trace(e))
            before?.uncaughtException(t, e)
        }
    }

    companion object {
        const val SEARCH = "Suche"
        const val SHOT = "Foto"
        private const val MAX_LINE = 1500
        private const val MAX_BYTES = 120_000L
        private const val KEEP = 500

        fun trace(e: Throwable) = generateSequence(e) { it.cause }.take(3).joinToString(" <- ") { c -> "$c " + c.stackTrace.take(8).joinToString(" ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" } }
    }
}
