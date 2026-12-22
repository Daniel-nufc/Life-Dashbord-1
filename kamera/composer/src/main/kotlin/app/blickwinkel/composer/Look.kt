package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Verschiebt einen Farbbereich. Winkel im OkLCh-Farbkreis:
 * Rot 29, Haut und Orange 60, Gelb 105, Laub 130, Grün 145, Türkis 195, Himmel 250, Lila 310.
 */
data class HueShift(val hue: Float, val width: Float, val turn: Float = 0f, val saturation: Float = 1f, val light: Float = 0f)

/** Ein Farbton zum Einfärben: Winkel wie bei [HueShift] und Stärke (0..0.1). */
data class Tint(val hue: Float, val strength: Float)

/** Die komplette Bearbeitung eines Looks. Alles 0 bzw. 1 = unverändert. */
data class Grade(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    /** Dunkle Bereiche aufhellen und helle zurückholen, örtlich und ohne Höfe. */
    val shadows: Float = 0f,
    val highlights: Float = 0f,
    val clarity: Float = 0f,
    val warmth: Float = 0f,
    val saturation: Float = 1f,
    val vibrance: Float = 0f,
    val fade: Float = 0f,
    val shadowTint: Tint = Tint(0f, 0f),
    val lightTint: Tint = Tint(0f, 0f),
    val hues: List<HueShift> = emptyList(),
    val vignette: Float = 0f,
    val glow: Float = 0f,
    val grain: Float = 0f,
)

private const val ORANGE = 65f
private const val TEAL = 215f
private const val BLUE = 255f

