package app.blickwinkel.composer

import java.util.stream.IntStream
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Ein Video, der Reihe nach gelesen: Das geht viel schneller, als jedes Bild einzeln anzuspringen. Maße aufrecht. */
interface Tape : AutoCloseable {
    val seconds: Float
    val width: Int
    val height: Int

    /** Bilder je Sekunde. */
    val fps: Float

    /** Ab hier abspielen; das erste Bild ist das, das zu dieser Sekunde zu sehen ist. */
    fun from(second: Float): Roll
}

/** Ein laufendes Video, ein Bild nach dem anderen. */
interface Roll : AutoCloseable {
    /** Zum nächsten Bild: wann es im Video steht, null = zu Ende. */
    fun next(): Float?

    /** Das Bild, bei dem [next] steht; gilt nur bis zum nächsten [next]. */
    fun picture(): Yuv
}

/** Die Bilder von [from] bis [until], höchstens eins je [every] Sekunden. */
internal inline fun Tape.play(from: Float, until: Float, every: Float = 0f, step: (Float, Yuv) -> Unit) = from(from).use { roll ->
    var due = -1f
    while (true) {
        val t = roll.next() ?: break
        if (t > until) break
        // Etwas Spiel, sonst fällt bei krummen Zeiten jedes zweite Bild aus
        if (t < due) continue
        due = t + every - 0.4f / fps
        step(t, roll.picture())
    }
}

/**
 * Drehen, vergrößern, verschieben: z wird zu ([re] + i·[im])·z + ([x], [y]). Einheit ist die Bildbreite, Nullpunkt die Mitte, y nach unten.
 * So liegt ein Videobild gegenüber einem anderen, und so liegt ein Ausschnitt im Bild.
 */
data class Pose(val re: Float = 1f, val im: Float = 0f, val x: Float = 0f, val y: Float = 0f) {
    val scale get() = hypot(re, im)

    fun px(u: Float, v: Float) = re * u - im * v + x
    fun py(u: Float, v: Float) = im * u + re * v + y

    /** Erst [first], dann diese. */
    fun after(first: Pose) = Pose(re * first.re - im * first.im, re * first.im + im * first.re, px(first.x, first.y), py(first.x, first.y))

    fun back(): Pose {
        val n = re * re + im * im
        val r = re / n
        val i = -im / n
        return Pose(r, i, -(r * x - i * y), -(i * x + r * y))
    }
}

/** Wie das Video seine Farben ablegt. */
enum class Paint(internal val red: Float, internal val blue: Float) { BT601(0.299f, 0.114f), BT709(0.2126f, 0.0722f), BT2020(0.2627f, 0.0593f) }

/** Wie HDR-Videos Helligkeit ablegen: HLG, so filmt das Galaxy S25 ab Werk, oder PQ (HDR10). */
enum class Glow { HLG, PQ }

/**
 * Ein Videobild, wie es aus dem Dekoder kommt: volle Helligkeit, halbe Farbauflösung und noch nicht aufgerichtet.
 * [turn]: um so viel Grad im Uhrzeigersinn gedreht steht es richtig. [full]: Schwarz ist 0 statt 16. [glow]: Es ist ein HDR-Bild und wird erst auf normale Helligkeit gebracht.
 */
