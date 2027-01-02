package app.blickwinkel.composer

import java.util.concurrent.FutureTask
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Umgebung statt eines bestimmten Motivs. */
internal val SCENERY = setOf(Motif.SUNSET, Motif.HORIZON, Motif.DETAIL, Motif.TREE, Motif.BRIDGE, Motif.BUILDING, Motif.LIGHT)

/**
 * [exposure]: empfohlene Belichtungskorrektur in Blendenstufen, damit helle Stellen nicht ausfressen.
 * [cutOff]: Das Hauptmotiv ragt aus dem Kamerabild – weiter rauszoomen und neu suchen lohnt sich.
 */
data class Suggestion(
    val frame: Frame,
    val score: Float,
    val motif: Motif,
    val exposure: Float = 0f,
    val cutOff: Boolean = false,
    /** Reine Gestaltungsnote der KI (0..1). */
    val beauty: Float = 0f,
    /** Person steht dunkel vor hellem Hintergrund. */
    val backlit: Boolean = false,
    /** Genauer Name des Motivs, z. B. „Adventskranz“. */
    val name: String? = null,
    /** Horizont und Linien, die ins Bild führen; Punkte bezogen auf [frame]. */
    val lines: List<Line> = emptyList(),
    /** Wo das Motiv im [frame] sitzt (0..1), falls es eins gibt. */
    val heart: Pair<Float, Float>? = null,
    /** Etwas Nahes am Rand rahmt das Motiv ein. */
    val framed: Boolean = false,
    /** Wie gern man es posten würde, siehe [Models.taste]: 0 = üblich, darunter eher nicht. */
    val taste: Float = 0f,
    /** Ein Fernblick, siehe [Composer.faraway]. */
    val far: Boolean = false,
    /** So groß ist das Motiv im Sucherbild, die längere Seite (0..1). */
    val size: Float = 0f,
    /** Danach entscheidet die Endrunde, siehe [Composer.ranks]. Nur innerhalb einer Suche vergleichbar, [score] gilt überall. */
    val rank: Float = score,
    /** Dasselbe enger gefasst und dasselbe mit mehr drumherum, falls die Endrunde etwas Brauchbares hatte. Sie selbst haben keine weiteren. */
    val closer: Suggestion? = null,
    val wider: Suggestion? = null,
) {
    /** Nur Stimmung oder Umgebung, kein bestimmtes Motiv: Aus der Nähe könnte sich noch etwas Neues zeigen. */
    val open get() = motif in SCENERY

    /** Würde man nicht posten: Weiterschwenken lohnt sich mehr. Bei Menschen, Tieren und Statuen erst, wenn es wirklich nichts ist. */
    val weak get() = taste < if (motif == Motif.PERSON || motif == Motif.ANIMAL || motif == Motif.STATUE) WEAK_LIFE else WEAK

    /** Das Motiv füllt den Sucher fast aus, etwa ein Tor oder ein Auto: Im normalen Blick bleibt kein Platz drumherum. */
    val tight get() = frame.width >= TIGHT_FRAME || size > TIGHT_SIZE

    /** Kein klares Motiv oder eins, das nicht mit etwas Luft ins Bild passt: Dann lohnt sich noch ein Blick durchs Ultraweit. */
    val wantsWide get() = cutOff || open || weak || tight

    /** Gewinnt dieser Vorschlag aus dem Ultraweit gegen [near] aus dem normalen Blick? Bei Gleichstand ja: Mehr Umgebung war im Blindvergleich fast immer schöner. */
    fun beats(near: Suggestion) = near.cutOff || taste > near.taste - WIDE_MARGIN

    private companion object {
        const val WIDE_MARGIN = 0.2f
        const val TIGHT_FRAME = 0.75f
        const val TIGHT_SIZE = 0.5f

        /** Knapp jeder sechste Vorschlag aus 315 Alltagsszenen liegt darunter; davon war jeder dritte schwach, darüber nur jeder dreißigste. */
        const val WEAK = -0.55f
        const val WEAK_LIFE = -1f
    }
}

/** Wonach gesucht wird, wenn man es der App sagt. [ALL]: was am besten aussieht, ob klein oder groß. */
enum class Wish {
    ALL, LIFE, DETAIL, WIDE;

    /** [zoom]: wie nah die Kamera schon dran ist. Bei 3x ist jeder Ausschnitt ein Detail. */
    internal fun fits(f: Frame, zoom: Float) = when (this) {
        DETAIL -> f.width <= NARROW * zoom
        WIDE -> f.width >= BROAD
        else -> true
    }

    internal fun fits(s: Subject) = this != LIFE || s.motif == Motif.PERSON || s.motif == Motif.ANIMAL

    private companion object {
        const val NARROW = 0.5f
        const val BROAD = 0.6f
    }
}

/**
 * Sucht den stärksten Ausschnitt in einer ganz normalen Alltagsszene.
 *
 * 1. Verstehen: Was ist im Bild (Statue, Auto, Haus, Baum, Himmel …), was fällt auf?
 * 2. Für jedes Motiv und für die ganze Szene Ausschnitte bilden und nach Fotoregeln vorsortieren
 * 3. Zwei KIs vergeben Noten: Ist es gut gestaltet, und würde man es posten? Sie entscheiden hauptsächlich
 */
/** [near]: wie nah es jemand mag, siehe [Habit]; 0 = keine Vorliebe. Gilt nur für die Suche durch die Kamera, in fertigen Fotos zählt allein der beste Fund. [flair]: welche Filter jemand nimmt. */
class Composer(private val models: Models, private val flair: () -> Flair = { Flair() }, private val near: () -> Float = { 0f }) {

    /** Was zu dieser Stimmung passt, das, was man selbst am liebsten nimmt, zuerst; siehe [Flair]. */
    private fun looks(mood: Mood, t: Traits) = flair().order(mood, looksFor(mood, t))

    /** Ergebnis einer Suche. [far] rechnet den Fernblick erst auf Wunsch: Er steht nie vorn, also muss niemand auf ihn warten. */
    class Search(val list: List<Suggestion>, /** false = nichts Gewünschtes im Bild, [list] zeigt das Übliche. */ val granted: Boolean, private val further: () -> Suggestion?) {
        fun far(): Suggestion? = if (list.isEmpty()) null else further()
    }

    /** [scenery] wird gerufen, sobald feststeht, dass kein bestimmtes Motiv im Bild ist, lange bevor die Vorschläge fertig sind. */
    fun search(img: RgbImage, maxZoom: Float = 6f, count: Int = 3, format: Format = Format.CLASSIC, wish: Wish = Wish.ALL, zoom: Float = 1f, scenery: () -> Unit = {}): Search =
        search(img, maxZoom, count, format, signs = true, wish, zoom, near(), scenery = scenery)

    private fun search(img: RgbImage, maxZoom: Float, count: Int, format: Format, signs: Boolean, wish: Wish = Wish.ALL, zoom: Float = 1f, reach: Float = 0f, quick: Boolean = false, good: (Suggestion) -> Boolean = { true }, scenery: () -> Unit = {}): Search {
        var further: () -> Suggestion? = { null }
        var granted = true
        val list = inLight(img) { clear, segments ->
            val scene = understand(clear, segments, signs, quick)
            if (scene.subjects.take(MAX_SUBJECTS).all { it.motif in SCENERY }) scenery()
            // Niemand da oder zu weit weg für ein Detail: dann eben das Übliche
            val usual = suggest(clear, scene, maxZoom, count, format, wish, zoom, reach, brief = quick, good = good).ifEmpty { granted = false; if (wish == Wish.ALL) emptyList() else suggest(clear, scene, maxZoom, count, format, reach = reach) }
            if (wish == Wish.ALL || wish == Wish.DETAIL) further = { inLight(img, clear, segments, listOfNotNull(faraway(clear, scene, maxZoom, format, usual))).firstOrNull() }
            usual
        }
        return Search(list, granted, further)
    }

    /**
     * Probe für den Selbsttest: ein gemaltes rotes Häuschen unter viel Himmel. [PROBED] kommt heraus, wenn das Handy die 8-Bit-Netze genau
     * rechnet; Prozessoren, die dabei überlaufen, nehmen einen viel weiteren Rahmen. Null = gar nichts gefunden. Eigene Vorlieben zählen hier nicht.
     */
    fun probe(): Frame? {
        val img = RgbImage(600, 800, IntArray(600 * 800) { i ->
            val x = i % 600
            val y = i / 600
            val noise = (x * 7919 + y * 104729) % 23
            when {
                y < 400 -> 0xFF3C78D2.toInt()
                x in 130..190 && y in 400..470 -> 0xFFE05030.toInt() - noise * 0x010101
                else -> 0xFF285028.toInt() + noise * 0x010101
            }
        })
        return search(img, 6f, 1, Format.CLASSIC, signs = true).list.firstOrNull()?.frame
    }

    /** Alles auf einmal; mit [far] steht der Fernblick an zweiter Stelle. */
    fun suggest(img: RgbImage, maxZoom: Float = 6f, count: Int = 3, format: Format = Format.CLASSIC, far: Boolean = false, scenery: () -> Unit = {}): List<Suggestion> {
        val s = search(img, maxZoom, count, format, scenery = scenery)
        return if (far) s.list.take(1) + listOfNotNull(s.far()) + s.list.drop(1) else s.list
    }

    /**
     * Fernblick: ein enger Ausschnitt aus der Weite, wie mit dem Teleobjektiv, etwa der beleuchtete Eingang hinten im Hof.
     * Die Endrunde von [suggest] hat dafür zu wenige Plätze und mag es lieber weit.
     *
     * Er ist immer der erste „andere Vorschlag“, nie der erste überhaupt: An 112 frischen Blicken war er ganz vorn
     * viermal besser und sechsmal schlechter, als zweiter an 33 anderen vierzehnmal besser und viermal schlechter.
     */
    private fun faraway(img: RgbImage, scene: Scene, maxZoom: Float, format: Format, shown: List<Suggestion>): Suggestion? {
        val all = FAR_SIZES.filter { it >= 0.99f / maxZoom }.flatMap { size ->
            val step = size * 0.4f
            val xs = generateSequence(0f) { it + step }.takeWhile { it <= 1f - size + 1e-4f }
            // Ganz oben ist meist nur Himmel, ganz unten der Boden vor den Füßen
            val ys = generateSequence(0.2f - size / 2) { it + step }.takeWhile { it + size / 2 <= 0.85f && it + size <= 1f }.filter { it >= 0f }
            ys.flatMap { y -> xs.map { x -> Frame(min(x, 1f - size), y, size, size) } }
        }.filter { f -> shown.none { it.frame.overlap(f) > FAR_OVERLAP } }
        if (all.isEmpty()) return null
        fun places(frames: List<Frame>) = scene.sense?.let { models.place(it, frames.map(format::crop)) } ?: FloatArray(frames.size)
        // Wo es sich lohnt, sieht das Orts-Netz am ganzen Bild. Die Regeln taugen dafür nicht: In der Nähe lagen sie öfter falsch als richtig
        val first = places(all)
        val some = all.indices.sortedByDescending { first[it] }.take(FAR_TASTED).map(all::get)
        fun worth(frames: List<Frame>): FloatArray {
            val eye = models.eyeTwice(img, frames.map(format::crop))
            val place = places(frames)
            return FloatArray(frames.size) { RANK_EYE * eye[it] + RANK_PLACE * place[it] }
        }
        val before = worth(some)
        fun candidates(frames: List<Frame>) = models.impressions(img, frames.map(format::crop)).mapIndexed { i, s -> Candidate(frames[i], null, rate(format.crop(frames[i]), scene, null), s) }
        // Was allein nicht trägt, scheidet hier schon aus, dann rückt das nächste nach
        val order = some.indices.sortedByDescending { before[it] }.take(2 * FAR_FINALISTS)
        val top = order.zip(candidates(order.map(some::get))).filter { it.second.taste >= FILLER }.take(FAR_FINALISTS)
        if (top.isEmpty()) return null
        val marks = models.beauty(img, top.map { format.crop(it.second.frame) })
        val i = top.indices.maxBy { before[top[it].first] + RANK_BEAUTY * marks[it] }
        var c = top[i].second
        var beauty = marks[i]
        // Das grobe Raster trifft selten genau. Nachrücken nur, wenn alle zusammen es danach schöner finden
        polish(img, scene, c.frame, null, maxZoom, format).let { f ->
            if (f == c.frame || shown.any { it.frame.overlap(f) > FAR_OVERLAP }) return@let
            val mark = models.beauty(img, listOf(format.crop(f))).first()
            if (worth(listOf(f)).first() - before[top[i].first] + RANK_BEAUTY * (mark - beauty) > 0f) {
                val moved = candidates(listOf(f)).first()
                if (moved.taste >= FILLER) {
                    c = moved
                    beauty = mark
                }
            }
        }
        // Einen halben Schmetterling zurechtrücken, wenn das ganze Tier nicht deutlich schwächer aussieht
        sliced(format.crop(c.frame), scene)?.let { cut ->
            val f = around(c.frame, cut.box, format)
            if (shown.any { it.frame.overlap(f) > SAME_PLACE }) return@let
            val whole = candidates(listOf(f)).first()
            val mark = models.beauty(img, listOf(format.crop(f))).first()
            if (TASTE_WEIGHT * (whole.taste - c.taste) + BEAUTY_WEIGHT * (mark - beauty) > -SLICED) {
                c = whole
                beauty = mark
            }
        }
        if (c.taste < FILLER) return null
        crowned(c.frame, scene, format)?.let { f ->
            if (shown.any { it.frame.overlap(f) > SAME_PLACE } || crowned(f, scene, format) != null) return null
            c = Candidate(f, null, rate(format.crop(f), scene, null), c.impression)
        }
        // Ein zerschnittenes Wort: lieber so verschieben, dass man es lesen kann, sonst gar nicht
        if (torn(format.crop(c.frame), scene.writing) >= TEAR) {
            val f = readable(c.frame, scene.writing, format)
            // Ein langes Banner passt nur in ein weites Bild, und das ist kein Fernblick mehr
            if (f.width > FAR_WIDEST || torn(format.crop(f), scene.writing) >= TEAR || crowned(f, scene, format) != null || shown.any { it.frame.overlap(f) > SAME_PLACE }) return null
            c = candidates(listOf(f)).first()
            if (c.taste < FILLER) return null
            beauty = models.beauty(img, listOf(format.crop(f))).first()
        }
        val cut = format.crop(c.frame)
        val subject = scene.subjects.firstOrNull { inside(cut, it.box) > 0.8f && it.box.area > 0.08f * cut.area }
        val sparks = c.impression!!.sparks && subject?.motif != Motif.PERSON
        val s = Suggestion(
            c.frame, BEAUTY_WEIGHT * (beauty + soft(c.frame)) + TASTE_WEIGHT * c.taste + RULE_WEIGHT * c.rule, if (sparks) Motif.LIGHT else subject?.motif ?: scene.motifOf(cut), scene.exposureFor(cut),
            subject?.cutOff ?: false, beauty, subject?.motif == Motif.PERSON && scene.backlit(subject.box), if (sparks) "Feuerwerk" else subject?.name, taste = c.taste, far = true,
        )
        return finished(img, scene, s, subject, format)
    }

