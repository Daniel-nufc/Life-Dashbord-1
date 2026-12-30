package app.blickwinkel

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import app.blickwinkel.composer.Developer
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.DoubleExposure
import app.blickwinkel.composer.FaceLight
import app.blickwinkel.composer.Format
import kotlinx.coroutines.CancellationException
import app.blickwinkel.composer.Leveling
import androidx.core.content.FileProvider
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.LensBlur
import app.blickwinkel.composer.Splash
import app.blickwinkel.composer.Weather
import app.blickwinkel.composer.Zone
import app.blickwinkel.composer.ZoneRetoucher
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mood
import app.blickwinkel.composer.Palette
import app.blickwinkel.composer.RgbImage
import app.blickwinkel.composer.Retoucher
import app.blickwinkel.composer.Tilt
import app.blickwinkel.composer.Upright
import app.blickwinkel.composer.Tune
import app.blickwinkel.composer.sharpen
import app.blickwinkel.composer.Face
import app.blickwinkel.composer.FaceReader
import app.blickwinkel.composer.blinks
import app.blickwinkel.composer.faceSharpness
import app.blickwinkel.composer.sharpness
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class Border(val title: String) {
    NONE("Ohne"), WHITE("Weiß"), PAPER("Papier"), BLACK("Schwarz"), NEGATIVE("Negativ"), SHOT_ON("Kameradaten"), STORY("Story 9:16")
}

object PhotoStore {
    const val FOLDER = "Pictures/Blickwinkel"
    const val INSTA_WIDTH = 1080

    suspend fun load(context: Context, uri: Uri, maxSide: Int): Bitmap = load(ImageDecoder.createSource(context.contentResolver, uri), maxSide)

    suspend fun load(file: File, maxSide: Int): Bitmap = load(ImageDecoder.createSource(file), maxSide)

