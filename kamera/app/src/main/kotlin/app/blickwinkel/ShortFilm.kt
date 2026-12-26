package app.blickwinkel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import app.blickwinkel.composer.Cut
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Order
import app.blickwinkel.composer.Projector
import app.blickwinkel.composer.Sound
import app.blickwinkel.composer.Toning
import java.io.ByteArrayOutputStream

/** Eine Stelle, fertig zugeschnitten; dazu ihre Bilder in klein für die Vorschau, noch ohne Filter und als JPEG verpackt. */
internal class Scene(val cut: Cut, private val small: List<ByteArray>) {
    fun open(n: Int): Bitmap = small[n.coerceIn(0, small.lastIndex)].let { checkNotNull(BitmapFactory.decodeByteArray(it, 0, it.size)) }

    companion object {
        const val WIDTH = 270
        const val HEIGHT = 480

        /** [step] kommt nach jedem Bild und darf mit einer Ausnahme abbrechen. */
        fun of(cut: Cut, tapes: List<Recording?>, fps: Int, step: () -> Unit): Scene {
            val order = Order(listOf(cut), fps)
            val px = IntArray(WIDTH * HEIGHT)
            return Scene(cut, Projector(tapes, order, null).use { p ->
                List(order.frames) { n ->
                    step()
                    p.paint(n, WIDTH, HEIGHT, px)
                    val b = Bitmap.createBitmap(px, WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
                    ByteArrayOutputStream().also { check(b.compress(Bitmap.CompressFormat.JPEG, 85, it)) }.toByteArray().also { b.recycle() }
                }
            })
        }
    }
}

/**
 * Der Kurzfilm: Die Vorschau zeigt die kleinen Bilder, das Video entsteht in voller Größe frisch aus den Originalen ([tapes]),
 * immer nur ein Bild auf einmal. [loud]: mit Originalton.
 */
internal class ShortFilm(
    val scenes: List<Scene>, private val tapes: List<Recording?>, override val fps: Int, private val tone: Toning, private val loud: Boolean, look: Look = Look.AUTO, private val trouble: (Throwable) -> Unit = {},
) : Film() {
    /** Woran man denselben Film wiedererkennt. Nur Zahlen und Namen: Das wird lange aufgehoben und soll keine Bilder festhalten. */
    val key: Any = listOf(scenes.map { s -> s.cut.take.let { Triple(it.film, it.from, it.until) } }, look, loud)

    private val order = Order(scenes.map { it.cut }, fps)
    private val tones = order.tones(tone)
    override val seconds = order.seconds
    private val paper = Paint(Paint.FILTER_BITMAP_FLAG)
    private val whole = Rect(0, 0, WIDTH, HEIGHT)
    private val px = IntArray(Scene.WIDTH * Scene.HEIGHT)
    private var last: Pair<Int, Bitmap>? = null
    private var projector: Projector? = null

    /** In welcher Sekunde des Films die [n]-te Stelle anfängt. */
    fun start(n: Int) = order.span(n).start

    @Synchronized
    override fun draw(c: Canvas, t: Float) {
        // In der Pause am Ende bleibt das letzte Bild stehen
        val n = (t * fps + 0.01f).toInt().coerceIn(0, order.frames - 1)
        // Das Handy zeichnet öfter, als neue Bilder kommen
        val b = last?.takeIf { it.first == n }?.second ?: run {
            val k = order.cut(n)
            val raw = scenes[k].open(n - (order.span(k).start * fps + 0.5f).toInt())
            raw.getPixels(px, 0, Scene.WIDTH, 0, 0, Scene.WIDTH, Scene.HEIGHT)
            raw.recycle()
            tones[k].apply(px)
            Bitmap.createBitmap(px, Scene.WIDTH, Scene.HEIGHT, Bitmap.Config.ARGB_8888).also { last = n to it }
        }
        c.drawBitmap(b, null, whole, paper)
    }

    public override fun fill(n: Int, px: IntArray): Boolean {
        val p = projector ?: Projector(tapes, order, tone).also { projector = it }
        p.paint(n, width, height, px)
        return true
    }

    public override fun sound(): ShortArray? {
        if (!loud) return null
        val out = ShortArray((order.frames * 2L * Sound.RATE / fps).toInt() / 2 * 2)
        scenes.forEachIndexed { k, s ->
            val from = (order.span(k).start * Sound.RATE).toInt()
            val count = minOf((order.span(k).endInclusive * Sound.RATE).toInt(), out.size / 2) - from
            // Fehlt einer Stelle der Ton, bleibt sie still
            tapes[s.cut.take.film]?.let { t -> runCatching { t.sound(s.cut.take.from, count) }.onFailure(trouble).getOrNull() }?.copyInto(out, 2 * from)
        }
        return out
    }

    public override fun done() {
        projector?.close()
        projector = null
    }
}
