package app.blickwinkel.composer

import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Was in der Luft liegt. */
enum class Air(val title: String) { FOG("Nebel"), SNOW("Schnee"), RAYS("Sonnenstrahlen") }

/**
 * Wetter, das weiß, was vorn und hinten ist: Nebel wird nach hinten dichter, Flocken fallen vor und hinter dem Motiv,
 * Sonnenstrahlen kommen zwischen den Dingen hindurch.
 * [small] ist eine Fassung mit höchstens etwa 1300 Punkten; [apply] läuft dann zeilenweise über das große Foto.
 */
class Weather(private val kind: Air, small: RgbImage, layers: Layers, strength: Float, private val width: Int, private val height: Int) {
    private val s = strength.coerceIn(0f, 1f)
    private val sw = small.width
    private val sh = small.height
    private val near = LensBlur.refine(small, layers)

    /** Farbe der Luft. */
    private val air = FloatArray(3)

    /** Wie dicht der Dunst an jeder Stelle ist. */
    private val haze: FloatArray
    private val rays: FloatArray
    private val rw: Int
    private val rh: Int
    private val flakes: List<Flake>

    private class Flake(val x: Float, val y: Float, val r: Float, val depth: Float, val alpha: Float, val soft: Float)

    init {
        val light = FloatArray(sw * sh) { luma(small.pixels[it]) }
        val far = FloatArray(sw * sh) { smooth((0.35f - near[it]) / 0.3f) + 0.001f }
        val sum = far.sum()
        for (k in 0..2) {
            var c = 0f
            for (i in far.indices) c += far[i] * (small.pixels[i] shr (16 - 8 * k) and 255) / 255f
            air[k] = c / sum
        }
        val bright = 0.3f * air[0] + 0.59f * air[1] + 0.11f * air[2]
        // Nebel hat die Farbe des Himmels, nur blasser und etwas heller; abends bleibt er dunkel
        val level = bright + (0.92f - bright) * 0.35f
        val cold = floatArrayOf(0.985f, 1f, 1.02f)
        for (k in 0..2) air[k] = (level * cold[k] + 0.45f * (air[k] - bright)).coerceIn(0f, 1f)

        haze = if (kind == Air.RAYS) FloatArray(0) else FloatArray(sw * sh) { i ->
            val x = (i % sw) / sw.toFloat()
            val y = (i / sw) / sh.toFloat()
            val away = 1 - near[i]
            // Schwaden, breiter als hoch
            val wisp = 0.65f + 0.7f * cloud(x * 3f, y * 7f * sh / sw)
            // Das Motiv steht vor dem Nebel, bekommt aber einen Hauch ab
            val behind = 0.3f + 0.7f * smooth((layers.focus.start + 0.04f - near[i]) / 0.14f)
            val much = if (kind == Air.FOG) 3.4f else 1.5f
            1 - exp(-much * s * away.pow(1.7f) * wisp * behind)
        }

        if (kind == Air.RAYS) {
            val k = 360f / max(sw, sh)
            rw = max(8, (sw * k).roundToInt())
            rh = max(8, (sh * k).roundToInt())
            val open = FloatArray(rw * rh)
            for (y in 0 until rh) for (x in 0 until rw) {
                val i = min(sh - 1, y * sh / rh) * sw + min(sw - 1, x * sw / rw)
                open[y * rw + x] = smooth((0.4f - near[i]) / 0.2f) * smooth((light[i] - 0.45f) / 0.4f)
            }
            rays = shine(open)
            // Warmes Licht
            air[0] = 1f; air[1] = 0.87f; air[2] = 0.64f
        } else {
            rw = 0
            rh = 0
            rays = FloatArray(0)
        }
        flakes = if (kind == Air.SNOW) snow() else emptyList()
    }

    /** Woher das Licht kommt (die hellste Stelle oben im Bild) und wie es von dort durch die Lücken fällt. */
    private fun shine(open: FloatArray): FloatArray {
        var sx = 0f
        var sy = 0f
        var all = 0f
        for (y in 0 until rh) for (x in 0 until rw) {
            val v = open[y * rw + x].pow(4) * (1 - 0.6f * y / rh)
            sx += v * x
            sy += v * y
            all += v
        }
        val cx = if (all > 1f) sx / all else rw * 0.2f
        // Etwas höher als die helle Stelle: Strahlen fallen von oben herab
        val cy = if (all > 1f) sy / all - rh * 0.12f else -rh * 0.1f
        val steps = 90
        val out = FloatArray(rw * rh)
        run {
            IntStream.range(0, rh).parallel().forEach { y ->
                for (x in 0 until rw) {
                    var sum = 0f
                    var w = 1f
                    var total = 0f
                    for (n in 0 until steps) {
                        val t = n / steps.toFloat() * 0.92f
                        val px = (x + (cx - x) * t).roundToInt()
                        val py = (y + (cy - y) * t).roundToInt()
                        sum += w * if (px in 0 until rw && py in 0 until rh) open[py * rw + px] else 0.35f
                        total += w
                        w *= 0.985f
                    }
                    out[y * rw + x] = sum / total
                }
            }
        }
        // Heller und dunkler als die Umgebung: Daran erkennt man einen Strahl
        val around = LensBlur.box(out, rw, rh, max(rw, rh) / 12)
        return FloatArray(out.size) { (out[it] + 2.2f * (out[it] - around[it])).coerceIn(0f, 1f) }
    }

