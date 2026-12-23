package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Patch
import java.io.File
import java.security.MessageDigest

/** Eine weggeputzte Stelle: Bilddatei [id] liegt auf [box] im unbearbeiteten Foto. */
data class Spot(val id: String, val box: Frame) {
    fun encode() = "$id ${box.left} ${box.top} ${box.width} ${box.height}"

    companion object {
        fun decode(s: String): Spot? {
            val p = s.split(' ')
            val v = p.drop(1).map { it.toFloatOrNull() ?: return null }
            return if (v.size == 4 && p[0].isNotEmpty() && p[0].all(Char::isLetterOrDigit)) Spot(p[0], Frame(v[0], v[1], v[2], v[3])) else null
        }
    }
}

/** Weggeputztes liegt als kleines Bildstück neben dem Foto; das Original in der Galerie bleibt, wie es ist. */
object PatchStore {
    private fun folder(context: Context, uri: Uri): File {
        val name = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        return context.filesDir.resolve("geputzt").resolve(name)
    }

    fun save(context: Context, uri: Uri, p: Patch): Spot {
        val id = java.lang.Long.toString(System.currentTimeMillis(), 36)
        val b = Bitmap.createBitmap(p.image.pixels, p.image.width, p.image.height, Bitmap.Config.ARGB_8888)
        val file = folder(context, uri).apply { mkdirs() }.resolve(id)
        try {
            file.outputStream().use { check(b.compress(Bitmap.CompressFormat.WEBP_LOSSY, 94, it)) }
        } catch (e: Exception) {
            // Kein Platz mehr: nicht auch noch ein halbes Stück liegen lassen
            file.delete()
            throw e
        }
        return Spot(id, p.box)
    }

    fun remove(context: Context, uri: Uri, s: Spot) {
        folder(context, uri).resolve(s.id).delete()
    }

    /** Räumt Stücke weg, die keine Bearbeitung mehr benutzt. */
    fun tidy(context: Context, uri: Uri, used: List<Spot>) {
        val keep = used.mapTo(HashSet()) { it.id }
        folder(context, uri).listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    fun forget(context: Context, uri: Uri) {
        folder(context, uri).deleteRecursively()
    }

    /** Legt alle geputzten Stellen der Reihe nach auf das Foto. */
    fun apply(context: Context, uri: Uri, photo: Bitmap, spots: List<Spot>): Bitmap {
        if (spots.isEmpty()) return photo
        val out = photo.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        for (s in spots) {
            val b = BitmapFactory.decodeFile(folder(context, uri).resolve(s.id).path) ?: continue
            c.drawBitmap(b, null, RectF(s.box.left * out.width, s.box.top * out.height, s.box.right * out.width, s.box.bottom * out.height), paint)
            b.recycle()
        }
        return out
    }
}
