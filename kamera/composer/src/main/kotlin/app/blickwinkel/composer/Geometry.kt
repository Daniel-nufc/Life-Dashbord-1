package app.blickwinkel.composer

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

    /** Wie viel vom kleineren der beiden Ausschnitte im anderen steckt (0..1): 1 = dieselbe Stelle, nur anderer Abstand. */
    fun nested(o: Frame): Float {
        val w = minOf(right, o.right) - maxOf(left, o.left)
        val h = minOf(bottom, o.bottom) - maxOf(top, o.top)
        return if (w <= 0 || h <= 0) 0f else w * h / minOf(area, o.area)
    }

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
     * [x], [y]: Lage von -1 (links, oben) bis 1 (rechts, unten).
     */
    fun cut(w: Int, h: Int, x: Float, y: Float, zoom: Float): Frame {
        val r = (if (w > h) 1 / ratio else ratio) * h / w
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

    /** Verkleinert einen Ausschnitt durch Mitteln (sauber beim Verkleinern, bilinear beim Vergrößern). */
    fun resample(f: Frame, outW: Int, outH: Int): RgbImage {
        val out = IntArray(outW * outH)
        val x0 = f.left * width
        val y0 = f.top * height
        val sx = f.width * width / outW
        val sy = f.height * height / outH
        val nx = kotlin.math.ceil(sx).toInt().coerceIn(1, 4)
        val ny = kotlin.math.ceil(sy).toInt().coerceIn(1, 4)
        for (y in 0 until outH) for (x in 0 until outW) {
            var r = 0f
            var g = 0f
            var b = 0f
            for (j in 0 until ny) for (i in 0 until nx) {
                val px = x0 + (x + (i + 0.5f) / nx) * sx - 0.5f
                val py = y0 + (y + (j + 0.5f) / ny) * sy - 0.5f
                val ix = kotlin.math.floor(px).toInt()
                val iy = kotlin.math.floor(py).toInt()
                val fx = px - ix
                val fy = py - iy
                for (k in 0..3) {
                    val cx = (ix + (k and 1)).coerceIn(0, width - 1)
                    val cy = (iy + (k shr 1)).coerceIn(0, height - 1)
                    val w = (if (k and 1 == 1) fx else 1 - fx) * (if (k shr 1 == 1) fy else 1 - fy)
                    val p = pixels[cy * width + cx]
                    r += w * (p shr 16 and 255)
                    g += w * (p shr 8 and 255)
                    b += w * (p and 255)
                }
            }
            val n = (nx * ny).toFloat()
            out[y * outW + x] = (255 shl 24) or ((r / n).toInt().coerceIn(0, 255) shl 16) or
                ((g / n).toInt().coerceIn(0, 255) shl 8) or (b / n).toInt().coerceIn(0, 255)
        }
        return RgbImage(outW, outH, out)
    }
}