    /** Sucht bei wenig Licht im aufgehellten Bild, siehe [RgbImage.lit]. Wie hell das Foto werden soll, entscheidet trotzdem das echte. */
    private fun inLight(img: RgbImage, search: (RgbImage, IntArray) -> List<Suggestion>): List<Suggestion> {
        val clear = img.lit()
        val segments = models.segment(clear)
        return inLight(img, clear, segments, search(clear, segments))
    }

    private fun inLight(img: RgbImage, clear: RgbImage, segments: IntArray, found: List<Suggestion>): List<Suggestion> {
        if (clear === img || found.isEmpty()) return found
        val real = plain(img, segments)
        // Aufgehellt sieht angeleuchteter Nachthimmel aus wie Abendrot
        fun truly(s: Suggestion): Suggestion =
            s.copy(exposure = real.exposureFor(s.frame), motif = if (s.motif == Motif.SUNSET) real.motifOf(s.frame) else s.motif, closer = s.closer?.let(::truly), wider = s.wider?.let(::truly))
        return found.map(::truly)
    }

    /** Nur Licht und Himmel, ohne Motive. */
    private fun plain(img: RgbImage, segments: IntArray) = Scene.analyse(img, FloatArray(Models.SALIENCY_SIZE * Models.SALIENCY_SIZE), segments, emptyList())

    /** [signs]: Schilder als Motiv. Nur für die Kamera: In der Galerie wären sonst Bildschirmfotos und Zettel lauter Schilder. */
    private fun understand(img: RgbImage, segments: IntArray = models.segment(img), signs: Boolean = false, quick: Boolean = false): Scene {
        // Die Erkennung läuft neben dem Rest her: Moderne Handys haben acht Kerne, ein Netz allein nutzt nur vier
        val detected = FutureTask { models.detect(img, quick) }
        thread(name = "Erkennung") { detected.run() }
        val rest = runCatching { Triple(models.spot(img, quick), models.saliency(img), models.depth(img)) }
        // Immer zu Ende warten, sonst könnten die Modelle geschlossen werden, während noch gerechnet wird
        val found = runCatching { detected.get() }.getOrElse { throw it.cause ?: it }
        val (spotted, saliency, depth) = rest.getOrThrow()
        val words = spotted.found
        val writing = lazy { models.writing(img) }
        val boards = if (signs) signs(writing.value, words, img.width.toFloat() / img.height) else emptyList()
        return Scene.analyse(img, saliency, segments, models.believe(img, found, words), words + boards).also { s ->
            s.look(depth)
            s.text = writing
            s.sense = spotted.sense
            s.subjects.take(MAX_SUBJECTS).filter { it.motif == Motif.PERSON && it.box.height > 0.08f }.forEach { it.gaze = models.gaze(img, it.box) }
        }
    }

    /**
     * Zweiter Blick: [img] ist schon herangezoomt. Aus der Nähe zeigt sich, was vorher nur ein Punkt war – ein Musiker
     * unter den Palmen, ein Reh am Waldrand. Null, wenn das Bild so bleiben soll, wie es ist.
     */
    fun closer(img: RgbImage, maxZoom: Float, format: Format = Format.CLASSIC): Suggestion? =
        inLight(img) { clear, segments -> listOfNotNull(closer(clear, understand(clear, segments), maxZoom, format)) }.firstOrNull()

    internal fun closer(img: RgbImage, scene: Scene, maxZoom: Float, format: Format): Suggestion? {
        if (maxZoom < MIN_ZOOM) return null
        // Nur für etwas Besonderes noch mal losschicken, nicht für eine Laterne oder etwas mehr Himmel
        fun found(s: Suggestion) = scene.subjects.take(MAX_SUBJECTS).filter { it.motif == s.motif && it.name == s.name && inside(s.frame, it.box) > 0.6f }.maxByOrNull { it.strength }?.takeIf { it.strength >= 0.3f && it.motif in CLOSER }
        if (scene.subjects.take(MAX_SUBJECTS).none { it.strength >= 0.3f && it.motif in CLOSER }) return null
        val now = TASTE_WEIGHT * models.taste(img, listOf(format.crop(Frame.FULL)))[0] + BEAUTY_WEIGHT * models.beauty(img, format.crop(Frame.FULL))
        fun good(s: Suggestion) = found(s)?.let { s.score > now + RULE_WEIGHT * rate(format.crop(Frame.FULL), scene, it) + CLOSER_GAIN } ?: false
        // Der Feinschliff kann den Rahmen noch verschieben, darum am Ende noch einmal nachsehen
        return suggest(img, scene, min(CLOSER_ZOOM, maxZoom), 1, format, good = ::good).firstOrNull()?.takeIf(::good)
    }

    /** [reach]: wie nah es jemand mag, siehe [Habit]. [good]: Was hier durchfällt, kommt nicht in die Auswahl und verdrängt dort auch nichts Ähnliches. */
    internal fun suggest(
        img: RgbImage, scene: Scene, maxZoom: Float, count: Int, format: Format = Format.CLASSIC, wish: Wish = Wish.ALL, zoom: Float = 1f, reach: Float = 0f, brief: Boolean = false, good: (Suggestion) -> Boolean = { true },
    ): List<Suggestion> {
        fun fits(f: Frame) = wish.fits(f, zoom)
        val chosen = mutableListOf<Candidate>()
        val sure = mutableListOf<Candidate>()
        fun look(some: List<Candidate>) = some.filter { it.eye == null }.groupBy { format.crop(it.frame) }.entries.toList().let { new -> models.eye(img, new.map { it.key }).forEachIndexed { i, mark -> new[i].value.forEach { it.eye = mark } } }
        // Vorrunde: Die Regeln lassen mehr Ausschnitte durch, als am Ende Platz haben, das Auge wählt davon aus. Es ist viel schneller als die Gestaltungs-KI.
        fun pick(groups: List<Pair<List<Candidate>, Int>>, maxOverlap: Float) {
            val heats = groups.map { (all, n) -> distinct(all.sortedByDescending { it.rule }, if (brief) n else n * HEAT, HEAT_OVERLAP) }
            look(heats.flatten())
            heats.forEachIndexed { g, heat ->
                val n = groups[g].second
                val some = distinct(heat.sortedByDescending { it.promise }, n, maxOverlap, chosen)
                chosen += some
                sure += some.take(SURE)
            }
        }
        val grid = grid(maxZoom).filter(::fits).toList()
        pick(scene.subjects.filter(wish::fits).take(MAX_SUBJECTS).filter { wish != Wish.LIFE || models.alive(img, it) }.mapIndexed { i, s ->
            (around(s.box, maxZoom).filter(::fits) + grid).map { Candidate(it, s, rate(format.crop(it), scene, s)) } to if (i == 0) 6 else 4
        }, 0.72f)
        // Feste Plätze für weit, mittel und nah: Die Regeln mögen Dichtes, sonst kämen in Szenen ohne klares Motiv nur starke Zooms in die Endrunde
        val open = grid.map { Candidate(it, null, rate(format.crop(it), scene, null)) }
        val left = CHOSEN - chosen.size
        val seats = left / SEATS
        if (wish != Wish.LIFE) pick(listOf(open.filter { it.frame.width >= WIDE } to seats, open.filter { it.frame.width >= MIDDLE && it.frame.width < WIDE } to seats, open to left - 2 * seats), 0.62f)
        // Endrunde: von jedem Motiv und jeder Entfernung die besten, dann der Reihe nach. Mehr Plätze ändern den Sieger fast nie, kosten aber viel Zeit
        val rest = (sure + chosen.sortedByDescending { it.promise }).distinct().take(max(FINALISTS, sure.size))
        val own = if (wish == Wish.ALL) placed(scene, maxZoom, format) else emptyList()
        look(own)
        val field = own + rest
        if (field.isEmpty()) return emptyList()
        // Die Gestaltungs-KI ist mit Abstand die langsamste und verschiebt nur noch wenig: Sie sieht nur, wer ohne sie vorn liegt
        val before = ranks(img, scene, format, field)
        fun liked(s: Suggestion) = s.rank - reach * ln(s.frame.width)
        val ranked = field.indices.sortedByDescending { before[it] - reach * ln(field[it].frame.width) }
        // Zuerst verschiedene, sonst fehlen nachher die weiteren Vorschläge
        val varied = mutableListOf<Int>()
        for (i in ranked) if (varied.none { field[it].frame.overlap(field[i].frame) > VARIED }) varied += i
        val last = if (brief) BRIEF_FINALISTS else FINALISTS
        val order = (varied.take(last / 2) + ranked).distinct().take(last)
        val finalists = order.map(field::get)
        // Wer es bis hierher schafft, wird noch mehrmals angesehen: gespiegelt, etwas weiter, etwas enger
        val worth = FloatArray(finalists.size) { before[order[it]] }
        if (!brief) models.eyeSteady(img, finalists.map { format.crop(it.frame) }, FloatArray(finalists.size) { finalists[it].eye!! }).forEachIndexed { i, mark ->
            worth[i] += RANK_EYE * (mark - finalists[i].eye!!)
            finalists[i].eye = mark
        }
        finalists.filter { it.impression == null }.let { some -> models.impressions(img, some.map { format.crop(it.frame) }).forEachIndexed { i, s -> some[i].impression = s } }
        // Steht etwas Schönes da, zählt ein gefälliger Ausschnitt vom Drumherum weniger. Nur für [Suggestion.score]: In der Endrunde machte so ein Abzug die Wahl schlechter
        val star = scene.subjects.firstOrNull()?.takeIf { it.name != null && wish == Wish.ALL }
        fun missed(s: Subject?) = if (star == null || s === star || (star.motif == Motif.TREE && s?.motif in CLOSER)) 0f else MISSED * max(0f, star.strength - (s?.strength ?: 0.3f))
        val marks = models.beauty(img, finalists.map { format.crop(it.frame) })
        val best = finalists.mapIndexed { i, c ->
            val beauty = marks[i]
            // Vor einem Feuerwerk darf jemand stehen, sonst ist es selbst das Motiv
            val sparks = c.impression!!.sparks && c.subject?.motif != Motif.PERSON
            Suggestion(
                c.frame, BEAUTY_WEIGHT * (beauty + soft(c.frame)) + TASTE_WEIGHT * c.taste + RULE_WEIGHT * c.rule - missed(c.subject),
                if (sparks) Motif.LIGHT else c.subject?.motif ?: scene.motifOf(c.frame), scene.exposureFor(c.frame), c.subject?.cutOff ?: false, beauty,
                c.subject?.motif == Motif.PERSON && scene.backlit(c.subject.box), if (sparks) "Feuerwerk" else c.subject?.name, taste = c.taste, rank = worth[i] + RANK_BEAUTY * beauty,
            ) to c.subject
        }.filter { good(it.first) }.sortedByDescending { liked(it.first) }.let { preferLife(it, format, ::liked) }

        // Weitere Vorschläge sollen wirklich etwas anderes zeigen, nicht dasselbe mit anderem Abstand
        val views = finalists.associate { it.frame to it.impression }
        val seen = mutableListOf<Impression>()
        val out = mutableListOf<Pair<Suggestion, Subject?>>()
        val rough = mutableListOf<Pair<Suggestion, Subject?>>()
        for (b in best) {
            if (out.any { same(it, b) }) continue
            // Dasselbe Feld ein Stück weiter links ist auch dasselbe Foto
            val impression = views[b.first.frame]
            if (seen.any { it.like(impression!!) > TWIN }) continue
            // Lieber nur ein guter Vorschlag als noch zwei mit kahlen Ästen oder leerem Himmel
            if (out.isNotEmpty() && nothing(b.second) && b.first.taste < FILLER) continue
            val fine = b.first.copy(frame = polish(img, scene, b.first.frame, b.second, maxZoom, format).takeIf(::fits) ?: b.first.frame) to b.second
            // Beim Feinschliff kann der Rahmen noch in einen anderen hineinrutschen
            val next = if (out.any { same(it, fine) }) b else fine
            val up = crowned(next.first.frame, scene, format)?.let { next.first.copy(frame = it) to next.second }
            // Lieber ein Vorschlag weniger als einer ohne Kopf; der erste bleibt in jedem Fall
            if (up != null && out.isNotEmpty() && (crowned(up.first.frame, scene, format) != null || out.any { same(it, up) })) continue
            val whole = (up ?: next).let { n ->
                if (out.isEmpty() || torn(format.crop(n.first.frame), scene.writing) < TEAR) return@let n
                val f = readable(n.first.frame, scene.writing, format)
                n.copy(first = n.first.copy(frame = f)).takeIf { fits(f) && torn(format.crop(f), scene.writing) < TEAR && crowned(f, scene, format) == null && out.none { o -> same(o, it) } }
            } ?: continue
            out += whole
            rough += b
            seen += impression!!
            if (out.size == count) break
        }
        val symmetry = Symmetry(img)
        for ((i, o) in out.toList().withIndex()) {
            val f = o.first.frame
            val g = symmetry.centered(f, format)?.takeIf { g ->
                val old = format.crop(f)
                val new = format.crop(g)
                // Am Rand wird der Rahmen etwas enger: Dabei darf dem Motiv nicht die Spitze fehlen
                val whole = scene.subjects.all { s -> inside(new, s.box) > inside(old, s.box) - (if (s === o.second) 0.01f else if (inside(old, s.box) > 0.97f && s.strength > 0.35f) 0.03f else 1f) }
                fits(g) && whole && g.width >= 1f / maxZoom && crowned(g, scene, format) == null && sliced(new, scene).let { it == null || it === sliced(old, scene) } &&
                    torn(new, scene.writing) <= max(torn(old, scene.writing), 0.02f) && halved(new, scene.people) <= max(halved(old, scene.people), 0.02f)
            } ?: continue
            val moved = o.copy(first = o.first.copy(frame = g))
            if (out.withIndex().none { (j, other) -> if (j < i) same(other, moved) else j > i && same(moved, other) }) out[i] = moved
        }
        return out.mapIndexed { i, (s, subject) ->
            // Der Vorschlag selbst vor dem Feinschliff ist nichts Neues
            if (brief) return@mapIndexed finished(img, scene, s, subject, format)
            fun other(size: ClosedFloatingPointRange<Float>) = best.firstOrNull { b ->
                val f = b.first.frame
                val c = format.crop(f)
                b !== rough[i] && f.width / s.frame.width in size && f.nested(s.frame) > WITHIN && fits(f) && crowned(f, scene, format) == null && torn(c, scene.writing) < TEAR && halved(c, scene.people) < TEAR
            }?.let { (o, about) -> finished(img, scene, o, about, format) }
            finished(img, scene, s, subject, format).copy(closer = other(0f..CLOSER_BY), wider = other(WIDER_BY..100f))
        }
    }

