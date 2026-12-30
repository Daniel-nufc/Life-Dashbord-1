package app.blickwinkel.composer

import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Freigestellt: 1 = gehört ganz dazu, 0 = gar nicht. */
class Matte(val w: Int, val h: Int, val on: FloatArray)

/** Wie nah ist was? [near]: 0 = am weitesten weg, 1 = am nächsten. [focus]: von wo bis wo das Hauptmotiv reicht. */
class Layers(
    val w: Int, val h: Int, val near: FloatArray, val focus: ClosedFloatingPointRange<Float>,
    /** Steht das Motiv so deutlich vor oder hinter dem Rest, dass Unschärfe von selbst gut aussieht? */
    val clear: Boolean = false,
    /** Was ins Auge fällt, im selben Raster (0..1); null bei Fotos, die vor 2.3 gerechnet wurden. */
    val subject: FloatArray? = null,
    /** Wo Himmel ist (0..1), im selben Raster; null bei Fotos, die vor 3.8 gerechnet wurden. */
    val sky: FloatArray? = null,
    /** Bei Porträts die freigestellte Person, viel feiner als das Raster: An Haaren zählt jeder Punkt. Sonst null. */
    val person: Matte? = null,
    /** Wurde nach einer Person gesucht? Nein bei Karten, die vor 5.6 gerechnet wurden. */
    val looked: Boolean = true,
) {
    /** Was scharf ist, wenn man hier antippt (0..1): bei einer Person die ganze, sonst die Nähe an dieser Stelle, der mittlere Wert aus der nächsten Umgebung. */
    fun at(x: Float, y: Float): ClosedFloatingPointRange<Float> {
        if (person != null && person.on[(y * person.h).toInt().coerceIn(0, person.h - 1) * person.w + (x * person.w).toInt().coerceIn(0, person.w - 1)] > 0.5f) return focus
        val cx = (x * w).toInt().coerceIn(0, w - 1)
        val cy = (y * h).toInt().coerceIn(0, h - 1)
        val v = ArrayList<Float>(25)
        for (yy in max(0, cy - 2)..min(h - 1, cy + 2)) for (xx in max(0, cx - 2)..min(w - 1, cx + 2)) v += near[yy * w + xx]
        return v.sorted()[v.size / 2].let { it - 0.05f..it + 0.05f }
    }

    /** Wie viel des Bildes liegt deutlich hinter oder vor der Schärfe? Unter etwa 0,2 lohnt sich Unschärfe nicht. */
    fun spread() = near.count { it < focus.start - 0.18f || it > focus.endInclusive + 0.18f } / near.size.toFloat()
}

/**
 * Unschärfe wie von einer großen Linse: Was im Bereich [focus] liegt, bleibt scharf, davor und dahinter verschwimmt es immer mehr.
 *
 * Hintergrund und Vordergrund werden getrennt gerechnet. So läuft das scharfe Motiv nicht als Schein in den Hintergrund,
 * und unscharfe Blätter davor legen sich weich darüber. Gerechnet wird mit echtem Licht: Lampen werden zu Scheiben.
 * [small] ist eine Fassung mit höchstens etwa 1300 Punkten; [apply] läuft dann zeilenweise über das große Foto.
 */
class LensBlur(small: RgbImage, layers: Layers, focus: ClosedFloatingPointRange<Float>, strength: Float, private val width: Int, private val height: Int) {
    private val sw = small.width
    private val sh = small.height

    /** Unschärfe je Punkt: über 0 dahinter, unter 0 davor, ±1 = volle Stärke. */
    private val blur: FloatArray
    private val behind: List<Plane>
    private val front: List<Plane>
    private val fill: Plane

