package app.blickwinkel.composer

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min

/**
 * Drehbuch für ein kurzes Video aus einem Foto: Erst sieht man das ganze Bild, der Stift zeichnet den Ausschnitt ein,
 * die Kamera fährt hinein, und zum Schluss wischt der Filter darüber.
 * [width], [height]: das ganze Foto. [crop]: der fertige Ausschnitt darin. [outW], [outH]: das Video in Bildpunkten.
 */
class Reel(private val width: Int, private val height: Int, val crop: Frame, val outW: Int, val outH: Int) {
    /** Ohne Zuschnitt gibt es nichts einzuzeichnen, nur den Filter. */
    private val cropped = crop.area < 0.94f
    private val start = if (cropped) 0.7f else 0f
    private val drawn = start + if (cropped) 0.8f else 0f
    private val go = drawn + if (cropped) 0.35f else 0.8f
    private val there = go + if (cropped) 1.5f else 0f
    private val wiped = there + 0.25f + 0.8f
    val seconds = wiped + 1.6f

    /** Ein Augenblick: [photo] = wo das ganze Foto im Video liegt (Bildpunkte: links, oben, Breite, Höhe), [pen] = wie weit der Rahmen gezeichnet ist, [dim] = wie dunkel es um den Ausschnitt ist, [wipe] = wie weit der Filter ist. */
    class Shot(val left: Float, val top: Float, val width: Float, val height: Float, val pen: Float, val penAlpha: Float, val dim: Float, val wipe: Float)

    private class Place(val scale: Float, val x: Float, val y: Float)

    /** So liegt das Foto, wenn [f] ganz und mittig zu sehen ist. */
    private fun fit(f: Frame): Place {
        val s = min(outW / (f.width * width), outH / (f.height * height))
        return Place(s, outW / 2f - f.centerX * width * s, outH / 2f - f.centerY * height * s)
    }

    fun at(t: Float): Shot {
        val a = fit(Frame.FULL)
        val b = fit(crop)
        val u = ease((t - go) / (there - go).coerceAtLeast(0.01f))
        // Gleichmäßig wirkt eine Fahrt, wenn sich der Maßstab in jeder Sekunde um denselben Faktor ändert
        var s = exp(ln(a.scale) + (ln(b.scale) - ln(a.scale)) * u)
        val v = if (b.scale / a.scale < 1.001f) u else (s - a.scale) / (b.scale - a.scale)
        var x = a.x + (b.x - a.x) * v
        var y = a.y + (b.y - a.y) * v
        // Am Ende ganz langsam weiter, dann wirkt das Foto lebendig
        val k = 1 + 0.035f * ease((t - there) / (seconds - there)) * if (cropped || t > there) 1f else 0f
        s *= k
        x = outW / 2f + (x - outW / 2f) * k
        y = outH / 2f + (y - outH / 2f) * k
        return Shot(
            x, y, width * s, height * s,
            pen = if (cropped) ease((t - start) / (drawn - start)) else 0f, penAlpha = 1 - ease((t - go - 0.7f) / 0.7f),
            dim = if (cropped) 0.35f * ease((t - start) / (drawn - start)) + 0.65f * ease((t - go) / (there - go)) else 1f,
            wipe = ease((t - there - 0.25f) / 0.8f),
        )
    }

    private fun ease(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
}
