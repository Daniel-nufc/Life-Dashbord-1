package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Reel
import app.blickwinkel.composer.Relief
import app.blickwinkel.composer.Show
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/** Schrift im Video: vorn „Mein [title]“, dann zu jedem Foto ein Wort. */
class ShowWords(val title: String, each: List<String>) { val each = each.map { it.uppercase(Locale.GERMANY) } }

/** Bilder für ein Video: das ganze Foto ohne Filter und der fertige Ausschnitt. */
class ReelMaker(private val whole: Bitmap, private val done: Bitmap, crop: Frame) : Film() {
    val reel = Reel(whole.width, whole.height, crop, WIDTH, HEIGHT)
    override val seconds get() = reel.seconds

    // Weit weg flimmert ein großes Foto, dafür gibt es ein kleines
    private val small = (WIDTH.toFloat() / whole.width).let { if (it < 0.7f) Bitmap.createScaledBitmap(whole, WIDTH, (whole.height * it).roundToInt(), true) else whole }
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dark = Paint().apply { color = Ink.toArgb() }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = Yellow.toArgb(); strokeWidth = 9f }
    private val edge = Paint().apply { color = Paper.toArgb() }

    @Synchronized
    override fun draw(c: Canvas, t: Float) {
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
}

/** Das fertige Foto mit räumlicher Bewegung, siehe [Relief]. */
class ReliefFilm(done: Bitmap, layers: Layers) : Film() {
    override val seconds = 5f
    private val relief = Relief(layers)
    private val place = min(WIDTH / done.width.toFloat(), HEIGHT / done.height.toFloat()).let { k ->
        RectF((WIDTH - k * done.width) / 2, (HEIGHT - k * done.height) / 2, (WIDTH + k * done.width) / 2, (HEIGHT + k * done.height) / 2)
    }
    private val photo = if (done.width > 1.2f * place.width()) Bitmap.createScaledBitmap(done, (1.1f * place.width()).roundToInt(), (1.1f * place.height()).roundToInt(), true) else done
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

    @Synchronized
    override fun draw(c: Canvas, t: Float) {
        val knots = relief.at((t / seconds).coerceIn(0f, 1f))
        for (i in knots.indices step 2) {
            knots[i] = place.left + knots[i] * place.width()
            knots[i + 1] = place.top + knots[i + 1] * place.height()
        }
        c.drawColor(Ink.toArgb())
        c.save()
        c.clipRect(place)
        c.drawBitmapMesh(photo, Relief.COLS, Relief.ROWS, knots, 0, null, 0, smooth)
        c.restore()
    }
}

/** Mehrere [ReelMaker] nacheinander: Jedes Foto ist erst ganz zu sehen, dann fährt die Kamera hinein. Etwas schneller als einzeln, sonst wird es zu lang. */
class RevealFilm(private val parts: List<ReelMaker>) : Film() {
    private val ends = parts.runningFold(0f) { t, p -> t + p.seconds / PACE }
    override val seconds = ends.last()

    @Synchronized
    override fun draw(c: Canvas, t: Float) {
        val i = parts.indices.lastOrNull { t >= ends[it] } ?: 0
        parts[i].draw(c, (t - ends[i]) * PACE)
    }

    private companion object {
        const val PACE = 1.7f
    }
}

/** Mehrere fertige Fotos hintereinander, siehe [Show]. Alle sind schon hochkant 9:16 zugeschnitten. */
class ShowFilm(private val photos: List<Bitmap>, hold: Float, fade: Float = Show.FADE, private val words: ShowWords? = null, face: Typeface? = null) : Film() {
    private val show = Show(photos.size, hold, fade)
    /** Ein Vorgeschmack unter dem Titel: ein paar Bilder kurz hintereinander, aber nicht so schnell, dass es flackert. */
    private val taste = if (words == null) emptyList() else min(5, photos.size).let { n -> List(n) { (it * 2 + 1) * photos.size / (2 * n) } }
    private val start = taste.size * BLINK
    override val seconds get() = start + show.seconds
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; color = Color.WHITE }
    /** Damit die Schrift auch auf Schnee zu lesen ist. */
    private val shade = Paint().apply { shader = LinearGradient(0f, HEIGHT * 0.45f, 0f, HEIGHT * 0.8f, 0, Color.argb(150, 0, 0, 0), Shader.TileMode.CLAMP) }

    @Synchronized
    override fun draw(c: Canvas, t: Float) {
        c.drawColor(Ink.toArgb())
        if (words == null) return layers(c, t)
        if (t < start) {
            photo(c, taste[(t / BLINK).toInt().coerceIn(taste.indices)], 1f, 1f)
            c.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), shade)
            write(c, "MEIN", 1000f, 150f, 1f)
            write(c, words.title, BASE, 430f, 1f)
            return
        }
        layers(c, t - start)
        c.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), shade)
        val now = show.at(t - start).last()
        val text = words.each[now.index]
        val before = words.each.getOrNull(now.index - 1)
        // Der alte Monat geht erst, dann kommt der neue: Nie stehen zwei Wörter übereinander
        if (before == null || before == text) write(c, text, BASE, MONTH, 1f)
        else {
            write(c, before, BASE, MONTH, 1 - 2 * now.alpha)
            write(c, text, BASE, MONTH, 2 * now.alpha - 1)
        }
    }

    private fun layers(c: Canvas, t: Float) = show.at(t).forEach { photo(c, it.index, it.alpha, it.zoom) }

    private fun photo(c: Canvas, i: Int, alpha: Float, zoom: Float) {
        paint.alpha = (255 * alpha).roundToInt()
        val w = WIDTH * zoom / 2
        val h = HEIGHT * zoom / 2
        c.drawBitmap(photos[i], null, RectF(WIDTH / 2f - w, HEIGHT / 2f - h, WIDTH / 2f + w, HEIGHT / 2f + h), paint)
    }

    private fun write(c: Canvas, text: String, y: Float, size: Float, alpha: Float) {
        if (alpha <= 0f) return
        pen.textSize = size
        pen.alpha = (255 * alpha).roundToInt()
        c.drawText(text, 72f, y, pen)
    }

    companion object {
        private const val BLINK = 0.4f
        /** Darunter liegen bei Instagram Name und Knöpfe. */
        private const val BASE = 1440f
        private const val MONTH = 170f
        /** So breit müssen die Fotos sein, damit sie auch ganz herangefahren scharf sind. */
        val PHOTO_WIDTH = (WIDTH * (1 + Show.MOVE)).roundToInt()
    }
}