enum class Look(val title: String, internal val grade: Grade?) {
    /** Schaut sich das Foto an und stellt den passenden Look zusammen. */
    AUTO("Auto", null),
    ORIGINAL("Original", null),
    GOLD("Gold", Grade(
        0.04f, 0.22f, 0.45f, 0.45f, 0.25f, 0.045f, 1.05f, 0.30f, 0.02f, Tint(45f, 0.018f), Tint(80f, 0.045f),
        listOf(HueShift(135f, 35f, -22f, 0.95f), HueShift(250f, 40f, -12f, 0.75f)), 0.22f, 0.25f,
    )),
    KINO("Kino", Grade(
        -0.02f, 0.34f, 0.45f, 0.55f, 0.35f, 0.01f, 0.95f, 0.25f, 0.03f, Tint(TEAL, 0.045f), Tint(ORANGE, 0.045f),
        listOf(HueShift(135f, 35f, -14f, 0.65f), HueShift(250f, 40f, -12f, 0.95f, -0.03f)), 0.30f, 0.10f, 0.12f,
    )),
    ABENDROT("Abendrot", Grade(
        0f, 0.26f, 0.40f, 0.55f, 0.2f, 0.035f, 1.12f, 0.35f, 0.02f, Tint(310f, 0.045f), Tint(50f, 0.06f),
        listOf(HueShift(105f, 30f, -28f, 1.1f), HueShift(135f, 30f, -35f, 0.7f), HueShift(250f, 45f, 35f, 0.85f)), 0.20f, 0.35f,
    )),
    HERBST("Herbst", Grade(
        0.02f, 0.25f, 0.45f, 0.40f, 0.35f, 0.025f, 1.05f, 0.30f, 0.03f, Tint(40f, 0.02f), Tint(80f, 0.025f),
        listOf(HueShift(132f, 38f, -58f, 1.15f), HueShift(250f, 40f, -10f, 0.65f)), 0.22f, 0.10f, 0.06f,
    )),
    LEUCHTEND("Leuchtend", Grade(
        0.06f, 0.30f, 0.50f, 0.55f, 0.40f, 0.008f, 1.18f, 0.55f, 0f,
        hues = listOf(HueShift(250f, 40f, 2f, 1.12f, -0.05f), HueShift(130f, 35f, 4f, 0.95f)),
    )),
    TROPEN("Tropen", Grade(
        0.08f, 0.22f, 0.55f, 0.50f, 0.25f, 0.012f, 1.08f, 0.40f, 0f, Tint(TEAL, 0.02f), Tint(75f, 0.02f),
        listOf(HueShift(250f, 45f, -24f, 1.15f, 0.02f), HueShift(130f, 30f, 14f, 0.95f)), 0f, 0.15f,
    )),
    MOODY("Moody", Grade(
        -0.12f, 0.24f, 0.30f, 0.65f, 0.45f, -0.004f, 0.72f, 0.05f, 0.06f, Tint(190f, 0.026f), Tint(70f, 0.022f),
        listOf(HueShift(135f, 40f, -18f, 0.45f, -0.05f), HueShift(250f, 45f, -20f, 0.55f, -0.04f), HueShift(55f, 25f, 0f, 1.2f)), 0.42f, 0f, 0.14f,
    )),
    FILM("Film", Grade(
        0.06f, 0.10f, 0.40f, 0.45f, 0.08f, 0.014f, 0.92f, 0.12f, 0.08f, Tint(170f, 0.016f), Tint(70f, 0.028f),
        listOf(HueShift(135f, 35f, -10f, 0.75f), HueShift(250f, 40f, -16f, 0.85f, 0.02f)), 0.10f, 0.18f, 0.20f,
    )),
    RETRO("Retro", Grade(
        0.05f, 0.04f, 0.30f, 0.45f, 0f, 0.035f, 0.80f, 0f, 0.16f, Tint(350f, 0.030f), Tint(95f, 0.050f),
        listOf(HueShift(250f, 45f, -45f, 0.8f, 0.03f), HueShift(135f, 35f, -25f, 0.8f)), 0.28f, 0.22f, 0.30f,
    )),
    PASTELL("Pastell", Grade(
        0.17f, -0.10f, 0.55f, 0.35f, -0.10f, 0.006f, 0.82f, 0.18f, 0.10f, Tint(300f, 0.022f), Tint(20f, 0.022f),
        listOf(HueShift(250f, 45f, -14f, 1f, 0.05f), HueShift(135f, 35f, 10f, 0.7f, 0.04f)), 0f, 0.45f,
    )),
    NACHT("Neon", Grade(
        0f, 0.36f, 0.50f, 0.50f, 0.35f, -0.012f, 1.15f, 0.35f, 0.02f, Tint(285f, 0.060f), Tint(345f, 0.035f),
        listOf(HueShift(250f, 45f, 18f, 1.15f), HueShift(135f, 40f, 40f, 0.38f), HueShift(85f, 35f, -22f, 1.05f)), 0.32f, 0.45f,
    )),
    NORDISCH("Nordisch", Grade(
        0.04f, 0.18f, 0.40f, 0.50f, 0.35f, -0.026f, 0.62f, 0f, 0.05f, Tint(240f, 0.026f), Tint(220f, 0.012f),
        listOf(HueShift(135f, 40f, 12f, 0.5f)), 0.14f, 0.10f,
    )),
    EIS("Eis", Grade(
        0.07f, 0.28f, 0.40f, 0.40f, 0.45f, -0.045f, 0.95f, 0.20f, 0f, Tint(BLUE, 0.045f), Tint(210f, 0.022f),
        listOf(HueShift(135f, 40f, 16f, 0.42f)), 0.12f, 0.15f,
    )),
    SW("S/W", Grade(0.03f, 0.36f, 0.40f, 0.50f, 0.45f, saturation = 0f, grain = 0.10f)),
    NOIR("Noir", Grade(
        -0.10f, 0.75f, 0.10f, 0.55f, 0.70f, 0f, 0f, vignette = 0.55f, grain = 0.32f,
        hues = listOf(HueShift(250f, 45f, 0f, 1f, -0.12f)),
    )),
    ;

