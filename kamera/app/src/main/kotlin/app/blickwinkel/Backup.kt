package app.blickwinkel

import app.blickwinkel.composer.Flair
import android.content.Context
import android.net.Uri
import app.blickwinkel.Moving.any
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * Alles Eigene in einer Datei, für ein neues Handy oder nach dem Neuinstallieren: Bearbeitungen, eigene Filter und Posen, Schätze,
 * Entscheidungen beim Aufräumen, Einstellungen. Die Fotos selbst sind nicht dabei, die zieht das Handy um.
 */
object Backup {
    private const val MARK = "blickwinkel.txt"
    private const val NAMES = "namen.txt"
    private const val TREASURES = "schaetze.txt"
    private const val DECIDED = "entschieden.txt"
    private const val FLAIR = "flair"
    private val stores = listOf("library", "tilt", "likes", "camera")
    /** Nur solche Namen werden ausgepackt; eine fremde Datei kann also nirgendwo sonst etwas ablegen. */
    private val known = Regex("""blickwinkel\.txt|namen\.txt|schaetze\.txt|entschieden\.txt|werte/(library|tilt|likes|camera)|geputzt/[0-9a-f]{24}/[a-z0-9]{1,20}|tiefe/[0-9a-f]{24}(-[a-z0-9]{1,20})?|vorbilder/[A-Za-z0-9_-]{1,60}\.(txt|webp)""")
    private const val MOST_BYTES = 1_000_000_000L

