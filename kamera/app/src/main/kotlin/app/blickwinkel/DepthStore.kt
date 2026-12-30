package app.blickwinkel

import android.content.Context
import android.net.Uri
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Matte
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.roundToInt

/** Merkt sich, was in einem Foto nah und fern ist: Einmal gerechnet, geht die Unschärfe überall ohne die KI. Je Foto etwa 250 KB. */
object DepthStore {
    /** Nach dem Putzen sieht das Foto anders aus und bekommt eine eigene Datei. */
    private fun file(context: Context, uri: Uri, spots: List<Spot> = emptyList()): File {
        return File(context.filesDir.resolve("tiefe").apply { mkdirs() }, Moving.name(uri.toString()) + (spots.lastOrNull()?.let { "-" + it.id } ?: ""))
    }

    /** Bis 4.7 lagen die Karten ungepackt da. */
    private fun open(f: File): InputStream = f.inputStream().buffered().let { s ->
        s.mark(2)
        val packed = s.read() == 0x1f && s.read() == 0x8b
        s.reset()
        if (packed) GZIPInputStream(s).buffered() else s
    }

    /** Begrenzt den Platz: Die ältesten Karten gehen zuerst, gebraucht werden sie nur für Effekte und sind schnell neu gerechnet. Die von [needed] bleiben. */
    fun trim(context: Context, needed: Collection<String>, most: Long = MOST_BYTES) {
        val keep = needed.mapTo(HashSet(), Moving::name)
        var sum = 0L
        context.filesDir.resolve("tiefe").listFiles().orEmpty().map { it to it.lastModified() }.sortedByDescending { it.second }.forEach { (f, _) ->
            sum += f.length()
            if (sum > most && f.name.substringBefore('-') !in keep) f.delete()
        }
    }

    private const val MOST_BYTES = 80_000_000L

    fun load(context: Context, uri: Uri, spots: List<Spot> = emptyList()): Layers? = runCatching {
        DataInputStream(open(file(context, uri, spots))).use { s ->
            val w = s.readInt()
            val h = s.readInt()
            val focus = s.readFloat()..s.readFloat()
            val clear = s.readBoolean()
            val near = ByteArray(w * h).also(s::readFully)
            // Bis 2.2 stand hier nichts mehr
            val subject = ByteArray(w * h).takeIf { b -> runCatching { s.readFully(b) }.isSuccess }
            // Und bis 3.7 fehlte der Himmel
            val sky = ByteArray(w * h).takeIf { b -> subject != null && runCatching { s.readFully(b) }.isSuccess }
            fun floats(b: ByteArray) = FloatArray(b.size) { (b[it].toInt() and 255) / 255f }
            // Seit 5.6 die freigestellte Person, oder eine Null, wenn da keine ist
            val wide = if (sky == null) -1 else runCatching { s.readInt() }.getOrDefault(-1)
            val person = if (wide <= 0) null else s.readInt().let { high -> Matte(wide, high, floats(ByteArray(wide * high).also(s::readFully))) }
            Layers(w, h, floats(near), focus, clear, subject?.let(::floats), sky?.let(::floats), person, looked = wide >= 0)
        }
    }.getOrNull()

    fun save(context: Context, uri: Uri, l: Layers, spots: List<Spot> = emptyList()) {
        if (spots.isNotEmpty()) cleaned(context, uri).forEach { it.delete() }
        runCatching {
            DataOutputStream(GZIPOutputStream(file(context, uri, spots).outputStream()).buffered()).use { s ->
                s.writeInt(l.w)
                s.writeInt(l.h)
                s.writeFloat(l.focus.start)
                s.writeFloat(l.focus.endInclusive)
                s.writeBoolean(l.clear)
                s.write(ByteArray(l.near.size) { (l.near[it] * 255).roundToInt().toByte() })
                fun write(m: FloatArray) = s.write(ByteArray(m.size) { (m[it] * 255).roundToInt().toByte() })
                listOfNotNull(l.subject, l.sky).forEach(::write)
                if (!l.looked || l.subject == null || l.sky == null) return@use
                s.writeInt(l.person?.w ?: 0)
                l.person?.let { s.writeInt(it.h); write(it.on) }
            }
        }
    }

    fun forget(context: Context, uri: Uri) {
        file(context, uri).delete()
        cleaned(context, uri).forEach { it.delete() }
    }

    private fun cleaned(context: Context, uri: Uri): List<File> = file(context, uri).let { f -> f.parentFile?.listFiles { it -> it.name.startsWith(f.name + "-") }.orEmpty().toList() }
}
