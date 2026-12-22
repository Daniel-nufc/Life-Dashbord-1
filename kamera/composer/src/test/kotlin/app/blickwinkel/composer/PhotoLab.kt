package app.blickwinkel.composer

import java.awt.BasicStroke
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

internal fun loadModels(): Models {
    val dir = File(System.getProperty("models.dir"))
    return Models(ModelFiles { File(dir, it).readBytes() })
}

internal fun BufferedImage.toRgb() = RgbImage(width, height, getRGB(0, 0, width, height, null, 0, width))

/**
 * Werkbank: zeichnet die Vorschläge auf eigene Fotos.
 * ./gradlew :composer:test --tests '*PhotoLab*' -Pphotos.dir=/fotos -Pphotos.out=/ergebnis
 */
class PhotoLab {
    @Test
    fun render() {
        val dir = System.getProperty("photos.dir") ?: return
        val out = File(System.getProperty("photos.out")).apply { mkdirs() }
        loadModels().use { models ->
            val composer = Composer(models)
            File(dir).listFiles()!!.toList().parallelStream().forEach { file ->
                val img = ImageIO.read(file) ?: return@forEach
                val t = System.nanoTime()
                val s = composer.suggest(img.toRgb())
                println("${file.name}: ${(System.nanoTime() - t) / 1_000_000} ms " + s.joinToString { "${it.motif} x%.1f %.2f KI %.2f".format(it.frame.zoom, it.score, it.beauty) })
                val w = 300
                val h = 400
                val sheet = BufferedImage(w * 3, h, BufferedImage.TYPE_INT_RGB)
                val g = sheet.createGraphics()
                g.drawImage(img, 0, 0, w, h, null)
                s.forEachIndexed { i, x ->
                    g.color = if (i == 0) Color(255, 214, 10) else Color(255, 255, 255, 120)
                    g.stroke = BasicStroke(if (i == 0) 4f else 1.5f)
                    g.drawRect((x.frame.left * w).toInt(), (x.frame.top * h).toInt(), (x.frame.width * w).toInt(), (x.frame.height * h).toInt())
                }
                s.firstOrNull()?.frame?.let { f ->
                    val big = img.toRgb().resample(f, 750, 1000)
                    val cut = BufferedImage(750, 1000, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, 750, 1000, big.pixels, 0, 750) }
                    ImageIO.write(cut, "png", File(out, "schnitt").apply { mkdirs() }.resolve(file.nameWithoutExtension + ".png"))
                    g.drawImage(img, w, 0, 2 * w, h, (f.left * img.width).toInt(), (f.top * img.height).toInt(), (f.right * img.width).toInt(), (f.bottom * img.height).toInt(), null)
                }
                val scene = img.toRgb().let { Scene.analyse(it, models.saliency(it), models.segment(it), models.detect(it)) }
                for (y in 0 until h) for (x in 0 until w) {
                    val v = (scene.interest.v[(y * Scene.H / h) * Scene.W + x * Scene.W / w] * 160).toInt().coerceIn(0, 255)
                    sheet.setRGB(2 * w + x, y, v * 0x10101)
                }
                g.color = Color(0, 200, 255)
                g.stroke = BasicStroke(1.5f)
                scene.subjects.take(4).forEach { d ->
                    g.drawRect(2 * w + (d.box.left * w).toInt(), (d.box.top * h).toInt(), (d.box.width * w).toInt(), (d.box.height * h).toInt())
                    g.drawString("${d.motif} %.2f".format(d.strength), 2 * w + (d.box.left * w).toInt() + 4, (d.box.top * h).toInt() + 14)
                }
                g.drawString(file.name + " " + s.firstOrNull()?.let { "${it.motif} %.1f/%.2f".format(it.score, it.beauty) }, 6, 14)
                ImageIO.write(sheet, "jpg", File(out, file.nameWithoutExtension + ".jpg"))
            }
        }
    }

    /** Zeigt alle Looks auf den Fotos aus -Pphotos.dir. */
    @Test
    fun looks() {
        val dir = System.getProperty("looks.dir") ?: return
        val out = File(System.getProperty("photos.out")).apply { mkdirs() }
        File(dir).listFiles()!!.filter { it.isFile }.sorted().parallelStream().forEach { file ->
            val img = ImageIO.read(file).toRgb().let { it.resample(Frame.FULL, 300, 400) }
            val cols = 8
            val rows = (Look.entries.size + cols - 1) / cols
            val sheet = BufferedImage(cols * 300, rows * 400, BufferedImage.TYPE_INT_RGB)
            val g = sheet.createGraphics()
            Look.entries.forEachIndexed { i, look ->
                val px = img.pixels.copyOf()
                Developer(look, img.resample(Frame.FULL, 192, 256), 300, 400).apply(px, 0)
                sheet.setRGB(i % cols * 300, i / cols * 400, 300, 400, px, 0, 300)
                g.color = Color.WHITE
                g.drawString(look.title, i % cols * 300 + 8, i / cols * 400 + 18)
            }
            ImageIO.write(sheet, "jpg", File(out, file.nameWithoutExtension + ".jpg"))
        }
    }
}
