package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.blickwinkel.composer.Mission
import app.blickwinkel.composer.Seen
import app.blickwinkel.composer.missions
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/** Wie ein Auftrag geschafft wurde. [photo] null = selbst abgehakt. */
data class Tick(val photo: Uri?)

/** Die Aufträge einer Woche. [ticks]: was davon geschafft ist, [total]: alle je geschafften, [late]: davon aus der Vorwoche nachgetragen. */
data class MissionWeek(val number: Long, val missions: List<Mission>, val ticks: Map<String, Tick>, val total: Int, val late: List<Mission> = emptyList()) {
    val done get() = missions.count { it.id in ticks }
    val complete get() = done == missions.size
}

/**
 * Merkt sich die Aufträge auf dem Handy. Die drei der Woche stehen einmal fest und bleiben: Sonst wechselten sie, sobald einer geschafft
 * ist oder ein Update neue mitbringt.
 */
class MissionStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("missions", Context.MODE_PRIVATE)

    fun week(today: LocalDate): MissionWeek {
        val number = weekOf(today)
        // Der Donnerstag entscheidet, zu welchem Monat eine Woche gehört
        val month = startOf(number).plusDays(3).monthValue
        val past = list(PAST)
        if (prefs.getLong(WEEK, Long.MIN_VALUE) != number) {
            val fresh = missions(number, month, past.toSet()).map { it.id }
            // Wer am Sonntag fotografiert und erst am Montag nachsieht, soll seinen Haken noch bekommen
            val open = if (prefs.getLong(WEEK, Long.MIN_VALUE) == number - 1) list(NOW).filter { DONE + it !in prefs } else emptyList()
            prefs.edit().apply {
                putInt(TOTAL, total())
                putString(OPEN, open.joinToString(","))
                remove(LATE)
                putStringSet(LOOKED_BEFORE, prefs.getStringSet(LOOKED, null).orEmpty().toSet())
                prefs.all.keys.filter { it.startsWith(DONE) || it.startsWith(SPARE) }.forEach(::remove)
                remove(LOOKED)
                putLong(WEEK, number)
                putString(NOW, fresh.joinToString(","))
                // Wer noch mal drankommt, rückt ans Ende
                putString(PAST, (past - fresh.toSet() + fresh).joinToString(","))
            }.apply()
        }
        val now = list(NOW).mapNotNull(Mission::byId)
        // Ein Update hat einen Auftrag gestrichen: Dann rückt ein anderer nach
        val all = if (now.size == Mission.WEEKLY) now else (now + missions(number, month, (past + list(NOW)).toSet())).distinct().take(Mission.WEEKLY).also { a ->
            val ids = a.map { it.id }
            prefs.edit().putString(NOW, ids.joinToString(",")).putString(PAST, (past - ids.toSet() + ids).joinToString(",")).apply()
        }
        val ticks = all.mapNotNull { m -> prefs.getString(DONE + m.id, null)?.let { m.id to Tick(if (it == BY_HAND) null else Uri.parse(it)) } }.toMap()
        return MissionWeek(number, all, ticks, total(), list(LATE).mapNotNull(Mission::byId))
    }

    fun tick(id: String, photo: Uri?) = prefs.edit().putString(DONE + id, photo?.toString() ?: BY_HAND).apply()

    /** Nimmt den Haken weg. Hatte die App ein Foto falsch erkannt, rückt das nächste passende nach. */
    fun untick(id: String) {
        val spare = list(SPARE + id)
        prefs.edit().apply { if (spare.isEmpty()) remove(DONE + id) else putString(DONE + id, spare.first()).putString(SPARE + id, spare.drop(1).joinToString(",")) }.apply()
    }

    /** Noch ein Foto, das passt. Ein paar genügen. */
    fun spare(id: String, photo: Uri) = prefs.edit().putString(SPARE + id, (list(SPARE + id) + photo.toString()).take(5).joinToString(",")).apply()

    /** Was in der Vorwoche offen blieb. */
    fun open() = list(OPEN).mapNotNull(Mission::byId)

    /** Aus der Vorwoche nachgetragen: zählt mit, steht aber nicht mehr bei den dreien. */
    fun late(id: String) = prefs.edit().putInt(TOTAL, prefs.getInt(TOTAL, 0) + 1).putString(OPEN, (list(OPEN) - id).joinToString(",")).putString(LATE, (list(LATE) + id).joinToString(",")).apply()

    /** Schon angesehene Fotos dieser und der vorigen Woche. */
    fun looked(): Set<String> = prefs.getStringSet(LOOKED, null).orEmpty() + prefs.getStringSet(LOOKED_BEFORE, null).orEmpty()

    fun looked(all: List<Uri>) = prefs.edit().putStringSet(LOOKED, prefs.getStringSet(LOOKED, null).orEmpty() + all.map { it.toString() }).apply()

    /** Die Haken der laufenden Woche zählen erst fest, wenn sie vorbei ist: Bis dahin lassen sie sich zurücknehmen. */
    private fun total() = prefs.getInt(TOTAL, 0) + prefs.all.keys.count { it.startsWith(DONE) }

    private fun list(key: String) = prefs.getString(key, null).orEmpty().split(',').filter { it.isNotEmpty() }

    companion object {
        /** Wochen beginnen am Montag; der 1. Januar 1970 war ein Donnerstag. */
        fun weekOf(day: LocalDate): Long = Math.floorDiv(day.toEpochDay() + 3, 7L)

        fun startOf(week: Long): LocalDate = LocalDate.ofEpochDay(week * 7 - 3)

        private const val WEEK = "week"
        private const val NOW = "now"
        private const val PAST = "past"
        private const val DONE = "done:"
        private const val SPARE = "spare:"
        private const val BY_HAND = "hand"
        private const val LOOKED = "looked"
        private const val LOOKED_BEFORE = "looked before"
        private const val OPEN = "open"
        private const val LATE = "late"
        private const val TOTAL = "total"
    }
}

