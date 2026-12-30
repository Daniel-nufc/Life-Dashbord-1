package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Ein starkes Einzelbild: wann im Video, welcher Ausschnitt daraus und wie gut, 0..1 wie bei [Composer.treasure]. */
class Moment(val second: Float, val proposal: Proposal, val worth: Float)

/** Ein Video zum Nachschlagen. [at]: das Bild zu dieser Sekunde, die lange Seite höchstens [side] Punkte; null = nicht lesbar. */
interface Footage {
    val seconds: Float
    val side: Int
    fun at(second: Float, side: Int): RgbImage?

    /** Dasselbe Bild so gerade gerückt, wie es später als Foto steht. */
    fun straight(second: Float, side: Int): RgbImage? = at(second, side)
}

/**
 * Sucht in einem Video die Einzelbilder, die man auch als Foto posten würde. In vier Schritten, vom Billigen zum Teuren:
 * überall kurz hinsehen, je Abschnitt das schärfste Bild nehmen, davon die schönsten auswählen, dort genau suchen.
 */
class Moments(private val composer: Composer, private val faces: ((RgbImage) -> List<Face>)?) {
    /** [step] meldet den Fortschritt, 0..1, und darf mit einer Ausnahme abbrechen. [least]: Schwächeres kommt nie heraus, auch wenn dann nichts bleibt. */
    fun find(film: Footage, most: Int = MOST, least: Float = LEAST, step: (Float) -> Unit = {}): List<Moment> {
        val times = looks(film.seconds)
        val seen = times.mapIndexedNotNull { i, t ->
            step(0.4f * i / times.size)
            film.at(t, GLANCE)?.let { Glimpse(t, Sight.of(it), sharpness(it), light(it)) }
        }
        val some = pick(seen, CLOSER)
        val whole = some.mapIndexedNotNull { i, g ->
            step(0.4f + 0.2f * i / some.size)
            film.at(g.second, LOOK)?.let { g to composer.whole(it) }
        }.sortedByDescending { it.second.worth }
        val out = mutableListOf<Moment>()
        val best = mutableListOf<Pair<Glimpse, Composer.Whole>>()
        for (w in whole) if (best.none { it.second.like(w.second) } && best.size < FINALISTS) best += w
        best.forEachIndexed { i, (g, _) ->
            val t = steadiest(film, g.second) { step(0.6f + 0.4f * (i + it / 2) / best.size) }
            // Zwei Stellen können auf denselben ruhigen Augenblick rutschen: dasselbe Foto gibt es nur einmal
            if (out.any { abs(it.second - t) < APART }) return@forEachIndexed
            val img = film.straight(t, LARGE) ?: return@forEachIndexed
            val (p, worth) = composer.moment(img, (film.side / 1080f).coerceIn(1f, 3f))
            val light = faces?.invoke(img)?.let { all -> FaceLight.of(img, all.map { it.box }) }
            out += Moment(t, p.copy(face = light), worth)
        }
        val order = out.sortedByDescending { it.worth }
        // Nur Verwackeltes: lieber nichts. Sonst alles, was gegen das Beste nicht deutlich abfällt
        return order.filter { it.worth > least && it.worth > order.first().worth - DROP }.take(most).sortedBy { it.second }
    }

    /** Rund um diese Stelle das Bild ohne Wackeln und ohne geschlossene Augen. */
    private fun steadiest(film: Footage, second: Float, step: (Float) -> Unit): Float {
        val times = (-AROUND..AROUND).map { second + it * NUDGE }.filter { it >= 0f && it <= film.seconds }
        val all = times.mapIndexedNotNull { i, t -> step(i / times.size.toFloat()); film.at(t, LOOK)?.let { t to it } }
        if (all.isEmpty()) return second
        val people = all.map { (_, b) -> faces?.invoke(b).orEmpty() }
        val sharp = all.mapIndexed { i, (_, b) -> faceSharpness(b, people[i]) }.takeIf { s -> s.all { it != null } }?.map { it!! } ?: all.map { sharpness(it.second) }
        return all[rank(all.map { 0f }, sharp, blinks(people)).first()].first
    }

    /** Ein flüchtiger Blick auf eine Stelle im Video. */
    internal class Glimpse(val second: Float, val sight: Sight, val sharp: Float, val light: Float)

    companion object {
        const val MOST = 6
        private const val GLANCE = 320
        private const val LOOK = 800
        private const val LARGE = 1440
        private const val CLOSER = 24
        private const val FINALISTS = 6
        private const val AROUND = 3
        private const val NUDGE = 0.1f
        private const val DROP = 0.12f
        /** Darunter lag in der Messung nur ein durchweg verwischtes Video (0,11); das nächste kam auf 0,28. */
        private const val LEAST = 0.15f
        /** Näher beieinander ist es derselbe Augenblick, in Sekunden. */
        private const val APART = 0.7f
        /** So ähnlich sehen sich zwei Bilder derselben Einstellung. */
        private const val SCENE = 0.55f
        private const val LONGEST = 2.5f

        /** Wann hingesehen wird: viermal pro Sekunde, bei langen Videos seltener. Ganz am Rand wackelt es meist vom Drücken. */
        internal fun looks(seconds: Float): List<Float> {
            val rim = min(0.3f, seconds * 0.1f)
            val n = ((seconds - 2 * rim) * 4).roundToInt().coerceIn(1, 240)
            return (0 until n).map { rim + (seconds - 2 * rim) * (it + 0.5f) / n }
        }

        /** Mittlere Helligkeit, 0..1. */
        private fun light(img: RgbImage) = img.pixels.sumOf { (3 * (it shr 16 and 255) + 6 * (it shr 8 and 255) + (it and 255)).toLong() } / (2550f * img.pixels.size)

        /** Das Video in Einstellungen teilen und aus jeder das schärfste Bild nehmen; höchstens [most], über das ganze Video verteilt. */
        internal fun pick(all: List<Glimpse>, most: Int): List<Glimpse> {
            val scenes = mutableListOf<MutableList<Glimpse>>()
            for (g in all) {
                val first = scenes.lastOrNull()?.first()
                if (first != null && g.second - first.second < LONGEST && alike(first.sight, g.sight) > SCENE) scenes.last() += g else scenes += mutableListOf(g)
            }
            val typical = all.map { it.light }.sorted().getOrElse(all.size / 2) { 0.5f }
            // Fast schwarz oder ganz ausgebrannt, etwa Hand vor der Linse
            val best = scenes.mapNotNull { s -> s.filter { it.light in 0.04f..0.96f && abs(it.light - typical) < 0.5f }.maxByOrNull { it.sharp } }
            if (best.size <= most) return best
            return best.groupBy { min(most - 1, (it.second / (all.last().second + 1e-3f) * most).toInt()) }.values.map { g -> g.maxBy { it.sharp } }
        }
    }
}
