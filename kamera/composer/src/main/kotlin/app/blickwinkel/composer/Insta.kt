package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min

/** Eine fertige Version zum Antippen. Lage und Zoom des Ausschnitts wie bei [Format.cut]. [mood]: wofür der Filter gewählt wurde. */
data class Proposal(
    val look: Look, val amount: Float, val format: Format, val cropX: Float, val cropY: Float, val cropZoom: Float, val mood: Mood? = null,
    /** Unschärfe um das Motiv herum, 0 = keine. */
    val blur: Float = 0f,
    /** Zuschnitt und Farben nach einem Vorbild. */
    val model: Boolean = false,
    /** Farben eines anderen Fotos statt [look]. */
    val palette: Palette? = null,
    /** Was die Suche in diesem Foto entdeckt hat; null = normaler Vorschlag. */
    val find: Suggestion? = null,
)

/** Vorschlag zum Auffrischen eines alten Fotos: vier Filter und vielleicht ein vorsichtiger Zuschnitt. */
data class Fresh(val looks: List<Pair<Look, Float>>, val crop: Crop?, val mood: Mood? = null) {
    /** Lage und Zoom wie bei [Format.cut], aber im Seitenverhältnis des Fotos. */
    data class Crop(val x: Float, val y: Float, val zoom: Float, val frame: Frame)
}

/**
 * Vier Filter, die zu dieser Art Foto passen und sich klar unterscheiden, der passendste zuerst.
 * Überall sind kühle oder neutrale und warme dabei; warm steht nur vorne, wo das Licht warm ist.
 */
fun looksFor(mood: Mood): List<Pair<Look, Float>> = when (mood) {
    Mood.NIGHT -> listOf(Look.AUTO to 0.9f, Look.NACHT to 0.7f, Look.NACHTFILM to 0.8f, Look.NOIR to 0.85f)
    Mood.GOLDEN -> listOf(Look.AUTO to 0.9f, Look.KLAR to 0.85f, Look.ABENDROT to 0.7f, Look.FILM to 0.85f)
    Mood.SKY -> listOf(Look.LEUCHTEND to 0.75f, Look.KINO to 0.9f, Look.PASTELL to 0.8f, Look.DIA to 0.7f)
    Mood.WATER -> listOf(Look.TROPEN to 0.6f, Look.KLAR to 0.9f, Look.KINO to 0.85f, Look.NORDISCH to 0.85f)
    Mood.GREEN -> listOf(Look.WALD to 0.8f, Look.FRISCH to 0.85f, Look.GOLD to 0.75f, Look.MOODY to 0.8f)
    Mood.AUTUMN -> listOf(Look.AUTO to 0.9f, Look.HERBST to 0.7f, Look.MOODY to 0.8f, Look.FILM to 0.85f)
    Mood.SNOW -> listOf(Look.EIS to 0.55f, Look.KLAR to 0.9f, Look.PASTELL to 0.75f, Look.SW to 0.9f)
    Mood.GREY -> listOf(Look.MOODY to 0.8f, Look.KLAR to 0.9f, Look.NORDISCH to 0.85f, Look.NOIR to 0.85f)
    Mood.PEOPLE -> listOf(Look.PORTRAET to 0.9f, Look.KLAR to 0.8f, Look.FILM to 0.8f, Look.SW to 0.95f)
    Mood.INDOOR -> listOf(Look.KLAR to 0.9f, Look.FILM to 0.85f, Look.MOODY to 0.75f, Look.PASTELL to 0.7f)
    Mood.FOOD -> listOf(Look.LECKER to 0.9f, Look.KLAR to 0.85f, Look.MOODY to 0.75f, Look.RETRO to 0.7f)
    Mood.FLOWER -> listOf(Look.FRISCH to 0.85f, Look.KLAR to 0.9f, Look.PASTELL to 0.8f, Look.WALD to 0.8f)
    Mood.CITY -> listOf(Look.AUTO to 0.9f, Look.KINO to 0.85f, Look.NORDISCH to 0.8f, Look.NOIR to 0.85f)
}

/**
 * Dieselben vier, aber auch nach dem Licht sortiert: Zehn Himmelfotos sollen nicht zehnmal gleich aussehen.
 * Das passendste steht vorne, der Rest bleibt in seiner Reihenfolge.
 */
fun looksFor(mood: Mood, t: Traits): List<Pair<Look, Float>> {
    val first = when (mood) {
        // Wolken werden Kino, klare Tage kräftig. Dunkle Fotos brauchen einen Filter, der aufhellt
        Mood.SKY -> if (t.light < 0.42f) Look.LEUCHTEND else if (t.dull > 0.5f) Look.KINO else if (t.light > 0.55f && t.plants < 0.3f) Look.DIA else Look.LEUCHTEND
        // Dunkles Grün wird Wald, helles wird frisch
        Mood.GREEN -> if (t.light > 0.56f) Look.FRISCH else Look.WALD
        // Viel Holz und Lampenlicht darf gemütlich bleiben
        Mood.INDOOR -> if (t.orange > 0.45f) Look.FILM else Look.KLAR
        // Kräftige Farben ringsum: klar, sonst sanft
        Mood.PEOPLE -> if (t.dull < 0.3f && t.light > 0.45f) Look.KLAR else Look.PORTRAET
        Mood.CITY -> if (t.dull > 0.6f) Look.KINO else Look.AUTO
        // Dunkel und trüb erst einmal aufklaren, sonst wird es nur noch trüber
        Mood.GREY -> if (t.light > 0.6f) Look.NORDISCH else Look.KLAR
        Mood.SNOW -> if (t.dull < 0.7f) Look.KLAR else Look.EIS
        else -> null
    }
    return looksFor(mood).sortedByDescending { it.first == first }
}