class Yuv(
    private val rawWidth: Int, private val rawHeight: Int,
    private val y: ByteArray, private val yRow: Int,
    private val u: ByteArray, private val v: ByteArray, private val cRow: Int, private val cStep: Int,
    private val turn: Int = 0, paint: Paint = Paint.BT709, full: Boolean = false, glow: Glow? = null,
) {
    private val base = glow?.let(Toning::of)
    val width = if (turn % 180 == 0) rawWidth else rawHeight
    val height = if (turn % 180 == 0) rawHeight else rawWidth

    // Umrechnung in Rot, Grün, Blau, 12 Nachkommastellen
    private val grey = if (full) 4096 else 4769
    private val black = if (full) 0 else 16
    private val spread = 4096f * if (full) 1f else 255f / 224
    private val redV = (2 * (1 - paint.red) * spread).roundToInt()
    private val blueU = (2 * (1 - paint.blue) * spread).roundToInt()
    private val greenV = (2 * (1 - paint.red) * paint.red / (1 - paint.red - paint.blue) * spread).roundToInt()
    private val greenU = (2 * (1 - paint.blue) * paint.blue / (1 - paint.red - paint.blue) * spread).roundToInt()

    /** Das ganze Bild aufrecht, die lange Seite höchstens [side] Punkte. */
    fun small(side: Int): RgbImage {
        val k = min(1f, side / max(width, height).toFloat())
        val w = max(1, (width * k).roundToInt())
        val h = max(1, (height * k).roundToInt())
        return RgbImage(w, h, IntArray(w * h).also { paint(Pose(), w, h, it) })
    }

    /** Malt den Ausschnitt [aim] (von der Breite des Ergebnisses in die Breite des Bildes) in [out], [w] mal [h] Punkte. Außerhalb gilt der Rand. */
    fun paint(aim: Pose, w: Int, h: Int, out: IntArray, tone: Toning? = null) {
        val k = width / w.toFloat()
        val ax = aim.re * k
        val ay = aim.im * k
        val x0 = aim.px((0.5f - w / 2f) / w, (0.5f - h / 2f) / w) * width + width / 2f
        val y0 = aim.py((0.5f - w / 2f) / w, (0.5f - h / 2f) / w) * width + height / 2f
        // In den Punkten des liegenden Bildes: Anfang, Schritt nach rechts, Schritt nach unten
        val (sx, sy) = raw(x0, y0)
        val (rx, ry) = raw(x0 + ax, y0 + ay).let { it.first - sx to it.second - sy }
        val (dx, dy) = raw(x0 - ay, y0 + ax).let { it.first - sx to it.second - sy }
        // Stark verkleinert: mehrere Punkte mitteln, sonst flimmern feine Linien
        val n = ceil(hypot(ax, ay) - 0.6f).toInt().coerceIn(1, 4)
        IntStream.range(0, h).parallel().forEach { j ->
            val fx = sx + j * dx
            val fy = sy + j * dy
            if (n == 1) smooth(fx, fy, rx, ry, j * w, w, out, tone) else mean(fx, fy, rx, ry, dx, dy, n, j * w, w, out, tone)
        }
    }

    private fun raw(ux: Float, uy: Float): Pair<Float, Float> = when (turn) {
        90 -> uy to rawHeight - ux
        180 -> rawWidth - ux to rawHeight - uy
        270 -> rawWidth - uy to ux
        else -> ux to uy
    }

    private fun smooth(fx: Float, fy: Float, rx: Float, ry: Float, from: Int, count: Int, out: IntArray, tone: Toning?) {
        // 16 Nachkommastellen; ein halber Punkt weniger, weil die Farbe eines Punktes in seiner Mitte sitzt
        var px = ((fx - 0.5f) * 65536).toInt()
        var py = ((fy - 0.5f) * 65536).toInt()
        val stepX = (rx * 65536).roundToInt()
        val stepY = (ry * 65536).roundToInt()
        val lastX = (rawWidth - 1 shl 16) - 1
        val lastY = (rawHeight - 1 shl 16) - 1
        val lastU = ((rawWidth + 1) / 2 - 1 shl 16) - 1
        val lastV = ((rawHeight + 1) / 2 - 1 shl 16) - 1
        for (i in from until from + count) {
            val x = px.coerceIn(0, lastX)
            val q = py.coerceIn(0, lastY)
            val kx = x shr 8 and 255
            val ky = q shr 8 and 255
            val a = (q shr 16) * yRow + (x shr 16)
            val l = ((y[a].toInt() and 255) * (256 - kx) + (y[a + 1].toInt() and 255) * kx) * (256 - ky) +
                ((y[a + yRow].toInt() and 255) * (256 - kx) + (y[a + yRow + 1].toInt() and 255) * kx) * ky
            val cx = ((px shr 1) - 16384).coerceIn(0, lastU)
            val cy = ((py shr 1) - 16384).coerceIn(0, lastV)
            val gx = cx shr 8 and 255
            val gy = cy shr 8 and 255
            val c = (cy shr 16) * cRow + (cx shr 16) * cStep
            val w00 = (256 - gx) * (256 - gy)
            val w10 = gx * (256 - gy)
            val w01 = (256 - gx) * gy
            val w11 = gx * gy
            val cb = (u[c].toInt() and 255) * w00 + (u[c + cStep].toInt() and 255) * w10 + (u[c + cRow].toInt() and 255) * w01 + (u[c + cRow + cStep].toInt() and 255) * w11
            val cr = (v[c].toInt() and 255) * w00 + (v[c + cStep].toInt() and 255) * w10 + (v[c + cRow].toInt() and 255) * w01 + (v[c + cRow + cStep].toInt() and 255) * w11
            out[i] = colour(l shr 8, cb shr 8, cr shr 8, tone)
            px += stepX
            py += stepY
        }
    }

    private fun mean(fx: Float, fy: Float, rx: Float, ry: Float, dx: Float, dy: Float, n: Int, from: Int, count: Int, out: IntArray, tone: Toning?) {
        val m = n * n
        for (i in 0 until count) {
            var l = 0
            var cb = 0
            var cr = 0
            for (b in 0 until n) for (a in 0 until n) {
                val p = i + (a + 0.5f) / n - 0.5f
                val q = (b + 0.5f) / n - 0.5f
                val x = (fx + p * rx + q * dx).toInt().coerceIn(0, rawWidth - 1)
                val z = (fy + p * ry + q * dy).toInt().coerceIn(0, rawHeight - 1)
                l += y[z * yRow + x].toInt() and 255
                val c = z / 2 * cRow + x / 2 * cStep
                cb += u[c].toInt() and 255
                cr += v[c].toInt() and 255
            }
            out[from + i] = colour(l * 256 / m, cb * 256 / m, cr * 256 / m, tone)
        }
    }

    /** Alles mit 8 Nachkommastellen. */
    private fun colour(l: Int, u: Int, v: Int, tone: Toning?): Int {
        val g = (l - (black shl 8)) * grey
        val cb = u - 32768
        val cr = v - 32768
        // Für den Filter bleiben 6 Nachkommastellen übrig
        val red = (g + cr * redV shr 14).coerceIn(0, 16320)
        val green = (g - cb * greenU - cr * greenV shr 14).coerceIn(0, 16320)
        val blue = (g + cb * blueU shr 14).coerceIn(0, 16320)
        if (base != null) {
            val p = base.at(red, green, blue)
            return tone?.at((p shr 16 and 255) shl 6, (p shr 8 and 255) shl 6, (p and 255) shl 6) ?: p
        }
        return tone?.at(red, green, blue) ?: (255 shl 24 or (red + 32 shr 6 shl 16) or (green + 32 shr 6 shl 8) or (blue + 32 shr 6))
    }
}

