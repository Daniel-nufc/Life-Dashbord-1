package app.blickwinkel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import app.blickwinkel.composer.Body
import app.blickwinkel.composer.BodyFinder
import app.blickwinkel.composer.ModelFiles
import app.blickwinkel.composer.Portrait
import app.blickwinkel.composer.PortraitFinder
import app.blickwinkel.composer.cutOut
import app.blickwinkel.composer.frameFor
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Porträts zuerst, sie sind die Hauptsache. [near]: nur Gesicht und Hände. */
enum class PoseGroup(val title: String, val near: Boolean = false) {
    HAND("Mit Hand", true), CLOSE("Direkt", true), HAT("Cap und Mütze", true), SIDE("Zur Seite", true), MIRROR("Spiegel", true),
    STAND("Stehen"), LEAN("Anlehnen"), SIT("Sitzen"), MOVE("In Bewegung"), BACK("Von hinten")
}

/**
 * Ein Foto als Vorbild für die eigene Pose. [group] null = selbst hinzugefügt. [body] und [portrait]: was darauf von der Haltung zu erkennen ist,
 * null = nichts. Aus der Nähe zählt [portrait], also Gesicht und Hände, sonst der Körper.
 */
class Template(val id: String, val group: PoseGroup?, val title: String, val tip: String, val setup: String, val body: Body?, val portrait: Portrait? = null) {
    val own get() = group == null
    val away get() = if (group == null) body?.away == true else group == PoseGroup.BACK
    val near get() = group?.near ?: (portrait != null)
    /** Wird man im Spiegel mit der hinteren Kamera fotografiert? Dann ist auch deren Bild seitenverkehrt. */
    val mirror get() = group == PoseGroup.MIRROR
    /** Am besten mit der Selfie-Kamera: Man hält das Handy selbst und sieht sich dabei. */
    val selfie get() = near && !mirror
    /** Sind beide Hände im Bild, kann man das Handy nicht selbst halten. */
    val both get() = selfie && ((portrait?.hands?.size ?: 0) > 1 || id == HALF_SEEN)
    /** Weiß die App, wie die Haltung aussehen soll? */
    val known get() = portrait != null || body != null
    /** Dieselbe Art mit derselben Kamera: Dazwischen kann man wechseln, ohne umzubauen. */
    fun like(o: Template) = near == o.near && selfie == o.selfie
}

/** Schlüssel für die gemerkten Vorbilder: ihre Kennungen, durch Leerzeichen getrennt. */
internal const val MARKED = "gemerkt"

/** „Finger reden mit“: Die zweite Hand ist am Rand angeschnitten. Sie braucht Platz, erkennen lässt sie sich so aber nicht. */
private const val HALF_SEEN = "p1389"

/** Das Vorbild zum Drüberlegen: ganz, nur die Person oder nur ihr Umriss. */
class Stencil(val photo: Bitmap, val person: Bitmap?, val outline: Bitmap?)

/** Mitgelieferte Vorbilder aus den Assets, eigene aus dem privaten Speicher der App. Alle im Format 3:4. */
object Templates {
    const val WIDTH = 720
    const val HEIGHT = 960
    private const val FOLDER = "vorbilder"

    fun builtIn(context: Context): List<Template> = context.assets.open("$FOLDER/liste.txt").bufferedReader().useLines { all ->
        all.filter { it.isNotBlank() }.map { line ->
            val (id, group, title, tip, setup) = line.split('|')
            Template(id, PoseGroup.valueOf(group), title, tip, setup, Body.decode(line.substringAfterLast('|')), Portrait.decode(line.split('|')[5]))
        }.toList().sortedBy { it.group }
    }

    private fun folder(context: Context) = File(context.filesDir, FOLDER).apply { mkdirs() }

    fun own(context: Context): List<Template> = folder(context).listFiles { f -> f.extension == "txt" }.orEmpty().sortedByDescending { it.name }.map { mine(it.nameWithoutExtension, it.readText()) }

    /** [joints]: erste Zeile der Körper, zweite das Porträt; Vorbilder von vor 5.2 haben nur die erste. */
    private fun mine(id: String, joints: String): Template {
        val lines = joints.split('\n')
        val body = Body.decode(lines[0])
        val portrait = Portrait.decode(lines.getOrNull(1))
        return Template(
            id, null, "Eigenes", if (portrait != null) "Schau und halt dich so wie auf deinem Vorbild." else "Stell dich so hin wie auf deinem Vorbild.",
            if (body == null && portrait == null) "Darauf erkenne ich keine Person. Leg das Bild als Schablone über deins" else "Such dir ähnliches Licht und einen ähnlichen Hintergrund", body, portrait,
        )
    }

    fun find(context: Context, id: String): Template? = (builtIn(context) + own(context)).find { it.id == id }

    private fun read(context: Context, t: Template, part: String): Bitmap? = runCatching {
        if (t.own) BitmapFactory.decodeFile(File(folder(context), "${t.id}$part.webp").path) else context.assets.open("$FOLDER/${t.id}$part.webp").use { BitmapFactory.decodeStream(it) }
    }.getOrNull()

