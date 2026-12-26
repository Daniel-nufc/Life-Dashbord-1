package app.blickwinkel.composer

import java.awt.BasicStroke
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

internal fun loadModels(threads: Int = 4): Models {
    val dir = File(System.getProperty("models.dir"))
    return Models(ModelFiles { name -> java.io.RandomAccessFile(File(dir, name), "r").use { it.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.length()) } }, threads)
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
                val scene = img.toRgb().let { Scene.analyse(it, models.saliency(it), models.segment(it), models.detect(it), models.spot(it).found) }
                for (y in 0 until h) for (x in 0 until w) {
                    val v = (scene.interest.v[(y * Scene.H / h) * Scene.W + x * Scene.W / w] * 160).toInt().coerceIn(0, 255)
                    sheet.setRGB(2 * w + x, y, v * 0x10101)
                }
                g.color = Color(0, 200, 255)
                g.stroke = BasicStroke(1.5f)
                scene.subjects.take(4).forEach { d ->
                    g.drawRect(2 * w + (d.box.left * w).toInt(), (d.box.top * h).toInt(), (d.box.width * w).toInt(), (d.box.height * h).toInt())
                    g.drawString("${d.name ?: d.motif} %.2f".format(d.strength), 2 * w + (d.box.left * w).toInt() + 4, (d.box.top * h).toInt() + 14)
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

    /** Zeigt Original und die vier fertigen Versionen; -Pinsta.dir. */
    @Test
    fun insta() {
        val dir = System.getProperty("insta.dir") ?: return
        val out = File(System.getProperty("photos.out")).apply { mkdirs() }
        loadModels().use { m ->
            File(dir).listFiles()!!.filter { it.isFile }.sorted().parallelStream().forEach { file ->
                val full = ImageIO.read(file).toRgb()
                val img = full.resample(Frame.FULL, if (full.width > full.height) 800 else 600, if (full.width > full.height) 600 else 800)
                val sheet = BufferedImage(5 * 400, 500, BufferedImage.TYPE_INT_RGB)
                val g = sheet.createGraphics()
                fun put(i: Int, r: RgbImage) {
                    val b = BufferedImage(r.width, r.height, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, r.width, r.height, r.pixels, 0, r.width) }
                    val s = minOf(396.0 / r.width, 500.0 / r.height)
                    g.drawImage(b, i * 400, 0, (r.width * s).toInt(), (r.height * s).toInt(), null)
                }
                put(0, img)
                m.let(::Composer).propose(img).forEachIndexed { i, p ->
                    val f = p.format.cut(img.width, img.height, p.cropX, p.cropY, p.cropZoom)
                    val c = full.resample(f, if (img.width > img.height) 500 else 400, if (img.width > img.height) 400 else 500)
                    val small = c.resample(Frame.FULL, c.width * 256 / 500, c.height * 256 / 500)
                    Developer(p.look, small, c.width, c.height).apply(c.pixels, 0, p.amount)
                    put(i + 1, c)
                    g.drawString("${p.look.title} x${p.cropZoom}", (i + 1) * 400 + 6, 14)
                }
                ImageIO.write(sheet, "jpg", File(out, file.nameWithoutExtension + ".jpg"))
            }
        }
    }

    /** Schreibt alle Vorschläge als Tabelle, zum Messen gegen von Hand markierte Fotos; -Pfind.dir. */
    @Test
    fun find() {
        val dir = System.getProperty("find.dir") ?: return
        loadModels(1).use { m ->
            System.getProperty("find.debug")?.let { f -> val i = ImageIO.read(File(f)).toRgb(); m.spot(i).found.filter { it.value > 0 }.forEach { println("SPOT ${it.name} ${it.score} ${it.box}") }; Scene.analyse(i, m.saliency(i), m.segment(i), m.detect(i), m.spot(i).found).subjects.forEach { println("SUBJ ${it.name} ${it.motif} ${it.strength} ${it.box}") } }
            val lines = File(dir).listFiles()!!.filter { it.isFile }.sorted().parallelStream().map { file ->
                file.name + "\t" + Composer(m).suggest(ImageIO.read(file).toRgb()).joinToString("\t") { with(it.frame) { "$left;$top;$width;$height;${it.name ?: it.motif};${it.score}" } }
            }.toList()
            File(System.getProperty("photos.out")).writeText(lines.joinToString("\n"))
        }
    }

    /** Auffrischen: Original, Auto und die vier Filter nebeneinander, vorgeschlagener Zuschnitt gelb; -Pfresh.dir. */
    @Test
    fun fresh() {
        val dir = System.getProperty("fresh.dir") ?: return
        val out = File(System.getProperty("photos.out")).apply { mkdirs() }
        loadModels(1).use { m ->
            File(dir).listFiles()!!.filter { it.isFile }.parallelStream().forEach { file ->
                val img = ImageIO.read(file).toRgb()
                val f = Composer(m).freshen(img)
                Look.traits(img.resample(Frame.FULL, 192, 192 * img.height / img.width)).let { println("TRAIT ${file.name} ${f.mood} ${it.mood} trueb %.2f blass %.2f orange %.2f gruen %.2f schnee ${it.snow}".format(it.flat, it.dull, it.orange, it.plants)) }
                val w = 300 * img.width / maxOf(img.width, img.height)
                val h = 300 * img.height / maxOf(img.width, img.height)
                val small = img.resample(Frame.FULL, w, h)
                val all = listOf(Look.ORIGINAL to 1f, Look.AUTO to 1f) + f.looks
                val sheet = BufferedImage(w * all.size, h, BufferedImage.TYPE_INT_RGB)
                val g = sheet.createGraphics()
                all.forEachIndexed { i, (look, amount) ->
                    val px = small.pixels.copyOf()
                    Developer(look, small, w, h).apply(px, 0, amount)
                    sheet.setRGB(i * w, 0, w, h, px, 0, w)
                    g.color = Color(255, 214, 10)
                    g.drawString(if (i == 0) "${f.mood}" else if (i == 1) "Auto ${Look.traits(small).mood}" else look.title, i * w + 5, 14)
                }
                f.crop?.frame?.let { g.stroke = BasicStroke(3f); g.drawRect((it.left * w).toInt(), (it.top * h).toInt(), (it.width * w).toInt(), (it.height * h).toInt()) }
                ImageIO.write(sheet, "png", File(out, file.nameWithoutExtension + ".png"))
            }
        }
    }
}
