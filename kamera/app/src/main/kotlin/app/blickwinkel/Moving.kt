package app.blickwinkel

import android.content.ContentUris
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.security.MessageDigest

/**
 * Findet Fotos unter ihrer neuen Nummer wieder. Alles, was sich die App zu einem Foto merkt, hängt an dessen Nummer in der Bilderliste von
 * Android. Baut Android die Liste neu auf oder zieht man auf ein neues Handy um, gehört die alte Nummer zu einem anderen Bild.
 * Name und Größe der Datei bleiben dagegen gleich. [old]: Nummer → Name und Größe von damals, [new]: von jetzt. [strange]: Adressen anderer Apps behalten.
 */
class Numbers(private val old: Map<Long, String>, new: Map<Long, String>, private val strange: Boolean) {
    private val at = new.entries.groupBy({ it.value }, { it.key })

    /** Die neue Adresse, null = das Foto gibt es hier nicht. */
    fun of(uri: String): String? {
        val u = Uri.parse(uri)
        if (u.authority != MediaStore.AUTHORITY) return uri.takeIf { strange }
        val id = u.lastPathSegment?.toLongOrNull() ?: return null
        val now = at[old[id] ?: return null].orEmpty()
        // Zwei Dateien mit gleichem Namen und gleicher Größe sind so gut wie sicher dasselbe Bild
        return ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, if (id in now) id else now.minOrNull() ?: return null).toString()
    }
}

object Moving {
    private fun file(context: Context) = File(context.filesDir, "namen.txt")

