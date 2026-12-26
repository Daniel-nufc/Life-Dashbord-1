package app.blickwinkel

import android.content.Context
import android.graphics.ImageFormat
import android.media.AudioFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import app.blickwinkel.composer.Cutter
import app.blickwinkel.composer.Glow
import app.blickwinkel.composer.Paint
import app.blickwinkel.composer.Roll
import app.blickwinkel.composer.Sound
import app.blickwinkel.composer.SoundTape
import app.blickwinkel.composer.Tape
import app.blickwinkel.composer.Yuv
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Ein Video, das sich ansehen und anhören lässt. */
interface Recording : Tape {
    /** Hat es Ton? */
    val loud: Boolean

    /** Der Ton ab [from], [count] Paare lang, siehe [Sound.fit]. */
    fun sound(from: Float, count: Int): ShortArray
}

/**
 * Liest ein Video aus der Galerie der Reihe nach mit dem Dekoder des Handys. Offen ist nur, was gerade läuft, darum gibt es hier nichts zu schließen.
 * Lässt es sich nicht lesen, wirft schon das Anlegen einen Fehler.
 */
class VideoTape(context: Context, private val uri: Uri) : Recording {
    private val app = context.applicationContext
    private val turn: Int
    override val width: Int
    override val height: Int
    override val fps: Float
    override val seconds: Float
    override val loud: Boolean

    /** Was der Dekoder nicht dazusagt, steht hoffentlich in der Datei. */
    private val transfer: Int
    private val standard: Int

    /** Der übliche Dekoder, derselbe mit zehn Bit je Farbe, oder der langsamere in Software, der bei jedem Android dabei ist. */
    private enum class Way { USUAL, TEN, SOFT }
    private var way = Way.USUAL

