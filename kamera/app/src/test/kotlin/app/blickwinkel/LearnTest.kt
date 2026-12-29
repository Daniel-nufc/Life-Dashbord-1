package app.blickwinkel

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mood
import app.blickwinkel.composer.View
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Was die App sich von einem merkt. */
@RunWith(AndroidJUnit4::class)
class LearnTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun uri(i: Int) = Uri.parse("content://media/external/images/media/$i")

    @Test
    fun `gespeicherte Filter bleiben gemerkt und lassen sich vergessen`() {
        val e = Edit(look = Look.KINO, amount = 0.6f, mood = Mood.GOLDEN)
        repeat(4) { Likes.finished(context, uri(it), e) }
        // Ohne Stimmung und im Original gibt es nichts zu lernen
        Likes.finished(context, uri(8), e.copy(mood = null))
        Likes.finished(context, uri(9), e.copy(look = Look.ORIGINAL))
        assertEquals(4, Brain.flair.count)
        Brain.flair = app.blickwinkel.composer.Flair()
        Likes.apply(context)
        assertEquals(4, Brain.flair.count)
        assertEquals("Gelernt: Kino für Abendlicht.", Likes.summary(Brain.flair))
        assertEquals("Dein Filter für: Abendlicht", Likes.reason(Brain.flair, Mood.GOLDEN, e))
        assertEquals("Filter passt zu: Abendlicht", Likes.reason(Brain.flair, Mood.GOLDEN, e.copy(look = Look.ORIGINAL)))
        assertEquals("Filter passt zu: Essen", Likes.reason(Brain.flair, Mood.FOOD, e))
        Likes.forgetFlair(context)
        assertEquals(0, Likes.flair(context).count + Brain.flair.count)
    }

    @Test
    fun `halber Eintrag im Zwischenspeicher verdirbt den Rest nicht`() {
        val f = File(context.cacheDir, "probe.bin").apply { delete() }
        fun entry(k: Int) = ByteArray(20) { k.toByte() } + View.of(FloatArray(View.SIZE) { (it % 7 - k) / 10f }).bytes()
        f.writeBytes(entry(1) + entry(2).copyOf(300))
        assertEquals(1, Impressions.read(f).size)
        f.appendBytes(entry(3))
        val all = Impressions.read(f)
        assertEquals(setOf("01".repeat(20), "03".repeat(20)), all.keys)
        assertTrue(all.getValue("03".repeat(20)).bytes().contentEquals(entry(3).drop(20).toByteArray()))
    }

    @Test
    fun `der eigene Geschmack ordnet um, aber wirft nichts weg`() {
        val found = (1..4).map { Treasure(uri(it), it * 1L, 1f - it / 10f, "", Edit()) }
        assertEquals(listOf(4, 1, 2, 3), Treasures.favored(found, mapOf(uri(4) to 0.5f)).map { it.uri.lastPathSegment!!.toInt() })
        assertEquals(found, Treasures.favored(found, emptyMap()))
    }

    @Test
    fun `nur eine echte Wahl des Filters zählt`() {
        val e = Edit(look = Look.AUTO, amount = 0.9f)
        assertTrue(e.use(Look.KINO).picksLook(e))
        assertTrue(e.copy(amount = 0.5f).picksLook(e))
        // Ein Fund bringt seinen Filter mit, gemeint war der Ausschnitt
        assertEquals(false, e.copy(look = Look.KLAR, cropZoom = 2f).picksLook(e))
        assertEquals(false, e.copy(blur = 0.6f, flip = true).picksLook(e))
    }
}
