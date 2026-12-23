package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Collage
import app.blickwinkel.composer.Format
import kotlin.math.roundToInt

/** Farbe des Blatts, auf dem die Fotos liegen. */
enum class Paperstock(val title: String, val color: Int, val gap: Float) {
    WHITE("Weiß", 0xFFF4F1EA.toInt(), 0.03f), BLACK("Schwarz", 0xFF0E0E0D.toInt(), 0.03f), NONE("Ohne Rand", 0xFF0E0E0D.toInt(), 0f)
}

/** Ein Foto für die Collage. [x], [y]: Was auf jeden Fall drauf sein soll, bei Menschen das Gesicht. */
class Piece(val image: Bitmap, val x: Float = 0.5f, val y: Float = 0.45f)

fun drawCollage(pieces: List<Piece>, format: Format, paper: Paperstock, width: Int): Bitmap {
    val height = (width / format.ratio).roundToInt()
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out).apply { drawColor(paper.color) }
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    Collage.cells(pieces.size, format.ratio, paper.gap).zip(pieces) { c, p ->
        val b = p.image
        val from = Collage.cover(b.width, b.height, c.width * width / (c.height * height), p.x, p.y)
        canvas.drawBitmap(
            b, Rect((from.left * b.width).roundToInt(), (from.top * b.height).roundToInt(), (from.right * b.width).roundToInt(), (from.bottom * b.height).roundToInt()),
            RectF(c.left * width, c.top * height, c.right * width, c.bottom * height), paint,
        )
    }
    return out
}

/** Mehrere Fotos auf einem Bild. [image] = null: wird noch gelegt. */
@Composable
fun CollageScreen(
    image: Bitmap?, count: Int, format: Format, paper: Paperstock, busy: Boolean,
    onFormat: (Format) -> Unit, onPaper: (Paperstock) -> Unit, onSave: () -> Unit, onShare: () -> Unit, onInstagram: () -> Unit, onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        PageHead("Collage") { QuietButton("Zurück", onClick = onBack) }
        Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), Alignment.Center) {
            if (image == null) CircularProgressIndicator(color = Yellow) else Image(image.asImageBitmap(), "Deine Collage", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        OptionRow(Modifier.padding(bottom = 8.dp)) {
            Option("Story", format == Format.STORY) { onFormat(Format.STORY) }
            Option("Beitrag", format == Format.POST) { onFormat(Format.POST) }
        }
        OptionRow(Modifier.padding(bottom = 10.dp)) { Paperstock.entries.forEach { p -> Option(p.title, p == paper) { onPaper(p) } } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
            val ready = image != null && !busy
            ActionButton("Speichern", Modifier.weight(1f), enabled = ready, onClick = onSave)
            ActionButton("Teilen", Modifier.weight(1f), enabled = ready, onClick = onShare)
            ActionButton("Instagram", Modifier.weight(1f), strong = true, enabled = ready, onClick = onInstagram)
        }
        if (count == 3) Text("Das zuerst gewählte Foto ist das große.", Modifier.padding(start = 16.dp, bottom = 10.dp), style = Small)
    }
}
