package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import app.blickwinkel.composer.Footage
import app.blickwinkel.composer.LongShot
import app.blickwinkel.composer.RgbImage
import app.blickwinkel.composer.Tilt
import app.blickwinkel.composer.Upright
import java.io.Closeable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Einzelbilder aus einem Video, aufrecht und alle gleich groß. */
interface Clip : Closeable {
    /** So viele Bilder werden gebraucht. */
    val count: Int

    /** Der Reihe nach die Bilder 0, 1, 2 …, die lange Seite höchstens [side] Punkte. [all]: auch die ausgelassenen dazwischen, etwa 0,33 und 0,67. */
    fun each(side: Int, all: Boolean = false, step: (Float, RgbImage) -> Unit)

    /** Nur die Bilder [which] aus [each], der Reihe nach. */
    fun some(which: Collection<Int>, side: Int, step: (Int, RgbImage) -> Unit) = each(side) { i, b -> if (i.roundToInt() in which) step(i.roundToInt(), b) }

    /** Alle Bilder des Videos zwischen den Bildern [from] und [to] aus [each], auch die ausgelassenen, etwa 30 je Sekunde. */
    fun span(from: Int, to: Int, side: Int, step: (RgbImage) -> Unit) = each(side, all = true) { i, b -> if (i >= from && i <= to) step(b) }

    /** So viele von [count] gehören zu einer Sekunde. */
    val fps: Int get() = 30

    /** Das Video ist länger, nur ein Stück aus der Mitte zählt. */
    val cut: Boolean get() = false
}

/** Nimmt höchstens 13 Sekunden aus der Mitte des Videos, gleichmäßig verteilt. [fluent]: lieber ein kürzeres Stück, dafür flüssig, etwa 30 Bilder je Sekunde. */
class VideoClip(context: Context, uri: Uri, fluent: Boolean = false) : Clip {
    private val video = MediaMetadataRetriever()
    private val picked: List<Int>
    private val every: Int
    private val turn: Int
    private val rawWide: Boolean
    private val batch: Int
    private val counted: Boolean
    override val cut: Boolean
    override val fps: Int

    /** Bilder, die das Video verspricht, aber nicht hat, und welches davor stattdessen gilt. */
    private val holes = HashMap<Int, Int>()

    init {
        try {
            video.setDataSource(context, uri)
            fun number(key: Int) = video.extractMetadata(key)?.toLongOrNull() ?: 0L
            val frames = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT).toInt()
            val millis = number(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val w = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            check(millis > 0 && w > 0 && h > 0) { "kein Video" }
            cut = millis > LONG
            // Nicht jedes Video verrät, wie viele Bilder es hat; dann wird nach der Zeit gesucht
            counted = frames > 0
            val all = if (counted) frames else (millis * GUESSED_FPS / 1000).toInt().coerceAtLeast(1)
            picked = if (fluent) fluent(all, millis) else pick(all, millis)
            every = if (picked.size > 1) picked[1] - picked[0] else 1
            fps = (all * 1000f / millis / every).roundToInt().coerceIn(5, 60)
            turn = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt()
            rawWide = w > h
            // Rückt der Reihe nach vor, das ist viel schneller, als jedes Bild einzeln anzuspringen; so viele passen gut in den Speicher
            batch = (130_000_000L / (4 * w * h)).toInt().coerceIn(1, 24)
        } catch (e: Exception) {
            video.release()
            throw e
        }
    }

    override val count get() = picked.size

    override fun each(side: Int, all: Boolean, step: (Float, RgbImage) -> Unit) {
        val from = picked[0]
        val list = if (all) (from..picked.last()).toList() else picked
        read(list, side) { k, b -> step((list[k] - from) / every.toFloat(), b) }
    }

    override fun some(which: Collection<Int>, side: Int, step: (Int, RgbImage) -> Unit) {
        val order = which.sorted()
        read(order.map { holes[picked[it]] ?: picked[it] }, side) { k, b -> step(order[k], b) }
    }

    override fun span(from: Int, to: Int, side: Int, step: (RgbImage) -> Unit) =
        // Fehlt gleich das erste, gibt es noch keins davor, das einspringen könnte
        read((picked[from]..picked[to] step (fps * every / 30f).roundToInt().coerceAtLeast(1)).mapIndexed { k, i -> if (k == 0) holes[i] ?: i else i }, side) { _, b -> step(b) }

    /** Holt die Bilder [picked] der Reihe nach; [step] bekommt, das wievielte es ist. */
    private fun read(picked: List<Int>, side: Int, step: (Int, RgbImage) -> Unit) {
        var size: Pair<Int, Int>? = null
        var last: Bitmap? = null
        var real = 0
        var i = 0
        while (i < picked.size) {
            val from = picked[i]
            val until = picked.indexOfLast { it < from + batch }
            val some = if (counted) video.getFramesAtIndex(from, picked[until] - from + 1) else null
            for (k in i..until) {
                // Manche Videos haben weniger Bilder, als sie angeben: Dann zählt das letzte noch einmal, damit die Nummern stimmen
                val raw = if (some != null) some.getOrNull(picked[k] - from) else video.getFrameAtTime(picked[k] * 1_000_000L / GUESSED_FPS, MediaMetadataRetriever.OPTION_CLOSEST)
                if (raw != null) real = picked[k] else if (last != null) holes[picked[k]] = real
                val b = raw?.upright(turn, rawWide) ?: checkNotNull(last) { "keine Bilder" }
                last = b
                val f = min(1f, side / max(b.width, b.height).toFloat())
                val (w, h) = size ?: ((b.width * f).roundToInt() to (b.height * f).roundToInt()).also { size = it }
                val s = Bitmap.createScaledBitmap(half(b, w), w, h, true).let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
                step(k, RgbImage(w, h, IntArray(w * h).also { s.getPixels(it, 0, w, 0, 0, w, h) }))
            }
            i = until + 1
        }
    }

