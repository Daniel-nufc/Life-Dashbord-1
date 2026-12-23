package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import app.blickwinkel.composer.Developer
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Tilt

/**
 * Entwickelt ein Foto Schritt für Schritt: gerade und zugeschnitten, Filter, eigene Regler, Stempel und Rahmen.
 * Merkt sich die Zwischenstände, damit beim Ziehen an einem Regler nur das Nötige neu gerechnet wird.
 * [insta]: gleich in der Größe entwickeln, die Instagram zeigt.
 */
class Darkroom(private val raw: Bitmap, private val tilt: Tilt?, private val info: PhotoStore.Info, private val insta: Boolean = false, private val layers: Layers? = null) {
    private var blurKey: Any? = null
    private var blurred = raw
    private var baseKey: Any? = null
    private var base = raw
    private var devKey: Any? = null
    private var dev: Developer? = null
    private var lookKey: Any? = null
    private var looked = raw

    /** Zuerst die Unschärfe: Filter und Körnung liegen darüber, wie bei einem echten Foto. */
    private suspend fun lens(e: Edit): Bitmap {
        if (e.blur <= 0f || layers == null) return raw
        val key = listOf(e.blur, e.focusX, e.focusY)
        if (key != blurKey) {
            blurred = PhotoStore.lensBlur(raw, layers, e)
            blurKey = key
        }
        return blurred
    }

    suspend fun base(e: Edit): Bitmap {
        val key = listOf(e.blur, e.focusX, e.focusY, e.straight, e.format, e.cropX, e.cropY, e.cropZoom, e.turns, e.flip)
        if (key != baseKey) {
            // Vor dem Filter verkleinern: Körnung bleibt sichtbar und wird nicht mitgeschärft
            base = place(lens(e), e).let { if (insta) PhotoStore.forInstagram(it) else it }
            baseKey = key
        }
        return base
    }

    private suspend fun place(b: Bitmap, e: Edit) = PhotoStore.cut(if (e.straight) PhotoStore.straighten(b, tilt) else b, e)

    suspend fun render(e: Edit, border: Boolean = true): Bitmap {
        val b = base(e)
        if (devKey != baseKey to e.look) {
            dev = if (e.look == Look.ORIGINAL) null else PhotoStore.prepare(b, e.look)
            devKey = baseKey to e.look
            lookKey = null
        }
        val key = devKey to e.amount
        if (key != lookKey) {
            looked = dev?.let { PhotoStore.develop(b, it, e.amount) } ?: b
            lookKey = key
        }
        var out = PhotoStore.retouch(looked, e.tune)
        if (e.stamp) out = PhotoStore.addStamp(out, info.date)
        if (border) out = PhotoStore.addBorder(out, e.border, PhotoStore.deviceName(), info.details)
        return if (insta) PhotoStore.forInstagram(out) else out
    }

    /** Dasselbe Bild ohne Filter und Regler, deckungsgleich mit [render] für den Vorher-Nachher-Vergleich. */
    suspend fun before(e: Edit): Bitmap {
        var out = if (e.blur > 0f) place(raw, e) else base(e)
        if (e.stamp) out = PhotoStore.addStamp(out, info.date)
        return PhotoStore.addBorder(out, e.border, PhotoStore.deviceName(), info.details)
    }

    companion object {
        suspend fun open(context: Context, uri: Uri, maxSide: Int, insta: Boolean = false) =
            Darkroom(PhotoStore.load(context, uri, maxSide), PhotoStore.tiltOf(context, uri), PhotoStore.info(context, uri), insta, DepthStore.load(context, uri))
    }
}