    private fun snow(): List<Flake> {
        val long = max(width, height)
        val area = width * height / (0.75f * long * long)
        val out = ArrayList<Flake>()
        fun layer(count: Int, seed: Int, small: Float, big: Float, from: Float, to: Float, alpha: Float, soft: Float) {
            for (n in 0 until (count * area * (0.35f + 0.65f * s)).roundToInt()) {
                val r = small + (big - small) * hash(n, seed + 2).pow(2)
                out += Flake(hash(n, seed) * width, hash(n, seed + 1) * height, r * long, from + (to - from) * hash(n, seed + 3), alpha * (0.6f + 0.4f * hash(n, seed + 4)), soft)
            }
        }
        layer(3800, 10, 0.0008f, 0.0016f, 0f, 0.35f, 0.55f, 0.9f)
        layer(1300, 20, 0.0016f, 0.0034f, 0.3f, 0.8f, 0.85f, 0.7f)
        layer(60, 30, 0.006f, 0.014f, 1.2f, 1.4f, 0.42f, 0.8f)
        return out
    }

    /** Bearbeitet die Zeilen ab [firstRow] direkt im Feld (0xAARRGGBB). */
    fun apply(px: IntArray, firstRow: Int) {
        if (s <= 0f) return
        val rows = px.size / width
        for (row in 0 until rows) {
            val v = (firstRow + row + 0.5f) / height
            for (x in 0 until width) {
                val h = (x + 0.5f) / width
                val i = row * width + x
                if (kind == Air.RAYS) {
                    val a = LensBlur.bilinear(rays, rw, rh, h, v, 1, 0).pow(1.4f) * s * 1.35f *
                        // Vor dem Motiv ist weniger Luft, und was schon hell ist, darf nicht ausfressen
                        (0.15f + 0.85f * (1 - LensBlur.bilinear(near, sw, sh, h, v, 1, 0))) * (1 - 0.65f * smooth((luma(px[i]) - 0.35f) / 0.5f))
                    px[i] = screen(px[i], a)
                } else {
                    // Etwas Rauschen, damit der glatte Dunst keine Stufen bekommt
                    val a = LensBlur.bilinear(haze, sw, sh, h, v, 1, 0) + (hash(x, firstRow + row) - 0.5f) * 0.012f
                    px[i] = mix(if (kind == Air.SNOW) chill(px[i]) else px[i], a.coerceIn(0f, 1f), air)
                }
            }
        }
        for (f in flakes) fall(px, firstRow, rows, f)
    }

    /** Eine Flocke, im Wind etwas in die Länge gezogen; verschwindet hinter allem, was näher ist als sie. */
    private fun fall(px: IntArray, firstRow: Int, rows: Int, f: Flake) {
        val reach = f.r * LONG * (1 + f.soft) + 1
        val y0 = max(firstRow, (f.y - reach).toInt())
        val y1 = min(firstRow + rows - 1, (f.y + reach).toInt())
        if (y0 > y1) return
        for (y in y0..y1) for (x in max(0, (f.x - reach).toInt())..min(width - 1, (f.x + reach).toInt())) {
            val dx = x - f.x
            val dy = y - f.y
            val along = (dx * WIND_X + dy * WIND_Y) / LONG
            val across = dx * WIND_Y - dy * WIND_X
            val d = sqrt(along * along + across * across) / max(0.7f, f.r)
            val a = smooth((1 + f.soft / 2 - d) / f.soft)
            if (a <= 0f) continue
            val scene = LensBlur.bilinear(near, sw, sh, (x + 0.5f) / width, (y + 0.5f) / height, 1, 0)
            val seen = smooth((f.depth - scene) / 0.06f + 0.5f)
            val i = (y - firstRow) * width + x
            px[i] = mix(px[i], a * seen * f.alpha, WHITE)
        }
    }

