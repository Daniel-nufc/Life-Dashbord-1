package app.blickwinkel.composer

import java.util.stream.IntStream
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Ausschnitt in Anteilen des Bildes (0..1). Breite und Höhe gleich groß = gleiches Seitenverhältnis wie das Bild. */
data class Frame(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right get() = left + width
    val bottom get() = top + height
    val centerX get() = left + width / 2
    val centerY get() = top + height / 2
    val area get() = width * height

    /** Zoom gegenüber dem ganzen Bild. */
    val zoom get() = 1f / width

    fun overlap(o: Frame): Float {
        val w = minOf(right, o.right) - maxOf(left, o.left)
        val h = minOf(bottom, o.bottom) - maxOf(top, o.top)
        if (w <= 0 || h <= 0) return 0f
        val inter = w * h
        return inter / (area + o.area - inter)
    }

    /** Derselbe Ausschnitt [k]-mal so groß, im selben Seitenverhältnis. Am Bildrand rutscht er nach innen, größer als das Bild wird er nicht. */
    fun scaled(k: Float): Frame {
        val s = minOf(k, 1f / width, 1f / height)
        val w = width * s
        val h = height * s
        return Frame((centerX - w / 2).coerceIn(0f, maxOf(0f, 1f - w)), (centerY - h / 2).coerceIn(0f, maxOf(0f, 1f - h)), w, h)
    }

    /** Wie viel vom kleineren der beiden Ausschnitte im anderen steckt (0..1): 1 = dieselbe Stelle, nur anderer Abstand. */
    fun nested(o: Frame): Float {
        val w = minOf(right, o.right) - maxOf(left, o.left)
        val h = minOf(bottom, o.bottom) - maxOf(top, o.top)
        return if (w <= 0 || h <= 0) 0f else w * h / minOf(area, o.area)
    }

    /** Der Teil [f] dieses Ausschnitts, vom ganzen Bild aus gesehen. */
    fun part(f: Frame) = Frame(left + f.left * width, top + f.top * height, f.width * width, f.height * height)

    companion object {
        val FULL = Frame(0f, 0f, 1f, 1f)

        fun centered(cx: Float, cy: Float, size: Float): Frame =
            Frame((cx - size / 2).coerceIn(0f, 1f - size), (cy - size / 2).coerceIn(0f, 1f - size), size, size)
    }
}

/** Fotoformat, hochkant gedacht. Die Kamera nimmt immer 3:4 auf, der Rest ist ein Ausschnitt daraus. */
enum class Format(val title: String, val ratio: Float) {
    CLASSIC("3:4", 3f / 4), POST("4:5", 4f / 5), SQUARE("1:1", 1f), STORY("9:16", 9f / 16);

    /** Anteil von Breite und Höhe eines 3:4-Bilds, der übrig bleibt. */
    val keepWidth get() = minOf(1f, ratio / CLASSIC.ratio)
    val keepHeight get() = minOf(1f, CLASSIC.ratio / ratio)

    /**
     * Ausschnitt in diesem Format aus einem [w] x [h] großen Foto; quer aufgenommen dreht sich das Format mit.
     * [x], [y]: Lage von -1 (links, oben) bis 1 (rechts, unten). [tall]: auch aus einem Querfoto hochkant schneiden.
     */
    fun cut(w: Int, h: Int, x: Float, y: Float, zoom: Float, tall: Boolean = false): Frame {
        val r = (if (w > h && !tall) 1 / ratio else ratio) * h / w
        val fw = minOf(1f, r) / zoom
        val fh = minOf(1f, 1 / r) / zoom
        return Frame((1 - fw) * (x + 1) / 2, (1 - fh) * (y + 1) / 2, fw, fh)
    }

    /** Der Teil eines Kameraausschnitts, der am Ende auf dem Foto ist. */
    fun crop(f: Frame): Frame {
        val w = f.width * keepWidth
        val h = f.height * keepHeight
        return Frame(f.centerX - w / 2, f.centerY - h / 2, w, h)
    }
}

