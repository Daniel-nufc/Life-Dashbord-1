package app.blickwinkel.composer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Wie schief ist ein Foto, von dem man die Handylage nicht kennt? Liest es aus dem Bild: Hauswände, Türen und Masten
 * stehen senkrecht (und laufen zusammen, wenn man nach oben schaut), ein freier Horizont liegt waagerecht.
 * Im Zweifel lieber gar nichts sagen, denn ein gerades Foto schief zu machen wäre schlimmer.
 */
object Upright {
    /** Eine gerade Kante; Mitte in Bildpunkten ab Bildmitte, y nach oben. */
    class Edge(val x: Float, val y: Float, val dx: Float, val dy: Float, val length: Float)

    /** [sure]: wie viel mehr Kanten zu dieser Lage passen als zu jeder anderen, 0..1. [support]: wie viele es sind, [voices]: wie viele davon wirklich zählen. [lean]: wie sicher die Neigung nach oben oder unten ist, 0..1. */
    data class Guess(val roll: Float, val pitch: Float, val sure: Float, val support: Float, val voices: Float, val lean: Float = 0f)

    private const val SIDE = 640

    /** Schieflage in Grad (gleiche Richtung wie [Tilt.roll]) oder null, wenn man es dem Bild nicht sicher ansieht. */
    fun roll(img: RgbImage, tanLong: Float = PHONE): Float? = guess(img, tanLong)?.takeIf { it.sure >= SURE && it.support >= SUPPORT && it.voices >= VOICES && abs(it.roll) >= LEAST }?.roll

    /** Schieflage und Neigung; was man dem Bild nicht sicher ansieht, bleibt 0. */
    fun tilt(img: RgbImage): Tilt? {
        val g = guess(img)?.takeIf { it.sure >= SURE && it.support >= SUPPORT && it.voices >= VOICES } ?: return null
        val roll = if (abs(g.roll) >= LEAST) g.roll else 0f
        val pitch = if (g.lean >= SURE) g.pitch else 0f
        val t = Tilt.unknown(img.width, img.height).copy(roll = roll, pitch = pitch)
        return if (roll == 0f && t.lean == null) null else t
    }

    /**
     * Ein eigenes Foto, dessen Lage [t] die Sensoren gemessen haben: Stehen darin Hauswände, Masten oder Türen, die kippen?
     * Liefert die Lage, an den Kanten im Bild nachgestellt, oder null, wenn nichts zu sehen ist, was senkrecht stehen müsste.
     */
    fun lines(img: RgbImage, t: Tilt): Tilt? {
        if (abs(t.pitch) !in LOW..STEEP || abs(t.roll) > Leveling.MAX_ROLL) return null
        val s = SIDE.toFloat() / max(img.width, img.height)
        val w = max(16, Math.round(img.width * s))
        val h = max(16, Math.round(img.height * s))
        val steep = edges(img.resample(Frame.FULL, w, h)).filter { abs(it.dy) > 0.82f }
        val f = w / 2f / t.tanX
        fun best(pitches: List<Float>): Triple<Float, Float, Float> = (-4..4).flatMap { r -> pitches.map { p -> (t.roll + r * 0.3f).let { Triple(it, p, support(steep, it, p, f)) } } }
            .maxBy { (r, p, v) -> v * exp(-((r - t.roll) / 1.5f).let { it * it } / 2 - ((p - t.pitch) / 5f).let { it * it } / 2) }
        val (roll, pitch, there) = best((-6..6).map { t.pitch + it * 0.5f })
        if (there < SUPPORT || abs(pitch) < LOW) return null
        // Gleich gut, wenn man nichts tut? Dann kippt hier auch nichts sichtbar
        if (there < CLEARER * support(steep, roll, 0f, f)) return null
        val shares = steep.map { fits(off(it, roll, pitch, f)) * it.length }
        if (shares.sum().let { it * it / max(1e-6f, shares.fold(0f) { a, x -> a + x * x }) } < FEW) return null
        // Die Neigung kennen Sensor und Bild etwa gleich gut, zusammen am besten
        return t.copy(roll = roll, pitch = (pitch + t.pitch) / 2)
    }

    /** Wie viel Kante (in Bildlängen) zu dieser Lage passt. */
    private fun support(steep: List<Edge>, roll: Float, pitch: Float, f: Float): Float {
        var sum = 0f
        for (e in steep) sum += fits(off(e, roll, pitch, f)) * e.length
        return sum / SIDE
    }

