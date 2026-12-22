package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Ein Regler der Handbearbeitung. [signed]: -1..1, sonst 0..1. 0 heißt immer „unverändert“. */
enum class Knob(val title: String, val group: Group, val signed: Boolean = true) {
    EXPOSURE("Belichtung", Group.LIGHT),
    CONTRAST("Kontrast", Group.LIGHT),
    HIGHLIGHTS("Lichter", Group.LIGHT),
    SHADOWS("Schatten", Group.LIGHT),
    WHITES("Weiß", Group.LIGHT),
    BLACKS("Schwarz", Group.LIGHT),
    CLARITY("Klarheit", Group.LIGHT),
    FADE("Verblassen", Group.LIGHT, false),
    WARMTH("Wärme", Group.COLOR),
    TINT("Tönung", Group.COLOR),
    SATURATION("Sättigung", Group.COLOR),
    VIBRANCE("Dynamik", Group.COLOR),
    SHADOW_HUE("Schatten-Farbton", Group.SPLIT, false),
    SHADOW_COLOR("Schatten färben", Group.SPLIT, false),
    LIGHT_HUE("Lichter-Farbton", Group.SPLIT, false),
    LIGHT_COLOR("Lichter färben", Group.SPLIT, false),
    GRAIN("Körnung", Group.EFFECT, false),
    HALATION("Lichthof", Group.EFFECT, false),
    GLOW("Schimmer", Group.EFFECT, false),
    LEAK("Lichtleck", Group.EFFECT, false),
    DUST("Staub", Group.EFFECT, false),
    SCRATCHES("Kratzer", Group.EFFECT, false),
    MOTION("Bewegung", Group.EFFECT, false),
    VIGNETTE("Vignette", Group.EFFECT),
    ;

    enum class Group { LIGHT, COLOR, SPLIT, EFFECT }
}

/** Farben des Farbmischers mit ihrem Winkel im OkLCh-Farbkreis. */
enum class MixColor(val title: String, val hue: Float) {
    RED("Rot", 27f), ORANGE("Orange", 58f), YELLOW("Gelb", 102f), GREEN("Grün", 138f),
    AQUA("Türkis", 195f), BLUE("Blau", 252f), PURPLE("Lila", 300f), PINK("Pink", 345f),
}

/** Farbton, Sättigung und Helligkeit eines Farbbereichs, jeweils -1..1. */
data class Mix(val hue: Float = 0f, val saturation: Float = 0f, val light: Float = 0f)

/** Alles, was man selbst am Foto einstellt. Kommt nach dem Filter. */
data class Tune(
    val knobs: Map<Knob, Float> = emptyMap(),
    val mix: Map<MixColor, Mix> = emptyMap(),
    /** Gradationskurve: Ausgabe bei Schwarz, 25 %, 50 %, 75 % und Weiß. */
    val curve: List<Float> = FLAT,
) {
    operator fun get(k: Knob) = knobs[k] ?: 0f

    fun with(k: Knob, v: Float) = copy(knobs = if (abs(v) < 0.005f) knobs - k else knobs + (k to v.coerceIn(if (k.signed) -1f else 0f, 1f)))

    fun with(c: MixColor, m: Mix) = copy(mix = if (m == Mix()) mix - c else mix + (c to m))

    val neutral get() = this == Tune()

    fun encode() = listOf(
        knobs.entries.joinToString(",") { "${it.key.name}=${it.value}" },
        mix.entries.joinToString(",") { "${it.key.name}=${it.value.hue}/${it.value.saturation}/${it.value.light}" },
        curve.joinToString(","),
    ).joinToString("|")

    companion object {
        val FLAT = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)

        /** Unbekannte oder kaputte Teile werden übersprungen, damit alte Bearbeitungen immer aufgehen. */
        fun decode(s: String): Tune {
            val parts = s.split('|')
            fun pairs(i: Int) = parts.getOrElse(i) { "" }.split(',').mapNotNull { p -> p.split('=').takeIf { it.size == 2 } }
            val knobs = pairs(0).mapNotNull { (k, v) -> Knob.entries.find { it.name == k }?.let { knob -> v.toFloatOrNull()?.let { knob to it } } }.toMap()
            val mix = pairs(1).mapNotNull { (k, v) ->
                val f = v.split('/').mapNotNull { it.toFloatOrNull() }
                MixColor.entries.find { it.name == k }?.takeIf { f.size == 3 }?.let { it to Mix(f[0], f[1], f[2]) }
            }.toMap()
            val curve = parts.getOrElse(2) { "" }.split(',').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 5 } ?: FLAT
            return Tune(knobs, mix, curve)
        }
    }
}