/** Dieselben Filter, aber Auto ist immer dabei; fehlt er, kommt er ans Ende. Die Empfehlung bleibt der erste. */
fun withAuto(looks: List<Pair<Look, Float>>) = if (looks.any { it.first == Look.AUTO }) looks else looks + (Look.AUTO to 0.9f)

/** Kleine Regieanweisung vor dem Foto. */
enum class Tip(val text: String) {
    HIDDEN("Da versteckt sich noch was. Ein Stück näher ran"),
    TURN_TO_LIGHT("Gegenlicht: Gesicht zum Licht drehen"),
    GO_LOW("Geh tiefer, auf Augenhöhe"),
    FRAMED("Lass das Nahe am Rand drin, es rahmt dein Motiv ein"),
    CLOSER("Geh ein paar Schritte näher ran"),
    STEP_BACK("Geh etwas zurück, dann kippt es nicht"),
    HOLD("Wenig Licht: ganz ruhig halten"),
}

/**
 * Der wichtigste Tipp für diesen Vorschlag, oder null.
 * [zoom]: nötiger Zoom, [pitch]: Blick nach oben (+) oder unten (-) in Grad, [seconds]: Belichtungszeit.
 */
fun tipFor(s: Suggestion, zoom: Float, pitch: Float, seconds: Float): Tip? = when {
    s.backlit -> Tip.TURN_TO_LIGHT
    pitch < -15f && s.motif in setOf(Motif.PERSON, Motif.ANIMAL, Motif.FLOWER) -> Tip.GO_LOW
    // Näher ran hieße, den Rahmen zu verlieren
    s.framed -> Tip.FRAMED
    zoom > 5f -> Tip.CLOSER
    pitch > 22f && s.motif in setOf(Motif.BUILDING, Motif.TOWER) -> Tip.STEP_BACK
    seconds > 1 / 18f -> Tip.HOLD
    else -> null
}

/** Winkel in Grad zwischen zwei Lagen (3x3, zeilenweise). */
fun turnBetween(a: FloatArray, b: FloatArray): Float {
    var trace = 0f
    for (i in 0..8) trace += a[i] * b[i]
    return Math.toDegrees(acos(((trace - 1) / 2).coerceIn(-1f, 1f)).toDouble()).toFloat()
}

/**
 * Sucht aus einer kurzen Serie das beste Bild: das schärfste, aber nur wenn der Ausschnitt noch stimmt
 * und es deutlich besser ist als das erste. [turns]: Drehung gegenüber dem ersten Bild in Grad. [closed]: siehe [blinks].
 */
fun bestShot(sharpness: List<Float>, turns: List<Float>, zoom: Float, closed: List<Float> = sharpness.map { 0f }): Int {
    val worth = sharpness.indices.map { sharpness[it] * (1 - 0.6f * closed[it]) }
    val best = worth.indices.filter { turns[it] < 2f / max(zoom, 1f) }.maxByOrNull { worth[it] } ?: return 0
    return if (worth[best] > worth[0] * 1.08f) best else 0
}

/** Wie scharf ist das Bild? Es zählen die schärfsten Stellen, denn der Hintergrund darf unscharf sein. */
fun sharpness(img: RgbImage): Float {
    val w = img.width
    val h = img.height
    val tiles = 12
    val sum = FloatArray(tiles * tiles)
    val n = IntArray(tiles * tiles)
    fun luma(i: Int) = img.pixels[i].let { 3 * (it shr 16 and 255) + 6 * (it shr 8 and 255) + (it and 255) } / 10f
    for (y in 1 until h - 1) for (x in 1 until w - 1) {
        val i = y * w + x
        val d = 4 * luma(i) - luma(i - 1) - luma(i + 1) - luma(i - w) - luma(i + w)
        val t = y * tiles / h * tiles + x * tiles / w
        sum[t] += d * d
        n[t]++
    }
    val each = FloatArray(sum.size) { sum[it] / max(1, n[it]) }.apply { sort() }
    return each.takeLast(tiles * tiles / 5).average().toFloat()
}

/** Schärft nach dem Verkleinern nach, wie es Instagram nicht tut. Begrenzt, damit keine weißen Säume entstehen. */
fun sharpen(img: RgbImage, amount: Float): RgbImage {
    val w = img.width
    val h = img.height
    val src = img.pixels
    val l = IntArray(src.size) { src[it].let { p -> (77 * (p shr 16 and 255) + 150 * (p shr 8 and 255) + 29 * (p and 255)) shr 8 } }
    val out = IntArray(src.size)
    for (y in 0 until h) for (x in 0 until w) {
        val i = y * w + x
        val u = if (y > 0) i - w else i
        val d = if (y < h - 1) i + w else i
        val a = if (x > 0) 1 else 0
        val b = if (x < w - 1) 1 else 0
        val blur = (l[u - a] + 2 * l[u] + l[u + b] + 2 * l[i - a] + 4 * l[i] + 2 * l[i + b] + l[d - a] + 2 * l[d] + l[d + b]) / 16f
        val diff = l[i] - blur
        // Feines Rauschen in glatten Flächen nicht mitschärfen
        val add = if (abs(diff) < 1.5f) 0f else min(18f, max(-22f, diff * amount))
        val p = src[i]
        fun c(shift: Int) = ((p shr shift and 255) + add).toInt().coerceIn(0, 255) shl shift
        out[i] = (p and 0xFF000000.toInt()) or c(16) or c(8) or c(0)
    }
    return RgbImage(w, h, out)
}
