package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Hue
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Fertige Bilder der Schätze in klein. Sie zu entwickeln dauert, darum liegen sie auch im Zwischenspeicher der App; Android darf den jederzeit leeren. */
object Previews {
    private val memory = LruCache<String, TreasureView>(40)
    /** Nie alle sichtbaren zugleich entwickeln: Das nähme der Suche die Kerne und dem Handy den Speicher. */
    private val hands = Semaphore(2)
    private const val SIDE = 640
    private const val MOST_BYTES = 24_000_000L

    private fun folder(context: Context) = File(context.cacheDir, "schaetze").apply { mkdirs() }

    /** Mit welchen Nummern Android seine Bilder gerade führt, einmal je Besuch gefragt. */
    private var version: String? = null

    private suspend fun numbers(context: Context) = version ?: withContext(Dispatchers.IO) { Gallery.version(context) }.orEmpty().also { version = it }

    /** Null, wenn es das Foto nicht mehr gibt. Hat man es im Editor inzwischen geändert, zeigt das Bild den neuen Stand. */
    suspend fun of(context: Context, t: Treasure): TreasureView? {
        val e = if (Library.isImported(context, t.uri) && !Library.isPlain(context, t.uri)) Library.edit(context, t.uri) else t.edit
        val key = MessageDigest.getInstance("SHA-1").digest("${numbers(context)} ${t.uri} ${e.encode()}".toByteArray()).joinToString("") { "%02x".format(it) }
        memory[key]?.let { return it }
        return hands.withPermit {
            val file = File(folder(context), key)
            memory[key] ?: (withContext(Dispatchers.IO) { runCatching { read(file) }.getOrNull() } ?: try {
                val room = Darkroom.open(context, t.uri, 1000)
                val (whole, crop) = room.whole(e)
                val done = withContext(Dispatchers.Default) { shrink(room.render(e, border = false), SIDE) }
                TreasureView(done, withContext(Dispatchers.Default) { shrink(whole, 240) }, crop).also { v -> withContext(Dispatchers.IO) { runCatching { write(file, v) } } }
            } catch (x: CancellationException) {
                throw x
            } catch (x: Exception) {
                null
            } catch (x: OutOfMemoryError) {
                null
            })?.also { memory.put(key, it) }
        }
    }

    private fun shrink(b: Bitmap, side: Int): Bitmap {
        val k = side.toFloat() / maxOf(b.width, b.height)
        return if (k >= 1) b else Bitmap.createScaledBitmap(b, (k * b.width).toInt().coerceAtLeast(1), (k * b.height).toInt().coerceAtLeast(1), true)
    }

    internal fun write(file: File, v: TreasureView) {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { d ->
            listOf(v.crop.left, v.crop.top, v.crop.width, v.crop.height).forEach(d::writeFloat)
            for (b in listOf(v.done, v.whole)) {
                val jpg = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 86, it) }.toByteArray()
                d.writeInt(jpg.size)
                d.write(jpg)
            }
        }
        // Erst fertig schreiben, dann umbenennen: Ein halbes Bild soll nie gelten
        val part = File(file.path + ".neu")
        part.writeBytes(out.toByteArray())
        if (!part.renameTo(file)) part.delete()
    }

    internal fun read(file: File): TreasureView? {
        if (!file.exists()) return null
        file.setLastModified(System.currentTimeMillis())
        return DataInputStream(file.inputStream().buffered()).use { d ->
            val crop = Frame(d.readFloat(), d.readFloat(), d.readFloat(), d.readFloat())
            fun image() = ByteArray(d.readInt()).also(d::readFully).let { BitmapFactory.decodeByteArray(it, 0, it.size)!! }
            TreasureView(image(), image(), crop)
        }
    }

    /** Hält den Zwischenspeicher klein: Was am längsten niemand gesehen hat, geht zuerst. */
    suspend fun tidy(context: Context) = withContext(Dispatchers.IO) {
        version = Gallery.version(context).orEmpty()
        var sum = 0L
        // Die Zeiten erst ablesen: Während des Sortierens ändern sie sich, wenn gerade jemand ein Bild ansieht
        folder(context).listFiles().orEmpty().map { it to it.lastModified() }.sortedByDescending { it.second }.forEach { (f, _) ->
            sum += f.length()
            if (sum > MOST_BYTES) f.delete()
        }
    }

    /** Welche Farbe den Ausschnitt beherrscht. Dafür genügt das Vorschaubild von Android; null = nicht lesbar. */
    suspend fun tint(context: Context, uri: Uri, edit: Edit): Hue? = withContext(Dispatchers.IO) {
        try {
            val small = with(Gallery) { Print.thumbnail(context, uri).soft() }
            val img = PhotoStore.rgb(small)
            Hue.of(img.resample(PhotoStore.frameOf(img.width, img.height, edit) ?: Frame.FULL, 48, 64))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}
