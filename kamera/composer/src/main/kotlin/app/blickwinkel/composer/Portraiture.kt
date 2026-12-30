package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Unschärfe bei Porträts: Eine Person bleibt ganz scharf, auch die Hand, die weit vor dem Gesicht ist. Nach der Entfernung allein
 * verschwimmt sie sonst, und beim Blick über die Schulter sogar das Gesicht.
 *
 * Dafür rückt die Tiefenkarte an die freigestellte Person heran: Was zu ihr gehört, liegt im Bereich der Schärfe, was knapp neben ihr
 * liegt und nur vom Verwaschen der Karte so nah aussieht, bekommt die Entfernung von dem, was dahinter ist.
 */
internal object Portraiture {
    /** So viel vom Bild muss eine Person füllen; sonst ist es kein Porträt, und das Freistellen wird unsicher. */
    const val LEAST = 0.08

    /** [matte]: die freigestellte Person, [seen]: wo die Aufteilung in Flächen Menschen sieht, [seen] im Raster von [l]. Null = passt nicht zusammen. */
    fun of(img: RgbImage, l: Layers, matte: Matte, seen: FloatArray): Layers? {
        val person = spread(matte, l.w, l.h)
        val all = person.sum()
        var both = 0f
        for (i in person.indices) both += min(person[i], seen[i])
        val seenAll = seen.sum()
        // Beide Netze müssen etwa dasselbe für die Person halten. Oder die Flächen zeigen mehr, etwa jemanden dahinter; freigestellt wird nur die eine
        val same = both >= (all + seenAll - both) * SAME
        val within = both >= all * WITHIN && all >= seenAll * MOST_OF
        if (all < person.size * LEAST || !same && !within) return null
        val size = max(l.w, l.h)
        // Der Rand der Karte ist verwaschen, für die Entfernung zählt nur das Innere
        val inner = LensBlur.widen(FloatArray(person.size) { 1 - person[it] }, l.w, l.h, max(1, size / 80))
        val depths = l.near.indices.filter { inner[it] < 0.1f }.map { l.near[it] }.sorted()
        if (depths.size < person.size * LEAST / 2) return null
        val around = LensBlur.widen(person, l.w, l.h, max(1, size / 60))
        val own = depths[(depths.size * 0.05f).toInt()]
        // Steht jemand daneben und nur ein Stück weiter hinten, gehört er dazu; wer weit weg vorbeiläuft, nicht
        val others = l.near.indices.filter { seen[it] > 0.5f && around[it] < 0.02f }.map { l.near[it] }.sorted()
        val beside = if (others.size > seenAll * OTHERS) others[others.size / 10].takeIf { others[others.size / 2] > own - NEXT_TO && it < own }?.coerceAtLeast(own - NEXT_TO) else null
        val focus = (beside ?: own)..depths[(depths.size * 0.98f).toInt().coerceAtMost(depths.lastIndex)]
        val back = behind(l.near, around, l.w, l.h)
        val near = FloatArray(l.near.size) { i ->
            val n = l.near[i]
            val on = n.coerceIn(focus.start, focus.endInclusive)
            // Was vor der Person steht, bleibt davor
            val off = if (around[i] > 0.5f && n < focus.endInclusive) min(n, back[i]) else n
            off + (on - off) * person[i]
        }
        val rest = near.indices.filter { around[it] < 0.5f }
        val far = rest.count { near[it] < focus.start - 0.18f }
        val clear = rest.size > near.size * 0.15f && far > rest.size * 0.5f && unrest(img, around, l) > UNREST
        return Layers(l.w, l.h, near, focus, clear, subject = l.subject, sky = l.sky, person = matte)
    }

