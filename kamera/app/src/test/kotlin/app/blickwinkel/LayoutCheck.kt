package app.blickwinkel

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.text.TextLayoutResult
import java.io.File
import org.junit.rules.ExternalResource
import org.robolectric.RuntimeEnvironment

/**
 * Stellt einen anderen Schirm ein, bevor die Seite entsteht: `-Pschirm=w384dp-h832dp:1.3` heißt Breite, Höhe und Schriftgröße.
 * So zeigen alle Bildschirm-Tests einmal, wie die App mit großer Schrift oder auf einem anderen Handy aussieht.
 */
class ScreenRule : ExternalResource() {
    override fun before() {
        val (size, font) = System.getProperty("schirm")?.takeIf { it.isNotEmpty() }?.split(":") ?: return
        RuntimeEnvironment.setQualifiers("+$size")
        RuntimeEnvironment.setFontScale(font.toFloat())
    }
}

/** Was auf dieser Seite übereinanderliegt oder abgeschnitten ist. Steht in `layout.txt` neben den Bildern; Schrift auf Fotos ist gewollt und zählt nicht als Fehler. */
internal fun ComposeTestRule.layoutCheck(name: String): List<String> {
    val out = mutableListOf<String>()
    for (root in onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()) {
        val words = mutableListOf<Triple<String, Rect, SemanticsNode>>()
        val buttons = mutableListOf<Triple<String, Rect, SemanticsNode>>()
        fun SemanticsNode.says(): String = (config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text } ?: config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString())
            ?: children.map { it.says() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        fun walk(n: SemanticsNode) {
            val r = n.boundsInRoot
            if (r.width > 1 && r.height > 1) {
                n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }?.takeIf { it.isNotBlank() }?.let { text ->
                    words += Triple(text, r, n)
                    val all = mutableListOf<TextLayoutResult>()
                    n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(all)
                    all.firstOrNull()?.let { t ->
                        if ((0 until t.lineCount).any(t::isLineEllipsized)) out += "GEKÜRZT „$text“"
                        else if (t.didOverflowHeight || (0 until t.lineCount).any { t.getLineRight(it) - t.getLineLeft(it) > t.size.width + 2 }) out += "ABGESCHNITTEN „$text“ ${t.size}"
                        // Ein Wort, das mitten im Wort umbricht
                        for (l in 0 until t.lineCount - 1) t.getLineEnd(l).let { e -> if (e in 1 until text.length && text[e - 1].isLetterOrDigit() && text[e].isLetterOrDigit()) out += "WORT GETRENNT „$text“" }
                    }
                }
                if (n.config.contains(SemanticsActions.OnClick)) buttons += Triple(n.says(), r, n)
            }
            n.children.forEach(::walk)
        }
        walk(root)
        fun SemanticsNode.inside(o: SemanticsNode): Boolean = generateSequence(this) { it.parent }.any { it.id == o.id }
        for (list in listOf(words, buttons)) for (i in list.indices) for (k in i + 1 until list.size) {
            val (a, r, n) = list[i]
            val (b, s, m) = list[k]
            val x = r.intersect(s)
            if (x.width > 4 && x.height > 4 && !n.inside(m) && !m.inside(n)) out += (if (list === words) "TEXT AUF TEXT" else "KNOPF AUF KNOPF") + " „$a“ / „$b“ ${x.width.toInt()}x${x.height.toInt()}"
        }
    }
    File(System.getProperty("screenshots.dir")!!).apply { mkdirs() }.resolve("layout.txt").appendText(out.distinct().joinToString("") { "$name\t$it\n" })
    return out
}
