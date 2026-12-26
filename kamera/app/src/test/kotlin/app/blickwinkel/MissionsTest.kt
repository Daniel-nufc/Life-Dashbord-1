package app.blickwinkel

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Mission
import app.blickwinkel.composer.Motif
import app.blickwinkel.composer.Seen
import app.blickwinkel.composer.Thing
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MissionsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val berlin = ZoneId.of("Europe/Berlin")
    /** Ein Mittwoch. */
    private var day = LocalDate.of(2026, 5, 13)
    private fun at(d: LocalDate, hour: Int = 12) = d.atTime(hour, 0).atZone(berlin).toInstant().toEpochMilli()
    private fun shot(i: Int, time: Long = at(day) + i, imported: Boolean = false) = Shot(Uri.parse("content://f/$i"), time, imported)
    private val prefs = context.getSharedPreferences("missions", Context.MODE_PRIVATE)

    private val shots = mutableListOf<Shot>()
    private val asked = mutableListOf<Int>()
    private val pictures = HashMap<Int, () -> Seen?>()
    private var hot = false
    private var taken = at(day)
    private fun watch() = MissionWatch(
        context, { u -> u.lastPathSegment!!.toInt().let { asked += it; (pictures[it] ?: { Seen() })() } }, { shots.toList() }, { taken }, { day }, berlin, { hot },
    )

    /** Legt die drei der Woche fest. */
    private fun given(vararg ids: String) {
        MissionStore(context).week(day)
        prefs.edit().putString("now", ids.joinToString(",")).commit()
    }
    private fun dog() = Seen(listOf(Thing("Hund", Motif.ANIMAL, 0.6f, 0.2f)))

    @Test
    fun `die drei der Woche bleiben, auch wenn eins geschafft ist`() {
        val w = watch()
        val all = w.week.missions
        assertEquals(3, all.size)
        w.toggle(all[1])
        assertEquals(all, watch().week.missions)
        assertEquals(1, watch().week.done)
        day = LocalDate.of(2026, 5, 17)
        assertEquals("Sonntag gehoert noch dazu", all, watch().week.missions)
        day = LocalDate.of(2026, 5, 18)
        val next = watch().week
        assertEquals("Montag gibt es neue", 3, (next.missions - all.toSet()).size)
        assertEquals(0, next.done)
        assertEquals("Geschafftes zaehlt weiter", 1, next.total)
    }

    @Test
    fun `Wochen beginnen am Montag`() {
        val n = MissionStore.weekOf(LocalDate.of(2026, 5, 11))
        assertEquals(LocalDate.of(2026, 5, 11), MissionStore.startOf(n))
        assertEquals(n, MissionStore.weekOf(LocalDate.of(2026, 5, 17)))
        assertEquals(n + 1, MissionStore.weekOf(LocalDate.of(2026, 5, 18)))
    }

    @Test
    fun `selbst abhaken und wieder zuruecknehmen`() {
        val w = watch()
        val m = w.week.missions[0]
        w.toggle(m)
        assertEquals(Tick(null), w.week.ticks[m.id])
        assertEquals(1, w.week.total)
        w.toggle(m)
        assertEquals(0, w.week.done)
        assertEquals(0, w.week.total)
    }

    @Test
    fun `ein passendes neues Foto hakt den Auftrag ab, jedes wird nur einmal angesehen`() = runBlocking {
        given("hund", "turm", "uhr")
        shots += listOf(shot(1), shot(2), shot(3), shot(4, at(LocalDate.of(2026, 5, 10))))
        pictures[2] = ::dog
        val w = watch()
        w.look()
        assertEquals("das neueste zuerst, nichts von letzter Woche", listOf(3, 2, 1), asked)
        assertEquals(shots[1].uri, w.week.ticks["hund"]?.photo)
        assertEquals(1, w.week.done)
        assertFalse(w.looking)
        shots += shot(5)
        watch().look()
        assertEquals(listOf(3, 2, 1, 5), asked)
    }

    @Test
    fun `am Montag wird vom Wochenende nachgetragen`() = runBlocking {
        given("hund", "turm", "uhr")
        watch().toggle(watch().week.missions[1])
        day = LocalDate.of(2026, 5, 18)
        shots += listOf(shot(1, at(LocalDate.of(2026, 5, 17))), shot(2, at(LocalDate.of(2026, 5, 16))), shot(3, at(LocalDate.of(2026, 5, 9))))
        pictures[1] = ::dog
        pictures[3] = ::dog
        val w = watch()
        assertEquals(1, w.week.total)
        w.look()
        assertEquals(listOf("hund"), w.week.late.map { it.id })
        assertEquals("zaehlt mit, aber nicht zur neuen Woche", 2 to 0, w.week.total to w.week.done)
        assertEquals("aelter als die Vorwoche bleibt liegen", listOf(1, 2), asked)
        watch().look()
        assertEquals(listOf(1, 2), asked)
        day = LocalDate.of(2026, 5, 25)
        assertEquals(2 to emptyList<Any>(), watch().week.let { it.total to it.late })
    }

    @Test
    fun `stimmt ein Foto nicht, kommt es nicht noch einmal`() = runBlocking {
        given("hund", "turm", "uhr")
        shots += shot(1)
        pictures[1] = ::dog
        val w = watch()
        w.look()
        w.toggle(Mission.byId("hund")!!)
        w.look()
        assertEquals(0, w.week.done)
        assertEquals(listOf(1), asked)
        shots += shot(2)
        pictures[2] = ::dog
        w.look()
        assertEquals(shots[1].uri, w.week.ticks["hund"]?.photo)
    }

    @Test
    fun `stimmt ein Foto nicht, rueckt das naechste passende nach`() = runBlocking {
        given("hund", "turm", "uhr")
        shots += listOf(shot(1), shot(2), shot(3))
        pictures[3] = ::dog
        pictures[1] = ::dog
        val w = watch()
        w.look()
        val m = w.week.missions[0]
        assertEquals(Tick(shots[2].uri), w.week.ticks["hund"])
        w.toggle(m)
        assertEquals(Tick(shots[0].uri), w.week.ticks["hund"])
        w.toggle(m)
        assertNull(w.week.ticks["hund"])
        assertEquals(0, w.week.total)
    }

    @Test
    fun `ein kaputtes Foto haelt nichts auf`() = runBlocking {
        given("hund", "turm", "uhr")
        shots += (1..4).map { shot(it) }
        pictures[4] = { null }
        pictures[3] = { error("kaputt") }
        pictures[1] = ::dog
        val w = watch()
        w.look()
        assertEquals(1, w.week.done)
        w.look()
        assertEquals("auch die kaputten nicht noch einmal", listOf(4, 3, 2, 1), asked)
    }

    @Test
    fun `fehlt die KI, versucht es die App spaeter wieder`() = runBlocking {
        given("hund", "turm", "uhr")
        shots += (1..9).map { shot(it) }
        for (i in 1..9) pictures[i] = { error("Die KI fehlt") }
        val w = watch()
        w.look()
        assertEquals(3, asked.size)
        assertTrue(MissionStore(context).looked().isEmpty())
        for (i in 1..9) pictures[i] = ::dog
        w.look()
        assertEquals(shots[8].uri, w.week.ticks["hund"]?.photo)
    }

    @Test
    fun `Geholtes zaehlt nur, wenn es aus dieser Woche ist`() = runBlocking {
        given("hund", "turm", "uhr")
        shots += shot(1, imported = true)
        pictures[1] = ::dog
        taken = at(LocalDate.of(2024, 5, 13))
        watch().look()
        assertTrue(asked.isEmpty())
        shots += shot(2, imported = true)
        pictures[2] = ::dog
        taken = at(day, 9)
        val w = watch()
        w.look()
        assertEquals(listOf(2), asked)
        assertEquals(1, w.week.done)
    }

    @Test
    fun `ein altes Foto unter eigenem Namen zaehlt nicht`() = runBlocking {
        given("hund", "turm", "uhr")
        shots += shot(1)
        pictures[1] = ::dog
        taken = at(LocalDate.of(2024, 5, 13))
        watch().look()
        assertTrue("geteilt, aufgeraeumt oder vom alten Handy", asked.isEmpty())
        shots += shot(2)
        pictures[2] = ::dog
        taken = Long.MAX_VALUE
        val w = watch()
        w.look()
        assertEquals("ohne Angabe ist eine eigene Aufnahme neu", shots[1].uri, w.week.ticks["hund"]?.photo)
    }

    @Test
    fun `ist alles geschafft oder das Handy warm, ruht die Suche`() = runBlocking {
        given("hund", "turm", "uhr")
        shots += shot(1)
        hot = true
        val w = watch()
        w.look()
        hot = false
        w.week.missions.forEach(w::toggle)
        w.look()
        assertTrue(asked.isEmpty())
        assertTrue(w.week.complete)
    }

    @Test
    fun `abgebrochen geht es beim selben Foto weiter`() = runBlocking {
        given("hund", "turm", "uhr")
        shots += listOf(shot(1), shot(2))
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val w = MissionWatch(context, { calls++; if (calls == 2) gate.await(); Seen() }, { shots }, { taken }, { day }, berlin, { false })
        val job = launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) { w.look() }
        assertTrue(w.looking)
        job.cancelAndJoin()
        assertFalse(w.looking)
        assertEquals(1, MissionStore(context).looked().size)
        w.look()
        assertEquals(3, calls)
        assertEquals(2, MissionStore(context).looked().size)
    }

    @Test
    fun `ein gestrichener Auftrag wird ersetzt`() {
        given("hund", "gibt es nicht mehr", "uhr")
        val now = watch().week.missions.map { it.id }
        assertEquals(3, now.toSet().size)
        assertTrue("hund" in now && "uhr" in now)
        assertEquals(now, watch().week.missions.map { it.id })
        assertEquals("der Ersatz gilt als dran gewesen", now.toSet(), prefs.getString("past", "")!!.split(',').takeLast(3).toSet())
        assertNull(Mission.byId("gibt es nicht mehr"))
    }

    @Test
    fun `die Zeile unter Fotos`() {
        val all = listOf("hund", "turm", "uhr").map { Mission.byId(it)!! }
        fun text(n: Int) = missionText(MissionWeek(1, all, all.take(n).associate { it.id to Tick(null) }, n))
        assertEquals(listOf("Drei Ideen für diese Woche", "1 von 3 geschafft", "2 von 3 geschafft", "Alle drei geschafft"), (0..3).map(::text))
    }
}
