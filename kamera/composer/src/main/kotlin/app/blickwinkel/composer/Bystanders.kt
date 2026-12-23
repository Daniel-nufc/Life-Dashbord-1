package app.blickwinkel.composer

import kotlin.math.max

/** Leute im Hintergrund, die sich mit einem Tipp wegputzen lassen. */
object Bystanders {
    /** Nicht mehr als so viele auf einmal: In einer Menschenmenge gehören die Leute zum Bild. */
    const val MOST = 8

    /**
     * Von allen Leuten im Foto die, die nur zufällig drauf sind. Wer groß im Bild ist, ist gemeint und bleibt;
     * wer ihn berührt, auch, sonst würde beim Putzen etwas von ihm fehlen. [mounts]: Tiere und Fahrzeuge; wer darauf sitzt, gehört dazu.
     */
    fun of(people: List<Frame>, mounts: List<Frame> = emptyList()): List<Frame> {
        val tallest = people.maxOfOrNull { it.height } ?: return emptyList()
        // Weit weg, aber deutlich größer als alle anderen: auch gemeint. Ist jemand ganz allein klein im Bild, entscheidet der Tipp
        val alone = people.size > 1 && people.all { it.height == tallest || it.height < tallest / 1.8f }
        val meant = people.filter { it.height >= MEANT || (tallest >= MEANT && it.height >= 0.55f * tallest) || (alone && it.height == tallest) || it.width >= MEANT }
        val rest = people.filter { p -> p !in meant && meant.none { touches(grown(p), it) } && mounts.none { sits(p, it) } }
        return if (rest.size > MOST) emptyList() else rest.sortedByDescending { it.area }
    }

    /** Der Strich, der [box] ganz übermalt, mit etwas Luft für Umriss und Schatten. [aspect]: Breite durch Höhe des Fotos. */
    fun stroke(box: Frame, aspect: Float): Stroke {
        // Alles in Fotobreiten gemessen
        val w = box.width
        val h = box.height / aspect
        val r = max(0.62f * minOf(w, h), 0.006f)
        return if (h >= w) {
            val inset = minOf(0.8f * r, h / 2) * aspect
            Stroke(listOf(box.centerX to box.top + inset, box.centerX to box.bottom - inset), r)
        } else {
            val inset = minOf(0.8f * r, w / 2)
            Stroke(listOf(box.left + inset to box.centerY, box.right - inset to box.centerY), r)
        }
    }

    private fun grown(f: Frame) = Frame(f.left - 0.2f * f.width, f.top - 0.05f * f.height, 1.4f * f.width, 1.1f * f.height)
    /** Mitten darüber und die Füße nicht am Boden. */
    private fun sits(p: Frame, on: Frame) = p.centerX in on.left..on.right && p.top < on.top + 0.3f * on.height && p.bottom > on.top + 0.1f * on.height && p.bottom < on.bottom - 0.12f * on.height
    private fun touches(a: Frame, b: Frame) = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    /** Ab dieser Höhe im Foto ist jemand das Motiv und kein Störer. */
    private const val MEANT = 0.3f
}
