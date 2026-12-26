package app.blickwinkel.composer

import app.blickwinkel.composer.Cutter.Pace
import app.blickwinkel.composer.Role.Kind
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.math.pow
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CutterTest {
    /** Ein gemaltes Video: [camera] sagt, wohin sie zu jeder Zeit schaut (Bildbreiten), [figure], wo jemand steht, [light], wie hell es ist. */
    private class Painted(
        override val seconds: Float, private val seed: Int = 1, override val width: Int = 640, override val height: Int = 360, override val fps: Float = 24f,
        private val light: (Float) -> Float = { 1f }, private val figure: (Float) -> Float? = { null }, private val camera: (Float) -> Pair<Float, Float> = { 0f to 0f },
    ) : Tape {
        var opened = 0
        var closed = 0
        var read = 0

        override fun from(second: Float) = object : Roll {
            init { opened++ }
            private var n = floor(second * fps + 0.01f).toInt() - 1
            override fun next(): Float? = (++n / fps).takeIf { it < seconds }
            override fun picture() = yuv(n / fps).also { read++ }
            override fun close() { closed++ }
        }

        override fun close() = Unit

        /** Leicht aus dem Bild, ohne die ganze Umrechnung: graue Wand mit zwei Farbtönen, die Figur rot. */
        private fun yuv(t: Float): Yuv {
            val (cx, cy) = camera(t)
            val noise = Random((t * 1000).toInt())
            val at = figure(t)
            val y = ByteArray(width * height)
            val u = ByteArray(width / 2 * (height / 2))
            val v = ByteArray(u.size)
            for (i in y.indices) {
                val px = (i % width + 0.5f) / width - 0.5f + cx
                val py = (i / width + 0.5f - height / 2f) / width + cy
                val body = at != null && body(px - at, py)
                val g = if (body) 90f else 120 + 35 * sin(px * 9 + seed) * cos(py * 13) + 25 * sin(px * 31 + 8 * py + seed) * cos(py * 27) + 22 * sin((px + py) * 58 + 9 * px * px + seed * 2) + 12 * sin(px * 160 + 20 * py) * sin(py * 130 + seed)
                y[i] = (16 + (g * light(t) + noise.nextInt(-2, 3)) * 0.8f).toInt().coerceIn(16, 235).toByte()
                if (i % width % 2 == 0 && i / width % 2 == 0) {
                    val c = i / width / 2 * (width / 2) + i % width / 2
                    u[c] = (if (body) 90 else 128 + 10 * sin(px * 23 + seed)).toInt().toByte()
                    v[c] = (if (body) 220 else 128 + 10 * cos(py * 17 + seed)).toInt().toByte()
                }
            }
            return Yuv(width, height, y, width, u, v, width / 2, 1)
        }

        private fun body(x: Float, y: Float) = abs(x) < 0.03f && y in -0.02f..0.16f || hypot(x, y + 0.05f) < 0.028f
        fun box(t: Float): Frame? = figure(t)?.let { x -> camera(t).let { (cx, cy) -> Frame(x - cx + 0.5f - 0.03f, (-0.078f - cy) * width / height + 0.5f, 0.06f, 0.238f * width / height) } }
    }

    /** Ohne KI: der mittlere Streifen, und die Figur findet sich an ihrer Farbe. */
    private val critic = object : Critic {
        override fun strip(img: RgbImage, star: Frame?) = Strip(Frame((1 - W) / 2, 0f, W, 1f), 0f, null)
        override fun roles(img: RgbImage): List<Role> {
            var l = img.width
            var r = -1
            var t = img.height
            var b = -1
            for (i in img.pixels.indices) img.pixels[i].let { p -> (p shr 16 and 255) - (p shr 8 and 255) }.let { d ->
                if (d > 70) {
                    l = min(l, i % img.width); r = max(r, i % img.width); t = min(t, i / img.width); b = max(b, i / img.width)
                }
            }
            return if (r < 0) emptyList() else listOf(Role(Kind.PERSON, Frame(l / img.width.toFloat(), t / img.height.toFloat(), (r - l + 1f) / img.width, (b - t + 1f) / img.height)))
        }
    }
    private val cutter = Cutter(critic)
    private fun scan(t: Tape) = cutter.scan(t, 100f)
    private fun best(t: Tape, hold: Float = 1.6f) = Cutter.windows(scan(t), hold)
    private fun shaky(t: Float, k: Float = 1f) = 0.02f * k * sin(t * 41) to 0.018f * k * cos(t * 47)

    @Test
    fun `nimmt die ruhige Stelle, nicht die wacklige`() {
        val w = best(Painted(6f) { t -> if (t < 3f) shaky(t) else 0f to 0f })
        assertTrue(w.first().from > 2.8f, "${w.first().from}")
    }

    @Test
    fun `dunkel und Schnitt fallen weg`() {
        assertTrue(best(Painted(4f, light = { 0.02f })).isEmpty())
        val cut = object : Tape by Painted(6f) {
            val a = Painted(6f, 1)
            val b = Painted(6f, 9)
            override fun from(second: Float) = object : Roll {
                val x = a.from(second)
                val y = b.from(second)
                var t = 0f
                override fun next() = x.next().also { y.next(); t = it ?: 0f }
                override fun picture() = (if (t < 2.5f) x else y).picture()
                override fun close() = Unit
            }
        }
        val w = best(cut)
        assertTrue(w.isNotEmpty())
        assertTrue(w.none { it.from < 2.45f && it.until > 2.55f }, w.joinToString { "${it.from}–${it.until}" })
    }

    @Test
    fun `ein schneller Schwenk faellt weg, wo sich etwas tut, ist es besser`() {
        val pan = best(Painted(6f) { t -> (if (t < 3f) t * 1.1f else 3.3f) to 0f })
        assertTrue(pan.first().from > 2.8f, "${pan.first().from}")
        val alive = best(Painted(6f, figure = { t -> if (t > 3f) -0.6f + (t - 3) * 0.3f else null }))
        assertTrue(alive.first().from > 2.5f, "${alive.first().from}")
    }

    private val W = 9f / 16 * 9 / 16

    private fun take(film: Int, from: Float, worth: Float, length: Float = 1.6f) = Take(film, from, from + length, worth, Strip(Frame(0f, 0f, W, 1f), 0f, null), RgbImage(9, 16, IntArray(144)))

    @Test
    fun `Auswahl nimmt aus jedem Video etwas und bleibt der Reihe nach`() {
        val c = Cutter.choose(listOf(take(1, 5f, 1f), take(1, 0f, 1.1f), take(0, 3f, 0.8f), take(0, 0f, 0.2f), take(2, 0f, -1f)), Pace.QUICK)
        assertEquals(listOf(0 to 3f, 1 to 0f, 1 to 5f), c.chosen.filter { it.worth > 0.5f }.map { it.film to it.from })
        assertTrue(c.chosen.none { it.film == 2 })
        assertTrue(Cutter.choose(emptyList(), Pace.CALM).chosen.isEmpty())
        val many = Cutter.choose((0 until 10).flatMap { f -> (0..5).map { take(f, it * 4f, 1f, 2.8f) } }, Pace.CALM)
        assertTrue(many.chosen.sumOf { it.length.toDouble() } in 20.0..30.1)
        assertEquals((0 until 10).toSet(), many.chosen.map { it.film }.toSet())
    }

    @Test
    fun `was gleich aussieht, kommt nur einmal`() {
        fun like(film: Int, from: Float, worth: Float, vararg view: Float) = Take(film, from, from + 2.8f, worth, Strip(Frame(0f, 0f, W, 1f), 0f, Impression(0f, view)), RgbImage(9, 16, IntArray(144)))
        val all = listOf(like(0, 0f, 1f, 1f, 0f, 0f), like(1, 0f, 0.9f, 1f, 0.1f, 0f), like(2, 0f, 0.8f, 0f, 1f, 0f), like(3, 0f, 0.7f, 0f, 0f, 1f), like(3, 5f, 0.65f, 0f, 0.05f, 1f))
        val c = Cutter.choose(all, Pace.CALM)
        assertEquals(listOf(0, 2, 3), c.chosen.map { it.film })
        assertEquals(listOf(1, 3), c.spare.map { it.film })
        // Reicht es sonst nicht, darf sich etwas ähneln, aber reihum aus allen Videos
        val few = listOf(like(0, 0f, 1f, 1f, 0f), like(0, 3f, 0.95f, 1f, 0f), like(0, 6f, 0.93f, 1f, 0f), like(1, 0f, 0.9f, 0f, 1f), like(1, 3f, 0.85f, 0f, 1f))
        assertEquals(listOf(0, 0, 1), Cutter.choose(few, Pace.CALM).chosen.map { it.film })
        assertEquals(listOf(0, 0, 1, 1), Cutter.choose(few.map { Take(it.film, it.from, it.from + 2f, it.worth, it.strip, it.image) }, Pace.CALM).chosen.map { it.film })
    }

    @Test
    fun `Reihenfolge nach Aufnahmezeit, aber nur wenn alle eine haben`() {
        assertEquals(listOf(2, 0, 1), Cutter.order(listOf(20L, 30L, 10L)))
        assertEquals(listOf(0, 1, 2), Cutter.order(listOf(20L, null, 10L)))
        assertEquals(1_798_107_330_000, Cutter.clock("20261224T101530.000Z"))
        for (bad in listOf(null, "", "19040101T000000.000Z", "20261324T101530.000Z", "gestern")) assertNull(Cutter.clock(bad))
    }

    @Test
    fun `lange Videos werden nur in Stuecken angesehen`() {
        assertEquals(listOf(5f, 57.5f, 57.5f), Cutter.shares(listOf(5f, 300f, 600f)))
        assertEquals(1, Cutter.spans(8f, 20f).size)
        val s = Cutter.spans(600f, 40f)
        assertEquals(10, s.size)
        assertTrue(s.first().first < 1f && s.last().second in 599f..600f)
        val long = Painted(300f)
        cutter.scan(long, 12f)
        assertTrue(long.read < 120, "${long.read}")
        assertEquals(long.opened, long.closed)
    }

    @Test
    fun `Abbruch mitten drin schliesst das Video`() {
        val t = Painted(5f)
        assertFailsWith<IllegalStateException> { cutter.scan(t, 9f) { if (it > 0.4f) error("Schluss") } }
        assertEquals(t.opened, t.closed)
        assertTrue(t.opened > 0)
    }

    private fun taken(t: Tape, from: Float, long: Float = 2f, film: Int = 0) = Take(film, from, from + long, 0f, critic.strip(t.from(0f).run { next(); picture().small(100) }, null), RgbImage(9, 16, IntArray(144)))

    @Test
    fun `Handwackeln ist danach weg`() {
        val t = Painted(3f) { shaky(it, 0.8f) }
        val cut = cutter.plan(t, taken(t, 0.3f), 100)
        // Wo die Mitte des Ausschnitts auf der gemalten Wand liegt
        val at = (8..54).map { it / 24f }.map { s -> cut.aim(s).let { a -> t.run { shaky(s, 0.8f) }.let { (x, y) -> a.x + x to a.y + y } } }
        fun wobble(v: List<Float>) = v.zipWithNext { a, b -> abs(a - b) }.average() * 1080
        val raw = (8..54).map { shaky(it / 24f, 0.8f).first }
        assertTrue(wobble(at.map { it.first }) < 0.12 * wobble(raw), "${wobble(at.map { it.first })} statt ${wobble(raw)}")
        assertTrue(wobble(at.map { it.second }) < 1.5)
        inside(cut, t)
    }

    /** Der Ausschnitt ragt nirgends über das Bild. */
    private fun inside(cut: Cut, t: Tape) {
        var s = cut.take.from
        while (s < cut.take.until) {
            val a = cut.aim(s)
            for (x in listOf(-0.5f, 0.5f)) for (y in listOf(-8 / 9f, 8 / 9f)) {
                assertTrue(abs(a.px(x, y)) < 0.503f, "$s ${a.px(x, y)}")
                assertTrue(abs(a.py(x, y)) < 0.503f * t.height / t.width, "$s ${a.py(x, y)}")
            }
            s += 0.1f
        }
    }

    @Test
    fun `wer laeuft, bleibt im Bild, und der Ausschnitt zappelt nicht`() {
        val t = Painted(4f, figure = { -0.35f + 0.18f * it + 0.012f * sin(it * 20) })
        val cut = cutter.plan(t, taken(t, 0.5f, 3f), 100)
        val xs = (13..82).map { it / 24f }.map { s ->
            val a = cut.aim(s)
            val b = t.box(s)!!
            assertTrue(a.x - 0.5f * a.scale < b.left - 0.5f && a.x + 0.5f * a.scale > b.right - 0.5f, "$s ${a.x}")
            a.x
        }
        val steps = xs.zipWithNext { a, b -> b - a }
        assertTrue(steps.all { it > -0.0005f }, "läuft zurück")
        assertTrue(steps.zipWithNext { a, b -> abs(a - b) }.max() * 1080 < 1.5, "zuckt")
        inside(cut, t)
    }

    @Test
    fun `24 Bilder je Sekunde im 30er Film, der Schwenk ruckelt trotzdem nicht`() {
        val t = Painted(3f) { 0.12f * (it - 1.5f) to 0f }
        val cut = cutter.plan(t, taken(t, 0.4f), 100)
        // Wohin man auf der gemalten Wand schaut, Bild für Bild im Film
        fun walk(aim: (Float, Float) -> Pose) = (18..60).map { it / 30f }.map { show -> ((show * 24).roundToInt() / 24f).let { at -> aim(at, show).x + 0.12f * (at - 1.5f) } }.zipWithNext { a, b -> b - a }.zipWithNext { a, b -> abs(b - a) }.average() * 1080 / cut.aim(1f).scale
        assertTrue(walk { at, _ -> cut.aim(at) } > 3, "ohne: ${walk { at, _ -> cut.aim(at) }}")
        assertTrue(walk(cut::aim) < 0.6, "mit: ${walk(cut::aim)}")
        assertEquals(24, Order.fps(listOf(23.98f, 24f)))
        assertEquals(30, Order.fps(listOf(59.94f, 60f)))
        assertEquals(30, Order.fps(listOf(25f, 30f, 12f)))
    }

    @Test
    fun `das Motiv ist ein ganzer Mensch mit Gesicht, kein halber am Rand`() {
        fun body(x: Float, w: Float = 0.12f) = Role(Kind.PERSON, Frame(x, 0.2f, w, 0.7f))
        val half = body(0f)
        val whole = body(0.55f)
        val face = Role(Kind.FACE, Frame(0.58f, 0.22f, 0.05f, 0.1f))
        fun look(near: Float?, vararg r: Role) = Star.of(List(4) { r.toList() }, 0.3f, near)!!.boxes.first()!!
        assertEquals(whole.box.centerX, look(null, half, whole, face).centerX, 0.01f)
        // Beim Aussuchen ging es um den anderen: dabei bleibt es
        assertEquals(0.36f, look(0.36f, body(0.3f), body(0.75f)).centerX, 0.01f)
        // Breiter als der Ausschnitt: dann das Gesicht
        assertTrue(look(null, body(0.3f, 0.5f), face).width < 0.15f)
        assertNull(Star.of(List(4) { listOf(Role(Kind.THING, Frame(0.5f, 0.5f, 0.01f, 0.02f))) }, 0.3f))
        // Nur einmal kurz gesehen: kein Motiv
        assertNull(Star.of(listOf(listOf(whole), emptyList(), emptyList(), emptyList()), 0.3f))
    }

    @Test
    fun `wer steht, hat Luft ueber dem Kopf`() {
        val t = Painted(3f, figure = { 0.3f }) { 0f to 0.10f }
        val cut = cutter.plan(t, taken(t, 0.4f), 60)
        val a = cut.aim(1f)
        val b = t.box(1f)!!
        val top = (b.top - 0.5f) * 9 / 16
        assertTrue(a.y - a.scale * 8 / 9 <= top, "Kopf ab")
        assertTrue(a.x - a.scale / 2 < b.left - 0.5f && a.x + a.scale / 2 > b.right - 0.5f)
        assertEquals(a.x, cut.aim(2f).x, 0.002f)
        inside(cut, t)
    }

    @Test
    fun `hochkant und quer, gedreht gespeichert, ergibt dasselbe Bild`() {
        // Ein Verlauf nach rechts und unten, viermal anders abgelegt
        fun yuv(w: Int, h: Int, turn: Int, at: (Float, Float) -> Int) = Yuv(w, h, ByteArray(w * h) { at((it % w + 0.5f) / w, (it / w + 0.5f) / h).toByte() }, w, ByteArray(w * h / 4) { -128 }, ByteArray(w * h / 4) { -128 }, w / 2, 1, turn, full = true)
        val want = yuv(40, 80, 0) { x, y -> (40 + 80 * x + 100 * y).toInt() }.small(80)
        val all = listOf(
            yuv(80, 40, 90) { x, y -> (40 + 80 * (1 - y) + 100 * x).toInt() },
            yuv(40, 80, 180) { x, y -> (40 + 80 * (1 - x) + 100 * (1 - y)).toInt() },
            yuv(80, 40, 270) { x, y -> (40 + 80 * y + 100 * (1 - x)).toInt() },
        )
        for (y in all) {
            assertEquals(40 to 80, y.width to y.height)
            val got = y.small(80)
            assertTrue(got.pixels.indices.all { abs((got.pixels[it] and 255) - (want.pixels[it] and 255)) <= 3 })
        }
        // Ausschnitt um die Mitte, doppelt so groß
        val px = IntArray(100)
        yuv(40, 80, 0) { x, y -> (40 + 80 * x + 100 * y).toInt() }.paint(Pose(0.5f), 10, 10, px)
        assertEquals(40 + 80 * 0.25f + 100 * 0.375f, (px[0] and 255).toFloat(), 4f)
    }

    @Test
    fun `Weiss bleibt weiss, Schwarz schwarz, Rot rot`() {
        fun one(y: Int, u: Int, v: Int) = Yuv(4, 4, ByteArray(16) { y.toByte() }, 4, ByteArray(4) { u.toByte() }, ByteArray(4) { v.toByte() }, 2, 1).small(4).pixels[5]
        assertEquals(-1, one(235, 128, 128))
        assertEquals(255 shl 24, one(16, 128, 128))
        val red = one(63, 102, 240)
        assertTrue((red shr 16 and 255) > 250 && (red shr 8 and 255) < 5 && (red and 255) < 5, Integer.toHexString(red))
    }

    @Test
    fun `Farbtabelle ohne Filter aendert nichts, Schwarzweiss hat keine Farbe`() {
        val dice = Random(3)
        val px = IntArray(500) { dice.nextInt() or (255 shl 24) }
        val same = px.copyOf().also { Toning.of(Look.ORIGINAL, 1f, emptyList()).apply(it) }
        for (i in px.indices) for (s in listOf(0, 8, 16)) assertEquals(px[i] shr s and 255, same[i] shr s and 255, 1)
        val pic = RgbImage(20, 25, px)
        for (look in Look.entries) Toning.of(look, 1f, listOf(pic, pic)).apply(px.copyOf())
        assertContentEquals(listOf(1f), Toning.even(listOf(0.3f)))
        val even = Toning.even(listOf(0.25f, 0.45f, 0.5f))
        assertTrue(even[0] > 1.05f && even[1] == 1f && even[2] < 1f, "$even")
    }

    private fun assertEquals(a: Int, b: Int, by: Int) = assertTrue(abs(a - b) <= by, "$a $b")

    @Test
    fun `der Film laeuft der Reihe nach durch und oeffnet jede Stelle einmal`() {
        val tapes = listOf(Painted(4f, 1, 160, 90), Painted(4f, 5, 160, 90, fps = 30f))
        val cuts = listOf(cutter.plan(tapes[0], taken(tapes[0], 1f), 50), cutter.plan(tapes[1], taken(tapes[1], 0.5f, 1.5f, 1), 50))
        val order = Order(cuts, Order.fps(tapes.map { it.fps }))
        assertEquals(30, order.fps)
        assertEquals(105, order.frames)
        assertEquals(0, order.cut(59))
        assertEquals(1, order.cut(60))
        tapes.forEach { it.opened = 0; it.closed = 0 }
        val px = IntArray(36 * 64)
        Projector(tapes, order, null).use { p -> for (n in 0 until order.frames) p.paint(n, 36, 64, px) }
        assertEquals(listOf(1, 1), tapes.map { it.opened })
        assertEquals(listOf(1, 1), tapes.map { it.closed })
        assertEquals(24, Order.fps(listOf(24f, 23.98f)))
        assertEquals(30, Order.fps(listOf(60f, 59.9f)))
        assertEquals(30, Order.fps(listOf(12f)))
    }

    @Test
    fun `Ton passt genau und blendet an den Schnitten`() {
        val pcm = ShortArray(44_100) { 10_000 }
        val s = Sound.fit(pcm, 1, 44_100, 48_000)
        assertEquals(96_000, s.size)
        assertEquals(0, s[0].toInt())
        assertEquals(10_000, s[48_000].toInt())
        assertEquals(10_000, s[48_001].toInt())
        assertTrue(abs(s[95_990].toInt()) < 500)
        val short = Sound.fit(ShortArray(9600) { (it % 2 * 100).toShort() }, 2, 48_000, 9600)
        assertEquals(0 to 100, short[4800].toInt() to short[4801].toInt())
        assertEquals(0, short[12000].toInt())
        assertTrue(Sound.fit(ShortArray(0), 1, 44_100, 10).all { it.toInt() == 0 })
    }

    @Test
    fun `aus HDR werden normale Farben`() {
        // Rückwärts gerechnet: So legt eine Kamera eine Farbe in HLG und in PQ ab
        fun stored(glow: Glow, rgb: List<Int>): Yuv {
            val c = rgb.map { (it / 255.0).pow(2.2) }
            val wide = listOf(0.6274 * c[0] + 0.3293 * c[1] + 0.0433 * c[2], 0.0691 * c[0] + 0.9195 * c[1] + 0.0114 * c[2], 0.0164 * c[0] + 0.0880 * c[1] + 0.8956 * c[2])
            val e = if (glow == Glow.PQ) wide.map { v -> (v * 203 / 10_000).pow(0.1593017578125).let { ((0.8359375 + 18.8515625 * it) / (1 + 18.6875 * it)).pow(78.84375) } }
            else {
                val y = 0.2627 * wide[0] + 0.678 * wide[1] + 0.0593 * wide[2]
                wide.map { v -> (v * 0.203 * (y * 0.203).pow(-1 / 6.0)).let { if (it <= 1 / 12.0) sqrt(3 * it) else 0.17883277 * ln(12 * it - 0.28466892) + 0.55991073 } }
            }
            val y = 0.2627 * e[0] + 0.678 * e[1] + 0.0593 * e[2]
            fun fill(n: Int, v: Double) = ByteArray(n) { v.roundToInt().toByte() }
            return Yuv(4, 4, fill(16, 16 + 219 * y), 4, fill(4, 128 + 224 * (e[2] - y) / 1.8814), fill(4, 128 + 224 * (e[0] - y) / 1.4746), 2, 1, paint = Paint.BT2020, glow = glow)
        }
        for (glow in Glow.entries) {
            for (rgb in listOf(listOf(128, 128, 128), listOf(194, 148, 123), listOf(202, 65, 65), listOf(70, 120, 190), listOf(60, 110, 50), listOf(30, 30, 30))) {
                val p = stored(glow, rgb).small(4).pixels[5]
                val got = listOf(p shr 16 and 255, p shr 8 and 255, p and 255)
                for (k in 0..2) assertTrue(abs(rgb[k] - got[k]) <= 9, "$glow $rgb wurde $got")
            }
            // Papierweiß ist fast weiß, ohne dass Helleres gleich aussieht
            val white = stored(glow, listOf(255, 255, 255)).small(4).pixels[5] and 255
            val sun = stored(glow, listOf(330, 330, 330)).small(4).pixels[5] and 255
            assertTrue(white in 232..248 && sun > white + 3, "$glow $white $sun")
        }
    }

    @Test
    fun `Tonstuecke schliessen ohne Loch an`() {
        for (rate in listOf(44_100, 48_000)) for (from in listOf(0f, 0.7f, 1234.56f)) {
            val start = (from * 1e6).toLong()
            val tape = SoundTape(start, rate, 2, rate + rate / 5)
            // Pakete zu 1024 Werten, ihre Zeit auf Mikrosekunden gekürzt; das erste beginnt vor dem Schnitt
            val first = (from.toDouble() * rate / 1024).toLong()
            for (n in first..first + 60) tape.add(n * 1024 * 1_000_000 / rate, ShortArray(2048) { 5000 })
            val s = tape.fit(40_000)
            assertTrue((2 * 3000 until 2 * 37_000).all { s[it].toInt() == 5000 }, "$rate $from")
        }
        // Fehlt wirklich etwas, bleibt es dort still, und danach stimmt die Zeit wieder
        val gap = SoundTape(0, 48_000, 1, 48_000)
        gap.add(0, ShortArray(9600) { 5000 })
        gap.add(400_000, ShortArray(9600) { 7000 })
        val s = gap.fit(28_800)
        assertEquals(listOf(5000, 0, 7000), listOf(7000, 14_000, 22_000).map { s[2 * it].toInt() })
        // Bei Rundumton gehört die Mitte dazu, und es übersteuert nicht
        val round = Sound.fit(ShortArray(6 * 9600) { if (it % 6 == 2) 10_000 else 0 }, 6, 48_000, 9600)
        assertEquals(7000, round[9600].toInt())
        assertEquals(32_767, Sound.fit(ShortArray(6 * 9600) { 30_000 }, 6, 48_000, 9600)[9600].toInt())
    }

    @Test
    fun `ein Aussetzer im Video oeffnet es nicht immer wieder neu`() {
        val whole = Painted(4f, 1, 160, 90, fps = 30f)
        val torn = object : Tape by whole {
            override fun from(second: Float) = whole.from(second).let { r -> object : Roll by r { override fun next(): Float? { while (true) { val t = r.next() ?: return null; if (t < 1.4f || t > 1.9f) return t } } } }
        }
        val order = Order(listOf(cutter.plan(whole, taken(whole, 1f), 50)), 30)
        whole.opened = 0
        val px = IntArray(36 * 64)
        Projector(listOf(torn), order, null).use { p ->
            for (n in 0 until order.frames) p.paint(n, 36, 64, px)
            assertEquals(1, whole.opened)
            p.paint(0, 36, 64, px)
            assertEquals(2, whole.opened)
        }
    }

    @Test
    fun `sehr kurze Videos geben nichts oder eine kuerzere Stelle`() {
        assertTrue(best(Painted(0.6f)).isEmpty())
        val w = assertNotNull(best(Painted(1.7f), 2.8f).firstOrNull())
        assertTrue(w.until - w.from in 1f..1.7f)
        assertNull(best(Painted(0.1f)).firstOrNull())
    }
}