    companion object {
        /** Stellt den Auto-Look passend zum Foto zusammen: Licht, Farben und Stimmung entscheiden. */
        fun autoGrade(img: RgbImage): Grade {
            val n = img.pixels.size.toFloat()
            val light = FloatArray(img.pixels.size)
            var gold = 0f
            var sky = 0f
            var plants = 0f
            var skin = 0f
            var colour = 0f
            val lab = FloatArray(3)
            for (i in img.pixels.indices) {
                Ok.fromRgb(img.pixels[i], lab)
                val l = lab[0]
                val c = hypot(lab[1], lab[2])
                val h = Ok.hue(lab[1], lab[2])
                val top = i / img.width < img.height * 0.65f
                light[i] = l
                colour += c / n
                if (c > 0.05f && h in 25f..100f && l > 0.6f && top) gold += 1 / n
                if (c > 0.035f && h in 215f..285f && l > 0.35f && top) sky += 1 / n
                if (c > 0.04f && h in 100f..160f) plants += 1 / n
                if (c in 0.03f..0.13f && h in 35f..75f && l in 0.45f..0.9f && !top) skin += 1 / n
            }
            light.sort()
            val mid = light[light.size / 2]
            val spread = light[(light.size * 0.95f).toInt()] - light[(light.size * 0.05f).toInt()]
            val flat = ((0.62f - spread) / 0.35f).coerceIn(0f, 1f) // trübes, kontrastarmes Licht
            val dull = ((0.055f - colour) / 0.04f).coerceIn(0f, 1f)

            val base = Grade(
                exposure = 0.02f, contrast = 0.26f + 0.16f * flat, shadows = 0.55f, highlights = 0.60f,
                clarity = 0.38f + 0.15f * flat, saturation = 1.06f, vibrance = 0.45f + 0.25f * dull, vignette = 0.16f, glow = 0.12f,
            )
            return when {
                // Nacht: warme Lichter, blaue Schatten
                mid < 0.33f && gold < 0.12f -> base.copy(
                    shadows = 0.65f, contrast = 0.30f, warmth = 0.004f, shadowTint = Tint(255f, 0.035f), lightTint = Tint(70f, 0.040f), glow = 0.35f,
                )
                // Sonnenauf- und -untergang: glühend warm, Schatten leicht violett
                gold > 0.10f -> base.copy(
                    warmth = 0.022f, saturation = 1.12f, shadowTint = Tint(290f, 0.026f), lightTint = Tint(62f, 0.042f), glow = 0.30f,
                    hues = listOf(HueShift(135f, 32f, -20f, 0.85f), HueShift(100f, 28f, -14f, 1.08f)),
                )
                // Blauer Himmel: tief und leicht türkis, Grün sonnig
                sky > 0.14f -> base.copy(
                    warmth = 0.012f, shadowTint = Tint(235f, 0.016f), lightTint = Tint(68f, 0.026f),
                    hues = listOf(HueShift(250f, 40f, -3f, 1.05f, -0.05f), HueShift(130f, 34f, -9f, 0.88f, -0.01f)),
                )
                // Viel Grün: warmes Waldlicht statt Giftgrün
                plants > 0.30f -> base.copy(
                    warmth = 0.022f, shadowTint = Tint(200f, 0.018f), lightTint = Tint(80f, 0.036f), glow = 0.25f,
                    hues = listOf(HueShift(130f, 36f, -16f, 0.86f, -0.01f)),
                )
                // Menschen und warme Innenräume: sanft
                skin > 0.25f -> base.copy(
                    contrast = 0.20f, clarity = 0.22f, warmth = 0.010f, vibrance = 0.30f, shadowTint = Tint(230f, 0.016f), lightTint = Tint(65f, 0.022f), glow = 0.20f,
                )
                // Grauer Tag in der Stadt: Kinofarben bringen die Stimmung
                else -> base.copy(
                    warmth = 0.010f, shadowTint = Tint(225f, 0.036f), lightTint = Tint(68f, 0.038f), vignette = 0.24f,
                    hues = listOf(HueShift(135f, 35f, -14f, 0.8f), HueShift(250f, 40f, -16f, 1.05f, -0.03f)),
                )
            }
        }
    }
}

/** OkLab-Farbraum: Helligkeit und Farbe lassen sich darin unabhängig ändern. */
internal object Ok {
    private val linear = FloatArray(256) { i -> (i / 255f).let { if (it <= 0.04045f) it / 12.92f else ((it + 0.055f) / 1.055f).pow(2.4f) } }

    fun hue(a: Float, b: Float): Float {
        val h = Math.toDegrees(atan2(b, a).toDouble()).toFloat()
        return if (h < 0) h + 360 else h
    }

    fun fromRgb(p: Int, out: FloatArray) = fromLinear(linear[p shr 16 and 255], linear[p shr 8 and 255], linear[p and 255], out)

    private fun fromLinear(r: Float, g: Float, b: Float, out: FloatArray) {
        val l = cbrt(0.4122215f * r + 0.5363325f * g + 0.0514460f * b)
        val m = cbrt(0.2119035f * r + 0.6806995f * g + 0.1073970f * b)
        val s = cbrt(0.0883025f * r + 0.2817188f * g + 0.6299787f * b)
        out[0] = 0.2104543f * l + 0.7936178f * m - 0.0040720f * s
        out[1] = 1.9779985f * l - 2.4285922f * m + 0.4505937f * s
        out[2] = 0.0259040f * l + 0.7827718f * m - 0.8086758f * s
    }