    /** Was vom fertigen Rahmen abhängt: Der Feinschliff kann den Abendhimmel noch herein- oder hinausgeschoben haben. */
    private fun finished(img: RgbImage, scene: Scene, s: Suggestion, subject: Subject?, format: Format): Suggestion {
        val f = s.frame
        return s.copy(
            exposure = scene.exposureFor(format.crop(f)),
            motif = if (subject == null && s.name == null) scene.motifOf(format.crop(f)) else s.motif,
            lines = Lines.guiding(Lines.find(img.resample(f, 192, 256))),
            heart = subject?.box?.let { ((it.centerX - f.left) / f.width).coerceIn(0f, 1f) to ((it.centerY - f.top) / f.height).coerceIn(0f, 1f) },
            framed = framed(format.crop(f), subject?.view) > 0.5f,
            size = subject?.box?.let { max(it.width, it.height) } ?: 0f,
        )
    }

    /**
     * Liegen „Vogel aus der Nähe“ und „schönes weites Bild“ fast gleichauf, entscheidet sonst der Zufall.
     * Dann lieber das Lebendige. Ist es im weiten Bild aber schon gut zu sehen, etwa ein Paar im Nebel unter Palmen,
     * bleibt es dabei: Die Stimmung drumherum macht das Foto.
     */
    private fun preferLife(all: List<Pair<Suggestion, Subject?>>, format: Format, liked: (Suggestion) -> Float): List<Pair<Suggestion, Subject?>> {
        val top = all.firstOrNull()?.takeIf { nothing(it.second) } ?: return all
        val life = all.firstOrNull { (s, subject) -> (s.motif in CLOSER && s.motif != Motif.VEHICLE || s.name in FLYING) && subject != null && s.beauty > LIFE_BEAUTY && subject.strength > 0.35f && liked(s) > liked(top.first) - if (seen(format.crop(top.first.frame), subject.box)) TIE_SEEN else TIE } ?: return all
        return listOf(life) + (all - life)
    }

    private fun seen(f: Frame, b: Frame) = inside(f, b) > 0.9f && max(b.width / f.width, b.height / f.height) > SEEN

    /** Schneidet [f] jemandem den Kopf ab, der im Bild ganz zu sehen war? Wer den Rahmen fast ausfüllt, ist eine Nahaufnahme, da darf das sein. */
    internal fun beheads(f: Frame, scene: Scene) = scene.subjects.any { s ->
        val b = s.box
        (s.motif == Motif.PERSON || s.motif == Motif.ANIMAL) && s.strength > 0.6f && b.top > 0.02f && b.height > 0.12f && min(b.right, f.right) - max(b.left, f.left) > 0.5f * b.width &&
            (f.top - b.top) / b.height in (if (b.width < 0.9f * f.width) 0.05f else 0.25f)..0.5f
    }

    /**
     * Fehlt jemandem, der groß im Rahmen steht, der Kopf? Dann [f] so weit nach oben geschoben, dass er mit etwas Luft darin ist, sonst null.
     * Kleine Leute am Rand zählen nicht: Da wurde das Bild durch das Verschieben schlechter.
     */
    internal fun crowned(f: Frame, scene: Scene, format: Format): Frame? {
        val c = format.crop(f)
        fun wide(b: Frame) = min(b.right, c.right) - max(b.left, c.left)
        fun high(b: Frame) = min(b.bottom, c.bottom) - max(b.top, c.top)
        // Nur wer am größten im Rahmen steht: Für den Kopf dahinter würde sonst vorn ein Gesicht angeschnitten
        val b = scene.people.filter { wide(it) > 0f && high(it) > 0f }.maxByOrNull { wide(it) * high(it) } ?: return null
        val missing = (c.top - b.top) / b.height
        // Bei einem engen Porträt darf etwas Haar fehlen
        if (b.top < 0.01f || missing !in (if (b.width < 0.9f * c.width) 0.04f else 0.15f)..0.7f || wide(b) < 0.5f * b.width || high(b) < 0.5f * c.height) return null
        return f.copy(top = max(0f, b.top - (c.top - f.top) - 0.08f * c.height))
    }

    /**
     * Was der Rahmen mitten durchschneidet, obwohl es ganz hineingepasst hätte, zum Beispiel ein halber Schmetterling.
     * Was dafür zu groß ist, etwa ein Schiff oder ein Zug, darf angeschnitten sein.
     */
    internal fun sliced(f: Frame, scene: Scene): Subject? = scene.subjects.firstOrNull { s ->
        if (s.motif !in WHOLE || s.strength < 0.35f || max(s.box.width, s.box.height) > 0.45f) return@firstOrNull false
        val seen = max(0f, min(s.box.right, f.right) - max(s.box.left, f.left)) * max(0f, min(s.box.bottom, f.bottom) - max(s.box.top, f.top))
        seen in 0.1f * s.box.area..0.85f * s.box.area && seen > 0.04f * f.area
    }

    /** [f] so weit verschoben und wenn nötig geweitet, dass [box] mit etwas Luft ganz darin liegt. */
    internal fun around(f: Frame, box: Frame, format: Format): Frame {
        val c = format.crop(Frame.FULL)
        val size = max(f.width, 1.25f * max(box.width / c.width, box.height / c.height)).coerceAtMost(1f)
        fun place(from: Float, low: Float, high: Float, share: Float): Float {
            val air = max(0f, (size * share - (high - low)) / 2).coerceAtMost(0.1f * size)
            val edge = size * (1 - share) / 2
            return from.coerceIn(min(high + air - size * share - edge, low - air - edge), max(high + air - size * share - edge, low - air - edge)).coerceIn(0f, 1f - size)
        }
        return Frame(place(f.left + (f.width - size) / 2, box.left, box.right, c.width), place(f.top + (f.height - size) / 2, box.top, box.bottom, c.height), size, size)
    }

    private fun nothing(s: Subject?) = s == null || s.motif == Motif.TREE || s.motif == Motif.DETAIL

    /** Wäre [b] nach [a] dasselbe Foto noch einmal? Nur ein kleines Motiv, das in einer weiten Landschaft untergeht, ist etwas Eigenes. */
    private fun same(a: Pair<Suggestion, Subject?>, b: Pair<Suggestion, Subject?>): Boolean {
        if (b.second != null && a.second === b.second) return true
        if (a.first.frame.nested(b.first.frame) < SAME_PLACE) return false
        val hidden = nothing(a.second) && b.second != null && b.first.motif in CLOSER && b.first.motif != a.first.motif && b.first.frame.width < 0.5f * a.first.frame.width
        return !hidden
    }

    /** Schneidet der Rand von [f] durch ein Wort, das groß genug zum Lesen wäre? 0..1, je größer die Schrift, desto mehr stört es. */
    internal fun torn(f: Frame, writing: List<Frame>): Float = writing.maxOfOrNull { b ->
        val size = b.height / f.height
        val x = (min(b.right, f.right) - max(b.left, f.left)) / b.width
        val y = (min(b.bottom, f.bottom) - max(b.top, f.top)) / b.height
        // Hohe, schmale Kästen sind meist Säulen oder Fenster, keine Schrift
        if (size < 0.02f || b.width < b.height || x < 0.08f || y < 0.15f || (x > 0.95f && y > 0.85f)) 0f else min(1f, 0.3f + size / 0.06f)
    } ?: 0f

    /** [f] so verschoben, dass das Wort, das der Rand am stärksten zerschneidet, ganz darin steht. */
    internal fun readable(f: Frame, writing: List<Frame>, format: Format): Frame = around(f, writing.maxBy { torn(format.crop(f), listOf(it)) }, format)

    /** Steht am linken oder rechten Rand von [f] ein halber Mensch? 0..1, je größer er im Rahmen ist, desto mehr stört es. */
    internal fun halved(f: Frame, people: List<Frame>): Float = people.maxOfOrNull { b ->
        val wide = min(b.right, f.right) - max(b.left, f.left)
        val high = (min(b.bottom, f.bottom) - max(b.top, f.top)) / f.height
        // Wer den Rahmen fast füllt, ist ein Porträt
        if (high < 0.15f || wide < 0.08f * b.width || wide > 0.88f * b.width || wide > 0.7f * f.width) 0f else min(1f, 0.3f + high)
    } ?: 0f

    /**
     * Schilder als Motiv: Schriftzeilen, die dicht beieinanderstehen, sind eins, und Tafeln übereinander hängen meist am
     * selben Pfosten. Was langweilt (Verkehrsschild, Preis), zählt nicht. [aspect]: Breite durch Höhe des Bildes.
     */
    internal fun signs(writing: List<Frame>, words: List<Detection>, aspect: Float): List<Detection> {
        class Board(val box: Frame, val line: Float, val long: Boolean)
        fun Board.with(o: Board) = Board(Scene.union(box, o.box), max(line, o.line), long || o.long)
        val boards = writing.map { Board(it, it.height, it.width * aspect > 2.2f * it.height) }.toMutableList()
        fun merge(close: (Board, Board) -> Boolean) {
            var i = 0
            while (i < boards.size) {
                val k = boards.indices.firstOrNull { it != i && close(boards[i], boards[it]) }
                if (k == null) i++ else {
                    val both = boards[i].with(boards[k])
                    boards.removeAt(max(i, k))
                    boards[min(i, k)] = both
                    i = 0
                }
            }
        }
        fun across(a: Frame, b: Frame) = min(a.right, b.right) - max(a.left, b.left)
        fun down(a: Frame, b: Frame) = max(a.top, b.top) - min(a.bottom, b.bottom)
        merge { a, b -> max(a.line, b.line).let { l -> down(a.box, b.box) < 1.5f * l && -across(a.box, b.box) < 1.5f * l / aspect } }
        merge { a, b -> across(a.box, b.box) > 0.5f * min(a.box.width, b.box.width) && down(a.box, b.box) < POST * max(a.box.height, b.box.height) }
        return boards.mapNotNull { b ->
            // Rand des Schildes um die Schrift
            val x = 0.6f * b.line / aspect
            val y = 0.6f * b.line
            val l = max(0f, b.box.left - x)
            val t = max(0f, b.box.top - y)
            val sign = Frame(l, t, min(1f, b.box.right + x) - l, min(1f, b.box.bottom + y) - t)
            val dull = words.any { it.value == 0f && it.score > 0.12f && Scene.covered(sign, it.box) > 0.6f && it.box.area < 3 * sign.area }
            if (dull || !b.long || sign.area < SIGN_AREA) null else Detection(Motif.DECOR, 0.35f, sign, "Schild", SIGN)
        }
    }

    /** Feinschliff: Rahmen leicht verschieben, enger oder weiter machen. Gelernt an Szenen, deren feine Varianten benotet sind (FIT_…, siehe README 4.2). */
    private fun polish(img: RgbImage, scene: Scene, f: Frame, subject: Subject?, maxZoom: Float, format: Format): Frame {
        val sense = scene.sense ?: return polishPlain(img, scene, f, subject, maxZoom, format)
        val all = FIT_SIZES.flatMap { k ->
            val s = (f.width * k).coerceIn(1f / maxZoom, max(f.width, WIDEST))
            (-3..3).flatMap { x -> (-3..3).map { y ->
                Frame((f.centerX - s / 2 + x * FIT_STEP * f.width).coerceIn(0f, 1f - s), (f.centerY - s / 2 + y * FIT_STEP * f.height).coerceIn(0f, 1f - s), s, s)
            } }
        }.distinct()
        val cuts = all.map(format::crop)
        val fits = models.fit(sense, cuts)
        val crops = models.crops(img, Frame.centered(f.centerX, f.centerY, min(1f, f.width * 1.7f)), cuts)
        val total = scene.interest.total() + 1e-6f
        val traits = Array(all.size) { i ->
            val a = all[i]
            val c = cuts[i]
            // Wie halb das ist, was sonst noch dasteht: 0 = ganz drin oder ganz draußen, 1 = mitten durch
            val half = scene.subjects.maxOfOrNull { s -> if (s === subject) 0f else inside(c, s.box).let { 4 * it * (1 - it) * s.strength } } ?: 0f
            floatArrayOf(
                fits[i], crops[i], rate(c, scene, subject), torn(c, scene.writing), ln(a.width / f.width), scene.interest.sum(c) / total,
                (abs(a.centerX - f.centerX) + abs(a.centerY - f.centerY)) / a.width, half,
            )
        }
        // Halbe Leute am Rand sieht der gelernte Teil nicht: Eine Gruppe ist für ihn ein einziges Motiv
        fun sum(i: Int, weights: FloatArray): Float = weights.indices.fold(-FIT_HALVED * halved(cuts[i], scene.people)) { s, k -> s + weights[k] * traits[i][k] }
        // Das Auge braucht am längsten, es sieht nur die besten
        val top = all.indices.sortedByDescending { sum(it, FIT_FIRST) }.take(FIT_TASTED)
        val eye = models.eyeTwice(img, top.map(cuts::get))
        return all[top[top.indices.maxBy { sum(top[it], FIT_LAST) + FIT_EYE * eye[it] }]]
    }

