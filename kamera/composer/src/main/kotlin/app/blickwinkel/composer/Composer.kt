package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class Motif { PERSON, ANIMAL, SUNSET, HORIZON, DETAIL }

/** [exposure]: empfohlene Belichtungskorrektur in Blendenstufen, damit helle Stellen nicht ausfressen. */
data class Suggestion(val frame: Frame, val score: Float, val motif: Motif, val exposure: Float = 0f)

/**
 * Sucht den stärksten Ausschnitt in einer weiten Aufnahme.
 *
 * 1. Karte „Was ist interessant?“ (Aufmerksamkeit, seltene Farben, Struktur, warmes Licht)
 * 2. Hunderte Ausschnitte nach Gestaltungsregeln bewerten (Drittel, Horizont, nichts Wichtiges anschneiden)
 * 3. Die besten bekommen zusätzlich die Gefallen-Note der KI
 */
class Composer(private val models: Models) {

    fun suggest(img: RgbImage, maxZoom: Float = 6f, count: Int = 3): List<Suggestion> {
        val detections = models.detect(img)
        val scene = Scene.analyse(img, models.saliency(img), detections)
        val ranked = candidates(maxZoom).map { it to rate(it, scene) }.sortedByDescending { it.second }.toList()
        if (ranked.isEmpty()) return emptyList()

        // Verschiedene Vorschläge statt zwanzigmal fast derselbe
        val diverse = mutableListOf<Pair<Frame, Float>>()
        for (r in ranked) {
            if (diverse.none { it.first.overlap(r.first) > 0.62f }) diverse += r
            if (diverse.size == FINALISTS) break
        }
        val beauty = diverse.map { models.beauty(img, it.first) }
        val mean = beauty.average().toFloat()
        val scored = diverse.mapIndexed { i, (f, s) ->
            Suggestion(f, s + BEAUTY_WEIGHT * (beauty[i] - mean), scene.motifOf(f), scene.exposureFor(f))
        }.sortedByDescending { it.score }

        val out = mutableListOf<Suggestion>()
        for (s in scored) {
            if (out.none { it.frame.overlap(s.frame) > 0.35f }) out += s
            if (out.size == count) break
        }
        return out
    }

    private fun candidates(maxZoom: Float): Sequence<Frame> = sequence {
        var size = 1f / MIN_ZOOM
        while (size >= 1f / maxZoom) {
            val steps = max(1, ((1f - size) / (size * 0.12f)).toInt())
            for (iy in 0..steps) for (ix in 0..steps) {
                yield(Frame((1f - size) * ix / steps, (1f - size) * iy / steps, size, size))
            }
            size /= 1.17f
        }
    }

