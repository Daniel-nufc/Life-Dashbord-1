package app.blickwinkel

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import kotlin.math.abs

/** Ein starker Ausschnitt in einem alten Foto. [time]: wann das Foto entstand, [worth]: Note der Gestaltungs-KI, 0..1. */
data class Treasure(val uri: Uri, val time: Long, val worth: Float, val title: String, val edit: Edit)

/**
 * Merkt sich, welche Fotos schon durchsucht sind und was darin steckte. Je Foto eine Zeile, neue kommen unten dazu,
 * die letzte gilt. So geht auch bei Tausenden Fotos nichts verloren, wenn die App mittendrin zugeht.
 */
object Treasures {
    /** So viele Fotos am Stück, dann macht das Handy eine Pause vom Rechnen. */
    const val BATCH = 100
    /** Kleinere Fotos geben keinen scharfen Ausschnitt mehr her. */
    const val MIN_SIDE = 2400
    /** Am selben Motiv drückt man oft mehrmals ab. */
    private const val SAME_MOMENT = 2 * 60 * 1000L

    private fun file(context: Context) = File(context.filesDir, "schaetze.txt")

    /** Alles schon Durchsuchte, null = kein Schatz darin. */
    fun load(context: Context): Map<Uri, Treasure?> {
        val f = file(context)
        val lines = runCatching { if (f.exists()) f.readLines() else emptyList() }.getOrDefault(emptyList())
        // Weiß Android es gerade nicht, bleibt alles, wie es ist. Die erste Zeile gehört aber immer der Version
        val version = Gallery.version(context) ?: return if (lines.isEmpty()) emptyMap<Uri, Treasure?>().also { write { f.writeText("\n") } } else parse(lines.drop(1))
        if (lines.firstOrNull()?.substringAfterLast(':') != version) {
            // Android hat seine Bilderliste neu aufgebaut, die alten Nummern zeigen jetzt auf andere Fotos
            write { f.writeText(version + "\n") }
            return emptyMap()
        }
        return parse(lines.drop(1))
    }

    fun note(context: Context, uri: Uri, found: Treasure?) = write { file(context).appendText(line(uri, found) + "\n") }

    /** Ist der Speicher voll, wird eben später noch einmal gesucht. */
    private fun write(what: () -> Unit) {
        runCatching(what).onFailure { Log.w("Blickwinkel", "Schätze nicht gemerkt", it) }
    }

    internal fun line(uri: Uri, t: Treasure?) = if (t == null) "$uri" else listOf(uri, t.time, t.worth, t.title, t.edit.encode()).joinToString("\t")

    internal fun parse(lines: List<String>): Map<Uri, Treasure?> = buildMap {
        for (l in lines) {
            val p = l.split('\t')
            if (p[0].isBlank()) continue
            val uri = Uri.parse(p[0])
            put(uri, if (p.size < 5) null else Edit.decode(p[4])?.let { e -> Treasure(uri, p[1].toLongOrNull() ?: 0, p[2].toFloatOrNull() ?: 0f, p[3], e) })
        }
    }

    /** Die schönsten zuerst; von mehreren Fotos desselben Augenblicks nur das beste. */
    fun best(all: Collection<Treasure?>): List<Treasure> {
        val out = mutableListOf<Treasure>()
        for (t in all.filterNotNull().sortedByDescending { it.worth }) if (out.none { abs(it.time - t.time) < SAME_MOMENT }) out += t
        return out
    }
}