    fun guess(img: RgbImage, tanLong: Float = PHONE): Guess? {
        val s = SIDE.toFloat() / max(img.width, img.height)
        val w = max(16, Math.round(img.width * s))
        val h = max(16, Math.round(img.height * s))
        val edges = edges(img.resample(Frame.FULL, w, h))
        return solve(edges, max(w, h) / 2f / tanLong, w, h)
    }

    /** Die Lage, zu der die meisten Kanten passen. [f]: Brennweite in Bildpunkten. */
    internal fun solve(edges: List<Edge>, f: Float, w: Int, h: Int): Guess? {
        val side = max(w, h).toFloat()
        // Nur was senkrecht oder waagerecht sein könnte
        val steep = edges.filter { abs(it.dy) > 0.82f }
        val level = edges.filter { abs(it.dx) > 0.96f && it.length > 0.18f * w }
        if (steep.isEmpty() && level.isEmpty()) return null
        fun score(roll: Float, pitch: Float): Float {
            val a = Math.toRadians(roll.toDouble())
            val p = Math.toRadians(pitch.toDouble())
            // „Oben“ aus Sicht der Kamera, die nach -z schaut
            val ux = (sin(a) * cos(p)).toFloat()
            val uy = (cos(a) * cos(p)).toFloat()
            val uz = -sin(p).toFloat()
            var sum = 0f
            for (e in steep) sum += fits(off(e, roll, pitch, f)) * e.length
            for (e in level) {
                // Der Horizont ist die Gerade, auf der jeder Blick waagerecht ist
                val slope = abs(e.dx * ux + e.dy * uy) / hypot(ux, uy)
                val height = abs(e.x * ux + e.y * uy - f * uz) / side
                if (height < 0.05f) sum += LEVEL * fits(slope) * (1 - height / 0.05f) * max(0f, e.length - 0.15f * w)
            }
            // Fast jeder hält das Handy ungefähr gerade
            return sum / side * exp(-(roll * roll) / (2 * 6f * 6f) - (pitch * pitch) / (2 * 18f * 18f))
        }
        val rolls = FloatArray(49) { (it - 24) * 0.5f }
        val all = rolls.map { r -> (-12..12).map { p -> (p * 2.5f).let { it to score(r, it) } } }
        val best = all.map { row -> row.maxBy { it.second } }
        val top = best.indices.maxBy { best[it].second }
        if (best[top].second <= 0f) return null
        var roll = rolls[top]
        var pitch = best[top].first
        var value = best[top].second
        var step = 0.25f
        repeat(4) {
            for (dr in -2..2) for (dp in -2..2) {
                val v = score(roll + dr * step / 2, pitch + dp * step * 2)
                if (v > value) {
                    value = v
                    roll += dr * step / 2
                    pitch += dp * step * 2
                }
            }
            step /= 2
        }
        val other = rolls.indices.filter { abs(rolls[it] - roll) > 1.6f }.maxOf { best[it].second }
        // Wie viele Kanten tragen das Ergebnis wirklich? Eine lange und viele winzige zählen wie eine
        val shares = steep.map { fits(off(it, roll, pitch, f)) * it.length }
        val voices = shares.sum().let { it * it / max(1e-6f, shares.fold(0f) { a, x -> a + x * x }) }
        val flat = all.flatten().filter { abs(it.first - pitch) > 4f }.maxOf { it.second }
        return Guess(roll, pitch, 1 - other / value, value, voices, 1 - flat / value)
    }

    /** Wie weit zeigt die Kante am Fluchtpunkt der Senkrechten vorbei? Sinus des Winkels. */
    private fun off(e: Edge, roll: Float, pitch: Float, f: Float): Float {
        val a = Math.toRadians(roll.toDouble())
        val p = Math.toRadians(pitch.toDouble())
        val uz = -sin(p).toFloat()
        val vx = (sin(a) * cos(p)).toFloat() * f + e.x * uz
        val vy = (cos(a) * cos(p)).toFloat() * f + e.y * uz
        return abs(vx * e.dy - vy * e.dx) / hypot(vx, vy)
    }

    private fun fits(off: Float) = max(0f, 1 - (off / WIDTH) * (off / WIDTH)).let { it * it }

