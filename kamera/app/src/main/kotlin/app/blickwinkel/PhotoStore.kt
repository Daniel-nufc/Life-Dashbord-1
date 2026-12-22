package app.blickwinkel

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import app.blickwinkel.composer.Look
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

enum class Border(val title: String) { NONE("Ohne"), SHOT_ON("Weißer Rahmen"), STORY("Story 9:16") }

object PhotoStore {
    const val FOLDER = "Pictures/Blickwinkel"

    suspend fun load(context: Context, uri: Uri, maxSide: Int): Bitmap = withContext(Dispatchers.IO) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val side = max(info.size.width, info.size.height)
            if (side > maxSide) {
                val s = maxSide.toFloat() / side
                d.setTargetSize((info.size.width * s).roundToInt(), (info.size.height * s).roundToInt())
            }
        }
    }

    suspend fun applyLook(src: Bitmap, look: Look): Bitmap = withContext(Dispatchers.Default) {
        if (look == Look.ORIGINAL) return@withContext src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val rows = 256
        val tone = if (look == Look.AUTO) {
            val small = Bitmap.createScaledBitmap(src, 160, 160, true)
            Look.autoTone(IntArray(160 * 160).also { small.getPixels(it, 0, 160, 0, 0, 160, 160) })
        } else null
        coroutineScope {
            (0 until src.height step rows).map { y ->
                async {
                    val h = min(rows, src.height - y)
                    val px = IntArray(src.width * h)
                    src.getPixels(px, 0, src.width, 0, y, src.width, h)
                    look.apply(px, tone)
                    out.setPixels(px, 0, src.width, 0, y, src.width, h)
                }
            }.awaitAll()
        }
        out
    }

    /** Kameradaten für den Rahmen, z. B. „67mm  f/2.4  1/250s  ISO50“. */
    fun details(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.openInputStream(uri)!!.use { s ->
            val e = ExifInterface(s)
            val mm = e.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
            val f = e.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
            val t = e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
            val iso = e.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, 0)
            listOfNotNull(
                "${mm}mm".takeIf { mm > 0 },
                String.format(Locale.US, "f/%.1f", f).takeIf { f > 0 },
                (if (t >= 0.5) String.format(Locale.US, "%.1fs", t) else "1/${(1 / max(t, 1e-6)).roundToInt()}s").takeIf { t > 0 },
                "ISO$iso".takeIf { iso > 0 },
            ).joinToString("   ")
        }
    }.getOrDefault("")

    fun deviceName(model: String = Build.MODEL): String = when {
        model.startsWith("SM-S931") -> "Galaxy S25"
        model.startsWith("SM-S936") -> "Galaxy S25+"
        model.startsWith("SM-S938") -> "Galaxy S25 Ultra"
        model.startsWith("SM-X80") -> "Galaxy Tab S8+"
        else -> model
    }

    fun addBorder(photo: Bitmap, border: Border, device: String, details: String): Bitmap = when (border) {
        Border.NONE -> photo
        Border.SHOT_ON -> {
            val u = min(photo.width, photo.height) / 100f
            val out = Bitmap.createBitmap((photo.width + 5 * u).roundToInt(), (photo.height + 16 * u).roundToInt(), Bitmap.Config.ARGB_8888)
            Canvas(out).apply {
                drawColor(Color.WHITE)
                drawBitmap(photo, 2.5f * u, 2.5f * u, null)
                caption(this, out.width / 2f, photo.height + 8.4f * u, u, device, details, Color.BLACK)
            }
            out
        }
        Border.STORY -> {
            val w = 1080
            val h = 1920
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(out).apply {
                drawColor(Color.rgb(11, 11, 12))
                val s = min((w - 96f) / photo.width, 1400f / photo.height)
                val pw = photo.width * s
                val ph = photo.height * s
                val left = (w - pw) / 2
                val top = (h - ph) / 2 - 40
                drawBitmap(photo, null, RectF(left, top, left + pw, top + ph), Paint(Paint.FILTER_BITMAP_FLAG))
                caption(this, w / 2f, top + ph + 84, 10f, device, details, Color.WHITE)
            }
            out
        }
    }

    private fun caption(c: Canvas, cx: Float, y: Float, u: Float, device: String, details: String, color: Int) {
        val light = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; alpha = 170; textSize = 3.2f * u }
        val bold = Paint(light).apply { alpha = 255; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val pre = "Aufgenommen mit "
        val x = cx - (light.measureText(pre) + bold.measureText(device)) / 2
        c.drawText(pre, x, y, light)
        c.drawText(device, x + light.measureText(pre), y, bold)
        val small = Paint(light).apply { alpha = 130; textSize = 2.3f * u; textAlign = Paint.Align.CENTER }
        c.drawText(details, cx, y + 4 * u, small)
    }

    suspend fun save(context: Context, bitmap: Bitmap): Uri = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "Blickwinkel_${System.currentTimeMillis()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            resolver.openOutputStream(uri)!!.use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
}
