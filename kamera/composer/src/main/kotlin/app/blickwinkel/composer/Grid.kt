package app.blickwinkel.composer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Hilfslinien im Sucher. Jede Linie ist ein Zug aus Punkten in Anteilen des Bildes (0..1, y nach unten). */
enum class Grid(val title: String, val short: String = title) {
    GOLDEN("Goldener Schnitt", "Golden"), SPIRAL("Goldene Spirale", "Spirale"), DIAGONALS("Diagonalen"), THIRDS("Drittel"), OFF("Linien aus", "Aus");

    fun next() = entries[(ordinal + 1) % entries.size]

    /**
     * [aspect]: Breite durch Höhe des Bildes. [heart]: wo das Motiv sitzt; die Spirale dreht sich so, dass sie dort endet.
     */
    fun lines(aspect: Float = 0.75f, heart: Pair<Float, Float>? = null): List<List<Pair<Float, Float>>> = when (this) {
        OFF -> emptyList()
        THIRDS -> cross(1 / 3f)
        GOLDEN -> cross(GOLD)
        DIAGONALS -> {
            // Dynamische Symmetrie: beide Diagonalen und von jeder Ecke die Senkrechte darauf bis zum gegenüberliegenden Rand
            val d = min(aspect * aspect, 1 / (aspect * aspect))
            val corners = if (aspect <= 1) listOf(
                (0f to 0f) to (1f to d), (1f to 0f) to (0f to d), (0f to 1f) to (1f to 1 - d), (1f to 1f) to (0f to 1 - d),
            ) else listOf(
                (0f to 0f) to (d to 1f), (0f to 1f) to (d to 0f), (1f to 0f) to (1 - d to 1f), (1f to 1f) to (1 - d to 0f),
            )
            listOf(listOf(0f to 0f, 1f to 1f), listOf(1f to 0f, 0f to 1f)) + corners.map { (a, b) -> listOf(a, b) }
        }
        SPIRAL -> {
            val base = SPIRAL_POINTS
            val (hx, hy) = heart ?: (1f to 1f)
            // Vier Spiegelungen, die mit dem Auge am nächsten am Motiv
            val best = listOf(false to false, true to false, false to true, true to true).minBy { (x, y) ->
                val (ex, ey) = base.last()
                hypot((if (x) 1 - ex else ex) - hx, (if (y) 1 - ey else ey) - hy)
            }
            listOf(base.map { (x, y) -> (if (best.first) 1 - x else x) to (if (best.second) 1 - y else y) })
        }
    }

    private fun cross(a: Float) = listOf(a, 1 - a).flatMap { listOf(listOf(it to 0f, it to 1f), listOf(0f to it, 1f to it)) }

    companion object {
        /** Kürzerer Teil beim Goldenen Schnitt. */
        const val GOLD = 0.382f

        /** Viertelkreise in immer kleineren Quadraten, danach auf 0..1 gestreckt. */
        private val SPIRAL_POINTS: List<Pair<Float, Float>> = buildList {
            val phi = (1 + sqrt(5f)) / 2
            var x = 0f
            var y = 0f
            var w = 1f
            var h = phi
            for (k in 0 until 8) {
                val s = min(w, h)
                // Quadrat oben, rechts, unten, links wegnehmen; Mittelpunkt des Bogens und Startwinkel gehören dazu
                val (cx, cy) = when (k % 4) {
                    0 -> x to y + s
                    1 -> x + w - s to y
                    2 -> x + s to y + h - s
                    else -> x + s to y + s
                }
                val start = -PI / 2 + k * PI / 2
                for (i in (if (k == 0) 0 else 1)..12) {
                    val a = start + i / 12.0 * PI / 2
                    add((cx + s * cos(a).toFloat()) to (cy + s * sin(a).toFloat()) / phi)
                }
                when (k % 4) {
                    0 -> { y += s; h -= s }
                    1 -> w -= s
                    2 -> h -= s
                    else -> { x += s; w -= s }
                }
            }
        }.map { (x, y) -> x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f) }
    }
}