    private fun polishPlain(img: RgbImage, scene: Scene, f: Frame, subject: Subject?, maxZoom: Float, format: Format): Frame {
        val size = min(1f, f.width * 1.6f)
        val window = Frame.centered(f.centerX, f.centerY, size)
        val all = floatArrayOf(0.82f, 0.9f, 1f, 1.12f, 1.25f).flatMap { k ->
            // Nicht so weit aufmachen, dass sich gegenüber dem Sucherbild kaum noch etwas ändert
            val s = (f.width * k).coerceIn(1f / maxZoom, max(f.width, WIDEST))
            (-2..2).flatMap { x -> (-2..2).map { y ->
                Frame(
                    (f.centerX - s / 2 + x * 0.08f * f.width).coerceIn(window.left, max(window.left, window.right - s)),
                    (f.centerY - s / 2 + y * 0.08f * f.height).coerceIn(window.top, max(window.top, window.bottom - s)), s, s,
                )
            } }
        }.distinct()
        val marks = models.crops(img, window, all.map(format::crop))
        return all.indices.maxByOrNull { CROP_WEIGHT * marks[it] + RULE_WEIGHT * rate(format.crop(all[it]), scene, subject) - TORN * torn(format.crop(all[it]), scene.writing) - HALF * halved(format.crop(all[it]), scene.people) }?.let(all::get) ?: f
    }

    /**
     * Vier fertige, deutlich verschiedene Versionen eines Fotos, die beste zuerst, dazu immer Auto: Ausschnitt nach denselben Regeln wie in der Kamera,
     * Filter passend zu Licht und Motiv. Das Foto kann hochkant oder quer sein.
     */
    fun propose(img: RgbImage, format: Format = Format.POST): List<Proposal> {
        val segments = models.segment(img)
        val scene = understand(img, segments)
        val subject = scene.subjects.firstOrNull()?.takeIf { it.strength > 0.25f }
        class Cut(val x: Float, val y: Float, val zoom: Float) {
            val frame = format.cut(img.width, img.height, x, y, zoom)
            val rule = rate(frame, scene, subject) - 1.5f * (zoom - 1)
            /** Ein zerschnittenes Wort oder ein halber Mensch am Rand. */
            val broken = TORN * torn(frame, scene.writing) + HALF * halved(frame, scene.people)
        }
        val steps = floatArrayOf(-1f, -0.5f, 0f, 0.5f, 1f)
        val all = floatArrayOf(1f, 1.12f, 1.25f, 1.4f, 1.6f, 1.85f).flatMap { z -> steps.flatMap { x -> steps.map { y -> Cut(x, y, z) } } }.distinctBy { it.frame }
        val marks = models.crops(img, Frame.FULL, all.map { it.frame })
        val scores = all.indices.associate { all[it] to CROP_WEIGHT * marks[it] + RULE_WEIGHT * all[it].rule - all[it].broken }
        val wide = all.filter { it.zoom < 1.3f }.maxBy(scores::getValue)
        // Näher dran nur, wenn das Bild dabei nicht schlechter wird
        val close = all.filter { it.zoom > 1.3f && it.frame.overlap(wide.frame) < 0.8f }.maxByOrNull(scores::getValue)?.takeIf { scores.getValue(it) > scores.getValue(wide) - 1.8f } ?: wide
        val traits = traitsOf(img)
        val mood = moodOf(traits, segments, scene)
        val symmetry = Symmetry(img)
        fun centered(c: Cut) = symmetry.moved(c.frame)?.let { Cut(((it.left / (1 - it.width)) * 2 - 1).coerceIn(-1f, 1f), c.y, c.zoom) }?.takeIf { it.broken <= c.broken + 0.05f } ?: c
        val both = centered(wide) to centered(close)
        var i = 0
        return withAuto(looks(mood, traits)).map { (look, amount) ->
            // „Auto“ steht ganz vorn und ist schnell angetippt: Das bleibt immer weit. Die anderen wechseln sich ab
            val c = if (look == Look.AUTO || i++ % 2 == 0) both.first else both.second
            Proposal(look, amount, format, c.x, c.y, c.zoom, mood)
        }
    }

    /**
     * Der schönste Ausschnitt genau in diesem Seitenverhältnis ([ratio] = Breite durch Höhe), so groß es geht: Mehrere Fotos in einem
     * Beitrag oder Video müssen alle gleich hoch sein, auch die quer aufgenommenen. Verschoben wird nur entlang der Seite, an der etwas wegmuss.
     */
    fun fit(img: RgbImage, ratio: Float): Frame {
        val own = img.width / img.height.toFloat()
        val w = min(1f, ratio / own)
        val h = min(1f, own / ratio)
        // Wo fast nichts wegfällt, gibt es nichts zu entscheiden
        if (w * h > 0.97f) return Frame((1 - w) / 2, (1 - h) / 2, w, h)
        val scene = understand(img)
        val subject = scene.subjects.firstOrNull()?.takeIf { it.strength > 0.25f }
        val all = (0..FIT_STEPS).map { i -> (i / FIT_STEPS.toFloat()).let { Frame((1 - w) * it, (1 - h) * it, w, h) } }
        val taste = models.taste(img, all)
        val beauty = models.beauty(img, all)
        return all.indices.maxBy { i -> TASTE_WEIGHT * taste[i] + BEAUTY_WEIGHT * beauty[i] + RULE_WEIGHT * rate(all[i], scene, subject) }.let(all::get)
            .let { f -> Symmetry(img).moved(f)?.takeIf { torn(it, scene.writing) <= torn(f, scene.writing) + 0.02f && halved(it, scene.people) <= halved(f, scene.people) + 0.02f } ?: f }
    }

    /**
     * In einem fertigen Foto suchen wie sonst durch die Kamera: Was steckt noch drin? Der beste Fund zuerst, höchstens drei.
     * [maxZoom]: So weit reichen die Pixel. Quer aufgenommene Fotos werden in drei hohen Fenstern abgesucht und liefern Quadrate.
     */
    fun finds(img: RgbImage, maxZoom: Float): List<Proposal> = finds(img, maxZoom, windows(img), false, 3) { it.score > FIND_SCORE }

    private fun finds(img: RgbImage, maxZoom: Float, windows: List<Frame>, quick: Boolean, count: Int, good: (Suggestion) -> Boolean): List<Proposal> {
        val wide = img.width > img.height
        val format = if (wide) Format.SQUARE else Format.CLASSIC
        val all = windows.flatMap { w ->
            val h = min(1440, img.height)
            val view = if (w == Frame.FULL) img else img.resample(w, h * 3 / 4, h)
            search(view, maxZoom, count, Format.CLASSIC, signs = false, quick = quick, good = { good(it) && it.beauty > 0.4f && it.frame.zoom >= NEW_ZOOM }).list.filter { it.frame.zoom >= NEW_ZOOM }.map { s ->
                s to w.part(s.frame)
            }
        }.let { l -> if (wide) l.sortedByDescending { it.first.score } else l }
        val out = mutableListOf<Pair<Proposal, Frame>>()
        for ((s, f) in all) {
            val base = format.cut(img.width, img.height, 0f, 0f, 1f)
            val zoom = max(1f, min(base.width / f.width, base.height / f.height))
            val whole = format.cut(img.width, img.height, 0f, 0f, zoom)
            fun place(center: Float, size: Float) = if (size > 0.999f) 0f else ((center - size / 2) / (1 - size) * 2 - 1).coerceIn(-1f, 1f)
            val y = place(f.centerY, whole.height)
            val x = place(f.centerX, whole.width)
            val cut = format.cut(img.width, img.height, x, y, zoom)
            if (out.any { it.second.nested(cut) > SAME_PLACE }) continue
            // Die Kamera stellt am neuen Ausschnitt neu scharf, ein fertiges Foto kann das nicht mehr
            if (zoom > BLUR_SHOWS && (crispness(img, cut) ?: 1f) < CRISP) continue
            val t = traitsOf(img.resample(cut, 300, 400))
            val mood = when (s.motif) {
                Motif.FOOD -> Mood.FOOD
                Motif.FLOWER -> Mood.FLOWER
                Motif.PERSON -> Mood.PEOPLE
                else -> t.mood
            }
            val (look, amount) = looks(mood, t).first()
            out += Proposal(look, amount, format, x, y, zoom, mood, find = s) to cut
            if (out.size == 3) break
        }
        return out.map { it.first }
    }

    /**
     * Ein kurzer Blick, wie gut die Aussichten für [treasure] stehen; ein Vorschaubild mit 512 Punkten genügt. Der Geschmack sieht sich neun
     * Ausschnitte an, die Schönheit die besten zwei davon. Die Note taugt vor allem für die Reihenfolge, sicher aussortieren lässt sich
     * damit wenig: Unter [WORTH_DIGGING] steckt fast nie etwas, dann null. Ein Zettel kommt ganz hinten dran: Vielleicht ist es doch die Tafel vor einem schönen Café.
     */
    fun glance(img: RgbImage): Float? {
        val all = windows(img).flatMap { w -> GLANCES.map(w::part) }
        val taste = models.taste(img, all)
        // Der Geschmack ist billig. Gefällt ihm nirgends etwas, muss die langsame Gestaltungs-KI gar nicht erst hinsehen
        val top = all.indices.sortedByDescending { taste[it] }.take(2).filter { taste[it] >= BLAND }
        if (top.isEmpty()) return null
        val beauty = models.beauty(img, top.map(all::get))
        val worth = top.indices.maxOf { mark(beauty[it], taste[top[it]]) }
        return if (worth < WORTH_DIGGING) null else if (models.impressions(img, listOf(Frame.FULL))[0].paper) WORTH_DIGGING else worth
    }

    /** Quer aufgenommene Fotos werden in drei hohen Fenstern abgesucht. */
    private fun windows(img: RgbImage): List<Frame> {
        val part = if (img.width > img.height) min(1f, 0.75f * img.height / img.width) else 1f
        return if (part > 0.9f) listOf(Frame.FULL) else listOf(0f, 0.5f, 1f).map { Frame((1 - part) * it, 0f, part, 1f) }
    }

    /**
     * Steckt in diesem Foto ein Ausschnitt, den man sofort posten würde? Strenger als [finds], denn hier sucht die App
     * von selbst in Hunderten Fotos: Der Fund muss schön und klar sein und mindestens so gut wie das ganze Bild,
     * eine leere Weite sogar spürbar schöner.
     * Dazu seine Note (0..1) zum Sortieren, null = kein Schatz.
     */
    fun treasure(img: RgbImage, maxZoom: Float): Pair<Proposal, Float>? {
        // Bei Querfotos nur das Fenster mit den besten Aussichten
        val windows = windows(img)
        val where = if (windows.size == 1) windows else listOf(windows.maxBy { w -> models.taste(img, GLANCES.map(w::part)).sortedDescending().take(2).sum() })
        val all = (if (windows.size == 1) Format.CLASSIC else Format.SQUARE).cut(img.width, img.height, 0f, 0f, 1f)
        val whole = mark(models.beauty(img, all), models.taste(img, listOf(all))[0])
        // Was in der Endrunde nicht reicht, wird auch durch den Feinschliff kein Schatz: Dann lieber gleich das nächste Foto
        fun good(s: Suggestion) = s.score > TREASURE_SCORE && mark(s.beauty, s.taste).let { it >= TREASURE && it > whole + if (s.name == null && s.motif == Motif.HORIZON) 0.02f else -0.03f }
        return finds(img, maxZoom, where, quick = true, count = 1, ::good).firstOrNull()?.let { it to it.find!!.let { f -> mark(f.beauty, f.taste) } }
    }

    /** Das ganze Bild im Überblick: wie schön, und wie es wirkt. */
    class Whole internal constructor(val worth: Float, private val impression: Impression) {
        /** Ein Zettel, eine Tafel oder ein Bildschirm. */
        val paper get() = impression.paper

        fun like(o: Whole) = impression.like(o.impression) > TWIN

        /** 1 = wirkt gleich, zwei beliebige Fotos liegen um 0,6. */
        fun near(o: Whole) = impression.like(o.impression)
    }

    /** Beide KIs zusammen erkennen ein starkes Foto besser als jede allein. */
    private fun mark(beauty: Float, taste: Float) = beauty + TASTE_SHARE * taste

    fun whole(img: RgbImage): Whole = models.impressions(img, listOf(Frame.FULL))[0].let { Whole(mark(models.beauty(img, Frame.FULL), it.taste), it) }

    /** Wie dieser Ausschnitt wirkt, siehe [Appeal]. */
    fun view(img: RgbImage, frame: Frame): View = View.of(models.impressions(img, listOf(frame))[0].view)

    /** Siehe [Models.spy]. */
    fun spy(img: RgbImage): List<Detection> = models.spy(img)

    /** Der schönste Streifen im Seitenverhältnis [ratio], so groß es geht, mit Note wie bei [whole]. Schneller als [fit], für viele Bilder eines Videos. [star] soll darauf sein. */
    fun strip(img: RgbImage, ratio: Float, star: Frame? = null): Strip {
        val own = img.width / img.height.toFloat()
        val w = min(1f, ratio / own)
        val h = min(1f, own / ratio)
        fun at(k: Float) = Frame((1 - w) * k, (1 - h) * k, w, h)
        // Passt das Motiv ganz hinein, muss es das auch; sonst wenigstens seine Mitte
        fun shows(f: Frame) = star == null || if (star.width < 0.9f * w) star.left >= f.left && star.right <= f.right else star.centerX in f.left + 0.2f * w..f.right - 0.2f * w
        val all = if (w * h > 0.95f) listOf(at(0.5f)) else (0..STRIP_STEPS).map { at(it / STRIP_STEPS.toFloat()) }.filter(::shows).ifEmpty { listOf(at(((star!!.centerX - w / 2) / max(0.01f, 1 - w)).coerceIn(0f, 1f))) }
        val seen = models.impressions(img, all)
        // Der Geschmack ist billig und wählt vor, die Gestaltungs-KI entscheidet zwischen den besten
        val some = all.indices.sortedByDescending { seen[it].taste }.take(3)
        val beauty = models.beauty(img, some.map(all::get))
        val best = some.indices.maxBy { mark(beauty[it], seen[some[it]].taste) }
        return Strip(all[some[best]], mark(beauty[best], seen[some[best]].taste), seen[some[best]])
    }