    init {
        val fine = if (layers.person == null) refine(small, layers) else Portraiture.fine(small, layers, layers.person)
        fun blurAt(n: Float): Float = min(1f, max(0f, focus.start - SHARP - n) * SLOPE) - min(1f, max(0f, n - focus.endInclusive - SHARP) * SLOPE)
        // Um Nahes herum ein schmaler Saum: Seine Farbe gehört nicht in den Hintergrund,
        // und feine Spitzen unscharfer Blätter dürfen nicht scharf stehen bleiben
        val near = widen(fine, sw, sh, max(1, max(sw, sh) / 200))
        val wide = widen(fine, sw, sh, max(2, max(sw, sh) / 90))
        val hem = FloatArray(fine.size) { blurAt(near[it]) }
        val hard = FloatArray(fine.size) { i -> min(0f, min(blurAt(fine[i]), blurAt(wide[i]))).let { if (it < 0) it else blurAt(fine[i]) } }
        // Eine Kante läuft über zwei, drei Punkte, wie bei einer echten Linse, sonst wirkt sie ausgeschnitten
        blur = box(hard, sw, sh, 1)
        val radius = MAX_RADIUS * strength.coerceIn(0.02f, 1f)
        val light = FloatArray(near.size) { luma(small.pixels[it]) }
        val calm = box(light, sw, sh, max(2, (radius * max(sw, sh)).roundToInt()))
        // Nur einzelne Lichter leuchten auf, ein heller Himmel bleibt, wie er ist
        val spark = FloatArray(near.size) { 1 + 2.5f * smooth((light[it] - 0.75f) / 0.2f) * smooth((light[it] - calm[it] - 0.2f) / 0.25f) }

        fun plane(level: Int, weight: (Int) -> Float): Plane {
            val r = radius / (1 shl level)
            val side = (RADIUS_CELLS / r).coerceIn(48f, max(48f, max(sw, sh).toFloat()))
            val k = side / max(sw, sh)
            return Plane.of(small, spark, max(8, (sw * k).roundToInt()), max(8, (sh * k).roundToInt()), r * side, weight)
        }
        behind = List(LEVELS) { l -> plane(l) { smooth(hem[it] * (1 shl l) / 0.6f) } }
        front = List(LEVELS) { l -> plane(l) { smooth(-blur[it] * (1 shl l) / 0.6f) } }
        // Was hinter dem unscharfen Vordergrund liegen könnte
        fill = plane(0) { 1 - smooth(-blur[it] / 0.12f) }
    }

    /** Bearbeitet die Zeilen ab [firstRow] direkt im Feld (0xAARRGGBB). */
    fun apply(px: IntArray, firstRow: Int) {
        val rows = px.size / width
        val c = FloatArray(3)
        val t = FloatArray(4)
        val u = FloatArray(4)
        for (row in 0 until rows) {
            val v = (firstRow + row + 0.5f) / height
            for (x in 0 until width) {
                val h = (x + 0.5f) / width
                val b = sample(blur, h, v)
                front[0].at(h, v, u)
                val before = u[3]
                if (b in -0.004f..0.004f && before < 0.01f) continue
                val i = row * width + x
                val p = px[i]
                for (k in 0..2) c[k] = LINEAR[p shr (16 - 8 * k) and 255]
                if (b > 0) blend(behind, b, h, v, t, c)
                if (before >= 0.01f) {
                    // Wie unscharf ist das, was hier davorliegt?
                    val depth = frontBlur(h, v, b)
                    if (b < 0) {
                        fill.at(h, v, t)
                        val s = smooth(-b / 0.15f) * smooth(t[3] / 0.05f) * smooth((1 - before) / 0.3f)
                        if (t[3] > 0.001f) for (k in 0..2) c[k] += (t[k] / t[3] - c[k]) * s
                    }
                    val pos = level(depth)
                    val l = pos.toInt().coerceIn(0, LEVELS - 2)
                    val f = (pos - l).coerceIn(0f, 1f)
                    front[l].at(h, v, t)
                    front[l + 1].at(h, v, u)
                    val a = t[3] + (u[3] - t[3]) * f
                    if (a > 0.001f) {
                        val s = min(1f, a * 1.05f) * smooth(depth * (1 shl LEVELS - 1))
                        for (k in 0..2) c[k] += ((t[k] + (u[k] - t[k]) * f) / a - c[k]) * s
                    }
                }
                px[i] = (p and 0xFF000000.toInt()) or (encode(c[0]) shl 16) or (encode(c[1]) shl 8) or encode(c[2])
            }
        }
    }

    private fun frontBlur(h: Float, v: Float, own: Float): Float {
        // Neben einem unscharfen Blatt zählt dessen Unschärfe, nicht die eigene
        val a = front[0]
        return max(-own, a.extraAt(h, v))
    }

    /** Stufe 0 = volle Unschärfe, 1 = halbe, 2 = viertel. */
    private fun level(b: Float): Float = if (b >= 0.5f) 2 - 2 * b else if (b >= 0.25f) 3 - 4 * b else 2f

