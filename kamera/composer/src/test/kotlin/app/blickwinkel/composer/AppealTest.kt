package app.blickwinkel.composer

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppealTest {
    private val chance = Random(4)
    /** Alle Fotos haben viel gemeinsam, [kind] macht den Unterschied: 0 = Laternen, 1 = Blumen. */
    private fun view(kind: Int) = View.of(FloatArray(View.SIZE) { i -> 0.6f + 0.25f * (if (i % 2 == kind) 1 else 0) + 0.3f * chance.nextFloat() })
    private val kinds = (0 until 60).associateWith { it % 2 }
    private val views = kinds.mapValues { view(it.value) }
    /** Die übliche Note mag Blumen ein wenig lieber. */
    private val worth = (20 until 60).associateWith { 0.7f + 0.03f * kinds.getValue(it) + 0.05f * chance.nextFloat() }

    @Test
    fun `was Behaltenem gleicht kommt nach vorn`() {
        val bonus = Appeal.learn(views, (0 until 20 step 2).toList(), (1 until 20 step 2).toList(), worth)
        assertEquals(worth.keys, bonus.keys)
        val first = worth.keys.sortedByDescending { worth.getValue(it) + bonus.getValue(it) }.take(20)
        assertTrue(first.count { kinds[it] == 0 } >= 18, "$first")
    }

    @Test
    fun `ohne genug Entscheidungen beider Art bleibt alles stehen`() {
        assertTrue(Appeal.learn(views, (0 until 20).toList(), emptyList(), worth).isEmpty())
        assertTrue(Appeal.learn(views, listOf(0, 2, 4, 6), listOf(1, 3, 5), worth).isEmpty())
        assertTrue(Appeal.learn(views - (0 until 20).toSet(), (0 until 10).toList(), (10 until 20).toList(), worth).isEmpty())
    }

    @Test
    fun `gleiche Fotos und gleiche Noten bringen nichts durcheinander`() {
        val same = views.mapValues { views.getValue(0) }
        assertTrue(Appeal.learn(same, (0 until 10).toList(), (10 until 20).toList(), worth).values.all { it.isFinite() })
        assertTrue(Appeal.learn(views, (0 until 10).toList(), (10 until 20).toList(), worth.mapValues { 0.8f }).values.all { it == 0f })
    }

    @Test
    fun `der Eindruck übersteht das Merken`() {
        val v = view(1)
        assertContentEquals(v.bytes(), View.of(v.bytes()).bytes())
    }
}
