package app.blickwinkel

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Palette
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Filter aus den Farben eines anderen Fotos. */
data class OwnFilter(val name: String, val palette: Palette)

data class Shot(val uri: Uri, val time: Long, val imported: Boolean)

/** Alle Fotos dieser App samt Bearbeitung. Die Bilder selbst liegen in der Galerie, hier stehen nur Adresse und Einstellungen. */
object Library {
    /** Aufnahmen heißen nach Datum und Uhrzeit; gespeicherte Bearbeitungen haben einen anderen Namen. */
    private val ORIGINAL = Regex("""Blickwinkel_\d{8}_\d{6}.*\.jpe?g""", RegexOption.IGNORE_CASE)

    private fun prefs(context: Context) = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    fun isOriginal(name: String) = ORIGINAL.matches(name)

    fun rawName(name: String) = name.substringBeforeLast('.') + ".dng"

    suspend fun all(context: Context): List<Shot> = withContext(Dispatchers.IO) {
        val taken = buildList {
            val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED)
            val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            context.contentResolver.query(images, columns, "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf(PhotoStore.FOLDER + "%"), null)?.use { c ->
                while (c.moveToNext()) if (isOriginal(c.getString(1).orEmpty())) add(Shot(ContentUris.withAppendedId(images, c.getLong(0)), c.getLong(2) * 1000, false))
            }
        }
        val imported = prefs(context).all.mapNotNull { (k, v) -> if (k.startsWith(IMPORT) && v is Long) Shot(Uri.parse(k.removePrefix(IMPORT)), v, true) else null }
        (taken + imported).sortedByDescending { it.time }
    }

    fun edit(context: Context, uri: Uri): Edit = Edit.decode(prefs(context).getString(EDIT + uri, null)) ?: Edit()

    fun saveEdit(context: Context, uri: Uri, edit: Edit) = prefs(context).edit().putString(EDIT + uri, edit.encode()).apply()

    /** Eigene Filter, der neueste zuerst. */
    fun filters(context: Context): List<OwnFilter> = prefs(context).getString(FILTERS, null).orEmpty().lines().mapNotNull { l -> Palette.decode(l.substringAfter('|'))?.let { OwnFilter(l.substringBefore('|'), it) } }

    fun addFilter(context: Context, p: Palette): OwnFilter {
        val old = filters(context)
        old.find { it.palette == p }?.let { return it }
        val n = (old.mapNotNull { it.name.substringAfterLast(' ').toIntOrNull() }.maxOrNull() ?: 0) + 1
        return OwnFilter("Eigener $n", p).also { saveFilters(context, listOf(it) + old) }
    }

    fun removeFilter(context: Context, f: OwnFilter) = saveFilters(context, filters(context) - f)

    private fun saveFilters(context: Context, all: List<OwnFilter>) = prefs(context).edit().putString(FILTERS, all.joinToString("\n") { "${it.name}|${it.palette.encode()}" }).apply()

    /** Mit welchem Vorbild ein Foto entstanden ist. */
    fun saveTemplate(context: Context, uri: Uri, id: String, flip: Boolean) = prefs(context).edit().putString(MODEL + uri, "$id $flip").apply()

    fun template(context: Context, uri: Uri): Pair<String, Boolean>? = prefs(context).getString(MODEL + uri, null)?.split(' ')?.takeIf { it.size == 2 }?.let { it[0] to it[1].toBoolean() }

    /** Hat hier noch niemand einen Filter gewählt, weder die KI noch der Mensch? Dann darf die KI den ersten aussuchen. */
    fun isNew(context: Context, uri: Uri) = !prefs(context).contains(CHOSEN + uri) && edit(context, uri).let { it.look == Look.AUTO && it.palette == null && it.amount == 1f && it.tune.neutral }

    fun chosen(context: Context, uri: Uri) = prefs(context).edit().putBoolean(CHOSEN + uri, true).apply()

    /** Diese Fassung liegt jetzt als fertiges Foto in der Galerie. */
    fun saved(context: Context, uri: Uri, edit: Edit, file: Uri) = prefs(context).edit().putString(SAVED + uri, "$file\n${edit.encode()}").apply()

    /** Liegt genau diese Fassung schon in der Galerie? */
    suspend fun isSaved(context: Context, uri: Uri, edit: Edit): Boolean = withContext(Dispatchers.IO) {
        val (file, old) = prefs(context).getString(SAVED + uri, null)?.split("\n", limit = 2)?.takeIf { it.size == 2 } ?: return@withContext false
        // In den Papierkorb geschoben oder gelöscht zählt nicht mehr
        Edit.decode(old)?.same(Edit.decode(edit.encode())!!) == true && Uri.parse(file).let { Gallery.where(context, listOf(it))[it] == Gallery.Where.GALLERY }
    }

    /** Foto aus der Galerie dazunehmen; die Leseerlaubnis bleibt auch nach einem Neustart. */
    fun import(context: Context, uri: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        prefs(context).edit().putLong(IMPORT + uri, System.currentTimeMillis()).apply()
    }

    /** Ein fremdes Foto kommt erst mal ohne Filter herein, nur gerade gerückt. */
    suspend fun welcome(context: Context, uri: Uri) {
        if (edit(context, uri) != Edit()) return
        PhotoStore.learnTilt(context, uri)
        saveEdit(context, uri, Edit(look = Look.ORIGINAL))
    }

    /**
     * Ein aus einer anderen App geteiltes Foto zum Bearbeiten. Liefert die Adresse, unter der es auch morgen noch da ist:
     * die aus der Galerie, wenn die App sie lesen darf, sonst eine Kopie, denn die Leseerlaubnis der anderen App ist nur geliehen.
     */
    suspend fun adopt(context: Context, uri: Uri): Uri {
        val known = uri.authority == MediaStore.AUTHORITY && uri.lastPathSegment?.toLongOrNull() != null && Gallery.access(context) == Gallery.Access.ALL
        val kept = known || runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
        val at = if (kept) uri else PhotoStore.adopt(context, uri)
        // Eine eigene Aufnahme steht schon in der Bibliothek und behält ihre Bearbeitung
        if (kept && all(context).none { it.uri == at }) import(context, at)
        welcome(context, at)
        return at
    }

    /** Alle [to] sehen danach aus wie [from]. */
    fun copyLook(context: Context, from: Uri, to: List<Uri>) {
        val model = edit(context, from)
        for (uri in to) {
            saveEdit(context, uri, edit(context, uri).colorsOf(model))
            chosen(context, uri)
        }
    }

    fun isImported(context: Context, uri: Uri) = prefs(context).contains(IMPORT + uri)

    /**
     * Eigene Aufnahmen kommen mit ihrer RAW-Datei in den Papierkorb, die Bearbeitung bleibt solange liegen.
     * Fotos aus der Galerie werden nur hier vergessen. Liefert, was Android erst nach einer Rückfrage erlaubt,
     * etwa Aufnahmen von vor einer Neuinstallation.
     */
    suspend fun remove(context: Context, shots: List<Shot>): List<Gallery.Gone> = withContext(Dispatchers.IO) {
        for (s in shots.filter { it.imported }) {
            runCatching { context.contentResolver.releasePersistableUriPermission(s.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            forget(context, s.uri)
        }
        val files = shots.filter { !it.imported }.flatMap { files(context, it.uri) }
        val asked = files.filter { f ->
            runCatching { context.contentResolver.update(f.uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, 1) }, null, null) }
            Gallery.where(context, listOf(f.uri))[f.uri] == Gallery.Where.GALLERY
        }
        // Unter „Aufräumen“, „Papierkorb“ lässt es sich zurückholen
        Gallery.trashed(context, files - asked.toSet())
        asked
    }

    /** Das Foto und die RAW-Datei derselben Aufnahme: Die ist groß und in der Bibliothek nicht zu sehen. */
    private fun files(context: Context, uri: Uri): List<Gallery.Gone> {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns._ID)
        var name = ""
        val photo = Gallery.Gone(uri, context.contentResolver.query(uri, columns, null, null, null)?.use { if (it.moveToFirst()) { name = it.getString(1).orEmpty(); it.getLong(0) } else null } ?: 0, 0)
        if (!isOriginal(name)) return listOf(photo)
        val raw = context.contentResolver.query(images, columns, "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf(rawName(name), PhotoStore.FOLDER + "%"), null)
            ?.use { c -> buildList { while (c.moveToNext()) add(Gallery.Gone(ContentUris.withAppendedId(images, c.getLong(2)), c.getLong(0), 0)) } }
        return listOf(photo) + raw.orEmpty()
    }

    private fun forget(context: Context, uri: Uri) {
        prefs(context).edit().apply { for (k in listOf(IMPORT, EDIT, CHOSEN, SAVED, MODEL)) remove(k + uri) }.apply()
        PhotoStore.forgetTilt(context, uri)
        DepthStore.forget(context, uri)
        PatchStore.forget(context, uri)
    }

    /** Vergisst Fotos, die es nirgends mehr gibt, auch nicht im Papierkorb: Bearbeitung, Tiefenkarte, geputzte Stücke. */
    suspend fun sweep(context: Context) = withContext(Dispatchers.IO) {
        PhotoStore.tidyCache(context)
        // Ohne vollen Zugriff zeigt Android ältere Aufnahmen vielleicht nur nicht an
        if (Gallery.access(context) != Gallery.Access.ALL) return@withContext
        if (all(context).none { !it.imported }) return@withContext
        val withTrash = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
        val own = MediaStore.Images.Media.EXTERNAL_CONTENT_URI.toString()
        for (key in prefs(context).all.keys.filter { it.startsWith(EDIT + own) }) {
            val uri = Uri.parse(key.removePrefix(EDIT))
            // Nur wenn die Galerie sicher antwortet, dass das Foto weg ist
            val gone = runCatching { context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), withTrash, null)?.use { it.count == 0 } }.getOrNull() == true
            if (gone) forget(context, uri)
        }
    }

    private const val FILTERS = "filters"
    private const val EDIT = "edit:"
    private const val CHOSEN = "chosen:"
    private const val SAVED = "saved:"
    private const val MODEL = "model:"
    private const val IMPORT = "import:"
}
