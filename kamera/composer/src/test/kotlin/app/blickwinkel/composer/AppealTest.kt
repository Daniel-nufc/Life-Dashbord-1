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

    private val folder = java.io.File(System.getProperty("models.dir"))

    @Test
    fun `was allen gefällt, zählt auch ohne eigene Entscheidungen`() {
        // Erfunden: Allen gefallen Laternen, also gerade Stellen
        val bytes = java.nio.ByteBuffer.allocate(4 * 513).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        repeat(512) { bytes.putFloat(if (it % 2 == 0) 0.05f else -0.05f) }
        bytes.putFloat(0.4f).flip()
        val crowd = Crowd(bytes)
        val notes = Appeal.notes(crowd, views - 59, emptyList(), emptyList(), worth).also { assertEquals(false, it.own) }.all
        assertEquals(worth.keys - 59, notes.keys)
        assertTrue(kotlin.math.abs(notes.values.average()) < 1e-4)
        assertTrue(notes.filter { kinds[it.key] == 0 }.values.min() > notes.filter { kinds[it.key] == 1 }.values.max())
        // Wer es andersherum mag, bekommt es andersherum
        val own = Appeal.notes(crowd, views, (1 until 20 step 2).toList(), (0 until 20 step 2).toList(), worth).also { assertTrue(it.own) }.all
        fun gap(m: Map<Int, Float>) = m.filter { kinds[it.key] == 0 }.values.average() - m.filter { kinds[it.key] == 1 }.values.average()
        assertTrue(gap(own) < gap(notes))
    }

    @Test
    fun `die mitgelieferten Gewichte passen`() {
        val file = folder.resolve("appeal.bin")
        assertEquals(4L * 513, file.length())
        val v = Crowd(java.nio.ByteBuffer.wrap(file.readBytes())).of(view(0))
        assertTrue(v.isFinite() && kotlin.math.abs(v) < 5f, "$v")
    }
}
