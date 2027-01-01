package app.blickwinkel

import android.Manifest
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import app.blickwinkel.composer.SLOW_MS
import app.blickwinkel.composer.Sight
import app.blickwinkel.composer.series
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Ein Foto oder Video aus der Galerie des Handys. [dated]: [time] ist wirklich die Aufnahmezeit und nicht nur, wann die Datei aufs Handy kam. */
data class Media(val uri: Uri, val name: String, val folder: String, val size: Long, val time: Long, val video: Boolean, val seconds: Int = 0, val favorite: Boolean = false, val dated: Boolean = true) {
    /** Name des Albums, wie ihn die Galerie zeigt. */
    val album get() = folder.trimEnd('/').substringAfterLast('/').ifEmpty { "Ohne Album" }
    /** Liegt im Ordner einer anderen App, zum Beispiel WhatsApp. */
    val chat get() = folder.startsWith("Android/")
    val own get() = folder.startsWith(PhotoStore.FOLDER)
    val raw get() = name.endsWith(".dng", ignoreCase = true)
    /** Lässt sich als kleineres Foto neu speichern. Ein GIF verlöre dabei seine Bewegung, eine RAW-Datei ihren Sinn. */
    val still get() = !video && name.substringAfterLast('.').lowercase() !in setOf("gif", "dng", "webp")
}

data class Album(val name: String, val count: Int, val size: Long)

enum class Pile(val title: String) { PHOTOS("Fotos"), SCREENSHOTS("Screenshots"), VIDEOS("Videos") }

/** [short]: für den Knopf, drei davon stehen nebeneinander. */
enum class Order(val title: String, val short: String, val hint: String) {
    BIG("Größte zuerst", "Größte", "Macht am schnellsten Platz"),
    RANDOM("Gemischt", "Gemischt", "Jedes Mal neu durcheinander"),
    NEW("Neueste zuerst", "Neueste", "Von heute nach früher"),
    OLD("Älteste zuerst", "Älteste", "Von früher nach heute"),
}

/**
 * Die Galerie zum Aufräumen. Die App selbst löscht nie: Aussortiertes wird nur vorgemerkt,
 * Papierkorb und endgültiges Löschen laufen über die Rückfrage von Android.
 */
object Gallery {
    /** Aussortiert, aber noch in der Galerie ([time] = 0), oder seit [time] im Papierkorb. */
    data class Gone(val uri: Uri, val size: Long, val time: Long, /** Nachgesehen: Die Datei war danach wirklich weg. */ val sure: Boolean = false)

    private const val KEPT = "kept"
    private const val QUEUE = "queue:"
    private const val TRASH = "trash:"
    private const val ORDER = "order"
    private const val SPARED = "spared"
    private const val ALL_STAY = "allstay"
    private const val PENDING = "pending"
    private const val SEEN = "seen"
    private const val AGAIN = "again"
    private const val AGAIN_AWAY = "againaway"

