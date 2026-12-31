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
    /** Wie viel vom Farbstich des Lichts herausgerechnet wird: 1 = Weiß ist weiß. */
    val neutral: Float = 0f,
)

enum class Mood(val title: String) {
    NIGHT("Nacht"), GOLDEN("Abendlicht"), SKY("Himmel"), WATER("Wasser"), GREEN("Natur"), AUTUMN("Herbst"), SNOW("Schnee"),
    GREY("trüber Tag"), PEOPLE("Menschen"), INDOOR("Drinnen"), FOOD("Essen"), FLOWER("Blumen"), CITY("Unterwegs"),
}

/** [flat]: trübes Licht, [dull]: blasse Farben (0..1). [snow]: viel fast farbloses Weiß. [orange]: Anteil warmer, kräftiger Farben, [plants]: Grün. [light]: mittlere Helligkeit. */
class Traits(val mood: Mood, val flat: Float, val dull: Float, val snow: Boolean, val orange: Float, val plants: Float, val light: Float)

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
        -0.03f, 0.40f, 0.36f, 0.60f, 0.35f, 0f, 0.98f, 0.22f, 0.015f, Tint(218f, 0.050f), Tint(52f, 0.040f),
        listOf(HueShift(135f, 35f, -8f, 0.62f, -0.02f), HueShift(250f, 40f, -14f, 1.0f, -0.04f), HueShift(50f, 28f, 0f, 1.12f)), 0.26f, 0.10f, 0.08f, neutral = 0.35f,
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
        hues = listOf(HueShift(250f, 40f, 0f, 1.12f, -0.05f), HueShift(285f, 24f, -16f, 0.95f), HueShift(130f, 35f, 4f, 0.95f)),
    )),
    TROPEN("Tropen", Grade(
        0.08f, 0.22f, 0.55f, 0.50f, 0.25f, 0.012f, 1.08f, 0.40f, 0f, Tint(TEAL, 0.02f), Tint(75f, 0.02f),
        listOf(HueShift(250f, 45f, -24f, 1.15f, 0.02f), HueShift(130f, 30f, 14f, 0.95f)), 0f, 0.15f,
    )),
    MOODY("Moody", Grade(
        -0.10f, 0.38f, 0.26f, 0.68f, 0.45f, 0f, 0.74f, 0.08f, 0.035f, Tint(232f, 0.040f), Tint(55f, 0.020f),
        listOf(HueShift(135f, 40f, -4f, 0.42f, -0.05f), HueShift(250f, 45f, -4f, 0.65f, -0.06f), HueShift(45f, 26f, 0f, 1.25f)), 0.36f, 0f, 0.10f, neutral = 0.3f,
    )),
    FILM("Film", Grade(
        0.03f, 0.24f, 0.34f, 0.60f, 0.08f, 0.004f, 0.90f, 0.14f, 0.055f, Tint(185f, 0.026f), Tint(48f, 0.024f),
        listOf(HueShift(135f, 35f, -10f, 0.70f), HueShift(250f, 40f, -16f, 0.88f, 0.01f)), 0.10f, 0.16f, 0.22f, neutral = 0.35f,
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
        listOf(HueShift(140f, 26f, 10f, 0.60f)), 0.12f, 0.15f,
    )),
    KLAR("Klar", Grade(
        0.10f, 0.42f, 0.60f, 0.60f, 0.50f, 0f, 1.08f, 0.45f, 0f, Tint(240f, 0.008f), neutral = 0.85f,
    )),
    FRISCH("Frisch", Grade(
        0.16f, 0.10f, 0.60f, 0.45f, 0.12f, -0.008f, 0.98f, 0.35f, 0.03f, Tint(200f, 0.024f), Tint(190f, 0.008f),
        listOf(HueShift(118f, 36f, 8f, 0.92f, 0.03f), HueShift(250f, 45f, -12f, 1f, 0.04f)), 0f, 0.25f, neutral = 0.6f,
    )),
    WALD("Wald", Grade(
        -0.06f, 0.32f, 0.35f, 0.60f, 0.45f, -0.004f, 0.95f, 0.15f, 0.02f, Tint(170f, 0.030f), Tint(95f, 0.012f),
        listOf(HueShift(116f, 36f, 13f, 0.85f, -0.07f), HueShift(250f, 45f, -14f, 0.6f)), 0.28f, 0.08f, neutral = 0.2f,
    )),
    LECKER("Lecker", Grade(
        0.17f, 0.20f, 0.60f, 0.45f, 0.45f, 0.012f, 1.20f, 0.42f, 0f, Tint(30f, 0.016f), Tint(75f, 0.010f),
        listOf(HueShift(40f, 28f, 0f, 1.18f), HueShift(125f, 32f, 8f, 1.10f, 0.02f)), 0.14f, 0.12f, neutral = 0.7f,
    )),
    PORTRAET("Porträt", Grade(
        0.13f, 0.22f, 0.46f, 0.56f, 0f, 0.003f, 1.02f, 0.22f, 0f, Tint(285f, 0.012f), Tint(45f, 0.008f),
        listOf(HueShift(135f, 40f, 6f, 0.62f, 0.02f), HueShift(250f, 45f, 0f, 0.82f, 0.02f)), 0.10f, 0.24f, neutral = 0.6f,
    )),
    DIA("Dia", Grade(
        -0.08f, 0.48f, 0.25f, 0.60f, 0.40f, 0.004f, 1.30f, 0.25f, 0f, Tint(265f, 0.026f), Tint(60f, 0.018f),
        listOf(HueShift(250f, 40f, 8f, 1.2f, -0.08f), HueShift(35f, 25f, -4f, 1.15f), HueShift(130f, 35f, 8f, 1.1f, -0.04f)), 0.24f, 0f, 0.08f,
    )),
    NACHTFILM("Nachtfilm", Grade(
        0.06f, 0.22f, 0.55f, 0.35f, 0.10f, -0.030f, 0.90f, 0.10f, 0.06f, Tint(190f, 0.060f), Tint(25f, 0.030f),
        listOf(HueShift(105f, 30f, -30f, 1.1f), HueShift(250f, 45f, -40f, 0.7f)), 0.18f, 0.40f, 0.42f,
    )),
    SW("S/W", Grade(0.03f, 0.36f, 0.40f, 0.50f, 0.45f, saturation = 0f, grain = 0.10f)),
    NOIR("Noir", Grade(
        -0.10f, 0.75f, 0.10f, 0.55f, 0.70f, 0f, 0f, vignette = 0.55f, grain = 0.32f,
        hues = listOf(HueShift(250f, 45f, 0f, 1f, -0.12f)),
    )),
    ;

    companion object {
        /** Schaut nach Licht und Farben, um welche Art Foto es geht. */
        fun traits(img: RgbImage): Traits {
            val n = img.pixels.size.toFloat()
            val light = FloatArray(img.pixels.size)
            var gold = 0f
            var black = 0f
            var sky = 0f
            var plants = 0f
            var skin = 0f
            var colour = 0f
            var orange = 0f
            var glowing = 0f
            var white = 0f
            var blueLow = 0f
            var upper = 0f
            var lower = 0f
            val lab = FloatArray(3)
            for (i in img.pixels.indices) {
                Ok.fromRgb(img.pixels[i], lab)
                val l = lab[0]
                val c = hypot(lab[1], lab[2])
                val h = Ok.hue(lab[1], lab[2])
                val top = i / img.width < img.height * 0.65f
                light[i] = l
                colour += c / n
                if (l < 0.34f && c < 0.06f && i / img.width < img.height * 0.4f) black += 1 / (0.4f * n)
                if (c > 0.05f && h in 25f..100f && l > 0.6f && top) gold += 1 / n
                if (c > 0.05f && h in 35f..88f) orange += 1 / n
                if (c > 0.09f && h in 25f..90f && l > 0.55f && top) glowing += 1 / n
                if (l > 0.80f && c < 0.03f) white += 1 / n
                val y = i / img.width
                if (y < img.height / 3) upper += 3 * l / n else if (y >= img.height * 2 / 3) lower += 3 * l / n
                if (y > img.height * 0.45f && c > 0.035f && h in 185f..270f && l > 0.3f) blueLow += 1 / n
                if (c > 0.035f && h in 215f..285f && l > 0.35f && top) sky += 1 / n
                if (c > 0.04f && h in 100f..160f) plants += 1 / n
                if (c in 0.03f..0.13f && h in 35f..75f && l in 0.45f..0.9f && !top) skin += 1 / n
            }
            light.sort()
            val mid = light[light.size / 2]
            val spread = light[(light.size * 0.95f).toInt()] - light[(light.size * 0.05f).toInt()]
            val flat = ((0.62f - spread) / 0.35f).coerceIn(0f, 1f) // trübes, kontrastarmes Licht
            val dull = ((0.055f - colour) / 0.04f).coerceIn(0f, 1f)
            val snow = white > 0.33f && colour < 0.045f && plants < 0.06f
            val mood = when {
                // Glühender Himmel über dunklem Land
                glowing > 0.05f && black < 0.12f && sky > 0.02f && upper - lower > 0.14f && orange < 0.5f -> Mood.GOLDEN
                // Schwarzer Himmel: Dann ist das warme Licht eine Laterne und kein Sonnenuntergang
                mid < 0.33f && gold < 0.12f || black > 0.32f && sky < 0.05f -> Mood.NIGHT
                // Warmes Licht zählt nur als Abendsonne, wenn es von oben kommt; sonst ist es Holz, Laub oder eine Lampe
                gold > 0.10f && upper - lower > 0.14f && sky + plants + gold > 0.18f && orange < 0.55f -> Mood.GOLDEN
                blueLow > 0.20f && sky > 0.05f -> Mood.WATER
                sky > 0.14f -> Mood.SKY
                snow -> Mood.SNOW
                plants > 0.30f -> Mood.GREEN
                orange > 0.40f -> Mood.INDOOR
                flat > 0.45f || dull > 0.4f && flat > 0.15f -> Mood.GREY
                skin > 0.25f -> Mood.PEOPLE
                else -> Mood.CITY
            }
            return Traits(mood, flat, dull, snow, orange, plants, mid)
        }

        /**
         * Stellt den Auto-Look passend zum Foto zusammen. Warm wird es nur, wo das Licht wirklich warm war:
         * Abendsonne bleibt golden, blauer Himmel klar, Schnee und Nebel kühl, Essen und Räume bekommen echtes Weiß.
         * [mood]: was die KI im Foto erkannt hat; ohne sie wird nur aus den Farben geraten.
         *
         * Abgestimmt auf 975 fertige Fotografen-Fotos: Die sind dunkler, kontrastreicher und weniger bunt als ein aufgehelltes
         * Handyfoto, mit warmen Lichtern. Also Schatten nur wenig aufhellen, siehe README, „Vorbilder“.
         */
        fun autoGrade(img: RgbImage, mood: Mood? = null): Grade {
            val t = traits(img)
            val flat = t.flat
            val dull = t.dull
            // Was schon im Schatten liegt, soll nicht noch dunkler werden
            val dim = ((0.52f - t.light) / 0.17f).coerceIn(0f, 1f)
            val base = Grade(
                exposure = -0.03f + 0.04f * dim, contrast = 0.34f + 0.16f * flat - 0.06f * dim, shadows = 0.28f + 0.24f * dim, highlights = 0.60f,
                clarity = 0.38f + 0.15f * flat, saturation = 1.04f, vibrance = 0.24f + 0.20f * dull, lightTint = Tint(62f, 0.022f), vignette = 0.20f, glow = 0.08f, neutral = 0.35f,
            )
            val grade = when (mood ?: t.mood) {
                // Nacht: Lampen bernsteinfarben, Schatten tiefblau
                Mood.NIGHT -> base.copy(
                    shadows = 0.42f, contrast = 0.38f, warmth = -0.004f, shadowTint = Tint(258f, 0.044f), lightTint = Tint(62f, 0.040f), glow = 0.35f, neutral = 0.45f,
                    // Gelbes Laternenlicht wird ruhiger, violettes Bildrauschen verschwindet
                    hues = listOf(HueShift(98f, 34f, -14f, 0.72f), HueShift(305f, 28f, -20f, 0.45f)),
                )
                // Sonnenauf- und -untergang: glühend warmer Himmel, Schatten violett
                Mood.GOLDEN -> base.copy(
                    warmth = 0.012f, saturation = 1.12f, shadowTint = Tint(285f, 0.028f), lightTint = Tint(56f, 0.038f), glow = 0.30f, neutral = 0f,
                    // Gelbes Licht wird golden statt grünlich, Wiesen bleiben grün
                    hues = listOf(HueShift(98f, 20f, -20f, 1.10f), HueShift(138f, 24f, -3f, 0.95f)),
                )
                // Blauer Himmel: klar und tief, Wolken bleiben weiß, Grün bleibt grün
                Mood.SKY -> base.copy(
                    saturation = 1.06f, shadowTint = Tint(245f, 0.012f), lightTint = Tint(62f, 0.014f), neutral = 0f, vignette = 0.14f,
                    // Tiefes Handy-Blau kippt sonst ins Violette
                    hues = listOf(HueShift(250f, 40f, 0f, 1.10f, -0.05f), HueShift(285f, 24f, -16f, 0.95f), HueShift(125f, 32f, 6f, 0.95f)),
                )
                // Meer und See: Türkis
                Mood.WATER -> base.copy(
                    exposure = 0f, shadowTint = Tint(205f, 0.022f), lightTint = Tint(62f, 0.014f), neutral = 0.1f, vignette = 0.10f, glow = 0.12f,
                    hues = listOf(HueShift(245f, 45f, -10f, 1.06f)),
                )
                // Viel Grün: sattes, frisches Grün statt Gelbstich
                Mood.GREEN -> base.copy(
                    warmth = -0.002f, shadowTint = Tint(180f, 0.018f), lightTint = Tint(80f, 0.022f), neutral = 0.2f,
                    hues = listOf(HueShift(116f, 32f, 7f, 1.0f, -0.02f)),
                )
                // Herbst: Laub glüht, der Rest bleibt kühl
                Mood.AUTUMN -> base.copy(
                    warmth = -0.002f, shadowTint = Tint(235f, 0.026f), lightTint = Tint(70f, 0.030f), neutral = 0.2f,
                    hues = listOf(HueShift(80f, 32f, -16f, 1.20f), HueShift(130f, 28f, 0f, 0.72f, -0.02f)),
                )
                // Schnee: helles Weiß mit kühlen Schatten
                Mood.SNOW -> base.copy(
                    exposure = 0.03f, warmth = -0.008f, shadowTint = Tint(248f, 0.034f), lightTint = Tint(62f, 0.010f), neutral = 0.5f, vignette = 0.08f, glow = 0.15f,
                )
                // Trüber Tag: Stimmung statt falscher Sonne
                Mood.GREY -> base.copy(
                    exposure = -0.05f, warmth = -0.008f, saturation = 0.88f, vibrance = 0.15f, shadowTint = Tint(225f, 0.034f), lightTint = Tint(62f, 0.030f), neutral = 0.3f, vignette = 0.28f,
                    hues = listOf(HueShift(130f, 36f, 6f, 0.70f, -0.02f), HueShift(50f, 26f, 0f, 1.20f)),
                )
                // Menschen: sanft, natürliche Haut
                Mood.PEOPLE -> base.copy(
                    exposure = -0.01f, contrast = 0.26f, shadows = 0.36f, clarity = 0.20f, warmth = 0.002f, vibrance = 0.18f, shadowTint = Tint(230f, 0.015f), lightTint = Tint(60f, 0.020f), glow = 0.18f, neutral = 0.5f,
                )
                // Drinnen: Lampenlicht herausrechnen, Weiß wird weiß, Holz bleibt warm
                Mood.INDOOR -> base.copy(
                    exposure = 0.02f, contrast = 0.30f + 0.10f * flat, clarity = 0.30f, shadows = 0.42f, neutral = 0.70f, vibrance = 0.20f, shadowTint = Tint(240f, 0.013f), lightTint = Tint(62f, 0.014f),
                )
                // Essen: weiße Teller, frisches Grün, satte Rottöne
                Mood.FOOD -> base.copy(
                    exposure = 0.04f, shadows = 0.36f, clarity = 0.42f, neutral = 0.75f, warmth = 0.003f, lightTint = Tint(62f, 0.008f), vignette = 0.16f,
                    hues = listOf(HueShift(45f, 28f, 0f, 1.12f), HueShift(125f, 30f, 6f, 1.05f)),
                )
                // Blüten leuchten, das Drumherum tritt zurück
                Mood.FLOWER -> base.copy(
                    exposure = 0.03f, contrast = 0.28f, neutral = 0.4f, glow = 0.25f, vignette = 0.16f, shadowTint = Tint(200f, 0.017f), lightTint = Tint(62f, 0.014f),
                    hues = listOf(HueShift(128f, 34f, 10f, 0.70f), HueShift(350f, 45f, 0f, 1.12f)),
                )
                // Stadt: klar mit kühlen Schatten
                Mood.CITY -> base.copy(
                    warmth = -0.003f, shadowTint = Tint(235f, 0.030f), lightTint = Tint(65f, 0.032f), neutral = 0.45f, vignette = 0.24f,
                    hues = listOf(HueShift(130f, 35f, 4f, 0.82f)),
                )
            }
            // Mitteldunkle Fotos hebt jede Stimmung etwas an, sonst bleiben sie düster
            return grade.copy(exposure = grade.exposure + 0.05f * ((0.58f - t.light) / 0.08f).coerceIn(0f, 1f))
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

/** Nur Tonwerte ausgleichen, Farben lassen: Ausgangspunkt für [Palette]. */
private val PLAIN = Grade(shadows = 0.35f, highlights = 0.4f, clarity = 0.15f)

/**
 * Leeres Schwarz im Foto: dunkel und ohne jede Zeichnung, wie der Himmel hinter einem Feuerwerk. [share]: wie viel davon da ist, 0 bis 1,
 * [level]: so hell sind seine hellsten Stellen. Eine dunkle Straße ist nicht leer, dort lohnt sich das Aufhellen.
 */
internal class Empty(val share: Float, val level: Float)

internal fun void(small: RgbImage): Empty {
    val w = small.width
    val h = small.height
    if (w < 8 || h < 8) return Empty(0f, 0f)
    val v = FloatArray(w * h) { i -> small.pixels[i].let { (0.30f * (it shr 16 and 255) + 0.59f * (it shr 8 and 255) + 0.11f * (it and 255)) / 255f } }
    val empty = mutableListOf<Float>()
    var all = 0
    for (y in 2 until h - 2 step 2) for (x in 2 until w - 2 step 2) {
        all++
        if (v[y * w + x] > 0.20f) continue
        var low = 1f
        var high = 0f
        for (dy in -2..2 step 2) for (dx in -2..2 step 2) v[(y + dy) * w + x + dx].let { low = min(low, it); high = max(high, it) }
        if (high - low < 0.025f) empty += v[y * w + x]
    }
    if (empty.isEmpty()) return Empty(0f, 0f)
    empty.sort()
    return Empty(((empty.size / all.toFloat() - 0.25f) / 0.30f).coerceIn(0f, 1f), empty[empty.size * 9 / 10])
}

/** Weniger Blau in den Schatten, siehe [void]. */
private fun Grade.calm(empty: Empty?) = if (empty == null || empty.share <= 0f) this else copy(shadowTint = shadowTint.copy(strength = shadowTint.strength * (1 - 0.6f * empty.share)))

/**
 * Wendet einen Look auf ein Foto an. [small] ist eine kleine Fassung (etwa 256 px) des ganzen Fotos,
 * daraus entstehen die örtlichen Anpassungen; [apply] kann dann zeilenweise und parallel laufen.
 * [palette]: Farben eines anderen Fotos übernehmen, statt den Look zu benutzen. [mood]: siehe [Look.autoGrade].
 * [face]: siehe [FaceLight]. [side]: lange Seite, die das Foto in dieser Auflösung ohne Zuschnitt hätte. Danach richtet sich das Korn, damit es gespeichert so grob ist wie gezeigt.
 */
class Developer(look: Look?, small: RgbImage, private val width: Int, private val height: Int, palette: Palette? = null, mood: Mood? = null, private val side: Int = max(width, height), private val face: FaceLight? = null) {
    private val empty = if (look == Look.AUTO && palette == null) void(small) else null
    private val grade = if (palette != null || look == null) PLAIN else if (look == Look.AUTO) Look.autoGrade(small, mood).calm(empty) else look.grade
    private val sw = small.width
    private val sh = small.height
    private val map = LightMap(small)
    private val slope = map.slope
    private val offset = map.offset
    private val shine = map.shine
    private val gamma: Float
    private val castA: Float
    private val castB: Float
    private val cube: Cube
    private val raise: Float

    init {
        // Zu dunkle oder zu helle Fotos halb in Richtung Mitte holen
        val sorted = map.light.sortedArray()
        val mid = sorted[sorted.size / 2].coerceIn(0.03f, 0.97f)
        gamma = (1f + 0.45f * (ln(0.44f) / ln(mid) - 1f)).coerceIn(0.72f, 1.18f)
        // Welche Farbe hat das Licht? Helle, blasse Flächen verraten es, denn die sind meist weiß oder grau
        var wa = 0f
        var wb = 0f
        var sum = 1e-3f
        val lab = FloatArray(3)
        for (p in small.pixels) {
            Ok.fromRgb(p, lab)
            val c = hypot(lab[1], lab[2])
            if (lab[0] !in 0.40f..0.97f || c > 0.12f) continue
            val w = lab[0] * lab[0] * exp(-(c / 0.055f).pow(2))
            wa += lab[1] * w
            wb += lab[2] * w
            sum += w
        }
        // Gibt es kaum solche Flächen, lieber nichts behaupten
        val sure = min(1f, sum / (0.08f * small.pixels.size))
        castA = (wa / sum * sure).coerceIn(-0.03f, 0.03f)
        castB = (wb / sum * sure).coerceIn(-0.03f, 0.06f)
        cube = if (palette == null) Cube { lab -> grade?.let { colour(it, lab) } } else {
            // Erst die Tonwerte ausgleichen, dann von dort aus umfärben
            val even = Developer(null, small, sw, sh)
            val px = small.pixels.copyOf().also { even.apply(it, 0) }
            val to = Recolour(Palette.measure(RgbImage(sw, sh, px)), palette)
            Cube { lab -> recolour(to, lab) }
        }
        raise = if (face == null || grade == null) 0f else raiseFor(face, face.goal(look == Look.AUTO && palette == null), if (palette == null) MOST_RAISE else PALETTE_RAISE)
    }

    /** Wie weit die Töne um das Gesicht herum hochmüssen, damit es am Ende so hell ist wie [goal]. */
    private fun raiseFor(f: FaceLight, goal: Float, most: Float): Float {
        val c = FloatArray(3)
        fun after(up: Float): Float {
            val from = f.from.coerceIn(0.02f, 0.98f)
            val gain = tone(from, up) / from
            roll(from * gain, from * gain, from * gain, c)
            cube.at(c[0], c[1], c[2], c)
            return 0.30f * c[0] + 0.59f * c[1] + 0.11f * c[2]
        }
        if (after(0f) >= goal) return 0f
        var low = 0f
        var high = most
        repeat(8) { ((low + high) / 2).let { if (after(it) < goal) low = it else high = it } }
        return high
    }

    /** Die Tonwerte im Großen. [up]: siehe [raiseFor]; ganz Schwarz und ganz Weiß bleiben, wo sie sind. */
    private fun tone(base: Float, up: Float): Float {
        val g = grade!!
        var t = base.pow(gamma)
        val inv = 1 - t
        t += g.shadows * 1.7f * t * inv * inv * inv - g.highlights * 1.0f * t * t * t * inv
        // Leerer Nachthimmel bleibt schwarz: Aufgehellt zeigt er nichts, er wird nur grau. Was heller ist als er, wird wie sonst heller
        if (empty != null && empty.share > 0f) t += min(0f, base - t) * empty.share * (1 - ((base - empty.level) / 0.12f).coerceIn(0f, 1f))
        if (up <= 0f || face == null) return t
        val from = face.from.coerceIn(0.1f, 0.6f)
        return t + up * (if (base < from) base / from else ((1 - base) / (1 - from)).pow(1.4f))
    }

    private fun recolour(to: Recolour, lab: FloatArray) {
        val a = lab[1]
        val b = lab[2]
        to.colour(lab)
        // Hauttöne nur halb umfärben, ganz Schwarz und ganz Weiß neutral lassen
        val c = hypot(a, b)
        val skin = exp(-((Ok.hue(a, b) - 58f) / 18f).pow(2)) * (if (c in 0.03f..0.14f) 1f else 0f)
        val body = min(1f, min(lab[0], 1.02f - lab[0]) / 0.12f).coerceIn(0f, 1f)
        val keep = if (to.gray) 0f else 0.5f * skin
        lab[1] = (lab[1] + (a - lab[1]) * keep) * body
        lab[2] = (lab[2] + (b - lab[2]) * keep) * body
        // Leuchtende Farben etwas dunkler und blasser, bevor ein Kanal voll ist und die Zeichnung verschwindet
        val rgb = FloatArray(3)
        var tries = 0
        while (tries++ < 14 && (!Ok.toSrgb(lab[0], lab[1], lab[2], rgb) || max(rgb[0], max(rgb[1], rgb[2])) > 0.98f)) {
            lab[0] -= 0.008f
            lab[1] *= 0.96f
            lab[2] *= 0.96f
        }
    }

    private fun colour(g: Grade, lab: FloatArray) {
        var l = lab[0]
        val whole = min(1f, l / 0.4f) * g.neutral
        lab[1] -= castA * whole
        lab[2] -= castB * whole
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

    /**
     * Dieselbe Bearbeitung als Farbtabelle mit [n] Stufen je Farbe (Rot außen, Blau innen), für Videos: ohne alles, was vom Ort im Bild abhängt,
     * also ohne Klarheit, dunkle Ecken, Schein und Korn.
     */
    internal fun table(n: Int, amount: Float): FloatArray {
        val out = FloatArray(n * n * n * 3)
        val c = FloatArray(3)
        for (i in 0 until n * n * n) {
            val r0 = i / (n * n) / (n - 1f)
            val g0 = i / n % n / (n - 1f)
            val b0 = i % n / (n - 1f)
            c[0] = r0
            c[1] = g0
            c[2] = b0
            grade?.let { g ->
                val lum = (0.30f * r0 + 0.59f * g0 + 0.11f * b0).coerceIn(0.004f, 1f)
                val t = tone(lum, raise)
                val gain = (t / lum).coerceIn(0.35f, 3.2f)
                roll(r0 * gain, g0 * gain, b0 * gain, c)
                cube.at(c[0], c[1], c[2], c)
            }
            out[3 * i] = r0 + (c[0] - r0) * amount
            out[3 * i + 1] = g0 + (c[1] - g0) * amount
            out[3 * i + 2] = b0 + (c[2] - b0) * amount
        }
        return out
    }

    /** Überlauf weich in Richtung Weiß führen. */
    private fun roll(r: Float, g: Float, b: Float, out: FloatArray) {
        val hi = max(r, max(g, b))
        val y = min(1f, 0.30f * r + 0.59f * g + 0.11f * b)
        val q = if (hi > 1f) (1 - y) / max(hi - y, 1e-4f) else 1f
        out[0] = y + (r - y) * q
        out[1] = y + (g - y) * q
        out[2] = y + (b - y) * q
    }

    /** Bearbeitet die Zeilen ab [firstRow] direkt im Feld (0xAARRGGBB). [amount]: Stärke 0..1. */
    fun apply(px: IntArray, firstRow: Int, amount: Float = 1f) {
        val g = grade ?: return
        val rows = px.size / width
        val grainSize = grainSize(side)
        val half = hypot(width / 2f, height / 2f)
        val out = FloatArray(3)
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
                val t = tone(base, raise)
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

                cube.at(r, gg, b, out)
                var nr = out[0]
                var ng = out[1]
                var nb = out[2]
                if (g.grain > 0) {
                    val noise = grain(x, y, grainSize) * g.grain * 0.16f * (0.35f + 2.6f * lum * (1 - lum))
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

    private companion object {
        const val MOST_RAISE = 0.3f
        /** Die Farben eines dunklen Vorbilds sollen dunkel bleiben. */
        const val PALETTE_RAISE = 0.12f
    }
}
