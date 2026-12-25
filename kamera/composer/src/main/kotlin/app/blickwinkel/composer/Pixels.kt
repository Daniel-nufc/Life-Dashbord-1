package app.blickwinkel.composer

import kotlin.math.max
import kotlin.math.min

/** Glatte Helligkeitskarte eines kleinen Bilds (geführter Filter: läuft an Kanten nicht aus). */
internal class LightMap(small: RgbImage) {
    private val w = small.width
    private val h = small.height
    val light = FloatArray(small.pixels.size) { luma(small.pixels[it]) }
    val slope: FloatArray
    val offset: FloatArray

    /** Schein um helle Stellen. */
    val shine: FloatArray

    init {
        val y = light
        val r = max(2, max(w, h) / 20)
        val m = box(y, r)
        val v = box(FloatArray(y.size) { y[it] * y[it] }, r)
        val a = FloatArray(y.size) { val q = v[it] - m[it] * m[it]; q / (q + 0.006f) }
        slope = box(a, r)
        offset = box(FloatArray(y.size) { m[it] * (1 - a[it]) }, r)
        var g = FloatArray(y.size) { max(0f, y[it] - 0.70f) / 0.30f }
        repeat(2) { g = box(g, max(2, max(w, h) / 26)) }
        shine = g
    }

    fun box(src: FloatArray, r: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f
            for (k in -r..r) s += src[y * w + (x + k).coerceIn(0, w - 1)]
            tmp[y * w + x] = s / (2 * r + 1)
        }
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f
            for (k in -r..r) s += tmp[(y + k).coerceIn(0, h - 1) * w + x]
            out[y * w + x] = s / (2 * r + 1)
        }
        return out
    }
}

/** Farbtabelle mit 33×33×33 Stützstellen; [colour] verändert eine Farbe in OkLab. */
internal class Cube(colour: (FloatArray) -> Unit) {
    val v = FloatArray(N * N * N * 3)

    init {
        val lab = FloatArray(3)
        val rgb = FloatArray(3)
        for (ri in 0 until N) for (gi in 0 until N) for (bi in 0 until N) {
            Ok.fromSrgb(ri / (N - 1f), gi / (N - 1f), bi / (N - 1f), lab)
            colour(lab)
            // Nicht darstellbare Farben behutsam entsättigen statt hart abschneiden
            var a = lab[1]
            var b = lab[2]
            var tries = 0
            while (!Ok.toSrgb(lab[0], a, b, rgb) && tries++ < 24) {
                a *= 0.94f
                b *= 0.94f
            }
            rgb.copyInto(v, ((ri * N + gi) * N + bi) * 3)
        }
    }

    fun at(r: Float, g: Float, b: Float, out: FloatArray) {
        val pr = r.coerceIn(0f, 1f) * (N - 1)
        val pg = g.coerceIn(0f, 1f) * (N - 1)
        val pb = b.coerceIn(0f, 1f) * (N - 1)
        val ir = min(pr.toInt(), N - 2)
        val ig = min(pg.toInt(), N - 2)
        val ib = min(pb.toInt(), N - 2)
        val dr = pr - ir
        val dg = pg - ig
        val db = pb - ib
        val o = ((ir * N + ig) * N + ib) * 3
        for (c in 0..2) {
            val e0 = v[o + c] + (v[o + c + 3] - v[o + c]) * db
            val o1 = o + N * 3 + c
            val e1 = v[o1] + (v[o1 + 3] - v[o1]) * db
            val o2 = o + N * N * 3 + c
            val e2 = v[o2] + (v[o2 + 3] - v[o2]) * db
            val o3 = o2 + N * 3
            val e3 = v[o3] + (v[o3 + 3] - v[o3]) * db
            val c0 = e0 + (e1 - e0) * dg
            val c1 = e2 + (e3 - e2) * dg
            out[c] = c0 + (c1 - c0) * dr
        }
    }

    private companion object {
        const val N = 33
    }
}

internal fun byte(v: Float) = (v * 255f + 0.5f).toInt().coerceIn(0, 255)

internal fun smooth(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** Körnung für ein Bild, dessen Korn [size] Punkte groß ist: In der Vorschau und im großen Foto sieht sie dadurch gleich aus. */
internal fun grain(x: Int, y: Int, size: Float): Float {
    if (size <= 1.01f) return grain(x, y)
    val u = x / size
    val v = y / size
    val x0 = u.toInt()
    val y0 = v.toInt()
    val fx = u - x0
    val fy = v - y0
    val top = grain(x0, y0) * (1 - fx) + grain(x0 + 1, y0) * fx
    val low = grain(x0, y0 + 1) * (1 - fx) + grain(x0 + 1, y0 + 1) * fx
    // Mischen macht das Korn blasser, das wird hier ausgeglichen
    return (top * (1 - fy) + low * fy) * 1.5f
}

/** Korngröße für ein Bild, das ohne Zuschnitt diese lange Seite hätte: Die Vorschau hat 1600 Punkte, dort ist ein Korn genau einer. */
internal fun grainSize(side: Int) = max(1f, side / 1600f)

/** Gleichmäßiges Pseudo-Rauschen -1..1, für jeden Bildpunkt fest. */
internal fun grain(x: Int, y: Int): Float {
    var h = x * 374761393 + y * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    h = h xor (h ushr 16)
    return ((h and 0xFFFF) - (h ushr 16 and 0xFFFF)) / 65536f
}

internal fun luma(p: Int) = (0.30f * (p shr 16 and 255) + 0.59f * (p shr 8 and 255) + 0.11f * (p and 255)) / 255f