    internal fun rate(f: Frame, s: Scene): Float {
        var score = 0f

        // Viel Interessantes auf wenig Fläche, aber auch genug vom Ganzen
        val captured = s.interest.sum(f) / s.interestTotal
        val density = captured / f.area
        score += 0.9f * sqrt(captured) + 1.3f * min(density, 6f) / 6f
        // Der Sinn der Sache ist näher ran: weite Ausschnitte sehen aus wie das normale Foto
        if (s.subjects.isEmpty()) score += 0.6f * min(1f, (f.zoom - 1f) / 1.6f)

        // Schwerpunkt auf Drittel-Linie oder Mitte
        val (cx, cy) = s.interest.centroid(f)
        val px = (cx - f.left) / f.width
        val py = (cy - f.top) / f.height
        score += 0.45f * bell(min(abs(px - 0.5f), min(abs(px - 1 / 3f), abs(px - 2 / 3f))), 0.09f)
        score += 0.35f * bell(min(abs(py - 0.55f), abs(py - 2 / 3f)), 0.12f)

        // Horizont auf ein Drittel, nie am Rand
        s.horizon?.let { h ->
            val y = (h.y - f.top) / f.height
            if (y in 0f..1f) {
                // Spannender Himmel bekommt zwei Drittel, langweiliger nur eins
                val best = if (s.skyWorth) abs(y - 0.64f) else min(abs(y - 1 / 3f), abs(y - 0.45f) + 0.03f)
                score += 0.7f * h.strength * bell(best, 0.08f)
                if (y < 0.12f || y > 0.88f) score -= 0.5f * h.strength
            }
        }

        // Unruhiger Rand: wenn am Rahmen viel Interessantes angeschnitten wird
        score -= 0.35f * min(s.interest.edgeShare(f), 1.5f)
        // Gipfel, Dächer, Köpfe: oben abschneiden fällt am stärksten auf
        score -= 0.9f * min(s.interest.cutAtTop(f), 1f)
        // Zu viel leere oder schwarze Fläche
        score -= 1.1f * max(0f, s.flat.mean(f) - 0.45f)
        score -= 1.3f * max(0f, s.dark.mean(f) - 0.35f)

        // Tiefe: Vorder-, Mittel- und Hintergrund sollen sich in der Helligkeit unterscheiden
        if (s.subjects.isEmpty()) score += 0.15f * s.depth(f)

        // Menschen und Tiere: ganz drauf oder sauber geschnitten, gute Größe
        for (d in s.subjects) {
            val b = d.box
            val ix = max(0f, min(f.right, b.right) - max(f.left, b.left))
            val iy = max(0f, min(f.bottom, b.bottom) - max(f.top, b.top))
            val inside = ix * iy / b.area
            val main = d === s.subjects.first()
            if (inside < 0.02f) {
                if (main) score -= 1.6f
                continue
            }
            val touches = b.top < 0.02f || b.bottom > 0.98f || b.left < 0.02f || b.right > 0.98f
            val cut = if (main && d.kind == SubjectKind.PERSON) portraitCut(f, b) else null
            if (cut != null) {
                score += cut
            } else if (inside < 0.97f && !(touches && inside > 0.9f)) {
                score -= (if (main) 2f else 0.7f) * (1f - inside + 0.25f)
            }
            if (main && inside > 0.9f) {
                val rel = max(b.height / f.height, b.width / f.width)
                score += 1.3f * bell(rel - 0.5f, 0.2f)
                val sx = (b.centerX - f.left) / f.width
                score += 0.6f * bell(min(abs(sx - 0.5f), min(abs(sx - 0.36f), abs(sx - 0.64f))), 0.07f)
                val head = (b.top - f.top) / f.height
                if (head < 0.05f && b.top > 0.02f) score -= 0.7f
            }
        }

        // Digitalzoom kostet Schärfe – sehr enge Ausschnitte müssen sich lohnen
        score -= 0.35f * max(0f, f.zoom - 4f)
        return score
    }

    /**
     * Stehende Person unten angeschnitten: zwischen den Gelenken in Ordnung (Taille, Oberschenkel),
     * durch Hüfte, Knie oder Knöchel wirkt es abgehackt. Null = Regel passt hier nicht.
     */
    private fun portraitCut(f: Frame, b: Frame): Float? {
        val standing = b.height * 4 / 3 > 2.1f * b.width && b.height > 0.25f && b.bottom < 0.98f
        val sidesFree = b.left > f.left && b.right < f.right && b.top > f.top
        if (!standing || !sidesFree || f.bottom >= b.bottom) return null
        val at = (f.bottom - b.top) / b.height
        val clean = max(bell(at - 0.40f, 0.035f), bell(at - 0.62f, 0.035f))
        // Augen etwa bei 7 % der Körpergröße – sie gehören aufs obere Drittel
        val eyes = (b.top + 0.07f * b.height - f.top) / f.height
        return if (clean < 0.3f) -1.4f else 1.0f * clean + 0.8f * bell(eyes - 1 / 3f, 0.07f)
    }

    private fun bell(d: Float, width: Float) = exp(-(d * d) / (2 * width * width))

