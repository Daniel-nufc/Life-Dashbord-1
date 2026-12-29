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
    /** Gezählt in Kilobyte: Ein Bild für „Durchsehen“ füllt den ganzen Schirm und braucht rund 3 MB. */
    private val memory = object : LruCache<String, TreasureView>(60_000) {
        override fun sizeOf(key: String, value: TreasureView) = (value.done.byteCount + value.whole.byteCount) / 1024 + 1
    }
    /** Nie alle sichtbaren zugleich entwickeln: Das nähme der Suche die Kerne und dem Handy den Speicher. */
    private val hands = Semaphore(2)
    private const val SIDE = 1000
    private const val MOST_BYTES = 60_000_000L
    /** Hochzählen, wenn die Bilder anders entstehen: Dann gelten die alten nicht mehr. */
    private const val EDITION = 2

    private fun folder(context: Context) = File(context.cacheDir, "schaetze").apply { mkdirs() }

    /** Mit welchen Nummern Android seine Bilder gerade führt, einmal je Besuch gefragt. */
    private var version: String? = null

    private suspend fun numbers(context: Context) = version ?: withContext(Dispatchers.IO) { Gallery.version(context) }.orEmpty().also { version = it }

    /** Null, wenn es das Foto nicht mehr gibt. Hat man es im Editor inzwischen geändert, zeigt das Bild den neuen Stand. */
    suspend fun of(context: Context, t: Treasure): TreasureView? {
        val e = if (Library.isImported(context, t.uri) && !Library.isPlain(context, t.uri)) Library.edit(context, t.uri) else t.edit
        val key = MessageDigest.getInstance("SHA-1").digest("$EDITION ${numbers(context)} ${t.uri} ${e.encode()}".toByteArray()).joinToString("") { "%02x".format(it) }
        memory[key]?.let { return it }
        return hands.withPermit {
            val file = File(folder(context), key)
            memory[key] ?: (withContext(Dispatchers.IO) { runCatching { read(file) }.getOrNull() } ?: try {
                val room = Darkroom.open(context, t.uri, e.side(SIDE, 3000))
                val (whole, crop) = room.whole(e)
                val done = withContext(Dispatchers.Default) { room.render(e, border = false).within(SIDE) }
                TreasureView(done, withContext(Dispatchers.Default) { whole.within(240) }, crop).also { v -> withContext(Dispatchers.IO) { runCatching { write(file, v) } } }
            } catch (x: CancellationException) {
                throw x
            } catch (x: Exception) {
                null
            } catch (x: OutOfMemoryError) {
                null
            })?.also { memory.put(key, it) }
        }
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