    /** Das Beste aus einem einzelnen Videobild: möglichst ganz oder ein Fund darin, wenn der klar schöner ist. Mit Note wie bei [treasure]. */
    fun moment(img: RgbImage, maxZoom: Float): Pair<Proposal, Float> {
        val base = propose(img, Format.POST).filter { it.cropZoom <= maxZoom }.ifEmpty { propose(img, Format.POST).take(1) }.distinctBy { Triple(it.cropX, it.cropY, it.cropZoom) }
        val cuts = base.map { it.format.cut(img.width, img.height, it.cropX, it.cropY, it.cropZoom) }
        val beauty = models.beauty(img, cuts)
        val taste = models.taste(img, cuts)
        val whole = base.indices.map { base[it] to mark(beauty[it], taste[it]) }.maxBy { it.second }
        val find = finds(img, maxZoom).map { p -> p to p.find!!.let { mark(it.beauty, it.taste) } }.maxByOrNull { it.second }
        return if (find != null && find.second > whole.second + FIND_LEAD) find else whole
    }

    /**
     * Ein altes Foto auffrischen: Filter nach Stimmung und, nur wenn es sicher besser wird, ein vorsichtiger Zuschnitt
     * im selben Seitenverhältnis. Das Original kann danach gelöscht werden, darum lieber keinen Vorschlag als einen falschen.
     */
    fun freshen(img: RgbImage): Fresh {
        val segments = models.segment(img)
        val scene = understand(img, segments)
        val subject = scene.subjects.firstOrNull()?.takeIf { it.strength > 0.25f }
        val traits = traitsOf(img)
        val mood = moodOf(traits, segments, scene)

        val rule0 = rate(Frame.FULL, scene, subject)
        // Was im ganzen Bild noch zu lesen oder ganz zu sehen war, darf der Zuschnitt nicht zerschneiden
        val torn0 = torn(Frame.FULL, scene.writing)
        val half0 = halved(Frame.FULL, scene.people)
        val best = floatArrayOf(1.12f, 1.2f, 1.3f).flatMap { z ->
            val size = 1 / z
            val steps = floatArrayOf(-1f, -0.5f, 0f, 0.5f, 1f)
            steps.flatMap { x -> steps.map { y -> Fresh.Crop(x, y, z, Frame((1 - size) * (x + 1) / 2, (1 - size) * (y + 1) / 2, size, size)) } }
        }.filter { c -> scene.subjects.all { safe(c.frame, it) } }
            .map { it to rate(it.frame, scene, subject) }.filter { (c, rule) -> rule > rule0 && torn(c.frame, scene.writing) <= torn0 && halved(c.frame, scene.people) <= half0 }
        val marks = if (best.isEmpty()) FloatArray(1) else models.crops(img, Frame.FULL, listOf(Frame.FULL) + best.map { it.first.frame })
        // Drei Meinungen müssen passen: die Fotoregeln, das Ausschnitt-Netz und die Gestaltungsnote
        val crop = best.mapIndexed { i, (c, rule) -> c to CROP_WEIGHT * (marks[i + 1] - marks[0]) + RULE_WEIGHT * (rule - rule0) }
            .filterIndexed { i, (_, gain) -> marks[i + 1] > marks[0] && gain > SURE_GAIN }.maxByOrNull { it.second }?.first
            ?.takeIf { models.beauty(img, it.frame) > models.beauty(img, Frame.FULL) - 0.01f }
        return Fresh(withAuto(looks(mood, traits)), crop, mood)
    }

    /** Nah und fern in einem fertigen Foto, scharf auf das, was zuerst ins Auge fällt. */
    fun layers(img: RgbImage): Layers {
        val (w, h, near) = models.depth(img)
        val n = Models.SALIENCY_SIZE
        val sal = models.saliency(img)
        val subject = FloatArray(near.size) { i -> sal[((i / w + 0.5f) * n / h).toInt() * n + ((i % w + 0.5f) * n / w).toInt()].coerceIn(0f, 1f) }
        val cells = near.indices.map { i -> near[i] to subject[i] * subject[i] }.sortedBy { it.first }
        // Vom Motiv zählt die ganze Tiefe: Kopf und Rücken eines Pferds sind verschieden weit weg
        val total = cells.sumOf { it.second.toDouble() }
        fun part(p: Double): Float {
            var sum = 0.0
            return cells.firstOrNull { sum += it.second; sum >= total * p }?.first ?: 0.5f
        }
        val mid = part(0.5)
        val focus = part(0.12).coerceIn(mid - 0.18f, mid)..part(0.88).coerceIn(mid, mid + 0.18f)
        val plain = Layers(w, h, near, focus)
        val labels = models.segment(img)
        val m = sqrt(labels.size.toFloat()).roundToInt()
        val sky = FloatArray(near.size) { i -> if (labels[((i / w + 0.5f) * m / h).toInt() * m + ((i % w + 0.5f) * m / w).toInt()] == SKY) 1f else 0f }
        // Das Motiv muss aus einem Guss sein und darf nicht das halbe Bild füllen
        val solid = cells.sumOf { if (it.first in focus.start - 0.05f..focus.endInclusive + 0.05f) it.second.toDouble() else 0.0 } / max(total, 1e-6)
        val room = near.count { it in focus } / near.size.toFloat()
        val usual = Layers(w, h, near, focus, clear = plain.spread() > 0.4f && solid > 0.7 && room in 0.03f..0.55f, subject = subject, sky = sky)
        val seen = FloatArray(near.size) { i -> if (labels[((i / w + 0.5f) * m / h).toInt() * m + ((i % w + 0.5f) * m / w).toInt()] == PERSON) 1f else 0f }
        if (seen.average() < Portraiture.LEAST) return usual
        // Reicht dafür der Speicher nicht, geht es ohne, und beim nächsten Öffnen noch einmal
        val matte = try { models.person(img).let { (pw, ph, cut) -> Matte(pw, ph, cut) } } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
        if (matte == null) return Layers(w, h, near, focus, usual.clear, subject, sky, looked = false)
        return Portraiture.of(img, usual, matte, seen) ?: usual
    }

    /**
     * Was auf einem fertigen Foto zu sehen ist, für die Aufträge. Anders als bei der Suche zählt auch, was fast das ganze Bild füllt:
     * Dort lohnt sich kein Ausschnitt mehr, hier ist es ein Treffer. Hingesehen wird bei wenig Licht im aufgehellten Bild, Farben und
     * Helligkeit kommen vom echten.
     */
    fun sees(img: RgbImage): Seen {
        val clear = img.lit()
        val segments = models.segment(clear)
        val words = models.spot(clear).found
        val found = models.believe(clear, models.detect(clear), words)
        val scene = Scene.analyse(img, models.saliency(clear), segments, found, words)
        val traits = traitsOf(img)
        val screens = words.filter { it.name == SCREEN }.map { it.box }
        val n = sqrt(segments.size.toFloat()).roundToInt()
        val small = img.resample(Frame.FULL, n, n).pixels
        val sky = segments.indices.filter { segments[it] == SKY }
        fun share(count: Int) = count / segments.size.toFloat()
        // Eine dunkle Jacke macht noch keine Nacht: Ist Himmel im Bild, entscheidet er
        val above = sky.map { small[it].let { p -> 0.299f * (p shr 16 and 255) + 0.587f * (p shr 8 and 255) + 0.114f * (p and 255) } / 255f }.average().toFloat()
        val dark = if (share(sky.size) > 0.05f) above < Seen.BLACK_SKY || above < Seen.DARK_SKY && traits.light < Seen.DARK else clear !== img
        val things = words.filter { it.value > 0f } + found
        // Brücken kennt die Aufteilung in Flächen besser als die Wortsuche
        val bridges = scene.subjects.filter { it.motif == Motif.BRIDGE && it.name == null }
        return Seen(
            // Was auf einem Bildschirm läuft, hat niemand draußen gefunden
            things.filter { d -> screens.none { Scene.covered(d.box, it) > 0.8f } }.map { Thing(it.name, it.motif, it.score, it.box.area) } + bridges.map { Thing(null, it.motif, it.strength, it.box.area) },
            moodOf(traits, segments, scene), sky = share(sky.size), water = share(segments.count { it in SEA }),
            glow = scene.skyWorth && share(sky.size) > 0.1f, dark = dark, symmetric = Symmetry(img).axis(Frame.FULL)?.let { abs(it - 0.5f) < Seen.MIDDLE } == true,
        )
    }

    private fun traitsOf(img: RgbImage) = Look.traits(img.resample(Frame.FULL, 192, max(8, 192 * img.height / img.width)))

    /** Um welche Art Foto geht es? Hier zählt, was die KI sieht: Ort, Motiv und Licht zusammen. Danach richten sich die Filter. */
    internal fun moodOf(t: Traits, segments: IntArray, scene: Scene): Mood {
        fun share(classes: Set<Int>) = segments.count { it in classes } / segments.size.toFloat()
        val sky = share(setOf(2))
        val plants = share(PLANTS)
        val inside = share(ROOM) > 0.35f && sky < 0.06f && plants < 0.35f
        val main = scene.subjects.firstOrNull()?.takeIf { it.strength > 0.25f }
        // Viele kleine Teile zählen zusammen: Muffins, Pizzastücke, Buffet
        val dishes = scene.subjects.filter { it.motif == Motif.FOOD && it.strength > 0.25f }.map { it.box }
        val food = (0 until 400).count { i -> dishes.any { (i % 20 + 0.5f) / 20 in it.left..it.right && (i / 20 + 0.5f) / 20 in it.top..it.bottom } } / 400f
        return when {
            // Schnee bleibt Schnee, auch wenn jemand darin steht
            t.snow && !inside && main?.motif != Motif.FLOWER && main?.motif != Motif.FOOD -> Mood.SNOW
            scene.subjects.any { it.motif == Motif.PERSON && it.box.height > 0.4f } -> Mood.PEOPLE
            main?.motif == Motif.FOOD && main.box.area > 0.06f || main?.motif != Motif.DECOR && max(food, share(MEAL)) > 0.12f -> Mood.FOOD
            main?.motif == Motif.FLOWER && main.box.area > 0.04f -> Mood.FLOWER
            inside -> Mood.INDOOR
            scene.skyWorth && sky > 0.1f -> Mood.GOLDEN
            t.mood == Mood.NIGHT -> Mood.NIGHT
            t.mood == Mood.GOLDEN -> Mood.GOLDEN
            plants > 0.25f && t.orange > 0.10f && t.orange > t.plants * 0.28f && sky < 0.45f -> Mood.AUTUMN
            share(SEA) > 0.15f && t.mood != Mood.GREY -> Mood.WATER
            t.mood == Mood.SKY && sky > 0.2f -> Mood.SKY
            plants > 0.45f && t.plants > 0.2f -> Mood.GREEN
            t.mood == Mood.INDOOR || t.mood == Mood.PEOPLE -> Mood.CITY
            else -> t.mood
        }
    }

    /** Alles Erkannte bleibt ganz im Bild und klebt nicht am neuen Rand. Was schon vorher am Rand lag, sperrt den Zuschnitt dort. */
    private fun safe(f: Frame, s: Subject): Boolean {
        val air = 0.02f
        val b = s.box
        return b.left >= f.left + (if (f.left > 0.001f) air else 0f) && b.top >= f.top + (if (f.top > 0.001f) air else 0f) &&
            b.right <= f.right - (if (f.right < 0.999f) air else 0f) && b.bottom <= f.bottom - (if (f.bottom < 0.999f) air else 0f)
    }

    private class Candidate(val frame: Frame, val subject: Subject?, val rule: Float, var impression: Impression? = null, var eye: Float? = null) {
        val taste get() = impression?.taste ?: 0f
        val promise get() = RANK_RULE * rule + RANK_EYE * (eye ?: 0f)
    }

    /** Die ersten [n] aus [all], die sich untereinander und mit [taken] nicht zu sehr überdecken. */
    private fun distinct(all: List<Candidate>, n: Int, maxOverlap: Float, taken: List<Candidate> = emptyList()): List<Candidate> {
        val out = mutableListOf<Candidate>()
        for (c in all) {
            if (out.size >= n) break
            if (taken.none { it.frame.overlap(c.frame) > maxOverlap } && out.none { it.frame.overlap(c.frame) > maxOverlap }) out += c
        }
        return out
    }

    /**
     * Wer gewinnt die Endrunde? Die Gewichte sind an 524 gewöhnlichen Szenen gelernt, in denen Bewerter Ausschnitte aus genau dieser Endrunde benotet haben:
     * Am meisten zählt das Auge ([Models.eye]), dazu der Sitz im ganzen Bild und das Zuschnitt-Netz. Dazu kommt am Ende [RANK_BEAUTY].
     * Ein Bonus für kleine Ausschnitte half nicht: Dann gewannen Schornsteine und Dachecken.
     */
    private fun ranks(img: RgbImage, scene: Scene, format: Format, all: List<Candidate>): FloatArray {
        val frames = all.map { format.crop(it.frame) }
        val places = scene.sense?.let { models.place(it, frames) }
        val crops = models.crops(img, Frame.FULL, frames)
        return FloatArray(all.size) {
            RANK_EYE * (all[it].eye ?: 0f) + RANK_PLACE * (places?.get(it) ?: 0f) + RANK_CROP * crops[it]
        }
    }