    /** In Schritten halbieren, sonst flimmern feine Linien und das Ausrichten wird ungenau. */
    private fun half(b: Bitmap, width: Int): Bitmap {
        var s = b
        while (s.width >= 2 * width && s.height > 1) s = Bitmap.createScaledBitmap(s, s.width / 2, s.height / 2, true)
        return s
    }

    override fun close() = video.release()

    companion object {
        private const val GUESSED_FPS = 30L

        /** So viele Millisekunden. Selbst gefilmt sind es höchstens zwölf Sekunden: Da darf nichts fehlen, sonst fehlt bei „Lichtschrift“ eine Ziffer. */
        private const val LONG = 13_000L

        /** Welche Bilder: höchstens 13 Sekunden aus der Mitte, höchstens [LongShot.MOST] Stück. */
        internal fun pick(frames: Int, millis: Long): List<Int> {
            val use = if (millis <= LONG) frames else (frames * LONG / millis).toInt().coerceAtLeast(1)
            val start = (frames - use) / 2
            val step = (use + LongShot.MOST - 1) / LongShot.MOST
            return (0 until use step step).map { start + it }
        }

        /** Etwa 30 je Sekunde, aus der Mitte, höchstens [LongShot.MOST] Stück. */
        internal fun fluent(frames: Int, millis: Long): List<Int> {
            val step = (frames * 1000f / millis / 30).roundToInt().coerceAtLeast(1)
            val n = min(LongShot.MOST, (frames + step - 1) / step)
            val start = (frames - (n - 1) * step - 1) / 2
            return (0 until n).map { start + it * step }
        }
    }
}

/** Hochkant gefilmt, kommt aber quer heraus: dann von Hand drehen. [turn] und [rawWide] stehen im Video. */
private fun Bitmap.upright(turn: Int, rawWide: Boolean): Bitmap =
    if (turn % 180 != 0 && width != height && width > height == rawWide) Bitmap.createBitmap(this, 0, 0, width, height, Matrix().apply { postRotate(turn.toFloat()) }, true) else this

/** Ein Video zum Nachschlagen an jeder Stelle, für „Beste Momente“. Android liest daraus immer nur ein Bild auf einmal. */
interface Scan : Footage, Closeable {
    /** Das Bild in der Größe, die das Video hergibt. */
    fun full(second: Float): Bitmap?

    /** Dasselbe klein, für die Vorschau: ein 8K-Bild allein braucht über 100 MB. */
    fun small(second: Float, side: Int): Bitmap?

    /** Wie schief es ist; null = gerade oder nicht sicher. */
    fun tilt(second: Float): Tilt?
}

class VideoScan(context: Context, uri: Uri) : Scan {
    private val video = MediaMetadataRetriever()
    private val turn: Int
    private val wide: Int
    private val high: Int
    private val tilts = HashMap<Float, Tilt?>()
    private var closed = false
    override val seconds: Float
    override val side get() = max(wide, high)

    init {
        try {
            video.setDataSource(context, uri)
            fun number(key: Int) = video.extractMetadata(key)?.toLongOrNull() ?: 0L
            seconds = number(MediaMetadataRetriever.METADATA_KEY_DURATION) / 1000f
            turn = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt()
            wide = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
            high = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            check(seconds > 0 && wide > 0 && high > 0) { "kein Video" }
        } catch (e: Exception) {
            video.release()
            throw e
        }
    }

    @Synchronized
    private fun read(second: Float, side: Int): Bitmap? {
        check(!closed) { "schon zu" }
        val at = (second * 1_000_000).toLong()
        val f = min(1f, side / max(wide, high).toFloat())
        val b = if (f == 1f) video.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST)
        // Ob Android die Maße vor oder nach dem Drehen meint, ist egal: Es passt das Bild in dieses Quadrat ein
        else video.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST, side, side)
        return b?.upright(turn, wide > high)?.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
    }

    override fun full(second: Float) = read(second, Int.MAX_VALUE)

    override fun small(second: Float, side: Int) = read(second, side)

    override fun at(second: Float, side: Int) = read(second, side)?.let(PhotoStore::rgb)

    override fun tilt(second: Float): Tilt? = synchronized(tilts) {
        if (second !in tilts) tilts[second] = at(second, 800)?.let(Upright::tilt)
        tilts[second]
    }

    override fun straight(second: Float, side: Int): RgbImage? = read(second, side)?.let { PhotoStore.rgb(PhotoStore.leveled(it, tilt(second), Edit())) }

    @Synchronized
    override fun close() {
        if (!closed) video.release()
        closed = true
    }
}
