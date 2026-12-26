package app.blickwinkel

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Etwas, das sich bewegt und als Video gespeichert werden kann. */
abstract class Film {
    abstract val seconds: Float

    /** Größe in Punkten, gerade Zahlen, und Bilder je Sekunde. */
    open val width get() = WIDTH
    open val height get() = HEIGHT
    open val fps get() = FPS

    /** Zeichnet den Augenblick [t] (Sekunden) auf [width] mal [height]. Vorschau und Video benutzen dieselben Stifte, darum immer nur einer. */
    abstract fun draw(c: Canvas, t: Float)

    /** Rechnet das Video Bild für Bild. [progress]: 0 bis 1. */
    suspend fun write(file: File, progress: (Float) -> Unit) = withContext(Dispatchers.Default) {
        val frames = (seconds * fps).roundToInt()
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var muxer: MediaMuxer? = null
        try {
            codec.configure(
                MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                    setInteger(MediaFormat.KEY_BIT_RATE, 12_000_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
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
            val page = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(page)
            val pixels = IntArray(width * height)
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
                        val time = sent * 1_000_000L / fps
                        if (sent == frames) codec.queueInputBuffer(i, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        else {
                            draw(canvas, sent / fps.toFloat())
                            page.getPixels(pixels, 0, width, 0, 0, width, height)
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
        val row = ByteArray(max(yp.rowStride, width * yp.pixelStride))
        for (j in 0 until height) {
            for (i in 0 until width) row[i * yp.pixelStride] = luma(px[j * width + i])
            y.position(j * yp.rowStride)
            y.put(row, 0, (width - 1) * yp.pixelStride + 1)
        }
        for (j in 0 until height / 2) for (i in 0 until width / 2) {
            val o = 2 * j * width + 2 * i
            val a = px[o]
            val b = px[o + 1]
            val c = px[o + width]
            val d = px[o + width + 1]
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