    /**
     * Was [Models.place] unter allen Ausschnitten des Bildes am besten gefällt, jeder woanders oder deutlich anders groß.
     * So kommt auch in die Endrunde, was kein erkanntes Motiv ist: ein Lichtfleck, eine Spiegelung, der Schornstein vor dem Himmel.
     */
    private fun placed(scene: Scene, maxZoom: Float, format: Format): List<Candidate> {
        val sense = scene.sense ?: return emptyList()
        val all = everywhere(maxZoom)
        val marks = HashMap<Spot, Float>()
        fun mark(spots: List<Spot>) = models.place(sense, spots.map { format.crop(it.frame) }).forEachIndexed { i, m -> marks[spots[i]] = m }
        fun best(count: Int): List<Spot> {
            val out = mutableListOf<Spot>()
            for (spot in all.filter { it in marks }.sortedByDescending { marks.getValue(it) }) {
                if (out.none { it.frame.overlap(spot.frame) > PLACE_OVERLAP }) out += spot
                if (out.size == count) break
            }
            return out
        }
        // Erst jede zweite Stelle, dann nur rund um die besten genauer: fast dasselbe Ergebnis in einem Bruchteil der Zeit
        mark(all.filter { it.x % 2 == 0 && it.y % 2 == 0 })
        val near = best(PLACED * 7)
        mark(all.filter { a -> a !in marks && near.any { it.size == a.size && abs(it.x - a.x) <= 1 && abs(it.y - a.y) <= 1 } })
        return best(PLACED).map { spot ->
            val f = spot.frame
            val c = format.crop(f)
            val subject = scene.subjects.firstOrNull { inside(c, it.box) > 0.8f && it.box.area > 0.08f * c.area }
            Candidate(f, subject, rate(c, scene, subject))
        }
    }

    /** Eine Stelle im Raster von [everywhere]: die wievielte Größe, Spalte, Zeile. */
    private class Spot(val size: Int, val x: Int, val y: Int, val frame: Frame)

    private fun everywhere(maxZoom: Float): List<Spot> = buildList {
        var n = 0
        var size = 1f / MIN_ZOOM
        while (size >= max(1f / maxZoom, PLACE_SMALLEST)) {
            val steps = ceil((1f - size) / (size * PLACE_STEP)).toInt()
            for (iy in 0..steps) for (ix in 0..steps) add(Spot(n, ix, iy, Frame((1f - size) * ix / steps, (1f - size) * iy / steps, size, size)))
            n++
            size /= 1.14f
        }
    }

    private fun grid(maxZoom: Float): Sequence<Frame> = sequence {
        var size = 1f / MIN_ZOOM
        while (size >= 1f / maxZoom) {
            val steps = max(1, ((1f - size) / (size * 0.14f)).toInt())
            for (iy in 0..steps) for (ix in 0..steps) {
                yield(Frame((1f - size) * ix / steps, (1f - size) * iy / steps, size, size))
            }
            size /= 1.2f
        }
    }

    /** Ausschnitte rund um ein Motiv: verschiedene Größen, mittig oder auf den Dritteln. */
    private fun around(b: Frame, maxZoom: Float): List<Frame> = buildList {
        val extent = max(b.width, b.height)
        val sizes = floatArrayOf(0.42f, 0.52f, 0.62f, 0.72f, 0.82f).map { min(extent / it, 1f / 1.15f) }.filter { it >= 1f / maxZoom }
        // Weit weg: so nah ran, wie es eben geht
        for (size in sizes.ifEmpty { listOf(1f / maxZoom) }) {
            for (px in floatArrayOf(0.36f, 0.5f, 0.64f)) for (py in floatArrayOf(0.45f, 0.52f, 0.6f)) {
                add(Frame((b.centerX - px * size).coerceIn(0f, 1f - size), (b.centerY - py * size).coerceIn(0f, 1f - size), size, size))
            }
        }
    }

    /** Stark vergrößert ist das Suchbild unscharf, das drückt die Note. Das echte Foto macht dann das Teleobjektiv. */
    private fun soft(f: Frame) = SOFT * (f.zoom - 1.6f).coerceIn(0f, 3.4f)

    /** Fotoregeln als Punkte. [subject] = Motiv, um das es in diesem Ausschnitt gehen soll. */
    internal fun rate(f: Frame, s: Scene, subject: Subject?): Float {
        var score = 0f
        val captured = s.interest.sum(f) / s.interestTotal
        val density = captured / f.area

        val strongest = s.subjects.firstOrNull()?.strength ?: 0f
        if (subject != null) score += subjectScore(f, subject) - 2f * (strongest - subject.strength) else {
            // Viel Interessantes auf wenig Fläche, Schwerpunkt auf dem Goldenen Schnitt oder in der Mitte.
            // Gemessen an 17 000 von Menschen benoteten Ausschnitten passt Gold klar besser als die Drittelregel
            score += 0.8f * sqrt(captured) + 1.0f * min(density, 6f) / 6f + 0.4f * min(1f, (f.zoom - 1f) / 1.6f)
            val (cx, cy) = s.interest.centroid(f)
            val px = (cx - f.left) / f.width
            val py = (cy - f.top) / f.height
            score += 0.35f * bell(min(abs(px - 0.5f), min(abs(px - Grid.GOLD), abs(px - 1 + Grid.GOLD))), 0.09f)
            score += 0.25f * bell(min(abs(py - 0.52f), abs(py - 1 + Grid.GOLD)), 0.12f)
            score += 0.15f * s.depth(f)
            // Steht ein klares Motiv im Bild, dann gehört die Aufmerksamkeit ihm
            score -= 2.2f * strongest
        }

        // Unscharfes Nahes am Rand rahmt das ferne Motiv ein: Blätter, ein Zaun, eine Tür. Mitten davor steht es im Weg
        val view = subject?.view
        val framed = framed(f, view)
        if (view != null) score += FRAMED * framed - 2f * max(0f, view.front.mean(core(f)) - 0.15f)
        // Was als Rahmen dient, zählt nicht als Unruhe
        fun calm(plain: HeatMap, free: (Scene.View) -> HeatMap, of: (HeatMap) -> Float) =
            of(plain).let { a -> if (framed > 0f) a + framed * (min(a, of(free(view!!))) - a) else a }

        s.horizon?.let { h ->
            val y = (h.y - f.top) / f.height
            if (y in 0f..1f) {
                // Spannender Himmel bekommt zwei Drittel, langweiliger nur eins
                val best = if (s.skyWorth) abs(y - 1 + Grid.GOLD) else min(abs(y - Grid.GOLD), abs(y - 0.48f) + 0.03f)
                score += (if (subject == null) 0.6f else 0.25f) * h.strength * bell(best, 0.08f)
                if (y < 0.12f || y > 0.88f) score -= 0.4f * h.strength
            }
        }

        // Linien, die vom Rand ins Bild führen: ein kleiner Bonus, denn allein machen sie noch kein gutes Foto
        val lead = s.lines.maxOfOrNull { l -> l.within(f)?.leading()?.let { it.strength * min(1f, it.length / 0.6f) } ?: 0f } ?: 0f
        score += (if (subject == null) 0.5f else 0.2f) * lead

        // Ruhiger Rand: laut den Noten das Wichtigste überhaupt; oben abgeschnittene Dächer und Gipfel fallen am stärksten auf
        score -= EDGE * min(calm(s.interest, Scene.View::interest) { it.edgeShare(f) }, 1.5f)
        if (subject == null) score -= 0.7f * min(s.interest.cutAtTop(f), 1f)
        score -= 1.5f * max(0f, s.flat.mean(f) - 0.40f)
        // Eine halbe Wiese oder Straße im Bild macht jedes Foto langweilig
        score -= 3f * max(0f, s.ground.mean(f) - 0.40f)
        // Wandkante oder Pfosten, der am Rand ins Bild ragt
        score -= 5f * s.blocked.mean(f)
        score -= 2.5f * max(0f, calm(s.dark, Scene.View::dark) { it.mean(f) } - 0.35f)
        // Gestrüpp ist selten ein Motiv – außer es gibt sonst nichts
        score -= 2.5f * max(0f, calm(s.clutter, Scene.View::clutter) { it.mean(f) } - 0.30f)

        for (d in s.subjects) if (d !== subject && d.motif != Motif.BUILDING && d.motif != Motif.TREE) {
            val inside = inside(f, d.box)
            if (inside > 0.03f && inside < 0.9f && !d.cutOff) score -= 1.2f * d.strength
        }
        score -= 0.2f * max(0f, f.zoom - 4.5f)
        if (beheads(f, s)) score -= BEHEADED
        return score
    }

    private fun core(f: Frame) = Frame(f.left + 0.2f * f.width, f.top + 0.2f * f.height, 0.6f * f.width, 0.6f * f.height)

    /** 0..1: Liegt am Rand etwas viel Näheres, das den Blick aufs Motiv frei lässt? */
    private fun framed(f: Frame, view: Scene.View?): Float {
        if (view == null) return 0f
        val inner = core(f)
        val ring = (view.front.sum(f) - view.front.sum(inner)) / ((f.area - inner.area) * Scene.W * Scene.H)
        return smooth(ring / 0.16f) * smooth((0.75f - ring) / 0.2f) * smooth((0.22f - view.front.mean(inner)) / 0.14f)
    }

    private fun subjectScore(f: Frame, m: Subject): Float {
        val b = m.box
        val inside = inside(f, b)
        if (inside < 0.25f) return -3f
        var score = 3f * m.strength
        val rel = max(b.height / f.height, b.width / f.width)

        val cut = if (m.motif == Motif.PERSON) portraitCut(f, b) else null
        if (cut != null) score += cut
        else {
            score -= 4f * max(0f, 0.97f - inside)
            // Nichts klebt am Rand
            val air = min(min(b.left - f.left, f.right - b.right) / f.width, min(b.top - f.top, f.bottom - b.bottom) / f.height)
            if (air < 0.04f && !m.cutOff) score -= 0.5f
            score += if (m.motif == Motif.SUN) 1.0f * bell(ln(f.zoom / 1.9f), 0.35f) // die Sonne braucht Umgebung
            else 1.0f * bell(rel - (if (m.motif == Motif.BUILDING) 0.75f else 0.60f), 0.17f)
            // Ein Kranz auf dem Tisch wirkt erst, wenn man wirklich hinzoomt
            if (m.name != null && m.motif != Motif.PERSON) score -= NEAR * max(0f, 0.42f - rel)
            // Alles andere Kleine geht sonst in der Weite unter; ganz Fernes lässt sich nicht beliebig heranholen
            else if (m.motif in CLOSER) score -= NEAR * max(0f, min(0.40f, 5f * max(b.width, b.height)) - rel)
        }
        val sx = (b.centerX - f.left) / f.width
        score += 0.5f * bell(min(abs(sx - 0.5f), min(abs(sx - Grid.GOLD), abs(sx - 1 + Grid.GOLD))), 0.07f)
        // Wer zur Seite schaut, braucht dort Platz. In den Noten nur ein kleiner Unterschied, darum nur eine kleine Vorliebe
        score -= GAZE * m.gaze * (2 * sx - 1).coerceIn(-0.4f, 0.4f)
        return score
    }

