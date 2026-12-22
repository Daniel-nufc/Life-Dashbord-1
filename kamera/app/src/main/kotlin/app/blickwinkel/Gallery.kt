package app.blickwinkel

import android.Manifest
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Ein Foto oder Video aus der Galerie des Handys. */
data class Media(val uri: Uri, val name: String, val folder: String, val size: Long, val time: Long, val video: Boolean, val seconds: Int = 0, val favorite: Boolean = false) {
    /** Name des Albums, wie ihn die Galerie zeigt. */
    val album get() = folder.trimEnd('/').substringAfterLast('/').ifEmpty { "Ohne Album" }
    val own get() = folder.startsWith(PhotoStore.FOLDER)
}

data class Album(val name: String, val count: Int, val size: Long)

enum class Pile(val title: String) { PHOTOS("Fotos"), SCREENSHOTS("Screenshots"), VIDEOS("Videos") }

enum class Order(val title: String) { BIG("Größte zuerst"), OLD("Älteste zuerst"), NEW("Neueste zuerst") }

/**
 * Die Galerie zum Aufräumen. Die App selbst löscht nie: Aussortiertes wird nur vorgemerkt,
 * Papierkorb und endgültiges Löschen laufen über die Rückfrage von Android.
 */
object Gallery {
    /** Aussortiert, aber noch in der Galerie ([time] = 0), oder seit [time] im Papierkorb. */
    data class Gone(val uri: Uri, val size: Long, val time: Long)

    private const val KEPT = "kept"
    private const val QUEUE = "queue:"
    private const val TRASH = "trash:"
    private const val DAY = 24 * 3600 * 1000L

    /** So lange hebt Android den Papierkorb auf. */
    const val TRASH_DAYS = 30

    private fun prefs(context: Context) = context.getSharedPreferences("gallery", Context.MODE_PRIVATE)