    /** Winterlicht: blasser und etwas kühler, sonst fällt der Schnee auf eine Sommerwiese. */
    private fun chill(p: Int): Int {
        val y = luma(p) * 255
        val a = 0.5f * s
        val r = p shr 16 and 255
        val g = p shr 8 and 255
        val b = p and 255
        fun c(v: Float) = (v + 0.5f).toInt().coerceIn(0, 255)
        return (p and 0xFF000000.toInt()) or (c((r + (y - r) * a) * (1 - 0.06f * s)) shl 16) or (c(g + (y - g) * a) shl 8) or c((b + (y - b) * a) * (1 + 0.07f * s))
    }

    private fun mix(p: Int, a: Float, to: FloatArray): Int {
        if (a <= 0f) return p
        var out = p and 0xFF000000.toInt()
        for (k in 0..2) {
            val shift = 16 - 8 * k
            val c = p shr shift and 255
            out = out or ((c + (to[k] * 255 - c) * a + 0.5f).toInt().coerceIn(0, 255) shl shift)
        }
        return out
    }

    /** Licht kommt dazu, ohne dass etwas ausfrisst. */
    private fun screen(p: Int, a: Float): Int {
        if (a <= 0f) return p
        var out = p and 0xFF000000.toInt()
        for (k in 0..2) {
            val shift = 16 - 8 * k
            val c = (p shr shift and 255) / 255f
            out = out or (((1 - (1 - c) * (1 - min(0.9f, a * air[k]))) * 255 + 0.5f).toInt().coerceIn(0, 255) shl shift)
        }
        return out
    }

    companion object {
        private const val LONG = 1.5f
        private val WIND_X = sin(0.3f)
        private val WIND_Y = cos(0.3f)
        private val WHITE = floatArrayOf(0.97f, 0.98f, 1f)

        internal fun hash(x: Int, y: Int): Float {
            var h = x * -1640531527 + (y + 1) * 668265263
            h = (h xor (h ushr 15)) * -2048144789
            h = (h xor (h ushr 13)) * -1028477387
            return ((h xor (h ushr 16)) and 0xFFFFFF) / 16777216f
        }

        private fun noise(x: Float, y: Float): Float {
            val xi = kotlin.math.floor(x).toInt()
            val yi = kotlin.math.floor(y).toInt()
            val fx = smooth(x - xi)
            val fy = smooth(y - yi)
            return (hash(xi, yi) * (1 - fx) + hash(xi + 1, yi) * fx) * (1 - fy) + (hash(xi, yi + 1) * (1 - fx) + hash(xi + 1, yi + 1) * fx) * fy
        }

        private fun cloud(x: Float, y: Float) = 0.55f * noise(x, y) + 0.3f * noise(x * 2.1f + 7, y * 2.1f) + 0.15f * noise(x * 4.3f, y * 4.3f + 3)
    }
}

/** Nur das Motiv behält seine Farbe, der Rest wird schwarz-weiß. [strength] = wie grau. */
class Splash(small: RgbImage, layers: Layers, private val strength: Float, private val width: Int, private val height: Int) {
    private val sw = small.width
    private val sh = small.height
    private val keep: FloatArray = mask(small, layers)

    fun apply(px: IntArray, firstRow: Int) {
        for (i in px.indices) {
            val a = strength * (1 - LensBlur.bilinear(keep, sw, sh, (i % width + 0.5f) / width, (firstRow + i / width + 0.5f) / height, 1, 0))
            if (a <= 0.003f) continue
            val p = px[i]
            val y = luma(p) * 255
            var out = p and 0xFF000000.toInt()
            for (k in 0..2) {
                val shift = 16 - 8 * k
                val c = p shr shift and 255
                out = out or ((c + (y - c) * a + 0.5f).toInt().coerceIn(0, 255) shl shift)
            }
            px[i] = out
        }
    }

    companion object {
        /** 1 = Motiv, sauber an den Kanten im Foto entlang. */
        internal fun mask(small: RgbImage, layers: Layers): FloatArray {
            val subject = layers.subject ?: return FloatArray(small.width * small.height) { 0f }
            return LensBlur.refine(small, Layers(layers.w, layers.h, subject, 0f..1f)).also { m -> for (i in m.indices) m[i] = smooth((m[i] - 0.3f) / 0.35f) }
        }

        /** Gibt es etwas, das farbig bleiben kann, und ist es nicht das ganze Bild? */
        fun useful(layers: Layers): Boolean = layers.subject?.let { s -> s.count { it > 0.5f } / s.size.toFloat() in 0.01f..0.7f } == true
    }
}