    suspend fun photo(context: Context, t: Template): Bitmap? = withContext(Dispatchers.IO) { read(context, t, "") }

    suspend fun stencil(context: Context, t: Template): Stencil? = withContext(Dispatchers.IO) {
        val photo = read(context, t, "") ?: return@withContext null
        val mask = read(context, t, "m") ?: return@withContext Stencil(photo, null, null)
        withContext(Dispatchers.Default) { Stencil(photo, cut(photo, mask), outline(mask)) }
    }

    /** Nur die Person, der Rest durchsichtig. [mask]: hell = Person. */
    fun cut(photo: Bitmap, mask: Bitmap): Bitmap {
        val m = Bitmap.createScaledBitmap(mask, photo.width, photo.height, true)
        val a = pixels(m)
        val p = pixels(photo)
        for (i in p.indices) p[i] = (p[i] and 0xFFFFFF) or ((p[i] ushr 24) * (a[i] and 255) / 255 shl 24)
        return Bitmap.createBitmap(p, photo.width, photo.height, Bitmap.Config.ARGB_8888)
    }

    /** Weicher Strich dort, wo die Person aufhört, wie bei einer Schablone. */
    fun outline(mask: Bitmap): Bitmap {
        val w = mask.width
        val h = mask.height
        val px = pixels(mask)
        var v = FloatArray(w * h) { (px[it] and 255) / 255f }
        // Zweimal in beide Richtungen mitteln, damit einzelne Haare keinen Zickzack ergeben
        repeat(2) {
            for (step in intArrayOf(1, w)) {
                val from = v
                v = FloatArray(w * h) { i ->
                    val at = if (step == 1) i % w else i / w
                    val end = (if (step == 1) w else h) - 1
                    var sum = 0f
                    for (k in -3..3) sum += from[i + ((at + k).coerceIn(0, end) - at) * step]
                    sum / 7
                }
            }
        }
        for (i in px.indices) px[i] = ((1.35f - abs(v[i] - 0.5f) / 0.26f).coerceIn(0f, 1f) * 255).toInt() shl 24 or 0xFFFFFF
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    /** Macht aus einem Bild (Galerie, Bildschirmfoto, geteilt aus einer anderen App) ein eigenes Vorbild. */
    suspend fun add(context: Context, uri: Uri, files: ModelFiles): Template {
        val source = PhotoStore.load(context, uri, 1600)
        return withContext(Dispatchers.Default) {
            val faces = runCatching { PortraitFinder(files, 4) }.getOrNull()
            fun face(b: Bitmap) = runCatching { faces?.find(PhotoStore.rgb(b)) }.getOrNull()
            faces.use { BodyFinder(files, 4).use { finder ->
                // Füllt ein Gesicht schon das Bild, rät der Körper nur, wo der Rest wäre
                // Wird es kein Porträt, gehört alles von der Person ins Vorbild, auch die Beine
                val close = face(source)?.close(source.width, source.height)
                val f = close ?: frameFor(source.width, source.height, finder.find(PhotoStore.rgb(source))?.box)
                val photo = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
                val k = WIDTH / (f.width * source.width)
                val left = -f.left * source.width * k
                val top = -f.top * source.height * k
                Canvas(photo).drawBitmap(source, null, RectF(left, top, left + source.width * k, top + source.height * k), Paint(Paint.FILTER_BITMAP_FLAG))
                val solid = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888).also { Canvas(it).run { drawColor(Color.GRAY); drawBitmap(photo, 0f, 0f, null) } }
                val img = PhotoStore.rgb(solid)
                val body = finder.find(img)
                val portrait = face(solid)?.takeIf { it.near }
                val mask = if (body == null && portrait == null) null else cutOut(files, img).let { (w, h, m) ->
                    Bitmap.createBitmap(IntArray(w * h) { (m[it] * 255).toInt().let { v -> Color.rgb(v, v, v) } }, w, h, Bitmap.Config.ARGB_8888)
                }
                store(context, photo, mask, body, portrait)
            } }
        }
    }

    suspend fun store(context: Context, photo: Bitmap, mask: Bitmap?, body: Body?, portrait: Portrait? = null): Template = withContext(Dispatchers.IO) {
        val id = "e" + System.currentTimeMillis()
        val folder = folder(context)
        fun write(b: Bitmap, name: String, quality: Int) = File(folder, "$name.webp").outputStream().use { check(b.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, it)) }
        write(photo, id, 85)
        mask?.let { write(it, id + "m", 80) }
        // Zuletzt: Ohne diese Datei gibt es das Vorbild nicht, halb gespeicherte tauchen also nie auf
        val joints = body?.encode().orEmpty() + portrait?.let { "\n" + it.encode() }.orEmpty()
        File(folder, "$id.txt").writeText(joints)
        mine(id, joints)
    }

    fun remove(context: Context, t: Template) {
        if (t.own) for (end in listOf(".txt", ".webp", "m.webp")) File(folder(context), t.id + end).delete()
    }
}
