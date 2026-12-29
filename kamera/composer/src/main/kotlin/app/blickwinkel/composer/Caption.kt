package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Große Schrift, die hinter dem Motiv steht, wie auf einem Zeitschriften-Titel.
 * [cover] (Breite [w]): Was steht vor der Schrift? 0 = nichts, 1 = verdeckt sie ganz.
 */
class Caption(val w: Int, val h: Int, val cover: FloatArray, private val busy: FloatArray, private val light: FloatArray) {
    /** Mitte und Breite der Schrift, in Anteilen des Bildes. [white]: helle Schrift hebt sich dort besser ab. [hidden]: wie viel davon verdeckt ist. */
    data class Spot(val x: Float, val y: Float, val width: Float, val white: Boolean, val hidden: Float)

    /** Steht überhaupt etwas klar vor dem Hintergrund, hinter das eine Schrift passt? */
    val useful: Boolean = cover.count { it > 0.5f }.toFloat() / cover.size in 0.04f..0.85f

    /**
     * Der beste Platz für eine Schrift, die [aspect]-mal so breit wie hoch ist: möglichst groß, über ruhigem Grund,
     * und das Motiv ragt hinein, ohne dass man das Wort nicht mehr lesen kann. [letters]: Zahl der Buchstaben.
     */
    fun place(aspect: Float, letters: Int): Spot {
        val n = max(1, letters)
        // Passt nirgends etwas, etwa ein ganz kurzes Wort auf einem Panorama: so groß, dass es noch ins Bild passt
        var best = Spot(0.5f, 0.26f, minOf(0.9f, 0.4f * h * aspect / w), true, 0f)
        var top = Float.NEGATIVE_INFINITY
        for (width in floatArrayOf(0.94f, 0.84f, 0.74f, 0.62f, 0.5f, 0.4f, 0.3f, 0.2f)) {
            // Die kleinen nur für kurze Wörter auf breiten Fotos, die sonst nirgends passen
            if (width < 0.5f && top > Float.NEGATIVE_INFINITY) break
            val high = width * w / aspect / h
            if (high > 0.42f) continue
            var y = 0.05f + high / 2
            while (y <= 0.8f - high / 2) {
                for (x in if (width > 0.9f) floatArrayOf(0.5f) else floatArrayOf(0.5f, 0.04f + width / 2, 0.96f - width / 2)) {
                    val s = judge(x, y, width, high, n)
                    if (s.first > top) {
                        top = s.first
                        best = s.second
                    }
                }
                y += 0.02f
            }
        }
        return best
    }

    private fun judge(x: Float, y: Float, width: Float, high: Float, n: Int): Pair<Float, Spot> {
        val x0 = ((x - width / 2) * w).toInt().coerceIn(0, w - 1)
        val x1 = ((x + width / 2) * w).toInt().coerceIn(x0 + 1, w)
        val y0 = ((y - high / 2) * h).toInt().coerceIn(0, h - 1)
        val y1 = ((y + high / 2) * h).toInt().coerceIn(y0 + 1, h)
        val cells = FloatArray(n)
        val count = IntArray(n)
        var rough = 0f
        var lum = 0f
        var free = 0f
        var front = 0f
        var taken = 0f
        for (yy in y0 until y1 step 2) for (xx in x0 until x1 step 2) {
            val i = yy * w + xx
            val c = cover[i]
            val k = ((xx - x0) * n / (x1 - x0)).coerceAtMost(n - 1)
            cells[k] += c
            count[k]++
            rough += (1 - c) * busy[i]
            lum += (1 - c) * light[i]
            free += 1 - c
            front += c * light[i]
            taken += c
        }
        for (k in cells.indices) cells[k] /= max(1, count[k])
        val hidden = cells.average().toFloat()
        // In der Mitte darf ein Buchstabe fast verschwinden, das ergänzt man im Kopf. Anfang und Ende braucht man zum Lesen
        var lost = 0f
        for (k in cells.indices) lost += if (k == 0 || k == n - 1) 1.4f * max(0f, cells[k] - 0.25f) else 0.6f * max(0f, cells[k] - 0.7f)
        val mean = if (free > 0) lum / free else 0.5f
        // Vor dunklen Blättern verschwindet schwarze Schrift, vor einem hellen Hut weiße
        val edge = 0.7f + if (hidden > 0.02f) 0.35f * (0.5f - front / taken).coerceIn(-0.4f, 0.4f) else 0f
        val white = mean < edge
        val contrast = abs(mean - edge)
        val score = 1.6f * width + 1.2f * sqrt(high) - 3f * abs(hidden - 0.2f) - 1.5f * lost - 2.5f * (if (free > 0) rough / free else 1f) + 0.8f * min(0.4f, contrast) - 0.25f * abs(x - 0.5f)
        return score to Spot(x, y, width, white, hidden)
    }

    companion object {
        /** [small]: das fertige Bild, höchstens etwa 1300 Punkte. [matte]: Mensch, genau freigestellt (gleiche Größe), wenn es einen gibt. */
        fun of(small: RgbImage, layers: Layers, matte: FloatArray? = null): Caption {
            val w = small.width
            val h = small.height
            val near = LensBlur.refine(small, layers)
            // Die Grenze liegt in der Lücke zwischen Motiv und dem, was dahinter ist
            val cut = split(near, layers.focus.start)
            val cover = FloatArray(w * h) { i -> max(smoothstep((near[i] - cut) / 0.05f + 0.5f), matte?.get(i) ?: 0f) }
            val light = FloatArray(w * h) { luma(small.pixels[it]) }
            val busy = FloatArray(w * h) { i ->
                val x = i % w
                val y = i / w
                if (x + 2 >= w || y + 2 >= h) 0f else min(1f, 4 * (abs(light[i + 2] - light[i]) + abs(light[i + 2 * w] - light[i])))
            }
            return Caption(w, h, cover, busy, light)
        }

        /** Eine Freistellung (Breite, Höhe, Werte) auf die Größe des Bildes gebracht, passend für [of]. Ein Hauch neben dem Menschen zählt nicht, er machte die Schrift fleckig. */
        fun matte(cut: Triple<Int, Int, FloatArray>, w: Int, h: Int): FloatArray = cut.let { (cw, ch, m) ->
            FloatArray(w * h) { ((LensBlur.bilinear(m, cw, ch, (it % w + 0.5f) / w, (it / w + 0.5f) / h, 1, 0) - 0.1f) / 0.8f).coerceIn(0f, 1f) }
        }

        /** Dünnste Stelle in der Verteilung der Nähe, etwas unter dem Motiv. */
        private fun split(near: FloatArray, focus: Float): Float {
            val bins = IntArray(50)
            for (v in near) bins[(v * 50).toInt().coerceIn(0, 49)]++
            val hi = (focus * 50).toInt().coerceIn(3, 49)
            val lo = max(1, ((focus - 0.3f) * 50).toInt())
            var best = hi - 1
            for (b in hi - 1 downTo lo) if (bins[b - 1] + bins[b] + bins[min(49, b + 1)] < 0.8f * (bins[best - 1] + bins[best] + bins[min(49, best + 1)])) best = b
            return (best + 0.5f) / 50
        }

        private fun smoothstep(v: Float) = v.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

        private fun luma(p: Int) = (0.3f * (p shr 16 and 255) + 0.59f * (p shr 8 and 255) + 0.11f * (p and 255)) / 255
    }
}