/** Einfaches Farbbild (0xAARRGGBB), unabhängig von Android. */
class RgbImage(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(pixels.size == width * height)
    }

    /**
     * Dämmerung und Lampenlicht: Die Netze kennen fast nur helle Bilder und erkennen im Dunkeln viel weniger. Darum bekommen sie ein aufgehelltes Bild,
     * nur zum Hinsehen, das Foto selbst bleibt, wie es ist. Leuchtet schon etwas, wird nur so weit aufgehellt, dass es nicht ausreißt.
     */
    internal fun lit(): RgbImage {
        val step = max(1, pixels.size / 20_000)
        val counts = IntArray(256)
        for (i in pixels.indices step step) {
            val p = pixels[i]
            counts[(54 * (p shr 16 and 255) + 183 * (p shr 8 and 255) + 19 * (p and 255)) shr 8]++
        }
        val n = counts.sum()
        fun mean(gain: Float) = counts.indices.sumOf { (counts[it] * brighter(it, gain)).toDouble() }.toFloat() / n / 255f
        if (mean(1f) >= DUSK) return this
        var seen = 0
        val bright = counts.indices.first { seen += counts[it]; seen >= 0.97f * n }
        val limit = 0.85f / max(1e-4f, linear(bright / 255f))
        var low = 1f
        var high = 64f
        repeat(14) { val g = sqrt(low * high); if (mean(g) < DAYLIGHT) low = g else high = g }
        val gain = min(low, limit)
        if (gain < 1.3f) return this
        val table = IntArray(256) { brighter(it, gain) }
        return RgbImage(width, height, IntArray(pixels.size) { i ->
            val p = pixels[i]
            (255 shl 24) or (table[p shr 16 and 255] shl 16) or (table[p shr 8 and 255] shl 8) or table[p and 255]
        })
    }

    private fun linear(v: Float) = if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)

    private fun brighter(v: Int, gain: Float): Int {
        val x = min(1f, linear(v / 255f) * gain)
        return ((if (x <= 0.0031308f) 12.92f * x else 1.055f * x.pow(1 / 2.4f) - 0.055f) * 255).roundToInt()
    }

    private companion object {
        /** Darunter (mittlere Helligkeit, 0..1) gilt ein Bild als zu dunkel zum Erkennen. */
        const val DUSK = 0.25f
        const val DAYLIGHT = 0.38f
    }

    /** Verkleinert einen Ausschnitt durch Mitteln (sauber beim Verkleinern, bilinear beim Vergrößern). */
    fun resample(f: Frame, outW: Int, outH: Int): RgbImage {
        val out = IntArray(outW * outH)
        val x0 = f.left * width
        val y0 = f.top * height
        val sx = f.width * width / outW
        val sy = f.height * height / outH
        val nx = kotlin.math.ceil(sx).toInt().coerceIn(1, 4)
        val ny = kotlin.math.ceil(sy).toInt().coerceIn(1, 4)
        // Welche Bildpunkte mit welchem Anteil zählen, ist für jede Spalte und jede Zeile gleich: einmal ausrechnen, dann nur noch summieren
        val across = Taps(outW, nx, x0, sx, width)
        val down = Taps(outH, ny, y0, sy, height)
        val n = (nx * ny).toFloat()
        fun row(y: Int) {
            for (x in 0 until outW) {
                var r = 0f
                var g = 0f
                var b = 0f
                for (j in y * ny until y * ny + ny) {
                    val top = down.first[j] * width
                    val bottom = down.second[j] * width
                    val fy = down.part[j]
                    for (i in x * nx until x * nx + nx) {
                        val left = across.first[i]
                        val right = across.second[i]
                        val fx = across.part[i]
                        val a = pixels[top + left]
                        val b1 = pixels[top + right]
                        val c = pixels[bottom + left]
                        val d = pixels[bottom + right]
                        val wa = (1 - fx) * (1 - fy)
                        val wb = fx * (1 - fy)
                        val wc = (1 - fx) * fy
                        val wd = fx * fy
                        r = r + wa * (a shr 16 and 255) + wb * (b1 shr 16 and 255) + wc * (c shr 16 and 255) + wd * (d shr 16 and 255)
                        g = g + wa * (a shr 8 and 255) + wb * (b1 shr 8 and 255) + wc * (c shr 8 and 255) + wd * (d shr 8 and 255)
                        b = b + wa * (a and 255) + wb * (b1 and 255) + wc * (c and 255) + wd * (d and 255)
                    }
                }
                out[y * outW + x] = (255 shl 24) or ((r / n).toInt().coerceIn(0, 255) shl 16) or
                    ((g / n).toInt().coerceIn(0, 255) shl 8) or (b / n).toInt().coerceIn(0, 255)
            }
        }
        // Große Bilder auf alle Kerne verteilen, bei kleinen kostet das Verteilen mehr, als es bringt
        if (outW * outH * nx * ny > 60_000) IntStream.range(0, outH).parallel().forEach(::row) else for (y in 0 until outH) row(y)
        return RgbImage(outW, outH, out)
    }
}

/** Für jede Stichprobe entlang einer Richtung: die zwei Nachbarpunkte und wie viel der zweite zählt. */
private class Taps(size: Int, per: Int, start: Float, step: Float, limit: Int) {
    val first = IntArray(size * per)
    val second = IntArray(size * per)
    val part = FloatArray(size * per)

    init {
        for (o in 0 until size) for (i in 0 until per) {
            val at = start + (o + (i + 0.5f) / per) * step - 0.5f
            val whole = floor(at).toInt()
            val k = o * per + i
            first[k] = whole.coerceIn(0, limit - 1)
            second[k] = (whole + 1).coerceIn(0, limit - 1)
            part[k] = at - whole
        }
    }
}

/**
 * Kamerabild aus einem RGBA-Puffer, [step]-fach verkleinert. Gemittelt statt Punkte auszulassen: Das nimmt das halbe Rauschen weg, und
 * im Dunkeln sind Gesichter und Hände viel öfter zu erkennen.
 */
fun readRgb(from: java.nio.ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int, step: Int = 1, mirrored: Boolean = false): RgbImage {
    val w = width / step
    val h = height / step
    val row = ByteArray(rowStride)
    val sum = IntArray(3 * w)
    val n = step * step
    val out = IntArray(w * h)
    for (y in 0 until h) {
        sum.fill(0)
        for (v in 0 until step) {
            from.position((y * step + v) * rowStride)
            from.get(row, 0, min(row.size, from.remaining()))
            var o = 0
            for (x in 0 until w) {
                var r = 0
                var g = 0
                var b = 0
                repeat(step) {
                    r += row[o].toInt() and 255
                    g += row[o + 1].toInt() and 255
                    b += row[o + 2].toInt() and 255
                    o += pixelStride
                }
                sum[3 * x] += r
                sum[3 * x + 1] += g
                sum[3 * x + 2] += b
            }
        }
        for (x in 0 until w) {
            fun c(i: Int) = (sum[3 * x + i] + n / 2) / n
            out[y * w + if (mirrored) w - 1 - x else x] = (255 shl 24) or (c(0) shl 16) or (c(1) shl 8) or c(2)
        }
    }
    return RgbImage(w, h, out)
}