    private fun prefs(context: Context, name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    suspend fun write(context: Context, out: OutputStream) = withContext(Dispatchers.IO) { pack(context, out, checkNotNull(Moving.now(context)) { "Galerie antwortet nicht" }) }

    /** [names]: Nummer → Name und Größe der Fotos. [inside]: nur für den Umzug auf diesem Handy, siehe [Moving]; was an keinem Foto hängt, bleibt dann, wo es ist. */
    internal fun pack(context: Context, out: OutputStream, names: Map<Long, String>, inside: Boolean = false) {
        ZipOutputStream(out.buffered()).use { zip ->
            fun put(name: String, data: InputStream) = data.use {
                zip.putNextEntry(ZipEntry(name))
                it.copyTo(zip)
                zip.closeEntry()
            }
            put(MARK, "1".byteInputStream())
            put(NAMES, Moving.write(names).byteInputStream())
            for (s in if (inside) stores.take(2) else stores) put("werte/$s", encode(prefs(context, s).all).byteInputStream())
            val files = context.filesDir
            for (n in if (inside) listOf(TREASURES) else listOf(TREASURES, DECIDED)) files.resolve(n).takeIf { it.exists() }?.let { put(n, it.inputStream()) }
            if (!inside) files.resolve("vorbilder").listFiles()?.forEach { put("vorbilder/${it.name}", it.inputStream()) }
            // Karten für Unschärfe und Licht rechnet der Editor neu, das Speichern ohne ihn aber nicht
            val needed = Library.layered(context).mapTo(HashSet(), Moving::name)
            files.resolve("tiefe").listFiles()?.forEach { if (it.name.substringBefore('-') in needed) put("tiefe/${it.name}", it.inputStream()) }
            files.resolve("geputzt").listFiles()?.forEach { f -> f.listFiles()?.forEach { put("geputzt/${f.name}/${it.name}", it.inputStream()) } }
        }
    }

    /** Was danach da ist: [edits] Bearbeitungen und [finds] Schätze, [lost] Fotos sind nicht auf diesem Handy. [back]: alte Adressen, die ihr Foto gefunden haben, [open]: wie viele noch suchen. */
    class Report(val edits: Int, val finds: Int, val lost: Int, val back: Set<String>, val open: Int)

    /** Liest eine Sicherung ein. Was es hier schon gibt, bleibt; nur Fehlendes kommt dazu. null = keine Sicherung dieser App. */
    suspend fun read(context: Context, input: InputStream): Report? = withContext(Dispatchers.IO) { unpack(context, input, strange = false) }

    @Synchronized
    internal fun unpack(context: Context, input: InputStream, strange: Boolean, skip: Set<String> = emptySet()): Report? {
        val folder = context.cacheDir.resolve("sicherung").apply { deleteRecursively(); mkdirs() }
        try {
            extract(input, folder)
            if (!folder.resolve(MARK).exists() || !folder.resolve(NAMES).exists()) return null
            val numbers = Numbers(Moving.read(folder.resolve(NAMES).readLines()), checkNotNull(Moving.now(context)) { "Galerie antwortet nicht" }, strange)
            return merge(context, folder, numbers, skip)
        } finally {
            folder.deleteRecursively()
        }
    }

    private fun extract(input: InputStream, folder: File) = ZipInputStream(input.buffered()).use { zip ->
        var sum = 0L
        val part = ByteArray(1 shl 16)
        while (true) {
            val e = zip.nextEntry ?: break
            if (!known.matches(e.name)) continue
            folder.resolve(e.name).apply { parentFile?.mkdirs() }.outputStream().use { o ->
                while (true) {
                    val n = zip.read(part)
                    if (n < 0) break
                    sum += n
                    if (sum > MOST_BYTES) throw IOException("zu groß")
                    o.write(part, 0, n)
                }
            }
        }
    }

    private fun merge(context: Context, folder: File, numbers: Numbers, skip: Set<String>): Report {
        fun values(name: String) = folder.resolve("werte/$name").takeIf { it.exists() }?.let { decode(it.readText()) }.orEmpty()
        /** Fügt hinzu, was fehlt, und schreibt es wirklich, bevor es weitergeht. */
        fun add(name: String, all: Map<String, Any>) {
            val p = prefs(context, name)
            if (!p.edit().also { e -> all.forEach { (k, v) -> if (k !in p) e.any(k, v) } }.commit()) throw IOException("kein Platz")
        }
        val library = Library.without(values("library"), skip)
        val tilts = values("tilt") - skip
        val edits = Library.edited(library)
        val here = Library.edited(prefs(context, "library").all).toSet()
        val moves = edits.mapNotNull { u -> numbers.of(u)?.takeIf { it !in here }?.let { u to it } }
        // Erst die Dateien, dann die Einträge, die darauf zeigen
        for ((from, to) in moves) copy(folder.resolve("geputzt").resolve(Moving.name(from)), context.filesDir.resolve("geputzt").resolve(Moving.name(to)))
        val maps = folder.resolve("tiefe").listFiles().orEmpty().groupBy { it.name.substringBefore('-') }
        val depth = context.filesDir.resolve("tiefe").apply { mkdirs() }
        for ((from, to) in moves) maps[Moving.name(from)]?.forEach { f -> depth.resolve(f.name.replace(Moving.name(from), Moving.name(to))).let { if (!it.exists()) f.copyTo(it) } }
        copy(folder.resolve("vorbilder"), context.filesDir.resolve("vorbilder"))
        Library.addFilters(context, library)
        // Zu einem Foto, das hier schon bearbeitet ist, kommt auch sonst nichts dazu
        add("library", Library.moved(library) { u -> numbers.of(u)?.takeIf { it !in here } })
        add("tilt", tilts.mapNotNull { (k, v) -> numbers.of(k)?.let { it to v } }.toMap())
        for (s in listOf("likes", "camera")) add(s, values(s) - FLAIR)
        // Gemerkte Vorbilder von hier und von dort zusammen
        val kept = listOf(prefs(context, "camera").getString(MARKED, null), values("camera")[MARKED] as? String).flatMap { it?.split(' ').orEmpty() }.distinct()
        if (kept.isNotEmpty()) prefs(context, "camera").edit().putString(MARKED, kept.joinToString(" ")).apply()
        // Was man sich hier schon ausgesucht hat, soll das Gelernte von früher nicht verdrängen
        (values("likes")[FLAIR] as? String)?.let { Likes.join(context, Flair.of(it)) }
        val lines = folder.resolve(TREASURES).takeIf { it.exists() }?.readLines()?.drop(1).orEmpty().filter { Treasures.uriOf(it) !in skip }
        val finds = Treasures.add(context, lines, numbers::of)
        folder.resolve(DECIDED).takeIf { it.exists() }?.let { Memory.add(context, it.readLines(), numbers::of) }
        val (back, open) = (Library.uris(library) + tilts.keys + lines.mapNotNull(Treasures::uriOf)).toSet().partition { numbers.of(it) != null }
        return Report(moves.size, finds, edits.count { numbers.of(it) == null }, back.toSet(), open.size)
    }

    private fun copy(from: File, to: File) {
        val files = from.listFiles() ?: return
        to.mkdirs()
        // Eigene Posen: die Beschreibung zuletzt, denn erst mit ihr gilt eine als fertig
        for (f in files.sortedBy { it.extension == "txt" }) to.resolve(f.name).let { if (!it.exists()) f.copyTo(it) }
    }

    /** Werte samt ihrer Art, denn die Einstellungen von Android unterscheiden Zahl und Text. */
    internal fun encode(all: Map<String, *>): String = JSONArray().apply {
        for ((k, v) in all) when (v) {
            is String -> put(JSONArray(listOf(k, "s", v)))
            is Long -> put(JSONArray(listOf(k, "l", v.toString())))
            is Int -> put(JSONArray(listOf(k, "i", v.toString())))
            is Float -> put(JSONArray(listOf(k, "f", v.toString())))
            is Boolean -> put(JSONArray(listOf(k, "b", v.toString())))
            is Set<*> -> put(JSONArray(listOf(k, "m") + v.map { it.toString() }))
        }
    }.toString()

    internal fun decode(text: String): Map<String, Any> = JSONArray(text).let { all ->
        buildMap {
            for (i in 0 until all.length()) {
                val a = all.getJSONArray(i)
                val v: Any? = when (a.getString(1)) {
                    "s" -> a.getString(2)
                    "l" -> a.getString(2).toLongOrNull()
                    "i" -> a.getString(2).toIntOrNull()
                    "f" -> a.getString(2).toFloatOrNull()
                    "b" -> a.getString(2).toBoolean()
                    "m" -> (2 until a.length()).mapTo(HashSet()) { a.getString(it) }
                    else -> null
                }
                if (v != null) put(a.getString(0), v)
            }
        }
    }

    /** Sichert nach [to] und sagt, was daraus wurde. */
    suspend fun save(context: Context, to: Uri): String {
        withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openOutputStream(to, "wt")) }.use { write(context, it) }
        return "Gesichert. Heb die Datei nicht nur auf diesem Handy auf."
    }

    suspend fun load(context: Context, from: Uri): String {
        val r = withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openInputStream(from)) }.use { read(context, it) } ?: return "Das ist keine Sicherung von Blickwinkel."
        val found = listOfNotNull(if (r.edits == 1) "1 Bearbeitung" else if (r.edits > 1) "${r.edits} Bearbeitungen" else null, if (r.finds == 1) "1 Schatz" else if (r.finds > 1) "${r.finds} Schätze" else null)
        return (if (found.isEmpty()) "Eingelesen, neue Bearbeitungen waren nicht dabei." else "Eingelesen: ${found.joinToString(" und ")}.") +
            if (r.lost == 0) "" else if (r.lost == 1) " 1 Foto ist nicht auf diesem Handy." else " ${r.lost} Fotos sind nicht auf diesem Handy."
    }
}
