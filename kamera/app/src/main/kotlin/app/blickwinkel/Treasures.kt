package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.util.Log
import java.io.File
import java.time.LocalDate
import java.util.TreeSet
import kotlin.math.abs
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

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

    /** [found]: alles fertig Durchsuchte, null = kein Schatz darin. [glances]: was nach einem kurzen Blick noch gründlich drankommen könnte. [liked]: beim Durchsehen behalten, das zuletzt Behaltene am Ende; [hidden]: nicht mehr zeigen. [floor] siehe [Dig.floor]. */
    class Memory(
        val found: Map<Uri, Treasure?> = emptyMap(), val glances: Map<Uri, Float> = emptyMap(), val liked: Set<Uri> = emptySet(), val floor: Float = 0f, val hidden: Set<Uri> = emptySet(),
    )

    fun load(context: Context): Memory {
        val f = file(context)
        val lines = runCatching { if (f.exists()) f.readLines() else emptyList() }.getOrDefault(emptyList())
        // Weiß Android es gerade nicht, bleibt alles, wie es ist. Die erste Zeile gehört aber immer der Version
        val version = Gallery.version(context) ?: return if (lines.isEmpty()) Memory().also { write { f.writeText("\n") } } else parse(lines.drop(1))
        if (lines.firstOrNull()?.substringAfterLast(':') != version) {
            // Der Umzug steht noch aus und braucht die alte Liste
            if (lines.isNotEmpty() && !Moving.settled(context)) return Memory()
            // Android hat seine Bilderliste neu aufgebaut, die alten Nummern zeigen jetzt auf andere Fotos
            write { f.writeText(version + "\n") }
            return Memory()
        }
        return parse(lines.drop(1))
    }

    fun note(context: Context, uri: Uri, found: Treasure?) = write { file(context).appendText(line(uri, found) + "\n") }

    fun glanced(context: Context, uri: Uri, worth: Float) = write { file(context).appendText("$uri\t$worth\n") }

    fun like(context: Context, uri: Uri, on: Boolean) = write { file(context).appendText("${if (on) LIKED else UNLIKED}\t$uri\n") }

    /** Der Fund bleibt dabei gemerkt: Sonst käme beim Weitersuchen das nächste Bild derselben Serie. */
    fun hide(context: Context, uri: Uri, on: Boolean) = write { file(context).appendText("${if (on) HIDDEN else SHOWN}\t$uri\n") }

    fun enough(context: Context, floor: Float) = write { file(context).appendText("$FLOOR\t$floor\n") }

    /** Um welches Foto es in einer Zeile geht. */
    internal fun uriOf(line: String): String? = line.split('\t').let { p -> if (p[0].isBlank() || p[0] == FLOOR) null else if (p[0].length == 1) p.getOrNull(1) else p[0] }

    /** Eine Zeile unter der neuen Adresse, null = das Foto gibt es nicht mehr. */
    private fun moved(line: String, to: (String) -> String?): String? {
        val p = line.split('\t')
        if (p[0].isBlank()) return null
        if (p[0] == FLOOR) return line
        val at = if (p[0].length == 1) 1 else 0
        val uri = to(p.getOrNull(at) ?: return null) ?: return null
        return p.toMutableList().also { it[at] = uri }.joinToString("\t")
    }

    /** Nimmt die Zeilen einer Sicherung dazu, außer zu Fotos, über die hier schon etwas bekannt ist. Liefert, wie viele Funde neu sind. */
    internal fun add(context: Context, lines: List<String>, to: (String) -> String?): Int {
        val here = load(context)
        val mine = here.found.keys + here.glances.keys
        val more = lines.mapNotNull { moved(it, to) }.filter { l -> l.split('\t').let { p -> if (p[0] == FLOOR) here.floor == 0f else Uri.parse(if (p[0].length == 1) p[1] else p[0]) !in mine } }
        if (more.isNotEmpty()) file(context).appendText("\n" + more.joinToString("\n", postfix = "\n"))
        return parse(more).found.values.count { it != null }
    }

    /** Der Fund des Tages, siehe [Shelves.today]. */
    fun today(context: Context, found: List<Treasure>): Treasure? {
        val prefs = context.getSharedPreferences("schaetze", Context.MODE_PRIVATE)
        val day = LocalDate.now().toEpochDay()
        val last = prefs.getString("heute", null)?.split('\t')?.takeIf { it.size == 2 }?.let { p -> p[0].toLongOrNull()?.let { it to Uri.parse(p[1]) } }
        return Shelves.today(found, last, day)?.also { t -> if (last != day to t.uri) prefs.edit().putString("heute", "$day\t${t.uri}").apply() }
    }

    /** Ist der Speicher voll, wird eben später noch einmal gesucht. */
    private fun write(what: () -> Unit) {
        runCatching(what).onFailure { Log.w("Blickwinkel", "Schätze nicht gemerkt", it) }
    }

    internal fun line(uri: Uri, t: Treasure?) = if (t == null) "$uri" else listOf(uri, t.time, t.worth, t.title, t.edit.encode()).joinToString("\t")

    internal fun parse(lines: List<String>): Memory {
        val found = HashMap<Uri, Treasure?>()
        val glances = HashMap<Uri, Float>()
        val liked = LinkedHashSet<Uri>()
        val hidden = LinkedHashSet<Uri>()
        var floor = 0f
        for (l in lines) {
            val p = l.split('\t')
            when (p[0]) {
                LIKED -> { p.getOrNull(1)?.let { liked += Uri.parse(it) }; continue }
                UNLIKED -> { p.getOrNull(1)?.let { liked -= Uri.parse(it) }; continue }
                HIDDEN -> { p.getOrNull(1)?.let { hidden += Uri.parse(it) }; continue }
                SHOWN -> { p.getOrNull(1)?.let { hidden -= Uri.parse(it) }; continue }
                FLOOR -> { p.getOrNull(1)?.toFloatOrNull()?.let { floor = it }; continue }
            }
            if (p[0].isBlank()) continue
            val uri = Uri.parse(p[0])
            val glance = if (p.size == 2) p[1].toFloatOrNull() else null
            if (glance != null) glances[uri] = glance
            else found[uri] = if (p.size < 5) null else Edit.decode(p[4])?.let { e -> Treasure(uri, p[1].toLongOrNull() ?: 0, p[2].toFloatOrNull() ?: 0f, p[3], e) }
        }
        return Memory(found, glances - found.keys, liked, floor, hidden)
    }

    // Womit besondere Zeilen anfangen; alle anderen beginnen mit der Adresse des Fotos
    private const val LIKED = "+"
    private const val UNLIKED = "-"
    private const val HIDDEN = "x"
    private const val SHOWN = "o"
    private const val FLOOR = "!"

    /** Der Fund des Tages als fertiges Bild und wie viele Funde es gibt, für die Seite „Fotos“. Null, solange es zu wenige sind. */
    suspend fun findOfDay(context: Context): Pair<Bitmap, Int>? = withContext(Dispatchers.IO) {
        if (!file(context).exists()) return@withContext null
        val m = load(context)
        // Gelöschtes zählt nicht mehr, genau wie auf der Seite „Schätze“
        val here = Gallery.calm(context, MIN_SIDE).filter { !it.own }.associate { it.uri to it.dated }
        val finds = m.found.values.filterNotNull().filter { it.uri in here }
        val all = best(finds, m.hidden) { here[it] == true }.takeIf { it.size >= Shelf.LEAST } ?: return@withContext null
        // Dieselbe Reihenfolge wie auf der Seite, soweit schon bekannt. Aus dem Weggewischten lernt sie auch
        today(context, favored(all, runCatching { Impressions.notes(context, finds, m).all }.getOrDefault(emptyMap())))?.let { Previews.of(context, it) }?.let { it.done to all.size }
    }

    /** Dieselben Funde in der Reihenfolge des eigenen Geschmacks, siehe [app.blickwinkel.composer.Appeal]. */
    fun favored(found: List<Treasure>, appeal: Map<Uri, Float>) = if (appeal.isEmpty()) found else found.map { t -> appeal[t.uri]?.let { t.copy(worth = t.worth + it) } ?: t }.sortedByDescending { it.worth }

    /** Die schönsten zuerst; von mehreren Fotos desselben Augenblicks nur das beste. Ohne Aufnahmezeit ([dated]) lässt sich das nicht sagen. Für [hidden] rückt kein ähnliches nach. */
    fun best(all: Collection<Treasure?>, hidden: Set<Uri> = emptySet(), dated: (Uri) -> Boolean = { true }): List<Treasure> {
        val taken = TreeSet<Long>()
        return all.filterNotNull().sortedByDescending { it.worth }.filter { t ->
            !dated(t.uri) || (taken.subSet(t.time - SAME_MOMENT, false, t.time + SAME_MOMENT, false).isEmpty() && taken.add(t.time))
        }.filter { it.uri !in hidden }
    }
}

