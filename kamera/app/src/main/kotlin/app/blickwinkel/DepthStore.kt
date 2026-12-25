package app.blickwinkel

import android.content.Context
import android.net.Uri
import app.blickwinkel.composer.Layers
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt

/** Merkt sich, was in einem Foto nah und fern ist: Einmal gerechnet, geht die Unschärfe überall ohne die KI. Je Foto etwa 250 KB. */
object DepthStore {
    /** Nach dem Putzen sieht das Foto anders aus und bekommt eine eigene Datei. */
    private fun file(context: Context, uri: Uri, spots: List<Spot> = emptyList()): File {
        val name = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        return File(context.filesDir.resolve("tiefe").apply { mkdirs() }, name + (spots.lastOrNull()?.let { "-" + it.id } ?: ""))
    }

    fun load(context: Context, uri: Uri, spots: List<Spot> = emptyList()): Layers? = runCatching {
        DataInputStream(file(context, uri, spots).inputStream().buffered()).use { s ->
            val w = s.readInt()
            val h = s.readInt()
            val focus = s.readFloat()..s.readFloat()
            val clear = s.readBoolean()
            val near = ByteArray(w * h).also(s::readFully)
            // Bis 2.2 stand hier nichts mehr
            val subject = ByteArray(w * h).takeIf { b -> runCatching { s.readFully(b) }.isSuccess }
            // Und bis 3.7 fehlte der Himmel
            val sky = ByteArray(w * h).takeIf { b -> subject != null && runCatching { s.readFully(b) }.isSuccess }
            fun floats(b: ByteArray) = FloatArray(w * h) { (b[it].toInt() and 255) / 255f }
            Layers(w, h, floats(near), focus, clear, subject?.let(::floats), sky?.let(::floats))
        }
    }.getOrNull()

    fun save(context: Context, uri: Uri, l: Layers, spots: List<Spot> = emptyList()) {
        if (spots.isNotEmpty()) cleaned(context, uri).forEach { it.delete() }
        runCatching {
            DataOutputStream(file(context, uri, spots).outputStream().buffered()).use { s ->
                s.writeInt(l.w)
                s.writeInt(l.h)
                s.writeFloat(l.focus.start)
                s.writeFloat(l.focus.endInclusive)
                s.writeBoolean(l.clear)
                s.write(ByteArray(l.near.size) { (l.near[it] * 255).roundToInt().toByte() })
                for (m in listOfNotNull(l.subject, l.sky)) s.write(ByteArray(m.size) { (m[it] * 255).roundToInt().toByte() })
            }
        }
    }

    fun forget(context: Context, uri: Uri) {
        file(context, uri).delete()
        cleaned(context, uri).forEach { it.delete() }
    }

    private fun cleaned(context: Context, uri: Uri): List<File> = file(context, uri).let { f -> f.parentFile?.listFiles { it -> it.name.startsWith(f.name + "-") }.orEmpty().toList() }
}
