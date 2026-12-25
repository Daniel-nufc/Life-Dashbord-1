package app.blickwinkel

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Ein starker Ausschnitt in einem alten Foto. [time]: wann das Foto entstand, [worth]: Note der Gestaltungs-KI, 0..1. */
data class Treasure(val uri: Uri, val time: Long, val worth: Float, val title: String, val edit: Edit)

/**
 * Merkt sich, welche Fotos schon durchsucht sind und was darin steckte. Je Foto eine Zeile, neue kommen unten dazu,
 * die letzte gilt. So geht auch bei Tausenden Fotos nichts verloren, wenn die App mittendrin zugeht.
 */
object Treasures {
    /** Kleinere Fotos geben keinen scharfen Ausschnitt mehr her. */
    const val MIN_SIDE = 2400
    /** Am selben Motiv drückt man oft mehrmals ab. */
    const val SAME_MOMENT = 2 * 60 * 1000L

    private fun file(context: Context) = File(context.filesDir, "schaetze.txt")

    /** [found]: alles fertig Durchsuchte, null = kein Schatz darin. [glances]: was nach einem kurzen Blick noch gründlich drankommen könnte. */
    class Memory(val found: Map<Uri, Treasure?> = emptyMap(), val glances: Map<Uri, Float> = emptyMap())

    fun load(context: Context): Memory {
        val f = file(context)
        val lines = runCatching { if (f.exists()) f.readLines() else emptyList() }.getOrDefault(emptyList())
        // Weiß Android es gerade nicht, bleibt alles, wie es ist. Die erste Zeile gehört aber immer der Version
        val version = Gallery.version(context) ?: return if (lines.isEmpty()) Memory().also { write { f.writeText("\n") } } else parse(lines.drop(1))
        if (lines.firstOrNull()?.substringAfterLast(':') != version) {
            // Android hat seine Bilderliste neu aufgebaut, die alten Nummern zeigen jetzt auf andere Fotos
            write { f.writeText(version + "\n") }
            return Memory()
        }
        return parse(lines.drop(1))
    }

    fun note(context: Context, uri: Uri, found: Treasure?) = write { file(context).appendText(line(uri, found) + "\n") }

    fun glanced(context: Context, uri: Uri, worth: Float) = write { file(context).appendText("$uri\t$worth\n") }

    /** Ist der Speicher voll, wird eben später noch einmal gesucht. */
    private fun write(what: () -> Unit) {
        runCatching(what).onFailure { Log.w("Blickwinkel", "Schätze nicht gemerkt", it) }
    }

    internal fun line(uri: Uri, t: Treasure?) = if (t == null) "$uri" else listOf(uri, t.time, t.worth, t.title, t.edit.encode()).joinToString("\t")

    internal fun parse(lines: List<String>): Memory {
        val found = HashMap<Uri, Treasure?>()
        val glances = HashMap<Uri, Float>()
        for (l in lines) {
            val p = l.split('\t')
            if (p[0].isBlank()) continue
            val uri = Uri.parse(p[0])
            val glance = if (p.size == 2) p[1].toFloatOrNull() else null
            if (glance != null) glances[uri] = glance
            else found[uri] = if (p.size < 5) null else Edit.decode(p[4])?.let { e -> Treasure(uri, p[1].toLongOrNull() ?: 0, p[2].toFloatOrNull() ?: 0f, p[3], e) }
        }
        return Memory(found, glances - found.keys)
    }

    /** Die schönsten zuerst; von mehreren Fotos desselben Augenblicks nur das beste. Ohne Aufnahmezeit ([dated]) lässt sich das nicht sagen. */
    fun best(all: Collection<Treasure?>, dated: (Uri) -> Boolean = { true }): List<Treasure> {
        val out = mutableListOf<Treasure>()
        for (t in all.filterNotNull().sortedByDescending { it.worth }) if (!dated(t.uri) || out.none { dated(it.uri) && abs(it.time - t.time) < SAME_MOMENT }) out += t
        return out
    }
}