    private companion object {
        const val MIN_ZOOM = 1.35f
        const val FINALISTS = 24
        const val BEAUTY_WEIGHT = 0.9f
    }
}

/** Kleine Karte mit Summentabelle: Summen über beliebige Rechtecke in konstanter Zeit. */
class HeatMap(val w: Int, val h: Int, val v: FloatArray) {
    private val s = table { _, _ -> 1f }
    private val sx = table { x, _ -> (x + 0.5f) / w }
    private val sy = table { _, y -> (y + 0.5f) / h }

    private fun table(weight: (Int, Int) -> Float): DoubleArray {
        val t = DoubleArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var row = 0.0
            for (x in 0 until w) {
                row += v[y * w + x] * weight(x, y)
                t[(y + 1) * (w + 1) + x + 1] = t[y * (w + 1) + x + 1] + row
            }
        }
        return t
    }

    private fun box(t: DoubleArray, l: Float, tp: Float, r: Float, b: Float): Float {
        val x0 = Math.round(l * w).coerceIn(0, w)
        val x1 = Math.round(r * w).coerceIn(0, w)
        val y0 = Math.round(tp * h).coerceIn(0, h)
        val y1 = Math.round(b * h).coerceIn(0, h)
        val k = w + 1
        return (t[y1 * k + x1] - t[y0 * k + x1] - t[y1 * k + x0] + t[y0 * k + x0]).toFloat()
    }

    fun sum(f: Frame) = box(s, f.left, f.top, f.right, f.bottom)
    fun mean(f: Frame) = sum(f) / (f.area * w * h)
    fun total() = s.last().toFloat()

    fun centroid(f: Frame): Pair<Float, Float> {
        val m = sum(f)
        if (m < 1e-4f) return f.centerX to f.centerY
        return box(sx, f.left, f.top, f.right, f.bottom) / m to box(sy, f.left, f.top, f.right, f.bottom) / m
    }

    /** Wie viel Interessantes liegt direkt auf der Oberkante, verglichen mit dem Ausschnitt? */
    fun cutAtTop(f: Frame): Float {
        if (f.top < 0.02f) return 0f
        val d = max(f.height * 0.04f, 1.5f / h)
        val strip = Frame(f.left, max(0f, f.top - d), f.width, 2 * d)
        return mean(strip) / max(mean(f), 1e-4f)
    }

    /** Dichte im Randstreifen im Vergleich zum ganzen Ausschnitt (0 = ruhiger Rand). */
    fun edgeShare(f: Frame): Float {
        val dx = f.width * 0.07f
        val dy = f.height * 0.07f
        val inner = Frame(f.left + dx, f.top + dy, f.width - 2 * dx, f.height - 2 * dy)
        val all = sum(f)
        if (all < 1e-4f) return 0f
        return (all - sum(inner)) / (f.area - inner.area) / (all / f.area)
    }
}

class Horizon(val y: Float, val strength: Float)