/**
 * In welcher Reihenfolge gesucht wird: Einer sieht über alle Fotos kurz hinweg, [DIGGERS] andere durchsuchen nebenher immer das jeweils
 * vielversprechendste gründlich. So kommen die besten Funde zuerst. Lohnt es sich kaum noch, ist Schluss: Der Rest kostet das meiste
 * an Zeit und bringt nur noch Schwächeres. [all]: trotzdem weitersuchen.
 * [lately]: ob in den zuletzt gründlich durchsuchten etwas steckte, mit ihren Aussichten; nach einer Pause geht es damit weiter. [enough]: eine neue Grenze steht fest, siehe [floor].
 */
class Dig(
    photos: List<Media>, memory: Treasures.Memory, private val all: Boolean = false, private val lately: MutableList<Pair<Float, Boolean>> = mutableListOf(), private val enough: (Float) -> Unit = {},
) {
    enum class End { ALL, ENOUGH, HOT }

    private val times = photos.filter { it.dated }.associate { it.uri to it.time }
    private val fresh = ArrayDeque(photos.filter { it.uri !in memory.found && it.uri !in memory.glances })
    private val open = photos.filter { it.uri in memory.glances }.associateWithTo(LinkedHashMap()) { memory.glances.getValue(it.uri) }
    /** Wann etwas gefunden wurde: Vom selben Augenblick zeigt die App ohnehin nur eins. */
    private val done = memory.found.values.filterNotNull().mapNotNullTo(ArrayList()) { times[it.uri] }
    /** Wie oft an einem Augenblick schon vergeblich gesucht wurde. */
    private val missed = ArrayList<Long>()
    /** Wovon gerade eins durchsucht wird: Ein zweites vom selben Augenblick wartet so lange. */
    private val now = ArrayList<Long>()

    /** Bis zu diesen Aussichten lohnt es sich nicht mehr, 0 = noch nicht bekannt. */
    var floor = memory.floor
        private set
    /** Noch gar nicht angesehen. */
    val left get() = fresh.size

    /** Das beste, was noch wartet und sich lohnt, null = gerade nichts. Erledigtes fällt dabei heraus und landet in [skip]. */
    private fun next(skip: (List<Media>) -> Unit): Pair<Media, Float>? {
        val over = mutableListOf<Media>()
        val best = open.entries.sortedByDescending { it.value }.asSequence().map { it.key to it.value }.takeWhile { (_, worth) -> all || worth > floor }.firstOrNull { (m, _) ->
            // Auf einen Schlag aufs Handy kopierte Bilder haben alle dieselbe Zeit, aber nichts miteinander zu tun
            if (!m.dated) return@firstOrNull true
            val gone = done.any { near(it, m.time) } || missed.count { near(it, m.time) } >= TRIES
            if (gone) over += m
            !gone && now.none { near(it, m.time) }
        }
        (over + listOfNotNull(best?.first)).forEach(open::remove)
        if (over.isNotEmpty()) skip(over)
        return best
    }

    private fun dug(m: Media, worth: Float, found: Boolean, last: Boolean) {
        if (m.dated) (if (found) done else missed) += m.time
        // Solange noch neue dazukommen, sagt eine Durststrecke nichts: Das Beste kann noch in den nächsten stecken
        if (!last || all) return
        lately += worth to found
        if (lately.size > LATELY) lately.removeAt(0)
        if (lately.size < LATELY || lately.count { it.second } > FEW_FINDS) return
        floor = maxOf(floor, lately.minOf { it.first })
        lately.clear()
        enough(floor)
    }

    /**
     * Sucht, bis alles durch ist oder es sich nicht mehr lohnt. [look] sieht mehrere Fotos kurz an (null = lohnt nicht), [search] eines
     * gründlich und sagt, ob etwas darin war, null = ging nicht. [heat]: wie warm das Handy ist, 0 = gut, 1 = langsamer, 2 = aufhören.
     */
    suspend fun run(look: suspend (List<Media>) -> Map<Media, Float?>, search: suspend (Media) -> Boolean?, skip: (List<Media>) -> Unit, heat: () -> Int = { 0 }): End = coroutineScope {
        // Gerechnet wird nebeneinander, gemerkt nur hier: Wer fertig ist, schickt, was danach zu tun ist
        val ready = Channel<() -> Unit>(Channel.UNLIMITED)
        fun start(work: suspend () -> () -> Unit) = launch { ready.send(work()) }
        var looking = false
        var digging = 0
        var overview = open.size >= FIRST
        while (true) {
            val heat = heat()
            if (heat < 2) {
                if (!looking && fresh.isNotEmpty()) {
                    looking = true
                    val batch = List(minOf(if (overview) BETWEEN else FIRST - open.size, fresh.size)) { fresh.removeFirst() }
                    start {
                        val seen = look(batch);
                        {
                            looking = false
                            overview = true
                            for ((m, worth) in seen) if (worth != null) open[m] = worth
                        }
                    }
                }
                if (overview || !looking) while (digging < if (heat == 0) DIGGERS else 1) {
                    val (m, worth) = next(skip) ?: break
                    digging++
                    val last = !looking && fresh.isEmpty()
                    if (m.dated) now += m.time
                    start {
                        val found = search(m);
                        {
                            digging--
                            now -= m.time
                            if (found != null) dug(m, worth, found, last)
                        }
                    }
                }
            }
            if (!looking && digging == 0) return@coroutineScope if (fresh.isEmpty() && open.isEmpty()) End.ALL else if (heat >= 2) End.HOT else End.ENOUGH
            ready.receive()()
        }
        @Suppress("UNREACHABLE_CODE") End.ALL
    }

    private fun near(a: Long, b: Long) = abs(a - b) < Treasures.SAME_MOMENT

    companion object {
        /** So viele werden angesehen, bevor die erste gründliche Suche beginnt. */
        const val FIRST = 48
        /** Und so viele danach auf einmal. */
        const val BETWEEN = 12
        /** So viele werden zugleich gründlich durchsucht, siehe README 4.7. */
        const val DIGGERS = 2
        private const val TRIES = 2
        /** Sind unter den letzten 50 nur noch drei Funde, ist das Beste gehoben. */
        internal const val LATELY = 50
        private const val FEW_FINDS = 3
    }
}
