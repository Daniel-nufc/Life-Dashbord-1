package app.blickwinkel.composer

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.DataInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.Test

/** Ein echtes Video am Rechner, gelesen mit ffmpeg. */
internal class FileTape(private val file: File) : Tape {
    override val seconds: Float
    override val width: Int
    override val height: Int
    override val fps: Float

    init {
        val p = ProcessBuilder("ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries", "stream=width,height,r_frame_rate:format=duration", "-of", "default=nk=1:nw=1", file.path).start()
        val l = p.inputStream.bufferedReader().readLines()
        width = l[0].toInt()
        height = l[1].toInt()
        fps = l[2].split("/").let { it[0].toFloat() / it[1].toFloat() }
        seconds = l[3].toFloat()
    }

    override fun from(second: Float) = object : Roll {
        private val start = kotlin.math.floor(second.coerceAtLeast(0f) * fps + 0.01f)
        private val process = ProcessBuilder("ffmpeg", "-v", "error", "-threads", "1", "-ss", "%.4f".format(java.util.Locale.ROOT, (start - 0.3f).coerceAtLeast(0f) / fps), "-i", file.path, "-f", "rawvideo", "-pix_fmt", "yuv420p", "-")
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        private val input = DataInputStream(process.inputStream.buffered(1 shl 20))
        private val cw = (width + 1) / 2
        private val ch = (height + 1) / 2
        private val y = ByteArray(width * height)
        private val u = ByteArray(cw * ch)
        private val v = ByteArray(cw * ch)
        private var n = 0

        override fun next(): Float? = try {
            input.readFully(y)
            input.readFully(u)
            input.readFully(v)
            (start + n++) / fps
        } catch (e: java.io.EOFException) {
            null
        }

        override fun picture() = Yuv(width, height, y, width, u, v, cw, 1)

        override fun close() {
            process.destroy()
            process.inputStream.close()
        }
    }

    override fun close() = Unit
}

/**
 * Werkbank: schneidet aus echten Videos einen Kurzfilm und daneben einen aus zufälligen Stellen.
 * ./gradlew :composer:test --tests '*CutterLab*' -Pcut.list=/liste.txt -Pcut.out=/ergebnis
 * Je Zeile: Name und dahinter die Videos, mit Leerzeichen getrennt.
 */
