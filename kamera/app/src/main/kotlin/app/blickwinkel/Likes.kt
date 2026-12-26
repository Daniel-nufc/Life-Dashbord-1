package app.blickwinkel

import android.content.Context
import app.blickwinkel.composer.Habit
import app.blickwinkel.composer.Reach
import app.blickwinkel.composer.Suggestion

/** Merkt sich, wie nah jemand es mag, nur auf diesem Handy, und sagt es der Suche. */
object Likes {
    private fun prefs(context: Context) = context.getSharedPreferences("likes", Context.MODE_PRIVATE)

    fun reach(context: Context): Reach = prefs(context).getString("reach", null)?.let { n -> Reach.entries.firstOrNull { it.name == n } } ?: Reach.LEARN

    fun habit(context: Context) = Habit.of(prefs(context).getString("habit", null).orEmpty())

    fun apply(context: Context) {
        Brain.near = reach(context).near(habit(context))
    }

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
