package app.blickwinkel

import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Tune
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
) {
    /** Übernimmt eine fertige Version; Drehung, Rahmen und eigene Regler bleiben. */
    fun with(p: Proposal) = copy(look = p.look, amount = p.amount, format = p.format, cropX = p.cropX, cropY = p.cropY, cropZoom = p.cropZoom)

    /** Nur der Filter, der Ausschnitt bleibt: Den hat man beim Fotografieren ja selbst gewählt. */
    fun lookOf(p: Proposal) = copy(look = p.look, amount = p.amount)

    fun matches(p: Proposal) = with(p) == this

    fun encode(): String = JSONObject()
        .put("look", look.name).put("amount", amount.toDouble()).put("tune", tune.encode()).put("straight", straight)
        .put("format", format?.name ?: "").put("cropX", cropX.toDouble()).put("cropY", cropY.toDouble()).put("cropZoom", cropZoom.toDouble())
        .put("turns", turns).put("flip", flip).put("border", border.name).put("stamp", stamp).toString()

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
            )
        }

        const val MAX_CROP_ZOOM = 4f
    }
}
