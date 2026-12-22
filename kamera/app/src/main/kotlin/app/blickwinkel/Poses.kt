package app.blickwinkel

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas

/**
 * Eine Figur als Punkte: Kopf, Hals, Hüfte, dann Ellbogen, Hand, Ellbogen, Hand, Knie, Fuß, Knie, Fuß.
 * Einheit: Körpergröße im Stehen = 100, x = 0 ist die Mitte, y wächst nach unten.
 */
class Figure(private vararg val v: Int) {
    init {
        require(v.size == 22)
    }

    fun point(i: Int) = Offset(v[2 * i].toFloat(), v[2 * i + 1].toFloat())

    val points get() = (0..10).map(::point)
}

enum class PoseGroup(val title: String) { STAND("Stehen"), MOVE("Bewegung"), SIT("Sitzen"), WALL("Anlehnen"), CLOSE("Nah"), TWO("Zu zweit"), SPORT("Sport") }

class Pose(val title: String, val group: PoseGroup, val tip: String, vararg val figures: Figure)

/** Eigene, selbst gezeichnete Vorlagen. */
val POSES = listOf(
    Pose("Lässig", PoseGroup.STAND, "Gewicht auf ein Bein, Hand in die Tasche", Figure(1, 7, 0, 16, 2, 50, -14, 31, -12, 47, 15, 31, 8, 47, -4, 73, -6, 97, 10, 72, 15, 96)),
    Pose("Arme verschränkt", PoseGroup.STAND, "Kinn leicht runter, Schultern locker", Figure(0, 7, 0, 16, 0, 50, -15, 30, 6, 28, 15, 31, -6, 31, -6, 73, -8, 97, 6, 73, 9, 97)),
    Pose("Blick zur Seite", PoseGroup.STAND, "Schau an der Kamera vorbei ins Licht", Figure(4, 7, 0, 16, -1, 50, -12, 32, -10, 49, 12, 31, 13, 48, -5, 73, -6, 97, 5, 73, 10, 96)),
    Pose("Hand am Kopf", PoseGroup.STAND, "Ellbogen nach außen, Gesicht frei lassen", Figure(-1, 7, 0, 16, 2, 50, -16, 12, -5, 3, 13, 32, 8, 47, -4, 73, -7, 97, 8, 72, 12, 96)),
    Pose("Von hinten", PoseGroup.STAND, "Schau in die Landschaft, Arme locker", Figure(0, 7, 0, 16, 0, 50, -13, 32, -14, 48, 13, 32, 14, 48, -6, 73, -8, 97, 6, 73, 8, 97)),
    Pose("Jacke halten", PoseGroup.STAND, "Eine Hand am Kragen, Blick nach unten", Figure(2, 8, 0, 16, 1, 50, -14, 29, -4, 20, 14, 32, 11, 48, -5, 73, -9, 97, 7, 73, 9, 97)),
    Pose("Arme hoch", PoseGroup.STAND, "Weit strecken, Finger auseinander", Figure(0, 8, 0, 17, 0, 50, -17, 5, -23, -11, 17, 5, 23, -11, -7, 73, -11, 97, 7, 73, 11, 97)),
    Pose("Gehen", PoseGroup.MOVE, "Ganz normal laufen, ich drücke dabei ab", Figure(3, 7, 2, 16, 0, 50, -9, 31, -16, 44, 13, 30, 17, 43, 11, 71, 17, 95, -7, 73, -21, 92)),
    Pose("Umdrehen", PoseGroup.MOVE, "Weglaufen und über die Schulter schauen", Figure(5, 8, 1, 16, 0, 50, -12, 31, -8, 46, 12, 32, 18, 45, 8, 72, 10, 97, -7, 73, -16, 93)),
    Pose("Drehen", PoseGroup.MOVE, "Arme raus und langsam im Kreis", Figure(0, 7, 0, 16, 0, 50, -17, 23, -31, 28, 17, 20, 31, 14, -5, 73, -9, 97, 9, 71, 3, 90)),
    Pose("Sprung", PoseGroup.MOVE, "Knie anziehen, oben lachen", Figure(0, 3, 0, 12, 0, 44, -17, 5, -25, -9, 17, 3, 26, -10, -13, 60, -22, 78, 12, 62, 24, 76)),
    Pose("Boden", PoseGroup.SIT, "Ein Knie hoch, Arm locker drauf", Figure(-3, 48, -3, 57, -6, 89, -17, 72, -22, 90, 9, 68, 15, 71, 13, 70, 17, 96, 12, 92, 32, 95)),
    Pose("Schneidersitz", PoseGroup.SIT, "Rücken gerade, Hände auf die Knie", Figure(0, 48, 0, 57, 0, 90, -14, 73, -18, 86, 14, 73, 18, 86, -23, 89, 3, 95, 23, 89, -3, 96)),
    Pose("Stufe", PoseGroup.SIT, "Ellbogen auf die Knie, nach vorn lehnen", Figure(2, 32, 1, 41, -2, 71, -9, 58, 2, 64, 13, 57, 5, 65, -9, 73, -11, 97, 12, 72, 14, 97)),
    Pose("Mauer", PoseGroup.SIT, "Hände abstützen, Beine baumeln lassen", Figure(0, 22, 0, 31, 0, 63, -14, 46, -16, 63, 14, 46, 16, 63, -7, 67, -8, 90, 8, 67, 11, 89)),
    Pose("Hocke", PoseGroup.SIT, "Tief runter, Unterarme auf die Knie", Figure(0, 41, 0, 50, 0, 80, -15, 66, -4, 70, 15, 66, 4, 71, -16, 70, -13, 97, 16, 70, 13, 97)),
    Pose("Schulter an Wand", PoseGroup.WALL, "Schulter anlehnen, Füße weiter weg", Figure(12, 9, 13, 18, 5, 51, 0, 33, 8, 47, 21, 33, 14, 45, 0, 74, -6, 97, 6, 73, -13, 97)),
    Pose("Fuß an der Wand", PoseGroup.WALL, "Rücken an die Wand, ein Fuß hoch", Figure(0, 7, 0, 16, 1, 50, -13, 31, -8, 46, 13, 31, 9, 46, -4, 73, -5, 97, 15, 66, 6, 80)),
    Pose("Geländer", PoseGroup.WALL, "Unterarme auflegen und in die Ferne schauen", Figure(8, 14, 5, 22, -7, 51, 8, 41, 22, 41, 11, 42, 25, 43, -7, 74, -9, 97, -1, 73, 2, 97)),
    Pose("Porträt", PoseGroup.CLOSE, "Schultern leicht drehen, Kinn etwas vor", Figure(0, 20, -2, 40, -6, 106, -34, 74, -30, 110, 28, 76, 26, 112, -18, 150, -18, 200, 10, 150, 10, 200)),
    Pose("Hand am Kinn", PoseGroup.CLOSE, "Nur leicht berühren, nicht abstützen", Figure(2, 20, -1, 40, -3, 106, -32, 74, -24, 108, 25, 68, 8, 40, -16, 150, -16, 200, 12, 150, 12, 200)),
    Pose("Über die Schulter", PoseGroup.CLOSE, "Rücken zur Kamera, Kopf zurückdrehen", Figure(7, 19, -3, 39, -8, 106, -34, 76, -28, 112, 22, 74, 18, 110, -20, 150, -20, 200, 6, 150, 6, 200)),
    Pose("Nebeneinander", PoseGroup.TWO, "Arm um die Schulter, Köpfe zusammen",
        Figure(-10, 8, -13, 17, -14, 50, -27, 32, -24, 48, 1, 22, 14, 20, -19, 73, -21, 97, -9, 73, -8, 97),
        Figure(10, 9, 13, 18, 14, 51, 0, 32, -8, 43, 27, 33, 24, 49, 9, 74, 8, 97, 19, 74, 21, 97)),
    Pose("Rücken an Rücken", PoseGroup.TWO, "Anlehnen und beide zur Kamera schauen",
        Figure(-9, 8, -8, 17, -10, 50, -21, 29, -8, 32, -17, 33, -14, 34, -13, 73, -13, 97, -17, 72, -25, 96),
        Figure(9, 8, 8, 17, 10, 50, 21, 29, 8, 32, 17, 33, 14, 34, 13, 73, 13, 97, 17, 72, 25, 96)),
    Pose("Hand in Hand", PoseGroup.TWO, "Nebeneinander loslaufen und euch anschauen",
        Figure(-15, 8, -17, 17, -18, 50, -28, 31, -32, 45, -8, 33, 0, 47, -11, 72, -8, 96, -24, 73, -33, 93),
        Figure(15, 9, 17, 18, 18, 51, 28, 32, 32, 46, 8, 34, 0, 47, 24, 73, 27, 96, 11, 74, 4, 94)),
    Pose("Huckepack", PoseGroup.TWO, "Gut festhalten und lachen",
        Figure(-3, 14, -1, 23, 2, 53, -13, 36, -11, 49, 11, 38, 13, 50, -5, 75, -8, 98, 8, 75, 11, 98),
        Figure(6, 3, 7, 12, 9, 42, -4, 21, -9, 28, 14, 24, 2, 30, -11, 50, -14, 66, 20, 51, 17, 67)),
    Pose("Laufen", PoseGroup.SPORT, "Knie hoch, Blick nach vorn", Figure(7, 7, 4, 16, 0, 49, -12, 28, -3, 39, 16, 29, 23, 17, 17, 59, 13, 79, -8, 71, -27, 78)),
    Pose("Start", PoseGroup.SPORT, "Tief gehen und Spannung halten", Figure(29, 52, 22, 58, -3, 60, 24, 77, 25, 96, 18, 78, 16, 96, 9, 78, -9, 96, -16, 81, -33, 95)),
    Pose("Schuhe binden", PoseGroup.SPORT, "Ein Knie runter, Blick auf den Schuh", Figure(11, 40, 7, 49, -6, 74, 14, 66, 17, 86, 9, 68, 14, 87, 15, 70, 15, 97, -9, 96, -30, 96)),
    Pose("Dehnen", PoseGroup.SPORT, "Fuß nach hinten ziehen, aufrecht bleiben", Figure(0, 7, 0, 16, 0, 50, -17, 24, -28, 16, 12, 33, 15, 53, -2, 73, -3, 97, 6, 73, 15, 56)),
)

