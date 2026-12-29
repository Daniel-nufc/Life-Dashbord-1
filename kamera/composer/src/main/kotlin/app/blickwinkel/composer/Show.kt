package app.blickwinkel.composer

/**
 * Drehbuch für ein Video aus mehreren Fotos: Jedes bleibt [hold] Sekunden, fährt dabei ganz langsam heran oder zurück
 * und geht weich ins nächste über. [fade]: wie lange das dauert, 0 = harter Schnitt.
 */
class Show(private val count: Int, private val hold: Float, private val fade: Float = FADE) {
    val seconds = count * hold + END

    /** Ein Foto in einem Augenblick; [zoom] = 1 füllt das Bild genau. */
    class Layer(val index: Int, val alpha: Float, val zoom: Float)

    /** Was zum Zeitpunkt [t] zu sehen ist, das Unterste zuerst. */
    fun at(t: Float): List<Layer> {
        val now = (t / hold).toInt().coerceIn(0, count - 1)
        val since = t - now * hold
        val fresh = if (now == 0 || fade <= 0f) 1f else ease(since / fade)
        return buildList {
            if (fresh < 1f) add(Layer(now - 1, 1f, zoom(now - 1, since + hold)))
            add(Layer(now, fresh, zoom(now, since)))
        }
    }

    /** Abwechselnd heran und zurück, sonst wirkt es wie ein Automat. */
    private fun zoom(i: Int, since: Float): Float {
        val p = (since / (hold + fade)).coerceIn(0f, 1f)
        return 1 + MOVE * if (i % 2 == 0) p else 1 - p
    }

    private fun ease(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

    companion object {
        const val MOST = 10
        const val FADE = 0.4f
        const val MOVE = 0.08f
        private const val END = 0.4f
    }
}
