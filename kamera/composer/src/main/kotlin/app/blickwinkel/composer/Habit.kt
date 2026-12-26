package app.blickwinkel.composer

import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln

/** Wie nah die Suche herangeht. Die Werte gemessen an 238 benoteten Szenen: „Nah“ macht den Rahmen ein Viertel enger bei gleicher Note, „Weit“ kostet 0,06. */
enum class Reach(val title: String, private val fixed: Float?) {
    LEARN("Lernt mit", null), WIDE("Weit", -6f), EVEN("Normal", 0f), NEAR("Nah", 8f);

    fun near(habit: Habit) = fixed ?: habit.near
}

/**
 * Was die App aus den Entscheidungen lernt: eine einzige Zahl, nämlich wie nah es jemand mag. Verglichen wird das Fotografierte mit dem,
 * was vorher zu sehen war und übersprungen wurde.
 *
 * Mehr lernt sie nicht: In der Simulation an 238 benoteten Szenen brachte die Nähe nach zehn Fotos schon fast alles, wer keine Vorliebe hat,
 * verlor nichts, und Vorlieben für bestimmte Inhalte ließen sich auch aus 160 Fotos nicht lernen.
 */
class Habit private constructor(private val pairs: List<Pair<Float, Float>>) {
    constructor() : this(emptyList())

    val count get() = pairs.size

    /** Über 0: lieber näher, darunter lieber weiter. So viel zählt in der Endrunde ein um das e-Fache engerer Rahmen. */
    val near: Float by lazy {
        // Die Steigung fällt überall, also reicht Halbieren
        var low = WIDEST
        var high = NEAREST
        repeat(20) {
            val x = (low + high) / 2
            var slope = -x / LOOSE
            for ((better, closer) in pairs) slope += SURE * closer / (1 + exp(SURE * (better + x * closer)))
            if (slope > 0) low = x else high = x
        }
        if (pairs.isEmpty()) 0f else (low + high) / 2
    }

    /** [taken] wurde fotografiert, [seen] war in derselben Suche auch zu sehen. */
    fun chose(taken: Suggestion, seen: Collection<Suggestion>): Habit {
        // Der Fernblick und Übernommenes aus einer anderen Suche haben keine vergleichbare Note
        val others = seen.distinctBy { it.frame }
        val fresh = if (taken.far || !taken.rank.isFinite()) emptyList() else
            others.filter { it.frame != taken.frame && !it.far && it.rank.isFinite() }.map { taken.rank - it.rank to ln(it.frame.width / taken.frame.width) }
        return if (fresh.isEmpty()) this else Habit((pairs + fresh).takeLast(KEPT))
    }

    /** Zum Merken; [of] liest es wieder. */
    override fun toString() = pairs.joinToString(" ") { (a, b) -> String.format(Locale.ROOT, "%.2f;%.3f", a, b) }

    companion object {
        /** Unlesbares fällt weg. */
        fun of(text: String): Habit = Habit(text.split(' ').mapNotNull { p ->
            val v = p.split(';').mapNotNull(String::toFloatOrNull).filter(Float::isFinite)
            if (v.size == 2) v[0] to v[1] else null
        }.takeLast(KEPT))

        /** Aus so vielen Vergleichen wird gelernt; Älteres fällt weg, denn der Geschmack ändert sich. */
        private const val KEPT = 200

        /** Wie sehr eine Entscheidung zählt und wie weit sie ohne viele andere führen darf. */
        private const val SURE = 0.5f
        private const val LOOSE = 8f

        /** Weiter geht es nie: Bis hierhin bleiben die Vorschläge so gut wie ohne Vorliebe. */
        private const val WIDEST = -4f
        private const val NEAREST = 6f
    }
}