    init {
        val file = open()
        try {
            val f = file.getTrackFormat(file.track("video/") ?: throw IOException("kein Bild"))
            turn = f.number(MediaFormat.KEY_ROTATION, 0).mod(360)
            val w = f.getInteger(MediaFormat.KEY_WIDTH)
            val h = f.getInteger(MediaFormat.KEY_HEIGHT)
            width = if (turn % 180 == 0) w else h
            height = if (turn % 180 == 0) h else w
            fps = f.number(MediaFormat.KEY_FRAME_RATE, 30).toFloat().takeIf { it in 5f..960f } ?: 30f
            seconds = if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) / 1e6f else 0f
            loud = file.track("audio/") != null
            transfer = f.number(MediaFormat.KEY_COLOR_TRANSFER, 0)
            standard = f.number(MediaFormat.KEY_COLOR_STANDARD, 0)
            if (w < 64 || h < 64 || seconds <= 0) throw IOException("leer")
        } finally {
            file.release()
        }
        // Ein Bild zur Probe: Was sich hier nicht lesen lässt, soll nicht erst mitten in der Arbeit auffallen
        for (w in Way.entries) {
            way = w
            try {
                probe()
                break
            } catch (e: Exception) {
                Journal(app).add("Video", "$width x $height, Helligkeit $transfer, $w: $e")
                if (w == Way.entries.last()) throw IOException(e)
            }
        }
    }

    private fun probe() = Pictures(Decoder(open(), "video/", 0f, way), 0f).use {
        it.next() ?: throw IOException("kein Bild")
        it.picture()
        Journal(app).add("Video", it.about())
    }

    private fun open() = MediaExtractor().also { e ->
        try {
            e.setDataSource(app, uri, null)
        } catch (t: Throwable) {
            e.release()
            throw t
        }
    }

    override fun from(second: Float): Roll = Pictures(Decoder(open(), "video/", second, way), second)

    /** Ein Dekoder bei der Arbeit: Gepacktes hinein, Fertiges heraus. */
    private class Decoder(private val file: MediaExtractor, kind: String, from: Float, way: Way = Way.USUAL) : AutoCloseable {
        lateinit var codec: MediaCodec
        val info = MediaCodec.BufferInfo()
        private var fed = false
        private var ended = false

        init {
            try {
                val track = file.track(kind) ?: throw IOException("Spur fehlt")
                val format = file.getTrackFormat(track)
                file.selectTrack(track)
                file.seekTo((from * 1_000_000).toLong(), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val mime = format.getString(MediaFormat.KEY_MIME)!!
                codec = if (way != Way.SOFT) MediaCodec.createDecoderByType(mime) else MediaCodec.createByCodecName(
                    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder && it.isSoftwareOnly && it.supportedTypes.any { t -> t.equals(mime, true) } }
                        .minByOrNull { !it.name.startsWith("c2.android.") }?.name ?: throw IOException("kein Dekoder"),
                )
                if (kind == "video/") {
                    format.setInteger(MediaFormat.KEY_COLOR_FORMAT, if (way == Way.TEN) MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010 else MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                    // Aufrichten mache ich selbst; HDR bitte schon umgerechnet, wenn das Handy es kann
                    format.setInteger(MediaFormat.KEY_ROTATION, 0)
                    format.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                }
                codec.configure(format, null, null, 0)
                codec.start()
            } catch (t: Throwable) {
                close()
                throw t
            }
        }

        /** Das nächste fertige Stück, seine Zeit steht in [info]; null = zu Ende. Danach [MediaCodec.releaseOutputBuffer]. */
        fun next(): Int? {
            var idle = 0
            while (!ended) {
                if (++idle > 500) throw IOException("Dekoder hängt")
                if (!fed) {
                    val i = codec.dequeueInputBuffer(0)
                    if (i >= 0) {
                        val n = file.readSampleData(codec.getInputBuffer(i)!!, 0)
                        fed = n < 0
                        if (fed) codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        else {
                            codec.queueInputBuffer(i, 0, n, file.sampleTime, 0)
                            file.advance()
                            idle = 0
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o < 0) continue
                ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                if (info.size > 0) return o
                codec.releaseOutputBuffer(o, false)
            }
            return null
        }

        override fun close() {
            if (::codec.isInitialized) {
                runCatching { codec.stop() }
                codec.release()
            }
            file.release()
        }
    }

    private inner class Pictures(private val decoder: Decoder, private val second: Float) : Roll {
        private var held = -1
        private var y = ByteArray(0)
        private var u = ByteArray(0)
        private var v = ByteArray(0)

        override fun next(): Float? {
            while (true) {
                // Am Ende bleibt das letzte Bild stehen
                val o = decoder.next() ?: return null
                drop()
                val t = decoder.info.presentationTimeUs / 1e6f
                // Ab dem letzten Schlüsselbild muss alles mitlaufen; gebraucht wird erst das, was hier zu sehen ist
                if (t > second - 0.9f / fps) {
                    held = o
                    return t
                }
                decoder.codec.releaseOutputBuffer(o, false)
            }
        }

        /** Macht der Dekoder aus HDR selbst ein normales Bild? Kann er es nicht, streicht Android die Bitte aus dem Format. */
        private fun converted() = runCatching { decoder.codec.inputFormat.number(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, 0) }.getOrDefault(0) == MediaFormat.COLOR_TRANSFER_SDR_VIDEO

        /** Fürs Tagebuch. */
        fun about(): String {
            val f = decoder.codec.getOutputFormat(held)
            return "${decoder.codec.name}, $width x $height, %.1f Bilder, Drehung $turn, Bildformat ${decoder.codec.getOutputImage(held)?.format}, Farben ${f.number(MediaFormat.KEY_COLOR_STANDARD, 0)}/$standard, ".format(java.util.Locale.GERMANY, fps) +
                "Helligkeit ${f.number(MediaFormat.KEY_COLOR_TRANSFER, 0)}/$transfer, selbst umgerechnet ${converted()}, $way"
        }

        private fun drop() {
            if (held >= 0) decoder.codec.releaseOutputBuffer(held, false)
            held = -1
        }

        override fun picture(): Yuv {
            val image = decoder.codec.getOutputImage(held) ?: throw IOException("Bild fehlt")
            val f = decoder.codec.getOutputFormat(held)
            val box = image.cropRect
            val w = box.width() / 2 * 2
            val h = box.height() / 2 * 2
            val x = box.left / 2 * 2
            val z = box.top / 2 * 2
            val (yp, up, vp) = image.planes
            val paint = when (f.number(MediaFormat.KEY_COLOR_STANDARD, standard)) {
                MediaFormat.COLOR_STANDARD_BT2020 -> Paint.BT2020
                MediaFormat.COLOR_STANDARD_BT601_PAL, MediaFormat.COLOR_STANDARD_BT601_NTSC -> Paint.BT601
                MediaFormat.COLOR_STANDARD_BT709 -> Paint.BT709
                else -> if (minOf(w, h) >= 720) Paint.BT709 else Paint.BT601
            }
            val glow = when (f.number(MediaFormat.KEY_COLOR_TRANSFER, if (converted()) 0 else transfer)) {
                MediaFormat.COLOR_TRANSFER_HLG -> Glow.HLG
                MediaFormat.COLOR_TRANSFER_ST2084 -> Glow.PQ
                else -> null
            }
            val full = f.number(MediaFormat.KEY_COLOR_RANGE, 0) == MediaFormat.COLOR_RANGE_FULL
            if (image.format == ImageFormat.YCBCR_P010) {
                // Zehn Bit je Farbe: Das obere Byte ist, was wir brauchen
                y = yp.high(x, z, w, h, y)
                u = up.high(x / 2, z / 2, w / 2, h / 2, u)
                v = vp.high(x / 2, z / 2, w / 2, h / 2, v)
                return Yuv(w, h, y, w, u, v, w / 2, 1, turn, paint, full, glow)
            }
            y = yp.bytes(x, z, y)
            u = up.bytes(x / 2, z / 2, u)
            v = vp.bytes(x / 2, z / 2, v)
            return Yuv(w, h, y, yp.rowStride, u, v, up.rowStride, up.pixelStride, turn, paint, full, glow)
        }

        private fun Image.Plane.bytes(x: Int, y: Int, old: ByteArray): ByteArray {
            val b = buffer.duplicate().apply { position(y * rowStride + x * pixelStride) }
            return (if (old.size >= b.remaining()) old else ByteArray(b.remaining())).also { b.get(it, 0, b.remaining()) }
        }

        private fun Image.Plane.high(x: Int, y: Int, w: Int, h: Int, old: ByteArray): ByteArray {
            val out = if (old.size == w * h) old else ByteArray(w * h)
            val b = buffer.duplicate()
            val row = ByteArray((w - 1) * pixelStride + 2)
            for (j in 0 until h) {
                b.position((y + j) * rowStride + x * pixelStride)
                b.get(row)
                for (i in 0 until w) out[j * w + i] = row[i * pixelStride + 1]
            }
            return out
        }

        override fun close() = decoder.close()
    }

    override fun sound(from: Float, count: Int): ShortArray {
        if (!loud) return ShortArray(2 * count)
        Decoder(open(), "audio/", from).use { d ->
            val end = from + count / Sound.RATE.toFloat()
            var tape: SoundTape? = null
            while (true) {
                val o = d.next() ?: break
                val f = d.codec.getOutputFormat(o)
                val t = d.info.presentationTimeUs
                val part = d.codec.getOutputBuffer(o)!!.samples(d.info, f.number(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT))
                d.codec.releaseOutputBuffer(o, false)
                val to = tape ?: f.getInteger(MediaFormat.KEY_SAMPLE_RATE).let { rate -> SoundTape((from * 1e6).toLong(), rate, f.getInteger(MediaFormat.KEY_CHANNEL_COUNT), (count.toLong() * rate / Sound.RATE + rate / 5).toInt()) }.also { tape = it }
                to.add(t, part)
                if (t / 1e6f > end) break
            }
            return tape?.fit(count) ?: ShortArray(2 * count)
        }
    }

    private fun ByteBuffer.samples(info: MediaCodec.BufferInfo, coding: Int): ShortArray {
        position(info.offset)
        limit(info.offset + info.size)
        val b = order(ByteOrder.nativeOrder())
        return if (coding == AudioFormat.ENCODING_PCM_FLOAT) b.asFloatBuffer().let { f -> ShortArray(f.remaining()) { (f.get(it).coerceIn(-1f, 1f) * 32767).toInt().toShort() } }
        else b.asShortBuffer().let { s -> ShortArray(s.remaining()).also { s.get(it) } }
    }

    override fun close() = Unit

    companion object {
        /** Dolby Vision vom iPhone steckt zweimal in der Datei; die zweite Spur ist gewöhnliches HEVC und lässt sich überall lesen. */
        private fun MediaExtractor.track(kind: String) = (0 until trackCount).map { it to getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty() }
            .filter { it.second.startsWith(kind) }.minByOrNull { it.second == MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION }?.first
        private fun MediaFormat.number(key: String, other: Int) = if (containsKey(key)) getInteger(key) else other

        /** Wann diese Videos aufgenommen wurden, in Millisekunden; null = steht nirgends. Alle aus derselben Quelle, sonst gehen die Uhren verschieden. */
        fun times(context: Context, uris: List<Uri>): List<Long?> {
            val inside = uris.map { uri ->
                runCatching { MediaMetadataRetriever().use { m -> m.setDataSource(context, uri); Cutter.clock(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)) } }.getOrNull()
            }
            if (inside.all { it != null }) return inside
            return uris.map { uri ->
                runCatching { context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATE_TAKEN), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0).takeIf { it > 0 } else null } }.getOrNull()
            }
        }
    }
}