    private suspend fun load(source: ImageDecoder.Source, maxSide: Int): Bitmap = withContext(Dispatchers.IO) {
        ImageDecoder.decodeBitmap(source) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            // Handyfotos sind oft in Display P3; ohne Umrechnung werden sie nach dem Speichern blass
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val side = max(info.size.width, info.size.height)
            if (side > maxSide) {
                val s = maxSide.toFloat() / side
                d.setTargetSize((info.size.width * s).roundToInt(), (info.size.height * s).roundToInt())
            }
        }.also {
            // Die Leuchtkarte von Ultra-HDR-Fotos passt nach dem Putzen, Beschriften oder Zuschneiden nicht mehr zum Bild
            if (Build.VERSION.SDK_INT >= 34) it.gainmap = null
        }
    }

    /** Bildpunkte insgesamt, 0 = lässt sich nicht lesen. */
    suspend fun pixels(context: Context, uri: Uri): Long = withContext(Dispatchers.IO) {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) } }
        if (o.outWidth > 0 && o.outHeight > 0) o.outWidth.toLong() * o.outHeight else 0
    }

    /** Lange Seite des Originals in Pixeln. */
    suspend fun longSide(context: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) } }
        max(o.outWidth, o.outHeight)
    }

    private fun small(src: Bitmap, side: Int = 256): RgbImage {
        val s = min(1f, side.toFloat() / max(src.width, src.height))
        val w = max(8, (src.width * s).roundToInt())
        val h = max(8, (src.height * s).roundToInt())
        val b = Bitmap.createScaledBitmap(src, w, h, true)
        return RgbImage(w, h, IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) })
    }

    /** Bearbeitet ein Bild in Streifen auf allen Rechenkernen; [work] bekommt die Bildpunkte und die erste Zeile. */
    private suspend fun striped(src: Bitmap, work: (IntArray, Int) -> Unit): Bitmap = withContext(Dispatchers.Default) {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val rows = 128
        coroutineScope {
            (0 until src.height step rows).map { y ->
                async {
                    val h = min(rows, src.height - y)
                    val px = IntArray(src.width * h)
                    src.getPixels(px, 0, src.width, 0, y, src.width, h)
                    work(px, y)
                    out.setPixels(px, 0, src.width, 0, y, src.width, h)
                }
            }.awaitAll()
        }
        out
    }

    /** Rechnet einen Look für genau dieses Foto vor; [develop] wendet ihn dann schnell an. */
    suspend fun prepare(src: Bitmap, look: Look, palette: Palette? = null, mood: Mood? = null, side: Int = max(src.width, src.height), face: FaceLight? = null): Developer =
        withContext(Dispatchers.Default) { Developer(look, small(src), src.width, src.height, palette, mood, side, face) }

    suspend fun develop(src: Bitmap, dev: Developer, amount: Float = 1f): Bitmap = striped(src) { px, y -> dev.apply(px, y, amount) }

    /** Eigene Regler: Licht, Farbe und Effekte. */
    suspend fun retouch(src: Bitmap, tune: Tune, side: Int = max(src.width, src.height)): Bitmap {
        if (tune.neutral) return src
        val r = withContext(Dispatchers.Default) { Retoucher(tune, small(src), src.width, src.height, side) }
        return striped(src) { px, y -> r.apply(px, y) }
    }

    /** Eigene Regler für Motiv, Hintergrund und Himmel; [layers] passt schon genau zu [src]. */
    suspend fun zones(src: Bitmap, layers: Layers, zones: Map<Zone, Tune>, side: Int = max(src.width, src.height)): Bitmap {
        val r = withContext(Dispatchers.Default) { ZoneRetoucher(zones, small(src, 1280), layers, src.width, src.height, side) }
        return striped(src) { px, y -> r.apply(px, y) }
    }

    /** Alles vor und hinter dem Motiv unscharf, wie mit einer großen Kamera. */
    suspend fun lensBlur(src: Bitmap, layers: Layers, e: Edit): Bitmap {
        val focus = if (e.focusX != null && e.focusY != null) layers.at(e.focusX, e.focusY) else layers.focus
        val lens = withContext(Dispatchers.Default) { LensBlur(small(src, 1280), layers, focus, e.blur, src.width, src.height) }
        return striped(src) { px, y -> lens.apply(px, y) }
    }

    /** Nebel, Schnee oder Sonnenstrahlen; [layers] passt schon genau zu [src]. */
    suspend fun weather(src: Bitmap, layers: Layers, e: Edit): Bitmap {
        val air = e.air ?: return src
        val w = withContext(Dispatchers.Default) { Weather(air, small(src, 1280), layers, e.airAmount, src.width, src.height) }
        return striped(src) { px, y -> w.apply(px, y) }
    }

    /** Alles außer dem Motiv wird schwarz-weiß. */
    suspend fun splash(src: Bitmap, layers: Layers, amount: Float): Bitmap {
        val s = withContext(Dispatchers.Default) { Splash(small(src, 1280), layers, amount, src.width, src.height) }
        return striped(src) { px, y -> s.apply(px, y) }
    }

    /** Doppelbelichtung mit einem zweiten Foto. */
    suspend fun double(src: Bitmap, d: DoubleExposure, second: RgbImage, s: DoubleExposure.Style): Bitmap = striped(src) { px, y -> d.apply(px, y, src.width, src.height, second, s) }

    /** Dreht und schneidet die Tiefenkarte wie das Foto; [move] bekommt sie als Bild: rot = nah, grün = Motiv, blau = Himmel. Die Person braucht nur die Unschärfe, und die kommt vor dem Zuschnitt. */
    suspend fun place(l: Layers, move: suspend (Bitmap) -> Bitmap): Layers {
        fun byte(m: FloatArray?, i: Int) = ((m?.get(i) ?: 0f) * 255).roundToInt().coerceIn(0, 255)
        val px = IntArray(l.w * l.h) { i -> Color.rgb(byte(l.near, i), byte(l.subject, i), byte(l.sky, i)) }
        // Dreifach so fein, damit beim Drehen und starken Zuschneiden nichts treppig wird
        val b = move(Bitmap.createScaledBitmap(Bitmap.createBitmap(px, l.w, l.h, Bitmap.Config.ARGB_8888), 3 * l.w, 3 * l.h, true))
        val out = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        return Layers(b.width, b.height, FloatArray(out.size) { Color.red(out[it]) / 255f }, l.focus, l.clear, l.subject?.let { FloatArray(out.size) { Color.green(out[it]) / 255f } }, l.sky?.let { FloatArray(out.size) { Color.blue(out[it]) / 255f } })
    }

    /** Welcher Teil des gedrehten Fotos übrig bleibt; null = alles. Ohne Format bleibt das Seitenverhältnis, nur der Zoom zählt. */
    fun frameOf(width: Int, height: Int, e: Edit): Frame? =
        if (e.format == null && e.cropZoom <= 1.001f) null
        else e.format?.cut(width, height, e.cropX, e.cropY, e.cropZoom, e.tall) ?: (1 / e.cropZoom).let { Frame((1 - it) * (e.cropX + 1) / 2, (1 - it) * (e.cropY + 1) / 2, it, it) }

    /** Nur den Teil [f], höchstens [width] Punkte breit. */
    fun cutOut(src: Bitmap, f: Frame, width: Int = Int.MAX_VALUE): Bitmap {
        val w = (f.width * src.width).roundToInt().coerceIn(1, src.width)
        val h = (f.height * src.height).roundToInt().coerceIn(1, src.height)
        val b = Bitmap.createBitmap(src, (f.left * src.width).roundToInt().coerceIn(0, src.width - w), (f.top * src.height).roundToInt().coerceIn(0, src.height - h), w, h)
        return if (w <= width) b else Bitmap.createScaledBitmap(b, width, max(1, (h * width.toFloat() / w).roundToInt()), true)
    }

    /** Drehen, spiegeln und auf das gewählte Format schneiden. */
    suspend fun cut(src: Bitmap, e: Edit): Bitmap = withContext(Dispatchers.Default) {
        var b = src
        if (e.turns != 0 || e.flip) {
            val m = Matrix().apply {
                postRotate(90f * e.turns)
                if (e.flip) postScale(-1f, 1f)
            }
            b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
        }
        val f = frameOf(b.width, b.height, e) ?: return@withContext b
        val w = (f.width * b.width).roundToInt().coerceIn(1, b.width)
        val h = (f.height * b.height).roundToInt().coerceIn(1, b.height)
        Bitmap.createBitmap(b, (f.left * b.width).roundToInt().coerceIn(0, b.width - w), (f.top * b.height).roundToInt().coerceIn(0, b.height - h), w, h)
    }

    /**
     * Instagram zeigt Fotos höchstens 1080 Punkte breit und rechnet größere selbst klein, oft matschig.
     * Darum hier sauber verkleinern und leicht nachschärfen. Kleinere Fotos bleiben, wie sie sind.
     * [crisp] = false: nur verkleinern, etwa mit Rahmen, wenn das Foto darin schon geschärft ist. Zweimal gibt helle Säume.
     */
    suspend fun forInstagram(src: Bitmap, width: Int = INSTA_WIDTH, crisp: Boolean = true): Bitmap = withContext(Dispatchers.Default) {
        if (src.width <= width) return@withContext src
        val h = max(1, (src.height * width.toFloat() / src.width).roundToInt())
        var b = src
        // In Halbschritten, damit kein Bildpunkt übersprungen wird
        while (b.width >= 2 * width) b = Bitmap.createScaledBitmap(b, b.width / 2, max(1, b.height / 2), true)
        b = Bitmap.createScaledBitmap(b, width, h, true)
        if (!crisp) return@withContext b
        val sharp = sharpen(rgb(b), 0.6f)
        Bitmap.createBitmap(sharp.pixels, sharp.width, sharp.height, Bitmap.Config.ARGB_8888)
    }

    fun rgb(b: Bitmap) = RgbImage(b.width, b.height, IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) })

    /**
     * Schärfe und Augen aller Bilder einer Serie: erst die Schärfe, dann wie sehr geschlossene Augen stören.
     * [quick]: alles in einer Sekunde aufgenommen. Ist dann auf dem ersten niemand, wird nicht weiter gesucht, und ein verwischtes Gesicht stört.
     */
    suspend fun judge(count: Int, reader: FaceReader?, quick: Boolean, load: suspend (Int) -> RgbImage): Pair<List<Float>, List<Float>> {
        var people = reader != null
        val all = List(count) { i ->
            currentCoroutineContext().ensureActive()
            val img = runCatching { load(i) }.getOrNull() ?: return@List Triple(0f, null, emptyList<Face>())
            // Klappt das Erkennen nicht, zählt trotzdem noch die Schärfe
            val faces = if (people) runCatching { reader!!.read(img) }.getOrDefault(emptyList()) else emptyList()
            if (quick && i == 0 && faces.isEmpty()) people = false
            Triple(sharpness(img), faceSharpness(img, faces), faces)
        }
        val near = all.all { it.second != null }
        return all.map { if (near) it.second!! else it.first } to blinks(all.map { it.third }, if (quick) 0.4f else 0f)
    }

    /** Eine eben gemachte Aufnahme, aufrecht gedreht; halbe Größe reicht, um Verwackeln zu sehen. */
    fun half(file: File): RgbImage {
        val b = checkNotNull(BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 2 }))
        // Die Kamera speichert quer und schreibt nur dazu, wie herum es gehört
        val turn = androidx.exifinterface.media.ExifInterface(file.path).rotationDegrees
        val up = if (turn == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(turn.toFloat()) }, false)
        return rgb(up).also { b.recycle(); up.recycle() }
    }

    /** Legt eine fertige Aufnahme unverändert in die Galerie. */
    suspend fun publish(context: Context, file: File, name: String): Uri = insert(context, name) { out -> file.inputStream().use { it.copyTo(out) } }

    suspend fun applyLook(src: Bitmap, look: Look, amount: Float = 1f, palette: Palette? = null, mood: Mood? = null, face: FaceLight? = null): Bitmap =
        if (look == Look.ORIGINAL && palette == null) src else develop(src, prepare(src, look, palette, mood, face = face), amount)

    /** Stellt das Foto so gerade, wie es in der Bearbeitung steht. */
    suspend fun level(src: Bitmap, tilt: Tilt?, e: Edit): Bitmap = straighten(src, lying(src.width, src.height, tilt, e))

    /** Was an der Lage auszugleichen ist, für ein unbearbeitetes Foto dieser Größe. */
    fun lying(width: Int, height: Int, tilt: Tilt?, e: Edit): Tilt = (tilt ?: Tilt.unknown(width, height)).wanted(e.straight, e.upright, if (e.flip) -e.tilt else e.tilt)

    /** Horizont waagerecht, Häuser senkrecht. Schneidet nur so viel Rand weg wie nötig. */
    suspend fun straighten(src: Bitmap, tilt: Tilt?): Bitmap = withContext(Dispatchers.Default) { straightened(src, tilt) }

    /** Wie [level], ohne den Thread zu wechseln. */
    fun leveled(src: Bitmap, tilt: Tilt?, e: Edit): Bitmap = straightened(src, lying(src.width, src.height, tilt, e))

    private fun straightened(src: Bitmap, tilt: Tilt?): Bitmap {
        val l = tilt?.let(Leveling::of) ?: return src
        val w = (src.width * l.scale).roundToInt()
        val h = (src.height * l.scale).roundToInt()
        val from = FloatArray(8) { l.corners[it] * (if (it % 2 == 0) src.width else src.height) }
        val to = floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat())
        val m = Matrix()
        if (!m.setPolyToPoly(from, 0, to, 0, 4)) return src
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG)) }
    }

    internal fun tilts(context: Context) = context.getSharedPreferences("tilt", Context.MODE_PRIVATE)

    fun rememberTilt(context: Context, uri: Uri, tilt: Tilt) = tilts(context).edit().putString(uri.toString(), tilt.encode()).apply()

    fun forgetTilt(context: Context, uri: Uri) = tilts(context).edit().remove(uri.toString()).apply()

    fun tiltOf(context: Context, uri: Uri): Tilt? = Tilt.decode(tilts(context).getString(uri.toString(), null))

    /** Eine neue Aufnahme einrichten: Lage merken, und kippen Häuser oder Laternen, stehen sie gleich senkrecht. „Linien senkrecht“ nimmt es zurück. */
    suspend fun place(context: Context, uri: Uri, tilt: Tilt?, format: Format) {
        val lines = tilt?.let { t ->
            try {
                withContext(Dispatchers.Default) { Upright.lines(rgb(load(context, uri, 800)), t) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null
            }
        }
        (lines ?: tilt)?.let { rememberTilt(context, uri, it) }
        val edit = Edit(format = format, upright = lines?.free ?: 0f)
        if (edit != Edit()) Library.saveEdit(context, uri, edit)
    }

    /** Bei Fotos aus der Galerie fehlt die Handylage; hier werden Schieflage und Neigung aus dem Bild gelesen. null = gerade oder nicht sicher. */
    suspend fun guessTilt(b: Bitmap): Tilt? = withContext(Dispatchers.Default) { Upright.tilt(rgb(b)) }

    /** Beim Hereinholen: Schiefe Fotos stehen dann gleich gerade, „Gerade“ schaltet es ab. Eigene Aufnahmen kennen ihre Lage genauer. */
    suspend fun learnTilt(context: Context, uri: Uri) {
        if (tiltOf(context, uri) == null) runCatching { guessTilt(load(context, uri, 800)) }.getOrNull()?.let { rememberTilt(context, uri, it) }
    }

    /** [details]: Kameradaten für den Rahmen, z. B. „67mm  f/2.4  1/250s  ISO50“. */
    data class Info(val details: String, val date: Date)

    fun info(context: Context, uri: Uri): Info = runCatching {
        context.contentResolver.openInputStream(uri)!!.use { s ->
            val e = ExifInterface(s)
            val mm = e.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
            val f = e.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
            val t = e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
            val iso = e.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, 0)
            val taken = e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: e.getAttribute(ExifInterface.TAG_DATETIME)
            Info(
                listOfNotNull(
                    "${mm}mm".takeIf { mm > 0 },
                    String.format(Locale.US, "f/%.1f", f).takeIf { f > 0 },
                    (if (t >= 0.5) String.format(Locale.US, "%.1fs", t) else "1/${(1 / max(t, 1e-6)).roundToInt()}s").takeIf { t > 0 },
                    "ISO$iso".takeIf { iso > 0 },
                ).joinToString("   "),
                taken?.let { runCatching { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(it) }.getOrNull() } ?: Date(),
            )
        }
    }.getOrDefault(Info("", Date()))

    /** Leuchtendes Datum unten rechts, wie bei alten Kompaktkameras. */
    fun addStamp(photo: Bitmap, date: Date): Bitmap {
        val out = photo.copy(Bitmap.Config.ARGB_8888, true)
        val u = min(photo.width, photo.height) / 100f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 122, 46)
            textSize = 4.6f * u
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
            letterSpacing = 0.04f
            setShadowLayer(1.3f * u, 0f, 0f, Color.argb(200, 255, 70, 0))
        }
        Canvas(out).drawText(SimpleDateFormat("dd MM ''yy", Locale.GERMANY).format(date), photo.width - 6 * u, photo.height - 6 * u, p)
        return out
    }

    fun deviceName(model: String = Build.MODEL): String = when {
        model.startsWith("SM-S931") -> "Galaxy S25"
        model.startsWith("SM-S936") -> "Galaxy S25+"
        model.startsWith("SM-S938") -> "Galaxy S25 Ultra"
        model.startsWith("SM-X80") -> "Galaxy Tab S8+"
        else -> model
    }

    fun addBorder(photo: Bitmap, border: Border, device: String, details: String): Bitmap = when (border) {
        Border.NONE -> photo
        Border.WHITE -> mat(photo, 5f, 5f, 5f, Color.WHITE)
        Border.BLACK -> mat(photo, 5f, 5f, 5f, Color.rgb(10, 10, 11))
        Border.PAPER -> mat(photo, sideMargin(photo.width, photo.height, 6f, 26f), 6f, 20f, Color.rgb(245, 239, 226)).also { b ->
            // Feine Papierfasern und eine dünne Schattenkante um das Bild
            val u = min(photo.width, photo.height) / 100f
            val c = Canvas(b)
            val rnd = java.util.Random(3)
            val fibre = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.12f * u }
            val side = sideMargin(photo.width, photo.height, 6f, 26f) * u
            val keep = RectF(side, 6 * u, side + photo.width, 6 * u + photo.height)
            repeat(2600) {
                val x = rnd.nextFloat() * b.width
                val y = rnd.nextFloat() * b.height
                val a = rnd.nextFloat() * 6.28f
                if (keep.contains(x, y)) return@repeat
                fibre.color = if (rnd.nextBoolean()) Color.argb(26, 120, 95, 60) else Color.argb(60, 255, 255, 255)
                c.drawLine(x, y, x + cos(a) * 1.1f * u, y + sin(a) * 1.1f * u, fibre)
            }
            c.drawBitmap(photo, keep.left, keep.top, null)
            c.drawRect(keep, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.25f * u; color = Color.argb(70, 70, 50, 30) })
        }
        Border.NEGATIVE -> negative(photo)
        Border.SHOT_ON -> {
            val u = min(photo.width, photo.height) / 100f
            val side = sideMargin(photo.width, photo.height, 2.5f, 16f) * u
            val out = Bitmap.createBitmap((photo.width + 2 * side).roundToInt(), (photo.height + 16 * u).roundToInt(), Bitmap.Config.ARGB_8888)
            Canvas(out).apply {
                drawColor(Color.WHITE)
                drawBitmap(photo, side, 2.5f * u, null)
                caption(this, out.width / 2f, photo.height + 8.4f * u, u, device, details, Color.BLACK)
            }
            out
        }
        Border.STORY -> {
            val w = 1080
            val h = 1920
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(out).apply {
                backdrop(this, photo, w, h)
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

    /**
     * Seitenrand in Hundertsteln der kurzen Seite, mindestens [least]. Unten ist Platz für Papier oder Schrift ([upDown]: oben und unten zusammen).
     * Damit wäre das Bild schmaler als 3:4, und Instagram schnitte oben und unten etwas ab: Darum werden dann die Seiten breiter.
     * Fotos in 9:16 sind für Storys gedacht und bleiben schmal.
     */
    internal fun sideMargin(width: Int, height: Int, least: Float, upDown: Float): Float {
        if (width < 0.7f * height) return least
        val u = min(width, height) / 100f
        // Ein Hauch mehr als 3:4, damit das Runden nichts kostet
        return max(least, (0.751f * (height + upDown * u) - width) / (2 * u))
    }

    /** Hintergrund für die Story: das Foto selbst, ganz unscharf und so dunkel, dass es nicht ablenkt und die Schrift lesbar bleibt. */
    private fun backdrop(c: Canvas, photo: Bitmap, w: Int, h: Int) {
        val sw = 90
        val sh = 160
        val small = photo.within(480)
        val s = max(sw / small.width.toFloat(), sh / small.height.toFloat())
        val left = (sw - small.width * s) / 2
        val top = (sh - small.height * s) / 2
        val b = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        Canvas(b).drawBitmap(small, null, RectF(left, top, left + small.width * s, top + small.height * s), Paint(Paint.FILTER_BITMAP_FLAG))
        val px = IntArray(sw * sh).also { b.getPixels(it, 0, sw, 0, 0, sw, sh) }
        val rgb = List(3) { k ->
            var v = FloatArray(px.size) { (px[it] shr (16 - 8 * k) and 255).toFloat() }
            // Dreimal gemittelt ist so weich wie eine echte Unschärfe, ohne Kästen
            repeat(3) {
                for (across in listOf(true, false)) {
                    val from = v
                    v = FloatArray(from.size) { i ->
                        val x = i % sw
                        val y = i / sw
                        var sum = 0f
                        for (d in -9..9) sum += if (across) from[y * sw + (x + d).coerceIn(0, sw - 1)] else from[(y + d).coerceIn(0, sh - 1) * sw + x]
                        sum / 19
                    }
                }
            }
            v
        }
        val soft = Bitmap.createBitmap(IntArray(px.size) { i -> Color.rgb((0.3f * rgb[0][i]).roundToInt(), (0.3f * rgb[1][i]).roundToInt(), (0.3f * rgb[2][i]).roundToInt()) }, sw, sh, Bitmap.Config.ARGB_8888)
        val whole = RectF(0f, 0f, w.toFloat(), h.toFloat())
        c.drawBitmap(soft, null, whole, Paint(Paint.FILTER_BITMAP_FLAG))
        // Ein Hauch Korn, sonst sieht man in so dunklen Verläufen Streifen
        val rnd = java.util.Random(5)
        val grain = Bitmap.createBitmap(IntArray(128 * 128) { Color.argb(rnd.nextInt(5), 255, 255, 255) }, 128, 128, Bitmap.Config.ARGB_8888)
        c.drawRect(whole, Paint().apply { shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) })
    }

    /** Wo nach [addBorder] das Foto im Bild liegt; [width] × [height] ist seine Größe vorher. */
    fun inside(border: Border, width: Int, height: Int): Frame {
        val u = min(width, height) / 100f
        fun at(left: Float, top: Float, right: Float, bottom: Float): Frame {
            val w = width + (left + right) * u
            val h = height + (top + bottom) * u
            return Frame(left * u / w, top * u / h, width / w, height / h)
        }
        return when (border) {
            Border.NONE -> Frame.FULL
            Border.WHITE, Border.BLACK -> at(5f, 5f, 5f, 5f)
            Border.PAPER -> sideMargin(width, height, 6f, 26f).let { at(it, 6f, it, 20f) }
            Border.NEGATIVE -> if (width < height) at(17f, 3f, 17f, 3f) else at(3f, 17f, 3f, 17f)
            Border.SHOT_ON -> sideMargin(width, height, 2.5f, 16f).let { at(it, 2.5f, it, 13.5f) }
            Border.STORY -> {
                val s = min((1080 - 96f) / width, 1400f / height)
                Frame((1080 - width * s) / 2 / 1080, ((1920 - height * s) / 2 - 40) / 1920, width * s / 1080, height * s / 1920)
            }
        }
    }

    private fun mat(photo: Bitmap, side: Float, top: Float, bottom: Float, color: Int): Bitmap {
        val u = min(photo.width, photo.height) / 100f
        val out = Bitmap.createBitmap((photo.width + 2 * side * u).roundToInt(), (photo.height + (top + bottom) * u).roundToInt(), Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(color)
            drawBitmap(photo, side * u, top * u, null)
        }
        return out
    }

    /** Filmstreifen: Löcher an den langen Seiten, Beschriftung am Rand. */
    private fun negative(photo: Bitmap): Bitmap {
        if (photo.width < photo.height) {
            // Hochkant läuft der Film von oben nach unten: quer zeichnen und zurückdrehen
            fun turn(b: Bitmap, deg: Float) = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true)
            return turn(negative(turn(photo, -90f)), 90f)
        }
        val u = photo.height / 100f
        val edge = 17f * u
        val gap = 3f * u
        val out = Bitmap.createBitmap((photo.width + 2 * gap).roundToInt(), (photo.height + 2 * edge).roundToInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.rgb(24, 15, 11))
        c.drawBitmap(photo, gap, edge, null)
        val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(244, 240, 233) }
        val n = (out.width / (10.5f * u)).roundToInt()
        val step = out.width.toFloat() / n
        for (i in 0 until n) for (top in floatArrayOf(3.2f * u, out.height - 9.7f * u)) {
            val x = i * step + (step - 5f * u) / 2
            c.drawRoundRect(RectF(x, top, x + 5f * u, top + 6.5f * u), 1.3f * u, 1.3f * u, hole)
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(236, 142, 52); textSize = 3.1f * u; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
        c.drawText("BLICKWINKEL 400", 9 * u, 14.2f * u, text)
        c.drawText("12", out.width * 0.52f, 14.2f * u, text)
        c.drawText("12A", out.width * 0.82f, out.height - 11.6f * u, text)
        return out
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

    /** Zum Teilen reicht eine Datei im Zwischenspeicher: In der Galerie landet dadurch kein zweites Foto. */
    suspend fun share(context: Context, bitmap: Bitmap): Uri = withContext(Dispatchers.IO) {
        val file = shareFile(context, "jpg")
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
        shareUri(context, file)
    }

    /** Mehrere Seiten in fester Reihenfolge. */
    suspend fun shareAll(context: Context, pages: List<Bitmap>): List<Uri> = withContext(Dispatchers.IO) {
        val first = shareFile(context, "jpg")
        pages.mapIndexed { i, b ->
            val file = File(first.parentFile, "${first.nameWithoutExtension}_${i + 1}.jpg")
            file.outputStream().use { check(b.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            shareUri(context, file)
        }
    }

    suspend fun savePage(context: Context, b: Bitmap, name: String): Uri = insert(context, name) { check(b.compress(Bitmap.CompressFormat.JPEG, 95, it)) }

    /** Neue Datei zum Weiterreichen. Eine Stunde aufheben, denn die andere App liest vielleicht noch. */
    fun shareFile(context: Context, ending: String): File {
        val folder = File(context.cacheDir, "teilen").apply { mkdirs() }
        folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 3_600_000 }?.forEach { it.delete() }
        return File(folder, "Blickwinkel_${System.currentTimeMillis()}.$ending")
    }

    fun shareUri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, context.packageName + ".teilen", file)

    /** Beim Start: Aufnahmereihen und alte Dateien zum Teilen braucht niemand mehr. */
    suspend fun tidyCache(context: Context) = withContext(Dispatchers.IO) {
        File(context.cacheDir, "serie").deleteRecursively()
        // Auch was nach einem Absturz oder bei vollem Speicher halb fertig liegen blieb
        (File(context.cacheDir, "teilen").listFiles().orEmpty().toList() + context.cacheDir.listFiles().orEmpty().filter { it.isFile }).filter { it.lastModified() < System.currentTimeMillis() - 3_600_000 }.forEach { it.delete() }
    }

    /** Ein frisch gefilmtes Video nur für „Beste Momente“: Es kommt nicht in die Galerie und wird danach gelöscht. */
    fun momentFile(context: Context): File = File(File(context.cacheDir, "teilen").apply { mkdirs() }, "momente-${System.currentTimeMillis()}.mp4")

    /** Alles frisch Gefilmte, das noch da ist. */
    fun momentFiles(context: Context): List<File> = File(context.cacheDir, "teilen").listFiles { f -> f.name.startsWith("momente-") && f.length() > 0 }.orEmpty().sortedBy { it.name }

    /** Alles frisch Gefilmte löschen, außer [keep]. */
    fun dropMomentFiles(context: Context, keep: Uri? = null) {
        File(context.cacheDir, "teilen").listFiles { f -> f.name.startsWith("momente-") && f.name != keep?.lastPathSegment }?.forEach { it.delete() }
    }

    /** Die Datei dazu, falls es überhaupt ein frisch gefilmtes ist. */
    fun momentFileOf(context: Context, uri: Uri): File? =
        uri.lastPathSegment?.takeIf { uri.authority == context.packageName + ".teilen" && it.startsWith("momente-") }?.let { File(File(context.cacheDir, "teilen"), it) }

    fun dropMomentFile(context: Context, uri: Uri) {
        momentFileOf(context, uri)?.delete()
    }

    /** Wohin „Langzeit“ und „Bewegungsbild“ filmen; das Video wird gleich danach wieder gelöscht. */
    fun filmFile(context: Context): File = File(File(context.cacheDir, "teilen").apply { mkdirs() }, "langzeit.mp4")

    /** Wie eine eigene Aufnahme: steht unter „Fotos“ und lässt sich dort bearbeiten. */
    suspend fun saveShot(context: Context, bitmap: Bitmap, kind: String = "Langzeit"): Uri =
        insert(context, "Blickwinkel_${SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.GERMANY).format(Date())}_$kind") { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 97, it)) }

    /** Kopie eines geteilten Fotos, dem Namen nach eine eigene Aufnahme. Ein JPEG bleibt Byte für Byte gleich. */
    suspend fun adopt(context: Context, uri: Uri): Uri {
        val name = "Blickwinkel_${SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.GERMANY).format(Date())}"
        val jpeg = withContext(Dispatchers.IO) { context.contentResolver.getType(uri) == "image/jpeg" }
        if (!jpeg) return load(context, uri, 6000).let { b -> insert(context, name) { check(b.compress(Bitmap.CompressFormat.JPEG, 97, it)) } }
        return insert(context, name) { out -> checkNotNull(context.contentResolver.openInputStream(uri)).use { it.copyTo(out) } }
    }

    /** Eine abgebrochene Aufnahme mit genau diesem Namen aus der Galerie nehmen. */
    fun dropHalf(context: Context, name: String) {
        runCatching {
            val where = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            context.contentResolver.delete(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, where, arrayOf(name, "$FOLDER%"))
        }
    }

    suspend fun save(context: Context, bitmap: Bitmap): Uri =
        insert(context, "Blickwinkel_Edit_${System.currentTimeMillis()}") { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }

    private suspend fun insert(context: Context, name: String, write: (OutputStream) -> Unit): Uri = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            var sent = 0L
            resolver.openOutputStream(uri)!!.use { o ->
                write(object : FilterOutputStream(o) {
                    override fun write(b: Int) { out.write(b); sent++ }
                    override fun write(b: ByteArray, from: Int, count: Int) { out.write(b, from, count); sent += count }
                })
            }
            // Ist wirklich alles angekommen? Danach wird die Quelle vielleicht gelöscht
            val there = runCatching { resolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: -1
            check(there < 0 || there == sent) { "Nur $there von $sent Bytes gespeichert" }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }
}
