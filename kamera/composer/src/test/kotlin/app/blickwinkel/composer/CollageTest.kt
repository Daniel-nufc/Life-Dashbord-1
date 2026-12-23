package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CollageTest {
    @Test
    fun felderLiegenGleichmaessigUndOhneUeberlappung() {
        for (n in 2..4) for (f in listOf(Format.STORY, Format.POST)) for (gap in listOf(0f, 0.03f)) {
            val all = Collage.cells(n, f.ratio, gap)
            assertEquals(n, all.size)
            for (a in all) for (b in all) if (a !== b) assertTrue(a.nested(b) < 0.001f, "$n $f überlappt")
            assertEquals(gap, all.minOf { it.left }, 0.001f)
            assertEquals(1 - gap, all.maxOf { it.right }, 0.001f)
            assertEquals(gap * f.ratio, all.minOf { it.top }, 0.001f)
            assertEquals(1 - gap * f.ratio, all.maxOf { it.bottom }, 0.001f)
            assertEquals(all.maxOf { it.area }, all.first().area, 0.001f)
            // Kein Feld so schmal, dass von einem Hochkant-Foto nur ein Streifen bleibt
            for (c in all) assertTrue(c.width * f.ratio / c.height > 0.38f, "$n $f $c")
        }
    }

    @Test
    fun derKopfBleibtDrauf() {
        // Querfeld aus einem Hochkant-Foto, Kopf ganz oben
        val c = Collage.cover(900, 1200, 1.2f, 0.5f, 0.12f)
        assertEquals(1.2f, c.width * 900 / (c.height * 1200), 0.01f)
        assertTrue(0.12f in c.top..c.bottom && c.top >= 0f && c.right <= 1.001f)
        val side = Collage.cover(1600, 900, 0.5f, 0.9f, 0.5f)
        assertTrue(0.9f in side.left..side.right && side.right <= 1.001f)
    }
}
