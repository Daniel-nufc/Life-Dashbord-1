package app.blickwinkel

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import androidx.heifwriter.HeifWriter
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Speichert ein aufgefrischtes Foto klein und mit allen wichtigen Angaben neben dem Original. */
object Refresher {
    /** 12 Megapixel im Format 4:3; mehr braucht weder Handy noch Instagram. */
    const val MAX_SIDE = 4096
    private const val HEIC_QUALITY = 84
    private const val JPEG_QUALITY = 88

    class NotSmaller : Exception()

    /** [pixels] hat das neue Foto, [before] hatte das alte; 0 = nicht bekannt. */
    data class Saved(val uri: Uri, val size: Long, val pixels: Long = 0, val before: Long = 0) {
        /** „12 statt 50 Megapixel“, wenn merklich weniger übrig ist. */
        val loss: String? get() = if (pixels == 0L || before == 0L || pixels > before * 0.9) null else "${mega(pixels)} statt ${mega(before)} Megapixel"
        private fun mega(n: Long) = maxOf(1, Math.round(n / 1e6))
    }

    /** Nur kleiner machen lohnt sich erst, wenn wirklich Platz frei wird. */
    fun worthIt(before: Long, after: Long) = after < before * 0.9

    suspend fun save(context: Context, m: Media, e: Edit): Saved = withContext(Dispatchers.IO) {
        val picture = Darkroom(PhotoStore.load(context, m.uri, MAX_SIDE), null, PhotoStore.Info("", Date(m.time))).render(e)
        val exif = exifBlock(context.cacheDir, source(context, m.uri), m.time)
        val file = encode(context.cacheDir, picture, exif)
        try {
            if (e.plain && e.cropZoom <= 1.001f && !worthIt(m.size, file.length())) throw NotSmaller()
            Saved(insert(context, m, file), file.length(), picture.width.toLong() * picture.height, PhotoStore.pixels(context, m.uri))
        } finally {
            file.delete()
        }
    }

