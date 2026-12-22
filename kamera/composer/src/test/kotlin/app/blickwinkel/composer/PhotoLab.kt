package app.blickwinkel.composer

import java.awt.BasicStroke
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

internal fun loadModels(): Models {
    val dir = File(System.getProperty("models.dir"))
    return Models(File(dir, "u2netp.onnx").readBytes(), File(dir, "yolox.onnx").readBytes(), File(dir, "nima.onnx").readBytes())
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
                println("${file.name}: ${(System.nanoTime() - t) / 1_000_000} ms " + s.joinToString { "${it.motif} x%.1f %.2f".format(it.frame.zoom, it.score) })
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
                    g.drawImage(img, w, 0, 2 * w, h, (f.left * img.width).toInt(), (f.top * img.height).toInt(), (f.right * img.width).toInt(), (f.bottom * img.height).toInt(), null)
                }
                val scene = img.toRgb().let { Scene.analyse(it, models.saliency(it), models.detect(it)) }
                for (y in 0 until h) for (x in 0 until w) {
                    val v = (scene.interest.v[(y * Scene.H / h) * Scene.W + x * Scene.W / w] * 160).toInt().coerceIn(0, 255)
                    sheet.setRGB(2 * w + x, y, v * 0x10101)
                }
                g.drawString(file.name + " " + s.firstOrNull()?.motif, 6, 14)
                ImageIO.write(sheet, "jpg", File(out, file.nameWithoutExtension + ".jpg"))
            }
        }
    }
}
