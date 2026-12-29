package app.blickwinkel

import android.content.Context
import android.net.Uri
import app.blickwinkel.composer.Flair
import app.blickwinkel.composer.Habit
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mood
import app.blickwinkel.composer.Pick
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

    /** Dieses Foto wurde so gespeichert oder geteilt. [offered]: der Filter, den die App vorschlug. Farben eines anderen Fotos sind kein Filter, den man wieder vorschlagen kann. */
    fun finished(context: Context, uri: Uri, e: Edit, offered: Look?) {
        val mood = e.mood ?: return
        if (e.palette != null) return
        prefs(context).edit().putString("flair", flair(context).with(Pick(uri.toString(), mood, e.look, e.amount, e.look != offered)).toString()).apply()
        Brain.flair = flair(context)
    }

    fun forgetFlair(context: Context) {
        prefs(context).edit().remove("flair").apply()
        Brain.flair = Flair()
    }

    /** Welche Filter sie gelernt hat, in einem Satz. */
    fun summary(flair: Flair): String {
        val all = flair.habits()
        return if (all.isEmpty()) "Merkt sich, welchen Filter du speicherst oder teilst, und schlägt ihn bei ähnlichen Fotos zuerst vor."
        else "Gelernt: " + all.take(3).joinToString(", ") { (mood, look) -> "${look.title} für ${mood.title}" } + if (all.size > 3) " und mehr." else "."
    }

    /** Was über dem Foto steht, wenn der Filter gewählt ist. */
    fun reason(flair: Flair, mood: Mood) = if (flair.habits().any { it.first == mood }) "Dein Filter für: ${mood.title}" else "Filter passt zu: ${mood.title}"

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
