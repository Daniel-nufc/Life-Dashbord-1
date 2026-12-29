package app.blickwinkel.composer

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** Wie ein Ausschnitt wirkt, als 512 Zahlen, siehe [Models.impressions]. Klein genug, um es für Tausende Fotos zu merken. */
class View private constructor(internal val parts: ByteArray) {
    fun bytes() = parts.copyOf()

    companion object {
        const val SIZE = 512
        fun of(all: FloatArray): View {
            require(all.size == SIZE)
            val most = all.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1e-9f)
            return View(ByteArray(SIZE) { Math.round(all[it] / most * 127).toByte() })
        }
        fun of(all: ByteArray): View = View(all.copyOf().also { require(it.size == SIZE) })
    }
}

/**
 * Was den meisten gefällt, gelernt aus den eigenen Noten für 1071 gewöhnliche Szenen. Die Note der Suche vergleicht Ausschnitte im selben
 * Foto gut, ganz verschiedene Fotos aber nur mäßig; genau das kann das hier. Siehe README 5.1. [bytes]: appeal.bin, 512 Gewichte und ein Abstand.
 */
class Crowd(bytes: ByteBuffer) {
    private val weights = FloatArray(View.SIZE + 1).also { bytes.duplicate().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }

    fun of(v: View): Float {
        val u = Appeal.unit(v)
        var sum = weights[View.SIZE]
        for (i in u.indices) sum += weights[i] * u[i]
        return SAY * sum
    }

    private companion object {
        /** So viel gegen die übliche Note. */
        const val SAY = 1.6f
    }
}

/**
 * Lernt aus dem Durchsehen, welche Funde jemand mag: Was Behaltenem ähnlich sieht, rückt nach vorn, was Weggewischtem ähnelt, nach hinten.
 *
 * Gemessen an 24 echten Leuten mit je rund 200 eigenen Noten: Nach 20 Entscheidungen passt die Reihenfolge bei 22 von ihnen besser,
 * nach 40 noch deutlicher; siehe README 5.0. Gut ein Drittel davon ist wirklich der eigene Geschmack, der Rest gefällt den meisten.
 */
object Appeal {
    /** So viele Entscheidungen braucht es. Nur Behaltenes oder nur Weggewischtes sagt nichts. */
    const val LEAST = 10
    const val LEAST_EACH = 3
    /** Es zählen die letzten: Das bleibt schnell, und der Geschmack darf sich ändern. */
    const val MOST = 160
    private const val CALM = 3.0
    /** In Streuungen der üblichen Note; mehr hilft im Schnitt noch etwas, schadet aber einzelnen. */
    private const val SAY = 3.3f

    fun ready(yes: Int, no: Int) = yes + no >= LEAST && yes >= LEAST_EACH && no >= LEAST_EACH

    /** [all]: was je Fund zur Note dazukommt; [own]: Steckt schon etwas aus dem Durchsehen darin? */
    data class Notes<K>(val all: Map<K, Float> = emptyMap(), val own: Boolean = false)

    /** Beides zusammen: was den meisten gefällt und was dieser eine mag. Im Schnitt aller Funde null, damit einer ohne Eindruck nicht verliert. */
    fun <K> notes(crowd: Crowd, views: Map<K, View>, yes: Collection<K>, no: Collection<K>, worth: Map<K, Float>): Notes<K> {
        val all = worth.keys.mapNotNull { k -> views[k]?.let { k to crowd.of(it) } }.toMap()
        if (all.isEmpty()) return Notes()
        val middle = all.values.average().toFloat()
        val common = all.mapValues { it.value - middle }
        val own = learn(views, yes, no, worth.mapValues { (k, w) -> w + (common[k] ?: 0f) })
        return Notes(common.mapValues { (k, c) -> c + (own[k] ?: 0f) }, own.isNotEmpty())
    }

    /**
     * Was zur Note jedes Fundes dazukommt. [views]: Eindruck von allem, worüber entschieden wurde und was zu ordnen ist; [worth]: die üblichen Noten der Funde.
     * Leer, solange es zu wenig zu lernen gibt.
     */
    fun <K> learn(views: Map<K, View>, yes: Collection<K>, no: Collection<K>, worth: Map<K, Float>): Map<K, Float> {
        val each = MOST / 2
        val picks = yes.filter { it in views }.takeLast(each).map { it to 1.0 } + no.filter { it in views }.takeLast(each).map { it to -1.0 }
        val open = worth.keys.filter { it in views }
        if (!ready(picks.count { it.second > 0 }, picks.count { it.second < 0 }) || open.size < 2) return emptyMap()
        // Erst was alle gemeinsam haben, abziehen: Sonst wären sich alle Fotos ähnlich
        val here = (open + picks.map { it.first }).distinct()
        val raw = here.associateWith { k -> unit(views.getValue(k)) }
        val mean = FloatArray(View.SIZE)
        for (v in raw.values) for (i in mean.indices) mean[i] += v[i] / raw.size
        val near = raw.mapValues { (_, v) -> unit(FloatArray(v.size) { v[it] - mean[it] }) }
        val own = picks.map { near.getValue(it.first) }
        val middle = picks.sumOf { it.second } / picks.size
        val say = solve(Array(own.size) { a -> DoubleArray(own.size) { b -> dot(own[a], own[b]) + if (a == b) CALM else 0.0 } }, DoubleArray(own.size) { picks[it].second - middle })
        val average = open.sumOf { worth.getValue(it).toDouble() } / open.size
        val spread = sqrt(open.sumOf { (worth.getValue(it) - average).let { d -> d * d } } / open.size).toFloat()
        return open.associateWith { k ->
            val v = near.getValue(k)
            var sum = 0.0
            for (i in own.indices) sum += say[i] * dot(own[i], v)
            (SAY * spread * sum).toFloat()
        }
    }

    private fun dot(a: FloatArray, b: FloatArray): Double {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s.toDouble()
    }

    internal fun unit(v: View) = unit(FloatArray(View.SIZE) { v.parts[it].toFloat() })

    private fun unit(v: FloatArray): FloatArray {
        val length = sqrt(dot(v, v)).toFloat()
        return if (length < 1e-6f) FloatArray(v.size) else FloatArray(v.size) { v[it] / length }
    }

    /** Löst A·x = b nach Cholesky; A ist hier immer brav, weil [CALM] auf der Diagonalen steht. */
    private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
        val n = b.size
        for (i in 0 until n) for (j in 0..i) {
            var s = a[i][j]
            for (k in 0 until j) s -= a[i][k] * a[j][k]
            a[i][j] = if (i == j) sqrt(s) else s / a[j][j]
        }
        val x = b.copyOf()
        for (i in 0 until n) { for (k in 0 until i) x[i] -= a[i][k] * x[k]; x[i] /= a[i][i] }
        for (i in n - 1 downTo 0) { for (k in i + 1 until n) x[i] -= a[k][i] * x[k]; x[i] /= a[i][i] }
        return x
    }
}
