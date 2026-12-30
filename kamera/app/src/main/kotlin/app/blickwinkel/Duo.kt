package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.toArgb
import kotlin.math.max
import kotlin.math.roundToInt

/** Vorbild und eigenes Foto als zwei gleich hohe Abzüge auf einem Bild, zum Teilen. Nichts wird abgeschnitten. */
internal fun duo(model: Bitmap, photo: Bitmap): Bitmap {
    val edge = DUO_HEIGHT / 40f
    val pair = listOf(model, photo).map { it to DUO_HEIGHT * it.width.toFloat() / it.height }
    val width = pair.sumOf { it.second.toDouble() }.toFloat() + 3 * edge
    // Flacher zeigt Instagram kein Bild, dann bleibt oben und unten mehr Papier
    val height = max(DUO_HEIGHT + 2 * edge, width / FLATTEST)
    val out = Bitmap.createBitmap(width.roundToInt(), height.roundToInt(), Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    c.drawColor(Paper.toArgb())
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    val top = (height - DUO_HEIGHT) / 2
    var left = edge
    for ((b, w) in pair) {
        c.drawBitmap(b, null, RectF(left, top, left + w, top + DUO_HEIGHT), paint)
        left += w + edge
    }
    return out
}

private const val DUO_HEIGHT = 1440f
private const val FLATTEST = 1.9f