/** Glatte Kurve durch die fünf Punkte, ohne überzuschwingen. */
fun curveAt(points: List<Float>, x: Float): Float {
    val n = points.size - 1
    val p = x.coerceIn(0f, 1f) * n
    val i = min(p.toInt(), n - 1)
    val t = p - i
    val d = FloatArray(n) { points[it + 1] - points[it] }
    // Steigung: harmonisches Mittel der Nachbarn, an Umkehrpunkten null
    fun slope(k: Int): Float = when {
        k == 0 -> d[0]
        k == n -> d[n - 1]
        d[k - 1] * d[k] <= 0 -> 0f
        else -> 2 * d[k - 1] * d[k] / (d[k - 1] + d[k])
    }
    val t2 = t * t
    val t3 = t2 * t
    return ((2 * t3 - 3 * t2 + 1) * points[i] + (t3 - 2 * t2 + t) * slope(i) + (3 * t2 - 2 * t3) * points[i + 1] + (t3 - t2) * slope(i + 1)).coerceIn(0f, 1f)
}

/**
 * Wendet [Tune] an, Aufbau wie [Developer]: [small] ist eine kleine Fassung des ganzen Fotos,
 * [apply] läuft dann zeilenweise und parallel.
 */
class Retoucher(private val tune: Tune, small: RgbImage, private val width: Int, private val height: Int) {
    private val sw = small.width
    private val sh = small.height
    private val map = LightMap(small)
    private val cube = Cube(::colour)

    private fun colour(lab: FloatArray) {
        var l = lab[0]
        val c0 = hypot(lab[1], lab[2])
        val hue = Ok.hue(lab[1], lab[2])
        var h = hue
        var c = c0

        // Belichtung wie in der Kamera (OkLab ist die dritte Wurzel des Lichts)
        val ev = 2f.pow(tune[Knob.EXPOSURE] * 1.6f / 3f)
        // Weiß bleibt beim Aufhellen Weiß, nur darunter rückt alles nach
        l = l * ev / (if (ev > 1f) 1 + (ev - 1) * l.pow(4) else 1f)
        c *= ev

        val coloured = min(1f, c0 / 0.05f)
        for ((color, m) in tune.mix) {
            val d = abs((hue - color.hue + 540) % 360 - 180)
            val w = exp(-(d / 24f).pow(2)) * coloured
            h += m.hue * 32f * w
            c *= 1 + m.saturation * w
            l += m.light * 0.16f * w
        }
        c *= (1 + tune[Knob.SATURATION]) * (1 + tune[Knob.VIBRANCE] * max(0f, 1 - c0 / 0.2f))

        var x = l.coerceIn(0f, 1f)
        val s = if (x < 0.55f) 0.55f * (x / 0.55f).pow(1.9f) else 1 - 0.45f * ((1 - x) / 0.45f).pow(1.9f)
        x += (s - x) * tune[Knob.CONTRAST] * 0.75f
        x += tune[Knob.WHITES] * 0.20f * x.pow(3) + tune[Knob.BLACKS] * 0.20f * (1 - x).coerceAtLeast(0f).pow(3)
        x = x.coerceIn(0f, 1f)
        if (tune.curve != Tune.FLAT) x = curveAt(tune.curve, x)
        val fade = tune[Knob.FADE] * 0.22f
        x = fade + x * (1 - fade * 1.25f)

        val rad = Math.toRadians(h.toDouble())
        var a = max(0f, c) * cos(rad).toFloat()
        var b = max(0f, c) * sin(rad).toFloat()
        // Ganz schwarz und ganz weiß bleiben neutral
        val body = (min(x, 1.02f - x) / 0.12f).coerceIn(0f, 1f)
        fun paint(hue: Float, strength: Float) {
            val t = Math.toRadians(hue * 360.0)
            a += strength * cos(t).toFloat()
            b += strength * sin(t).toFloat()
        }
        paint(tune[Knob.SHADOW_HUE], tune[Knob.SHADOW_COLOR] * 0.10f * (1 - x).pow(1.6f) * body)
        paint(tune[Knob.LIGHT_HUE], tune[Knob.LIGHT_COLOR] * 0.10f * x.pow(1.6f) * body)
        a += (tune[Knob.WARMTH] * 0.016f + tune[Knob.TINT] * 0.05f) * body
        b += (tune[Knob.WARMTH] * 0.065f - tune[Knob.TINT] * 0.012f) * body
        lab[0] = x
        lab[1] = a
        lab[2] = b
    }

