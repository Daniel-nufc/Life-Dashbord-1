package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.ui.graphics.toArgb
import kotlin.math.roundToInt

/** Vorbild und eigenes Foto als zwei Abzüge auf einem Bild, zum Teilen. Beide im Format des Fotos, aus dem Vorbild wird dafür die Mitte genommen. */
internal fun duo(model: Bitmap, photo: Bitmap): Bitmap {
    val h = DUO_HEIGHT
    // Breiter als hoch würde das Paar sonst zu flach für Instagram
    val w = (h * (photo.width.toFloat() / photo.height).coerceIn(0.5f, 0.9f)).roundToInt()
    val edge = h / 40
    val out = Bitmap.createBitmap(2 * w + 3 * edge, h + 2 * edge, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    c.drawColor(Paper.toArgb())
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    for ((i, b) in listOf(model, photo).withIndex()) {
        val left = edge + i * (w + edge).toFloat()
        c.drawBitmap(b, middle(b.width, b.height, w / h.toFloat()), RectF(left, edge.toFloat(), left + w, edge.toFloat() + h), paint)
    }
    return out
}

/** Der größte Ausschnitt mit diesem Verhältnis, genau aus der Mitte. */
private fun middle(width: Int, height: Int, ratio: Float): Rect {
    val w = minOf(width.toFloat(), height * ratio)
    val h = w / ratio
    return Rect(((width - w) / 2).roundToInt(), ((height - h) / 2).roundToInt(), ((width + w) / 2).roundToInt(), ((height + h) / 2).roundToInt())
}

private const val DUO_HEIGHT = 1440
