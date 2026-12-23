package app.blickwinkel.composer

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EraserTest {
    private fun files() = ModelFiles { name -> RandomAccessFile(File(System.getProperty("models.dir"), name), "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) } }

    private fun sand(x: Int, y: Int): Int {
        val g = (176 + 14 * sin(x / 23f + y / 11f) + 8 * sin(y / 5f)).toInt()
        return (0xFF shl 24) or (g shl 16) or ((g - 18) shl 8) or (g - 50)
    }

    @Test
    fun wegUndDrumherumUnveraendert() {
        val w = 900
        val h = 1200
        val clean = RgbImage(w, h, IntArray(w * h) { sand(it % w, it / w) })
        // Roter Fleck mitten im Sand
        val img = RgbImage(w, h, IntArray(w * h) { i -> val x = i % w - 600; val y = i / w - 500; if (x * x + y * y < 40 * 40) 0xFFD01818.toInt() else clean.pixels[i] })
        Eraser(files()).use { e ->
            val p = assertNotNull(e.erase(img, Stroke(listOf(590 / 900f to 480 / 1200f, 600 / 900f to 500 / 1200f, 610 / 900f to 520 / 1200f), 58 / 900f)))
            assertTrue(p.box.left > 0.5f && p.box.right < 0.8f && p.box.top > 0.3f && p.box.bottom < 0.55f, "${p.box}")
            var off = 0f
            var n = 0
            val x0 = Math.round(p.box.left * w)
            val y0 = Math.round(p.box.top * h)
            for (i in p.image.pixels.indices) {
                val c = p.image.pixels[i]
                val want = clean.pixels[(y0 + i / p.image.width) * w + x0 + i % p.image.width]
                if (c ushr 24 < 250) continue
                for (s in intArrayOf(0, 8, 16)) off += abs((c shr s and 255) - (want shr s and 255))
                n += 3
            }
            assertTrue(n > 8000, "$n")
            assertTrue(off / n < 14, "Der Fleck ist nicht sauber weg: ${off / n}")
            // Am Rand läuft es weich aus
            assertTrue(p.image.pixels[0] ushr 24 == 0)
            // Fast alles übermalt: lieber nichts tun
            assertNull(e.erase(img, Stroke(listOf(0.1f to 0.1f, 0.9f to 0.9f), 0.2f)))
            // Ein dünnes Kabel quer durchs Bild ist nicht zu viel
            val wire = assertNotNull(e.erase(img, Stroke(List(60) { (0.1f + 0.8f * it / 59) to (0.15f + 0.7f * it / 59) }, 0.012f)))
            assertTrue(wire.box.width > 0.75f && wire.image.pixels.count { it ushr 24 > 200 } in 15_000..60_000, "${wire.box}")
            // Ganz am Rand darf nichts abstürzen
            assertNotNull(e.erase(img, Stroke(listOf(0f to 0f, 0.05f to 1f), 0.03f)))
        }
    }
}