    /** Bearbeitet die Zeilen ab [firstRow] direkt im Feld (0xAARRGGBB). */
    fun apply(px: IntArray, firstRow: Int) {
        if (tune.neutral) return
        val rows = px.size / width
        val side = max(width, height)
        val grainSize = max(1, side / 2200)
        val half = hypot(width / 2f, height / 2f)
        val shadows = tune[Knob.SHADOWS]
        val highlights = tune[Knob.HIGHLIGHTS]
        val clarity = tune[Knob.CLARITY]
        val vignette = tune[Knob.VIGNETTE]
        val glow = tune[Knob.GLOW]
        val halation = tune[Knob.HALATION]
        val leak = tune[Knob.LEAK]
        val noise = tune[Knob.GRAIN]
        val out = FloatArray(3)
        if (tune[Knob.MOTION] > 0) for (row in 0 until rows) motion(px, row)
        for (row in 0 until rows) {
            val y = firstRow + row
            val my = ((y + 0.5f) * sh / height - 0.5f).coerceIn(0f, sh - 1.001f)
            val y0 = my.toInt()
            val fy = my - y0
            for (x in 0 until width) {
                val i = row * width + x
                val p = px[i]
                var r = (p shr 16 and 255) / 255f
                var g = (p shr 8 and 255) / 255f
                var b = (p and 255) / 255f
                val mx = ((x + 0.5f) * sw / width - 0.5f).coerceIn(0f, sw - 1.001f)
                val x0 = mx.toInt()
                val fx = mx - x0
                val k = y0 * sw + x0
                fun at(m: FloatArray) = (m[k] * (1 - fx) + m[k + 1] * fx) * (1 - fy) + (m[k + sw] * (1 - fx) + m[k + sw + 1] * fx) * fy

                val lum = 0.30f * r + 0.59f * g + 0.11f * b
                if (shadows != 0f || highlights != 0f || clarity != 0f) {
                    val base = (at(map.slope) * lum + at(map.offset)).coerceIn(0.004f, 1f)
                    val inv = 1 - base
                    val t = max(0.002f, base + shadows * 1.5f * base * inv * inv * inv + highlights * base * base * base * inv)
                    val detail = (lum - base) * (1 + clarity)
                    val gain = (max(0.002f, t + detail * (t / base).coerceIn(0.6f, 1.8f)) / max(lum, 0.004f)).coerceIn(0.3f, 3.2f)
                    r *= gain
                    g *= gain
                    b *= gain
                }
                if (halation > 0) {
                    // Rötlicher Rand um Lampen und Himmel, wie auf Film ohne Schutzschicht; die helle Stelle selbst bleibt
                    val h = at(map.shine) * (1 - smooth((lum - 0.6f) / 0.4f)) * halation * 1.7f
                    r = 1 - (1 - r) * (1 - min(0.9f, 0.85f * h))
                    g = 1 - (1 - g) * (1 - 0.28f * h)
                    b = 1 - (1 - b) * (1 - 0.10f * h)
                }
                if (glow > 0) {
                    val s = min(0.85f, at(map.shine) * glow)
                    r = 1 - (1 - r) * (1 - s)
                    g = 1 - (1 - g) * (1 - s * 0.94f)
                    b = 1 - (1 - b) * (1 - s * 0.86f)
                }
                cube.at(r, g, b, out)
                r = out[0]
                g = out[1]
                b = out[2]
                if (leak > 0) {
                    val u = x / width.toFloat()
                    val v = y / height.toFloat()
                    val s = leak * leakAt(u, v)
                    r = 1 - (1 - r) * (1 - min(1f, s))
                    g = 1 - (1 - g) * (1 - min(1f, s * (0.30f + 0.35f * s)))
                    b = 1 - (1 - b) * (1 - min(1f, s * 0.10f))
                }
                if (vignette != 0f) {
                    val d = hypot(x - width / 2f, y - height / 2f) / half
                    val f = smooth((d - 0.3f) / 0.8f)
                    val m = if (vignette > 0) 1 - vignette * 0.8f * f else 1f
                    val w = if (vignette < 0) -vignette * 0.7f * f else 0f
                    r = r * m + (1 - r) * w
                    g = g * m + (1 - g) * w
                    b = b * m + (1 - b) * w
                }
                val n = if (noise > 0) grain(x / grainSize, y / grainSize) * noise * 0.16f * (0.35f + 2.6f * lum * (1 - lum)) else 0f
                px[i] = (p and 0xFF000000.toInt()) or (byte(r + n) shl 16) or (byte(g + n) shl 8) or byte(b + n)
            }
        }
        marks(px, firstRow, rows)
    }

