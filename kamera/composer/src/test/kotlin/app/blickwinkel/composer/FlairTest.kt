package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FlairTest {
    private var n = 0
    private fun Flair.took(mood: Mood, look: Look, times: Int = 1, amount: Float = 0.8f) =
        (1..times).fold(this) { f, _ -> f.with(Pick("content://foto/${n++}", mood, look, amount)) }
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
    fun `andere Stimmungen drehen allein nichts um`() {
        var f = Flair()
        for (m in Mood.entries - Mood.FOOD) f = f.took(m, Look.KINO, 14)
        assertEquals(looksFor(Mood.FOOD).first().first, f.first(Mood.FOOD))
        assertEquals(looksFor(Mood.FOOD).map { it.second }, Flair().took(Mood.INDOOR, Look.LECKER, 9, 0.2f).order(Mood.FOOD, looksFor(Mood.FOOD)).map { it.second })
    }

    @Test
    fun `eine Sicherung kommt dazu, das Neue gilt mehr`() {
        val old = Flair().took(Mood.CITY, Look.DIA, 20)
        val here = Flair().took(Mood.CITY, Look.KINO)
        assertEquals(21, here.after(old).count)
        assertEquals(Look.DIA, here.after(old).first(Mood.CITY))
        assertEquals(old.toString(), old.after(old).toString())
        assertTrue(here.after(old).toString().lines().last().contains("KINO"))
    }

    @Test
    fun `jedes Foto zählt einmal und Original gar nicht`() {
        val again = (1..9).fold(Flair()) { f, _ -> f.with(Pick("a", Mood.GOLDEN, Look.KLAR, 0.8f)) }
        assertEquals(1, again.count)
        assertEquals(Look.AUTO, again.first(Mood.GOLDEN))
        assertEquals(0, Flair().took(Mood.GOLDEN, Look.ORIGINAL, 5).took(Mood.GOLDEN, Look.KINO, amount = 0f).count)
    }

    @Test
    fun `die Stärke wandert mit`() {
        val f = Flair().took(Mood.CITY, Look.KINO, 8, amount = 0.4f)
        val now = f.order(Mood.CITY, looksFor(Mood.CITY)).first { it.first == Look.KINO }.second
        assertTrue(now in 0.4f..0.5f, "$now")
        assertEquals(0.9f, f.amount(Mood.CITY, Look.AUTO, 0.9f))
    }

    @Test
    fun `merken und wieder lesen`() {
        val f = Flair().took(Mood.GOLDEN, Look.KINO, 3, 0.55f).took(Mood.FOOD, Look.LECKER)
        assertEquals(f.toString(), Flair.of(f.toString()).toString())
        assertEquals(4, Flair.of(f.toString()).count)
        assertEquals(0, Flair.of("Quatsch\nGOLDEN;WEG;0.5;x\nGOLDEN;KINO;NaN;x\n").count)
    }
}
