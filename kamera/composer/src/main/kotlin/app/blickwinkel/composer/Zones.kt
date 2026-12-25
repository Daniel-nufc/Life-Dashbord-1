package app.blickwinkel.composer

import kotlin.math.roundToInt

/** Ein Teil des Fotos, für den es eigene Regler gibt. */
enum class Zone(val title: String) { SUBJECT("Motiv"), BACK("Hintergrund"), SKY("Himmel") }

/**
 * Eigene Regler für Motiv, Hintergrund und Himmel. Jeder Bereich rechnet mit demselben [Retoucher] wie das ganze Foto,
 * danach entscheidet eine weiche Maske, wie viel davon zu sehen ist.
 * [small]: kleine Fassung des ganzen Fotos, [layers] passt genau dazu.
 */
class ZoneRetoucher(tunes: Map<Zone, Tune>, small: RgbImage, layers: Layers, private val width: Int, private val height: Int, side: Int = maxOf(width, height)) {
    private val sw = small.width
    private val sh = small.height
    /** Für das Licht im Großen genügt wie beim ganzen Foto eine sehr kleine Fassung, nur die Maske braucht die genauen Kanten. */
    private val tiny = (256f / maxOf(sw, sh)).let { k -> if (k >= 1f) small else small.resample(Frame.FULL, (sw * k).roundToInt().coerceAtLeast(8), (sh * k).roundToInt().coerceAtLeast(8)) }
    private val parts = tunes.filter { !it.value.neutral }.toSortedMap().mapNotNull { (z, t) -> mask(z, small, layers)?.let { it to Retoucher(t, tiny, width, height, side) } }

    /** Bearbeitet die Zeilen ab [firstRow] direkt im Feld (0xAARRGGBB). */
    fun apply(px: IntArray, firstRow: Int) {
        for ((mask, r) in parts) {
            val new = px.copyOf()
            r.apply(new, firstRow)
            for (i in px.indices) {
                val a = LensBlur.bilinear(mask, sw, sh, (i % width + 0.5f) / width, (firstRow + i / width + 0.5f) / height, 1, 0)
                if (a <= 0.003f) continue
                val p = px[i]
                val q = new[i]
                var out = p and 0xFF000000.toInt()
                for (shift in intArrayOf(16, 8, 0)) {
                    val c = p shr shift and 255
                    out = out or ((c + ((q shr shift and 255) - c) * a).roundToInt() shl shift)
                }
                px[i] = out
            }
        }
    }

    companion object {
        /** Weniger als das lohnt keinen eigenen Regler. */
        private const val LEAST = 0.03f

        /** Welche Bereiche gibt es in diesem Foto? Leer, solange nichts erkannt ist. */
        fun of(layers: Layers): List<Zone> {
            val motif = Splash.useful(layers)
            val sky = layers.sky?.let { s -> s.average() } ?: 0.0
            return listOfNotNull(Zone.SUBJECT.takeIf { motif }, Zone.BACK.takeIf { motif }, Zone.SKY.takeIf { sky > LEAST })
        }

        /** 1 = gehört dazu, sauber an den Kanten im Foto entlang; null = weiß man bei diesem Foto nicht. */
        internal fun mask(zone: Zone, small: RgbImage, layers: Layers): FloatArray? {
            val subject = if (layers.subject == null) null else Splash.mask(small, layers)
            return when (zone) {
                Zone.SUBJECT -> subject
                Zone.BACK -> subject?.let { m -> FloatArray(m.size) { 1 - m[it] } }
                Zone.SKY -> layers.sky?.let { s ->
                    // Wer vor dem Himmel steht, gehört nicht zum Himmel, auch wenn die grobe Karte ihn streift
                    val m = LensBlur.refine(small, Layers(layers.w, layers.h, s, 0f..1f))
                    FloatArray(m.size) { smooth((m[it] - 0.25f) / 0.5f) * (1 - (subject?.get(it) ?: 0f)) }
                }
            }
        }
    }
}
