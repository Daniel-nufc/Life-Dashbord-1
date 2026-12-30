package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Farbstimmung eines Fotos: Mittelwert und Streuung von Helligkeit und Farbe in OkLab. Damit wird aus jedem Bild ein Filter.
 * [mean]: 3 Werte, [spread]: Kovarianz als 3 × 3, zeilenweise.
 */
class Palette(val mean: FloatArray, val spread: FloatArray) {
    /** Schwarz-Weiß-Bild. */
    val gray get() = abs(mean[1]) + abs(mean[2]) + sqrt(max(0f, spread[4])) + sqrt(max(0f, spread[8])) < 0.016f

    /**
     * Wie viel davon auf ein Porträt passt, 0..1: Bei buntem Licht oder einem roten Pulli füllt eine Farbe das ganze Vorbild. In voller Stärke
     * wäre dann auch eine weiße Wand rosa.
     */
    val gentle get() = if (gray) 1f else (CALM / hypot(mean[1], mean[2])).coerceIn(0.4f, 1f)

    fun encode() = (mean + spread).joinToString(",")

    override fun equals(other: Any?) = other is Palette && mean.contentEquals(other.mean) && spread.contentEquals(other.spread)
    override fun hashCode() = 31 * mean.contentHashCode() + spread.contentHashCode()

    companion object {
        private const val CALM = 0.03f

        fun decode(s: String?): Palette? {
            val v = s?.split(',')?.map { it.toFloatOrNull()?.takeIf(Float::isFinite) ?: return null }?.takeIf { it.size == 12 } ?: return null
            return Palette(v.take(3).toFloatArray(), v.drop(3).toFloatArray())
        }

        /** Bei Bildschirmfotos zählt nur das Bild darin, nicht die weißen oder schwarzen Ränder und Leisten der App. */
        fun of(photo: RgbImage): Palette = measure(shrink(photo).withoutBars())

        internal fun measure(img: RgbImage): Palette {
            val m = DoubleArray(3)
            val s = DoubleArray(9)
            val lab = FloatArray(3)
            for (p in img.pixels) {
                Ok.fromRgb(p, lab)
                for (i in 0..2) {
                    m[i] += lab[i].toDouble()
                    for (j in 0..2) s[3 * i + j] += lab[i].toDouble() * lab[j]
                }
            }
            val n = img.pixels.size.toDouble()
            for (i in 0..2) m[i] /= n
            return Palette(FloatArray(3) { m[it].toFloat() }, FloatArray(9) { (s[it] / n - m[it / 3] * m[it % 3]).toFloat() })
        }
    }
}

internal fun shrink(img: RgbImage): RgbImage {
    val k = 110f / maxOf(img.width, img.height)
    return img.resample(Frame.FULL, maxOf(1, Math.round(img.width * k)), maxOf(1, Math.round(img.height * k)))
}

/** Lässt Zeilen und Spalten weg, die fast nur aus reinem Weiß oder Schwarz bestehen. */
private fun RgbImage.withoutBars(): RgbImage {
    fun bare(p: Int) = maxOf(p shr 16 and 255, p shr 8 and 255, p and 255).let { hi -> hi < 26 || minOf(p shr 16 and 255, p shr 8 and 255, p and 255) > 244 }
    val rows = (0 until height).filter { y -> (0 until width).count { bare(pixels[y * width + it]) } < 0.8f * width }
    val columns = (0 until width).filter { x -> rows.count { bare(pixels[it * width + x]) } < 0.8f * rows.size }
    // Ein Schneefeld oder Nachtfoto ist selbst so
    if (rows.size * columns.size < 0.2f * pixels.size) return this
    return RgbImage(columns.size, rows.size, IntArray(rows.size * columns.size) { pixels[rows[it / columns.size] * width + columns[it % columns.size]] })
}

