package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import app.blickwinkel.composer.Appeal
import app.blickwinkel.composer.Crowd
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.View
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Wie die Funde wirken, siehe [app.blickwinkel.composer.Appeal]. Einmal angesehen reicht, darum steht es im Zwischenspeicher:
 * je Fund 20 Byte Kennung und 512 Zahlen. Android darf ihn jederzeit leeren, dann sieht die App eben noch einmal hin.
 */
internal object Impressions {
    private const val KEY = 20
    private const val MOST_BYTES = 6_000_000L

    private fun file(context: Context) = File(context.cacheDir, "eindruck.bin")

    private fun keyOf(version: String, t: Treasure) = MessageDigest.getInstance("SHA-1").digest("$version ${t.uri} ${t.edit.encode()}".toByteArray())

    private fun name(key: ByteArray) = key.joinToString("") { "%02x".format(it) }

    /** Alles Gemerkte. Ein halber Eintrag am Ende, weil die App mittendrin zuging, würde alles Weitere verschieben und fällt darum weg. */
    internal fun read(file: File): Map<String, View> {
        if (!file.exists()) return emptyMap()
        val size = KEY + View.SIZE
        val whole = file.length() / size
        if (file.length() > MOST_BYTES) return emptyMap<String, View>().also { file.delete() }
        if (file.length() != whole * size) java.io.RandomAccessFile(file, "rw").use { it.setLength(whole * size) }
        return DataInputStream(file.inputStream().buffered()).use { d ->
            buildMap { repeat(whole.toInt()) { put(name(ByteArray(KEY).also(d::readFully)), View.of(ByteArray(View.SIZE).also(d::readFully))) } }
        }
    }

    /** Der Eindruck aller [finds], soweit lesbar. [see] sieht einen Ausschnitt an, null = geht gerade nicht; ist es dem Handy zu [hot], wartet es. Ohne [see] nur, was schon gemerkt ist. [far]: wie viele von wie vielen fertig sind. */
    suspend fun of(context: Context, finds: Collection<Treasure>, hot: () -> Boolean = { false }, far: (Int, Int) -> Unit = { _, _ -> }, see: (suspend (Bitmap, Frame) -> View?)?): Map<Uri, View> = withContext(Dispatchers.IO) {
        val version = Gallery.version(context).orEmpty()
        val file = file(context)
        val known = runCatching { read(file) }.getOrDefault(emptyMap())
        val out = HashMap<Uri, View>()
        val fresh = finds.map { it to keyOf(version, it) }.filter { (t, key) -> known[name(key)]?.also { out[t.uri] = it } == null }
        val blind = AtomicInteger()
        if (see != null) for ((i, some) in fresh.chunked(8).withIndex()) {
            far(finds.size - fresh.size + 8 * i, finds.size)
            while (hot()) delay(10_000)
            val seen = coroutineScope { some.map { (t, key) -> async { Triple(t.uri, key, one(context, t) { b, f -> see(b, f).also { if (it == null) blind.incrementAndGet() } }) } }.awaitAll() }
            val new = seen.filter { it.third != null }
            // Lesbar, aber nichts zu sehen: Dann fehlt die KI, und die übrigen Vorschaubilder zu laden wäre umsonst
            if (new.isEmpty() && blind.get() > 0) break
            new.forEach { (uri, _, v) -> out[uri] = v!! }
            // Ein Schwung in einem Zug, damit kein halber Eintrag stehen bleibt
            if (new.isNotEmpty()) runCatching { file.appendBytes(new.fold(ByteArray(0)) { a, (_, key, v) -> a + key + v!!.bytes() }) }
        }
        out
    }

    /** Was zur Note der Funde dazukommt, siehe [Appeal.notes]. */
    suspend fun notes(context: Context, finds: Collection<Treasure>, memory: Treasures.Memory, hot: () -> Boolean = { false }, far: (Int, Int) -> Unit = { _, _ -> }, see: (suspend (Bitmap, Frame) -> View?)? = null): Appeal.Notes<Uri> {
        val here = finds.mapTo(HashSet()) { it.uri }
        val views = of(context, finds, hot, far, see)
        return withContext(Dispatchers.Default) {
            Appeal.notes(crowd(context), views, memory.liked.filter { it in here }, memory.hidden.filter { it in here }, finds.associate { it.uri to it.worth })
        }
    }

    @Volatile
    private var known: Crowd? = null

    private fun crowd(context: Context) = known ?: Crowd(ByteBuffer.wrap(context.assets.open("appeal.bin").use { it.readBytes() })).also { known = it }

    /** Das Vorschaubild von Android genügt: Es geht um die Wirkung, nicht um Einzelheiten. */
    private suspend fun one(context: Context, t: Treasure, see: suspend (Bitmap, Frame) -> View?): View? = try {
        val small = with(Gallery) {
            try {
                Print.thumbnail(context, t.uri)
            } catch (e: IOException) { // Manchmal hat Android keins
                PhotoStore.load(context, t.uri, 512)
            }.soft()
        }
        see(small, PhotoStore.frameOf(small.width, small.height, t.edit) ?: Frame.FULL)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
