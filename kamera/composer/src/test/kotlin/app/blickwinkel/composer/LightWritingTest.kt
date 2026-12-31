package app.blickwinkel.composer

import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LightWritingTest {
    private val w = 180
    private val h = 240

    private fun hand(i: Int, count: Int, shake: Float, wander: Float) = shake * sin(i * 0.35f) + wander * i / count to shake * cos(i * 0.23f) - 0.5f * wander * i / count

    /** Nacht mit ein paar festen Lampen; das Handy wackelt um [shake] Punkte und wandert um [wander], [light] sagt, wo es in Bild i leuchtet. */
    private fun film(count: Int = 60, shake: Float = 0f, wander: Float = 0f, light: (Int) -> List<Pair<Float, Float>>): List<RgbImage> {
        val town = Random(3).let { r -> List(26) { 10 + r.nextInt(w - 20) to 170 + r.nextInt(60) } }
        return List(count) { i ->
            val (dx, dy) = hand(i, count, shake, wander)
            val spots = light(i).map { Triple(it.first + dx, it.second + dy, 5f) } + town.map { Triple(it.first + dx, it.second + dy, 1.2f) }
            RgbImage(w, h, IntArray(w * h) { k ->
                val v = (10 + 245 * (spots.maxOfOrNull { (x, y, r) -> (r + 0.5f - hypot(k % w - x, k / w - y)).coerceIn(0f, 1f) } ?: 0f)).toInt()
                (255 shl 24) or (v shl 16) or (v shl 8) or v
            })
        }
    }

    /** Eine Schleife, von links nach rechts geschrieben. */
    private fun loop(t: Float) = 35 + 110 * t + 18 * sin(4 * PI.toFloat() * t) to 90 - 40 * sin(3 * PI.toFloat() * t)

    @Test
    fun `erkennt Schrift, auch wenn das Licht vorher stillsteht`() {
        assertFalse(assertNotNull(LightWriting.find(film { listOf(loop(it / 59f)) })).backwards)
        assertTrue(assertNotNull(LightWriting.find(film { listOf(loop(1 - it / 59f)) })).backwards)
        assertNotNull(LightWriting.find(film(80) { listOf(loop(((it - 45) / 34f).coerceIn(0f, 1f))) }))
    }

    @Test
    fun `haelt Funken, Lampen und einzelne Autos nicht fuer Schrift`() {
        val r = Random(5)
        assertNull(LightWriting.find(film { listOf(20 + 140 * r.nextFloat() to 20 + 130 * r.nextFloat()) }))
        assertNull(LightWriting.find(film { emptyList() }))
        assertNull(LightWriting.find(film { listOf(5 + 2.9f * it to 120f) }), "faehrt nur vorbei")
        assertNull(LightWriting.find(film { listOf(90f to 100f) }))
        assertNull(LightWriting.find(film(5) { listOf(loop(it / 4f)) }))
    }

    @Test
    fun `die Schrift bleibt trotz Wackeln und Wandern ganz`() {
        for ((shake, wander) in listOf(5f to 0f, 1f to 18f, 3f to -14f)) {
            val small = film(shake = shake, wander = wander) { listOf(loop(it / 59f)) }
            val shot = LightWriting.lay(small, null, assertNotNull(LightWriting.find(small)))
            assertEquals(small.size, shot.good.size)
            // Bis auf eine gemeinsame Verschiebung muss herauskommen, was die Hand gemacht hat
            val off = small.indices.map { i -> hand(i, 60, shake, wander).let { (x, y) -> shot.drifts[i]!!.x * w - x to shot.drifts[i]!!.y * w - y } }
            val mx = off.map { it.first }.sorted()[30]
            val my = off.map { it.second }.sorted()[30]
            off.forEachIndexed { i, (x, y) -> assertTrue(hypot(x - mx, y - my) < 2f, "Bild $i bei $shake und $wander: ${x - mx} ${y - my}") }
        }
    }
}
