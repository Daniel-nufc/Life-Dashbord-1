package app.blickwinkel.composer

import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CarouselTest {
    private fun ratio(f: Frame, w: Int, h: Int) = f.width * w / (f.height * h)

    @Test
    fun seitenPassenZumFoto() {
        assertEquals(2, Carousel.pages(4000, 3000))
        assertEquals(2, Carousel.pages(3000, 4000))
        assertEquals(4, Carousel.pages(6400, 2000))
    }

    @Test
    fun nahtloseSeitenLiegenAnEinander() {
        for ((w, h) in listOf(4000 to 3000, 3000 to 4000, 4000 to 2250)) for (n in 2..Carousel.MOST) for (shift in listOf(null, -1f, 0f, 1f)) {
            val s = Carousel.strip(w, h, n, shift = shift)
            assertTrue(s.left >= -1e-4 && s.top >= -1e-4 && s.right <= 1.0001f && s.bottom <= 1.0001f)
            val pages = Carousel.cut(s, n)
            assertEquals(n, pages.size)
            pages.forEach { assertEquals(Carousel.PAGE, ratio(it, w, h), 0.01f) }
            pages.zipWithNext { a, b -> assertEquals(a.right, b.left, 1e-4f) }
        }
    }

    @Test
    fun keineNahtGehtDurchDasMotiv() {
        // Bei vier Seiten im Panorama läge die Naht sonst genau in der Mitte
        val subject = Frame(0.45f, 0.4f, 0.1f, 0.3f)
        val s = Carousel.strip(8000, 2000, 4, listOf(subject))
        val nearest = (1..3).minOf { abs(s.left + s.width * it / 4 - subject.centerX) }
        assertTrue(nearest >= subject.width / 2 - 0.01f, "Naht nur $nearest neben der Mitte")
        assertTrue(s.left <= subject.left && s.right >= subject.right)
    }

    @Test
    fun naeherRanEndetBeimMotiv() {
        val target = Frame(0.7f, 0.6f, 0.15f, 0.2f)
        val p = Carousel.closer(4000, 3000, target)
        assertEquals(3, p.size)
        p.forEach {
            assertEquals(Carousel.PAGE, ratio(it, 4000, 3000), 0.01f)
            assertTrue(it.left >= -1e-4 && it.top >= -1e-4 && it.right <= 1.0001f && it.bottom <= 1.0001f)
        }
        assertTrue(p[0].width > 1.2f * p[1].width && p[1].width > 1.2f * p[2].width)
        assertTrue(p[2].left <= target.left && p[2].right >= target.right && p[2].top <= target.top && p[2].bottom >= target.bottom)
    }
}
