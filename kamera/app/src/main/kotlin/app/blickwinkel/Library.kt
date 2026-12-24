package app.blickwinkel

import android.content.ContentUris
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
        Edit.decode(old)?.same(Edit.decode(edit.encode())!!) == true && runCatching { context.contentResolver.query(Uri.parse(file), arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count > 0 } }.getOrNull() == true
    }

    /** Foto aus der Galerie dazunehmen; die Leseerlaubnis bleibt auch nach einem Neustart. */
    fun import(context: Context, uri: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        prefs(context).edit().putLong(IMPORT + uri, System.currentTimeMillis()).apply()
    }

    fun isImported(context: Context, uri: Uri) = prefs(context).contains(IMPORT + uri)

    /** Eigene Aufnahmen werden wirklich gelöscht, importierte Fotos nur aus der Bibliothek genommen. */
    suspend fun remove(context: Context, shot: Shot) = withContext(Dispatchers.IO) {
        if (shot.imported) runCatching { context.contentResolver.releasePersistableUriPermission(shot.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        else {
            val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val name = context.contentResolver.query(shot.uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            context.contentResolver.delete(shot.uri, null, null)
            // Die RAW-Datei derselben Aufnahme ist groß und in der Bibliothek nicht zu sehen
            if (name != null && isOriginal(name)) context.contentResolver.delete(
                images, "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf(rawName(name), PhotoStore.FOLDER + "%"),
            )
        }
        prefs(context).edit().remove(IMPORT + shot.uri).remove(EDIT + shot.uri).remove(CHOSEN + shot.uri).remove(SAVED + shot.uri).remove(MODEL + shot.uri).apply()
        PhotoStore.forgetTilt(context, shot.uri)
        DepthStore.forget(context, shot.uri)
        PatchStore.forget(context, shot.uri)
    }

    /** Räumt geputzte Stücke von Fotos weg, die es nirgends mehr gibt, auch nicht im Papierkorb. */
    suspend fun sweep(context: Context) = withContext(Dispatchers.IO) {
        // Zeigt die Galerie gar kein Foto von uns, fehlt eher der Zugriff als das Foto
        if (all(context).none { !it.imported }) return@withContext
        val withTrash = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
        val own = MediaStore.Images.Media.EXTERNAL_CONTENT_URI.toString()
        for (key in prefs(context).all.keys.filter { it.startsWith(EDIT + own) }) {
            val uri = Uri.parse(key.removePrefix(EDIT))
            // Nur wenn die Galerie sicher antwortet, dass das Foto weg ist
            val gone = runCatching { context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), withTrash, null)?.use { it.count == 0 } }.getOrNull() == true
            if (gone) {
                PatchStore.forget(context, uri)
                DepthStore.forget(context, uri)
            }
        }
    }

    private const val FILTERS = "filters"
    private const val EDIT = "edit:"
    private const val CHOSEN = "chosen:"
    private const val SAVED = "saved:"
    private const val MODEL = "model:"
    private const val IMPORT = "import:"
}