/**
 * Die Aufträge der Woche und die Suche nach Fotos, die sie erfüllen. Lebt so lange wie die Kamera, damit „Fotos“ und die Seite „Aufträge“
 * dasselbe zeigen. [sees]: was auf einem Foto zu sehen ist, null = lässt sich nicht öffnen, siehe [CameraEngine.sees].
 */
@Stable
class MissionWatch(
    private val context: Context, private val sees: suspend (Uri) -> Seen?,
    private val shots: suspend () -> List<Shot> = { Library.all(context) },
    /** Wann ein Foto aufgenommen wurde; steht es nicht darin, „jetzt“. */
    private val taken: suspend (Uri) -> Long = { u -> withContext(Dispatchers.IO) { PhotoStore.info(context, u).date.time } },
    private val today: () -> LocalDate = LocalDate::now, private val zone: ZoneId = ZoneId.systemDefault(),
    private val hot: () -> Boolean = { (context.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_MODERATE },
) {
    private val store = MissionStore(context)
    private val turn = Mutex()
    var week by mutableStateOf(store.week(today()))
        private set
    /** Gerade wird ein neues Foto angesehen. */
    var looking by mutableStateOf(false)
        private set

    fun refresh() { week = store.week(today()) }

    /** Selbst abhaken oder einen Haken wieder wegnehmen, auch einen von der App. */
    fun toggle(m: Mission) {
        if (m.id in week.ticks) store.untick(m.id) else store.tick(m.id, null)
        refresh()
    }

    /**
     * Sieht sich neue Fotos dieser Woche an, das neueste zuerst, bis alles geschafft ist, danach die letzten der Vorwoche. Lässt sich
     * jederzeit abbrechen und macht beim nächsten Mal dort weiter. Immer nur einer zugleich: Wer schnell hin und her wechselt, soll nicht
     * zwei Suchen anstoßen.
     */
    suspend fun look() {
        refresh()
        turn.lock()
        try {
            val start = startOf(week.number)
            val all = shots()
            val on = look(all, start, Long.MAX_VALUE, { week.complete }) { seen, photo ->
                for (m in week.missions) if (m.met(seen)) if (week.ticks[m.id]?.photo == null) store.tick(m.id, photo) else store.spare(m.id, photo)
            }
            if (on) look(all, startOf(week.number - 1), start, { store.open().isEmpty() }) { seen, _ -> store.open().filter { it.met(seen) }.forEach { store.late(it.id) } }
        } finally {
            looking = false
            turn.unlock()
        }
    }

    private fun startOf(week: Long) = MissionStore.startOf(week).atStartOfDay(zone).toInstant().toEpochMilli()

    /** Fotos von [from] bis vor [until]. false = für jetzt ist Schluss, auch mit anderen. */
    private suspend fun look(all: List<Shot>, from: Long, until: Long, complete: () -> Boolean, met: (Seen, Uri) -> Unit): Boolean {
        val known = store.looked()
        val odd = mutableListOf<Uri>()
        for (s in all.filter { it.time in from until until && it.uri.toString() !in known }.sortedByDescending { it.time }) {
            if (complete()) return true
            if (hot()) return false
            val seen = try {
                // Es zählt nicht, wann ein Foto herkam: Auch ein geteiltes, aufgeräumtes oder vom alten Handy kopiertes sieht aus wie gerade
                // aufgenommen. Fehlt die Angabe („jetzt“, also später als das Holen), gilt Geholtes als alt und eine eigene Aufnahme als neu
                val at = taken(s.uri)
                if (at >= from && (!s.imported || at <= s.time)) {
                    looking = true
                    sees(s.uri)
                } else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Blickwinkel", "Aufträge", e)
                // Einmal kann am Foto liegen, dreimal hintereinander liegt es an etwas anderem. Dann beim nächsten Mal wieder
                odd += s.uri
                if (odd.size == 3) return false
                continue
            } catch (e: OutOfMemoryError) {
                return false
            }
            // Über Mitternacht am Sonntag: Beim nächsten Öffnen gehören die Fotos zur Vorwoche
            if (MissionStore.weekOf(today()) != week.number) return false
            if (seen != null) met(seen, s.uri)
            // Klappt es danach wieder, lag es am Foto, und das kommt nicht noch mal dran
            store.looked(odd + s.uri)
            odd.clear()
            refresh()
        }
        return true
    }
}

/** Sucht, solange diese Seite offen ist. [pause]: erst einmal ihre Bilder laden lassen. */
@Composable
internal fun MissionWatch.WhileOpen(pause: Long = 0) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(this, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            refresh()
            delay(pause)
            look()
        }
    }
}

@Composable
internal fun MissionsRoute(watch: MissionWatch, onOpen: (Uri) -> Unit, onCamera: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    watch.WhileOpen()
    MissionsScreen(watch.week, watch.looking, { u -> missionThumb(context, u) }, watch::toggle, onOpen, onCamera, onBack)
}

/** Wie es unter „Fotos“ aussieht, mit Filter und Zuschnitt; null = das Foto gibt es nicht mehr. */
private suspend fun missionThumb(context: Context, uri: Uri): Bitmap? = try {
    Darkroom.open(context, uri, 420).render(Library.edit(context, uri), border = false)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}
