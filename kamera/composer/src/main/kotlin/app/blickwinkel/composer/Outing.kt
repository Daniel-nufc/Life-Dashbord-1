package app.blickwinkel.composer

import kotlin.math.max
import kotlin.math.min

/**
 * Ausflüge in einer Galerie: wo an einem Tag, oder an mehreren hintereinander, viel fotografiert wurde.
 * [times] in Millisekunden, aufsteigend. Liefert Bereiche in dieser Liste, die ältesten zuerst.
 */
fun outings(times: List<Long>): List<IntRange> {
    val days = mutableListOf<IntRange>()
    var from = 0
    for (i in 1..times.size) if (i == times.size || times[i] - times[i - 1] > NIGHT_MS) {
        // Einzelne Schnappschüsse sind kein Ausflug. Sie trennen auch: Sonst wäre bei jedem, der täglich knipst, das ganze Jahr einer
        if (i - from >= FEW) days += from until i
        from = i
    }
    val out = mutableListOf<IntRange>()
    for (d in days) {
        val last = out.lastOrNull()
        if (last != null && d.first == last.last + 1 && times[d.first] - times[last.last] < NEXT_DAY_MS && times[d.last] - times[last.first] < LONGEST_MS) out[out.lastIndex] = last.first..d.last
        else out += d
    }
    return out
}

private const val HOUR = 3_600_000L
private const val NIGHT_MS = 5 * HOUR
private const val NEXT_DAY_MS = 30 * HOUR
private const val LONGEST_MS = 16 * 24 * HOUR
/** Ab so vielen Fotos am Stück lohnt sich eine Auswahl. */
const val FEW = 10

/** Ein ausgewähltes Foto: [index] in der Liste des Ausflugs, [twins] = fast gleiche Aufnahmen dazu, es selbst eingeschlossen. */
class Highlight(val index: Int, val worth: Float, val twins: List<Int>)

/**
 * Die besten Fotos eines Ausflugs, die zusammen einen Beitrag ergeben: jedes schön, keins zweimal, und möglichst Verschiedenes.
 * [suggested] davon gehören gleich hinein, der Rest wäre die nächste Wahl. Das stärkste steht vorn, danach geht es der Reihe nach.
 */
class Highlights(val all: List<Highlight>, val suggested: Int) {
    companion object {
        const val MOST = 10
        private const val SPARE = 10
        /** Mehr verschiedene Stellen werden nicht benotet, damit es auch bei einer Woche Urlaub schnell geht. */
        const val CLOSER = 160
        /** Verschiedene Fotos ähneln sich zu rund 0,6. Was darüber liegt, kostet. */
        private const val APART = 0.6f
        private const val SAME = 0.9f
        private const val DROP = 0.3f
        private const val LEAST = 3

        /** [load] liefert ein Vorschaubild, null = nicht lesbar; [step] meldet den Fortschritt 0..1 und darf mit einer Ausnahme abbrechen. */
        suspend fun find(composer: Composer, times: List<Long>, load: suspend (Int) -> RgbImage?, step: (Float) -> Unit = {}): Highlights {
            val sharp = FloatArray(times.size)
            val sights = times.indices.map { i ->
                step(0.3f * i / times.size)
                load(i)?.let { sharp[i] = sharpness(it); Sight.of(it) }
            }
            val groups = groups(times, sights)
            val some = spread(groups, CLOSER)
            val seen = some.mapIndexedNotNull { n, g ->
                step(0.3f + 0.7f * n / some.size)
                val best = g.maxBy { sharp[it] }
                load(best)?.let { Highlight(best, 0f, g) to composer.whole(it) }
            }.map { (h, w) -> Highlight(h.index, w.worth, h.twins) to w }
            val order = choose(seen.map { it.second.worth }, { a, b -> seen[a].second.near(seen[b].second) }, MOST + SPARE)
            val n = enough(order.map { seen[it].second.worth })
            // Alles fast gleich: Dann wenigstens die schärfsten davon zur Wahl, sonst käme kein Beitrag zustande
            if (order.size == 1) seen[order[0]].first.let { h ->
                val more = (seen.flatMap { it.first.twins } - h.index).sortedByDescending { sharp[it] }.take(MOST - 1)
                return Highlights(listOf(Highlight(h.index, h.worth, listOf(h.index))) + more.map { Highlight(it, 0f, listOf(it)) }, 1)
            }
            return Highlights(inOrder(order.take(n).map { seen[it].first }) + order.drop(n).map { seen[it].first }, n)
        }

        /** Jede Serie eine Gruppe, einzelne Fotos für sich. */
        internal fun groups(times: List<Long>, sights: List<Sight?>): List<List<Int>> {
            val rows = series(times, sights)
            val inside = rows.flatten().toHashSet()
            return (rows + times.indices.filter { it !in inside && sights[it] != null }.map { listOf(it) }).sortedBy { it.first() }
        }

        /** Zu viele: gleichmäßig über die Zeit verteilt, und wo es Serien gibt, war einem das Motiv wichtig. */
        internal fun spread(groups: List<List<Int>>, most: Int): List<List<Int>> =
            if (groups.size <= most) groups else (0 until most).map { k -> groups.subList(k * groups.size / most, (k + 1) * groups.size / most).maxBy { it.size } }

        /** Der Reihe nach das jeweils beste, Ähnliches wird immer unwichtiger. [near]: 1 = wirkt gleich. */
        internal fun choose(worth: List<Float>, near: (Int, Int) -> Float, most: Int, weight: Float = VARIETY): List<Int> {
            val out = mutableListOf<Int>()
            val left = worth.indices.toMutableList()
            val close = FloatArray(worth.size)
            while (out.size < most) {
                left.removeAll { close[it] > SAME }
                val next = left.maxByOrNull { worth[it] - weight * max(0f, close[it] - APART) } ?: break
                out += next
                left -= next
                for (i in left) close[i] = max(close[i], near(i, next))
            }
            return out
        }

        /** Wie viele gleich angekreuzt sind: keine, die gegen die besten deutlich abfallen. */
        internal fun enough(worth: List<Float>): Int {
            val bar = worth.take(LEAST).ifEmpty { return 0 }.average() - DROP
            return worth.take(MOST).indexOfFirst { it < bar }.let { if (it < 0) min(MOST, worth.size) else max(it, min(LEAST, worth.size)) }
        }

        internal fun inOrder(all: List<Highlight>): List<Highlight> {
            val first = all.maxByOrNull { it.worth } ?: return all
            return listOf(first) + (all - first).sortedBy { it.index }
        }

        internal const val VARIETY = 0.8f
    }
}
