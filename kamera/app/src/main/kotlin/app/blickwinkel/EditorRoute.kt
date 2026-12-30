package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import app.blickwinkel.composer.FaceLight
import app.blickwinkel.composer.Format
import app.blickwinkel.composer.Frame
import app.blickwinkel.composer.Layers
import app.blickwinkel.composer.Splash
import app.blickwinkel.composer.Leveling
import app.blickwinkel.composer.Look
import app.blickwinkel.composer.Palette
import app.blickwinkel.composer.Patch
import app.blickwinkel.composer.Proposal
import app.blickwinkel.composer.Stroke
import app.blickwinkel.composer.Tilt
import app.blickwinkel.composer.ZoneRetoucher
import java.util.Date
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private enum class Extra { VIDEO, CAPTION, CAROUSEL, DOUBLE }

/** [from]: Das Foto ist eben erst entstanden und zeigt sich zuerst als Abzug; das Wort steht dort auf dem Weg zurück. null = gleich in den Editor. */
@Composable
internal fun ResultRoute(uri: Uri, placeholder: Bitmap?, propose: suspend (Bitmap, Format) -> List<Proposal>, depth: suspend (Bitmap) -> Layers?, like: suspend (Bitmap, Template, Boolean) -> Proposal?, erase: suspend (Bitmap, Stroke) -> Patch?, hunt: suspend (Bitmap, Int) -> List<Proposal>?, bystanders: suspend (Bitmap) -> List<Frame>, from: String? = null, onNext: (() -> Unit)? = null, load: suspend (Context, Uri, Int) -> Bitmap = { c, u, side -> PhotoStore.load(c, u, side) }, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val remover = rememberRemover { onBack() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var steps by remember(uri) { mutableStateOf(Steps(Library.edit(context, uri))) }
    val edit = steps.now
    /** Die Filter, die sich hier jemand selbst ausgesucht hat, siehe [Likes.chose]. */
    var picked by rememberSaveable(uri) { mutableStateOf(emptySet<String>()) }
    var offers by remember(uri) { mutableStateOf(emptyList<Proposal>()) }
    /** Licht auf die Gesichter in diesem Foto, sobald die Vorschläge da sind. */
    var light by remember(uri) { mutableStateOf<FaceLight?>(null) }
    /** Filter gewählt, bevor [light] bekannt war: Es kommt dann still nach. */
    var unlit by remember(uri) { mutableStateOf(false) }
    var ready by remember(uri) { mutableStateOf<List<Pair<Proposal, Bitmap>>?>(null) }
    /** Jede Änderung von Hand ist ein Schritt, den man zurücknehmen kann. */
    fun change(to: Edit) {
        // Wer an einem älteren Foto den Filter wechselt, bekommt auch das Licht aufs Gesicht. Nur die Stärke zu ändern ist kein Wechsel
        val fresh = to.face == null && !to.plain && (to.look != steps.now.look || to.palette != steps.now.palette)
        if (fresh && ready == null) unlit = true
        val e = if (fresh) to.copy(face = light) else to
        picked = Likes.chose(picked, steps.now, e, offers)
        // Selbst gewähltes Original bleibt eins, auch in Collage und Beitrag, siehe [shared]
        if (e.look == Look.ORIGINAL && steps.now.look != Look.ORIGINAL) Library.chosen(context, uri)
        steps = steps.to(e, SystemClock.uptimeMillis())
    }
    var doing by remember { mutableStateOf<Doing?>(null) }
    val imported = remember(uri) { Library.isImported(context, uri) }
    var editing by rememberSaveable(uri) { mutableStateOf(from == null) }
    var isNew by remember(uri) { mutableStateOf(Library.isNew(context, uri)) }
    val tilt = remember(uri) { PhotoStore.tiltOf(context, uri) }
    val canStraighten = crooked(tilt)
    // Wie das ganze Foto liegt. Am Regler ziehen soll nicht bei jedem Schritt alle Vorschläge neu rechnen
    var placed by remember(uri) { mutableStateOf(edit.placed) }
    LaunchedEffect(uri, edit.placed) {
        val want = edit.placed
        if (placed.upright != want.upright || placed.tilt != want.tilt) delay(500)
        placed = want
    }
    val raw by produceState<Bitmap?>(null, uri) {
        value = try {
            load(context, uri, 1600)
        } catch (e: Exception) { // gelöscht oder Leseerlaubnis weg
            // Schon weitergegangen, bevor es geladen war: Da fehlt nichts
            if (e is CancellationException) throw e
            Toast.makeText(context, "Das Foto ist nicht mehr da.", Toast.LENGTH_LONG).show()
            onBack()
            null
        }
    }
    // Das ganze Foto ohne Filter, aber ohne das schon Weggeputzte. Darauf bauen alle Vorschläge auf
    val cleaned by produceState<Pair<Bitmap, List<Spot>>?>(null, raw, edit.spots) {
        val spots = edit.spots
        value = raw?.let { r -> withContext(Dispatchers.IO) { PatchStore.apply(context, uri, r, spots) } to spots }
    }
    val pic = cleaned?.first
    // Einmal gerechnet und gemerkt
    val layers by produceState<Layers?>(null, pic) {
        val (r, spots) = cleaned ?: return@produceState
        val known = withContext(Dispatchers.IO) { DepthStore.load(context, uri, spots) }
        // Karten von vor 2.3 wissen noch nicht, was das Motiv ist, die von vor 3.8 nichts vom Himmel und die von vor 5.6 nicht, was zur Person gehört
        // Bis die neue da ist, gilt die alte, sonst stünde ein schon weiches Foto erst einmal scharf da
        value = known
        if (known == null || known.subject == null || known.sky == null || !known.looked) depth(r)?.let {
            withContext(Dispatchers.IO) { DepthStore.save(context, uri, it, spots) }
            // Jetzt sieht dieselbe Bearbeitung anders aus und darf noch einmal in die Galerie
            if (known != null && it.person != null) Library.changed(context, uri)
            value = it
        }
    }
    val previews by produceState(emptyMap<Look, Bitmap>(), pic, placed, edit.format, edit.tall, edit.mood, edit.face, edit.look, edit.palette, light) {
        val r = pic ?: return@produceState
        val b = PhotoStore.cut(PhotoStore.level(r, tilt, placed), placed.copy(format = edit.format, cropX = edit.cropX, cropY = edit.cropY, cropZoom = edit.cropZoom, tall = edit.tall))
        val small = Bitmap.createScaledBitmap(b, 200, max(1, 200 * b.height / b.width), true)
        // Der gerade gewählte sieht aus wie das Foto, die anderen so, wie es nach dem Antippen wäre
        for (l in Look.entries) value = value + (l to PhotoStore.applyLook(small, l, mood = edit.mood, face = edit.face ?: light.takeIf { l != edit.look || edit.palette != null }))
    }
    var own by remember { mutableStateOf(Library.filters(context)) }
    val ownPreviews by produceState(emptyMap<OwnFilter, Bitmap>(), pic, own, placed, edit.format, edit.tall, edit.face, edit.palette, light) {
        val r = pic ?: return@produceState
        if (own.isEmpty()) return@produceState
        val b = PhotoStore.cut(PhotoStore.level(r, tilt, placed), placed.copy(format = edit.format, cropX = edit.cropX, cropY = edit.cropY, cropZoom = edit.cropZoom, tall = edit.tall))
        val small = Bitmap.createScaledBitmap(b, 200, max(1, 200 * b.height / b.width), true)
        for (f in own) value = value + (f to PhotoStore.applyLook(small, Look.AUTO, palette = f.palette, face = edit.face ?: light.takeIf { f.palette != edit.palette }))
    }
    var learning by remember { mutableStateOf(false) }
    val learn = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { from ->
        if (from != null) scope.launch {
            learning = true
            try {
                val f = Library.addFilter(context, withContext(Dispatchers.Default) { Palette.of(PhotoStore.rgb(PhotoStore.load(context, from, 700))) })
                own = Library.filters(context)
                change(steps.now.use(f.palette))
                Toast.makeText(context, "Gespeichert als „${f.name}“. Halte ihn gedrückt, um ihn zu löschen.", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Toast.makeText(context, "Das Bild ließ sich nicht öffnen.", Toast.LENGTH_LONG).show()
            } finally {
                learning = false
            }
        }
    }
    // So, wie fotografiert wurde. Instagram zeigt 3:4 inzwischen ganz, dafür muss nichts mehr weg
    // Hochkant aus einem Querfoto kennen die Vorschläge nicht, sie kämen als schmaler Querstreifen
    val target = remember(uri) { edit.format.takeUnless { edit.tall } ?: Format.CLASSIC }
    LaunchedEffect(pic, placed) {
        ready = null
        val r = pic ?: return@LaunchedEffect
        val b = PhotoStore.cut(PhotoStore.level(r, tilt, placed), placed)
        val small = Bitmap.createScaledBitmap(b, max(1, b.width / 3), max(1, b.height / 3), true)
        // Mit Vorbild fotografiert: Zuschnitt und Farben von dort stehen ganz vorn
        val model = Library.template(context, uri)?.let { (id, flip) -> withContext(Dispatchers.IO) { Templates.find(context, id) }?.let { like(b, it, flip) } }
        val usual = propose(b, target)
        light = usual.firstNotNullOfOrNull { it.face }
        val found = listOfNotNull(model?.copy(face = light)) + usual
        offers = found
        // Neue Aufnahme: den passendsten Filter gleich anlegen, außer man hat schon selbst einen gewählt
        if (isNew) {
            if (found.isNotEmpty()) {
                steps = steps.quiet { e -> if (e.look == Look.AUTO && e.palette == null && e.amount == 1f) e.lookOf(found.first()) else e.copy(face = e.face ?: light) }
                Library.saveEdit(context, uri, steps.now)
                Library.chosen(context, uri)
            }
            // Ohne Vorschlag, etwa wenn die KI fehlt, darf „Ich suche …“ nicht für immer stehen bleiben
            isNew = false
        } else if (unlit) steps = steps.quiet { it.copy(face = it.face ?: light) }
        unlit = false
        ready = found.map { p -> p to PhotoStore.applyLook(PhotoStore.cut(small, Edit().with(p)), p.look, p.amount, p.palette, p.mood, p.face) }
    }
    // „Auto“ richtet sich nach dem Erkannten. Fotos, die schon mit dem alten „Auto“ bearbeitet sind, ändern sich nicht von selbst
    LaunchedEffect(ready, edit.look, edit.palette) {
        val seen = ready?.firstNotNullOfOrNull { it.first.mood }
        if (seen != null && edit.mood == null && (edit.look != Look.AUTO || edit.palette != null)) steps = steps.quiet { if (it.mood == null && (it.look != Look.AUTO || it.palette != null)) it.copy(mood = seen) else it }
    }
    // Auf Knopfdruck: Was steckt noch in diesem Foto?
    var finds by remember(pic, placed) { mutableStateOf<List<Pair<Proposal, Bitmap>>?>(null) }
    var hunting by remember { mutableIntStateOf(0) }
    var huntId by remember { mutableIntStateOf(0) }
    // Gedreht, gespiegelt oder geputzt: Eine laufende Suche passt nicht mehr zum Bild
    LaunchedEffect(pic, placed) { hunting = 0 }

    fun startHunt() {
        val r = pic ?: return
        if (hunting != 0) return
        val id = ++huntId
        hunting = id
        val lying = placed
        scope.launch {
            val b = PhotoStore.cut(PhotoStore.level(r, tilt, lying), lying)
            val found = hunt(b, PhotoStore.longSide(context, uri))
            val shown = found?.map { p -> p to PhotoStore.applyLook(PhotoStore.cut(b, Edit().with(p)), p.look, p.amount, mood = p.mood, face = p.face) }
            if (hunting != id) return@launch
            hunting = 0
            finds = shown
            if (found == null) Toast.makeText(context, "Die Suche hat nicht geklappt. Versuch es noch mal.", Toast.LENGTH_LONG).show()
            else if (found.isEmpty()) Toast.makeText(context, "Mehr steckt hier nicht drin. So wie es ist, ist es am stärksten.", Toast.LENGTH_LONG).show()
        }
    }

    // Hebt sich das Motiv klar ab, gibt es die Empfehlung noch einmal mit unscharfem Hintergrund
    val deep by produceState<Pair<Proposal, Bitmap>?>(null, ready, layers) {
        value = null
        val l = layers?.takeIf { it.clear } ?: return@produceState
        val r = pic ?: return@produceState
        val p = ready?.firstOrNull { (p, _) -> !p.model && p.find == null }?.first?.copy(blur = SOFT) ?: return@produceState
        val small = Bitmap.createScaledBitmap(r, max(1, r.width / 3), max(1, r.height / 3), true)
        value = p to Darkroom(small, tilt, PhotoStore.Info("", Date()), layers = l).render(placed.with(p))
    }
    var shown by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var before by remember(uri) { mutableStateOf<Bitmap?>(null) }
    /** Wo im gezeigten Bild das Foto selbst liegt, denn drumherum kann ein Rahmen sein. */
    var inside by remember(uri) { mutableStateOf(Frame.FULL) }
    /** Zu welcher Bearbeitung [shown] gehört. */
    var shownAs by remember(uri) { mutableStateOf<Edit?>(null) }
    var info by remember(uri) { mutableStateOf<PhotoStore.Info?>(null) }
    LaunchedEffect(raw, layers) {
        val r = raw ?: return@LaunchedEffect
        val room = Darkroom(r, tilt, withContext(Dispatchers.IO) { PhotoStore.info(context, uri) }.also { info = it }, layers = layers) { b, spots -> PatchStore.apply(context, uri, b, spots) }
        // Beim Ziehen am Regler immer nur den neuesten Stand rechnen
        snapshotFlow { steps.now }.conflate().collect {
            // Erst beide rechnen, dann zusammen zeigen, sonst passen die Hälften kurz nicht zueinander
            val after = room.render(it)
            val plain = room.before(it)
            val inner = room.base(it).let { b -> PhotoStore.inside(it.border, b.width, b.height) }
            shown = after
            before = plain
            inside = inner
            shownAs = it
        }
    }
    // Jede Änderung merken; das Original bleibt unberührt
    LaunchedEffect(uri) { snapshotFlow { steps.now }.drop(1).collect { Library.saveEdit(context, uri, it) } }

    var wiping by remember { mutableStateOf(false) }
    LaunchedEffect(uri) { withContext(Dispatchers.IO) { PatchStore.tidy(context, uri, edit.spots) } }

    // Wer schon weg ist, wird nicht noch einmal markiert: gesucht wird im geputzten Foto
    var cleaning by remember { mutableStateOf(false) }
    // Die alten Markierungen bleiben, bis die neuen da sind: Wer gleich den Nächsten antippt, soll ihn auch treffen
    var people by remember(uri) { mutableStateOf(emptyList<Frame>()) }
    LaunchedEffect(pic, cleaning) { if (cleaning) pic?.let { people = bystanders(it) } }

    fun wipe(strokes: List<Stroke>) {
        if (wiping) return
        wiping = true
        scope.launch {
            // Erst am Ende übernehmen, sonst rechnet nach jeder Stelle alles andere neu
            val fresh = mutableListOf<Spot>()
            try {
                // Groß gerechnet, damit die Stelle auch im gespeicherten Foto scharf ist
                // Ein Strich quer durchs ganze Bild braucht viel Umgebung, dafür reicht etwas weniger Auflösung
                val long = strokes.maxOf { s -> s.points.let { p -> max(p.maxOf { it.first } - p.minOf { it.first }, p.maxOf { it.second } - p.minOf { it.second }) } }
                val large = PhotoStore.load(context, uri, if (long > 0.3f) 2600 else 4000)
                var clean = withContext(Dispatchers.IO) { PatchStore.apply(context, uri, large, steps.now.spots) }
                for ((i, stroke) in strokes.withIndex()) {
                    val patch = erase(clean, stroke)
                    if (patch == null) {
                        Toast.makeText(context, "Das ist zu viel auf einmal. Mal nur über das, was stört.", Toast.LENGTH_LONG).show()
                        break
                    }
                    val spot = withContext(Dispatchers.IO) { PatchStore.save(context, uri, patch) }
                    // Der Nächste wird schon ohne den Vorigen gerechnet
                    if (i < strokes.lastIndex) clean = withContext(Dispatchers.IO) { PatchStore.apply(context, uri, clean, listOf(spot)) }
                    fresh += spot
                    people = people.filter { p -> stroke.points.none { (x, y) -> x in p.left..p.right && y in p.top..p.bottom } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "Das hat nicht geklappt. Versuch es noch mal.", Toast.LENGTH_LONG).show()
            } catch (e: OutOfMemoryError) {
                Toast.makeText(context, "Dafür reicht der Arbeitsspeicher gerade nicht.", Toast.LENGTH_LONG).show()
            } finally {
                if (fresh.isNotEmpty()) {
                    val e = steps.now.let { it.copy(spots = it.spots + fresh) }
                    change(e)
                    // Wer mittendrin geht, behält trotzdem, was schon weg war
                    Library.saveEdit(context, uri, e)
                }
                wiping = false
            }
        }
    }

    /** Fertig heißt: So gefällt es. Daraus lernt die App, welche Filter sie zuerst vorschlägt. */
    fun liked(e: Edit) {
        if (e.filter in picked) Likes.finished(context, uri, if (e.mood != null) e else e.copy(mood = ready?.firstNotNullOfOrNull { it.first.mood }))
    }

    /** Speichern geht zu Ende, auch wenn man schon weiterfotografiert. */
    fun save() {
        if (doing != null) return
        doing = Doing.SAVE
        val e = steps.now
        Errands.run(context, { doing = null }) { (if (export(context, uri, e, insta = false, share = false) == uri) Errands.KNOWN else Errands.SAVED).also { liked(e) } }
    }

    /** Teilen dagegen nur, solange man noch da ist: Sonst ginge später ungefragt ein Fenster auf. */
    fun share(to: Doing, app: String?) {
        if (doing != null) return
        doing = to
        scope.launch {
            try {
                Errands.attempt(Errands.NOT_SHARED) {
                    val e = steps.now
                    sendPhoto(context, export(context, uri, e, insta = app != null, share = true), app)
                    liked(e)
                    null
                }?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
            } finally {
                doing = null
            }
        }
    }

    var making by remember(uri) { mutableStateOf<Extra?>(null) }
    /** „Filter passt zu …“ war zu lesen, einmal reicht. */
    var told by rememberSaveable(uri) { mutableStateOf(false) }
    fun extra(e: Extra) = if (wiping || isNew) Toast.makeText(context, "Einen Moment, das Foto ist noch nicht fertig.", Toast.LENGTH_SHORT).show() else making = e

    val model by produceState<Bitmap?>(null, uri) {
        val (id, flip) = Library.template(context, uri) ?: return@produceState
        val b = withContext(Dispatchers.IO) { Templates.find(context, id) }?.let { Templates.photo(context, it) } ?: return@produceState
        value = if (flip) Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { setScale(-1f, 1f) }, true) else b
    }

    /** Das zuletzt gespeicherte Paar und der Stand dazu. */
    var paired by remember(uri) { mutableStateOf<Pair<Edit, Uri>?>(null) }
    /** Vorbild und Foto zusammen auf einem Bild. */
    fun both(to: Doing) {
        val m = model ?: return
        if (doing != null) return
        doing = to
        val e = steps.now
        suspend fun make() = withContext(Dispatchers.Default) { duo(m, Darkroom.open(context, uri, 2000).render(e, border = false)) }
        if (to == Doing.SAVE) Errands.run(context, { doing = null }) {
            val old = paired?.takeIf { it.first == e }?.second
            if (old != null && withContext(Dispatchers.IO) { Gallery.where(context, listOf(old)) }[old] == Gallery.Where.GALLERY) Errands.KNOWN
            else Errands.SAVED.also { paired = e to PhotoStore.savePage(context, make(), "Vorbild_${System.currentTimeMillis()}") }
        } else scope.launch {
            try {
                Errands.attempt(Errands.NOT_SHARED) { sendPhoto(context, PhotoStore.share(context, make()), "com.instagram.android"); null }?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
            } finally {
                doing = null
            }
        }
    }

    // Der Abzug: Was zur Wahl steht, bleibt dort liegen, auch wenn der Editor danach neu rechnet
    var reel by remember(uri) { mutableStateOf<List<Version>?>(null) }
    var mine by remember(uri) { mutableStateOf<Version?>(null) }
    val backdrop = remember(uri) { Backdrop() }
    var developed by remember(uri) { mutableStateOf(false) }
    var played by rememberSaveable(uri) { mutableStateOf(false) }
    fun small(b: Bitmap) = Bitmap.createScaledBitmap(b, 300, max(1, 300 * b.height / b.width), true)
    fun isOwn() = reel?.none { it.fits(steps.now) } == true
    /** Aus dem Editor zurück: Das Selbstgemachte bekommt sofort einen eigenen Platz, sonst wäre es nach dem nächsten Tipp weg. Das passende Bildchen folgt. */
    fun leave() {
        editing = false
        if (isOwn()) mine = shown?.let { Version("Deine", small(it), steps.now) }
    }
    if (from != null) {
        LaunchedEffect(ready) {
            val r = ready ?: return@LaunchedEffect
            val p = pic ?: return@LaunchedEffect
            if (reel != null) return@LaunchedEffect
            val small = small(p)
            reel = versionsOf(steps.now, r, small) { e -> PhotoStore.applyLook(PhotoStore.cut(PhotoStore.level(small, tilt, e), e), e.look, e.amount, e.palette, e.mood, e.face) }
        }
        LaunchedEffect(isNew, reel, shownAs, editing) {
            if (reel == null || isNew || shownAs != steps.now) return@LaunchedEffect
            developed = true
            if (!editing && isOwn()) mine = shown?.let { Version("Deine", small(it), steps.now) }
        }
        BackHandler(editing) { leave() }
    }
    if (!editing) RevealScreen(
        shown, before, raw, before ?: placeholder ?: raw, reel?.let { it.take(2) + listOfNotNull(mine) + it.drop(2) }, edit,
        raw?.let { storyOf(edit, it.width, it.height, tilt) }.orEmpty(), info?.let { takenText(it) }, developed, played, busy = doing != null || wiping,
        RevealActions(
            back = onBack, backTo = from.orEmpty(), delete = { remover.remove(listOf(Shot(uri, 0, imported))) }, save = ::save, instagram = { share(Doing.INSTAGRAM, "com.instagram.android") }, doing = doing,
            edit = { editing = true }, pick = { v -> change(backdrop.pick(v, edit, reel?.any { it.plain && it.fits(edit) } == true)) },
            // Lohnt sich nur, wenn dahinter etwas zu sehen ist; was an ist, lässt sich immer ausschalten
            soften = { change(backdrop.flip(edit)) }.takeIf { layers?.clear == true || edit.blur > 0f }, played = { played = true }, both = ::both, next = onNext,
        ),
        model,
    ) else ResultScreen(
        shown ?: placeholder, before, previews, ready?.let { r -> r.take(1) + listOfNotNull(deep) + r.drop(1) + finds.orEmpty() }, edit, canStraighten,
        // Erst wenn das Putzen und der erste Filter fertig sind, sieht die Datei so aus wie das Bild hier
        busy = doing != null || shown == null || wiping || isNew,
        note = ready.let { r -> if (isNew && r == null) "Ich suche den passenden Filter …" else r?.firstNotNullOfOrNull { it.first.mood }?.takeIf { !told }?.let { Likes.reason(Brain.flair, it, edit) } },
        onEdit = ::change,
        actions = ResultActions(
            back = { if (from == null) onBack() else leave() },
            save = ::save,
            share = { share(Doing.SHARE, null) },
            doing = doing,
            undo = { steps = steps.back() }.takeIf { steps.past.isNotEmpty() },
            redo = { steps = steps.forth() }.takeIf { steps.future.isNotEmpty() },
            delete = { remover.remove(listOf(Shot(uri, 0, imported))) },
            imported = imported,
            focus = raw?.takeIf { layers != null }?.let { r ->
                { x, y ->
                    val i = inside
                    val at = ((x - i.left) / i.width).coerceIn(0f, 1f) to ((y - i.top) / i.height).coerceIn(0f, 1f)
                    steps.now.let { e -> e.original(at.first, at.second, r.width, r.height, tilt).let { (u, v) -> change(e.copy(focusX = u, focusY = v, blur = if (e.blur > 0f) e.blur else SOFT)) } }
                }
            },
            // Was eingeschaltet ist, muss sich auch ausschalten lassen, selbst wenn es zu diesem Foto nicht (mehr) passt
            splash = layers?.let(Splash::useful) == true || edit.splash > 0f,
            zones = remember(layers, edit.zones.keys) { (layers?.let(ZoneRetoucher::of).orEmpty() + edit.zones.keys).distinct() },
            lean = tilt?.let { t -> t.free.takeIf { t.room != null && it != 0f } ?: t.lean },
            own = OwnFilters(
                own.map { it to ownPreviews[it] }, learning,
                add = { learn.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                remove = { f ->
                    Library.removeFilter(context, f)
                    own = Library.filters(context)
                },
            ),
            hunt = Hunt(hunting != 0, if (finds == null) ::startHunt else null),
            wiping = Wiping(
                pic, wiping, edit.spots.size, ::wipe, people = people, open = { cleaning = true },
                // Das Stück bleibt liegen, falls man es doch zurückwill; aufgeräumt wird beim nächsten Öffnen
                undo = { change(edit.copy(spots = edit.spots.dropLast(1))) },
            ),
            instagram = { share(Doing.INSTAGRAM, "com.instagram.android") },
            // Erst, wenn alles feststeht, sonst zeigen sie noch den alten Stand
            video = { extra(Extra.VIDEO) }, caption = { extra(Extra.CAPTION) }, carousel = { extra(Extra.CAROUSEL) }, double = { extra(Extra.DOUBLE) },
            told = { told = true },
        ),
    )
    // Liegt darüber, damit man danach im selben Werkzeug weitermacht
    when (making) {
        Extra.VIDEO -> ReelRoute(uri, edit, depth) { making = null }
        Extra.CAPTION -> CaptionRoute(uri, edit, depth) { making = null }
        Extra.CAROUSEL -> CarouselRoute(uri, edit, hunt) { making = null }
        Extra.DOUBLE -> DoubleRoute(uri, edit, depth) { making = null }
        null -> Unit
    }
}

/** Gibt es etwas gerade zu rücken? */
private fun crooked(tilt: Tilt?) = tilt?.let { Leveling.of(it.wanted(straight = true, upright = 0f).copy(room = null)) } != null

/** Sieht die Datei schon genau so aus wie das Foto in der App? Auch „Original“ zeigt nur, was im Sucher war; die Reserve drumherum darf nicht hinaus. */
internal fun untouched(tilt: Tilt?, e: Edit) = tilt?.let { Leveling.of(it.wanted(e.straight, e.upright)) } == null &&
    e.copy(straight = false, mood = null, face = null) == Edit(look = Look.ORIGINAL, straight = false, amount = e.amount)

/** Volle Auflösung; ganz ohne Bearbeitung ist das Original schon die beste Datei. */
internal suspend fun export(context: Context, uri: Uri, e: Edit, insta: Boolean, share: Boolean): Uri {
    if (!insta && untouched(PhotoStore.tiltOf(context, uri), e)) return uri
    if (share) return PhotoStore.share(context, Darkroom.open(context, uri, 6000, insta).render(e))
    // Zweimal auf Speichern getippt, vielleicht nach „Zurück“ und noch mal öffnen: eine Kopie genügt. Der zweite wartet, bis der erste fertig ist
    return saving.withLock {
        if (Library.isSaved(context, uri, e)) uri
        else PhotoStore.save(context, Darkroom.open(context, uri, 6000).render(e)).also { Library.saved(context, uri, e, it) }
    }
}

private val saving = Mutex()