    private fun blend(planes: List<Plane>, b: Float, h: Float, v: Float, t: FloatArray, c: FloatArray) {
        val pos = level(b)
        val l = pos.toInt().coerceIn(0, LEVELS - 2)
        val f = (pos - l).coerceIn(0f, 1f)
        val s = min(1f, b * (1 shl LEVELS - 1))
        var r = 0f
        var g = 0f
        var bl = 0f
        var sum = 0f
        for (n in 0..1) {
            planes[l + n].at(h, v, t)
            if (t[3] < 0.001f) continue
            val w = if (n == 0) 1 - f else f
            r += t[0] / t[3] * w
            g += t[1] / t[3] * w
            bl += t[2] / t[3] * w
            sum += w
        }
        if (sum <= 0) return
        c[0] += (r / sum - c[0]) * s
        c[1] += (g / sum - c[1]) * s
        c[2] += (bl / sum - c[2]) * s
    }

    private fun sample(m: FloatArray, h: Float, v: Float): Float = bilinear(m, sw, sh, h, v, 1, 0)

    /** Verwischte Fassung: Farbe mal Gewicht, dazu das Gewicht selbst. */
    private class Plane(val w: Int, val h: Int, val v: FloatArray, private val extra: FloatArray) {
        fun at(x: Float, y: Float, out: FloatArray) {
            for (k in 0..3) out[k] = bilinear(v, w, h, x, y, 4, k)
        }

        fun extraAt(x: Float, y: Float): Float = bilinear(extra, w, h, x, y, 1, 0) / max(0.02f, bilinear(v, w, h, x, y, 4, 3))

        companion object {
            fun of(img: RgbImage, spark: FloatArray, w: Int, h: Int, radius: Float, weight: (Int) -> Float): Plane {
                val sum = FloatArray(w * h * 4)
                val extra = FloatArray(w * h)
                // Erst sauber verkleinern …
                IntStream.range(0, h).parallel().forEach { y ->
                    val y0 = y * img.height / h
                    val y1 = max(y0 + 1, (y + 1) * img.height / h)
                    for (x in 0 until w) {
                        val x0 = x * img.width / w
                        val x1 = max(x0 + 1, (x + 1) * img.width / w)
                        val o = (y * w + x) * 4
                        for (yy in y0 until y1) for (xx in x0 until x1) {
                            val i = yy * img.width + xx
                            val g = weight(i)
                            val p = img.pixels[i]
                            val s = g * spark[i]
                            sum[o] += LINEAR[p shr 16 and 255] * s
                            sum[o + 1] += LINEAR[p shr 8 and 255] * s
                            sum[o + 2] += LINEAR[p and 255] * s
                            sum[o + 3] += g
                        }
                        val n = (y1 - y0) * (x1 - x0)
                        for (k in 0..3) sum[o + k] /= n
                        extra[y * w + x] = sum[o + 3] * sum[o + 3]
                    }
                }
                // … dann mit einer runden Blende verwischen
                return Plane(w, h, disc(sum, w, h, 4, radius), disc(extra, w, h, 1, radius))
            }
        }
    }