    fun fromSrgb(r: Float, g: Float, b: Float, out: FloatArray) {
        fun lin(x: Float) = if (x <= 0.04045f) x / 12.92f else ((x + 0.055f) / 1.055f).pow(2.4f)
        fromLinear(lin(r), lin(g), lin(b), out)
    }

    /** Schreibt sRGB (0..1); false, wenn die Farbe nicht darstellbar ist. */
    fun toSrgb(l0: Float, a: Float, b: Float, out: FloatArray): Boolean {
        val l = (l0 + 0.3963378f * a + 0.2158038f * b).let { it * it * it }
        val m = (l0 - 0.1055613f * a - 0.0638542f * b).let { it * it * it }
        val s = (l0 - 0.0894842f * a - 1.2914855f * b).let { it * it * it }
        out[0] = 4.0767417f * l - 3.3077116f * m + 0.2309699f * s
        out[1] = -1.2684380f * l + 2.6097574f * m - 0.3413194f * s
        out[2] = -0.0041961f * l - 0.7034186f * m + 1.7076147f * s
        var ok = true
        for (i in 0..2) {
            if (out[i] < -0.002f || out[i] > 1.002f) ok = false
            val x = out[i].coerceIn(0f, 1f)
            out[i] = if (x <= 0.0031308f) x * 12.92f else 1.055f * x.pow(1 / 2.4f) - 0.055f
        }
        return ok
    }
}

/**
 * Wendet einen Look auf ein Foto an. [small] ist eine kleine Fassung (etwa 256 px) des ganzen Fotos,
 * daraus entstehen die örtlichen Anpassungen; [apply] kann dann zeilenweise und parallel laufen.
 */
class Developer(look: Look, small: RgbImage, private val width: Int, private val height: Int) {
    private val grade = if (look == Look.AUTO) Look.autoGrade(small) else look.grade
    private val sw = small.width
    private val sh = small.height
    private val slope: FloatArray
    private val offset: FloatArray
    private val shine: FloatArray
    private val gamma: Float
    private val cube: FloatArray

    init {
        val y = FloatArray(small.pixels.size) { luma(small.pixels[it]) }
        // Geführter Filter: glatte Helligkeitskarte, die an Kanten nicht ausläuft
        val r = max(2, max(sw, sh) / 20)
        val m = box(y, r)
        val v = box(FloatArray(y.size) { y[it] * y[it] }, r)
        val a = FloatArray(y.size) { val q = v[it] - m[it] * m[it]; q / (q + 0.006f) }
        slope = box(a, r)
        offset = box(FloatArray(y.size) { m[it] * (1 - a[it]) }, r)
        var g = FloatArray(y.size) { max(0f, y[it] - 0.70f) / 0.30f }
        repeat(2) { g = box(g, max(2, max(sw, sh) / 26)) }
        shine = g

        // Zu dunkle oder zu helle Fotos halb in Richtung Mitte holen
        val sorted = y.sortedArray()
        val mid = sorted[y.size / 2].coerceIn(0.03f, 0.97f)
        gamma = (1f + 0.45f * (ln(0.44f) / ln(mid) - 1f)).coerceIn(0.72f, 1.18f)
        cube = if (grade == null) FloatArray(0) else bake(grade)
    }

