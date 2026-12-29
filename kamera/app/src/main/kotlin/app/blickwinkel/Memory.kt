package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import android.util.Log
import android.util.Size
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Woran ein Bild wiederzuerkennen ist: [id] am Inhalt der Datei, [tiny] (16 × 16 grau) am Aussehen. */
class Print(val id: String, val ratio: Float = 1f, val tiny: ByteArray? = null) {
    /** Dasselbe Bild, nur anders gespeichert. An 88 Fotos gemessen: neu gespeichert höchstens 1,1 und 8, um 1 % verschoben mindestens 15 in der Spitze. */
    fun looksLike(o: Print): Boolean {
        val a = tiny ?: return false
        val b = o.tiny ?: return false
        if (abs(ratio / o.ratio - 1) > 0.02f) return false
        var sum = 0
        for (i in a.indices) {
            val d = abs((a[i].toInt() and 255) - (b[i].toInt() and 255))
            if (d > 9) return false
            sum += d
        }
        return sum < 1.5f * a.size
    }

    companion object {
        private const val PART = 1 shl 20
        const val N = 16

        /** Austauschbar, weil sich das in Tests nicht nachstellen lässt. */
        internal var thumbnail: (Context, Uri) -> Bitmap = { c, uri -> c.contentResolver.loadThumbnail(uri, Size(512, 512), null) }

        suspend fun of(context: Context, m: Media): Print? = withContext(Dispatchers.IO) {
            val id = runCatching { context.contentResolver.openFileDescriptor(m.uri, "r")!!.use { fd -> FileInputStream(fd.fileDescriptor).use { id(it.channel) } } }.getOrElse {
                Log.w("Blickwinkel", "Datei nicht lesbar", it)
                return@withContext null
            }
            val small = runCatching { thumbnail(context, m.uri) }.getOrNull()
            if (small == null) Print(id) else Print(id, small.width.toFloat() / small.height, tiny(small))
        }

        /** Wie [id], liest aber jedes Byte: Danach wird gelöscht, ohne dass jemand jedes Bild einzeln ansieht. */
        fun whole(context: Context, uri: Uri): String? = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
                FileInputStream(fd.fileDescriptor).use { s ->
                    val hash = MessageDigest.getInstance("SHA-256")
                    val b = ByteArray(PART)
                    while (true) { val n = s.read(b); if (n < 0) break; hash.update(b, 0, n) }
                    Base64.encodeToString(hash.digest(), Base64.NO_WRAP)
                }
            }
        }.getOrNull()

        /** Länge plus je ein Megabyte vom Anfang, aus der Mitte und vom Ende; so geht es auch bei langen Videos schnell. */
        fun id(c: FileChannel): String {
            val size = c.size()
            val hash = MessageDigest.getInstance("SHA-256").apply { update("$size".toByteArray()) }
            val starts = if (size <= 3L * PART) (0 until size step PART.toLong()).toList() else listOf(0L, (size - PART) / 2, size - PART)
            for (s in starts) {
                val b = ByteBuffer.allocate(PART)
                while (b.hasRemaining() && c.read(b, s + b.position()) > 0) Unit
                b.flip()
                hash.update(b)
            }
            return Base64.encodeToString(hash.digest(), Base64.NO_WRAP)
        }

        /** Mittlere Helligkeit in 16 × 16 Feldern. */
        fun tiny(b: Bitmap): ByteArray? {
            if (b.width < N || b.height < N) return null
            val soft = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            val p = IntArray(b.width * b.height).also { soft.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
            val sum = LongArray(N * N)
            val count = IntArray(N * N)
            for (y in 0 until b.height) for (x in 0 until b.width) {
                val c = p[y * b.width + x]
                val i = y * N / b.height * N + x * N / b.width
                sum[i] += (299 * (c shr 16 and 255) + 587 * (c shr 8 and 255) + 114 * (c and 255)).toLong()
                count[i]++
            }
            return ByteArray(N * N) { (sum[it] / count[it] / 1000).toInt().toByte() }
        }
    }
}

/**
 * Merkt sich entschiedene Bilder dauerhaft, damit keines ein zweites Mal kommt, auch nicht als Kopie in einem
 * anderen Album oder unter neuer Nummer. Bleibt nur auf dem Handy, das Bild selbst wird nicht aufgehoben.
 */
class Memory(context: Context) {
    private class Entry(val keep: Boolean, val uri: String, val print: Print)

    private val file = File(context.filesDir, "entschieden.txt")
    private val all = LinkedHashMap<String, Entry>()
    private var loaded = false

