package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import app.blickwinkel.composer.LongShot
import app.blickwinkel.composer.RgbImage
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
}

/** Nimmt höchstens zehn Sekunden aus der Mitte des Videos, gleichmäßig verteilt. */
class VideoClip(context: Context, uri: Uri) : Clip {
    private val video = MediaMetadataRetriever()
    private val picked: List<Int>
    private val every: Int
    private val turn: Int
    private val rawWide: Boolean
    private val batch: Int
    private val counted: Boolean

    init {
        try {
            video.setDataSource(context, uri)
            fun number(key: Int) = video.extractMetadata(key)?.toLongOrNull() ?: 0L
            val frames = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT).toInt()
            val millis = number(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val w = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            check(millis > 0 && w > 0 && h > 0) { "kein Video" }
            // Nicht jedes Video verrät, wie viele Bilder es hat; dann wird nach der Zeit gesucht
            counted = frames > 0
            picked = pick(if (counted) frames else (millis * GUESSED_FPS / 1000).toInt().coerceAtLeast(1), millis)
            every = if (picked.size > 1) picked[1] - picked[0] else 1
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
        val picked = if (all) (picked.first()..picked.last()).toList() else picked
        var size: Pair<Int, Int>? = null
        var last: Bitmap? = null
        var i = 0
        while (i < picked.size) {
            val from = picked[i]
            val until = picked.indexOfLast { it < from + batch }
            val some = if (counted) video.getFramesAtIndex(from, picked[until] - from + 1) else null
            for (k in i..until) {
                // Manche Videos haben am Ende weniger Bilder, als sie angeben: Dann zählt das letzte noch einmal, damit die Nummern stimmen
                val raw = if (some != null) some.getOrNull(picked[k] - from) else video.getFrameAtTime(picked[k] * 1_000_000L / GUESSED_FPS, MediaMetadataRetriever.OPTION_CLOSEST)
                val b = raw?.let(::upright) ?: checkNotNull(last) { "keine Bilder" }
                last = b
                val f = min(1f, side / max(b.width, b.height).toFloat())
                val (w, h) = size ?: ((b.width * f).roundToInt() to (b.height * f).roundToInt()).also { size = it }
                val s = Bitmap.createScaledBitmap(half(b, w), w, h, true).let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
                step((picked[k] - picked[0]) / every.toFloat(), RgbImage(w, h, IntArray(w * h).also { s.getPixels(it, 0, w, 0, 0, w, h) }))
            }
            i = until + 1
        }
    }

    /** Hochkant gefilmt, kommt aber quer heraus: dann von Hand drehen. */
    private fun upright(b: Bitmap): Bitmap =
        if (turn % 180 != 0 && b.width != b.height && b.width > b.height == rawWide) Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(turn.toFloat()) }, true) else b

    /** In Schritten halbieren, sonst flimmern feine Linien und das Ausrichten wird ungenau. */
    private fun half(b: Bitmap, width: Int): Bitmap {
        var s = b
        while (s.width >= 2 * width && s.height > 1) s = Bitmap.createScaledBitmap(s, s.width / 2, s.height / 2, true)
        return s
    }

    override fun close() = video.release()

    companion object {
        private const val GUESSED_FPS = 30L

        /** Welche Bilder: höchstens zehn Sekunden aus der Mitte, höchstens [LongShot.MOST] Stück. */
        internal fun pick(frames: Int, millis: Long): List<Int> {
            val use = if (millis <= 10_000) frames else (frames * 10_000L / millis).toInt().coerceAtLeast(1)
            val start = (frames - use) / 2
            val step = (use + LongShot.MOST - 1) / LongShot.MOST
            return (0 until use step step).map { start + it }
        }
    }
}