    /**
     * Die Tiefenkarte so fein wie [img]. Am Rand der Person entscheidet allein [matte]: Bliebe daneben ein Streifen Hintergrund scharf,
     * stünde ein heller Saum um die Haare.
     */
    fun fine(img: RgbImage, l: Layers, matte: Matte): FloatArray {
        val w = img.width
        val h = img.height
        val on = spread(matte, w, h)
        val coarse = spread(matte, l.w, l.h)
        val around = LensBlur.widen(coarse, l.w, l.h, max(1, max(l.w, l.h) / 60))
        val back = behind(l.near, around, l.w, l.h)
        val off = LensBlur.refine(img, Layers(l.w, l.h, FloatArray(back.size) { if (around[it] > 0.02f) back[it] else l.near[it] }, l.focus))
        val start = l.focus.start
        return FloatArray(w * h) { i ->
            if (on[i] < 0.01f) off[i] else {
                val near = LensBlur.bilinear(l.near, l.w, l.h, (i % w + 0.5f) / w, (i / w + 0.5f) / h, 1, 0).coerceAtLeast(start)
                // Die äußersten Punkte gelten als so weit weg wie die Person im Ganzen, sonst wäre die Kante bei einer nahen Hand eine andere als am Kopf
                val edge = start + (near - start) * smooth((on[i] - 0.9f) / 0.1f)
                off[i] + (edge - off[i]) * smooth((on[i] - OUTSIDE) / (INSIDE - OUTSIDE))
            }
        }
    }

    /** Wie viel sich im Hintergrund tut, den die Unschärfe beruhigen könnte. Vor einer glatten Wand sähe man keinen Unterschied. */
    internal fun unrest(img: RgbImage, around: FloatArray, l: Layers): Float {
        val light = FloatArray(img.pixels.size) { luma(img.pixels[it]) }
        val calm = LensBlur.box(light, img.width, img.height, max(2, max(img.width, img.height) / 45))
        var sum = 0f
        var n = 0
        for (i in light.indices) {
            val x = i % img.width * l.w / img.width
            val y = i / img.width * l.h / img.height
            if (around[y * l.w + x] > 0.02f) continue
            sum += abs(light[i] - calm[i])
            n++
        }
        return if (n == 0) 0f else (sum / n)
    }

    private fun spread(m: Matte, w: Int, h: Int) = FloatArray(w * h) { i -> LensBlur.bilinear(m.on, m.w, m.h, (i % w + 0.5f) / w, (i / w + 0.5f) / h, 1, 0) }

    /** Die Entfernung dessen, was hinter der Person und ihrem Saum [around] liegt: aus der Umgebung nach innen fortgesetzt, Schritt für Schritt weiter. */
    private fun behind(near: FloatArray, around: FloatArray, w: Int, h: Int): FloatArray {
        val out = near.copyOf()
        val known = BooleanArray(around.size) { around[it] <= 0.02f }
        var r = max(2, max(w, h) / 30)
        while (r < max(w, h) && known.any { !it }) {
            val on = FloatArray(around.size) { if (known[it]) 1f else 0f }
            val sum = LensBlur.box(FloatArray(around.size) { out[it] * on[it] }, w, h, r)
            val n = LensBlur.box(on, w, h, r)
            for (i in out.indices) if (!known[i] && n[i] > 0.01f) {
                out[i] = sum[i] / n[i]
                known[i] = true
            }
            r *= 2
        }
        return out
    }

    /** Bis hier ist der weiche Rand noch Hintergrund, ab dort schon ganz Person. */
    private const val OUTSIDE = 0.3f
    private const val INSIDE = 0.9f
    /** Glatte Wände liegen unter 0,01, alles mit Fenstern, Bäumen oder Straße darüber. */
    private const val UNREST = 0.015f
    private const val SAME = 0.7f
    /** Ab diesem Teil der Menschenfläche zählt, was neben der freigestellten Person steht. */
    private const val OTHERS = 0.2f
    private const val NEXT_TO = 0.2f
    private const val WITHIN = 0.85f
    private const val MOST_OF = 0.4f
}