/** Zeichnet die Figuren als hellen Umriss in das Rechteck [r]. */
fun DrawScope.pose(p: Pose, mirrored: Boolean, r: Rect, color: Color = Color.White, line: Float = 2.5f * density) {
    val close = p.group == PoseGroup.CLOSE
    val all = p.figures.flatMap { it.points }
    val top = all.minOf { it.y } - if (close) 18f else 8f
    val bottom = if (close) 118f else all.maxOf { it.y } + 3f
    val half = (all.maxOf { kotlin.math.abs(it.x) } + 7f).coerceAtLeast(20f)
    // Nahe Posen dürfen breit sein, stehende sollen immer gleich groß wirken
    val s = minOf(r.height / (bottom - top), r.width / (2 * half))
    fun at(o: Offset) = Offset(r.center.x + (if (mirrored) -o.x else o.x) * s, r.bottom - (bottom - o.y) * s)

    val k = if (close) 2.0f else 1f
    /** Eine Figur aus runden Strichen; [grow] macht alles breiter oder schmaler. */
    class Body(val f: Figure) {
        val neck = f.point(1)
        val hip = f.point(2)
        // Welche Schulter zu welchem Arm gehört, entscheidet der Ellbogen; genauso Hüfte und Knie
        val arm = if (f.point(3).x <= f.point(5).x) -1 else 1
        val leg = if (f.point(7).x <= f.point(9).x) -1 else 1
        val s1 = neck + Offset(arm * 7.5f * k, 3f * k)
        val s2 = neck + Offset(-arm * 7.5f * k, 3f * k)
        val h1 = hip + Offset(leg * 4f * k, 0f)
        val h2 = hip + Offset(-leg * 4f * k, 0f)
    }
    fun limb(a: Offset, b: Offset, w: Float, grow: Float, c: Color, m: BlendMode) = drawLine(c, at(a), at(b), w * k * s + grow, StrokeCap.Round, blendMode = m)
    fun trunk(b: Body, grow: Float, c: Color, m: BlendMode) {
        val f = b.f
        drawCircle(c, 6.3f * k * s + grow / 2, at(f.point(0)), blendMode = m)
        limb(f.point(0), b.neck, 5f, grow, c, m)
        // Oberkörper als gefüllte Fläche mit runden Ecken
        val left = if (b.arm < 0) b.s1 else b.s2
        val right = if (b.arm < 0) b.s2 else b.s1
        val hipL = b.hip - Offset(4f * k, 0f)
        val hipR = b.hip + Offset(4f * k, 0f)
        val path = Path().apply {
            listOf(left, right, hipR, hipL).map(::at).forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
            close()
        }
        drawPath(path, c, blendMode = m)
        drawPath(path, c, style = Stroke(6.5f * k * s + grow, join = StrokeJoin.Round), blendMode = m)
        limb(b.h1, f.point(7), 7.5f, grow, c, m); limb(f.point(7), f.point(8), 5.5f, grow, c, m)
        limb(b.h2, f.point(9), 7.5f, grow, c, m); limb(f.point(9), f.point(10), 5.5f, grow, c, m)
    }
    fun arm(from: Offset, elbow: Offset, hand: Offset, grow: Float, c: Color, m: BlendMode) {
        limb(from, elbow, 5f, grow, c, m)
        limb(elbow, hand, 4.2f, grow, c, m)
    }
    // Erst breit zeichnen, dann innen ausradieren: übrig bleibt der Umriss. Arme kommen einzeln obendrauf, damit man sie vor dem Körper sieht.
    clipRect(0f, 0f, size.width, size.height) {
        p.figures.forEach { f ->
            val b = Body(f)
            drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), Paint()) }
            trunk(b, line, color, BlendMode.SrcOver)
            trunk(b, -line, Color.Black, BlendMode.Clear)
            for ((from, e) in listOf(b.s1 to 3, b.s2 to 5)) {
                arm(from, f.point(e), f.point(e + 1), line, color, BlendMode.SrcOver)
                arm(from, f.point(e), f.point(e + 1), -line, Color.Black, BlendMode.Clear)
            }
            drawIntoCanvas { it.restore() }
        }
    }
}

@Composable
fun PoseIcon(p: Pose, mirrored: Boolean, color: Color, modifier: Modifier) = Canvas(modifier) {
    pose(p, mirrored, Rect(Offset.Zero, Size(size.width, size.height)), color, 1.3f * density)
}