    private fun inside(f: Frame, b: Frame): Float {
        val w = min(f.right, b.right) - max(f.left, b.left)
        val h = min(f.bottom, b.bottom) - max(f.top, b.top)
        return if (w <= 0 || h <= 0) 0f else w * h / b.area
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
        // Klassen aus ADE20K
        const val SKY = 2
        const val PERSON = 12
        val PLANTS = setOf(4, 9, 17, 29, 66, 72)
        val MEAL = setOf(120)
        val SEA = setOf(21, 26, 60, 109, 128)
        val ROOM = setOf(0, 3, 5, 7, 10, 14, 15, 18, 19, 22, 23, 24, 27, 28, 30, 31, 33, 35, 37, 44, 45, 47, 49, 50, 57, 64, 70, 71, 73, 85, 89, 107, 118, 124, 129)

        /** Wirkt erst aus der Nähe. Häuser, Bäume und die Sonne brauchen Umgebung. */
        val CLOSER = setOf(Motif.PERSON, Motif.ANIMAL, Motif.STATUE, Motif.VEHICLE, Motif.BOAT, Motif.TOWER, Motif.FOUNTAIN, Motif.FLOWER)
        const val NEAR = 5f

        /** Zweieinhalb- bis fünffach: Näher ran wird es auch mit dem Teleobjektiv unscharf. */
        val FAR_SIZES = floatArrayOf(0.4f, 0.31f, 0.25f, 0.2f)
        const val FAR_TASTED = 24

        /** Wer sich mehr mit einem schon gezeigten Vorschlag deckt, sieht aus wie dasselbe Foto. */
        const val FAR_OVERLAP = 0.28f
        /** Weiter als das ist es kein Fernblick mehr. Der weiteste im Raster, vom Feinschliff noch aufgezogen, passt gerade hinein. */
        const val FAR_WIDEST = 0.52f
        const val FAR_FINALISTS = 4

        /** So viele Lagen, eine weniger als probiert werden, siehe [fit]. */
        const val FIT_STEPS = 10
        const val STRIP_STEPS = 6

        /** So viele Punkte darf das ganze Motiv schwächer sein als das halbe. */
        /** Halbe Leute am Seitenrand: Mit 3 rückte zu oft Langweiliges nach (README, 3.5). */
        const val HALF = 1.5f

        /** Ab hier ist ein zerschnittenes Wort ein Grund, einen weiteren Vorschlag zu verschieben oder wegzulassen. */
        const val TEAR = 0.8f
        const val SLICED = 1f

        /** So viel zählt ein Schild als Motiv. */
        const val SIGN = 0.7f

        /** Kleinere Schilder gehören meist zum Haus dahinter. */
        const val SIGN_AREA = 0.035f

        /** So weit dürfen zwei Tafeln am selben Pfosten auseinanderhängen, gemessen an der höheren. */
        const val POST = 1f

        /** Abzug beim Feinschliff, wenn der Rand ein Wort durchschneidet. */
        const val TORN = 2.5f

        /** Halb abgeschnitten sieht das nach Versehen aus; bei Häusern und Bäumen ist ein Stück davon normal. */
        val WHOLE = setOf(Motif.PERSON, Motif.ANIMAL, Motif.STATUE, Motif.VEHICLE, Motif.BOAT, Motif.FLOWER, Motif.FOUNTAIN, Motif.FOOD, Motif.DECOR, Motif.OBJECT)

        /** Abzug, wenn ein Ausschnitt an dem vorbeigeht, was hier am meisten zählt. */
        const val MISSED = 4f

        /** Weiter wird beim Feinschliff nicht aufgemacht, sonst ändert sich gegenüber dem Sucherbild nichts. */
        const val WIDEST = 0.78f

        const val SOFT = 0.02f

        /** So knapp ist fast gleichauf, siehe [preferLife]. */
        const val TIE = 1.4f
        const val TIE_SEEN = 0.2f
        /** So groß muss es im weiten Bild sein, damit man es ohne Suchen sieht. */
        const val SEEN = 0.13f
        /** Ab hier lohnt sich ein Fund in einem fertigen Foto: 80 von 100 sind dann brauchbar. */
        const val FIND_SCORE = 4f
        const val TREASURE = 0.78f

        /** Ab hier lohnt die gründliche Suche nach [glance]: Von 450 Fotos bleiben 6 von 10 übrig und 53 von 55 Schätzen. */
        const val WORTH_DIGGING = 0.5f

        /** An 443 Fotos liegt ein Drittel darunter, aber nur eines von hundert mit wirklich guten Aussichten. */
        const val BLAND = -0.3f

        /** Neun mittlere Ausschnitte. Auch ganz große und ganz kleine anzusehen sagte nichts Besseres voraus. */
        val GLANCES = List(9) { Frame(0.275f * (it % 3), 0.275f * (it / 3), 0.45f, 0.45f) }
        const val BEHEADED = 3f
        const val TREASURE_SCORE = 7.5f
        const val TASTE_SHARE = 0.12f
        /** So viel schöner muss ein enger Fund in einem Videobild sein als das ganze Bild. */
        const val FIND_LEAD = 0.03f
        const val LIFE_BEAUTY = 0.45f
        /** Weitere Vorschläge ohne klares Motiv müssen dem Geschmack mindestens so gut gefallen. */
        const val FILLER = -0.7f
        val FLYING = setOf("Flugzeug", "Drachen")
        const val WIDE = 0.55f
        const val MIDDLE = 0.33f
        /** Jeder wievielte freie Platz der Endrunde geht an weite und an mittlere Ausschnitte. */
        const val SEATS = 4
        /** Beim zweiten Blick: höchstens so weit noch heran, und so viel besser muss es sein. */
        const val CLOSER_ZOOM = 2.4f
        const val CLOSER_GAIN = 0.8f

        /** Bonus für einen Rahmen aus etwas Nahem. */
        const val FRAMED = 1.2f

        /** Abzug für Unruhe am Bildrand. */
        const val EDGE = 0.7f

        /** Vorliebe für Platz in Blickrichtung. */
        const val GAZE = 0.8f

        /** So viele eigene Vorschläge darf [Models.place] in die Endrunde schicken, und wie weit sie sich decken dürfen. */
        const val PLACED = 6
        const val PLACE_OVERLAP = 0.5f
        const val PLACE_STEP = 0.143f

        /** Kleiner hat das Netz beim Lernen keine Ausschnitte gesehen. */
        const val PLACE_SMALLEST = 0.18f

        /** Siehe [ranks]. */
        val FIT_SIZES = floatArrayOf(0.8f, 0.88f, 0.94f, 1f, 1.07f, 1.15f, 1.27f)
        const val FIT_STEP = 0.055f
        const val FIT_TASTED = 16
        /** Netz, Zuschnitt, Regeln, zerschnittene Wörter, Größe, Blickfänge, Abstand, halbe Dinge: für die Vorauswahl und für die Wahl mit [FIT_EYE]. */
        val FIT_FIRST = floatArrayOf(0.169f, 0.254f, 0.067f, -0.506f, 0.550f, 0.370f, -1.812f, -0.399f)
        val FIT_LAST = floatArrayOf(0.067f, 0.178f, 0.107f, -0.463f, 1.135f, 0.430f, -1.804f, -0.556f)
        const val FIT_EYE = 0.893f
        /** Abzug für halbe Leute am Rand, von Hand gesetzt: an 226 Szenen mit Leuten 30-mal besser, 15-mal schlechter, siehe README 6.2. */
        const val FIT_HALVED = 0.6f
        const val RANK_EYE = 12.3f
        const val RANK_PLACE = 1.45f
        const val RANK_CROP = 1.04f
        const val RANK_BEAUTY = 13.2f
        const val RANK_RULE = 0.8f

        const val MIN_ZOOM = 1.25f
        const val MAX_SUBJECTS = 4
        const val CHOSEN = 24

        /** So viele benotet am Ende auch die Gestaltungs-KI. */
        const val FINALISTS = 12

        /** Bei den Schätzen zählt nur der eine beste. */
        const val BRIEF_FINALISTS = 8
        const val VARIED = 0.4f
        const val SURE = 2
        /** So viele Ausschnitte je Platz der Endrunde sieht sich der Geschmack vorher an. */
        const val HEAT = 2
        const val HEAT_OVERLAP = 0.8f
        const val BEAUTY_WEIGHT = 9f
        const val RULE_WEIGHT = 1f
        /** Wie stark der gelernte Geschmack zählt, siehe [Models.taste]. */
        const val TASTE_WEIGHT = 4f

        /** Gewicht des Ausschnitt-Netzes gegen die Regeln; gemessen an Fotos mit Noten von Menschen. */
        const val CROP_WEIGHT = 2.5f

        /** Ab hier zeigen zwei Rahmen dieselbe Stelle. */
        const val SAME_PLACE = 0.45f

        /** Ab hier ist ein Ausschnitt deutlich enger oder weiter als der gezeigte, und so viel müssen beide gemeinsam haben. */
        const val CLOSER_BY = 0.88f
        const val WIDER_BY = 1.14f
        const val WITHIN = 0.7f

        /** Ab hier wirken zwei Ausschnitte wie dasselbe Foto, auch von verschiedenen Stellen. */
        const val TWIN = 0.93f

        /** Ein Fund im fertigen Foto muss sich lohnen, ein Hauch näher ist keiner. */
        const val NEW_ZOOM = 1.35f
        /** Darunter fällt weicher Hintergrund kaum auf, und oft ist er dort gewollt. */
        const val BLUR_SHOWS = 1.6f

        /** So viel besser muss ein Zuschnitt beim Auffrischen mindestens sein. */
        const val SURE_GAIN = 1f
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

/** Ein mögliches Motiv. [cutOff] = ragt links oder rechts aus dem Kamerabild. */
class Subject(val motif: Motif, val box: Frame, val strength: Float, val name: String? = null) {
    /** Was deutlich näher ist als dieses Motiv; null = nichts oder unbekannt. */
    var view: Scene.View? = null

    /** Wohin die Person schaut: -1 links, 1 rechts, 0 zur Kamera oder unklar. */
    var gaze = 0

    val cutOff = (box.left < 0.015f || box.right > 0.985f) && motif != Motif.BUILDING && motif != Motif.DETAIL && motif != Motif.TREE && motif != Motif.SUN
}

class Scene(
    val interest: HeatMap,
    val flat: HeatMap,
    val dark: HeatMap,
    val clutter: HeatMap,
    val ground: HeatMap,
    val blocked: HeatMap,
    private val warm: HeatMap,
    private val light: HeatMap,
    private val clipped: HeatMap,
    val horizon: Horizon?,
    val subjects: List<Subject>,
    val lines: List<Line> = emptyList(),
    /** Jeder Mensch einzeln; in [subjects] sind Gruppen zusammengefasst. */
    val people: List<Frame> = emptyList(),
) {
    /** [front]: alles, was deutlich näher ist als ein Motiv. Die anderen Karten sind dort leer. */
    class View(val front: HeatMap, val interest: HeatMap, val dark: HeatMap, val clutter: HeatMap)

    /** [near] wie bei [Models.depth]: Breite, Höhe, Nähe. */
    internal fun look(near: Triple<Int, Int, FloatArray>) {
        val (w, h, v) = near
        val n = FloatArray(W * H) { v[((it / W + 0.5f) * h / H).toInt() * w + ((it % W + 0.5f) * w / W).toInt()] }
        for (s in subjects) {
            // Nur die Mitte des Kastens: Am Rand gehört schon viel zum Hintergrund
            val b = s.box
            val inside = (0 until W * H).filter { i -> abs((i % W + 0.5f) / W - b.centerX) < max(b.width * 0.3f, 0.6f / W) && abs((i / W + 0.5f) / H - b.centerY) < max(b.height * 0.3f, 0.6f / H) }
            if (inside.isEmpty()) continue
            val at = inside.map { n[it] }.sorted()[inside.size / 2]
            val front = FloatArray(W * H) { if (n[it] > at + 0.2f) 1f else 0f }
            // Der Boden vor den Füßen wird auch immer näher, ist aber kein Rahmen
            for (i in front.indices) if (ground.v[i] > 0f) front[i] = 0f
            if (front.sum() < 0.01f * W * H) continue
            fun free(m: HeatMap) = HeatMap(W, H, FloatArray(W * H) { m.v[it] * (1 - front[it]) })
            s.view = View(HeatMap(W, H, front), free(interest), free(dark), free(clutter))
        }
    }

    /** Was OWL-ViT an jeder Stelle innen sieht, siehe [Models.place]; null, wenn es das Bild nicht kennt. */
    internal var sense: FloatArray? = null

    /** Lesbare Schriftzeilen, erst gesucht, wenn jemand sie braucht. */
    internal var text: Lazy<List<Frame>> = lazyOf(emptyList())
    internal val writing get() = text.value

    val interestTotal = max(interest.total(), 1e-3f)

    /** Lohnt sich der Himmel? Warmes Licht über dem Horizont. */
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

    /** Ist es im Motiv viel dunkler als direkt daneben? */
    fun backlit(b: Frame): Boolean {
        val around = Frame(max(0f, b.left - 0.5f * b.width), b.top, min(1f, b.right + 0.5f * b.width) - max(0f, b.left - 0.5f * b.width), b.height)
        val beside = (light.mean(around) * around.area - light.mean(b) * b.area) / max(around.area - b.area, 1e-4f)
        return light.mean(b) < 0.38f && beside - light.mean(b) > 0.28f
    }

    /** Ausschnitt ohne einzelnes Hauptmotiv. */
    fun motifOf(f: Frame): Motif = when {
        warm.mean(f) > 0.10f -> Motif.SUNSET
        horizon != null && horizon.strength > 0.45f && horizon.y in f.top..f.bottom -> Motif.HORIZON
        else -> Motif.DETAIL
    }

    companion object {
        const val W = 96
        const val H = 128
        private const val OUTLINE = 0.5f

        // Klassen aus ADE20K
        private const val SKY = 2
        private const val TREE = 4
        private const val PERSON = 12
        private const val TOWER = 84
        private const val STATUE = 132
        private val LIVING = setOf(Motif.PERSON, Motif.ANIMAL, Motif.STATUE)
        private val GROUND = setOf(3, 6, 9, 11, 13, 29, 46, 52, 91, 94)
        private val DISTRACTING = setOf(36, 43, 87, 93, 100, 123, 136, 138, 144) // Schilder, Masten, Mülleimer
        private val WALLS = setOf(0, 1, 14, 18, 25, 42, 93)
        private val LAMPS = setOf(36, 82, 87, 93)
        private val GREENERY = setOf(4, 17, 32, 72)
        private val MOTIFS: Map<Int, Motif> = buildMap {
            put(132, Motif.STATUE)
            put(104, Motif.FOUNTAIN)
            put(113, Motif.FOUNTAIN)
            put(84, Motif.TOWER)
            put(61, Motif.BRIDGE)
            put(66, Motif.FLOWER)
            put(12, Motif.PERSON)
            put(126, Motif.ANIMAL)
            for (c in listOf(20, 80, 83, 102, 116, 127)) put(c, Motif.VEHICLE)
            for (c in listOf(76, 103)) put(c, Motif.BOAT)
            for (c in listOf(1, 25, 48, 79)) put(c, Motif.BUILDING)
            for (c in listOf(69, 119, 120, 135, 148, 149, 98, 125)) put(c, Motif.OBJECT)
        }

        fun analyse(img: RgbImage, saliency: FloatArray, segments: IntArray, detections: List<Detection>, spots: List<Detection> = emptyList()): Scene {
            val n = W * H
            val cls = IntArray(n) { i ->
                val g = Models.SEGMENT_SIZE
                segments[((i / W + 0.5f) * g / H).toInt() * g + ((i % W + 0.5f) * g / W).toInt()]
            }
            val fine = img.resample(Frame.FULL, W * 4, H * 4)
            val fw = W * 4
            val lum = FloatArray(n * 16) { i ->
                val p = fine.pixels[i]
                (0.299f * (p shr 16 and 255) + 0.587f * (p shr 8 and 255) + 0.114f * (p and 255)) / 255f
            }
            val l = FloatArray(n)
            val u = FloatArray(n)
            val v = FloatArray(n)
            val detail = FloatArray(n)
            for (y in 0 until H * 4) for (x in 0 until fw) {
                val c = (y / 4) * W + x / 4
                val i = y * fw + x
                val p = fine.pixels[i]
                l[c] += lum[i] / 16
                u[c] += ((p shr 16 and 255) / 255f - lum[i]) / 16 // Rot-Anteil
                v[c] += ((p and 255) / 255f - lum[i]) / 16 // Blau-Anteil
                if (x + 1 < fw && y + 1 < H * 4) detail[c] += (abs(lum[i + 1] - lum[i]) + abs(lum[i + fw] - lum[i])) / 16
            }

            // Seltene Farben fallen auf
            val bins = HashMap<Int, Int>()
            fun bin(i: Int) = (l[i] * 7.99f).toInt() * 400 + ((u[i] + 1) * 10).toInt() * 20 + ((v[i] + 1) * 10).toInt()
            for (i in 0 until n) bins.merge(bin(i), 1, Int::plus)
            val rare = blur(FloatArray(n) { i -> 1f - min(1f, bins.getValue(bin(i)) / (0.10f * n)) }, 2)

            val warm = FloatArray(n) { i -> if (l[i] > 0.45f && u[i] > 0.06f && u[i] - v[i] > 0.22f && cls[i] == SKY) 1f else 0f }
            val sal = resize(saliency, Models.SALIENCY_SIZE)
            val calm = blur(detail, 1)

            // Feine Umrisse vor hellem Himmel: Palmen, ein Pier, Türme. Dunkel, aber genau das macht das Bild
            val outline = FloatArray(n) { i ->
                val x = i % W
                val y = i / W
                if (cls[i] == SKY && detail[i] < 0.03f) return@FloatArray 0f
                var above = 0
                for (dy in 1..5) for (dx in -2..2) if (y >= dy && x + dx in 0 until W && cls[i - dy * W + dx] == SKY && l[i - dy * W + dx] > 0.3f) above++
                if (above < 6) 0f else min(1f, calm[i] / 0.09f) * (if (cls[i] in DISTRACTING) 0.3f else 1f)
            }

            /** Wie sehr es sich lohnt, dorthin zu schauen – nach Art der Sache. */
            fun worth(i: Int) = when {
                warm[i] > 0f -> 1f
                cls[i] == SKY -> 0.15f
                cls[i] in GREENERY -> 0.25f
                cls[i] in GROUND -> 0.3f
                cls[i] in DISTRACTING -> 0.15f
                else -> 0.4f + 0.6f * (MOTIFS[cls[i]]?.weight ?: 0.5f)
            }
            val interest = FloatArray(n) { i ->
                val vivid = min(1f, sqrt(u[i] * u[i] + v[i] * v[i]) * 3f)
                val lit = min(1f, l[i] / 0.25f) // Im Dunkeln sieht man nichts
                val known = if ((MOTIFS[cls[i]]?.weight ?: 0f) > 0.65f) 0.5f else 0f
                worth(i) * lit * (0.9f * sal[i] + 0.7f * rare[i] * rare[i] * (0.4f + 0.6f * vivid) + 0.6f * warm[i] + known) + OUTLINE * outline[i]
            }

            val subjects = findSubjects(cls, sal, l, detections, spots)
            // Grundrauschen abziehen, damit große leere Flächen nicht durch ihre Größe gewinnen
            val floor = percentile(interest, 0.4f)
            for (i in 0 until n) interest[i] = max(0f, interest[i] - floor)

            val flat = FloatArray(n) { i -> if (calm[i] < 0.012f && rare[i] < 0.5f && warm[i] == 0f) 1f else 0f }
            val clutter = FloatArray(n) { i ->
                if (cls[i] in GREENERY) (if (calm[i] > 0.05f) 1f else 0.4f) else if (cls[i] in DISTRACTING) 0.8f else 0f
            }
            return Scene(
                HeatMap(W, H, interest), HeatMap(W, H, flat),
                HeatMap(W, H, FloatArray(n) { i -> if (l[i] < 0.14f) 1f else 0f }),
                HeatMap(W, H, clutter), HeatMap(W, H, FloatArray(n) { i -> if (cls[i] in GROUND) 1f else 0f }), HeatMap(W, H, blocked(cls, calm)), HeatMap(W, H, warm), HeatMap(W, H, l),
                HeatMap(W, H, FloatArray(n) { i -> if (l[i] > 0.97f) 1f else 0f }),
                findHorizon(l, u, v), subjects, Lines.find(img), detections.filter { d -> d.motif == Motif.PERSON && d.score > 0.5f && spots.none { it.name == SCREEN && covered(d.box, it.box) > 0.8f } }.map { it.box },
            )
        }

        /** Glatte Flächen, die fast über die ganze Höhe vom Seitenrand hereinragen. */
        private fun blocked(cls: IntArray, calm: FloatArray): FloatArray {
            val out = FloatArray(W * H)
            for (side in 0..1) {
                val columns = (0 until W * 2 / 5).map { if (side == 0) it else W - 1 - it }.takeWhile { x ->
                    (0 until H).count { y -> cls[y * W + x] in WALLS && calm[y * W + x] < 0.02f } > H * 0.55f
                }
                if (columns.size < 3) continue
                val inner = columns.last() + (if (side == 0) 4 else -4)
                for (x in minOf(inner, columns.first())..maxOf(inner, columns.first())) for (y in 0 until H) out[y * W + x] = 1f
            }
            return out
        }

        /** Motive aus der Objekterkennung, aus zusammenhängenden Flächen einer Klasse und aus dem Blickfang. */
        private fun findSubjects(cls: IntArray, sal: FloatArray, light: FloatArray, detections: List<Detection>, spots: List<Detection>): List<Subject> {
            val found = mutableListOf<Subject>()
            fun add(motif: Motif, box: Frame, sure: Float, name: String? = null, value: Float = motif.weight) {
                if (found.any { it.box.overlap(box) > 0.45f || (it.motif == motif && covered(box, it.box) > 0.7f) }) return
                if (motif == Motif.DETAIL && found.any { it.motif.weight > 0.7f && covered(box, it.box) > 0.7f }) return
                val size = min(1f, sqrt(box.area) / 0.35f)
                val central = 1f - 0.35f * min(1f, 2 * abs(box.centerX - 0.5f))
                found += Subject(motif, box, value * sure * (0.45f + 0.55f * size) * central, name)
            }
            val nice = spots.filter { it.value > 0 }
            val plain = spots.filter { it.value == 0f }
            /** Tisch, Spüle, Schrank: fällt vielleicht auf, ist aber kein Foto wert. */
            fun ordinary(box: Frame) = plain.any { it.box.overlap(box) > 0.5f } && nice.none { it.box.overlap(box) > 0.4f }
            // Statuen sehen für die Objekterkennung wie Menschen aus
            val screens = plain.filter { it.name == SCREEN }
            fun onScreen(box: Frame) = screens.any { covered(box, it.box) > 0.8f }
            val seen = detections.filter { it.box.area > 0.0003f && !onScreen(it.box) }.map {
                if (it.motif == Motif.PERSON && share(cls, it.box, STATUE) > share(cls, it.box, PERSON)) it.copy(motif = Motif.STATUE) else it
            }
            // Wer zusammensteht, gehört zusammen aufs Bild (Reiter und Pferd, Eltern und Kind)
            val (living, things) = seen.partition { it.motif in LIVING }
            for (g in groups(living)) {
                val box = g.map { it.box }.reduce(::union)
                if (box.area > 0.0025f) add(g.maxBy { it.box.area * it.motif.weight }.motif, box, min(1f, g.maxOf { it.score } + 0.2f))
            }
            // Alles Schöne, das keine feste Liste kennt. Kleines darf hier auch gewinnen: Man zoomt ja hin
            for (d in nice.filter { it.box.area > 0.002f && it.box.area < 0.6f && !onScreen(it.box) }.sortedByDescending { it.score * it.value }) {
                add(d.motif, d.box, sqrt(min(1f, d.score / 0.35f)), d.name, d.value * (1.25f - 0.25f * min(1f, sqrt(d.box.area) / 0.35f)))
            }
            for (d in things.filter { !ordinary(it.box) }.filter { it.box.area > (if (it.motif == Motif.VEHICLE || it.motif == Motif.BOAT) 0.0012f else 0.004f) }.sortedByDescending { it.score * it.motif.weight }) add(d.motif, d.box, min(1f, d.score + 0.2f), d.name)

            for (blob in blobs { MOTIFS[cls[it]] == Motif.BUILDING || cls[it] == TOWER }) {
                val b = blob.box
                val tall = b.height * 4 > 1.7f * b.width * 3
                if (blob.cells < 0.03f * cls.size) continue
                // Eine Häuserzeile quer durchs Bild ist Hintergrund, kein einzelnes Motiv
                if (b.width > 0.75f && b.height < 0.45f) continue
                // Eine angeschnittene Hauswand am Rand ist kein Motiv
                if (b.width < 0.45f && (b.left < 0.05f || b.right > 0.95f)) continue
                add(if (tall && b.top > 0.015f) Motif.TOWER else Motif.BUILDING, b, 0.9f)
            }
            val group = Array(cls.size) { MOTIFS[cls[it]].takeIf { m -> m != Motif.BUILDING } }
            for (motif in MOTIFS.values.toSet() - Motif.BUILDING) {
                for (blob in blobs { group[it] == motif }) if (blob.cells > 0.005f * cls.size) add(motif, blob.box, 0.9f)
            }
            // Die Sonne selbst: kleiner, ganz heller Fleck am Himmel
            // Mehrere solche Flecken sind helle Wolken.
            val spots = blobs { light[it] > 0.96f && cls[it] == SKY }.filter { it.cells >= 4 }
            spots.singleOrNull()?.let { blob ->
                val b = blob.box
                val inside = b.left > 0.01f && b.right < 0.99f && b.top > 0.02f
                val round = b.width * 3 / (b.height * 4) in 0.5f..2f
                if (inside && round && b.width < 0.2f && ring(light, b) < 0.86f) found += Subject(Motif.SUN, b, 0.55f)
            }
            // Leuchtende Laternen im Dunkeln
            if (light.average() < 0.3) for (blob in blobs { cls[it] in LAMPS }) {
                val b = blob.box
                var brightest = 0f
                for (y in (b.top * H).toInt() until (b.bottom * H).toInt()) for (x in (b.left * W).toInt() until (b.right * W).toInt()) brightest = max(brightest, light[y * W + x])
                if (b.height > 0.06f && brightest > 0.75f) add(Motif.LIGHT, b, 1f)
            }
            for (blob in blobs { sal[it] > 0.5f && cls[it] != SKY && cls[it] !in GREENERY }) {
                val share = blob.cells / cls.size.toFloat()
                if (share > 0.006f && share < 0.5f && !ordinary(blob.box) && !onScreen(blob.box)) add(Motif.DETAIL, blob.box, if (nice.isEmpty()) 1f else 0.7f)
            }
            // Ein einzelner schöner Baum zählt nur, wenn sonst nichts da ist
            if (found.none { it.strength > 0.3f }) for (blob in blobs { cls[it] == TREE }) {
                if (blob.cells > 0.04f * cls.size && blob.box.width < 0.75f && blob.box.height > 0.2f) add(Motif.TREE, blob.box, 1f)
            }
            return found.filter { it.motif in LIVING || it.box.width < 0.9f || it.box.height < 0.9f }.sortedByDescending { it.strength }
        }

        internal fun covered(a: Frame, by: Frame): Float {
            val w = min(a.right, by.right) - max(a.left, by.left)
            val h = min(a.bottom, by.bottom) - max(a.top, by.top)
            return if (w <= 0 || h <= 0) 0f else w * h / a.area
        }

        internal fun union(a: Frame, b: Frame): Frame {
            val left = min(a.left, b.left)
            val top = min(a.top, b.top)
            return Frame(left, top, max(a.right, b.right) - left, max(a.bottom, b.bottom) - top)
        }

        private fun share(cls: IntArray, b: Frame, wanted: Int): Float {
            var hits = 0
            for (y in (b.top * H).toInt() until min(H, (b.bottom * H).toInt())) {
                for (x in (b.left * W).toInt() until min(W, (b.right * W).toInt())) if (cls[y * W + x] == wanted) hits++
            }
            return hits / (b.area * W * H)
        }

        /** Fasst Menschen, Tiere und Statuen zusammen, die sich berühren und ähnlich groß im Bild sind. */
        private fun groups(all: List<Detection>): List<List<Detection>> {
            val left = all.sortedByDescending { it.box.area }.toMutableList()
            val out = mutableListOf<List<Detection>>()
            while (left.isNotEmpty()) {
                val g = mutableListOf(left.removeAt(0))
                do {
                    val near = left.filter { d ->
                        g.any { o ->
                            val gapX = max(d.box.left, o.box.left) - min(d.box.right, o.box.right)
                            val gapY = max(d.box.top, o.box.top) - min(d.box.bottom, o.box.bottom)
                            // Eine Herde oder Gruppe: Abstand höchstens anderthalb Körperlängen, ähnlich groß
                            val herd = 1.5f * max(min(d.box.width, o.box.width), min(d.box.height, o.box.height) * 0.6f)
                            val alike = d.box.area > 0.35f * o.box.area
                            (gapX < 0.02f && gapY < 0.02f && d.box.area > 0.12f * o.box.area) || (alike && gapX < herd && gapY < 0.03f)
                        }
                    }
                    g += near
                    left -= near
                } while (near.isNotEmpty())
                out += g
            }
            return out
        }

        /** Mittlere Helligkeit rund um einen Fleck. */
        private fun ring(light: FloatArray, b: Frame): Float {
            var sum = 0f
            var n = 0
            val x0 = (b.left * W).toInt() - 8
            val x1 = (b.right * W).toInt() + 8
            val y0 = (b.top * H).toInt() - 8
            val y1 = (b.bottom * H).toInt() + 8
            for (y in max(0, y0)..min(H - 1, y1)) for (x in max(0, x0)..min(W - 1, x1)) {
                if (x < x0 + 3 || x > x1 - 3 || y < y0 + 3 || y > y1 - 3) {
                    sum += light[y * W + x]
                    n++
                }
            }
            return sum / max(n, 1)
        }

        private class Blob(val cells: Int, val box: Frame)

        private fun blobs(member: (Int) -> Boolean): List<Blob> {
            val seen = BooleanArray(W * H)
            val stack = IntArray(W * H)
            val out = mutableListOf<Blob>()
            for (start in 0 until W * H) {
                if (seen[start] || !member(start)) continue
                var top = 0
                stack[top++] = start
                seen[start] = true
                var cells = 0
                var x0 = W
                var x1 = 0
                var y0 = H
                var y1 = 0
                while (top > 0) {
                    val i = stack[--top]
                    val x = i % W
                    val y = i / W
                    cells++
                    x0 = min(x0, x)
                    x1 = max(x1, x)
                    y0 = min(y0, y)
                    y1 = max(y1, y)
                    fun visit(j: Int) {
                        if (!seen[j] && member(j)) {
                            seen[j] = true
                            stack[top++] = j
                        }
                    }
                    if (x > 0) visit(i - 1)
                    if (x < W - 1) visit(i + 1)
                    if (y > 0) visit(i - W)
                    if (y < H - 1) visit(i + W)
                }
                out += Blob(cells, Frame(x0.toFloat() / W, y0.toFloat() / H, (x1 - x0 + 1f) / W, (y1 - y0 + 1f) / H))
            }
            return out.sortedByDescending { it.cells }.take(6)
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
    }
}

/** So breit ist der Rahmen von [Composer.probe], wenn genau gerechnet wird. */
const val PROBED = 0.315f
