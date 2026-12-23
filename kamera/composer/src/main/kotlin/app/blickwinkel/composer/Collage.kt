package app.blickwinkel.composer

/** Zwei bis vier Fotos auf einem Bild. Das zuerst gewählte bekommt den meisten Platz. */
object Collage {
    const val MOST = 4

    /** Felder für [n] Fotos auf einem Blatt mit Seitenverhältnis [ratio] (Breite durch Höhe). [gap]: Rand und Abstand, bezogen auf die Breite. */
    fun cells(n: Int, ratio: Float, gap: Float): List<Frame> {
        require(n in 2..MOST)
        val tall = ratio < 0.7f
        // Jedes Feld als Anteil der freien Fläche, danach kommen die Ränder dazu
        val raw = when (n) {
            2 -> if (tall) listOf(Frame(0f, 0f, 1f, 0.5f), Frame(0f, 0.5f, 1f, 0.5f)) else listOf(Frame(0f, 0f, 0.5f, 1f), Frame(0.5f, 0f, 0.5f, 1f))
            3 -> if (tall) listOf(Frame(0f, 0f, 1f, 0.58f), Frame(0f, 0.58f, 0.5f, 0.42f), Frame(0.5f, 0.58f, 0.5f, 0.42f))
            else listOf(Frame(0f, 0f, 0.6f, 1f), Frame(0.6f, 0f, 0.4f, 0.5f), Frame(0.6f, 0.5f, 0.4f, 0.5f))
            else -> listOf(Frame(0f, 0f, 0.5f, 0.5f), Frame(0.5f, 0f, 0.5f, 0.5f), Frame(0f, 0.5f, 0.5f, 0.5f), Frame(0.5f, 0.5f, 0.5f, 0.5f))
        }
        val gy = gap * ratio
        return raw.map { Frame(gap + it.left * (1 - gap), gy + it.top * (1 - gy), it.width * (1 - gap) - gap, it.height * (1 - gy) - gy) }
    }

    /** Größter Ausschnitt mit Seitenverhältnis [ratio] aus einem Foto, möglichst mit [x], [y] in der Mitte, etwas unter dem oberen Drittel. */
    fun cover(w: Int, h: Int, ratio: Float, x: Float, y: Float): Frame {
        val r = ratio * h / w
        val fw = minOf(1f, r)
        val fh = minOf(1f, 1 / r)
        return Frame((x - fw / 2).coerceIn(0f, 1 - fw), (y - fh * 0.42f).coerceIn(0f, 1 - fh), fw, fh)
    }
}
