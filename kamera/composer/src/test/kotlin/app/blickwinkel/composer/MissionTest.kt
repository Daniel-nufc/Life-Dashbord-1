package app.blickwinkel.composer

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MissionTest {
    private fun thing(name: String?, size: Float, sure: Float = 0.5f, motif: Motif = Motif.DECOR) = Thing(name, motif, sure, size)
    private fun met(id: String, s: Seen) = Mission.byId(id)!!.met(s)

    @Test
    fun `die Bilderkennung kennt jeden Namen`() {
        val known = File(System.getProperty("models.dir"), "words.txt").readLines().filter { it.isNotBlank() }.map { it.split('|')[1] }.toSet()
        for (m in Mission.all) assertEquals(emptySet(), m.names - known, m.id)
    }

    @Test
    fun `der Katalog ist gross genug und alles hat Titel und Tipp`() {
        val all = Mission.all
        assertTrue(all.size >= 40, "${all.size}")
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.title }.toSet().size)
        for (m in all) {
            assertTrue(m.title.length in 5..36 && m.title.last() !in ".!", m.title)
            assertTrue(m.tip.length in 20..110 && m.tip.endsWith("."), m.tip)
            assertTrue(m.id.none { it == ',' || it == ':' }, m.id)
            assertTrue(m.months.isNotEmpty() && m.months.all { it in 1..12 })
        }
        assertNull(Mission.byId("gibt es nicht"))
    }

    @Test
    fun `ein leeres Foto erfuellt nichts`() = Mission.all.forEach { assertFalse(it.met(Seen()), it.id) }

    @Test
    fun `das Motiv muss deutlich und gross genug sein`() {
        assertTrue(met("vogel", Seen(listOf(thing("Möwe", 0.05f)))))
        assertFalse(met("vogel", Seen(listOf(thing("Möwe", 0.002f)))), "ein Punkt am Himmel")
        assertFalse(met("vogel", Seen(listOf(thing("Möwe", 0.05f, sure = 0.15f)))), "nur eine Vermutung")
        assertFalse(met("vogel", Seen(listOf(thing("Hund", 0.05f)))))
        assertTrue(met("bluete", Seen(listOf(thing("Blüte", 0.8f)))))
        assertFalse(met("bluete", Seen(listOf(thing("Blüte", 0.03f)))), "nicht nah genug")
    }

    @Test
    fun `Licht und Ort zaehlen mit`() {
        val lamp = listOf(thing("Laterne", 0.05f))
        assertTrue(met("laterne", Seen(lamp, dark = true)))
        assertFalse(met("laterne", Seen(lamp)), "am hellen Tag")
        assertTrue(met("abendhimmel", Seen(mood = Mood.GOLDEN, sky = 0.5f, glow = true)))
        assertFalse(met("abendhimmel", Seen(mood = Mood.SKY, sky = 0.5f)))
        val house = listOf(thing("Haus", 0.7f))
        assertTrue(met("altbau", Seen(house, sky = 0.2f)))
        assertFalse(met("altbau", Seen(house, Mood.INDOOR)), "das ist ein Zimmer")
        assertTrue(met("symmetrie", Seen(symmetric = true)))
    }

    @Test
    fun `Menschen werden gezaehlt`() {
        fun people(vararg size: Float) = Seen(size.map { thing(null, it, 0.8f, Motif.PERSON) }, sky = 0.5f)
        assertTrue(met("zwei", people(0.2f, 0.1f)))
        assertFalse(met("zwei", people(0.2f)))
        assertFalse(met("zwei", people(0.2f, 0.1f, 0.1f)))
        assertTrue(met("portraet", people(0.5f, 0.02f)))
        assertTrue(met("winzig", people(0.004f)))
        assertFalse(met("winzig", people(0.004f, 0.3f)))
        val bench = thing("Bank", 0.1f)
        assertTrue(met("bank", Seen(listOf(bench))))
        assertFalse(met("bank", Seen(listOf(bench) + people(0.1f).things)), "da sitzt schon jemand")
    }

    @Test
    fun `jede Woche drei verschiedene, fuer dieselbe Woche immer dieselben`() {
        for (week in 2900L..3000L) for (month in 1..12) {
            val a = missions(week, month, emptySet())
            assertEquals(3, a.toSet().size)
            assertEquals(3, a.map { it.theme }.toSet().size)
            assertTrue(a.all { month in it.months })
            assertEquals(a, missions(week, month, emptySet()))
        }
        assertTrue((0L until 20L).map { w -> missions(w, 5, emptySet()).map { it.id }.toSet() }.toSet().size > 10)
    }

    @Test
    fun `Weihnachten gibt es nur im Dezember und dort nur einmal je Woche`() {
        for (week in 0L..60L) {
            assertEquals(1, missions(week, 12, emptySet()).count { it.months == setOf(12) })
            for (id in listOf("schneemann", "laub", "kuerbis", "baum")) assertTrue(missions(week, 6, emptySet()).none { it.id == id })
        }
    }

    @Test
    fun `auch im zweiten Jahr verschieden, nie zweimal Schnee und lange nichts doppelt`() {
        for (start in 0L until 52L) {
            var past = emptyList<String>()
            val last = HashMap<String, Long>()
            for (week in start until start + 150) {
                // Woche 0 beginnt am 29. Dezember 1969; der Donnerstag entscheidet über den Monat
                val now = missions(week, java.time.LocalDate.ofEpochDay(week * 7).monthValue, past.toSet())
                assertEquals(3, now.map { it.theme }.toSet().size, "Woche $week: ${now.map { it.id }}")
                assertTrue(now.count { it.luck } < 2, "Woche $week")
                for (m in now) last.put(m.id, week)?.let { assertTrue(week - it >= 10, "${m.id} nach ${week - it} Wochen") }
                past = past - now.map { it.id }.toSet() + now.map { it.id }
            }
        }
    }

    @Test
    fun `erst wenn alles dran war, faengt es vorn wieder an`() {
        val done = LinkedHashSet<String>()
        val usual = Mission.all.filter { 3 in it.months }
        repeat(usual.size / 3) { w ->
            val now = missions(w.toLong(), 3, done)
            assertTrue(now.none { it.id in done }, "Woche $w")
            done += now.map { it.id }
        }
        assertTrue(usual.count { it.id !in done } < 3)
        val rest = usual.map { it.id } - done
        done += rest
        val again = missions(99, 3, done)
        assertEquals(done.first(), again[0].id)
        assertTrue(again.all { done.indexOf(it.id) < 12 }, "das Älteste zuerst")
        assertEquals(3, again.map { it.theme }.toSet().size)
    }
}
