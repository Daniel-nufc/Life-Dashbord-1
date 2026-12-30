package app.blickwinkel

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Palette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Filter aus den Farben eines anderen Fotos. */
data class OwnFilter(val name: String, val palette: Palette)

data class Shot(val uri: Uri, val time: Long, val imported: Boolean)

/** Alle Fotos dieser App samt Bearbeitung. Die Bilder selbst liegen in der Galerie, hier stehen nur Adresse und Einstellungen. */
object Library {
    /** Aufnahmen heißen nach Datum und Uhrzeit, auch beim Aufräumen überarbeitete; gespeicherte Bearbeitungen haben einen anderen Namen. */
    private val ORIGINAL = Regex("""Blickwinkel_\d{8}_\d{6}.*\.(jpe?g|heic)""", RegexOption.IGNORE_CASE)

    private fun prefs(context: Context) = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    /** Alles vergessen, was an einem Foto hängt; die eigenen Filter bleiben. true = steht so auf dem Speicher. */
    internal fun clear(context: Context) = prefs(context).edit().apply { prefs(context).all.keys.filter { it != FILTERS }.forEach(::remove) }.commit()

    /** Fotos, deren Bearbeitung die Karte von nah und fern braucht. */
    internal fun layered(context: Context) = prefs(context).all.filter { (k, v) -> k.startsWith(EDIT) && Edit.decode(v as? String)?.needsLayers == true }.keys.map { it.removePrefix(EDIT) }

    /** Zu welchen Fotos es eine Bearbeitung gibt. */
    internal fun edited(all: Map<String, *>) = all.keys.filter { it.startsWith(EDIT) }.map { it.removePrefix(EDIT) }

    private fun uriOf(key: String) = listOf(EDIT, CHOSEN, SAVED, MODEL, IMPORT).find { key.startsWith(it) }?.let { key.removePrefix(it) }

    /** Alle Fotos, zu denen etwas gemerkt ist. */
    internal fun uris(all: Map<String, *>) = all.keys.mapNotNull(::uriOf)

    internal fun without(all: Map<String, Any>, uris: Set<String>) = all.filterKeys { uriOf(it) !in uris }

    /** Dasselbe mit neuen Adressen, siehe [Moving]. Was keine mehr hat, fällt weg. */
    internal fun moved(all: Map<String, Any?>, to: (String) -> String?): Map<String, Any> = buildMap {
        for ((k, v) in all) {
            if (v == null || k == FILTERS || k.startsWith(COPY)) continue
            val kind = listOf(EDIT, CHOSEN, SAVED, MODEL, IMPORT).find { k.startsWith(it) }
            val key = if (kind == null) k else kind + (to(k.removePrefix(kind)) ?: continue)
            put(key, if (kind != SAVED) v else v.toString().lines().chunked(2).filter { it.size == 2 }.mapNotNull { (f, e) -> to(f)?.let { "$it\n$e" } }.ifEmpty { null }?.joinToString("\n") ?: continue)
        }
        // Die eigenen Filter hängen an keinem Foto
        all[FILTERS]?.let { put(FILTERS, it) }
    }

    /** Nimmt die eigenen Filter einer Sicherung dazu; gleiche gibt es nicht doppelt. */
    internal fun addFilters(context: Context, from: Map<String, Any?>) {
        val here = filters(context)
        val more = parseFilters(from[FILTERS] as? String).filter { n -> here.none { it.palette == n.palette } }
        if (more.isNotEmpty()) saveFilters(context, here + more.map { n -> if (here.any { it.name == n.name }) n.copy(name = n.name + " (alt)") else n })
    }

    private fun parseFilters(text: String?) = text.orEmpty().lines().mapNotNull { l -> Palette.decode(l.substringAfter('|'))?.let { OwnFilter(l.substringBefore('|'), it) } }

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

    /** Das neueste Foto; null auch dann, wenn die Galerie gerade nicht antwortet. */
    suspend fun last(context: Context): Uri? = try {
        all(context).firstOrNull()?.uri
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("Blickwinkel", "Galerie", e)
        null
    }

    fun edit(context: Context, uri: Uri): Edit = Edit.decode(prefs(context).getString(EDIT + uri, null)) ?: Edit()

    fun saveEdit(context: Context, uri: Uri, edit: Edit) = prefs(context).edit().putString(EDIT + uri, edit.encode()).apply()

    /** Steht alles Gemerkte wirklich auf dem Speicher? Android sagt es sonst nicht, wenn kein Platz mehr war. */
    suspend fun settled(context: Context): Boolean = withContext(Dispatchers.IO) { prefs(context).edit().commit() }

    /** Eigene Filter, der neueste zuerst. */
    fun filters(context: Context): List<OwnFilter> = parseFilters(prefs(context).getString(FILTERS, null))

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

