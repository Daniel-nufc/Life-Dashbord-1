package app.blickwinkel

import app.blickwinkel.composer.Air
import app.blickwinkel.composer.FaceLight
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Leveling
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Mood
import app.blickwinkel.composer.Palette
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Tilt
import app.blickwinkel.composer.Tune
import app.blickwinkel.composer.Zone
import org.json.JSONObject

/** Alles, was man am fertigen Foto einstellen kann. Das Original wird nie verändert, nur diese Liste gespeichert. */
data class Edit(
    val look: Look = Look.AUTO,
    val amount: Float = 1f,
    val tune: Tune = Tune(),
    val straight: Boolean = true,
    /** null = ganzes Foto. */
    val format: Format? = null,
    /** Lage des Ausschnitts, -1..1 von links nach rechts bzw. oben nach unten. */
    val cropX: Float = 0f,
    val cropY: Float = 0f,
    val cropZoom: Float = 1f,
    /** Vierteldrehungen im Uhrzeigersinn. */
    val turns: Int = 0,
    val flip: Boolean = false,
    val border: Border = Border.NONE,
    val stamp: Boolean = false,
    /** Unschärfe wie von einer großen Linse, 0 = keine. */
    val blur: Float = 0f,
    /** Was scharf sein soll, als Stelle im unbearbeiteten Foto (0..1); null = das Motiv, das ins Auge fällt. */
    val focusX: Float? = null,
    val focusY: Float? = null,
    /** Eigener Filter aus den Farben eines anderen Fotos; geht vor [look]. */
    val palette: Palette? = null,
    /** Weggeputzte Stellen, die älteste zuerst. */
    val spots: List<Spot> = emptyList(),
    /** Nebel, Schnee oder Sonnenstrahlen; null = nichts. */
    val air: Air? = null,
    val airAmount: Float = 0f,
    /** Nur das Motiv bleibt farbig, 0 = aus. */
    val splash: Float = 0f,
    /** Was die KI im Foto erkannt hat, danach richtet sich „Auto“. null = nur aus den Farben raten, wie vor 2.4. */
    val mood: Mood? = null,
    /** Stürzende Linien aufrichten, in Grad (+ = nach oben fotografiert). null = automatisch, so sind Bearbeitungen von vor 3.6 gespeichert. */
    val upright: Float? = 0f,
    /** Von Hand gedreht, in Grad im Uhrzeigersinn; kommt zum automatischen Geraderücken dazu. */
    val tilt: Float = 0f,
    /** Eigene Regler nur für Motiv, Hintergrund oder Himmel. */
    val zones: Map<Zone, Tune> = emptyMap(),
    /** Hochkant aus einem Querfoto geschnitten. Bei Hochkant-Fotos ohne Wirkung. */
    val tall: Boolean = false,
    /** Licht aufs Gesicht. null = niemand da, oder die Bearbeitung ist von vor 5.7 und bleibt, wie sie war. */
    val face: FaceLight? = null,
) {
    /** Nur die Lage des ganzen Fotos, noch ohne Zuschnitt und Farben. */
    val placed get() = Edit(straight = straight, upright = upright, tilt = tilt, turns = turns, flip = flip)

    fun with(z: Zone, t: Tune) = copy(zones = if (t.neutral) zones - z else zones + (z to t))

    /** Regler für das ganze Foto (null) oder einen Bereich. */
    fun tuneOf(z: Zone?): Tune = if (z == null) tune else zones[z] ?: Tune()
    fun withTune(z: Zone?, t: Tune) = if (z == null) copy(tune = t) else with(z, t)

    /** Eine Vierteldrehung nach rechts, so wie man das Bild sieht: Nach dem Spiegeln zählt sie andersherum. Der Ausschnitt dreht sich mit. */
    fun turned() = copy(turns = Math.floorMod(turns + (if (flip) -1 else 1), 4), cropX = -cropY, cropY = cropX)

    /** Spiegeln, mit demselben Ausschnitt. */
    fun mirrored() = copy(flip = !flip, tilt = -tilt, cropX = -cropX)

    /** Liegt das Foto quer, so wie es gerade gedreht ist? [width] × [height]: das unbearbeitete, auch bei den nächsten. */
    fun wide(width: Int, height: Int) = if (turns % 2 == 1) height > width else width > height

    /** Welcher Teil des gedrehten Fotos zu sehen ist. */
    fun window(width: Int, height: Int): Frame = (turns % 2 == 1).let { side -> PhotoStore.frameOf(if (side) height else width, if (side) width else height, this) } ?: Frame.FULL

    /** Format wählen, null = ganzes Foto. Ein Querfoto ([wide]) wird für 9:16 gleich hochkant geschnitten, denn Storys und Reels gibt es nur so. */
    fun shaped(f: Format?, wide: Boolean) = when (f) {
        null -> copy(format = null, cropX = 0f, cropY = 0f, cropZoom = 1f, tall = false)
        format -> this
        else -> copy(format = f, tall = wide && (tall || f == Format.STORY))
    }

    /**
     * Den Ausschnitt mit den Fingern verschieben und zoomen: Was unter ihnen liegt, bleibt unter ihnen. [x], [y]: wo sie auf dem gezeigten Foto
     * waren, [byX], [byY]: wie weit sie gewandert sind, alles in Anteilen davon.
     * Wo kein Platz zum Verschieben ist, bleibt auch die Lage stehen: Sonst gäbe es Schritte und neue Fassungen, die man nicht sieht.
     */
    fun dragged(x: Float, y: Float, byX: Float, byY: Float, zoom: Float, width: Int, height: Int): Edit {
        val e = copy(cropZoom = (cropZoom * zoom).coerceIn(1f, MAX_CROP_ZOOM))
        if (format == null && e.cropZoom <= 1.001f) return if (zoom > 1f) e else copy(cropX = 0f, cropY = 0f, cropZoom = 1f)
        val old = window(width, height)
        val new = e.window(width, height)
        fun at(now: Float, start: Float, size: Float, next: Float, finger: Float, by: Float) =
            if (next > 0.999f) now else (2 * (start + finger * size - (finger + by) * next) / (1 - next) - 1).coerceIn(-1f, 1f)
        return e.copy(cropX = at(cropX, old.left, old.width, new.width, x, byX), cropY = at(cropY, old.top, old.height, new.height, y, byY))
    }

    /** Braucht diese Bearbeitung die Karte, was im Foto nah, fern, Motiv und Himmel ist? */
    val needsLayers get() = blur > 0f || air != null || splash > 0f || zones.isNotEmpty()

    /** Ein anderes Wetter löst das alte ab. */
    fun weather(a: Air, amount: Float) = if (amount <= 0f) copy(air = null, airAmount = 0f) else copy(air = a, airAmount = amount)

    /** Um wie viel Grad gerade aufgerichtet wird; [lean]: was zum Foto passen würde. */
    fun lifted(lean: Float?): Float = upright ?: if (straight) lean ?: 0f else 0f

    /** Woran sich ein Filter samt Stärke wiedererkennen lässt, siehe [chose]. */
    val filter get() = "$look $amount ${palette?.hashCode()}"

    /** Hat sich von [o] hierher jemand einen Filter ausgesucht oder ihn anders eingestellt? Kam er mit einem neuen Ausschnitt, ging es wohl um den. */
    fun picksLook(o: Edit) = (look != o.look || amount != o.amount || palette != o.palette) &&
        format == o.format && cropX == o.cropX && cropY == o.cropY && cropZoom == o.cropZoom && tall == o.tall

    /** Fertigen Filter wählen. War der alte ganz weggedreht, soll man den neuen trotzdem sehen. */
    fun use(l: Look, amount: Float = if (this.amount < 0.02f) 1f else this.amount) = copy(look = l, amount = amount, palette = null)
    fun use(p: Palette, amount: Float = OWN_AMOUNT) = copy(look = Look.AUTO, amount = amount, palette = p)
    /** Sieht das Foto genauso aus? Das Erkannte zählt nur bei „Auto“ mit. */
    fun same(o: Edit) = settled == o.settled
    /** Mit dem Hintergrund von [o], so weich oder scharf, wie er dort ist. */
    fun soft(o: Edit) = copy(blur = o.blur, focusX = o.focusX, focusY = o.focusY)
    private val settled get() = if (look == Look.AUTO && palette == null) this else copy(mood = null, face = face.takeIf { !plain })

    val plain get() = look == Look.ORIGINAL && palette == null

    /** Übernimmt eine fertige Version; Drehung, Rahmen und eigene Regler bleiben. */
    fun with(p: Proposal) = copy(look = p.look, amount = p.amount, format = p.format, cropX = p.cropX, cropY = p.cropY, cropZoom = p.cropZoom, tall = false, blur = p.blur, palette = p.palette, mood = p.mood ?: mood, face = p.face ?: face)

    /** Nur der Filter, der Ausschnitt bleibt: Den hat man beim Fotografieren ja selbst gewählt. */
    fun lookOf(p: Proposal) = copy(look = p.look, amount = p.amount, palette = p.palette, mood = p.mood ?: mood, face = p.face ?: face)

    /** Dieselben Farben, aber der engere Ausschnitt von [p]; null, wenn der gar nicht deutlich enger ist als das, was man schon hat. */
    fun nearer(p: Proposal, width: Int, height: Int): Edit? =
        copy(format = p.format, cropX = p.cropX, cropY = p.cropY, cropZoom = p.cropZoom, tall = false).takeIf { p.close && it.window(width, height).area < 0.8f * window(width, height).area }

    /** Farben wie auf einem anderen Foto: Filter und Regler, auch die für einzelne Bereiche. Zuschnitt, Lage und Geputztes bleiben. */
    fun colorsOf(o: Edit) = copy(
        look = o.look, amount = o.amount, palette = o.palette, tune = o.tune, zones = o.zones, air = o.air, airAmount = o.airAmount, splash = o.splash,
        // „Auto“ soll auch hier nach der Stimmung des ersten entwickeln, sonst sehen sie wieder verschieden aus
        mood = if (o.look == Look.AUTO && o.palette == null) o.mood else mood,
    )

    fun matches(p: Proposal) = with(p).copy(mood = mood, face = face) == this

    /** Welche Stelle im unbearbeiteten Foto ([width] × [height]) liegt an dieser Stelle des fertigen? [tilt]: wie das Handy lag. Alles 0..1. */
    fun original(x: Float, y: Float, width: Int, height: Int, tilt: Tilt? = null): Pair<Float, Float> {
        val f = window(width, height)
        var u = f.left + x * f.width
        var v = f.top + y * f.height
        if (flip) u = 1 - u
        repeat(turns) { val old = u; u = v; v = 1 - old }
        Leveling.of(PhotoStore.lying(width, height, tilt, this))?.source(u, v)?.let { (a, b) -> u = a; v = b }
        return u.coerceIn(0f, 1f) to v.coerceIn(0f, 1f)
    }

    fun encode(): String = JSONObject()
        .put("look", look.name).put("amount", amount.toDouble()).put("tune", tune.encode()).put("straight", straight)
        .put("format", format?.name ?: "").put("cropX", cropX.toDouble()).put("cropY", cropY.toDouble()).put("cropZoom", cropZoom.toDouble())
        .put("turns", turns).put("flip", flip).put("border", border.name).put("stamp", stamp)
        .put("blur", blur.toDouble()).put("focusX", focusX?.toDouble()).put("focusY", focusY?.toDouble()).put("palette", palette?.encode())
        .put("air", air?.name).put("airAmount", airAmount.toDouble()).put("splash", splash.toDouble()).put("mood", mood?.name).put("upright", upright?.toDouble())
        .put("tilt", tilt.toDouble()).put("zones", JSONObject().also { o -> zones.forEach { (z, t) -> o.put(z.name, t.encode()) } })
        .put("spots", spots.joinToString(";") { it.encode() }.ifEmpty { null })
        // Nur wenn es an ist: So bleibt alles andere Buchstabe für Buchstabe wie bisher gespeichert
        .put("tall", if (tall) true else null).put("face", face?.encode()).toString()

    companion object {
        /** Fehlende oder unbekannte Werte fallen auf den Standard zurück. */
        fun decode(s: String?): Edit? {
            val o = runCatching { JSONObject(s ?: return null) }.getOrNull() ?: return null
            val d = Edit()
            fun num(k: String, v: Float) = o.optDouble(k, v.toDouble()).toFloat()
            return Edit(
                Look.entries.find { it.name == o.optString("look") } ?: d.look, num("amount", d.amount).coerceIn(0f, 1f),
                Tune.decode(o.optString("tune")), o.optBoolean("straight", d.straight),
                Format.entries.find { it.name == o.optString("format") },
                num("cropX", 0f).coerceIn(-1f, 1f), num("cropY", 0f).coerceIn(-1f, 1f), num("cropZoom", 1f).coerceIn(1f, MAX_CROP_ZOOM),
                Math.floorMod(o.optInt("turns"), 4), o.optBoolean("flip"),
                Border.entries.find { it.name == o.optString("border") } ?: d.border, o.optBoolean("stamp"),
                num("blur", 0f).coerceIn(0f, 1f), place("focusX", o), place("focusY", o), Palette.decode(o.optString("palette")),
                o.optString("spots").split(';').mapNotNull(Spot::decode),
                Air.entries.find { it.name == o.optString("air") }, num("airAmount", 0f).coerceIn(0f, 1f), num("splash", 0f).coerceIn(0f, 1f), Mood.entries.find { it.name == o.optString("mood") },
                o.optDouble("upright").takeIf { !it.isNaN() }?.toFloat()?.coerceIn(-Leveling.MAX_PITCH, Leveling.MAX_PITCH),
                num("tilt", 0f).coerceIn(-MAX_TILT, MAX_TILT),
                o.optJSONObject("zones")?.let { m -> Zone.entries.associateWith { Tune.decode(m.optString(it.name)) }.filterValues { !it.neutral } }.orEmpty(),
                o.optBoolean("tall"), FaceLight.decode(o.optString("face")),
            )
        }

        private fun place(k: String, o: JSONObject): Float? = o.optDouble(k).takeIf { !it.isNaN() }?.toFloat()?.coerceIn(0f, 1f)

        const val MAX_CROP_ZOOM = 6f
        /** So weit lässt sich von Hand drehen, in Grad. */
        const val MAX_TILT = 15f
        /** Etwas weniger als alles, dann bleibt es ein Foto und wird keine Kopie. */
        const val OWN_AMOUNT = 0.85f
    }
}

/** Deutlich näher dran als das ganze Bild? Das muss dabeistehen, damit kein Foto unbemerkt kleiner wird. Funde und Vorbilder heißen schon anders. */
internal val Proposal.close get() = cropZoom > 1.3f && find == null && !model