    val permissions: Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.READ_MEDIA_IMAGES)
            add(Manifest.permission.READ_MEDIA_VIDEO)
            if (Build.VERSION.SDK_INT >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        } else add(Manifest.permission.READ_EXTERNAL_STORAGE)
        add(Manifest.permission.ACCESS_MEDIA_LOCATION)
    }.toTypedArray()

    enum class Access { NONE, SOME, ALL }

    fun access(context: Context): Access {
        fun has(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        return when {
            has(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE) -> Access.ALL
            Build.VERSION.SDK_INT >= 34 && has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Access.SOME
            else -> Access.NONE
        }
    }

    /** Alles, worüber noch nicht entschieden wurde. */
    suspend fun open(context: Context, pile: Pile, order: Order): List<Media> = withContext(Dispatchers.IO) {
        val kept = prefs(context).getStringSet(KEPT, null).orEmpty()
        val queued = queue(context).mapTo(HashSet()) { it.uri }
        sort(all(context, pile).filter { it.uri.toString() !in kept && it.uri !in queued }, order)
    }

    /** Fotos aus dieser App sind groß und neu und würden sonst immer vorne stehen, darum kommen sie zuletzt. */
    fun sort(all: List<Media>, order: Order) = when (order) {
        Order.BIG -> all.sortedByDescending { it.size }
        Order.OLD -> all.sortedBy { it.time }
        Order.NEW -> all.sortedByDescending { it.time }
    }.sortedBy { it.own }

    /** Alben, das mit dem meisten Speicher zuerst. */
    fun albums(all: List<Media>) = all.groupBy { it.album }.map { (name, m) -> Album(name, m.size, m.sumOf { it.size }) }.sortedByDescending { it.size }

    private fun all(context: Context, pile: Pile): List<Media> = buildList {
        val video = pile == Pile.VIDEOS
        val table = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val columns = listOfNotNull(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.IS_FAVORITE, MediaStore.MediaColumns.DURATION.takeIf { video },
        ).toTypedArray()
        context.contentResolver.query(table, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val folder = c.getString(2).orEmpty()
                if (!video && isScreenshot(folder, c.getString(1).orEmpty()) != (pile == Pile.SCREENSHOTS)) continue
                val time = c.getLong(4).takeIf { it > 0 } ?: (c.getLong(5) * 1000)
                add(Media(ContentUris.withAppendedId(table, c.getLong(0)), c.getString(1).orEmpty(), folder, c.getLong(3), time, video, if (video) (c.getLong(7) / 1000).toInt() else 0, c.getInt(6) == 1))
            }
        }
    }

    fun isScreenshot(folder: String, name: String) = "screenshot" in folder.lowercase() || name.lowercase().startsWith("screenshot")

    /** Bewegungsfotos enthalten ein kurzes Video, das beim Verkleinern verloren geht. */
    suspend fun isMotionPhoto(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.XMP), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getBlob(0)?.let { x -> String(x).let { "MotionPhoto" in it || "MicroVideo" in it } } else null
            }
        }.getOrNull() ?: false
    }

    suspend fun picture(context: Context, m: Media): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { if (m.video) context.contentResolver.loadThumbnail(m.uri, Size(1080, 1440), null) else PhotoStore.load(context, m.uri, 1400) }.getOrNull()
    }

    fun keep(context: Context, uri: Uri) = prefs(context).let { p -> p.edit().putStringSet(KEPT, p.getStringSet(KEPT, null).orEmpty() + uri.toString()).apply() }

    fun discard(context: Context, uri: Uri, size: Long) = prefs(context).edit().putLong(QUEUE + uri, size).apply()

    /** Entscheidung zurücknehmen. */
    fun undo(context: Context, uri: Uri) = prefs(context).let { p -> p.edit().remove(QUEUE + uri).putStringSet(KEPT, p.getStringSet(KEPT, null).orEmpty() - uri.toString()).apply() }

    /** Auch Behaltenes wieder zeigen. */
    fun startOver(context: Context) = prefs(context).edit().remove(KEPT).apply()

    fun queue(context: Context): List<Gone> = prefs(context).all.mapNotNull { (k, v) -> if (k.startsWith(QUEUE) && v is Long) Gone(Uri.parse(k.removePrefix(QUEUE)), v, 0) else null }

    /** Was im Papierkorb liegt; nach [TRASH_DAYS] Tagen hat Android es selbst gelöscht. */
    fun trash(context: Context, now: Long = System.currentTimeMillis()): List<Gone> = prefs(context).all.mapNotNull { (k, v) ->
        if (!k.startsWith(TRASH) || v !is String) return@mapNotNull null
        val (size, time) = v.split('|').map { it.toLong() }
        Gone(Uri.parse(k.removePrefix(TRASH)), size, time).takeIf { now - time < TRASH_DAYS * DAY }
    }.sortedByDescending { it.time }

    fun askTrash(context: Context, all: List<Gone>): PendingIntent = MediaStore.createTrashRequest(context.contentResolver, all.map { it.uri }, true)

    fun askRestore(context: Context, all: List<Gone>): PendingIntent = MediaStore.createTrashRequest(context.contentResolver, all.map { it.uri }, false)

    fun askDelete(context: Context, all: List<Gone>): PendingIntent = MediaStore.createDeleteRequest(context.contentResolver, all.map { it.uri })

    /** Erst aufrufen, wenn Android die Rückfrage mit Ja beantwortet hat. */
    fun trashed(context: Context, all: List<Gone>, now: Long = System.currentTimeMillis()) = prefs(context).edit().apply {
        all.forEach { remove(QUEUE + it.uri).putString(TRASH + it.uri, "${it.size}|$now") }
    }.apply()

    fun forget(context: Context, all: List<Gone>) = prefs(context).edit().apply { all.forEach { remove(QUEUE + it.uri).remove(TRASH + it.uri) } }.apply()

    /** Einträge, deren Datei es nicht mehr gibt (z. B. in der Samsung-Galerie gelöscht), aus der Merkliste nehmen. */
    suspend fun clean(context: Context) = withContext(Dispatchers.IO) {
        forget(context, queue(context).filter { g ->
            runCatching { context.contentResolver.query(g.uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count == 0 } }.getOrNull() ?: false
        })
    }
}

fun sizeText(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(java.util.Locale.GERMANY, bytes / 1e9)
    bytes >= 10_000_000 -> "${Math.round(bytes / 1e6)} MB"
    bytes >= 1_000_000 -> "%.1f MB".format(java.util.Locale.GERMANY, bytes / 1e6)
    else -> "${Math.round(bytes / 1e3)} KB"
}
