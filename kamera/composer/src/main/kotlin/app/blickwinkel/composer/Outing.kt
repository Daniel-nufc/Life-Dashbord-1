package app.blickwinkel.composer

import kotlin.math.abs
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
    /** Statt eines Ausflugs ein ganzes Jahr. [month]: aus welchem Monat ein Foto ist, [loved]: als Favorit markiert. */
    class Year(val month: (Int) -> Int, val loved: (Int) -> Boolean) {
        /** Tausende Fotos alle anzusehen dauert zu lange: aus jedem Monat gleich viele, über ihn verteilt, und immer die Favoriten. */
        internal fun glance(count: Int): Set<Int>? = if (count <= GLANCED) null else fair((0 until count).toList(), GLANCED, { month(it) }, { loved(it) }) { all, most -> List(most) { all[it * all.size / most] } }.toHashSet()

        /** Ebenso für das genaue Hinsehen. */
        internal fun closer(groups: List<List<Int>>) = fair(groups, NEARER, { month(it[0]) }, { g -> g.any(loved) }, ::spread)
    }

    companion object {
        const val MOST = 10
        internal const val GLANCED = 900
        internal const val NEARER = 200
        private const val SPARE = 10
        /** So viele Nachbarn links und rechts können noch zur selben Serie gehören. */
        private const val BESIDE = 3
        /** Mehr verschiedene Stellen werden nicht benotet, damit es auch bei einer Woche Urlaub schnell geht. */
        const val CLOSER = 160
        /** Verschiedene Fotos ähneln sich zu rund 0,6. Was darüber liegt, kostet. */
        private const val APART = 0.6f
        private const val SAME = 0.9f
        private const val DROP = 0.3f
        private const val LEAST = 3

        /** [load] liefert ein Vorschaubild, null = nicht lesbar; [step] meldet den Fortschritt 0..1 und darf mit einer Ausnahme abbrechen. */
        suspend fun find(composer: Composer, times: List<Long>, load: suspend (Int) -> RgbImage?, year: Year? = null, step: (Float) -> Unit = {}): Highlights {
            val sharp = FloatArray(times.size)
            val looks = year?.glance(times.size)
            var n = 0
            val sights = times.indices.mapTo(mutableListOf()) { i ->
                if (looks != null && i !in looks) return@mapTo null
                step((if (year == null) 0.3f else 0.6f) * n++ / (looks?.size ?: times.size))
                load(i)?.let { sharp[i] = sharpness(it); Sight.of(it) }
            }
            val groups = groups(times, sights)
            val some = year?.closer(groups) ?: spread(groups, CLOSER)
            val from = if (year == null) 0.3f else 0.6f
            val seen = some.mapIndexedNotNull { k, g ->
                step(from + (1 - from) * k / some.size)
                val best = g.maxBy { sharp[it] + if (year?.loved(it) == true) 1e6f else 0f }
                load(best)?.let { Highlight(best, 0f, g) to composer.whole(it) }
            }.map { (h, w) -> Highlight(h.index, w.worth - (if (w.paper) PAPER else 0f) + if (h.twins.any { year?.loved(it) == true }) LOVED else 0f, h.twins) to w }
            // Zettel gehören in keinen Beitrag, solange es etwas anderes gibt
            val months = seen.map { year?.month(it.first.index) ?: 0 }
            val order = choose(seen.map { it.first.worth }, { a, b -> seen[a].second.near(seen[b].second) }, MOST + SPARE, crowd = if (year == null) null else months::get).let { o ->
                // Im Jahr steht auch mal ein schwaches aus einem stillen Monat vor einem guten: Die schwachen ans Ende
                if (year == null) o else bar(o.map { seen[it].first.worth }.sortedDescending()).let { b -> o.sortedBy { seen[it].first.worth < b } }
            }
            val first = enough(order.map { seen[it].first.worth })
            // Alles fast gleich: Dann wenigstens die schärfsten davon zur Wahl, sonst käme kein Beitrag zustande
            if (order.size == 1) seen[order[0]].first.let { h ->
                val more = (seen.flatMap { it.first.twins } - h.index).sortedByDescending { sharp[it] }.take(MOST - 1)
                return Highlights(listOf(Highlight(h.index, h.worth, listOf(h.index))) + more.map { Highlight(it, 0f, listOf(it)) }, 1)
            }
            val out = order.map { seen[it].first }.let { all ->
                if (looks == null) return@let all
                // Aus vollen Monaten wurde nur jedes soundsovielte angesehen. Liegt daneben ein schärferes oder eins mit offenen Augen?
                for (i in all.flatMap { h -> h.index - BESIDE..h.index + BESIDE }.toSortedSet()) {
                    if (i in times.indices && sights[i] == null && all.any { abs(it.index - i) <= BESIDE && abs(times[it.index] - times[i]) <= SLOW_MS }) load(i)?.let { sharp[i] = sharpness(it); sights[i] = Sight.of(it) }
                }
                val now = groups(times, sights)
                val taken = all.mapTo(HashSet()) { it.index }
                all.map { h ->
                    val twins = now.first { h.index in it }.filter { it == h.index || it !in taken }
                    taken += twins
                    Highlight(if (year!!.loved(h.index)) h.index else twins.maxBy { sharp[it] }, h.worth, twins)
                }
            }
            return Highlights(inOrder(out.take(first)) + out.drop(first), first)
        }

        /** Jeder Monat bekommt gleich viele Plätze; was ein ruhiger übrig lässt, teilen sich die anderen. [must] kommt zuerst dran, dann verteilt [some] den Rest. */
        internal fun <T> fair(all: List<T>, most: Int, month: (T) -> Int, must: (T) -> Boolean, some: (List<T>, Int) -> List<T>): List<T> {
            if (all.size <= most) return all
            val months = all.groupBy(month).values.sortedBy { it.size }
            var left = most
            val out = months.flatMapIndexed { k, m ->
                val n = min(m.size, left / (months.size - k))
                left -= n
                val (first, rest) = m.partition(must)
                if (first.size >= n) some(first, n) else first + some(rest, n - first.size)
            }.toHashSet()
            return all.filter { it in out }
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

        /** Der Reihe nach das jeweils beste, Ähnliches wird immer unwichtiger. [near]: 1 = wirkt gleich. [crowd]: aus welchem Monat; jedes weitere aus demselben muss besser sein. */
        internal fun choose(worth: List<Float>, near: (Int, Int) -> Float, most: Int, weight: Float = VARIETY, crowd: ((Int) -> Int)? = null): List<Int> {
            val out = mutableListOf<Int>()
            val left = worth.indices.toMutableList()
            val close = FloatArray(worth.size)
            while (out.size < most) {
                left.removeAll { close[it] > SAME }
                val next = left.maxByOrNull { worth[it] - weight * max(0f, close[it] - APART) - if (crowd == null) 0f else CROWD * out.count { o -> crowd(o) == crowd(it) } } ?: break
                out += next
                left -= next
                for (i in left) close[i] = max(close[i], near(i, next))
            }
            return out
        }

        /** Darunter fällt ein Foto gegen die besten deutlich ab. */
        private fun bar(worth: List<Float>) = worth.take(LEAST).average() - DROP

        /** Wie viele gleich angekreuzt sind: keine, die gegen die besten deutlich abfallen. */
        internal fun enough(worth: List<Float>): Int {
            if (worth.isEmpty()) return 0
            val bar = bar(worth)
            return worth.take(MOST).indexOfFirst { it < bar }.let { if (it < 0) min(MOST, worth.size) else max(it, min(LEAST, worth.size)) }
        }

        internal fun inOrder(all: List<Highlight>): List<Highlight> {
            val first = all.maxByOrNull { it.worth } ?: return all
            return listOf(first) + (all - first).sortedBy { it.index }
        }

        internal const val VARIETY = 0.8f
        /** So viel schlechter steht ein Zettel da. */
        private const val PAPER = 0.5f
        /** In der Galerie als Favorit markiert. */
        private const val LOVED = 0.1f
        /** So viel besser muss das zweite aus einem Monat sein als das erste aus einem anderen. */
        internal const val CROWD = 0.1f
    }
}