    companion object {
        /** So weit darf etwas vor oder hinter der Schärfe liegen und bleibt noch scharf: Ein Kopf ist keine Scheibe. */
        private const val SHARP = 0.05f
        private const val SLOPE = 2.6f

        /** Größte Unschärfe als Anteil der langen Bildseite. */
        private const val MAX_RADIUS = 0.024f
        private const val RADIUS_CELLS = 8f
        private const val LEVELS = 3

        private val LINEAR = FloatArray(256) { (it / 255f).pow(2.2f) }
        private val CODED = IntArray(4097) { ((it / 4096f).pow(1 / 2.2f) * 255 + 0.5f).toInt() }
        private fun encode(v: Float) = CODED[(v.coerceIn(0f, 1f) * 4096).toInt()]

        internal fun bilinear(m: FloatArray, w: Int, h: Int, x: Float, y: Float, step: Int, k: Int): Float {
            val mx = (x * w - 0.5f).coerceIn(0f, w - 1.001f)
            val my = (y * h - 0.5f).coerceIn(0f, h - 1.001f)
            val x0 = mx.toInt()
            val y0 = my.toInt()
            val fx = mx - x0
            val fy = my - y0
            val i = (y0 * w + x0) * step + k
            val j = i + w * step
            return (m[i] * (1 - fx) + m[i + step] * fx) * (1 - fy) + (m[j] * (1 - fx) + m[j + step] * fx) * fy
        }

        /** Mittelwert über eine Kreisscheibe, zeilenweise mit laufenden Summen. */
        internal fun disc(src: FloatArray, w: Int, h: Int, channels: Int, radius: Float): FloatArray {
            val r = radius.roundToInt()
            if (r < 1) return src
            val span = IntArray(2 * r + 1) { val d = it - r; sqrt(max(0f, (radius + 0.3f).pow(2) - d * d)).toInt() }
            val sums = FloatArray((w + 1) * h * channels)
            IntStream.range(0, h).parallel().forEach { y ->
                for (k in 0 until channels) {
                    var s = 0f
                    for (x in 0 until w) {
                        s += src[(y * w + x) * channels + k]
                        sums[(y * (w + 1) + x + 1) * channels + k] = s
                    }
                }
            }
            val out = FloatArray(src.size)
            IntStream.range(0, h).parallel().forEach { y ->
                for (x in 0 until w) {
                    var n = 0
                    val o = (y * w + x) * channels
                    for (d in -r..r) {
                        val yy = y + d
                        if (yy !in 0 until h) continue
                        val a = max(0, x - span[d + r])
                        val b = min(w, x + span[d + r] + 1)
                        n += b - a
                        val row = yy * (w + 1)
                        for (k in 0 until channels) out[o + k] += sums[(row + b) * channels + k] - sums[(row + a) * channels + k]
                    }
                    for (k in 0 until channels) out[o + k] /= n
                }
            }
            return out
        }

        /** Mittelwert über ein Quadrat, in fester Zeit je Punkt. */
        internal fun box(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
            val tmp = FloatArray(src.size)
            IntStream.range(0, h).parallel().forEach { y ->
                val o = y * w
                var s = 0f
                for (x in 0 until min(r, w)) s += src[o + x]
                for (x in 0 until w) {
                    if (x + r < w) s += src[o + x + r]
                    if (x - r - 1 >= 0) s -= src[o + x - r - 1]
                    tmp[o + x] = s / (min(w - 1, x + r) - max(0, x - r) + 1)
                }
            }
            val out = FloatArray(src.size)
            IntStream.range(0, w).parallel().forEach { x ->
                var s = 0f
                for (y in 0 until min(r, h)) s += tmp[y * w + x]
                for (y in 0 until h) {
                    if (y + r < h) s += tmp[(y + r) * w + x]
                    if (y - r - 1 >= 0) s -= tmp[(y - r - 1) * w + x]
                    out[y * w + x] = s / (min(h - 1, y + r) - max(0, y - r) + 1)
                }
            }
            return out
        }

        /** Größter Wert in der Nachbarschaft. */
        internal fun widen(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
            val tmp = FloatArray(src.size)
            IntStream.range(0, h).parallel().forEach { y -> for (x in 0 until w) { var m = 0f; for (k in max(0, x - r)..min(w - 1, x + r)) m = max(m, src[y * w + k]); tmp[y * w + x] = m } }
            val out = FloatArray(src.size)
            IntStream.range(0, h).parallel().forEach { y -> for (x in 0 until w) { var m = 0f; for (k in max(0, y - r)..min(h - 1, y + r)) m = max(m, tmp[k * w + x]); out[y * w + x] = m } }
            return out
        }

        /** Die grobe Tiefenkarte an die Kanten im Foto anlegen (geführter Filter). */
        internal fun refine(img: RgbImage, layers: Layers): FloatArray {
            val w = img.width
            val h = img.height
            val guide = FloatArray(w * h) { luma(img.pixels[it]) }
            val near = FloatArray(w * h) { bilinear(layers.near, layers.w, layers.h, (it % w + 0.5f) / w, (it / w + 0.5f) / h, 1, 0) }
            val r = max(2, max(w, h) / 110)
            val mg = box(guide, w, h, r)
            val mn = box(near, w, h, r)
            val cov = box(FloatArray(w * h) { guide[it] * near[it] }, w, h, r)
            val sq = box(FloatArray(w * h) { guide[it] * guide[it] }, w, h, r)
            val a = FloatArray(w * h) { (cov[it] - mg[it] * mn[it]) / (sq[it] - mg[it] * mg[it] + 4e-4f) }
            val b = box(FloatArray(w * h) { mn[it] - a[it] * mg[it] }, w, h, r)
            val aa = box(a, w, h, r)
            val soft = FloatArray(w * h) { (aa[it] * guide[it] + b[it]).coerceIn(0f, 1f) }
            // Verwaschene Übergänge zwischen nah und fern wieder zu klaren Kanten machen; sanft ansteigender Boden bleibt
            val hi = widen(soft, w, h, r)
            val lo = widen(FloatArray(w * h) { 1 - soft[it] }, w, h, r)
            return FloatArray(w * h) {
                val from = 1 - lo[it]
                val span = hi[it] - from
                val k = smooth((span - 0.08f) / 0.1f)
                if (k == 0f) soft[it] else soft[it] + k * (from + span * smooth(((soft[it] - from) / span - 0.5f) * 2.5f + 0.5f) - soft[it])
            }
        }
    }
}
