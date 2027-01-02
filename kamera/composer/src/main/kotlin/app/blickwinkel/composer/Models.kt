package app.blickwinkel.composer

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.concurrent.ForkJoinPool
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Was ein Motiv ist. [weight]: wie sehr es sich im Alltag lohnt, genau darauf zu halten. */
enum class Motif(val weight: Float) {
    PERSON(1f), ANIMAL(1f), STATUE(1f), VEHICLE(0.85f), FOUNTAIN(0.85f), TOWER(0.85f), BOAT(0.85f), FLOWER(0.8f),
    BRIDGE(0.75f), FOOD(0.8f), OBJECT(0.65f), LIGHT(0.8f), BUILDING(0.6f), TREE(0.4f), SUN(0.75f),
    /** Schönes für drinnen: Kranz, Kerze, Lampe, Gitarre … Genaueres sagt [Detection.name]. */
    DECOR(0.9f),
    /** Ohne einzelnes Hauptmotiv: */
    SUNSET(0f), HORIZON(0f), DETAIL(0.6f),
}

/** Kennzeichen in words.txt für Fernseher und Bildschirme. */
const val SCREEN = "!"

/** [name]: genaue Bezeichnung, falls bekannt. [value]: wie sehr es sich lohnt (0..1); 0 = Alltagskram wie Tisch oder Spüle. [SCREEN] als Name: Was darin zu sehen ist, ist nicht echt. */
data class Detection(val motif: Motif, val score: Float, val box: Frame, val name: String? = null, val value: Float = motif.weight)

/** Modelldateien als direkter Puffer (auf dem Handy eingeblendet statt kopiert) – Namen wie im Ordner assets. */
class ModelFiles(internal val read: (String) -> ByteBuffer)

/** Was das Geschmacks-Netz in einem Ausschnitt sieht: [taste] = Note, dazu der Eindruck als 512 Zahlen. [sparks]: Das ist ein Feuerwerk. [paper]: ein Blatt, Heft, Kassenzettel, eine Tafel oder ein Bildschirm, also zum Merken fotografiert. */
internal class Impression(val taste: Float, internal val view: FloatArray, val sparks: Boolean = false, val paper: Boolean = false) {
    private val length = sqrt(view.fold(0f) { a, v -> a + v * v })

    /** Wie ähnlich zwei Ausschnitte wirken, 1 = gleich; zwei beliebige Fotos liegen um 0,6. */
    fun like(o: Impression): Float {
        var sum = 0f
        for (i in view.indices) sum += view[i] * o.view[i]
        return sum / (length * o.length)
    }
}

/**
 * Die KI-Modelle. Alles läuft auf dem Gerät, nichts geht ins Internet.
 * - U²-Net-p: Wo schaut man zuerst hin?
 * - YOLOX-nano: Menschen, Tiere, Autos, Gegenstände
 * - PP-MobileSeg: Was ist was? (Baum, Haus, Himmel, Statue … 150 Klassen)
 * - OWL-ViT: findet frei beschriebene Dinge, die in keiner festen Liste stehen (Adventskranz, Torte, Gitarre …)
 * - Charm (DINOv2-small, AADB): Wie gut gestaltet ist ein Foto? Gut, um verschiedene Stellen zu vergleichen
 * - Geschmack (TinyCLIP mit eigenem Kopf): Welchen Ausschnitt einer Alltagsszene würde man posten? Gelernt aus gut 1800 eigenen Noten
 * - GAIC (MobileNetV2): Welcher Ausschnitt derselben Stelle ist der beste? Gelernt aus Noten von Menschen
 * - PP-OCRv5 (mobile, zwei Netze): Wo steht Schrift, und lässt sie sich lesen?
 * - Depth Anything V2 (small): Was ist nah, was ist fern?
 */
class Models(private val files: ModelFiles, private val threads: Int = 4) : AutoCloseable {
    private val body = lazy { BodyFinder(files, threads) }

    /** Die größte Person im Bild, sauber freigestellt; siehe [cutOut]. Das Netz wird nur dafür geladen. */
    internal fun person(img: RgbImage) = cutOut(files, img, threads)