/**
 * In welcher Reihenfolge gesucht wird: über alle Fotos kurz schauen und zwischendurch das jeweils vielversprechendste gründlich
 * durchsuchen. So kommen die besten Funde zuerst, und die meisten Fotos brauchen die lange Suche nie.
 */
class Dig(photos: List<Media>, private val memory: Treasures.Memory) {
    private val times = photos.filter { it.dated }.associate { it.uri to it.time }
    private val fresh = ArrayDeque(photos.filter { it.uri !in memory.found && it.uri !in memory.glances })
    private val open = photos.filter { it.uri in memory.glances }.associateWithTo(LinkedHashMap()) { memory.glances.getValue(it.uri) }
    /** Wann etwas gefunden wurde: Vom selben Augenblick zeigt die App ohnehin nur eins. */
    private val done = memory.found.values.filterNotNull().mapNotNullTo(ArrayList()) { times[it.uri] }
    /** Wie oft an einem Augenblick schon vergeblich gesucht wurde. */
    private val missed = ArrayList<Long>()

    val waiting get() = open.size
    /** Noch gar nicht angesehen. */
    val left get() = fresh.size

    fun glances(n: Int): List<Media> = List(minOf(n, fresh.size)) { fresh.removeFirst() }

    /** Kurz angesehen, [worth] siehe [app.blickwinkel.composer.Composer.glance]. */
    fun glanced(m: Media, worth: Float) { open[m] = worth }

    /** Das beste, was noch wartet; null = nichts mehr. Erledigtes fällt dabei heraus und landet in [skip]. */
    fun next(skip: (List<Media>) -> Unit): Media? {
        val over = mutableListOf<Media>()
        while (true) {
            val m = open.maxByOrNull { it.value }?.key
            if (m == null) {
                if (over.isNotEmpty()) skip(over)
                return null
            }
            open.remove(m)
            // Auf einen Schlag aufs Handy kopierte Bilder haben alle dieselbe Zeit, aber nichts miteinander zu tun
            if (!m.dated || done.none { near(it, m.time) } && missed.count { near(it, m.time) } < TRIES) {
                if (over.isNotEmpty()) skip(over)
                return m
            }
            over += m
        }
    }

    fun dug(m: Media, found: Boolean) { if (m.dated) (if (found) done else missed) += m.time }

    /**
     * Sucht, bis alles durch ist. [look] sieht mehrere Fotos kurz an (null = lohnt nicht), [search] eines gründlich und sagt, ob etwas
     * darin war, null = ging nicht. Beides läuft nebeneinander. Falsch, wenn es dem Handy zu warm wurde ([hot]).
     */
    suspend fun run(look: suspend (List<Media>) -> Map<Media, Float?>, search: suspend (Media) -> Boolean?, skip: (List<Media>) -> Unit, hot: () -> Boolean): Boolean {
        var n = FIRST - open.size
        while (fresh.isNotEmpty() || open.isNotEmpty()) {
            if (hot()) return false
            val batch = glances(n.coerceAtLeast(BETWEEN))
            n = BETWEEN
            coroutineScope {
                val looking = async { if (batch.isEmpty()) emptyMap() else look(batch) }
                next(skip)?.let { m -> search(m)?.let { dug(m, it) } }
                looking.await().forEach { (p, worth) -> worth?.let { glanced(p, it) } }
            }
        }
        return true
    }

    private fun near(a: Long, b: Long) = abs(a - b) < Treasures.SAME_MOMENT

    companion object {
        /** So viele werden angesehen, bevor die erste gründliche Suche beginnt. */
        const val FIRST = 48
        /** Und so viele zwischen zwei gründlichen Suchen: beides dauert dann etwa gleich lang. */
        const val BETWEEN = 12
        private const val TRIES = 2
    }
}