    /** Zurückgeholtes, dessen Inhalt im Gedächtnis noch als aussortiert steht; siehe [takeReturned]. */
    private val returned = java.util.Collections.synchronizedSet(HashSet<Uri>())
    private const val VERSION = "mediastore"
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
        renumbered(context)
        val all = all(context, pile)
        settle(context, all.mapTo(HashSet()) { it.uri })
        val kept = prefs(context).getStringSet(KEPT, null).orEmpty()
        val queued = queue(context).mapTo(HashSet()) { it.uri }
        sort(all.filter { it.uri.toString() !in kept && it.uri !in queued }, order)
    }

    /** Merkliste und Wirklichkeit abgleichen. [visible]: was die Galerie gerade zeigt. */
    private fun settle(context: Context, visible: Set<Uri>) {
        // Im Papierkorb notiert, aber wieder da: Das hat jemand zurückgeholt
        back(context, trash(context).filter { it.uri in visible })
        // Der Dialog von Android wurde bestätigt, aber die App hat die Antwort verpasst (oder falsch gedeutet wie Version 1.5)
        val open = (queue(context) + pending(context)).distinctBy { it.uri }.filter { it.uri !in visible }
        val now = where(context, open.map { it.uri })
        trashed(context, open.filter { now[it.uri] == Where.TRASH })
        // Ohne vollen Zugriff fehlt eine Datei nur scheinbar, dann nichts vergessen
        if (access(context) == Access.ALL) forget(context, open.filter { now[it.uri] == Where.NOWHERE })
        pending(context, emptyList())
    }

    /** Zurückgeholtes gilt als behalten und wird nie wieder von selbst aussortiert. */
    fun back(context: Context, all: List<Gone>) {
        forget(context, all)
        // Bis Version 1.4 wurde nicht nachgesehen, ob das Löschen geklappt hat; solche kommen noch einmal dran
        all.filter { it.sure }.forEach { keep(context, it.uri) }
        spare(context, all.map { it.uri })
        returned += all.map { it.uri }
    }

    /** Was seit dem letzten Aufruf zurückgeholt wurde. */
    fun takeReturned(): List<Uri> = synchronized(returned) { returned.toList().also { returned.clear() } }

    /** Welche Nummerierung der Bilder Android gerade benutzt; davor steht nur die Version der Tabellen. */
    fun version(context: Context): String? = runCatching { MediaStore.getVersion(context).substringAfterLast(':') }.getOrNull()

    /**
     * Baut Android seine Bilderliste neu auf, bekommen die Dateien neue Nummern. Dann würden die alten auf falsche Bilder zeigen.
     * Liefert true, wenn das passiert ist; alles Vorgemerkte ist dann vergessen. Vor jedem Löschen nachsehen.
     */
    fun renumbered(context: Context): Boolean {
        val now = version(context) ?: return false
        val p = prefs(context)
        val before = p.getString(VERSION, null)
        if (before == now) return false
        p.edit().apply {
            if (before != null) p.all.keys.filter { it == KEPT || it == SPARED || it == AGAIN || it == SEEN || it == PENDING || it.startsWith(QUEUE) || it.startsWith(TRASH) }.forEach(::remove)
            putString(VERSION, now)
        }.apply()
        return before != null
    }

    enum class Where { GALLERY, TRASH, NOWHERE, UNKNOWN }

    /** Sieht bei Android nach, wo die Dateien wirklich sind. Unter ihrer Nummer findet Android sie auch im Papierkorb. */
    fun where(context: Context, uris: List<Uri>): Map<Uri, Where> {
        val args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
        return uris.associateWith { u ->
            runCatching {
                context.contentResolver.query(u, arrayOf(MediaStore.MediaColumns.IS_TRASHED), args, null)?.use { if (!it.moveToFirst()) Where.NOWHERE else if (it.getInt(0) == 1) Where.TRASH else Where.GALLERY }
            }.getOrNull() ?: Where.UNKNOWN
        }
    }

    /** Sind das noch genau die Dateien von vorhin? Wurde eine inzwischen bearbeitet, stimmt ihre Größe nicht mehr. */
    fun unchanged(context: Context, all: List<Media>): Boolean = all.all { m ->
        runCatching { context.contentResolver.query(m.uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)?.use { it.moveToFirst() && it.getLong(0) == m.size } }.getOrNull() == true
    }

    /**
     * Was endgültig gelöscht werden darf: nur, was sicher nicht mehr in der Galerie liegt. Zurückgeholtes fliegt aus der Liste.
     * Ließ sich etwas nicht prüfen oder ist es ohne vollen Zugriff nicht zu sehen, bleibt es stehen, wird aber nicht gelöscht.
     */
    suspend fun reallyTrashed(context: Context): List<Gone> = withContext(Dispatchers.IO) {
        val all = trash(context)
        val now = where(context, all.map { it.uri })
        back(context, all.filter { now[it.uri] == Where.GALLERY })
        // Zeigt Android gar nichts aus dem Papierkorb, sagt „nicht gefunden“ nichts aus
        val full = access(context) == Access.ALL
        if (now.containsValue(Where.TRASH) && full) forget(context, all.filter { now[it.uri] == Where.NOWHERE })
        trash(context).filter { now[it.uri] == Where.TRASH || full && now[it.uri] == Where.NOWHERE }
    }

    fun order(context: Context) = prefs(context).getString(ORDER, null).let { n -> Order.entries.find { it.name == n } } ?: Order.BIG

    fun setOrder(context: Context, order: Order) = prefs(context).edit().putString(ORDER, order.name).apply()

    /** Fotos aus dieser App sind groß und würden nach Größe immer vorne stehen, nur dort kommen sie zuletzt. */
    fun sort(all: List<Media>, order: Order) = when (order) {
        Order.BIG -> all.sortedWith(compareBy<Media> { it.own }.thenByDescending { it.size })
        Order.RANDOM -> all.shuffled()
        Order.NEW -> all.sortedByDescending { it.time }
        Order.OLD -> all.sortedBy { it.time }
    }

    /** Alben, das mit dem meisten Speicher zuerst. */
    fun albums(all: List<Media>) = all.groupBy { it.album }.map { (name, m) -> Album(name, m.size, m.sumOf { it.size }) }.sortedByDescending { it.size }

    /** Genau gleiche Dateien: [keep] bleibt, [extra] ist überflüssig. [id] steht für den Inhalt. */
    data class Double(val keep: Media, val extra: List<Media>, val id: String = "") {
        val size get() = extra.sumOf { it.size }
    }

    /** Alle Kopien der ganzen Galerie, die mit dem meisten Speicher zuerst. Verglichen werden nur Dateien mit gleicher Größe, die aber ganz. */
    suspend fun doubles(context: Context, progress: (Int, Int) -> Unit): List<Double> = withContext(Dispatchers.IO) {
        val queued = queue(context).mapTo(HashSet()) { it.uri }
        val same = Pile.entries.flatMap { all(context, it) }.filter { it.size > 0 && it.uri !in queued }.groupBy { it.size to it.video }.values.filter { it.size > 1 }.flatten()
        val done = AtomicInteger()
        progress(0, same.size)
        val readers = Semaphore(4)
        same.map { m ->
            async { readers.withPermit { ensureActive(); m to Print.whole(context, m.uri).also { progress(done.incrementAndGet(), same.size) } } }
        }.awaitAll().filter { it.second != null }.groupBy({ it.second }, { it.first }).filterValues { it.size > 1 }.map { (id, same) -> pair(same).copy(id = id!!) }.sortedByDescending { it.size }
    }

    /** Kurz hintereinander aufgenommen und fast gleich, die neueste Serie zuerst. Was schon durchgesehen ist, kommt nicht wieder. */
    suspend fun closeOnes(context: Context, progress: (Int, Int) -> Unit): List<List<Media>> = withContext(Dispatchers.IO) {
        val queued = queue(context).mapTo(HashSet()) { it.uri }
        val seen = settled(context) + prefs(context).getStringSet(SEEN, null).orEmpty()
        // Eine RAW-Datei zeigt dasselbe Bild wie das Foto daneben, ist aber kein zweites davon
        val all = all(context, Pile.PHOTOS).filter { it.uri !in queued && !it.raw }.sortedBy { it.time }
        // Allein stehende Fotos brauchen gar nicht erst gelesen zu werden
        val near = all.filterIndexed { i, m -> i > 0 && m.time - all[i - 1].time <= SLOW_MS || i < all.lastIndex && all[i + 1].time - m.time <= SLOW_MS }
        val done = AtomicInteger()
        progress(0, near.size)
        val readers = Semaphore(4)
        val found = near.map { m ->
            async {
                readers.withPermit {
                    ensureActive()
                    val key = "${m.uri} ${m.time} ${m.size}"
                    (sights[key] ?: runCatching { Sight.of(PhotoStore.rgb(Print.thumbnail(context, m.uri).soft())) }.getOrNull()?.also { sights[key] = it }).also { progress(done.incrementAndGet(), near.size) }
                }
            }
        }.awaitAll()
        series(near.map { it.time }, found).map { s -> s.map { near[it] } }.filter { s -> s.any { it.uri.toString() !in seen } }.reversed()
    }

    /** Schon angesehene Vorschaubilder, je gut ein halbes Kilobyte. Beim nächsten Öffnen geht die Suche dann sofort. */
    private val sights = java.util.concurrent.ConcurrentHashMap<String, Sight>()

    /** Vorschaubilder können im Grafikspeicher liegen, dort lassen sich keine Bildpunkte lesen. */
    internal fun Bitmap.soft() = if (config == Bitmap.Config.ARGB_8888) this else checkNotNull(copy(Bitmap.Config.ARGB_8888, false))

    /** Eine Serie entscheiden, alles auf einmal: [keep] bleibt und ist nicht mehr vorgemerkt, [away] wird vorgemerkt. */
    fun decide(context: Context, keep: List<Uri>, away: List<Media>) = prefs(context).let { p ->
        val stay = keep.map { it.toString() }
        val go = away.mapTo(HashSet()) { it.uri.toString() }
        p.edit().apply {
            stay.forEach { remove(QUEUE + it) }
            away.forEach { putLong(QUEUE + it.uri, it.size) }
            putStringSet(KEPT, p.getStringSet(KEPT, null).orEmpty() - go + stay)
            putStringSet(SEEN, p.getStringSet(SEEN, null).orEmpty() - go + stay)
        }.apply()
    }

    /** [decide] zurücknehmen; [kept] war schon vorher behalten. */
    fun undecide(context: Context, all: List<Uri>, kept: Set<Uri>) = prefs(context).let { p ->
        val these = all.mapTo(HashSet()) { it.toString() }
        p.edit().apply {
            these.forEach { remove(QUEUE + it) }
            putStringSet(KEPT, p.getStringSet(KEPT, null).orEmpty() - these + kept.map { it.toString() })
            putStringSet(SEEN, p.getStringSet(SEEN, null).orEmpty() - these)
        }.apply()
    }

    /** Darüber wurde schon entschieden, dass es bleibt. */
    fun settled(context: Context): Set<String> = prefs(context).let { p -> p.getStringSet(KEPT, null).orEmpty() + p.getStringSet(SPARED, null).orEmpty() }

    /** Bleiben soll, was am ehesten vermisst würde: erst Favorit, dann Kamera-Album, eine Kopie aus einem Chat nur zur Not. */
    fun pair(same: List<Media>): Double {
        val best = same.sortedWith(compareByDescending<Media> { it.favorite }.thenByDescending { it.folder.startsWith("DCIM/Camera") }.thenBy { it.chat }.thenByDescending { it.folder.startsWith("DCIM/") }.thenBy { it.time })
        return Double(best.first(), best.drop(1))
    }

    /** Wie [photos]; antwortet Android nicht, ist die Liste leer. */
    suspend fun calm(context: Context, side: Int): List<Media> = runCatching { photos(context, side) }.getOrElse {
        if (it is CancellationException) throw it
        Log.w("Blickwinkel", "Galerie", it)
        emptyList()
    }

    /** Alle Fotos mit mindestens [side] Bildpunkten an der langen Seite, egal ob schon entschieden, ohne das, was weg soll. */
    suspend fun photos(context: Context, side: Int): List<Media> = withContext(Dispatchers.IO) {
        val out = queue(context).mapTo(HashSet()) { it.uri }
        val table = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        context.contentResolver.query(table, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT), null, null, null)?.use { c ->
            // 0 = Android kennt die Größe nicht, dann bleibt es dabei
            while (c.moveToNext()) if (maxOf(c.getInt(1), c.getInt(2)) in 1 until side) out += ContentUris.withAppendedId(table, c.getLong(0))
        }
        all(context, Pile.PHOTOS).filter { it.uri !in out }
    }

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
                val taken = c.getLong(4).takeIf { it > 0 } ?: namedTime(c.getString(1).orEmpty()) ?: 0
                val time = if (taken > 0) taken else c.getLong(5) * 1000
                add(Media(ContentUris.withAppendedId(table, c.getLong(0)), c.getString(1).orEmpty(), folder, c.getLong(3), time, video, if (video) (c.getLong(7) / 1000).toInt() else 0, c.getInt(6) == 1, taken > 0))
            }
        }
    }

    private val STAMP = Regex("(?:^|[^0-9])(20[0-9]{6})[_-]([0-9]{6})(?![0-9]{4})")

    /**
     * Aufnahmezeit aus dem Dateinamen, etwa „20261220_112010.jpg“ oder „IMG_20261220_112010“. Kopierten Fotos ohne Zeitzone
     * (altes Handy, Kabel) trägt Android keine Aufnahmezeit ein; ohne diesen Ersatz gälte der Tag des Kopierens. Nur Pixel-Handys schreiben Weltzeit in den Namen.
     */
    internal fun namedTime(name: String, zone: ZoneId = ZoneId.systemDefault()): Long? = STAMP.find(name)?.let { m ->
        runCatching { LocalDateTime.parse(m.groupValues[1] + m.groupValues[2], DateTimeFormatter.ofPattern("yyyyMMddHHmmss")).atZone(if (name.startsWith("PXL_")) ZoneOffset.UTC else zone).toInstant().toEpochMilli() }.getOrNull()
    }

    fun isScreenshot(folder: String, name: String) = "screenshot" in folder.lowercase() || name.lowercase().startsWith("screenshot")

    /** Bewegungsfotos enthalten ein kurzes Video, das beim Verkleinern verloren geht. */
    suspend fun isMotionPhoto(context: Context, uri: Uri): Boolean = notes(context, uri).let { "MotionPhoto" in it || "MicroVideo" in it }

    /** Hat das Foto eine Leuchtkarte (Ultra HDR)? */
    suspend fun isHdr(context: Context, uri: Uri): Boolean = notes(context, uri).let { "hdrgm:" in it || "HDRGainMap" in it }

    private suspend fun notes(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.XMP), null, null, null)?.use { c -> if (c.moveToFirst()) c.getBlob(0)?.let { String(it) } else null }
        }.getOrNull().orEmpty()
    }

    suspend fun picture(context: Context, m: Media): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { if (m.video) context.contentResolver.loadThumbnail(m.uri, Size(1080, 1440), null) else PhotoStore.load(context, m.uri, 1400) }.getOrNull()
    }

    fun keep(context: Context, uri: Uri) = prefs(context).let { p -> p.edit().putStringSet(KEPT, p.getStringSet(KEPT, null).orEmpty() + uri.toString()).apply() }

    fun discard(context: Context, uri: Uri, size: Long) = prefs(context).edit().putLong(QUEUE + uri, size).apply()

    /** Entscheidung zurücknehmen. */
    fun undo(context: Context, uri: Uri) = prefs(context).let { p -> p.edit().remove(QUEUE + uri).putStringSet(KEPT, p.getStringSet(KEPT, null).orEmpty() - uri.toString()).apply() }

    /** Was in diesem Stapel schon behalten wurde. */
    suspend fun kept(context: Context, pile: Pile): List<Media> = withContext(Dispatchers.IO) {
        val kept = prefs(context).getStringSet(KEPT, null).orEmpty()
        all(context, pile).filter { it.uri.toString() in kept }
    }

    /** Diese behaltenen Bilder noch einmal zeigen. */
    fun startOver(context: Context, uris: Collection<Uri>) = prefs(context).let { p ->
        val these = uris.mapTo(HashSet()) { it.toString() }
        add(context, AGAIN, these)
        p.edit().putStringSet(KEPT, p.getStringSet(KEPT, null).orEmpty() - these).remove(AGAIN_AWAY).apply()
    }

    /** Nach [startOver] neu aussortiert ([id] = Inhalt): Kopien davon dürfen wieder mit weg. */
    fun awayAgain(context: Context, id: String) { if (prefs(context).contains(AGAIN)) add(context, AGAIN_AWAY, listOf(id)) }

    fun queue(context: Context): List<Gone> = prefs(context).all.mapNotNull { (k, v) -> if (k.startsWith(QUEUE) && v is Long) Gone(Uri.parse(k.removePrefix(QUEUE)), v, 0) else null }

    /** Was im Papierkorb liegt; nach [TRASH_DAYS] Tagen hat Android es selbst gelöscht. */
    fun trash(context: Context, now: Long = System.currentTimeMillis()): List<Gone> = prefs(context).all.mapNotNull { (k, v) ->
        if (!k.startsWith(TRASH) || v !is String) return@mapNotNull null
        val (size, time) = v.split('|').map { it.toLong() }
        Gone(Uri.parse(k.removePrefix(TRASH)), size, time, v.count { it == '|' } > 1).takeIf { now - time < TRASH_DAYS * DAY }
    }.sortedByDescending { it.time }

    fun askTrash(context: Context, all: List<Gone>): PendingIntent = MediaStore.createTrashRequest(context.contentResolver, all.map { it.uri }, true)

    fun askRestore(context: Context, all: List<Gone>): PendingIntent = MediaStore.createTrashRequest(context.contentResolver, all.map { it.uri }, false)

    fun askDelete(context: Context, all: List<Gone>): PendingIntent = MediaStore.createDeleteRequest(context.contentResolver, all.map { it.uri })

    /** Android meldet auch dann „erledigt“, wenn einzelne Dateien nicht gingen. Liefert, was noch in der Galerie ist. */
    suspend fun stuck(context: Context, all: List<Gone>): Set<Uri> = withContext(Dispatchers.IO) { where(context, all.map { it.uri }).filterValues { it == Where.GALLERY || it == Where.UNKNOWN }.keys }

    /** Endgültig gelöscht ist nur, was auch im Papierkorb nicht mehr liegt. */
    suspend fun undeleted(context: Context, all: List<Gone>): Set<Uri> = withContext(Dispatchers.IO) { where(context, all.map { it.uri }).filterValues { it != Where.NOWHERE }.keys }

    /** Wird gerade bei Android nachgefragt. Merken, falls die App währenddessen beendet wird. */
    fun pending(context: Context, all: List<Gone>) = prefs(context).edit().apply { if (all.isEmpty()) remove(PENDING) else putStringSet(PENDING, all.mapTo(HashSet()) { "${it.size}|${it.uri}" }) }.apply()

    private fun pending(context: Context) = prefs(context).getStringSet(PENDING, null).orEmpty().map { Gone(Uri.parse(it.substringAfter('|')), it.substringBefore('|').toLong(), 0) }

    /** Diese Dateien werden nie von selbst aussortiert, auch wenn es ein gleiches Bild schon getroffen hat. */
    fun spare(context: Context, uris: List<Uri>) = add(context, SPARED, uris.map { it.toString() })

    /** Geschützt ist auch, was früher behalten wurde und nach [startOver] noch einmal drankommt, bis derselbe Inhalt neu aussortiert ist. */
    fun spared(context: Context, uri: Uri, id: String): Boolean = prefs(context).let { p ->
        fun has(key: String, v: String) = v in p.getStringSet(key, null).orEmpty()
        has(SPARED, uri.toString()) || has(AGAIN, uri.toString()) && !has(AGAIN_AWAY, id)
    }

    /** Bilder (nach Inhalt), von denen alle Kopien bleiben sollen. */
    fun allStay(context: Context): Set<String> = prefs(context).getStringSet(ALL_STAY, null).orEmpty()

    fun allStay(context: Context, ids: Set<String>) = prefs(context).edit().putStringSet(ALL_STAY, HashSet(ids)).apply()

    private fun add(context: Context, key: String, values: Collection<String>) {
        if (values.isNotEmpty()) prefs(context).let { p -> p.edit().putStringSet(key, p.getStringSet(key, null).orEmpty() + values).apply() }
    }

    /** Erst aufrufen, wenn Android die Rückfrage mit Ja beantwortet hat und die Dateien wirklich weg sind. */
    fun trashed(context: Context, all: List<Gone>, now: Long = System.currentTimeMillis()) = prefs(context).edit().apply {
        all.forEach { remove(QUEUE + it.uri).putString(TRASH + it.uri, "${it.size}|$now|1") }
    }.apply()

    fun forget(context: Context, all: List<Gone>) = prefs(context).edit().apply { all.forEach { remove(QUEUE + it.uri).remove(TRASH + it.uri) } }.apply()
}

fun sizeText(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(java.util.Locale.GERMANY, bytes / 1e9)
    bytes >= 10_000_000 -> "${Math.round(bytes / 1e6)} MB"
    bytes >= 1_000_000 -> "%.1f MB".format(java.util.Locale.GERMANY, bytes / 1e6)
    else -> "${Math.round(bytes / 1e3)} KB"
}