    /** Gerade Kanten: Nachbarn mit gleicher Richtung wachsen zusammen, dann eine Gerade hindurch. */
    internal fun edges(img: RgbImage): List<Edge> {
        val w = img.width
        val h = img.height
        val gray = FloatArray(w * h) { img.pixels[it].let { p -> 0.3f * (p shr 16 and 255) + 0.59f * (p shr 8 and 255) + 0.11f * (p and 255) } }
        val mag = FloatArray(w * h)
        val dir = FloatArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            fun g(dx: Int, dy: Int) = gray[i + dx + dy * w]
            val gx = (g(1, -1) + 2 * g(1, 0) + g(1, 1) - g(-1, -1) - 2 * g(-1, 0) - g(-1, 1)) / 8
            val gy = (g(-1, 1) + 2 * g(0, 1) + g(1, 1) - g(-1, -1) - 2 * g(0, -1) - g(1, -1)) / 8
            mag[i] = hypot(gx, gy)
            dir[i] = atan2(gy, gx)
        }
        val order = (0 until w * h).filter { mag[it] > EDGE }.sortedByDescending { mag[it] }
        val used = BooleanArray(w * h)
        val region = IntArray(w * h)
        val out = mutableListOf<Edge>()
        val short = SHORT * max(w, h)
        for (seed in order) {
            if (used[seed]) continue
            var n = 1
            region[0] = seed
            used[seed] = true
            var sx = cos(dir[seed])
            var sy = sin(dir[seed])
            var k = 0
            while (k < n) {
                val at = region[k++]
                for (dy in -1..1) for (dx in -1..1) {
                    val j = at + dx + dy * w
                    if (used[j] || mag[j] <= EDGE) continue
                    val c = cos(dir[j])
                    val s = sin(dir[j])
                    if (c * sx + s * sy < TOGETHER * hypot(sx, sy)) continue
                    used[j] = true
                    region[n++] = j
                    sx += c
                    sy += s
                }
            }
            if (n < short) continue
            var m = 0.0
            var mx = 0.0
            var my = 0.0
            for (q in 0 until n) region[q].let { m += mag[it]; mx += mag[it] * (it % w); my += mag[it] * (it / w) }
            mx /= m
            my /= m
            var xx = 0.0
            var yy = 0.0
            var xy = 0.0
            for (q in 0 until n) region[q].let { val x = it % w - mx; val y = it / w - my; xx += mag[it] * x * x; yy += mag[it] * y * y; xy += mag[it] * x * y }
            val a = 0.5 * atan2(2 * xy, xx - yy)
            val dx = cos(a).toFloat()
            val dy = sin(a).toFloat()
            var lo = 0f
            var hi = 0f
            for (q in 0 until n) region[q].let { val t = ((it % w - mx) * dx + (it / w - my) * dy).toFloat(); lo = min(lo, t); hi = max(hi, t) }
            val length = hi - lo
            // Quer zur Geraden darf kaum etwas liegen, sonst ist es ein Bogen oder Gestrüpp
            val thick = sqrt(max(0.0, (xx + yy) / 2 - hypot((xx - yy) / 2, xy)) / m)
            if (length < short || thick > 1.1 + 0.004 * length) continue
            out += Edge((mx - (w - 1) / 2.0).toFloat(), ((h - 1) / 2.0 - my).toFloat(), dx, -dy, length)
        }
        return out
    }

    /** Halber Bildwinkel (Tangens) der langen Seite bei einer normalen Handykamera, rund 26 mm Kleinbild. */
    const val PHONE = 0.68f
    private const val EDGE = 6f
    private const val SHORT = 0.045f
    private const val TOGETHER = 0.94f
    private const val WIDTH = 0.022f
    private const val LEVEL = 0.8f
    private const val SURE = 0.3f
    /** Waagerechte allein lügen oft: Mauer vor dem Meer, Feldrand, Flugzeugflügel. Ein einzelner Pfosten auch. */
    private const val VOICES = 3f
    /** Weniger sieht niemand, es würde nur Rand kosten. */
    private const val LEAST = 0.5f
    private const val SUPPORT = 0.35f
    /** Zwischen diesen Neigungen (Grad) kippen Häuser sichtbar, ohne dass der Blick absichtlich steil ist. */
    private const val LOW = 2f
    private const val STEEP = 22f
    private const val CLEARER = 1.15f
    private const val FEW = 2f
}