class Scene(
    val interest: HeatMap,
    val flat: HeatMap,
    val dark: HeatMap,
    private val warm: HeatMap,
    val horizon: Horizon?,
    val subjects: List<Detection>,
    private val light: HeatMap,
    private val clipped: HeatMap,
) {
    val interestTotal = max(interest.total(), 1e-3f)

    /** Lohnt sich der Himmel? Warmes Licht oder deutliche Farben über dem Horizont. */
    val skyWorth: Boolean = horizon != null && horizon.y > 0.05f && warm.mean(Frame(0f, 0f, 1f, horizon.y)) > 0.05f

    /** 0..1: wie klar sich oberes, mittleres und unteres Drittel in der Helligkeit trennen. */
    fun depth(f: Frame): Float {
        val third = f.height / 3
        val m = FloatArray(3) { light.mean(Frame(f.left, f.top + it * third, f.width, third)) }
        return min(1f, (abs(m[0] - m[1]) + abs(m[1] - m[2])) / 0.35f)
    }

    fun exposureFor(f: Frame): Float {
        val c = clipped.mean(f)
        val base = if (motifOf(f) == Motif.SUNSET) -0.7f else 0f
        return base - (if (c > 0.12f) 0.4f else if (c > 0.03f) 0.2f else 0f)
    }

    fun motifOf(f: Frame): Motif {
        val main = subjects.firstOrNull()
        return when {
            main != null && main.kind != SubjectKind.THING && f.overlap(main.box) > 0f ->
                if (main.kind == SubjectKind.PERSON) Motif.PERSON else Motif.ANIMAL
            warm.mean(f) > 0.10f -> Motif.SUNSET
            horizon != null && horizon.strength > 0.45f && horizon.y in f.top..f.bottom -> Motif.HORIZON
            else -> Motif.DETAIL
        }
    }

    companion object {
        const val W = 96
        const val H = 128

        fun analyse(img: RgbImage, saliency: FloatArray, detections: List<Detection>): Scene {
            val n = W * H
            val fine = img.resample(Frame.FULL, W * 4, H * 4)
            val lum = FloatArray(W * H * 16) { i ->
                val p = fine.pixels[i]
                (0.299f * (p shr 16 and 255) + 0.587f * (p shr 8 and 255) + 0.114f * (p and 255)) / 255f
            }
            val l = FloatArray(n)
            val u = FloatArray(n)
            val v = FloatArray(n)
            val detail = FloatArray(n)
            val fw = W * 4
            for (y in 0 until H * 4) for (x in 0 until fw) {
                val c = (y / 4) * W + x / 4
                val i = y * fw + x
                val p = fine.pixels[i]
                l[c] += lum[i] / 16
                u[c] += ((p shr 16 and 255) / 255f - lum[i]) / 16 // Rot-Anteil
                v[c] += ((p and 255) / 255f - lum[i]) / 16 // Blau-Anteil
                if (x + 1 < fw && y + 1 < H * 4) detail[c] += (abs(lum[i + 1] - lum[i]) + abs(lum[i + fw] - lum[i])) / 16
            }

            // Seltene Farben fallen auf (Sand und Brandung in lauter Grün)
            val bins = HashMap<Int, Int>()
            fun bin(i: Int) = (l[i] * 7.99f).toInt() * 400 + ((u[i] + 1) * 10).toInt() * 20 + ((v[i] + 1) * 10).toInt()
            for (i in 0 until n) bins.merge(bin(i), 1, Int::plus)
            val rare = FloatArray(n) { i -> 1f - min(1f, bins.getValue(bin(i)) / (0.10f * n)) }

            // Warmes Licht: hell und deutlich mehr Rot als Blau (Sonnenuntergang)
            val warm = FloatArray(n) { i -> if (l[i] > 0.45f && u[i] > 0.06f && u[i] - v[i] > 0.22f) 1f else 0f }

            val sal = resize(saliency, Models.SALIENCY_SIZE)
            val rareSmooth = blur(rare, 2)
            val maxDetail = percentile(detail, 0.95f)
            val horizon = findHorizon(l, u, v)
            val calm = blur(detail, 1)
            val interest = FloatArray(n) { i ->
                val vivid = min(1f, sqrt(u[i] * u[i] + v[i] * v[i]) * 3f)
                val texture = min(1f, detail[i] / maxDetail)
                val lit = min(1f, l[i] / 0.3f) // Im Dunkeln sieht man nichts
                // Normaler Himmel ist Hintergrund, auch wenn Wolken darin auffallen
                val sky = warm[i] == 0f && horizon != null && i / W < horizon.y * H && calm[i] < 0.03f && l[i] > 0.25f
                (if (sky) 0.3f else 1f) * lit * (0.9f * sal[i] + 0.8f * rareSmooth[i] * rareSmooth[i] * (0.4f + 0.6f * vivid) + 0.12f * texture + 0.5f * warm[i])
            }
            for (d in detections) fill(interest, d.box, 0.8f)
            // Grundrauschen abziehen, damit große leere Flächen nicht durch ihre Größe gewinnen
            val floor = percentile(interest, 0.4f)
            for (i in 0 until n) interest[i] = max(0f, interest[i] - floor)

            val flat = FloatArray(n) { i -> if (calm[i] < 0.012f && rareSmooth[i] < 0.5f && warm[i] == 0f) 1f else 0f }
            val dark = FloatArray(n) { i -> if (l[i] < 0.10f) 1f else 0f }

            val subjects = detections.filter { it.box.area > 0.002f }.sortedByDescending { d ->
                val kind = if (d.kind == SubjectKind.THING) 0.4f else 1f
                kind * d.score * sqrt(d.box.area) * (1f - 0.5f * abs(d.box.centerX - 0.5f))
            }.let { list -> if (list.firstOrNull()?.kind == SubjectKind.THING) emptyList() else list.filter { it.kind != SubjectKind.THING } }

            return Scene(
                HeatMap(W, H, interest), HeatMap(W, H, flat), HeatMap(W, H, dark), HeatMap(W, H, warm),
                horizon, subjects,
                HeatMap(W, H, l), HeatMap(W, H, FloatArray(n) { i -> if (l[i] > 0.97f) 1f else 0f }),
            )
        }

        /** Waagerechte Kante, an der sich die Farbe über die ganze Breite ändert. */
        private fun findHorizon(l: FloatArray, u: FloatArray, v: FloatArray): Horizon? {
            var best = 0f
            var bestY = 0
            val k = 3
            for (y in H / 10 until H * 9 / 10) {
                var hits = 0
                var diff = 0f
                for (x in 0 until W) {
                    var dl = 0f
                    var du = 0f
                    var dv = 0f
                    for (j in 1..k) {
                        val a = (y - j) * W + x
                        val b = (y + j - 1) * W + x
                        dl += (l[a] - l[b]) / k
                        du += (u[a] - u[b]) / k
                        dv += (v[a] - v[b]) / k
                    }
                    val d = abs(dl) + abs(du) + abs(dv)
                    if (d > 0.07f) hits++
                    diff += min(d, 0.4f)
                }
                val s = (hits.toFloat() / W) * (diff / W)
                if (s > best) {
                    best = s
                    bestY = y
                }
            }
            val strength = min(1f, best / 0.16f)
            return if (strength < 0.25f) null else Horizon(bestY.toFloat() / H, strength)
        }

        private fun resize(src: FloatArray, n: Int) = FloatArray(W * H) { i ->
            val x0 = (i % W) * n / W
            val x1 = max(x0 + 1, (i % W + 1) * n / W)
            val y0 = (i / W) * n / H
            val y1 = max(y0 + 1, (i / W + 1) * n / H)
            var s = 0f
            for (y in y0 until y1) for (x in x0 until x1) s += src[y * n + x]
            s / ((x1 - x0) * (y1 - y0))
        }

        private fun blur(a: FloatArray, r: Int): FloatArray = FloatArray(a.size) { i ->
            var s = 0f
            var c = 0
            for (dy in -r..r) for (dx in -r..r) {
                val x = i % W + dx
                val y = i / W + dy
                if (x in 0 until W && y in 0 until H) {
                    s += a[y * W + x]
                    c++
                }
            }
            s / c
        }

        private fun percentile(a: FloatArray, p: Float) = a.sortedArray()[((a.size - 1) * p).toInt()].coerceAtLeast(1e-4f)

        private fun fill(a: FloatArray, f: Frame, add: Float) {
            for (y in (f.top * H).toInt() until (f.bottom * H).toInt()) for (x in (f.left * W).toInt() until (f.right * W).toInt()) a[y * W + x] += add
        }
    }
}