/**
 * Die sanfteste lineare Umfärbung, nach der [from] dieselbe Farbstreuung hat wie [to] (Monge-Kantorowitsch, nach
 * Pitié und Kokaram 2007): T = A^-½ (A^½ B A^½)^½ A^-½. Begrenzt, damit fremde Motive nicht grell oder grau werden.
 */
internal class Recolour(private val from: Palette, private val to: Palette) {
    val gray get() = to.gray
    private val t: Array<DoubleArray>

    init {
        val a = matrix(from.spread)
        val b = matrix(to.spread)
        val half = apply(a) { sqrt(it) }
        val back = apply(a) { 1 / sqrt(it) }
        val mid = apply(times(times(half, b), half)) { sqrt(it) }
        t = apply(times(times(back, mid), back)) { it.coerceIn(LEAST, MOST) }
    }

    fun colour(lab: FloatArray) {
        val x = lab[0] - from.mean[0]
        val y = lab[1] - from.mean[1]
        val z = lab[2] - from.mean[2]
        fun row(i: Int) = (t[i][0] * x + t[i][1] * y + t[i][2] * z).toFloat()
        // Die Helligkeit nur zum Teil mitnehmen: Ein Tagfoto soll nicht zur Nacht werden
        lab[0] = soft(from.mean[0] + LIGHT * (to.mean[0] - from.mean[0]) + row(0))
        lab[1] = if (to.gray) 0f else to.mean[1] + row(1)
        lab[2] = if (to.gray) 0f else to.mean[2] + row(2)
    }

    /** Läuft vor ganz Weiß und ganz Schwarz weich aus, statt Zeichnung abzuschneiden. */
    private fun soft(l: Float) = when {
        l > 0.86f -> 0.86f + 0.135f * tanh((l - 0.86f) / 0.135f)
        l < 0.14f -> 0.14f - 0.14f * tanh((0.14f - l) / 0.14f)
        else -> l
    }

    private fun matrix(v: FloatArray) = Array(3) { i -> DoubleArray(3) { j -> v[3 * i + j] + if (i == j) 2e-5 else 0.0 } }

    private fun times(a: Array<DoubleArray>, b: Array<DoubleArray>) = Array(3) { i -> DoubleArray(3) { j -> (0..2).sumOf { a[i][it] * b[it][j] } } }

    /** Wendet [f] auf die Eigenwerte einer symmetrischen Matrix an (Jacobi-Verfahren). */
    private fun apply(m: Array<DoubleArray>, f: (Double) -> Double): Array<DoubleArray> {
        val a = Array(3) { i -> DoubleArray(3) { j -> (m[i][j] + m[j][i]) / 2 } }
        val v = Array(3) { i -> DoubleArray(3) { j -> if (i == j) 1.0 else 0.0 } }
        repeat(12) {
            for ((p, q) in listOf(0 to 1, 0 to 2, 1 to 2)) {
                if (abs(a[p][q]) < 1e-15) continue
                val h = (a[q][q] - a[p][p]) / (2 * a[p][q])
                val t = (if (h >= 0) 1 else -1) / (abs(h) + sqrt(h * h + 1))
                val c = 1 / sqrt(t * t + 1)
                val s = t * c
                for (k in 0..2) { val x = a[k][p]; val y = a[k][q]; a[k][p] = c * x - s * y; a[k][q] = s * x + c * y }
                for (k in 0..2) { val x = a[p][k]; val y = a[q][k]; a[p][k] = c * x - s * y; a[q][k] = s * x + c * y }
                for (k in 0..2) { val x = v[k][p]; val y = v[k][q]; v[k][p] = c * x - s * y; v[k][q] = s * x + c * y }
            }
        }
        val e = DoubleArray(3) { f(max(a[it][it], 1e-14)) }
        return Array(3) { i -> DoubleArray(3) { j -> (0..2).sumOf { v[i][it] * e[it] * v[j][it] } } }
    }

    private companion object {
        const val LEAST = 0.55
        const val MOST = 1.7
        const val LIGHT = 0.6f
    }
}
