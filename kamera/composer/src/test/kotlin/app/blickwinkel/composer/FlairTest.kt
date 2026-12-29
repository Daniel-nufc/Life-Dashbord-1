package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FlairTest {
    private var n = 0
    private fun Flair.took(mood: Mood, look: Look, times: Int = 1, amount: Float = 0.8f, own: Boolean = true) =
        (1..times).fold(this) { f, _ -> f.with(Pick("content://foto/${n++}", mood, look, amount, own)) }
    private fun Flair.first(mood: Mood) = order(mood, looksFor(mood)).first().first

    @Test
    fun `ohne Entscheidungen bleibt alles, wie es ist`() {
        for (m in Mood.entries) assertEquals(looksFor(m), Flair().order(m, looksFor(m)))
    }

    @Test
    fun `zweimal selbst gewählt reicht, einmal nicht`() {
        val second = looksFor(Mood.GOLDEN)[1].first
        assertEquals(Look.AUTO, Flair().took(Mood.GOLDEN, second).first(Mood.GOLDEN))
        assertEquals(second, Flair().took(Mood.GOLDEN, second, 2).first(Mood.GOLDEN))
    }

    @Test
    fun `ein ganz anderer Filter kommt dazu und verdrängt nur den letzten`() {
        val usual = looksFor(Mood.FOOD)
        val f = Flair().took(Mood.FOOD, Look.SW, 5)
        val now = f.order(Mood.FOOD, usual)
        assertEquals(Look.SW, now.first().first)
        assertEquals(usual.take(3).map { it.first }, now.drop(1).map { it.first })
    }

    @Test
    fun `jede Stimmung behält ihren eigenen Filter`() {
        val f = Flair().took(Mood.GOLDEN, Look.KINO, 6)
        assertEquals(Look.KINO, f.first(Mood.GOLDEN))
        for (m in Mood.entries - Mood.GOLDEN) assertEquals(looksFor(m).first().first, f.first(m), "$m")
        assertEquals(listOf(Mood.GOLDEN to Look.KINO), f.habits())
    }

    @Test
    fun `der Geschmack darf sich ändern`() {
        val f = Flair().took(Mood.CITY, Look.KINO, 20)
        assertEquals(Look.KINO, f.first(Mood.CITY))
        assertEquals(Look.DIA, f.took(Mood.CITY, Look.DIA, 12).first(Mood.CITY))
    }

    @Test
    fun `hingenommene Vorschläge verstellen den Weg nicht`() {
        val second = looksFor(Mood.PEOPLE)[1].first
        val f = Flair().took(Mood.PEOPLE, Look.AUTO, 30, own = false)
        assertEquals(Look.AUTO, f.first(Mood.PEOPLE))
        assertEquals(second, f.took(Mood.PEOPLE, second, 6).first(Mood.PEOPLE))
    }

    @Test
    fun `jedes Foto zählt einmal und Original gar nicht`() {
        val again = (1..9).fold(Flair()) { f, _ -> f.with(Pick("a", Mood.GOLDEN, Look.KLAR, 0.8f)) }
        assertEquals(1, again.count)
        assertEquals(Look.AUTO, again.first(Mood.GOLDEN))
        assertEquals(0, Flair().took(Mood.GOLDEN, Look.ORIGINAL, 5).count)
    }

    @Test
    fun `die Stärke wandert mit`() {
        val f = Flair().took(Mood.CITY, Look.KINO, 8, amount = 0.4f)
        val now = f.order(Mood.CITY, looksFor(Mood.CITY)).first { it.first == Look.KINO }.second
        assertTrue(now in 0.4f..0.5f, "$now")
        assertEquals(0.9f, f.amount(Look.AUTO, 0.9f))
    }

    @Test
    fun `merken und wieder lesen`() {
        val f = Flair().took(Mood.GOLDEN, Look.KINO, 3, 0.55f).took(Mood.FOOD, Look.LECKER, own = false)
        assertEquals(f.toString(), Flair.of(f.toString()).toString())
        assertEquals(4, Flair.of(f.toString()).count)
        assertEquals(0, Flair.of("Quatsch\nGOLDEN;WEG;0.5;1;x\nGOLDEN;KINO;NaN;1;x\n").count)
    }
}