    /** Blickrichtung der Person in [box], siehe [Body.gaze]. */
    fun gaze(img: RgbImage, box: Frame): Int = body.value.at(img, box)?.gaze ?: 0

    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) }

    /** Für Netze, die viele kleine Ausschnitte nacheinander ansehen: jeder Ausschnitt auf einem Kern, dafür [threads] gleichzeitig. Ein Drittel schneller als umgekehrt. */
    private val single = OrtSession.SessionOptions().apply { setIntraOpNumThreads(1) }

    /** Eigene Helfer: So rechnen nie mehr als [threads] Ausschnitte gleichzeitig, und der Speicher bleibt klein. */
    private val pool = ForkJoinPool(threads)

    // Eins nach dem anderen laden, damit nie alle Dateien gleichzeitig im Speicher liegen
    private val spotter = env.createSession(files.read("spot.onnx"), options)
    private val saliency = env.createSession(files.read("u2netp.onnx"), options)
    private val detector = env.createSession(files.read("yolox.onnx"), single)
    private val segmenter = env.createSession(files.read("segment.onnx"), options)
    private val beauty = env.createSession(files.read("beauty.onnx"), single)
    private val taster = env.createSession(files.read("taste.onnx"), single)
    private val cropper = env.createSession(files.read("crop.onnx"), options)
    private val placer = env.createSession(files.read("place.onnx"), options)
    private val fitter = env.createSession(files.read("fit.onnx"), options)
    private val depth = env.createSession(files.read("depth.onnx"), options)
    private val writing = env.createSession(files.read("text.onnx"), options)
    private val reader = env.createSession(files.read("read.onnx"), single)
    private val positions = floats(files.read("beauty_pos.bin"))
    /** Für jeden Wert aus taste.onnx ein Gewicht, zuletzt der Versatz. */
    private val likes = floats(files.read("taste.bin"))

    /** Woran taste.onnx ein Feuerwerk erkennt: zuerst dessen Vektor, dann 19 zum Vergleich, von der Laterne bis zur Spinne. Die Suche nach Dingen hält Raketen sonst für Spinnen und Brunnen. */
    private val sparks = floats(files.read("sparks.bin"))

    /** Ebenso für Zettel: [NOTES] Vektoren für Blatt, Kassenzettel, Tafel und Bildschirm, dann 32 für das, was sonst so fotografiert wird. */
    private val paper = floats(files.read("paper.bin"))
    /** Wie taste.onnx, aber weiter geübt an 8600 neuen Fotos: Wo ist das Motiv ganz, wo angeschnitten, was ist nur ein Stück vom Bild? */
    private val viewer = env.createSession(files.read("eye.onnx"), single)

    /** Wonach gesucht wird: Beschreibung, deutscher Name, Motivart, Wert. Zeile n gehört zu Vektor n in words.bin. */
    private class Word(val name: String, val motif: Motif, val value: Float)
    private val words = Charsets.UTF_8.decode(files.read("words.txt")).toString().lines().filter { it.isNotBlank() }.map { l ->
        val (_, name, motif, value) = l.split('|')
        Word(name, if (motif.isEmpty()) Motif.OBJECT else Motif.valueOf(motif), value.toFloat())
    }
    private val wordVectors = floats(files.read("words.bin"))

    private fun floats(b: ByteBuffer) = FloatArray(b.remaining() / 4).also { b.duplicate().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }

    private fun run(session: OrtSession, data: FloatArray, shape: LongArray): FloatArray =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape).use { input ->
            session.run(mapOf(session.inputNames.first() to input), setOf(session.outputNames.first())).use { res ->
                val buf = (res[0] as OnnxTensor).floatBuffer
                FloatArray(buf.remaining()).also { buf.get(it) }
            }
        }

    /** Aufmerksamkeits-Karte 320×320 (0..1). */
    fun saliency(img: RgbImage): FloatArray {
        val n = SALIENCY_SIZE
        return run(saliency, planes(img.resample(Frame.FULL, n, n)), longArrayOf(1, 3, n.toLong(), n.toLong()))
    }

    /**
     * Wo Schrift steht: Schilder, Ladennamen, Banner. Je Zeile ein Kasten. Zäune, Fensterreihen und Schnörkel sehen für das
     * erste Netz auch wie Schrift aus, darum zählt nur, was das zweite lesen kann.
     */
    fun writing(img: RgbImage): List<Frame> {
        // Beide Seiten müssen durch 32 teilbar sein
        val w = TEXT_SIZE
        val h = (w.toFloat() * img.height / img.width / 32).roundToInt() * 32
        val small = img.resample(Frame.FULL, w, h)
        val data = FloatArray(3 * w * h)
        for (i in 0 until w * h) for (c in 0..2) data[c * w * h + i] = ((small.pixels[i] shr (8 * c) and 255) / 255f - MEAN[c]) / STD[c] // BGR
        val found = lines(run(writing, data, longArrayOf(1, 3, h.toLong(), w.toLong())), w, h)
            .filter { it.height * img.height >= 12 && it.width * img.width >= it.height * img.height }.sortedByDescending { it.area }.take(24)
        val clear = parallel(found.size) { legible(img, found[it]) }
        return found.filterIndexed { i, _ -> clear[i] >= LEGIBLE }
    }

    /** Wie sicher sich in [box] etwas lesen lässt, 0..1. Welches Wort dort steht, ist egal. */
    private fun legible(img: RgbImage, box: Frame): Float {
        val h = 48
        val w = (h * (box.width * img.width) / (box.height * img.height) / 8).roundToInt().coerceIn(6, 80) * 8
        val small = img.resample(box, w, h)
        val data = FloatArray(3 * w * h)
        for (i in 0 until w * h) for (c in 0..2) data[c * w * h + i] = (small.pixels[i] shr (8 * c) and 255) / 127.5f - 1 // BGR
        val out = run(reader, data, longArrayOf(1, 3, h.toLong(), w.toLong()))
        // Je Spalte die Wahrscheinlichkeit für jedes Zeichen, 0 = keins; dasselbe Zeichen mehrmals hintereinander ist eins
        var sum = 0f
        var n = 0
        var last = 0
        for (o in 0 until out.size step CHARACTERS) {
            var best = 0
            for (k in 1 until CHARACTERS) if (out[o + k] > out[o + best]) best = k
            if (best != 0 && best != last) { sum += out[o + best]; n++ }
            last = best
        }
        return if (n < 2) 0f else sum / n
    }

    /** Klasse je Feld (ADE20K, 0..149) in einem Raster von 128×128 über das ganze Bild. */
    fun segment(img: RgbImage): IntArray {
        val n = 512
        val out = run(segmenter, planes(img.resample(Frame.FULL, n, n)), longArrayOf(1, 3, n.toLong(), n.toLong()))
        return IntArray(out.size) { out[it].toInt() }
    }

    /**
     * Schönes und Alltagskram im Bild, jedes mit Namen und Wert. Ist auf den ersten Blick nichts wirklich Schönes dabei,
     * folgt ein zweiter aus der Nähe: Eine Kerze auf dem Küchentisch ist im ganzen Bild oft zu klein.
     * [quick]: Ein Blick genügt.
     */
    fun spot(img: RgbImage, quick: Boolean = false): Spotted {
        var sense: FloatArray? = null
        val found = spotOnce(img) { sense = it }.toMutableList()
        val s = sense!!
        if (quick || found.any { it.score * it.value > 0.28f }) return Spotted(distinct(found), s)
        // Drei überlappende Streifen, fast quadratisch: im Vergleich die beste Ausbeute für die wenigste Zeit
        for (n in 0..2) {
            val tile = Frame(0.05f, n * 0.2f, 0.9f, 0.6f)
            for (d in spotOnce(img.resample(tile, SPOT_SIZE, SPOT_SIZE))) {
                val b = d.box
                val cut = b.left < 0.01f || b.right > 0.99f || (b.top < 0.01f && n > 0) || (b.bottom > 0.99f && n < 2)
                // Alltagskram kennt schon der erste Blick, im Ausschnitt wird er leicht verwechselt
                if (!cut && d.value > 0f && d.score > 0.12f) found += d.copy(score = d.score * 0.95f, box = Frame(tile.left + b.left * tile.width, tile.top + b.top * tile.height, b.width * tile.width, b.height * tile.height))
            }
        }
        return Spotted(distinct(found), s)
    }

    /** Was OWL-ViT erkennt, und [sense]: was es an jeder von 24 × 24 Stellen des Bildes innen sieht, je [SENSE] Werte. Daraus macht [place] Noten. */
    class Spotted(val found: List<Detection>, val sense: FloatArray)

    /**
     * Wie gut sitzt jeder Ausschnitt im ganzen Bild? Das Netz sieht auch, was gleich hinter dem Rand weitergeht, also ob etwas zerschnitten wird
     * oder ob nebenan das Bessere liegt. Vergleichbar nur innerhalb eines Bildes.
     */
    fun place(sense: FloatArray, frames: List<Frame>): FloatArray = seated(placer, sense, frames)

    /** Dasselbe für feine Unterschiede: Welche von vielen Fassungen fast desselben Ausschnitts sitzt am besten? */
    fun fit(sense: FloatArray, frames: List<Frame>): FloatArray = seated(fitter, sense, frames)

    private fun seated(net: OrtSession, sense: FloatArray, frames: List<Frame>): FloatArray {
        if (frames.isEmpty()) return FloatArray(0)
        val boxes = FloatArray(frames.size * 4)
        frames.forEachIndexed { i, f -> boxes[i * 4] = f.left; boxes[i * 4 + 1] = f.top; boxes[i * 4 + 2] = f.width; boxes[i * 4 + 3] = f.height }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(sense), longArrayOf(1, (sense.size / SENSE).toLong(), SENSE.toLong())).use { map ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(boxes), longArrayOf(frames.size.toLong(), 4)).use { b ->
                net.run(mapOf("map" to map, "frames" to b)).use { r ->
                    val buf = (r[0] as OnnxTensor).floatBuffer
                    return FloatArray(buf.remaining()).also { buf.get(it) }
                }
            }
        }
    }

    private fun spotOnce(img: RgbImage, sense: ((FloatArray) -> Unit)? = null): List<Detection> {
        val n = SPOT_SIZE
        val small = img.resample(Frame.FULL, n, n)
        val data = FloatArray(3 * n * n)
        for (i in small.pixels.indices) for (c in 0..2) data[c * n * n + i] = ((small.pixels[i] shr (16 - 8 * c) and 255) / 255f - SPOT_MEAN[c]) / SPOT_STD[c]
        val found = mutableListOf<Detection>()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, n.toLong(), n.toLong())).use { image ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(wordVectors), longArrayOf(words.size.toLong(), (wordVectors.size / words.size).toLong())).use { w ->
                spotter.run(mapOf("image" to image, "words" to w), setOfNotNull("boxes", "scores", "sense".takeIf { sense != null })).use { r ->
                    if (sense != null) (r["sense"].get() as OnnxTensor).floatBuffer.let { b -> sense(FloatArray(b.remaining()).also { b.get(it) }) }
                    val boxes = (r["boxes"].get() as OnnxTensor).floatBuffer
                    val scores = (r["scores"].get() as OnnxTensor).floatBuffer
                    for (i in 0 until boxes.remaining() / 4) {
                        var best = 0
                        for (k in words.indices) if (scores[i * words.size + k] > scores[i * words.size + best]) best = k
                        val score = scores[i * words.size + best]
                        if (score < 0.07f) continue
                        val l = (boxes[i * 4] - boxes[i * 4 + 2] / 2).coerceIn(0f, 1f)
                        val t = (boxes[i * 4 + 1] - boxes[i * 4 + 3] / 2).coerceIn(0f, 1f)
                        val right = (boxes[i * 4] + boxes[i * 4 + 2] / 2).coerceIn(0f, 1f)
                        val b = (boxes[i * 4 + 1] + boxes[i * 4 + 3] / 2).coerceIn(0f, 1f)
                        if (right - l > 0.02f && b - t > 0.02f) found += words[best].let { Detection(it.motif, score, Frame(l, t, right - l, b - t), it.name.ifEmpty { null }, it.value) }
                    }
                }
            }
        }
        return found
    }

    /** Farbebenen R, G, B mit der üblichen ImageNet-Normierung. */
    private fun planes(img: RgbImage): FloatArray {
        val size = img.pixels.size
        val data = FloatArray(3 * size)
        for (i in 0 until size) for (c in 0..2) data[c * size + i] = normal(img.pixels[i], c)
        return data
    }

    private fun normal(p: Int, c: Int) = ((p shr (16 - 8 * c) and 255) / 255f - MEAN[c]) / STD[c]

    /** Der Teil [f] des Bilds, die lange Seite [side] Punkte groß. So geformt wie das Bild: Ein Querfoto wäre sonst schmal gestaucht. */
    private fun tile(img: RgbImage, f: Frame, side: Int): RgbImage {
        val k = side.toFloat() / maxOf(img.width, img.height)
        return img.resample(f, (k * img.width).roundToInt().coerceAtLeast(8), (k * img.height).roundToInt().coerceAtLeast(8))
    }

    /**
     * Einmal das ganze Bild und dann neun Ausschnitte: so findet die App auch Kleines und Entferntes. [quick]: kein dritter Blick aus
     * nächster Nähe, wenn bis dahin nichts Deutliches dabei war.
     */
    fun detect(img: RgbImage, quick: Boolean = false): List<Detection> {
        val found = mutableListOf<Detection>()
        val tiles = List(9) { Frame(it % 3 * 0.25f, it / 3 * 0.25f, 0.5f, 0.5f) }
        val seen = parallel(10) { if (it == 0) detectOnce(img) else detectOnce(tile(img, tiles[it - 1], 832)) }
        found += seen[0]
        tiles.forEachIndexed { n, tile ->
            val tx = n % 3
            val ty = n / 3
            for (d in seen[n + 1]) {
                val b = d.box
                // An der Kachelkante Abgeschnittenes sieht eine Nachbarkachel besser
                val cut = (b.left < 0.01f && tx > 0) || (b.right > 0.99f && tx < 2) || (b.top < 0.01f && ty > 0) || (b.bottom > 0.99f && ty < 2)
                if (cut || d.score < 0.5f) continue
                found += d.copy(score = d.score * 0.95f, box = Frame(tile.left + b.left / 2, tile.top + b.top / 2, b.width / 2, b.height / 2))
            }
        }
        // Nichts Deutliches dabei: noch genauer hinsehen, vielleicht versteckt sich hinten etwas
        if (quick || found.any { it.score > 0.5f && it.box.area > 0.015f }) return distinct(found)
        val hints = mutableListOf<Detection>()
        val small = List(16) { Frame(it % 4 * 0.24f, it / 4 * 0.24f, 0.28f, 0.28f) }
        val close = parallel(small.size) { detectOnce(tile(img, small[it], 416)) }
        small.forEachIndexed { n, tile ->
            val tx = n % 4
            val ty = n / 4
            for (d in close[n]) {
                val b = d.box
                val cut = (b.left < 0.01f && tx > 0) || (b.right > 0.99f && tx < 3) || (b.top < 0.01f && ty > 0) || (b.bottom > 0.99f && ty < 3)
                val there = d.copy(score = d.score * 0.9f, box = Frame(tile.left + b.left * 0.28f, tile.top + b.top * 0.28f, b.width * 0.28f, b.height * 0.28f))
                // Auch Angeschnittenes ist ein Hinweis: Beim zweiten Blick liegt es in der Mitte
                if (!cut && d.score >= 0.6f) found += there else if (d.motif in HIDING) hints += there
            }
        }
        // Halb verdeckt, etwa ein Auto hinter Blättern: nur ein Verdacht. Zwei verschiedene Netze müssen es aus der Nähe bestätigen
        for (h in distinct(hints).filter { h -> found.none { it.box.overlap(h.box) > 0.2f } }.take(3)) confirm(img, h)?.let { found += it }
        return distinct(found)
    }

    /** Ein einziger Blick aufs ganze Bild: findet nur, was groß genug ist, dafür schnell genug für viele Bilder eines Videos. */
    fun spy(img: RgbImage): List<Detection> = distinct(detectOnce(img))

    /**
     * Büsche und Felsen sehen für das eine Netz oft wie Tiere aus, Kiesel wie Essen. Weiß die Wortsuche ([words]) von keinem,
     * schaut sie noch einmal aus der Nähe hin. Sieht sie auch dann nichts, war da nichts.
     */
    fun believe(img: RgbImage, found: List<Detection>, words: List<Detection>): List<Detection> {
        val doubted = found.filter { it.motif in DOUBTED && words.none { w -> w.motif == it.motif } }
        // Jede Art für sich: Falsches Essen sagt nichts über den Vogel daneben. Die größten vier zeigen genug, ist keins davon echt, sind es die kleineren auch nicht
        val real = doubted.groupBy { it.motif }.filterValues { all -> all.sortedByDescending { it.box.area }.take(4).any { d ->
            floatArrayOf(1.6f, 3f).any { k ->
                val f = Frame.centered(d.box.centerX, d.box.centerY, (k * maxOf(d.box.width, d.box.height)).coerceIn(0.12f, 1f))
                spotOnce(img.resample(f, SPOT_SIZE, SPOT_SIZE)).any { w ->
                    w.motif == d.motif && w.score >= BELIEVE && abs(f.left + w.box.centerX * f.width - d.box.centerX) < 0.3f * f.width && abs(f.top + w.box.centerY * f.height - d.box.centerY) < 0.3f * f.height
                }
            }
        } }.keys
        // Ist eines echt, sind es die anderen daneben wohl auch: eine Herde
        return found.filter { it !in doubted || it.motif in real }
    }

    /**
     * Wirklich ein Mensch oder Tier? Eine Knospe sieht von Weitem wie eine Biene aus, eine Palme wie ein Mensch. Dreimal
     * vergrößert noch mal hinsehen, zweimal muss es stimmen. Was der Erkenner nicht kennt, etwa Spinnen, braucht einen Namen
     * und muss deutlich sein.
     */
    fun alive(img: RgbImage, s: Subject): Boolean {
        if (s.strength >= if (s.name != null) 0.6f else 0.8f) return true
        val looks = floatArrayOf(1.3f, 2f, 3f).map { k -> Frame.centered(s.box.centerX, s.box.centerY, (k * maxOf(s.box.width, s.box.height)).coerceIn(0.08f, 1f)) }
        val seen = parallel(looks.size) { detectOnce(tile(img, looks[it], 416)) }
        return looks.indices.count { i ->
            val f = looks[i]
            seen[i].any { d ->
                (d.motif == Motif.PERSON || d.motif == Motif.ANIMAL) && d.score >= ALIVE &&
                    abs(f.left + d.box.centerX * f.width - s.box.centerX) < 0.3f * f.width && abs(f.top + d.box.centerY * f.height - s.box.centerY) < 0.3f * f.height
            }
        } >= 2
    }

    private fun confirm(img: RgbImage, h: Detection): Detection? {
        fun near(k: Float) = Frame.centered(h.box.centerX, h.box.centerY, (k * maxOf(h.box.width, h.box.height)).coerceIn(0.12f, 0.4f))
        fun place(f: Frame, b: Frame) = Frame(f.left + b.left * f.width, f.top + b.top * f.height, b.width * f.width, b.height * f.height)
        fun fits(f: Frame, d: Detection) = d.motif == h.motif && place(f, d.box).let { abs(it.centerX - h.box.centerX) < 0.25f * f.width && abs(it.centerY - h.box.centerY) < 0.25f * f.height }
        // Schon ein etwas anderer Abstand ändert viel, darum drei Versuche
        val seen = floatArrayOf(2.7f, 3f, 3.4f).map(::near).flatMap { f ->
            detectOnce(tile(img, f, 416)).filter { it.score > 0.5f && fits(f, it) }.map { it.copy(score = 0.65f, box = place(f, it.box)) to it.score }
        }.maxByOrNull { it.second }?.first ?: return null
        val f = near(3f)
        return seen.takeIf { spotOnce(img.resample(f, SPOT_SIZE, SPOT_SIZE)).any { it.score > 0.2f && fits(f, it) } }
    }

    private fun distinct(all: List<Detection>): List<Detection> {
        val kept = mutableListOf<Detection>()
        all.sortedByDescending { it.score }.forEach { d -> if (kept.none { it.box.overlap(d.box) > 0.45f }) kept += d }
        return kept
    }

    private fun detectOnce(img: RgbImage): List<Detection> {
        val n = 416
        val scale = minOf(n.toFloat() / img.width, n.toFloat() / img.height)
        val w = (img.width * scale).toInt()
        val h = (img.height * scale).toInt()
        val small = img.resample(Frame.FULL, w, h)
        val data = FloatArray(3 * n * n) { 114f }
        for (y in 0 until h) for (x in 0 until w) {
            val p = small.pixels[y * w + x]
            for (c in 0..2) data[c * n * n + y * n + x] = (p shr (8 * c) and 255).toFloat() // BGR
        }
        val out = run(detector, data, longArrayOf(1, 3, n.toLong(), n.toLong()))
        val found = mutableListOf<Detection>()
        var row = 0
        for (stride in intArrayOf(8, 16, 32)) {
            val cells = n / stride
            for (gy in 0 until cells) for (gx in 0 until cells) {
                val o = row++ * 85
                val obj = out[o + 4]
                if (obj < 0.2f) continue
                var best = 0
                for (c in 1 until 80) if (out[o + 5 + c] > out[o + 5 + best]) best = c
                val score = obj * out[o + 5 + best]
                if (score < 0.35f) continue
                val motif = when (best) {
                    0 -> Motif.PERSON
                    in 14..23 -> if (score < 0.55f) continue else Motif.ANIMAL // Felsen sind keine Bären
                    1, 2, 3, 4, 5, 6, 7 -> Motif.VEHICLE
                    33 -> Motif.DECOR
                    8 -> Motif.BOAT
                    in 46..55 -> Motif.FOOD
                    10, 13, 24, 25, 32, in 36..38, 39, 40, 41, 56, 58, 73, 74, 75, 77 -> Motif.OBJECT
                    else -> continue
                }
                val cx = (out[o] + gx) * stride
                val cy = (out[o + 1] + gy) * stride
                val bw = exp(out[o + 2]) * stride
                val bh = exp(out[o + 3]) * stride
                val l = ((cx - bw / 2) / w).coerceIn(0f, 1f)
                val t = ((cy - bh / 2) / h).coerceIn(0f, 1f)
                val r = ((cx + bw / 2) / w).coerceIn(0f, 1f)
                val b = ((cy + bh / 2) / h).coerceIn(0f, 1f)
                if (r - l > 0.01f && b - t > 0.01f) found += Detection(motif, score, Frame(l, t, r - l, b - t), when (best) { 4 -> "Flugzeug"; 33 -> "Drachen"; else -> null })
            }
        }
        return distinct(found)
    }

    /** Note für die Gestaltung eines Ausschnitts, etwa 0,3 (schwach) bis 0,9 (stark). */
    fun beauty(img: RgbImage, frame: Frame): Float = beauty(img, listOf(frame))[0]

    /** Dasselbe für mehrere Ausschnitte. Vier auf einmal sind ein Drittel schneller als einzeln. */
    fun beauty(img: RgbImage, frames: List<Frame>): FloatArray = each(frames) { beautyOf(img, it) }

    /**
     * Jeden Ausschnitt für sich benoten, mehrere gleichzeitig. Im Paket wären die Noten verrauscht:
     * Die auf 8 Bit verkleinerten Netze runden je Paket anders, eine Note hinge dann davon ab, was sonst noch im Paket liegt.
     */
    private fun each(frames: List<Frame>, mark: (Frame) -> Float): FloatArray {
        val marks = parallel(frames.size) { mark(frames[it]) }
        return FloatArray(marks.size) { marks[it] }
    }

    private fun <T : Any> parallel(n: Int, job: (Int) -> T): List<T> {
        val out = arrayOfNulls<Any>(n)
        pool.submit { IntStream.range(0, n).parallel().forEach { out[it] = job(it) } }.get()
        @Suppress("UNCHECKED_CAST")
        return out.map { it as T }
    }

    private fun beautyOf(img: RgbImage, frame: Frame): Float {
        val p = PATCH
        val tokens = 1 + GRID_W * GRID_H
        // Das Bild in Kacheln zerlegt; Kachel 0 ist ein leerer Platzhalter
        val data = FloatArray(tokens * 3 * p * p)
        val small = img.resample(frame, GRID_W * p, GRID_H * p)
        for (i in small.pixels.indices) {
            val x = i % small.width
            val y = i / small.width
            val token = 1 + (y / p) * GRID_W + x / p
            val inTile = (y % p) * p + x % p
            for (c in 0..2) data[(token * 3 + c) * p * p + inTile] = normal(small.pixels[i], c)
        }
        val n = tokens.toLong()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, n, 3, p.toLong(), p.toLong())).use { patches ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(positions), longArrayOf(1, n, positions.size / n)).use { pos ->
                OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(tokens)), longArrayOf(1, n)).use { scale ->
                    beauty.run(mapOf("patches" to patches, "pos_embed" to pos, "scale_ids" to scale), setOf("score")).use { r ->
                        return (r[0] as OnnxTensor).floatBuffer.get(0)
                    }
                }
            }
        }
    }

    /** Wie gern man diese Ausschnitte posten würde, ein Punkt = eine Schulnote (0..4); 0 = so gut wie ein üblicher Vorschlag. */
    fun taste(img: RgbImage, frames: List<Frame>): FloatArray = impressions(img, frames).let { all -> FloatArray(all.size) { all[it].taste } }

    /** Geschmack und Eindruck jedes Ausschnitts in einem Rutsch. */
    internal fun impressions(img: RgbImage, frames: List<Frame>): List<Impression> = parallel(frames.size) { impression(img, frames[it]) }

    /**
     * Welchen dieser Ausschnitte würde man in DIESEM Bild nehmen? Höher ist besser, vergleichbar nur innerhalb eines Bildes.
     * Im Netz stecken über 10.000 benotete Muster: Je ähnlicher ein Ausschnitt einem guten ist, desto höher die Note, bei einem schlechten umgekehrt.
     */
    fun eye(img: RgbImage, frames: List<Frame>, mirrored: Boolean = false): FloatArray = each(frames) { look(viewer, img, it, mirrored)[0] }

    /**
     * Wie [eye], aber jeder Ausschnitt einmal richtig herum und einmal gespiegelt angesehen und gemittelt: Gut bleibt gut, egal wie herum.
     * An 1355 benoteten Szenen wählt es damit öfter besser als schlechter (111 zu 78). Doppelt so teuer, darum nur für die letzten.
     */
    fun eyeTwice(img: RgbImage, frames: List<Frame>): FloatArray = eye(img, frames).let { a -> eye(img, frames, true).let { b -> FloatArray(a.size) { (a[it] + b[it]) / 2 } } }

    /**
     * Noch ruhiger als [eyeTwice]: dazu einmal etwas weiter und einmal etwas enger, beides richtig herum und gespiegelt. Ein guter Ausschnitt bleibt gut, wenn er ein wenig wackelt.
     * [first] sind die Noten aus [eye], die es schon gibt. Gemessen an 1985 Szenen, siehe README 6.2.
     */
    fun eyeSteady(img: RgbImage, frames: List<Frame>, first: FloatArray): FloatArray {
        val near = frames.flatMap { f -> NUDGES.map(f::scaled) }
        val turned = eye(img, frames + near, mirrored = true)
        val plain = eye(img, near)
        val n = NUDGES.size
        return FloatArray(frames.size) { i ->
            var sum = first[i] + turned[i]
            for (k in i * n until (i + 1) * n) sum += NUDGE * (plain[k] + turned[frames.size + k])
            sum / (2 + 2 * n * NUDGE)
        }
    }

    /** Ein Ausschnitt durch eines der beiden CLIP-Netze: [taster] gibt 512 Werte (Länge 1), [viewer] die fertige Note. */
    private fun look(net: OrtSession, img: RgbImage, frame: Frame, mirrored: Boolean = false): FloatArray {
        val size = TASTE_W * TASTE_H
        val data = FloatArray(3 * size)
        val small = img.resample(frame, TASTE_W, TASTE_H)
        for (i in 0 until size) for (c in 0..2) data[c * size + if (mirrored) i - i % TASTE_W + TASTE_W - 1 - i % TASTE_W else i] = ((small.pixels[i] shr (16 - 8 * c) and 255) / 255f - SPOT_MEAN[c]) / SPOT_STD[c]
        return run(net, data, longArrayOf(1, 3, TASTE_H.toLong(), TASTE_W.toLong()))
    }

    private fun impression(img: RgbImage, frame: Frame): Impression {
        val out = look(taster, img, frame)
        var sum = likes[out.size]
        for (i in out.indices) sum += likes[i] * out[i]
        fun near(to: FloatArray) = FloatArray(to.size / out.size) { k -> var t = 0f; for (i in out.indices) t += to[k * out.size + i] * out[i]; t }
        val fire = near(sparks)
        val notes = near(paper)
        val length = sqrt(out.fold(0f) { a, v -> a + v * v })
        return Impression(sum, out, fire[0] - fire.drop(1).max() > SPARKS * length, notes.take(NOTES).max() - notes.drop(NOTES).max() > PAPER * length)
    }

    /**
     * Noten für viele Ausschnitte derselben Stelle auf einmal, etwa 1 bis 5. Vergleichbar nur innerhalb eines Aufrufs.
     * Das Netz sieht [window] und kennt nur Ausschnitte, die davon ein gutes Stück füllen.
     */
    fun crops(img: RgbImage, window: Frame, frames: List<Frame>): FloatArray {
        val pw = window.width * img.width
        val ph = window.height * img.height
        val k = CROP_SIZE / minOf(pw, ph)
        val w = maxOf(1, Math.round(pw * k / 32)) * 32
        val h = maxOf(1, Math.round(ph * k / 32)) * 32
        val boxes = FloatArray(frames.size * 4)
        frames.forEachIndexed { i, f ->
            boxes[i * 4] = (f.left - window.left) / window.width * w
            boxes[i * 4 + 1] = (f.top - window.top) / window.height * h
            boxes[i * 4 + 2] = (f.right - window.left) / window.width * w
            boxes[i * 4 + 3] = (f.bottom - window.top) / window.height * h
        }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(planes(img.resample(window, w, h))), longArrayOf(1, 3, h.toLong(), w.toLong())).use { image ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(boxes), longArrayOf(frames.size.toLong(), 4)).use { b ->
                cropper.run(mapOf("image" to image, "boxes" to b)).use { r ->
                    val buf = (r[0] as OnnxTensor).floatBuffer
                    return FloatArray(buf.remaining()).also { buf.get(it) }
                }
            }
        }
    }

    /** Wie nah ist jede Stelle? 0 = am fernsten, 1 = am nächsten in diesem Bild; kurze Seite [DEPTH_SIZE] Punkte. */
    fun depth(img: RgbImage): Triple<Int, Int, FloatArray> {
        val k = DEPTH_SIZE.toFloat() / minOf(img.width, img.height)
        val w = maxOf(1, Math.round(img.width * k / PATCH)) * PATCH
        val h = maxOf(1, Math.round(img.height * k / PATCH)) * PATCH
        val v = run(depth, planes(img.resample(Frame.FULL, w, h)), longArrayOf(1, 3, h.toLong(), w.toLong()))
        // Einzelne Ausreißer sollen den Maßstab nicht bestimmen
        val sorted = v.sortedArray()
        val lo = sorted[v.size / 200]
        val span = maxOf(sorted[v.size - 1 - v.size / 200] - lo, 1e-3f)
        return Triple(w, h, FloatArray(v.size) { ((v[it] - lo) / span).coerceIn(0f, 1f) })
    }

    override fun close() {
        pool.shutdown()
        if (body.isInitialized()) body.value.close()
        writing.close()
        reader.close()
        depth.close()
        cropper.close()
        placer.close()
        viewer.close()
        fitter.close()
        taster.close()
        spotter.close()
        saliency.close()
        detector.close()
        segmenter.close()
        beauty.close()
    }

    companion object {
        const val TEXT_SIZE = 576

        /** So viele Werte hat OWL-ViT innen je Stelle. */
        const val SENSE = 768

        /** So viele Zeichen kennt read.onnx, dazu „kein Zeichen“ und Leerzeichen. */
        private const val CHARACTERS = 838

        /** So viel deutlicher als alles andere muss es nach Feuerwerk aussehen. An 35 Ausschnitten mit Feuerwerk und rund 190 anderen: 31 erkannt, kein Fehlalarm. */
        private const val SPARKS = 0.018f

        private const val NOTES = 4

        /** [eyeSteady]: so viel weiter und enger, und wie viel jeder dieser Blicke zählt. */
        private val NUDGES = listOf(1.05f, 0.95f)
        private const val NUDGE = 0.5f

        /** So viel deutlicher als alles andere muss es nach Zettel aussehen: 63 von 64 erkannt, von rund 900 gewöhnlichen Fotos keins verwechselt. */
        private const val PAPER = 0.015f

        /** Echte Schrift liegt meist über 0,77, Zäune und Fenster unter 0,7. */
        private const val LEGIBLE = 0.7f

        /** Zusammenhängende Flecken der Schriftkarte als Kästen. Das Netz markiert Schrift schmaler, als sie ist, darum etwas Rand dazu. */
        internal fun lines(map: FloatArray, w: Int, h: Int): List<Frame> {
            val seen = BooleanArray(w * h)
            val todo = IntArray(w * h)
            val out = mutableListOf<Frame>()
            for (start in map.indices) {
                if (seen[start] || map[start] <= 0.3f) continue
                var n = 1
                var next = 0
                var sum = 0f
                var left = w; var right = 0; var top = h; var bottom = 0
                todo[0] = start
                seen[start] = true
                fun visit(i: Int) { if (!seen[i] && map[i] > 0.3f) { seen[i] = true; todo[n++] = i } }
                while (next < n) {
                    val i = todo[next++]
                    val x = i % w
                    val y = i / w
                    sum += map[i]
                    left = minOf(left, x); right = maxOf(right, x + 1); top = minOf(top, y); bottom = maxOf(bottom, y + 1)
                    if (x > 0) visit(i - 1)
                    if (x < w - 1) visit(i + 1)
                    if (y > 0) visit(i - w)
                    if (y < h - 1) visit(i + w)
                }
                if (n < 12 || sum / n < 0.6f) continue
                val rim = 0.75f * n / (right - left + bottom - top)
                val l = maxOf(0f, (left - rim) / w); val t = maxOf(0f, (top - rim) / h)
                out += Frame(l, t, minOf(1f, (right + rim) / w) - l, minOf(1f, (bottom + rim) / h) - t)
            }
            return out
        }

        const val SALIENCY_SIZE = 320
        const val SEGMENT_SIZE = 128
        /** Lohnt sich auch weit weg und halb versteckt. */
        /** Darin irrt sich das Erkennungsnetz auf Gestrüpp und Geröll. */
        private val DOUBTED = setOf(Motif.ANIMAL, Motif.FOOD)
        const val ALIVE = 0.4f
        private const val BELIEVE = 0.1f
        private val HIDING = setOf(Motif.PERSON, Motif.ANIMAL, Motif.VEHICLE, Motif.BOAT)
        const val DEPTH_SIZE = 252
        private const val SPOT_SIZE = 768
        private const val CROP_SIZE = 256f
        private const val TASTE_W = 192
        private const val TASTE_H = 256
        private const val PATCH = 14
        private const val GRID_W = 18
        private const val GRID_H = 24
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
        private val SPOT_MEAN = floatArrayOf(0.4815f, 0.4578f, 0.4082f)
        private val SPOT_STD = floatArrayOf(0.2686f, 0.2613f, 0.2758f)
    }
}