    private fun box(src: FloatArray, r: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)
        for (y in 0 until sh) for (x in 0 until sw) {
            var s = 0f
            for (k in -r..r) s += src[y * sw + (x + k).coerceIn(0, sw - 1)]
            tmp[y * sw + x] = s / (2 * r + 1)
        }
        for (y in 0 until sh) for (x in 0 until sw) {
            var s = 0f
            for (k in -r..r) s += tmp[(y + k).coerceIn(0, sh - 1) * sw + x]
            out[y * sw + x] = s / (2 * r + 1)
        }
        return out
    }

    /** Farbtabelle mit 33×33×33 Stützstellen. */
    private fun bake(g: Grade): FloatArray {
        val out = FloatArray(N * N * N * 3)
        val lab = FloatArray(3)
        val rgb = FloatArray(3)
        for (ri in 0 until N) for (gi in 0 until N) for (bi in 0 until N) {
            Ok.fromSrgb(ri / (N - 1f), gi / (N - 1f), bi / (N - 1f), lab)
            colour(g, lab)
            // Nicht darstellbare Farben behutsam entsättigen statt hart abschneiden
            var a = lab[1]
            var b = lab[2]
            var tries = 0
            while (!Ok.toSrgb(lab[0], a, b, rgb) && tries++ < 24) {
                a *= 0.94f
                b *= 0.94f
            }
            rgb.copyInto(out, ((ri * N + gi) * N + bi) * 3)
        }
        return out
    }

    private fun colour(g: Grade, lab: FloatArray) {
        var l = lab[0]
        var c = hypot(lab[1], lab[2])
        var h = Ok.hue(lab[1], lab[2])
        val coloured = min(1f, c / 0.05f)
        var turn = 0f
        var sat = 1f
        var lift = 0f
        for (s in g.hues) {
            val d = abs((h - s.hue + 540) % 360 - 180)
            val w = exp(-(d / s.width).pow(2)) * coloured
            turn += s.turn * w
            sat *= 1 + (s.saturation - 1) * w
            lift += s.light * w
        }
        h += turn
        // Blasse Farben stärker anheben als kräftige; Hauttöne schonen
        val skin = exp(-((h - 58f) / 18f).pow(2)) * (if (c in 0.03f..0.14f) 1f else 0f)
        c *= sat * g.saturation * (1 + g.vibrance * max(0f, 1 - c / 0.22f) * (1 - 0.6f * skin))

        l = (l + lift).coerceIn(0f, 1f)
        l = l.pow(1f / (1f + g.exposure * 1.5f))
        val x = l.coerceIn(0f, 1f)
        // S-Kurve um das mittlere Grau
        val s = if (x < 0.55f) 0.55f * (x / 0.55f).pow(1.9f) else 1 - 0.45f * ((1 - x) / 0.45f).pow(1.9f)
        l = x + (s - x) * g.contrast
        l = g.fade + l * (1 - g.fade * 1.25f)

        val rad = Math.toRadians(h.toDouble())
        var a = c * cos(rad).toFloat()
        var b = c * sin(rad).toFloat()
        // Ganz schwarz und ganz weiß bleiben neutral, sonst wirkt es schmutzig
        val body = min(1f, min(l, 1.02f - l) / 0.12f).coerceIn(0f, 1f)
        val dark = (1 - x).pow(1.6f) * body
        val bright = x.pow(1.6f) * body
        a += tint(g.shadowTint, true) * dark + tint(g.lightTint, true) * bright + g.warmth * 0.25f * body
        b += tint(g.shadowTint, false) * dark + tint(g.lightTint, false) * bright + g.warmth * body
        if (g.saturation == 0f) {
            a = 0f
            b = 0f
        }
        lab[0] = l.coerceIn(0f, 1f)
        lab[1] = a
        lab[2] = b
    }

    private fun tint(t: Tint, first: Boolean): Float {
        val r = Math.toRadians(t.hue.toDouble())
        return t.strength * (if (first) cos(r) else sin(r)).toFloat()
    }

    /** Bearbeitet die Zeilen ab [firstRow] direkt im Feld (0xAARRGGBB). [amount]: Stärke 0..1. */
    fun apply(px: IntArray, firstRow: Int, amount: Float = 1f) {
        val g = grade ?: return
        val rows = px.size / width
        val grainSize = max(1, max(width, height) / 2200)
        val half = hypot(width / 2f, height / 2f)
        for (row in 0 until rows) {
            val y = firstRow + row
            val my = ((y + 0.5f) * sh / height - 0.5f).coerceIn(0f, sh - 1.001f)
            val y0 = my.toInt()
            val fy = my - y0
            for (x in 0 until width) {
                val i = row * width + x
                val p = px[i]
                val r0 = (p shr 16 and 255) / 255f
                val g0 = (p shr 8 and 255) / 255f
                val b0 = (p and 255) / 255f
                val mx = ((x + 0.5f) * sw / width - 0.5f).coerceIn(0f, sw - 1.001f)
                val x0 = mx.toInt()
                val fx = mx - x0
                val k = y0 * sw + x0
                val w00 = (1 - fx) * (1 - fy)
                val w10 = fx * (1 - fy)
                val w01 = (1 - fx) * fy
                val w11 = fx * fy
                fun at(m: FloatArray) = m[k] * w00 + m[k + 1] * w10 + m[k + sw] * w01 + m[k + sw + 1] * w11

                // Örtliche Tonwerte: Grundhelligkeit anpassen, feine Zeichnung behalten oder verstärken
                val lum = 0.30f * r0 + 0.59f * g0 + 0.11f * b0
                val base = (at(slope) * lum + at(offset)).coerceIn(0.004f, 1f)
                var t = base.pow(gamma)
                val inv = 1 - t
                t += g.shadows * 1.7f * t * inv * inv * inv - g.highlights * 1.0f * t * t * t * inv
                val detail = (lum - base) * (1 + g.clarity)
                var gain = max(0.002f, t + detail * (t / base).coerceIn(0.6f, 1.8f)) / max(lum, 0.004f)
                gain = gain.coerceIn(0.35f, 3.2f)
                if (g.vignette > 0) {
                    val d = hypot(x - width / 2f, y - height / 2f) / half
                    gain *= 1 - g.vignette * smooth((d - 0.35f) / 0.75f)
                }
                val glow = if (g.glow > 0) at(shine) * g.glow * 0.45f else 0f
                var r = r0 * gain
                var gg = g0 * gain
                var b = b0 * gain
                // Überlauf weich in Richtung Weiß führen
                val hi = max(r, max(gg, b))
                if (hi > 1f) {
                    val y1 = min(1f, 0.30f * r + 0.59f * gg + 0.11f * b)
                    val q = (1 - y1) / max(hi - y1, 1e-4f)
                    r = y1 + (r - y1) * q
                    gg = y1 + (gg - y1) * q
                    b = y1 + (b - y1) * q
                }
                r = 1 - (1 - r) * (1 - glow)
                gg = 1 - (1 - gg) * (1 - glow * 0.88f)
                b = 1 - (1 - b) * (1 - glow * 0.72f)

                val pr = r.coerceIn(0f, 1f) * (N - 1)
                val pg = gg.coerceIn(0f, 1f) * (N - 1)
                val pb = b.coerceIn(0f, 1f) * (N - 1)
                val ir = min(pr.toInt(), N - 2)
                val ig = min(pg.toInt(), N - 2)
                val ib = min(pb.toInt(), N - 2)
                val dr = pr - ir
                val dg = pg - ig
                val db = pb - ib
                val o = ((ir * N + ig) * N + ib) * 3
                fun look(c: Int): Float {
                    fun edge(q: Int) = cube[q + c] + (cube[q + c + 3] - cube[q + c]) * db
                    val c0 = edge(o) + (edge(o + N * 3) - edge(o)) * dg
                    val c1 = edge(o + N * N * 3) + (edge(o + N * N * 3 + N * 3) - edge(o + N * N * 3)) * dg
                    return c0 + (c1 - c0) * dr
                }
                var nr = look(0)
                var ng = look(1)
                var nb = look(2)
                if (g.grain > 0) {
                    val noise = grain(x / grainSize, y / grainSize) * g.grain * 0.16f * (0.35f + 2.6f * lum * (1 - lum))
                    nr += noise
                    ng += noise
                    nb += noise
                }
                // Winziges Rauschen verhindert Streifen im glatten Himmel
                val dither = (grain(x, y) * 0.5f) / 255f
                px[i] = (p and 0xFF000000.toInt()) or
                    (byte(r0 + (nr - r0) * amount + dither) shl 16) or
                    (byte(g0 + (ng - g0) * amount + dither) shl 8) or byte(b0 + (nb - b0) * amount + dither)
            }
        }
    }

    private fun byte(v: Float) = (v * 255f + 0.5f).toInt().coerceIn(0, 255)

    private fun smooth(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

    /** Gleichmäßiges Pseudo-Rauschen -1..1, für jeden Bildpunkt fest. */
    private fun grain(x: Int, y: Int): Float {
        var h = x * 374761393 + y * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return ((h and 0xFFFF) - (h ushr 16 and 0xFFFF)) / 65536f
    }

    private companion object {
        const val N = 33

        fun luma(p: Int) = (0.30f * (p shr 16 and 255) + 0.59f * (p shr 8 and 255) + 0.11f * (p and 255)) / 255f
    }
}