    /** Nummer → Größe und Name aller Bilder, die Android gerade zeigt, auch im Papierkorb. null = Android antwortet nicht. */
    fun now(context: Context): Map<Long, String>? = runCatching {
        val args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DISPLAY_NAME)
        context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, columns, args, null)?.use { c ->
            buildMap { while (c.moveToNext()) if (c.getLong(1) > 0) put(c.getLong(0), sign(c.getLong(1), c.getString(2).orEmpty())) }
        }
    }.getOrNull()

    /** Im Papierkorb stellt Android dem Namen etwas voran. */
    private fun sign(size: Long, name: String) = "$size\t${name.replace(Regex("^\\.trashed-\\d+-"), "").replace(Regex("[\\t\\r\\n]"), " ")}"

    internal fun write(names: Map<Long, String>) = names.entries.joinToString("\n", postfix = "\n") { (id, sign) -> "$id\t$sign" }

    internal fun read(lines: List<String>): Map<Long, String> = buildMap { for (l in lines) l.substringBefore('\t').toLongOrNull()?.let { put(it, l.substringAfter('\t')) } }

    /** Beim Start und beim Verlassen: aufschreiben, welches Foto gerade welche Nummer hat. */
    fun remember(context: Context) {
        // Sonst ginge verloren, welches Foto welche alte Nummer hatte
        if (!settled(context)) return
        write(context)
    }

    /** Alles Gemerkte gehört zu den Nummern, die Android gerade benutzt. false = ein Umzug steht noch aus, oder Android antwortet nicht: dann nichts wegräumen. */
    fun settled(context: Context): Boolean {
        val version = Gallery.version(context) ?: return false
        return !context.filesDir.resolve(CLEARING).exists() && file(context).let { f -> !f.exists() || runCatching { f.useLines { it.firstOrNull() } }.getOrNull() == version }
    }

    @Synchronized
    private fun write(context: Context) {
        val version = Gallery.version(context) ?: return
        val now = now(context) ?: return
        runCatching {
            val f = file(context)
            val before = if (f.exists()) f.readLines() else emptyList()
            // Ohne vollen Zugriff zeigt Android nur einen Teil, dann bleibt das Alte dazu stehen
            val all = if (Gallery.access(context) == Gallery.Access.ALL || before.firstOrNull() != version) now else read(before.drop(1)) + now
            val text = version + "\n" + write(all)
            if (text != before.joinToString("\n", postfix = "\n")) put(f, text)
        }.onFailure { Log.w("Blickwinkel", "Nummern nicht gemerkt", it) }
    }

    /** Erst fertig schreiben, dann tauschen: Eine halbe Datei soll nie gelten. */
    internal fun put(file: File, text: String) {
        val part = File(file.path + ".neu")
        part.writeText(text)
        check(part.renameTo(file))
    }

    /** So viele Tage lang wird nach einem Umzug noch nach Fotos gesucht: Android baut seine Liste erst nach und nach wieder auf. */
    private const val DAYS = 21
    /** Und so viele, wenn sich die Ablage kein einziges Mal lesen ließ. */
    private const val MOST_DAYS = 120
    private const val WAITING = "umzug-"
    private const val CLEARING = "umzug.leeren"

    private fun waiting(context: Context) = context.filesDir.listFiles { f -> f.name.startsWith(WAITING) && f.extension == "zip" }.orEmpty().sortedBy { it.name }

    /**
     * Ganz am Anfang aufrufen, bevor jemand eine Bearbeitung liest. Hat Android neu nummeriert, kommt alles Gemerkte in eine Sicherung
     * und von dort unter den neuen Nummern zurück. Bricht es irgendwo ab, geht es beim nächsten Start weiter.
     */
    @Synchronized
    fun check(context: Context) {
        val part = context.filesDir.resolve(WAITING + "neu")
        runCatching {
            val f = file(context)
            val clearing = context.filesDir.resolve(CLEARING)
            if (clearing.exists()) clear(context, clearing)
            val version = Gallery.version(context) ?: return
            if (!f.exists() || f.useLines { it.firstOrNull() } == version) return
            Log.i("Blickwinkel", "Android hat neu nummeriert, die Bearbeitungen ziehen um")
            val names = read(f.readLines().drop(1))
            part.outputStream().use { Backup.pack(context, it, names, inside = true) }
            check(part.renameTo(context.filesDir.resolve("$WAITING${System.currentTimeMillis()}.zip")))
            // Ab hier ist alles sicher verpackt, das Alte darf weg
            check(f.renameTo(clearing))
            clear(context, clearing)
            settle(context)
            write(context)
        }.onFailure {
            part.delete()
            Log.w("Blickwinkel", "Umzug", it)
        }
    }

    private fun clear(context: Context, clearing: File) {
        val done = Library.clear(context) && PhotoStore.tilts(context).edit().clear().commit()
        check(done) { "kein Platz" }
        for (folder in listOf("geputzt", "tiefe")) context.filesDir.resolve(folder).deleteRecursively()
        clearing.delete()
    }

    private var looked = 0L

    /** Wie [settle], aber nur alle paar Minuten: Bei Tausenden Fotos dauert das Nachsehen. */
    fun settleNow(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (looked != 0L && now - looked < 5 * 60_000L) return
        looked = now
        settle(context)
    }

    /** Holt zurück, was noch auf seine Fotos wartet. */
    @Synchronized
    fun settle(context: Context) {
        val all = waiting(context)
        if (all.isEmpty()) return
        val clearing = context.filesDir.resolve(CLEARING)
        // Erst fertig leeren: Sonst nähme der nächste Start alles wieder weg, was hier zurückkommt
        if (clearing.exists() && runCatching { clear(context, clearing) }.isFailure) return
        for (f in all) {
            // Was schon zurück ist, kommt kein zweites Mal: Vielleicht wurde es inzwischen absichtlich entfernt
            val list = File(f.path + ".da")
            val back = runCatching { list.readLines().toSet() }.getOrDefault(emptySet())
            val r = runCatching { f.inputStream().use { Backup.unpack(context, it, strange = true, skip = back) } }.onFailure { Log.w("Blickwinkel", "Umzug", it) }.getOrNull()
            val age = (System.currentTimeMillis() - f.lastModified()) / 86_400_000L
            if (r != null && (r.open == 0 || age >= DAYS) || age >= MOST_DAYS) {
                f.delete()
                list.delete()
            } else if (r != null) runCatching { list.writeText((back + r.back).joinToString("\n")) }
        }
    }

    private const val NAME = 24

    /** Unter diesem Namen liegen Dateien, die zu [uri] gehören. */
    fun name(uri: String): String = MessageDigest.getInstance("SHA-256").digest(uri.toByteArray()).take(NAME / 2).joinToString("") { "%02x".format(it) }

    internal fun SharedPreferences.Editor.any(k: String, v: Any?) {
        @Suppress("UNCHECKED_CAST")
        when (v) {
            is String -> putString(k, v)
            is Long -> putLong(k, v)
            is Int -> putInt(k, v)
            is Float -> putFloat(k, v)
            is Boolean -> putBoolean(k, v)
            is Set<*> -> putStringSet(k, v as Set<String>)
        }
    }
}