/**
 * Ein Filter als reine Farbtabelle: Dieselbe Farbe wird in jedem Bild gleich behandelt. Rechnet man wie beim Foto auch örtlich, flimmert das Video.
 * [lift] > 1 macht vorher heller, < 1 dunkler, Schwarz und Weiß bleiben.
 */
class Toning private constructor(private val cube: LongArray, lift: Float) {
    private val curve = IntArray(16321) { i -> ((i / 16320f).pow(1 / lift) * (N - 1) * 256).roundToInt() }

    fun lifted(lift: Float) = Toning(cube, lift)

    fun apply(px: IntArray) {
        for (i in px.indices) px[i] = px[i].let { p -> at((p shr 16 and 255) shl 6, (p shr 8 and 255) shl 6, (p and 255) shl 6) }
    }

    /** Farben mit 6 Nachkommastellen, 0 bis 16320. Zwischen vier Stützstellen gemischt, das reicht und geht schnell. */
    internal fun at(r: Int, g: Int, b: Int): Int {
        val pr = curve[r]
        val pg = curve[g]
        val pb = curve[b]
        val ir = min(pr shr 8, N - 2)
        val ig = min(pg shr 8, N - 2)
        val ib = min(pb shr 8, N - 2)
        val fr = pr - (ir shl 8)
        val fg = pg - (ig shl 8)
        val fb = pb - (ib shl 8)
        // Von der dunklen Ecke des Würfels zur hellen, zuerst entlang der Farbe, die am weitesten ist
        val hi: Int
        val mid: Int
        val lo: Int
        val one: Int
        val two: Int
        if (fr >= fg) {
            if (fg >= fb) { hi = fr; mid = fg; lo = fb; one = NN; two = NN + N }
            else if (fr >= fb) { hi = fr; mid = fb; lo = fg; one = NN; two = NN + 1 }
            else { hi = fb; mid = fr; lo = fg; one = 1; two = NN + 1 }
        } else {
            if (fr >= fb) { hi = fg; mid = fr; lo = fb; one = N; two = NN + N }
            else if (fg >= fb) { hi = fg; mid = fb; lo = fr; one = N; two = N + 1 }
            else { hi = fb; mid = fg; lo = fr; one = 1; two = N + 1 }
        }
        val o = (ir * N + ig) * N + ib
        val s = cube[o] * (256 - hi) + cube[o + one] * (hi - mid) + cube[o + two] * (mid - lo) + cube[o + NN + N + 1] * lo + HALF
        return 255 shl 24 or ((s ushr 52).toInt() and 255 shl 16) or ((s ushr 31).toInt() and 255 shl 8) or ((s ushr 10).toInt() and 255)
    }

