package app.blickwinkel.composer

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Doppelbelichtung wie früher auf Film: Ein zweites Foto scheint nur in der Silhouette des Motivs durch.
 * Licht addiert sich dabei, darum sieht man es in den dunklen Stellen (Haare, Jacke) am stärksten, und helle Haut bleibt hell.
 * [small]: das fertige Foto, höchstens etwa 1300 Punkte.
 */
class DoubleExposure(private val small: RgbImage, layers: Layers) {
    /** Was hinter der Silhouette liegt; null = das Foto selbst. */
    enum class Ground(val title: String, internal val color: Int?) { WHITE("Weiß", 0xF6F4EF), BLACK("Schwarz", 0x0E0E11), PHOTO("Foto", null) }

    /** [x], [y]: wohin das zweite Foto geschoben ist, -1..1. [zoom] ab 1. [amount]: wie stark es durchscheint, 0..1. */
    data class Style(val ground: Ground = Ground.WHITE, val amount: Float = 0.85f, val x: Float = 0f, val y: Float = 0f, val zoom: Float = 1f)

    private val w = small.width
    private val h = small.height
    private val mask = Splash.mask(small, layers)

    /** Der Bereich der Silhouette; das zweite Foto füllt genau ihn. */
    val box: Frame

    /** Gibt es eine Silhouette, die man füllen kann? */
    val useful: Boolean
    private val lo: Float
    private val hi: Float

    init {
        val columns = FloatArray(w)
        val rows = FloatArray(h)
        val lights = IntArray(256)
        var n = 0
        for (i in mask.indices) if (mask[i] > 0.5f) {
            columns[i % w]++
            rows[i / w]++
            lights[(luma(small.pixels[i]) * 255).toInt().coerceIn(0, 255)]++
            n++
        }
        useful = n in (0.03f * mask.size).toInt()..(0.8f * mask.size).toInt()
        // Einzelne Punkte weit weg vom Motiv sollen den Bereich nicht aufblasen
        fun reach(a: FloatArray): ClosedFloatingPointRange<Float> {
            val least = 0.02f * a.max()
            val from = a.indexOfFirst { it > least }.coerceAtLeast(0)
            val to = a.indexOfLast { it > least }.coerceAtLeast(from)
            return from / a.size.toFloat()..(to + 1) / a.size.toFloat()
        }
        box = if (n == 0) Frame.FULL else reach(columns).let { x -> reach(rows).let { y -> Frame(x.start, y.start, x.endInclusive - x.start, y.endInclusive - y.start) } }
        fun level(share: Float): Float {
            var left = share * n
            for (v in lights.indices) { left -= lights[v]; if (left <= 0) return v / 255f }
            return 1f
        }
        lo = if (n == 0) 0f else level(0.04f)
        hi = if (n == 0) 1f else max(level(0.97f), lo + 0.15f)
    }

    /** Welcher Teil des zweiten Fotos ([bw] × [bh]) zu sehen ist, wenn das Bild [width] × [height] groß ist. */
    internal fun part(bw: Int, bh: Int, width: Int, height: Int, s: Style): Frame {
        val aspect = box.width * width / (box.height * height)
        val own = bw / bh.toFloat()
        val pw = (if (own > aspect) aspect / own else 1f) / s.zoom
        val ph = (if (own > aspect) 1f else own / aspect) / s.zoom
        return Frame((1 - pw) * (1 - s.x) / 2, (1 - ph) * (1 - s.y) / 2, pw, ph)
    }

    /** Rechnet einen Streifen des großen Fotos ab Zeile [firstRow]; mehrere dürfen gleichzeitig laufen. */
    fun apply(px: IntArray, firstRow: Int, width: Int, height: Int, second: RgbImage, s: Style) {
        val view = part(second.width, second.height, width, height, s)
        for (i in px.indices) {
            val u = (i % width + 0.5f) / width
            val v = (firstRow + i / width + 0.5f) / height
            val m = LensBlur.bilinear(mask, w, h, u, v, 1, 0)
            val p = px[i]
            if (m <= 0.003f && s.ground.color == null) continue
            // Das Motiv: fast grau und mit vollem Umfang von Dunkel bis Hell, sonst liegt das zweite Foto wie Nebel darauf
            val old = luma(p)
            val t = ((old - lo) / (hi - lo)).coerceIn(0f, 1f)
            val tone = (LIGHT - DIM * s.amount) * t.pow(1.3f)
            val qx = ((view.left + (u - box.left) / box.width * view.width) * second.width - 0.5f).coerceIn(0f, second.width - 1.001f)
            val qy = ((view.top + (v - box.top) / box.height * view.height) * second.height - 0.5f).coerceIn(0f, second.height - 1.001f)
            var out = p and 0xFF000000.toInt()
            for (k in 0..2) {
                val shift = 16 - 8 * k
                val a = (tone + COLOR * ((p shr shift and 255) / 255f - old)).coerceIn(0f, 1f)
                val b = s.amount * sample(second, qx, qy, shift)
                val inside = 1 - (1 - a) * (1 - b)
                val outside = (s.ground.color ?: p) shr shift and 255
                out = out or ((inside * m * 255 + outside * (1 - m) + 0.5f).toInt().coerceIn(0, 255) shl shift)
            }
            px[i] = out
        }
    }

    private fun sample(img: RgbImage, x: Float, y: Float, shift: Int): Float {
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = min(x0 + 1, img.width - 1)
        val y1 = min(y0 + 1, img.height - 1)
        val fx = x - x0
        val fy = y - y0
        fun at(xx: Int, yy: Int) = (img.pixels[yy * img.width + xx] shr shift and 255) / 255f
        return (at(x0, y0) * (1 - fx) + at(x1, y0) * fx) * (1 - fy) + (at(x0, y1) * (1 - fx) + at(x1, y1) * fx) * fy
    }

    private companion object {
        /** So hell wird das Hellste am Motiv; je stärker das zweite Foto, desto weniger, sonst wird ein weißer Pulli nur weiß. */
        const val LIGHT = 0.97f
        const val DIM = 0.2f
        const val COLOR = 0.45f
        fun luma(p: Int) = (0.3f * (p shr 16 and 255) + 0.59f * (p shr 8 and 255) + 0.11f * (p and 255)) / 255
    }
}
