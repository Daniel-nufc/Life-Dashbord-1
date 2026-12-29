package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Ein Foto als mehrere Seiten zum Wischen auf Instagram. Alle Seiten sind 3:4 und gleich groß: So hoch zeigt Instagram sie ganz, und so nimmt die Kamera auf. */
object Carousel {
    const val PAGE = 3f / 4
    const val MOST = 4

    /** Wie viele Seiten ein [w] × [h] großes Foto hergibt, ohne dass zu viel wegfällt. */
    fun pages(w: Int, h: Int): Int = (2..MOST).maxBy { n -> kept(w, h, n) - 0.02f * n }

    private fun kept(w: Int, h: Int, n: Int): Float = (w.toFloat() / h).let { r -> min(r / (n * PAGE), n * PAGE / r) }

    /**
     * Nahtlos: ein breiter Streifen, in [n] Seiten geschnitten. Er zeigt möglichst viel von dem, was wichtig ist ([keep]),
     * und keine Naht geht mitten durch ein Motiv. [shift] verschiebt ihn von Hand, -1..1.
     */
    fun strip(w: Int, h: Int, n: Int, keep: List<Frame> = emptyList(), shift: Float? = null): Frame {
        val r = n * PAGE * h / w
        val fw = min(1f, r)
        val fh = min(1f, 1 / r)
        fun at(s: Float) = Frame((1 - fw) * (s + 1) / 2, (1 - fh) * (s + 1) / 2, fw, fh)
        if (shift != null) return at(shift.coerceIn(-1f, 1f))
        return (-20..20).map { it / 20f }.minBy { s ->
            val f = at(s)
            var cost = 0.15f * abs(s)
            for (k in keep) {
                val ix = max(0f, min(f.right, k.right) - max(f.left, k.left))
                val iy = max(0f, min(f.bottom, k.bottom) - max(f.top, k.top))
                cost += 3 * (1 - ix * iy / max(1e-6f, k.area))
                for (i in 1 until n) {
                    val seam = f.left + f.width * i / n
                    // In der Mitte des Motivs am schlimmsten, am Rand egal
                    cost += 2 * max(0f, 1 - abs(seam - k.centerX) / (k.width / 2 + 1e-6f))
                }
            }
            cost
        }.let(::at)
    }

    fun cut(strip: Frame, n: Int): List<Frame> = List(n) { i -> Frame(strip.left + strip.width * i / n, strip.top, strip.width / n, strip.height) }

    /** Näher ran: drei Seiten vom ganzen Foto bis zu [target], jede ein Stück dichter dran. */
    fun closer(w: Int, h: Int, target: Frame): List<Frame> {
        val whole = Collage.cover(w, h, PAGE, target.centerX, target.centerY)
        // Um den Fund herum, im Format der Seiten; kleiner als ein Viertel wird unscharf
        val size = max(0.25f, max(target.width / whole.width, target.height / whole.height)).coerceAtMost(1f)
        fun around(cx: Float, cy: Float, k: Float) = Frame(
            (cx - whole.width * k / 2).coerceIn(0f, 1 - whole.width * k), (cy - whole.height * k / 2).coerceIn(0f, 1 - whole.height * k), whole.width * k, whole.height * k,
        )
        val near = around(target.centerX, target.centerY, size)
        return listOf(whole, around((whole.centerX + near.centerX) / 2, (whole.centerY + near.centerY) / 2, kotlin.math.sqrt(size)), near)
    }
}
