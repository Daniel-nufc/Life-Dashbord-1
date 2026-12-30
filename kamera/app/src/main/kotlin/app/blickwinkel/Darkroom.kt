package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import app.blickwinkel.composer.Developer
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Splash
import app.blickwinkel.composer.Tilt
import app.blickwinkel.composer.ZoneRetoucher
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * So groß muss das ganze Foto geladen werden, damit vom Ausschnitt noch [want] Punkte an der langen Seite bleiben: Geladen wird immer
 * alles und erst danach zugeschnitten, ein Schatz wäre sonst verwaschen. [most] schützt den Speicher.
 */
internal fun Edit.side(want: Int, most: Int = 4000): Int = (want * cropZoom * if (format == Format.SQUARE || tall) 4f / 3 else 1f).roundToInt().coerceAtMost(maxOf(want, most))

/** Höchstens [side] Punkte an der langen Seite. In Schritten halbiert, sonst flimmern feine Linien. */
internal fun Bitmap.within(side: Int): Bitmap {
    val k = side.toFloat() / maxOf(width, height)
    if (k >= 1) return this
    var b = this
    while (maxOf(b.width, b.height) >= 2 * side) b = Bitmap.createScaledBitmap(b, maxOf(1, b.width / 2), maxOf(1, b.height / 2), true)
    return Bitmap.createScaledBitmap(b, (k * width).roundToInt().coerceAtLeast(1), (k * height).roundToInt().coerceAtLeast(1), true)
}

/**
 * Entwickelt ein Foto Schritt für Schritt: gerade und zugeschnitten, Filter, eigene Regler, Stempel und Rahmen.
 * Merkt sich die Zwischenstände, damit beim Ziehen an einem Regler nur das Nötige neu gerechnet wird.
 * [insta]: gleich in der Größe entwickeln, die Instagram zeigt.
 */
class Darkroom(private val raw: Bitmap, private val tilt: Tilt?, private val info: PhotoStore.Info, private val insta: Boolean = false, private val layers: Layers? = null, private val clean: (Bitmap, List<Spot>) -> Bitmap = { b, _ -> b }) {
    /** Bereiche, die es in diesem Foto gibt. Ein übertragener Look kann mehr verlangen, dann fällt das weg. */
    private val parts = layers?.let(ZoneRetoucher::of).orEmpty()
    private var cleanKey = emptyList<Spot>()
    private var cleaned = raw
    private var blurKey: Any? = null
    private var blurred = raw
    private var baseKey: Any? = null
    private var base = raw
    private var mapKey: Any? = null
    private var map: Layers? = null
    private var airKey: Any? = null
    private var aired = raw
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
        val key = listOf(e.spots, e.blur, e.focusX, e.focusY, e.placed, e.format, e.cropX, e.cropY, e.cropZoom, e.tall)
        if (key != baseKey) {
            // Vor dem Filter verkleinern: Körnung bleibt sichtbar und wird nicht mitgeschärft
            base = place(lens(e), e).let { if (insta) PhotoStore.forInstagram(it) else it }
            baseKey = key
        }
        return base
    }

    /** Nah und fern, genauso gedreht und zugeschnitten wie das Foto. */
    private suspend fun map(e: Edit): Layers? {
        val l = layers ?: return null
        val key = listOf(e.placed, e.format, e.cropX, e.cropY, e.cropZoom, e.tall)
        if (key != mapKey) {
            map = PhotoStore.place(l) { place(it, e) }
            mapKey = key
        }
        return map
    }

    /** Nach dem Filter: Der hellt dunkle Büsche auf und würde den Nebel davor überstrahlen. Seine Farbe nimmt sich der Nebel aus dem fertigen Himmel. */
    private suspend fun aired(b: Bitmap, e: Edit): Bitmap {
        if (e.air == null || layers == null) return b
        val key = Triple(lookKey, e.air, e.airAmount)
        if (key != airKey) {
            aired = map(e)?.let { PhotoStore.weather(b, it, e) } ?: b
            airKey = key
        }
        return aired
    }

    /** Für das Video: das ganze Foto ohne Filter und wo darin der Ausschnitt liegt. */
    suspend fun whole(e: Edit): Pair<Bitmap, Frame> {
        val b = place(clean(e), e.placed)
        return b to (PhotoStore.frameOf(b.width, b.height, e) ?: Frame.FULL)
    }

    private suspend fun place(b: Bitmap, e: Edit) = PhotoStore.cut(PhotoStore.level(b, tilt, e), e)

    /** Wie lang das Foto in der Auflösung von [b] ohne Zuschnitt wäre. */
    private fun uncut(b: Bitmap, e: Edit): Int {
        val side = e.turns % 2 == 1
        val w = if (side) raw.height else raw.width
        val h = if (side) raw.width else raw.height
        val f = PhotoStore.frameOf(w, h, e) ?: Frame.FULL
        return (maxOf(b.width, b.height) * maxOf(w, h) / maxOf(f.width * w, f.height * h)).roundToInt()
    }

    suspend fun render(e: Edit, border: Boolean = true): Bitmap {
        val b = base(e)
        val look = listOf(baseKey, e.look, e.palette, e.mood, e.face)
        if (devKey != look) {
            dev = if (e.plain) null else PhotoStore.prepare(b, e.look, e.palette, e.mood, uncut(b, e), e.face)
            devKey = look
            lookKey = null
        }
        val key = devKey to e.amount
        if (key != lookKey) {
            looked = dev?.let { PhotoStore.develop(b, it, e.amount) } ?: b
            lookKey = key
        }
        var out = aired(looked, e)
        val zones = e.zones.filterKeys { it in parts }
        if (zones.isNotEmpty()) map(e)?.let { out = PhotoStore.zones(out, it, zones, uncut(b, e)) }
        out = PhotoStore.retouch(out, e.tune, uncut(b, e))
        // Ganz am Schluss, sonst färbt der Filter das Graue wieder ein
        if (e.splash > 0f && layers?.let(Splash::useful) == true) map(e)?.let { out = PhotoStore.splash(out, it, e.splash) }
        if (e.stamp) out = PhotoStore.addStamp(out, info.date)
        if (border) out = PhotoStore.addBorder(out, e.border, PhotoStore.deviceName(), info.details)
        // Mit Rahmen ist es wieder breiter. Geschärft ist es aber schon
        return if (insta) PhotoStore.forInstagram(out, crisp = false) else out
    }

    /** Dasselbe Bild ohne Filter und Regler, deckungsgleich mit [render] für den Vorher-Nachher-Vergleich. */
    suspend fun before(e: Edit): Bitmap {
        var out = if (e.blur > 0f) place(clean(e), e) else base(e)
        if (e.stamp) out = PhotoStore.addStamp(out, info.date)
        return PhotoStore.addBorder(out, e.border, PhotoStore.deviceName(), info.details)
    }

    companion object {
        suspend fun open(context: Context, uri: Uri, maxSide: Int, insta: Boolean = false) = withContext(Dispatchers.IO) {
            Darkroom(PhotoStore.load(context, uri, maxSide), PhotoStore.tiltOf(context, uri), PhotoStore.info(context, uri), insta, Library.edit(context, uri).spots.let { s -> DepthStore.load(context, uri, s) ?: DepthStore.load(context, uri) }) { b, spots -> PatchStore.apply(context, uri, b, spots) }
        }
    }
}