    companion object {
        private const val N = 33
        private const val NN = N * N

        /** Rot, Grün und Blau liegen in einer Zahl nebeneinander, je 21 Stellen: 8 und 2 dahinter, dazu 8 zum Mischen. So reicht eine Multiplikation für alle drei. */
        private const val HALF = (512L shl 42) or (512L shl 21) or 512L

        /**
         * Aus HDR mit den Farben von BT.2020 wird ein normales Bild. Papierweiß (203 nit) kommt fast oben an, was heller ist, läuft weich aus statt auszubrennen.
         */
        internal fun of(glow: Glow): Toning = if (glow == Glow.HLG) hlg else pq

        private val hlg by lazy { plain(Glow.HLG) }
        private val pq by lazy { plain(Glow.PQ) }

        private fun plain(glow: Glow): Toning {
            val c = DoubleArray(3)
            return Toning(LongArray(N * NN) { i ->
                val e = doubleArrayOf(i / NN / (N - 1.0), i / N % N / (N - 1.0), i % N / (N - 1.0))
                if (glow == Glow.HLG) {
                    for (k in 0..2) e[k] = if (e[k] <= 0.5) e[k] * e[k] / 3 else (exp((e[k] - 0.55991073) / 0.17883277) + 0.28466892) / 12
                    val bright = (0.2627 * e[0] + 0.678 * e[1] + 0.0593 * e[2]).pow(0.2) * 1000 / 203
                    for (k in 0..2) e[k] *= bright
                } else for (k in 0..2) {
                    val p = e[k].pow(1 / 78.84375)
                    e[k] = (max(0.0, p - 0.8359375) / (18.8515625 - 18.6875 * p)).pow(1 / 0.1593017578125) * 10_000 / 203
                }
                c[0] = 1.6605 * e[0] - 0.5876 * e[1] - 0.0728 * e[2]
                c[1] = -0.1246 * e[0] + 1.1329 * e[1] - 0.0083 * e[2]
                c[2] = -0.0182 * e[0] - 0.1006 * e[1] + 1.1187 * e[2]
                val top = c.max()
                val fade = if (top > KNEE) (KNEE + (1 - KNEE) * (1 - exp((KNEE - top) / (1 - KNEE)))) / top else 1.0
                (0..2).fold(0L) { s, k -> (s shl 21) or ((c[k] * fade).coerceIn(0.0, 1.0).pow(1 / 2.2) * 1020).roundToInt().toLong() }
            }, 1f)
        }

        /** Ab hier läuft Helles weich aus. */
        private const val KNEE = 0.75

        /** [frames]: ein paar Bilder aus dem Film. Daraus ergibt sich EINE Einstellung für alle, auch bei [Look.AUTO]. */
        fun of(look: Look, amount: Float, frames: List<RgbImage>): Toning {
            val w = 48
            val h = 64
            // Alle Bilder klein untereinander: So zählt jedes gleich viel
            val all = if (frames.isEmpty()) RgbImage(w, h, IntArray(w * h) { 0x808080 })
            else RgbImage(w, h * frames.size, IntArray(w * h * frames.size).also { o -> frames.forEachIndexed { i, f -> f.resample(Frame.FULL, w, h).pixels.copyInto(o, i * w * h) } })
            val mood = frames.groupingBy { Look.traits(it).mood }.eachCount().maxByOrNull { it.value }?.key
            val table = Developer(look, all, w, all.height, mood = mood).table(N, amount)
            return Toning(LongArray(N * NN) { i -> (0..2).fold(0L) { s, c -> (s shl 21) or (table[3 * i + c].coerceIn(0f, 1f) * 1020).roundToInt().toLong() } }, 1f)
        }

        /** Wie weit jede Stelle heller oder dunkler werden soll, damit alle zusammenpassen: der halbe Weg zur Mitte. Eine Nachtszene bleibt Nacht. */
        fun even(light: List<Float>): List<Float> {
            if (light.size < 2) return light.map { 1f }
            val mid = light.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }.coerceIn(0.1f, 0.9f)
            return light.map { l -> sqrt(ln(l.coerceIn(0.05f, 0.95f)) / ln(mid)).coerceIn(0.82f, 1.25f) }
        }
    }
}

/** Mittlere Helligkeit, 0..1. */
internal fun brightness(img: RgbImage): Float = (img.pixels.sumOf { luma(it).toDouble() } / img.pixels.size).toFloat()