    /** Alle Vorbilder, zu denen es ein eigenes Foto gibt. Was im Papierkorb liegt, zählt nicht: Die Pose hat dann wohl nicht geklappt. */
    suspend fun posed(context: Context): Set<String> = withContext(Dispatchers.IO) {
        val all = prefs(context).all.filterKeys { it.startsWith(MODEL) }.entries.associate { (k, v) -> Uri.parse(k.removePrefix(MODEL)) to v.toString().substringBefore(' ') }
        val where = Gallery.where(context, all.keys.toList())
        all.filterKeys { where[it] == Gallery.Where.GALLERY }.values.toSet()
    }

    /** Hat hier noch niemand einen Filter gewählt, weder die KI noch der Mensch? Dann darf die KI den ersten aussuchen. */
    fun isNew(context: Context, uri: Uri) = !prefs(context).contains(CHOSEN + uri) && edit(context, uri).let { it.look == Look.AUTO && it.palette == null && it.amount == 1f && it.tune.neutral }

    fun chosen(context: Context, uri: Uri) = prefs(context).edit().putBoolean(CHOSEN + uri, true).apply()

    /** Diese Fassung liegt jetzt als fertiges Foto in der Galerie. Abwechselnd Adresse und Bearbeitung, die neueste zuerst. */
    fun saved(context: Context, uri: Uri, edit: Edit, file: Uri) =
        prefs(context).edit().putString(SAVED + uri, (listOf(file.toString(), edit.encode()) + versions(context, uri).take(VERSIONS - 1).flatMap { (f, e) -> listOf(f, e) }).joinToString("\n")).apply()

    private fun versions(context: Context, uri: Uri): List<Pair<String, String>> = prefs(context).getString(SAVED + uri, null).orEmpty().lines().chunked(2).filter { it.size == 2 }.map { (f, e) -> f to e }

    /** Fassungen mit weichem Hintergrund sehen jetzt anders aus als die gespeicherten. */
    fun changed(context: Context, uri: Uri) {
        val left = versions(context, uri).filter { (_, e) -> Edit.decode(e)?.blur == 0f }
        prefs(context).edit().putString(SAVED + uri, left.joinToString("\n") { (f, e) -> "$f\n$e" }).apply()
    }

    /** Liegt genau diese Fassung schon in der Galerie? */
    suspend fun isSaved(context: Context, uri: Uri, edit: Edit): Boolean = withContext(Dispatchers.IO) {
        val now = Edit.decode(edit.encode())!!
        val files = versions(context, uri).filter { (_, e) -> Edit.decode(e)?.same(now) == true }.map { Uri.parse(it.first) }
        // In den Papierkorb geschoben oder gelöscht zählt nicht mehr
        files.isNotEmpty() && Gallery.where(context, files).containsValue(Gallery.Where.GALLERY)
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
        val number = uri.takeIf { it.authority == MediaStore.AUTHORITY }?.lastPathSegment?.toLongOrNull()
        // Eine eigene Aufnahme steht schon in der Bibliothek, ist immer lesbar und behält ihre Bearbeitung
        if (number != null) all(context).find { !it.imported && it.uri.lastPathSegment == number.toString() }?.let { return it.uri }
        val known = number != null && Gallery.access(context) == Gallery.Access.ALL
        val kept = known || runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
        val at = if (kept) uri else copyOf(context, uri)
        if (kept && all(context).none { it.uri == at }) import(context, at)
        welcome(context, at)
        return at
    }

    /** Ein Foto aus der Galerie hereinholen. Liegt es schon hier, auch über „Galerie“ geholt, bleibt es bei diesem Eintrag samt Bearbeitung. */
    suspend fun fetch(context: Context, uri: Uri): Uri {
        if (isImported(context, uri)) return uri
        val here = all(context).find { it.imported && it.uri.authority == MediaStore.AUTHORITY && LOCAL_PICKER in it.uri.pathSegments && it.uri.lastPathSegment == uri.lastPathSegment }
        return here?.uri ?: adopt(context, uri)
    }

    /** So nennt sich in Adressen der Fotoauswahl von Android, was auf dem Gerät selbst liegt; die Nummer dahinter ist die der Galerie. */
    private const val LOCAL_PICKER = "com.android.providers.media.photopicker"

