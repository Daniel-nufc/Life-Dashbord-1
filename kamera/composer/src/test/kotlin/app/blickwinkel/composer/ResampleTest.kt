package app.blickwinkel.composer

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class ResampleTest {
    /** So langsam und einfach stand es bis 2.3 in der App. */
    private fun plain(img: RgbImage, f: Frame, outW: Int, outH: Int): IntArray {
        val out = IntArray(outW * outH)
        val x0 = f.left * img.width
        val y0 = f.top * img.height
        val sx = f.width * img.width / outW
        val sy = f.height * img.height / outH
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
                    val cx = (ix + (k and 1)).coerceIn(0, img.width - 1)
                    val cy = (iy + (k shr 1)).coerceIn(0, img.height - 1)
                    val w = (if (k and 1 == 1) fx else 1 - fx) * (if (k shr 1 == 1) fy else 1 - fy)
                    val p = img.pixels[cy * img.width + cx]
                    r += w * (p shr 16 and 255)
                    g += w * (p shr 8 and 255)
                    b += w * (p and 255)
                }
            }
            val n = (nx * ny).toFloat()
            out[y * outW + x] = (255 shl 24) or ((r / n).toInt().coerceIn(0, 255) shl 16) or
                ((g / n).toInt().coerceIn(0, 255) shl 8) or (b / n).toInt().coerceIn(0, 255)
        }
        return out
    }

    @Test
    fun `schnelles Verkleinern liefert auf den Bildpunkt dasselbe wie das einfache`() {
        val rng = Random(7)
        val img = RgbImage(301, 403, IntArray(301 * 403) { rng.nextInt() or (255 shl 24) })
        val frames = listOf(Frame.FULL, Frame(0.1f, 0.2f, 0.5f, 0.5f), Frame(0.9f, 0.9f, 0.1f, 0.1f), Frame(-0.1f, -0.2f, 1.3f, 1.3f)) + List(20) {
            val w = 0.05f + 0.9f * rng.nextFloat()
            Frame((1 - w) * rng.nextFloat(), (1 - w) * rng.nextFloat(), w, w)
        }
        for (f in frames) for ((w, h) in listOf(24 to 32, 192 to 256, 97 to 31, 640 to 640)) assertContentEquals(plain(img, f, w, h), img.resample(f, w, h).pixels, "$f $w x $h")
    }

    /** Ein Kamerabild mit Auffüllung am Zeilenende, wie es Android liefert; die letzte Zeile hat keine. */
    @Test
    fun kamerabildWirdGemittelt() {
        val stride = 5 * 4 + 7
        val bytes = java.nio.ByteBuffer.allocate(stride * 4 + 5 * 4)
        for (y in 0 until 5) for (x in 0 until 5) for (c in 0..3) bytes.put(y * stride + x * 4 + c, (10 * y + x + 50 * c).toByte())
        fun at(i: RgbImage, x: Int, y: Int, c: Int) = i.pixels[y * i.width + x] shr (16 - 8 * c) and 255
        val whole = readRgb(bytes, 5, 5, stride, 4)
        assertEquals(43, at(whole, 3, 4, 0))
        assertEquals(143, at(whole, 3, 4, 2))
        assertEquals(43, at(readRgb(bytes, 5, 5, stride, 4, mirrored = true), 1, 4, 0))
        val half = readRgb(bytes, 5, 5, stride, 4, 2)
        assertEquals(2 to 2, half.width to half.height)
        // Mittel aus 22, 23, 32, 33
        assertEquals(28, at(half, 1, 1, 0))
        assertEquals(78, at(readRgb(bytes, 5, 5, stride, 4, 2, true), 0, 1, 1))
    }
}
