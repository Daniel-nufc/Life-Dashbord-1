package app.blickwinkel.composer

import app.blickwinkel.composer.LivingShot.Area
import app.blickwinkel.composer.LivingShot.Loop
import app.blickwinkel.composer.LivingShot.Trouble
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LivingShotTest {
    private val w = 320
    private val h = 200
    private val fps = 15

    /** Bunte Wand; die Kamera wackelt und dreht sich etwas, das Bild rauscht. [more] malt etwas davor, [light] ändert die Helligkeit. */
    private fun film(count: Int = 50, shake: Float = 1f, light: (Int) -> Float = { 1f }, wall: (Int, Float, Float) -> Int = { _, u, v -> wall(u, v) }, more: (Int, Float, Float) -> Int? = { _, _, _ -> null }) = (0 until count).map { n ->
        val noise = Random(n)
        val turn = 0.008f * shake * sin(n * 0.4f)
        RgbImage(w, h, IntArray(w * h) { i ->
            val x = i % w - w / 2f
            val y = i / w - h / 2f
            val u = x * cos(turn) - y * sin(turn) + 3 * shake * sin(n * 0.7f) + w / 2f
            val v = x * sin(turn) + y * cos(turn) + 2 * shake * cos(n * 0.5f) + h / 2f
            val c = more(n, u, v) ?: wall(n, u, v)
            fun one(shift: Int) = ((c ushr shift and 255) * light(n) + noise.nextInt(-4, 5)).toInt().coerceIn(0, 255) shl shift
            255 shl 24 or one(16) or one(8) or one(0)
        })
    }

    private fun wall(u: Float, v: Float): Int {
        val a = (120 + 30 * sin(u / 9) * cos(v / 13) + 25 * sin((u + v) / 17)).toInt()
        val b = (120 + 40 * sin(u / 23 + 1) * sin(v / 11)).toInt()
        return a shl 16 or (b shl 8) or (a + b) / 2
    }

    private fun pond(u: Float, v: Float) = u in 170f..290f && v in 100f..170f

    /** Wellen, die sich nie ganz wiederholen. */
    private fun water(n: Int, u: Float, v: Float): Int? {
        if (!pond(u, v)) return null
        val k = (110 + 35 * sin(u / 7 + n * 0.31f) + 30 * sin(v / 5 - n * 0.23f + u / 31) + 20 * sin((u - v) / 4 + n * 0.47f)).toInt()
        return k / 2 shl 16 or (k shl 8) or (k + 40).coerceAtMost(255)
    }

    /** Eine Figur, die einmal quer durchläuft, dicht über dem Wasser. */
    private fun walker(at: Float, u: Float, v: Float) = if (abs(u - at) < 9 && abs(v - 66) < 30 || hypot(u - at, v - 28) < 8) 0xC81E1E else null

    private fun good(film: List<RgbImage>): LivingShot {
        val r = LivingShot.of(film, fps)
        assertNull(r.trouble)
        return assertNotNull(r.shot)
    }

    private fun mix(p: Int, q: Int, k: Float): Int {
        fun one(shift: Int) = ((p ushr shift and 255) * (1 - k) + (q ushr shift and 255) * k).roundToInt() shl shift
        return 255 shl 24 or one(16) or one(8) or one(0)
    }

    /** Eine ganze Runde des fertigen Films, klein. */
    private fun LivingShot.round(area: Area, loop: Loop, still: Int): List<IntArray> = (0 until loop.round).map { step ->
        val l = loop.at(step)
        val a = small(l.frame).pixels
        val b = small(l.over).pixels
        val s = small(still).pixels
        IntArray(s.size) { i -> mix(s[i], mix(a[i], b[i], l.share), area.v[i]) }
    }

    /** Wie viel sich im Bereich von jedem Bild zum nächsten ändert; das letzte ist der Sprung an den Anfang. */
    private fun steps(round: List<IntArray>, area: Area): List<Double> = round.indices.map { k ->
        val p = round[k]
        val q = round[(k + 1) % round.size]
        area.v.indices.filter { area.v[it] > 0.5f }.let { on -> on.sumOf { i -> abs((p[i] ushr 8 and 255) - (q[i] ushr 8 and 255)) } / on.size.toDouble() }
    }

    private fun List<Double>.usual() = sorted()[size / 2]

    /** Anteil der Punkte, die an der richtigen Stelle beweglich oder fest sind: im Wasser und deutlich daneben. */
    private fun covers(s: LivingShot, area: Area, inside: (Float, Float) -> Boolean): Pair<Float, Float> {
        var hit = 0
        var all = 0
        var wrong = 0
        var out = 0
        for (y in 0 until s.height) for (x in 0 until s.width) {
            val u = (s.crop.left + (x + 0.5f) / s.width * s.crop.width) * w
            val v = (s.crop.top + (y + 0.5f) / s.height * s.crop.height) * h
            val on = area.v[y * s.width + x] > 0.5f
            if (inside(u, v)) {
                all++
                if (on) hit++
            } else if ((-14..14 step 7).none { a -> (-14..14 step 7).any { b -> inside(u + a, v + b) } }) {
                out++
                if (on) wrong++
            }
        }
        return hit / all.toFloat() to wrong / out.toFloat()
    }

    @Test
    fun `findet das Wasser und nicht den, der einmal durchlaeuft`() {
        val s = good(film { n, u, v -> water(n, u, v) ?: walker(-10 + 9f * n, u, v) })
        val (hit, wrong) = covers(s, s.suggestion, ::pond)
        assertTrue(hit > 0.97f, "vom Wasser fehlt etwas: $hit")
        assertTrue(wrong < 0.004f, "bewegt sich daneben: $wrong")
        assertTrue(s.alive(s.suggestion))
    }

    @Test
    fun `Autos, die dauernd vorbeifahren, zaehlen als ein Bereich`() {
        // Alle 14 Bilder kommt eins, dazwischen ist die Straße leer
        val s = good(film(60) { n, u, v -> if (v in 120f..150f && ((u - 11f * n) % 154 + 154) % 154 < 46) 0xE0E0D0 else null })
        val (hit, wrong) = covers(s, s.suggestion) { u, v -> v in 122f..148f && u in 20f..300f }
        assertTrue(hit > 0.95f && wrong < 0.02f, "$hit, daneben $wrong")
    }

    @Test
    fun `das Ende laeuft ohne Sprung in den Anfang`() {
        val s = good(film { n, u, v -> water(n, u, v) })
        val a = s.suggestion
        val l = s.loop(a)
        assertTrue(l.length >= fps && l.needs.last < s.count, "$l")
        val still = s.still(a)
        val steps = steps(s.round(a, l, still), a)
        assertTrue(steps.last() < 1.15 * steps.usual(), "Sprung ${steps.last()}, sonst ${steps.usual()}")
        assertTrue(steps.max() < 1.6 * steps.usual(), "ruckt: ${steps.max()}, sonst ${steps.usual()}")
        // Gegenprobe: Ohne den weichen Übergang gäbe es einen Sprung
        val hard = steps(s.round(a, l.copy(fade = 0), still), a)
        assertTrue(hard.last() > 1.5 * hard.usual(), "Gegenprobe: ${hard.last()}, sonst ${hard.usual()}")
        // Hin und zurück hat gar keinen
        val swing = steps(s.round(a, l.copy(swing = true), still), a)
        assertTrue(swing.last() < 1.3 * swing.usual() && swing.max() < 1.6 * swing.usual(), "$swing")
    }

    @Test
    fun `was sich wiederholt, wird genau dort geschlossen`() {
        // Eine Fahne, die alle 17 Bilder wieder gleich steht
        val s = good(film(55) { n, u, v -> (u - 40).takeIf { it in 0f..90f }?.let { x -> (v - 60 - 14 * x / 90 * sin(x / 12 - n * 6.2832f / 17)).takeIf { it in 0f..50f }?.let { y -> if ((y / 13).toInt() % 2 == 0) 0xD02020 else 0xF0F0E0 } } })
        val l = s.loop(s.suggestion)
        assertEquals(0, l.length % 17, "$l")
        assertTrue(l.fade <= 4, "passt genau, da reicht ein kurzer Übergang: $l")
    }

    @Test
    fun `was steht, steht wirklich`() {
        // Alle Bilder liegen genau aufeinander, obwohl die Kamera wackelt: Neben dem Wasser ändert sich nur das Rauschen
        val s = good(film { n, u, v -> water(n, u, v) })
        assertTrue(s.width > 0.9f * w, "${s.width}")
        val still = s.small(s.count / 2).pixels
        var off = 0.0
        var n = 0
        for (k in 0 until s.count step 7) if (k != s.count / 2) for (i in still.indices step 3) if (s.suggestion.v[i] == 0f) {
            off += abs((s.small(k).pixels[i] ushr 8 and 255) - (still[i] ushr 8 and 255))
            n++
        }
        assertTrue(off / n < 3.2, "im Schnitt ${off / n}")
    }

    @Test
    fun `wechselndes Licht pulsiert nicht im Wasser`() {
        val light = { n: Int -> 1f + 0.2f * sin(n * 0.5f) }
        val film = film(light = light) { n, u, v -> water(n, u, v) }
        val s = good(film)
        val (hit, wrong) = covers(s, s.suggestion, ::pond)
        assertTrue(hit > 0.95f && wrong < 0.01f, "$hit, daneben $wrong")
        // Mittlere Helligkeit der Wand, Bild für Bild
        val wall = s.suggestion.v.indices.filter { s.suggestion.v[it] == 0f }
        val bright = (0 until s.count).map { k -> wall.sumOf { s.small(k).pixels[it] ushr 8 and 255 } / wall.size.toDouble() }
        assertTrue(bright.max() - bright.min() < 1.5, "schwankt um ${bright.max() - bright.min()}")
        // Und groß genauso
        val k = (0 until film.size).maxBy { light(it) }.coerceIn(s.first, s.first + s.count - 1) - s.first
        val big = s.big(k, film[s.first + k].pixels, w, h, s.width, s.height)
        assertTrue(big.indices.all { abs((big[it] ushr 8 and 255) - (s.small(k).pixels[it] ushr 8 and 255)) <= 1 })
    }

    @Test
    fun `kein halber Mensch bleibt stehen`() {
        // Jemand läuft im ersten Drittel hinter dem Wasser vorbei, danach ist es dort leer
        fun at(n: Int) = 150 + 9f * n
        val s = good(film(54) { n, u, v -> water(n, u, v) ?: if (n < 20 && abs(u - at(n)) < 12 && v in 50f..120f) 0xC81E1E else null })
        val k = s.first + s.still(s.suggestion)
        assertTrue(k !in 0 until 20, "Bild $k")
        // Gegenprobe: Auf den ersten Bildern ist er wirklich zu sehen
        fun red(k: Int) = s.small(k).pixels.count { (it ushr 16 and 255) > 170 && (it ushr 8 and 255) < 60 }
        assertTrue(red(s.still(s.suggestion)) == 0 && red(8) > 300, "${red(8)}")
    }

    @Test
    fun `Malen macht den Bereich groesser und kleiner`() {
        val s = good(film { n, u, v -> water(n, u, v) })
        val a = s.suggestion
        val more = a.paint(Stroke(listOf(0.1f to 0.2f, 0.3f to 0.2f), 0.05f), true)
        fun Area.at(x: Float, y: Float) = v[(y * height).toInt() * width + (x * width).toInt()]
        assertEquals(1f, more.at(0.2f, 0.2f))
        assertEquals(0f, more.at(0.2f, 0.35f))
        assertTrue(more.v.count { it > 0.02f && it < 0.98f } > a.v.count { it > 0.02f && it < 0.98f }, "weicher Rand")
        assertEquals(a.at(0.7f, 0.65f), more.at(0.7f, 0.65f))
        val less = more.paint(Stroke(listOf(0.1f to 0.2f, 0.3f to 0.2f), 0.09f), false)
        assertTrue(less.v.indices.all { abs(less.v[it] - a.v[it]) < 0.01f || a.v[it] > 0f })
        // Nur dort gemalt, wo alles steht
        val none = Area(s.width, s.height, FloatArray(s.width * s.height))
        assertTrue(none.empty && !a.empty)
        val calm = none.paint(Stroke(listOf(0.1f to 0.2f), 0.08f), true)
        assertFalse(calm.empty)
        assertFalse(s.alive(calm))
        // Auch damit läuft es rund und stürzt nicht ab
        assertTrue(s.loop(calm).needs.last < s.count && s.still(calm) in 0 until s.count)
    }

    @Test
    fun `eine Runde laeuft richtig herum`() {
        val l = Loop(5, 10, 3)
        assertEquals((5..14).toList(), (0 until 10).map { l.at(it).frame })
        assertEquals(l.at(0).frame, l.at(10).frame)
        // Nach dem letzten kommt zu Beginn vor allem das, was wirklich danach kam
        assertEquals(15, l.at(0).over)
        assertTrue(l.at(0).share > 0.8f && l.at(1).share in 0.4f..0.6f && l.at(2).share < 0.2f && l.at(3).share == 0f)
        assertEquals(5..17, l.needs)
        val s = l.copy(swing = true)
        assertEquals((5..14).toList() + (13 downTo 6), (0 until s.round).map { s.at(it).frame })
        assertEquals(5..14, s.needs)
        assertEquals(listOf(9, 1, 2), listOf(l.times(15, 6f), Loop(0, 90, 5).times(15, 6f), Loop(0, 89, 5).times(15, 6f)))
    }

    @Test
    fun `gross gerechnet liegt alles an derselben Stelle`() {
        val film = film { n, u, v -> water(n, u, v) }
        val s = good(film)
        val k = 7
        val big = s.big(k, film[s.first + k].resample(Frame.FULL, 2 * w, 2 * h).pixels, 2 * w, 2 * h, 2 * s.width, 2 * s.height)
        val half = RgbImage(2 * s.width, 2 * s.height, big).resample(Frame.FULL, s.width, s.height)
        val off = half.pixels.indices.sumOf { abs((half.pixels[it] ushr 8 and 255) - (s.small(k).pixels[it] ushr 8 and 255)) } / half.pixels.size.toDouble()
        assertTrue(off < 3, "$off")
    }

    @Test
    fun `sagt ehrlich, warum es nicht geht`() {
        assertEquals(Trouble.SHORT, LivingShot.of(film(15) { n, u, v -> water(n, u, v) }, fps).trouble)
        assertEquals(Trouble.STILL, LivingShot.of(film(), fps).trouble)
        assertEquals(Trouble.STILL, LivingShot.of(film(light = { 1f + 0.2f * sin(it * 0.5f) }), fps).trouble)
        assertEquals(Trouble.ONCE, LivingShot.of(film { n, u, v -> walker(-10 + 9f * n, u, v) }, fps).trouble)
        // Nach zwei Fünfteln steht das Wasser still
        assertEquals(Trouble.ONCE, LivingShot.of(film { n, u, v -> water(minOf(n, 20), u, v) }, fps).trouble)
        // Geschwenkt, und jedes Bild zeigt etwas anderes
        assertEquals(Trouble.SHAKY, LivingShot.of(film(wall = { n, u, v -> wall(u + 9 * n, v) }), fps).trouble)
        assertEquals(Trouble.SHAKY, LivingShot.of(film(wall = { n, u, v -> wall(u * (1 + n % 7) + 90 * n, v + 40 * n) }), fps).trouble)
        // Überall kleine Wellen
        assertEquals(Trouble.BUSY, LivingShot.of(film(shake = 0f, wall = { n, u, v -> wall(u, v).let { c -> c + 0x010101 * (14 * sin(u / 3 + n * 1.1f)).toInt() } }), fps).trouble)
    }
}
