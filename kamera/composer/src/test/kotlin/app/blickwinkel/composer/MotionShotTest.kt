package app.blickwinkel.composer

import app.blickwinkel.composer.MotionShot.Amount
import app.blickwinkel.composer.MotionShot.Trouble
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MotionShotTest {
    private val w = 320
    private val h = 200

    /** Bunte Wand mit Mustern; die Kamera wackelt und dreht sich etwas, das Bild rauscht. [more] malt etwas davor, [light] ändert die Helligkeit. */
    private fun film(count: Int = 30, shake: Float = 1f, light: (Int) -> Float = { 1f }, wall: (Int, Float, Float) -> Int = { _, u, v -> wall(u, v) }, more: (Int, Float, Float) -> Int? = { _, _, _ -> null }) = (0 until count).map { n ->
        val noise = Random(n)
        RgbImage(w, h, IntArray(w * h) { i ->
            val (u, v) = place(n, shake, i % w, i / w)
            val c = more(n, u, v) ?: wall(n, u, v)
            fun one(shift: Int) = ((c ushr shift and 255) * light(n) + noise.nextInt(-5, 6)).toInt().coerceIn(0, 255) shl shift
            255 shl 24 or one(16) or one(8) or one(0)
        })
    }

    /** Welche Stelle der Wand das Bild [n] an diesem Punkt zeigt. */
    private fun place(n: Int, shake: Float, px: Int, py: Int): Pair<Float, Float> {
        val turn = 0.01f * shake * sin(n * 0.4f)
        val x = px - w / 2f
        val y = py - h / 2f
        return x * cos(turn) - y * sin(turn) + 4 * shake * sin(n * 0.7f) + w / 2f to x * sin(turn) + y * cos(turn) + 3 * shake * cos(n * 0.5f) + h / 2f
    }

    private fun wall(u: Float, v: Float): Int {
        val a = (120 + 30 * sin(u / 9) * cos(v / 13) + 25 * sin((u + v) / 17)).toInt()
        val b = (120 + 40 * sin(u / 23 + 1) * sin(v / 11)).toInt()
        return a shl 16 or (b shl 8) or (a + b) / 2
    }

    private val red = 200 shl 16 or (30 shl 8) or 30

    /** Läuft von links nach rechts und springt dabei: Kopf, Körper, zwei Beine. */
    private fun runner(n: Int, u: Float, v: Float, count: Int = 30): Int? {
        val x = u - (30 + 260f * n / (count - 1))
        val y = v - (120 - 45 * sin(3.14f * n / (count - 1)))
        return if (hypot(x, y + 28) < 8 || abs(x) < 9 && abs(y) < 20 || abs(abs(x) - 6) < 3 && y > 0 && y < 40) red else null
    }

    private fun RgbImage.red(i: Int) = (pixels[i] ushr 16 and 255) > 150 && (pixels[i] ushr 8 and 255) < 75

    /** Wie viele getrennte Figuren zu sehen sind. */
    private fun RgbImage.figures(): Int {
        val seen = BooleanArray(pixels.size)
        var found = 0
        for (start in pixels.indices) {
            if (seen[start] || !red(start)) continue
            val stack = ArrayDeque(listOf(start))
            seen[start] = true
            var area = 0
            while (stack.isNotEmpty()) {
                val i = stack.removeLast()
                area++
                for (j in intArrayOf(i - 1, i + 1, i - width, i + width)) if (j in pixels.indices && !seen[j] && red(j)) {
                    seen[j] = true
                    stack += j
                }
            }
            if (area > width * height / 200) found++
        }
        return found
    }

    private fun good(film: List<RgbImage>): MotionShot {
        val r = MotionShot.of(film)
        assertNull(r.trouble)
        return assertNotNull(r.shot)
    }

    /** Ganze Figuren haben alle etwa gleich viele rote Punkte. */
    private fun whole(shot: MotionShot, amount: Amount, one: Int) {
        val img = shot.preview(amount)
        val area = img.pixels.indices.count { img.red(it) }
        assertTrue(area in (one * shot.count(amount) * 0.85).toInt()..(one * shot.count(amount) * 1.1).toInt(), "$amount: ${shot.count(amount)} Figuren, $area rote Punkte statt je $one")
    }

    private val one = (0 until w * h).count { runner(15, (it % w).toFloat(), (it / w).toFloat()) != null }

    @Test
    fun `der Sprung ist mehrmals zu sehen`() {
        val s = good(film { n, u, v -> runner(n, u, v) })
        assertEquals(3, s.count(Amount.FEW))
        assertEquals(5, s.count(Amount.SOME))
        assertTrue(s.count(Amount.MANY) > 6, "viele: ${s.count(Amount.MANY)}")
        for (a in listOf(Amount.FEW, Amount.SOME)) assertEquals(s.count(a), s.preview(a).figures(), "$a")
        whole(s, Amount.FEW, one)
        whole(s, Amount.SOME, one)
    }

    @Test
    fun `der Hintergrund bleibt sauber`() {
        val film = film { n, u, v -> runner(n, u, v) }
        val s = good(film)
        val p = s.Print(Amount.SOME, w, h)
        p.needs.forEach { p.add(it, film[it].pixels) }
        val img = p.image()
        assertTrue(img.width > 0.9f * w && img.height > 0.9f * h, "${img.width} x ${img.height}")
        // Alles, was nicht Figur ist, sieht so aus wie irgendwo in der Nähe an der leeren Wand
        val empty = LongShot.of(film)!!.preview(LongShot.Kind.EMPTY)
        var bad = 0
        for (y in 12 until img.height - 12 step 2) for (x in 12 until img.width - 12 step 2) {
            val c = img.pixels[y * img.width + x]
            if ((c ushr 16 and 255) - (c ushr 8 and 255) > 70) continue
            val near = (-10..10).any { dy -> (-10..10).any { dx ->
                val q = empty.pixels[(y + dy).coerceIn(0, empty.height - 1) * empty.width + (x + dx).coerceIn(0, empty.width - 1)]
                abs((c ushr 16 and 255) - (q ushr 16 and 255)) + abs((c ushr 8 and 255) - (q ushr 8 and 255)) + abs((c and 255) - (q and 255)) < 40
            } }
            if (!near) bad++
        }
        assertTrue(bad < img.width * img.height / 4 / 200, "$bad fremde Punkte")
    }

    @Test
    fun `wechselndes Licht stört nicht`() {
        val s = good(film(light = { 1f + 0.22f * sin(it * 0.35f) }) { n, u, v -> runner(n, u, v) })
        assertEquals(5, s.count(Amount.SOME))
        assertEquals(5, s.preview(Amount.SOME).figures())
    }

    @Test
    fun `wehende Blätter zählen nicht als Figur`() {
        val s = good(film { n, u, v ->
            runner(n, u, v) ?: if (v < 40 && u > 180) (if (sin((u + 5 * sin(n * 1.9f)) / 3) * sin((v + 4 * cos(n * 2.3f)) / 3) > 0) 0x205020 else 0x90c080) else null
        })
        assertTrue(s.path.last().x - s.path.first().x > 180, "verfolgt die Figur")
        assertEquals(5, s.preview(Amount.SOME).figures())
    }

    @Test
    fun `wer erst lange steht, steckt nicht als Geist im Hintergrund`() {
        // Zwei Drittel der Zeit am selben Fleck: Dort hält der Median die Figur für die Wand
        val s = good(film(36) { n, u, v -> runner(max(0, n - 22), u, v, 14) })
        assertEquals(3, s.count(Amount.FEW))
        assertEquals(3, s.preview(Amount.FEW).figures())
        whole(s, Amount.FEW, one)
    }

    @Test
    fun `schwarz vor weiß wird nicht hohl`() {
        // Schwarze Jacke vor Schnee, unten vom Bildrand angeschnitten: Dort füllt sich ein Loch nicht von selbst
        fun half(n: Int, u: Float, v: Float) = (u - (40 + 240f * n / 29)).let { x -> hypot(x, v - 75) < 13 || abs(x) < 18 && v > 88 }
        val img = good(film(shake = 0.35f, wall = { _, u, v -> (240 + 6 * sin(u / 9) * cos(v / 13) + 6 * sin((u + v) / 17)).toInt().coerceAtMost(255) * 0x10101 }) { n, u, v -> if (half(n, u, v)) 0x0A0A0A else null }).preview(Amount.SOME)
        val one = (0 until w * h).count { half(15, (it % w).toFloat(), (it / w).toFloat()) }
        val dark = img.pixels.count { (it and 255) < 60 }
        assertTrue(dark > 5 * one * 0.9, "$dark dunkle Punkte statt 5 mal $one")
    }

    @Test
    fun `ein kleiner Ball reicht`() {
        val s = good(film { n, u, v -> if (hypot(u - (20 + 9.5f * n), v - (150 - 110 * sin(3.14f * n / 29))) < 8) red else null })
        assertTrue(s.count(Amount.MANY) >= 7, "${s.count(Amount.MANY)}")
        assertEquals(s.count(Amount.FEW), 3)
    }

    @Test
    fun `groß gerechnet sieht es aus wie die Vorschau`() {
        val film = film { n, u, v -> runner(n, u, v) }
        val s = good(film)
        val p = s.Print(Amount.SOME, 2 * w, 2 * h)
        assertTrue(p.needs.size <= 6, "nur wenige große Bilder: ${p.needs}")
        // Die Reihenfolge ist egal
        p.needs.reversed().forEach { p.add(it, film[it].resample(Frame.FULL, 2 * w, 2 * h).pixels) }
        val big = p.image()
        val small = s.preview(Amount.SOME)
        assertTrue(abs(big.width / 2 - small.width) <= 2 && abs(big.height / 2 - small.height) <= 2)
        val half = big.resample(Frame.FULL, small.width, small.height)
        val off = small.pixels.indices.sumOf { abs((small.pixels[it] ushr 16 and 255) - (half.pixels[it] ushr 16 and 255)) } / small.pixels.size.toDouble()
        assertTrue(off < 6, "Abweichung $off")
        assertEquals(small.figures(), big.figures())
    }

    @Test
    fun `sagt ehrlich, warum es nicht geht`() {
        assertEquals(Trouble.SHORT, MotionShot.of(film(4) { n, u, v -> runner(n, u, v) }).trouble)
        assertEquals(Trouble.STILL, MotionShot.of(film()).trouble)
        // Winkt nur
        assertEquals(Trouble.PLACE, MotionShot.of(film { n, u, v -> if (abs(u - 160) < 14 && abs(v - 110) < 40 || hypot(u - 160 - 30 * cos(n * 0.8f), v - 70 + 12 * sin(n * 0.8f)) < 9) red else null }).trouble)
        // Jedes Bild zeigt etwas anderes
        assertEquals(Trouble.SHAKY, MotionShot.of(film(wall = { n, u, v -> wall(u * (1 + n % 7) + 90 * n, v + 40 * n) })).trouble)
        // Geschwenkt
        assertEquals(Trouble.SHAKY, MotionShot.of(film(wall = { n, u, v -> wall(u + 22 * n, v) })).trouble)
    }
}