    /** Dasselbe Bild noch einmal geteilt: Es gibt schon eine Kopie. Verglichen wird der Inhalt, denn manche Apps teilen alles unter derselben Adresse. */
    private suspend fun copyOf(context: Context, uri: Uri): Uri {
        val key = withContext(Dispatchers.IO) { Print.whole(context, uri) }?.let { COPY + it }
        // Hat Android seine Bilder neu nummeriert, zeigt die alte Adresse auf ein fremdes Bild
        val numbers = withContext(Dispatchers.IO) { Gallery.version(context) }.orEmpty()
        val old = key?.let { prefs(context).getString(it, null) }?.split("\n")?.takeIf { it.getOrNull(1) == numbers }?.let { Uri.parse(it[0]) }
        if (old != null && withContext(Dispatchers.IO) { Gallery.where(context, listOf(old)) }[old] == Gallery.Where.GALLERY) return old
        return PhotoStore.adopt(context, uri).also { if (key != null) prefs(context).edit().putString(key, "$it\n$numbers").apply() }
    }

    /** Rechnet die Karte (nah, fern, Motiv, Himmel) für ein Foto, das noch nie im Editor war, oder eine alte ohne Himmel. */
    suspend fun learnLayers(context: Context, uri: Uri, depth: suspend (Bitmap) -> Layers?) {
        try {
            val spots = edit(context, uri).spots
            withContext(Dispatchers.IO) { DepthStore.load(context, uri, spots) }?.let { if (it.subject != null && it.sky != null) return }
            val raw = PhotoStore.load(context, uri, 1600)
            depth(withContext(Dispatchers.IO) { PatchStore.apply(context, uri, raw, spots) })?.let { withContext(Dispatchers.IO) { DepthStore.save(context, uri, it, spots) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // Dann bleibt der Effekt bei diesem Foto weg
            Log.w("Blickwinkel", "Karte", e)
        }
    }

    /** Alle [to] sehen danach aus wie [from]. */
    fun copyLook(context: Context, from: Uri, to: List<Uri>) {
        val model = edit(context, from)
        // Auch das Vorbild steht jetzt fest: Sonst bekäme es beim ersten Öffnen noch einen anderen Filter
        chosen(context, from)
        for (uri in to) {
            saveEdit(context, uri, edit(context, uri).colorsOf(model))
            chosen(context, uri)
        }
    }

    /** Unter „Fotos“, aber noch nie bearbeitet, etwa weil es in einem Ausflug lag. Die Stimmung trägt der Editor schon beim bloßen Ansehen ein. */
    fun isPlain(context: Context, uri: Uri) =
        isImported(context, uri) && !prefs(context).contains(CHOSEN + uri) && edit(context, uri).copy(mood = null, face = null).let { it == Edit(look = Look.ORIGINAL) || it == Edit() }

    fun isImported(context: Context, uri: Uri) = prefs(context).contains(IMPORT + uri)

    /**
     * Eigene Aufnahmen kommen mit ihrer RAW-Datei in den Papierkorb, die Bearbeitung bleibt solange liegen.
     * Fotos aus der Galerie werden nur hier vergessen. Liefert, was Android erst nach einer Rückfrage erlaubt,
     * etwa Aufnahmen von vor einer Neuinstallation.
     */
    suspend fun remove(context: Context, shots: List<Shot>): List<Gallery.Gone> = withContext(Dispatchers.IO) {
        for (s in shots.filter { it.imported }) {
            runCatching { context.contentResolver.releasePersistableUriPermission(s.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            // Seine Schieflage bleibt gemerkt: Die Schätze richten es damit gerade
            forget(context, s.uri, tilt = false)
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

    private fun forget(context: Context, uri: Uri, tilt: Boolean = true) {
        prefs(context).edit().apply { for (k in listOf(IMPORT, EDIT, CHOSEN, SAVED, MODEL)) remove(k + uri) }.apply()
        if (tilt) PhotoStore.forgetTilt(context, uri)
        DepthStore.forget(context, uri)
        PatchStore.forget(context, uri)
    }

    /** Vergisst Fotos, die es nirgends mehr gibt, auch nicht im Papierkorb: Bearbeitung, Tiefenkarte, geputzte Stücke. */
    suspend fun sweep(context: Context) = withContext(Dispatchers.IO) {
        runCatching { sweepAll(context) }.onFailure { if (it is CancellationException) throw it else Log.w("Blickwinkel", "Aufräumen beim Start", it) }
    }

    private suspend fun sweepAll(context: Context) {
        PhotoStore.tidyCache(context)
        // Fehlte beim Umzug der Platz, ist er jetzt vielleicht da
        if (!Moving.settled(context)) Moving.check(context)
        if (!Moving.settled(context)) return
        Moving.settle(context)
        Moving.remember(context)
        DepthStore.trim(context, layered(context))
        // Ohne vollen Zugriff zeigt Android ältere Aufnahmen vielleicht nur nicht an
        if (Gallery.access(context) != Gallery.Access.ALL) return
        if (all(context).none { !it.imported }) return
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
    private const val VERSIONS = 3
    private const val COPY = "copy:"
    private const val MODEL = "model:"
    private const val IMPORT = "import:"
}