    /** Zwei warme Lichtstreifen vom Rand her. */
    private fun leakAt(u: Float, v: Float): Float {
        val right = exp(-((1 - u) / 0.16f).pow(2)) * (0.55f + 0.45f * sin(v * 5.2f + 0.6f))
        val corner = exp(-(hypot(u - 0.02f, (v - 0.12f) * 1.3f) / 0.34f).pow(2)) * 0.8f
        return min(1f, (right + corner) * 1.25f) * 0.95f
    }

    /** Seitliches Verwischen, in der Mitte bleibt das Motiv scharf. */
    private fun motion(px: IntArray, row: Int) {
        val o = row * width
        val sum = Array(3) { IntArray(width + 1) }
        for (x in 0 until width) {
            val p = px[o + x]
            for (c in 0..2) sum[c][x + 1] = sum[c][x] + (p shr (16 - 8 * c) and 255)
        }
        val reach = tune[Knob.MOTION] * width * 0.07f
        for (x in 0 until width) {
            val r = (reach * smooth((abs(x / (width / 2f) - 1) - 0.12f) / 0.7f)).roundToInt()
            if (r == 0) continue
            val a = max(0, x - r)
            val b = min(width, x + r + 1)
            var q = px[o + x] and 0xFF000000.toInt()
            for (c in 0..2) q = q or ((sum[c][b] - sum[c][a]) / (b - a) shl (16 - 8 * c))
            px[o + x] = q
        }
    }

    /** Staub und Kratzer. Feste Zufallsfolge: Vorschau und gespeichertes Foto sehen gleich aus. */
    private fun marks(px: IntArray, firstRow: Int, rows: Int) {
        val side = max(width, height).toFloat()
        fun lighten(x: Int, y: Int, a: Float) {
            if (x !in 0 until width || y !in firstRow until firstRow + rows || a <= 0) return
            val i = (y - firstRow) * width + x
            val p = px[i]
            fun mix(c: Int) = (c + (238 - c) * min(1f, a)).toInt()
            px[i] = (p and 0xFF000000.toInt()) or (mix(p shr 16 and 255) shl 16) or (mix(p shr 8 and 255) shl 8) or mix(p and 255)
        }
        val dust = tune[Knob.DUST]
        if (dust > 0) {
            val rnd = java.util.Random(7)
            repeat((30 + 130 * dust).toInt()) {
                val cx = rnd.nextFloat() * width
                val cy = rnd.nextFloat() * height
                val r = max(0.7f, side * (0.0006f + 0.0016f * rnd.nextFloat().pow(3)))
                val long = if (rnd.nextInt(5) == 0) 4f else 1f
                val a = (0.35f + 0.5f * rnd.nextFloat()) * (0.4f + 0.6f * dust)
                val angle = rnd.nextFloat() * 3.14f
                val e = (r * long + 1).toInt() + 1
                for (y in max(firstRow, cy.toInt() - e)..min(firstRow + rows - 1, cy.toInt() + e)) for (x in cx.toInt() - e..cx.toInt() + e) {
                    val dx = (x - cx) * cos(angle) + (y - cy) * sin(angle)
                    val dy = -(x - cx) * sin(angle) + (y - cy) * cos(angle)
                    lighten(x, y, a * (1.4f - hypot(dx / long, dy) / r).coerceIn(0f, 1f))
                }
            }
        }
        val scratches = tune[Knob.SCRATCHES]
        if (scratches > 0) {
            val rnd = java.util.Random(23)
            repeat((3 + 11 * scratches).toInt()) {
                val cx = rnd.nextFloat() * width
                val from = rnd.nextFloat() * height * 0.7f
                val to = from + height * (0.15f + 0.7f * rnd.nextFloat())
                val lean = (rnd.nextFloat() - 0.5f) * 0.03f
                val a = (0.25f + 0.4f * rnd.nextFloat()) * (0.4f + 0.6f * scratches)
                val w = max(1f, side * 0.0005f)
                for (y in max(firstRow, from.toInt())..min(firstRow + rows - 1, to.toInt())) {
                    val x = cx + (y - from) * lean + sin(y / side * 40f) * side * 0.0006f
                    val fade = smooth(min(y - from, to - y) / (height * 0.05f))
                    for (q in 0..w.toInt()) lighten(x.toInt() + q, y, a * fade * (1f - q / (w + 1)))
                }
            }
        }
    }
}
