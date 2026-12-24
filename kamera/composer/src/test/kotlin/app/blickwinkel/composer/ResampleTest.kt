package app.blickwinkel.composer

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals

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
}