    /** Vor allem anderen einmal aufrufen; nach Tausenden Entscheidungen ist die Datei ein paar Megabyte groß. */
    suspend fun load() {
        if (loaded) return
        val (found, lines) = withContext(Dispatchers.IO) {
            val found = LinkedHashMap<String, Entry>()
            var lines = 0
            runCatching {
                file.takeIf { it.exists() }?.forEachLine { line ->
                    lines++
                    if (line.startsWith(GONE)) found.remove(line.removePrefix(GONE)) else parse(line)?.let { found[it.print.id] = it }
                }
            }
            found to lines
        }
        all.putAll(found)
        loaded = true
        if (lines > 200 && lines > 2 * all.size) withContext(Dispatchers.IO) { tidy(found.values.toList()) }
    }

    private fun parse(line: String): Entry? = runCatching {
        val (k, uri, id, ratio, tiny) = line.split('|')
        Entry(k == "k", uri, Print(id, ratio.toFloat(), tiny.ifEmpty { null }?.let { Base64.decode(it, Base64.NO_WRAP) }))
    }.getOrNull()

    private fun Entry.line() = listOf(if (keep) "k" else "w", uri, print.id, print.ratio, print.tiny?.let { Base64.encodeToString(it, Base64.NO_WRAP) }.orEmpty()).joinToString("|")

    /** Nur anhängen: Das klappt auch bei fast vollem Speicher. Die Leerzeile vorweg trennt eine halb geschriebene Zeile ab. */
    private fun write(line: String) {
        runCatching { file.appendText("\n$line\n") }.onFailure { Log.w("Blickwinkel", "Entscheidung nicht gemerkt", it) }
    }

    fun add(uri: Uri, print: Print, keep: Boolean) {
        val e = Entry(keep, uri.toString(), print)
        all[print.id] = e
        write(e.line())
    }

    /** true = behalten, false = aussortiert, null = darüber wurde noch nicht entschieden. */
    fun kept(print: Print): Boolean? = all[print.id]?.keep

    /** Eine andere Datei, die aussieht wie etwas schon Entschiedenes: false = wie Aussortiertes, true = wie Behaltenes, null = neu. */
    fun like(print: Print): Boolean? {
        if (print.tiny == null) return null
        val same = all.values.filter { it.print.id != print.id && it.print.looksLike(print) }
        return if (same.isEmpty()) null else same.all { it.keep }
    }

    fun drop(print: Print) = remove { it.print.id == print.id }

    /** Zurückgeholt: Diese Bilder gelten nicht mehr als aussortiert. */
    fun restored(uris: Collection<Uri>) = uris.mapTo(HashSet()) { it.toString() }.let { back -> remove { !it.keep && it.uri in back } }

    /** Behaltenes, über das noch einmal entschieden werden soll. */
    fun dropKept(uris: Collection<Uri>) = uris.mapTo(HashSet()) { it.toString() }.let { these -> remove { it.keep && it.uri in these } }

    private fun remove(which: (Entry) -> Boolean) {
        val ids = all.values.filter(which).map { it.print.id }
        if (ids.isEmpty()) return
        ids.forEach(all::remove)
        write(ids.joinToString("\n") { GONE + it })
    }

    private fun tidy(entries: List<Entry>) = runCatching {
        val new = File(file.path + ".neu")
        new.bufferedWriter().use { w -> entries.forEach { w.write(it.line() + "\n") } }
        check(new.renameTo(file))
    }

    companion object {
        private const val GONE = "x|"

        /**
         * Nimmt die Entscheidungen einer Sicherung dazu, ohne hier schon Entschiedenes zu ändern. Erkannt werden Bilder am Inhalt;
         * die Adresse braucht nur das Zurückholen, sie darf also fehlen.
         */
        internal fun add(context: Context, lines: List<String>, to: (String) -> String?) {
            val file = File(context.filesDir, "entschieden.txt")
            fun id(l: String) = l.split('|').getOrNull(2)
            val known = if (file.exists()) file.readLines().mapNotNullTo(HashSet(), ::id) else emptySet()
            val gone = lines.filter { it.startsWith(GONE) }.mapTo(HashSet()) { it.removePrefix(GONE) }
            val more = lines.filter { l -> !l.startsWith(GONE) && id(l)?.let { it !in known && it !in gone } == true }.map { l -> l.split('|').toMutableList().also { it[1] = to(it[1]).orEmpty() }.joinToString("|") }
            if (more.isNotEmpty()) file.appendText("\n" + more.joinToString("\n", postfix = "\n"))
        }
    }
}