class CutterLab {
    @Test
    fun render() {
        val list = File(System.getProperty("cut.list") ?: return)
        val out = File(System.getProperty("cut.out")).apply { mkdirs() }
        val files = ModelFiles { name -> java.io.RandomAccessFile(File(System.getProperty("models.dir"), name), "r").use { it.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.length()) } }
        Models(files, 2).use { models ->
            FaceReader(files, 2).use { faces ->
                log = java.io.PrintStream(java.io.FileOutputStream(File(out, "log.txt")), true)
                val judges = Judges(Composer(models), faces::read)
                for (line in list.readLines().filter { it.isNotBlank() }) {
                    val words = line.trim().split(" ")
                    make(words[0], words.drop(1).map { FileTape(File(it)) }, words.drop(1), judges, out)
                }
            }
        }
    }

    /** Nur ansehen, was jedes Video in [scan] für Werte hat: -Pcut.scan=/ordner */
    @Test
    fun look() {
        val dir = File(System.getProperty("cut.scan") ?: return)
        val critic = object : Critic {
            override fun strip(img: RgbImage, star: Frame?) = Strip.plain(Frame.FULL, 0f)
            override fun roles(img: RgbImage) = emptyList<Role>()
        }
        val out = File(System.getProperty("cut.out"), "scan.txt")
        out.writeText(dir.listFiles()!!.sorted().toList().parallelStream().map { f ->
            val s = Cutter(critic).scan(FileTape(f), 100f)
            val crisp = s.peeks.map { it.sharp }.sorted()[s.peeks.size * 9 / 10]
            val w = Cutter.windows(s, 2.8f)
            val parts = s.peeks.chunked(8).filter { it.size == 8 }.joinToString(" | ") { c -> if (c.drop(1).any { it.cut }) "schnitt" else Cutter.Companion.Rating(c, crisp, s.aspect).let { r -> "l%.1f w%.2f z%.2f u%.2f s%.4f h%.2f %.2f".format(r.lost, r.shake, r.drive, r.blur, r.stir, r.light, r.worth ?: -9f) } }
            "${f.name} ${w.size} " + w.joinToString { "%.1f:%.2f".format(it.from, it.worth) } + "\n   " + parts + " crisp %.0f".format(crisp)
        }.toList().joinToString("\n"))
    }

    /** Welcher Ausschnitt aus einem Bild kommt: schnell und gründlich. */
    @Test
    fun fit() {
        val dir = File(System.getProperty("cut.fit") ?: return)
        loadModels().use { m ->
            val c = Composer(m)
            dir.listFiles()!!.sorted().forEach { f ->
                val b = ImageIO.read(f)
                val img = b.toRgb()
                val found = c.spy(img)
                val g = b.createGraphics()
                g.stroke = java.awt.BasicStroke(4f)
                fun box(r: Frame, k: Color) { g.color = k; g.drawRect((r.left * b.width).toInt(), (r.top * b.height).toInt(), (r.width * b.width).toInt(), (r.height * b.height).toInt()) }
                found.forEach { box(it.box, Color.CYAN) }
                box(c.strip(img, Cutter.RATIO).frame, Color.YELLOW)
                box(c.fit(img, Cutter.RATIO), Color.RED)
                ImageIO.write(b, "jpg", File(System.getProperty("cut.out"), "fit_" + f.name))
            }
        }
    }

    private lateinit var log: java.io.PrintStream
    private fun println(s: String) = log.println(s)

    private fun make(name: String, tapes: List<Tape>, names: List<String>, judges: Critic, out: File) {
        val cutter = Cutter(judges)
        var t = System.nanoTime()
        fun lap() = ((System.nanoTime() - t) / 1_000_000).also { t = System.nanoTime() }
        val shares = Cutter.shares(tapes.map { it.seconds })
        val scans = tapes.mapIndexed { i, tape -> cutter.scan(tape, shares[i]) }
        println("$name: ansehen ${lap()} ms")
        for (pace in System.getProperty("cut.pace")?.let { listOf(Cutter.Pace.valueOf(it)) } ?: Cutter.Pace.entries) {
            val choice = cutter.takes(scans, tapes, pace)
            println("  $pace waehlen ${lap()} ms, ${choice.chosen.size} Stellen ${choice.chosen.sumOf { it.length.toDouble() }} s, ${choice.spare.size} uebrig")
            for (c in choice.chosen + choice.spare) println("    ${names[c.film].substringAfterLast('/')} %.2f–%.2f worth %.2f strip %.2f  ".format(c.from, c.until, c.worth, c.strip.worth) + (choice.chosen - c).joinToString(" ") { "%.2f".format(it.strip.near(c.strip)) })
            render("${name}_${pace.name.lowercase()}", tapes, cutter, choice.chosen, out)
            println("  planen und schreiben ${lap()} ms")
            if (System.getProperty("cut.random") != null) {
                val dice = Random(7)
                val any = choice.chosen.map { c ->
                    val film = dice.nextInt(tapes.size)
                    val from = dice.nextFloat() * (tapes[film].seconds - c.length - 0.1f)
                    Take(film, from, from + c.length, 0f, Strip(Frame((1 - 9f / 16 * tapes[film].height / tapes[film].width) / 2, 0f, 9f / 16 * tapes[film].height / tapes[film].width, 1f), 0f, null), c.image)
                }.sortedBy { it.film }
                render("${name}_${pace.name.lowercase()}_zufall", tapes, cutter, any, out, true)
                render("${name}_${pace.name.lowercase()}_roh", tapes, cutter, choice.chosen.map { Take(it.film, it.from, it.until, it.worth, any.first { true }.strip, it.image) }, out, true)
                lap()
            }
        }
    }

    private fun render(name: String, tapes: List<Tape>, cutter: Cutter, takes: List<Take>, out: File, plain: Boolean = false) {
        if (takes.isEmpty()) return
        // Zum Vergleich: der Streifen aus der Mitte, ohne Glätten und ohne Folgen
        val cuts = takes.map { if (plain) Cut(it, floatArrayOf(0f), listOf(Pose(it.strip.frame.width)), listOf(Pose()), 0.5f) else cutter.plan(tapes[it.film], it, 200) }
        val order = Order(cuts, Order.fps(tapes.map { it.fps }))
        val tone = Toning.of(Look.AUTO, 0.8f, takes.map { it.image })
        val w = 360
        val h = 640
        val px = IntArray(w * h)
        val ff = ProcessBuilder("ffmpeg", "-y", "-v", "error", "-threads", "2", "-f", "rawvideo", "-pix_fmt", "bgra", "-s", "${w}x$h", "-r", "${order.fps}", "-i", "-", "-c:v", "libx264", "-preset", "veryfast", "-crf", "24", "-pix_fmt", "yuv420p", File(out, "$name.mp4").path).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        // Bogen: je Stelle eine Reihe mit vier Augenblicken
        val sheet = BufferedImage(4 * 140 + 4, takes.size * 250, BufferedImage.TYPE_INT_RGB)
        val g = sheet.createGraphics()
        val tiny = mutableListOf<List<LongShot.Companion.Gray>>()
        val bytes = java.nio.ByteBuffer.allocate(4 * w * h).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        Projector(tapes, order, tone).use { p ->
            ff.outputStream.use { o ->
                for (n in 0 until order.frames) {
                    p.paint(n, w, h, px)
                    bytes.asIntBuffer().put(px)
                    o.write(bytes.array())
                    tiny += LongShot.pyramid(RgbImage(w, h, px.copyOf()).resample(Frame.FULL, 180, 320))
                    val c = order.cut(n)
                    val a = (order.span(c).start * order.fps + 0.5f).toInt()
                    val b = (order.span(c).endInclusive * order.fps + 0.5f).toInt()
                    for (k in 0..3) if (n == a + (b - a - 1) * k / 3) {
                        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, w, h, px, 0, w) }
                        g.drawImage(img.getScaledInstance(138, 246, java.awt.Image.SCALE_AREA_AVERAGING), k * 141, c * 250, null)
                        if (k == 0) { g.color = Color.YELLOW; g.drawString("%.2f".format(takes[c].worth), 6, c * 250 + 16) }
                    }
                }
            }
        }
        ff.waitFor()
        // Wie sehr es im fertigen Film noch zittert, in Punkten bei 1080 Breite, je Stelle
        println("    zittert " + cuts.indices.joinToString(" ") { c ->
            val span = (order.span(c).start * order.fps + 0.5f).toInt() + 1 until (order.span(c).endInclusive * order.fps + 0.5f).toInt()
            val moves = span.toList().parallelStream().map { java.util.Optional.ofNullable(LongShot.align(tiny[it - 1], tiny[it], Drift())) }.toList().mapNotNull { it.orElse(null) }
            "%.1f".format(kotlin.math.hypot(Steady.jitter(moves.map { it.x }, 3f), Steady.jitter(moves.map { it.y }, 3f)) * 1080)
        })
        ImageIO.write(sheet, "jpg", File(out, "$name.jpg"))
    }
}