    /** HEIC braucht etwa halb so viel Platz wie JPEG. Kann das Gerät es nicht oder stimmt das Ergebnis nicht, wird es JPEG. */
    internal fun encode(dir: File, b: Bitmap, exif: ByteArray?, heic: (Bitmap, File, ByteArray?) -> Unit = ::writeHeic): File {
        val file = File(dir, "neu_${System.nanoTime()}.heic")
        try {
            heic(b, file, exif)
            if (same(file, b)) return file
            Log.w("Blickwinkel", "HEIC stimmt nicht mit dem Bild überein")
        } catch (e: Exception) {
            Log.w("Blickwinkel", "HEIC geht hier nicht", e)
        }
        file.delete()
        val jpeg = File(dir, "neu_${System.nanoTime()}.jpg")
        try {
            jpeg.outputStream().use { out ->
                val bytes = java.io.ByteArrayOutputStream().also { check(b.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)) }.toByteArray()
                // Die Angaben gehören direkt hinter die Startmarke
                out.write(bytes, 0, 2)
                if (exif != null) out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), ((exif.size + 2) shr 8).toByte(), (exif.size + 2).toByte()) + exif)
                out.write(bytes, 2, bytes.size - 2)
            }
            if (!same(jpeg, b)) throw IOException("Gespeichertes Foto ist beschädigt")
            return jpeg
        } catch (e: Exception) {
            jpeg.delete()
            throw e
        }
    }

    private fun writeHeic(b: Bitmap, file: File, exif: ByteArray?) {
        HeifWriter.Builder(file.path, b.width, b.height, HeifWriter.INPUT_MODE_BITMAP).setQuality(HEIC_QUALITY).setMaxImages(1).build().use { w ->
            w.start()
            w.addBitmap(b)
            if (exif != null) w.addExifData(0, exif, 0, exif.size)
            w.stop(20_000)
        }
    }

    /** Liest die Datei wieder ein und vergleicht: Erst danach darf ein Original weg. */
    internal fun same(file: File, b: Bitmap): Boolean = runCatching {
        var w = 0
        var h = 0
        val n = 32
        val back = ImageDecoder.decodeBitmap(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(file.readBytes()))) { d, info, _ ->
            w = info.size.width
            h = info.size.height
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        if (w != b.width || h != b.height) return false
        fun tiny(x: Bitmap) = PhotoStore.rgb(Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(x, 256, 256, true), n, n, true)).pixels
        val p = tiny(back)
        val q = tiny(b)
        var sum = 0L
        for (i in p.indices) for (s in intArrayOf(0, 8, 16)) sum += abs((p[i] shr s and 255) - (q[i] shr s and 255))
        sum / (3f * n * n) < 10f
    }.getOrDefault(false)

    private fun source(context: Context, uri: Uri): ExifInterface? {
        // Mit „Original“ liefert Android auch den Aufnahmeort
        for (u in listOf(runCatching { MediaStore.setRequireOriginal(uri) }.getOrNull(), uri)) {
            if (u != null) runCatching { context.contentResolver.openInputStream(u)!!.use(::ExifInterface) }.getOrNull()?.let { return it }
        }
        return null
    }

    /** Aufnahmedatum, Ort und Kameradaten als fertiger Exif-Block („Exif\0\0…“). Ohne Datum gilt das aus der Galerie, damit nichts verrutscht. */
    internal fun exifBlock(dir: File, from: ExifInterface?, time: Long): ByteArray? = runCatching {
        val f = File(dir, "exif_${System.nanoTime()}.jpg")
        try {
            f.outputStream().use { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 50, it) }
            ExifInterface(f).apply {
                if (from != null) for (t in TAGS) from.getAttribute(t)?.let { setAttribute(t, it) }
                if (getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) == null) {
                    setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(time)))
                    // Ortszeit dieses Handys: Mit Zeitzone verrutscht das Foto auch auf Reisen nicht
                    setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, SimpleDateFormat("XXX", Locale.US).format(Date(time)).utc())
                }
                // Ohne Zeitzone rät Android sie aus dem Änderungsdatum, und das ist bei der neuen Datei heute: Das Foto spränge ans Ende der Galerie
                if (getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL) == null) setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, zone(getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)!!, time))
                // Das Bild ist schon richtig herum gedreht
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                setAttribute(ExifInterface.TAG_SOFTWARE, "Blickwinkel")
                saveAttributes()
            }
            block(f.readBytes())
        } finally {
            f.delete()
        }
    }.getOrNull()

    /** Zeitzone, in der [taken] (Ortszeit aus dem Foto) und [time] (Galerie, Weltzeit) derselbe Moment sind; sonst die von diesem Handy. */
    internal fun zone(taken: String, time: Long): String {
        val local = runCatching { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(taken)!!.time }.getOrNull()
        val quarters = local?.let { ((it - time) / QUARTER.toDouble()).roundToInt() }
        if (local == null || quarters == null || abs(quarters) > 14 * 4 || abs(local - time - quarters * QUARTER) > 60_000) {
            val here = TimeZone.getDefault()
            // Die Uhrzeit im Foto ist die Ortszeit, der Unterschied zur Weltzeit gilt an diesem Tag
            return SimpleDateFormat("XXX", Locale.US).apply { timeZone = here }.format(Date(local?.let { it - here.getOffset(it) } ?: time)).utc()
        }
        return "%s%02d:%02d".format(Locale.US, if (quarters < 0) "-" else "+", abs(quarters) / 4, abs(quarters) % 4 * 15)
    }

    /** Weltzeit schreibt sich im Foto mit Zahlen. */
    private fun String.utc() = if (this == "Z") "+00:00" else this

    private fun block(jpeg: ByteArray): ByteArray? {
        fun u(i: Int) = jpeg[i].toInt() and 255
        var i = 2
        while (i + 4 < jpeg.size && u(i) == 0xFF && u(i + 1) != 0xDA) {
            val size = u(i + 2) * 256 + u(i + 3)
            if (u(i + 1) == 0xE1 && String(jpeg, i + 4, 4) == "Exif") return jpeg.copyOfRange(i + 4, i + 2 + size)
            i += 2 + size
        }
        return null
    }

    private fun insert(context: Context, m: Media, file: File): Uri {
        val r = context.contentResolver
        val heic = file.extension == "heic"
        fun values(folder: String) = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, m.name.substringBeforeLast('.') + (if (heic) "_neu.heic" else "_neu.jpg"))
            put(MediaStore.MediaColumns.MIME_TYPE, if (heic) "image/heic" else "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.DATE_TAKEN, m.time)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val table = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        // Am liebsten ins selbe Album; in fremde Ordner wie den von WhatsApp darf die App nicht schreiben
        val uri = (if (m.folder.startsWith("DCIM/") || m.folder.startsWith("Pictures/")) runCatching { r.insert(table, values(m.folder)) }.getOrNull() else null)
            ?: checkNotNull(r.insert(table, values(PhotoStore.FOLDER)))
        try {
            r.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            val written = r.openFileDescriptor(uri, "r")!!.use { it.statSize }
            if (written != file.length()) throw IOException("Nur $written von ${file.length()} Bytes geschrieben")
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            // Das Herz zieht mit um
            if (m.favorite) runCatching { r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_FAVORITE, 1) }, null, null) }
            return uri
        } catch (e: Exception) {
            r.delete(uri, null, null)
            throw e
        }
    }

    private const val QUARTER = 15 * 60_000L

    private val TAGS = listOf(
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_FLASH, ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_WHITE_BALANCE,
        ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_TIMESTAMP,
    )
}
