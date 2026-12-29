package app.blickwinkel

import android.content.Context
import android.net.Uri
import app.blickwinkel.composer.Flair
import app.blickwinkel.composer.Habit
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mood
import app.blickwinkel.composer.Pick
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Reach
import app.blickwinkel.composer.Suggestion

/** Merkt sich, wie nah jemand es mag und welche Filter er nimmt, nur auf diesem Handy, und sagt es der Suche. */
object Likes {
    private fun prefs(context: Context) = context.getSharedPreferences("likes", Context.MODE_PRIVATE)

    fun reach(context: Context): Reach = prefs(context).getString("reach", null)?.let { n -> Reach.entries.firstOrNull { it.name == n } } ?: Reach.LEARN

    fun habit(context: Context) = Habit.of(prefs(context).getString("habit", null).orEmpty())

    fun apply(context: Context) {
        Brain.near = reach(context).near(habit(context))
        Brain.flair = flair(context)
    }

    fun flair(context: Context) = Flair.of(prefs(context).getString("flair", null).orEmpty())

    /**
     * Dieses Foto wurde so gespeichert oder geteilt, und den Filter hat jemand selbst ausgesucht. Farben eines anderen Fotos sind kein Filter,
     * den man wieder vorschlagen kann.
     */
    fun finished(context: Context, uri: Uri, e: Edit) {
        val mood = e.mood ?: return
        if (e.palette != null) return
        // Mit der Nummer der Bilderliste: Zählt Android neu oder kommt ein neues Handy, meint dieselbe Adresse ein anderes Foto
        keep(context, flair(context).with(Pick(Moving.name("${Gallery.version(context).orEmpty()} $uri"), mood, e.look, e.amount)))
    }

    /**
     * Die Filter, die sich bei einem Foto jemand selbst ausgesucht hat, nach dem Schritt von [old] zu [new]. Alle, nicht nur der letzte: Nach
     * „Rückgängig“ gilt wieder der davor, und was die App gesetzt hat, war nie eine Wahl. [offers]: die fertigen Versionen. Die bringen ihren
     * Ausschnitt mit, gemeint ist trotzdem der Filter; bei Funden im Foto ist es andersherum.
     */
    fun chose(picked: Set<String>, old: Edit, new: Edit, offers: List<Proposal> = emptyList()): Set<String> {
        val p = offers.firstOrNull { it.find == null && !it.model && old.with(it) == new }
        val own = if (p != null) p.look != old.look || p.palette != old.palette || old.filter in picked else new.picksLook(old)
        return if (own) picked + new.filter else picked
    }

    /** Aus einer Sicherung: kommt dazu, was hier gelernt wurde, gilt als neuer. */
    fun join(context: Context, older: Flair) = keep(context, flair(context).after(older))

    private fun keep(context: Context, all: Flair) {
        prefs(context).edit().putString("flair", all.toString()).apply()
        Brain.flair = all
    }

    fun forgetFlair(context: Context) {
        prefs(context).edit().remove("flair").apply()
        Brain.flair = Flair()
    }

    /** Welche Filter sie gelernt hat, in einem Satz. */
    fun summary(flair: Flair): String {
        val all = flair.habits()
        return if (all.isEmpty()) "Merkt sich, welchen Filter du dir aussuchst und speicherst oder teilst, und schlägt ihn bei ähnlichen Fotos zuerst vor."
        else "Gelernt: " + all.take(3).joinToString(", ") { (mood, look) -> "${look.title} für ${mood.title}" } + if (all.size > 3) " und mehr." else "."
    }

    /** Was über dem Foto steht. */
    fun reason(flair: Flair, mood: Mood, e: Edit) = if (e.palette == null && (mood to e.look) in flair.habits()) "Dein Filter für: ${mood.title}" else "Filter passt zu: ${mood.title}"

    fun set(context: Context, reach: Reach) {
        prefs(context).edit().putString("reach", reach.name).apply()
        apply(context)
    }

    fun learn(context: Context, taken: Suggestion, seen: Collection<Suggestion>) {
        prefs(context).edit().putString("habit", habit(context).chose(taken, seen).toString()).apply()
        apply(context)
    }

    fun forget(context: Context) {
        prefs(context).edit().remove("habit").apply()
        apply(context)
    }

    /** Was sie bisher gelernt hat, in einem Satz. */
    fun summary(habit: Habit) = when {
        habit.count < 5 -> "Merkt sich, welche Vorschläge du fotografierst und welche du überspringst. Noch zu wenig gesehen."
        habit.near > 0.8f -> "Gelernt: Du magst es eher nah. Die Vorschläge gehen näher heran."
        habit.near < -0.8f -> "Gelernt: Du magst es eher weit. Die Vorschläge zeigen mehr drumherum."
        else -> "Gelernt: Du magst nah und weit etwa gleich."
    }
}
