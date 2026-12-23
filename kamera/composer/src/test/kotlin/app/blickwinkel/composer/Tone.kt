package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.hypot

// Maßstab für [Palette]: So wurden Farben bis Version 1.6 nachgeahmt, mit dem ähnlichsten fertigen Filter.

/** Der Filter, der [photo] den Farben und dem Licht von [model] am nächsten bringt, mit Stärke. */
fun lookLike(photo: RgbImage, model: RgbImage): Pair<Look, Float> {
    val small = shrink(photo)
    val want = Tone(shrink(model))
    var best = Look.AUTO to 0.9f
    var least = Float.MAX_VALUE
    for (l in Look.entries) for (amount in floatArrayOf(0.6f, 0.95f)) {
        if (l == Look.ORIGINAL && amount < 0.9f) continue
        val px = small.pixels.copyOf()
        if (l != Look.ORIGINAL) Developer(l, small, small.width, small.height).apply(px, 0, amount)
        val got = Tone(RgbImage(small.width, small.height, px))
        // Schwarz-Weiß nur, wenn auch das Vorbild keine Farbe hat
        val d = want.distance(got) + if (want.gray != got.gray) 1f else 0f
        if (d < least) {
            least = d
            best = l to amount
        }
    }
    return best
}

/** Farbstimmung in Zahlen: Helligkeitsverteilung, dazu mittlerer Farbstich und Buntheit der dunklen, mittleren und hellen Stellen. */
internal class Tone(img: RgbImage) {
    private val light = FloatArray(3)
    private val a = FloatArray(3)
    private val b = FloatArray(3)
    private val chroma = FloatArray(3)

    init {
        val lab = Array(img.pixels.size) { FloatArray(3).also { o -> Ok.fromRgb(img.pixels[it], o) } }
        lab.sortBy { it[0] }
        for (k in 0..2) {
            val part = lab.sliceArray(lab.size * k / 3 until maxOf(lab.size * (k + 1) / 3, lab.size * k / 3 + 1).coerceAtMost(lab.size))
            for (p in part) {
                light[k] += p[0] / part.size
                a[k] += p[1] / part.size
                b[k] += p[2] / part.size
                chroma[k] += hypot(p[1], p[2]) / part.size
            }
        }
    }

    val gray get() = chroma.average() < 0.012

    fun distance(o: Tone): Float {
        var d = 0f
        for (k in 0..2) d += 0.6f * abs(light[k] - o.light[k]) + 2.2f * hypot(a[k] - o.a[k], b[k] - o.b[k]) + 1.6f * abs(chroma[k] - o.chroma[k])
        return d
    }
}
