package app.blickwinkel

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Reel
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Bilder für ein Video: das ganze Foto ohne Filter und der fertige Ausschnitt. */
class ReelMaker(private val whole: Bitmap, private val done: Bitmap, crop: Frame) {
    val reel = Reel(whole.width, whole.height, crop, WIDTH, HEIGHT)
    // Weit weg flimmert ein großes Foto, dafür gibt es ein kleines
    private val small = (WIDTH.toFloat() / whole.width).let { if (it < 0.7f) Bitmap.createScaledBitmap(whole, WIDTH, (whole.height * it).roundToInt(), true) else whole }
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dark = Paint().apply { color = Ink.toArgb() }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = Yellow.toArgb(); strokeWidth = 9f }
    private val edge = Paint().apply { color = Paper.toArgb() }

    /** Vorschau und Video zeichnen mit denselben Stiften, darum immer nur einer. */
    @Synchronized
    fun draw(c: Canvas, t: Float) {
        val s = reel.at(t)
        val f = reel.crop
        c.drawColor(Ink.toArgb())
        c.drawBitmap(if (s.width < 1.6f * WIDTH) small else whole, null, RectF(s.left, s.top, s.left + s.width, s.top + s.height), smooth)
        val cut = RectF(s.left + f.left * s.width, s.top + f.top * s.height, s.left + f.right * s.width, s.top + f.bottom * s.height)
        if (s.dim > 0f) {
            dark.alpha = (255 * s.dim).roundToInt()
            c.save()
            c.clipOutRect(cut)
            c.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), dark)
            c.restore()
        }
        if (s.wipe > 0f) {
            val x = cut.left + s.wipe * cut.width()
            c.save()
            c.clipRect(cut.left, cut.top, x, cut.bottom)
            c.drawBitmap(done, null, cut, smooth)
            c.restore()
            if (s.wipe < 1f) c.drawRect(x - 3, cut.top, x + 3, cut.bottom, edge)
        }
        if (s.pen > 0f && s.penAlpha > 0f) {
            pen.alpha = (255 * s.penAlpha).roundToInt()
            val path = handFrame(Rect(cut.left, cut.top, cut.right, cut.bottom), 12f).asAndroidPath()
            val m = android.graphics.PathMeasure(path, false)
            val part = android.graphics.Path()
            m.getSegment(0f, m.length * s.pen, part, true)
            c.drawPath(part, pen)
        }
    }

    /** Rechnet das Video Bild für Bild. [progress]: 0 bis 1. */
    suspend fun write(file: File, progress: (Float) -> Unit) = withContext(Dispatchers.Default) {
        val frames = (reel.seconds * FPS).roundToInt()
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var muxer: MediaMuxer? = null
        try {
            codec.configure(
                MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                    setInteger(MediaFormat.KEY_BIT_RATE, 12_000_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                    setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                    setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                    setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                },
                null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
            )
            codec.start()
            val out = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            val info = MediaCodec.BufferInfo()
            var track = -1
            val page = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(page)
            val pixels = IntArray(WIDTH * HEIGHT)
            var sent = 0
            var ended = false
            var idle = 0
            while (!ended) {
                currentCoroutineContext().ensureActive()
                // Antwortet der Baustein im Handy zehn Sekunden nicht mehr, lieber aufhören als ewig warten
                check(++idle < 500) { "Video hängt" }
                if (sent <= frames) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        idle = 0
                        val time = sent * 1_000_000L / FPS
                        if (sent == frames) codec.queueInputBuffer(i, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        else {
                            draw(canvas, sent / FPS.toFloat())
                            page.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
                            yuv(pixels, checkNotNull(codec.getInputImage(i)))
                            codec.queueInputBuffer(i, 0, codec.getInputBuffer(i)!!.capacity(), time, 0)
                            progress(sent / frames.toFloat())
                        }
                        sent++
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = out.addTrack(codec.outputFormat)
                    out.start()
                } else if (o >= 0) {
                    idle = 0
                    if (info.size > 0 && track >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) out.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                    codec.releaseOutputBuffer(o, false)
                    ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                }
            }
            out.stop()
        } catch (e: Throwable) {
            file.delete()
            throw e
        } finally {
            runCatching { codec.stop() }
            codec.release()
            runCatching { muxer?.release() }
        }
    }

    /** Schreibt die Farben so, wie Videos sie speichern: volle Helligkeit, halbe Farbauflösung. */
    private fun yuv(px: IntArray, image: Image) {
        val (yp, up, vp) = image.planes
        val y = yp.buffer
        val u = up.buffer
        val v = vp.buffer
        val row = ByteArray(max(yp.rowStride, WIDTH * yp.pixelStride))
        for (j in 0 until HEIGHT) {
            for (i in 0 until WIDTH) row[i * yp.pixelStride] = luma(px[j * WIDTH + i])
            y.position(j * yp.rowStride)
            y.put(row, 0, (WIDTH - 1) * yp.pixelStride + 1)
        }
        for (j in 0 until HEIGHT / 2) for (i in 0 until WIDTH / 2) {
            val o = 2 * j * WIDTH + 2 * i
            val a = px[o]
            val b = px[o + 1]
            val c = px[o + WIDTH]
            val d = px[o + WIDTH + 1]
            val r = (a shr 16 and 255) + (b shr 16 and 255) + (c shr 16 and 255) + (d shr 16 and 255)
            val g = (a shr 8 and 255) + (b shr 8 and 255) + (c shr 8 and 255) + (d shr 8 and 255)
            val l = (a and 255) + (b and 255) + (c and 255) + (d and 255)
            u.put(j * up.rowStride + i * up.pixelStride, blueness(r, g, l))
            v.put(j * vp.rowStride + i * vp.pixelStride, redness(r, g, l))
        }
    }

    companion object {
        const val WIDTH = 1080
        const val HEIGHT = 1920
        const val FPS = 30

        // BT.709 in ganzen Zahlen, 16 Nachkommastellen; bei den Farben ist die Summe von vier Punkten schon eingerechnet
        internal fun luma(p: Int) = (16 + (11966 * (p shr 16 and 255) + 40254 * (p shr 8 and 255) + 4064 * (p and 255) + 32768 shr 16)).toByte()
        internal fun blueness(r4: Int, g4: Int, b4: Int) = (128 + (-6596 * r4 - 22189 * g4 + 28784 * b4 + 131072 shr 18)).toByte()
        internal fun redness(r4: Int, g4: Int, b4: Int) = (128 + (28784 * r4 - 26145 * g4 - 2639 * b4 + 131072 shr 18)).toByte()

        suspend fun save(context: Context, file: File): Uri = withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Blickwinkel")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
            try {
                resolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                uri
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }
    }
}
