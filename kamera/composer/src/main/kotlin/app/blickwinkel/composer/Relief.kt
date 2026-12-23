package app.blickwinkel.composer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Ein Foto bewegt sich, als stünde man davor und würde sich leicht hin- und herneigen: Nahes wandert weiter als Fernes.
 * Dafür liegt ein Netz über dem Foto, dessen Knoten sich je nach Nähe verschieben. Das Motiv bleibt dabei fast stehen.
 */
class Relief(layers: Layers) {
    /** Abstand jedes Knotens vom Motiv, nach vorn positiv. */
    private val away: FloatArray

    /** So viel größer muss das Foto liegen, damit beim Schwenk nie ein leerer Rand zu sehen ist. */
    private val room: Float

    init {
        val near = FloatArray((COLS + 1) * (ROWS + 1)) { i ->
            val x = ((i % (COLS + 1)) / COLS.toFloat() * layers.w).toInt().coerceIn(0, layers.w - 1)
            val y = ((i / (COLS + 1)) / ROWS.toFloat() * layers.h).toInt().coerceIn(0, layers.h - 1)
            layers.near[y * layers.w + x]
        }
        // Erst das Nahe etwas breiter machen, dann glätten: So verzieht sich der Hintergrund daneben und nicht der Mensch
        val soft = blur(blur(spread(spread(near))))
        val pivot = (layers.focus.start + layers.focus.endInclusive) / 2
        away = FloatArray(soft.size) { (soft[it] - pivot).coerceIn(-MOST, MOST) }
        val far = away.maxOf { abs(it) }
        room = 1 + 2 * (SWING + LEAN) * far + DOLLY * far + 0.005f
    }

    /** Lage aller Knoten zur Zeit [u] (0..1, am Ende wieder wie am Anfang) in Anteilen des Fotos: x, y, x, y … zeilenweise. */
    fun at(u: Float): FloatArray {
        val side = sin(2 * PI * u).toFloat()
        val up = sin(4 * PI * u).toFloat()
        val closer = (1 - cos(2 * PI * u).toFloat()) / 2
        val out = FloatArray(away.size * 2)
        for (i in away.indices) {
            val x = (i % (COLS + 1)) / COLS.toFloat() - 0.5f
            val y = (i / (COLS + 1)) / ROWS.toFloat() - 0.5f
            val scale = room + DOLLY * closer * away[i]
            out[2 * i] = 0.5f + x * scale + SWING * side * away[i]
            out[2 * i + 1] = 0.5f + y * scale + LEAN * up * away[i]
        }
        return out
    }

    private fun spread(v: FloatArray) = around(v) { a -> a.max() }
    private fun blur(v: FloatArray) = around(v) { a -> a.average().toFloat() }

    private fun around(v: FloatArray, of: (List<Float>) -> Float) = FloatArray(v.size) { i ->
        val x = i % (COLS + 1)
        val y = i / (COLS + 1)
        of(buildList { for (yy in max(0, y - 1)..min(ROWS, y + 1)) for (xx in max(0, x - 1)..min(COLS, x + 1)) add(v[yy * (COLS + 1) + xx]) })
    }

    companion object {
        const val COLS = 48
        const val ROWS = 64
        private const val SWING = 0.035f
        private const val LEAN = 0.008f
        private const val DOLLY = 0.05f
        private const val MOST = 0.7f
    }
}
