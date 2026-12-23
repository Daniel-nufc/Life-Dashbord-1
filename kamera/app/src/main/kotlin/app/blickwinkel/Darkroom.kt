package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Developer
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Tilt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Entwickelt ein Foto Schritt für Schritt: gerade und zugeschnitten, Filter, eigene Regler, Stempel und Rahmen.
 * Merkt sich die Zwischenstände, damit beim Ziehen an einem Regler nur das Nötige neu gerechnet wird.
 * [insta]: gleich in der Größe entwickeln, die Instagram zeigt.
 */
class Darkroom(private val raw: Bitmap, private val tilt: Tilt?, private val info: PhotoStore.Info, private val insta: Boolean = false, private val layers: Layers? = null, private val clean: (Bitmap, List<Spot>) -> Bitmap = { b, _ -> b }) {
    private var cleanKey = emptyList<Spot>()
    private var cleaned = raw
    private var blurKey: Any? = null
    private var blurred = raw
    private var baseKey: Any? = null
    private var base = raw
    private var devKey: Any? = null
    private var dev: Developer? = null
    private var lookKey: Any? = null
    private var looked = raw

    /** Ganz am Anfang: Was weggeputzt wurde, ist für alles Weitere nie da gewesen. */
    private suspend fun clean(e: Edit): Bitmap {
        if (e.spots.isEmpty()) return raw
        if (e.spots != cleanKey) {
            cleaned = withContext(Dispatchers.IO) { clean(raw, e.spots) }
            cleanKey = e.spots
        }
        return cleaned
    }

    /** Dann die Unschärfe: Filter und Körnung liegen darüber, wie bei einem echten Foto. */
    private suspend fun lens(e: Edit): Bitmap {
        if (e.blur <= 0f || layers == null) return clean(e)
        val key = listOf(e.blur, e.focusX, e.focusY, e.spots)
        if (key != blurKey) {
            blurred = PhotoStore.lensBlur(clean(e), layers, e)
            blurKey = key
        }
        return blurred
    }

    suspend fun base(e: Edit): Bitmap {
        val key = listOf(e.spots, e.blur, e.focusX, e.focusY, e.straight, e.format, e.cropX, e.cropY, e.cropZoom, e.turns, e.flip)
        if (key != baseKey) {
            // Vor dem Filter verkleinern: Körnung bleibt sichtbar und wird nicht mitgeschärft
            base = place(lens(e), e).let { if (insta) PhotoStore.forInstagram(it) else it }
            baseKey = key
        }
        return base
    }

    /** Für das Video: das ganze Foto ohne Filter und wo darin der Ausschnitt liegt. */
    suspend fun whole(e: Edit): Pair<Bitmap, Frame> {
        val b = place(clean(e), Edit(straight = e.straight, turns = e.turns, flip = e.flip))
        return b to (PhotoStore.frameOf(b.width, b.height, e) ?: Frame.FULL)
    }

    private suspend fun place(b: Bitmap, e: Edit) = PhotoStore.cut(if (e.straight) PhotoStore.straighten(b, tilt) else b, e)

    suspend fun render(e: Edit, border: Boolean = true): Bitmap {
        val b = base(e)
        val look = Triple(baseKey, e.look, e.palette)
        if (devKey != look) {
            dev = if (e.plain) null else PhotoStore.prepare(b, e.look, e.palette)
            devKey = look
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
        var out = if (e.blur > 0f) place(clean(e), e) else base(e)
        if (e.stamp) out = PhotoStore.addStamp(out, info.date)
        return PhotoStore.addBorder(out, e.border, PhotoStore.deviceName(), info.details)
    }

    companion object {
        suspend fun open(context: Context, uri: Uri, maxSide: Int, insta: Boolean = false) =
            Darkroom(PhotoStore.load(context, uri, maxSide), PhotoStore.tiltOf(context, uri), PhotoStore.info(context, uri), insta, Library.edit(context, uri).spots.let { s -> DepthStore.load(context, uri, s) ?: DepthStore.load(context, uri) }) { b, spots -> PatchStore.apply(context, uri, b, spots) }
    }
}
