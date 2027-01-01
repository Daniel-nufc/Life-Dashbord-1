package app.blickwinkel

import android.app.Activity
import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.content.res.AssetFileDescriptor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.blickwinkel.composer.Fresh
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver

/** Die Galerie des Handys zum Nachstellen: Dateien mit Größe, Album und Papierkorb. */
class FakeGallery : ContentProvider() {
    class Item(val id: Long, val file: File, val folder: String, val time: Long, var trashed: Boolean = false)

    val items = mutableListOf<Item>()
    val stubborn = mutableSetOf<Long>()
    /** Tabellenversion und Nummerierung, wie sie Android meldet; null = weiß es gerade nicht. */
    var version: String? = null
    val favorites = mutableSetOf<Long>()
    val asked = mutableListOf<List<Long>>()

    override fun onCreate() = true
    override fun query(uri: Uri, columns: Array<String>?, selection: String?, args: Array<String>?, sort: String?) = list(uri, columns, null, args?.first()?.takeIf { "DISPLAY_NAME" in selection!!.uppercase() })
    override fun query(uri: Uri, columns: Array<String>?, args: Bundle?, signal: CancellationSignal?) = list(uri, columns, args, null)
    private fun list(uri: Uri, columns: Array<String>?, args: Bundle?, name: String?) = MatrixCursor(columns!!).apply {
        val one = uri.lastPathSegment?.toLongOrNull()
        if ("video" in uri.path!!) return@apply
        val trash = args?.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED) == MediaStore.MATCH_INCLUDE
        // Wie das echte Android: Unter ihrer Nummer ist eine Datei auch im Papierkorb zu finden, in der Liste nicht
        items.filter { if (one != null) it.id == one else if (name != null) it.file.name == name else trash || !it.trashed }.forEach { i ->
            addRow(columns.map { c ->
                when (c) {
                    MediaStore.MediaColumns._ID -> i.id
                    MediaStore.MediaColumns.DISPLAY_NAME -> i.file.name
                    MediaStore.MediaColumns.RELATIVE_PATH -> i.folder
                    MediaStore.MediaColumns.SIZE -> i.file.length()
                    MediaStore.MediaColumns.DATE_TAKEN -> i.time
                    MediaStore.MediaColumns.IS_FAVORITE -> if (i.id in favorites) 1 else 0
                    MediaStore.MediaColumns.IS_TRASHED -> if (i.trashed) 1 else 0
                    else -> null
                }
            })
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(items.first { it.id == ContentUris.parseId(uri) }.file, ParcelFileDescriptor.parseMode(mode))
    override fun openTypedAssetFile(uri: Uri, type: String, opts: Bundle?) = AssetFileDescriptor(openFile(uri, "r"), 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    override fun call(authority: String, method: String, arg: String?, extras: Bundle?) = call(method, arg, extras)
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method == "get_version") return Bundle().apply { putString(Intent.EXTRA_TEXT, version) }
        if (!method.startsWith("create_")) return null
        val clip = extras!!.getParcelable("clip_data", android.content.ClipData::class.java)!!
        val ids = (0 until clip.itemCount).map { ContentUris.parseId(clip.getItemAt(it).uri) }
        asked += ids
        val went = items.filter { it.id in ids && it.id !in stubborn }
        if ("delete" in method) items.removeAll(went) else went.forEach { it.trashed = extras.getParcelable("content_values", ContentValues::class.java)!!.getAsInteger("is_trashed") == 1 }
        return Bundle().apply { putParcelable("result", PendingIntent.getActivity(context, 0, Intent("test"), PendingIntent.FLAG_IMMUTABLE)) }
    }

    override fun getType(uri: Uri) = "image/jpeg"
    /** Nimmt neue Bilder an. */
    var open = false
    override fun insert(uri: Uri, values: ContentValues?): Uri? = if (!open) null else {
        val id = (items.maxOfOrNull { it.id } ?: 0) + 1
        items += Item(id, File.createTempFile(values!!.getAsString("_display_name"), ".jpg"), values.getAsString("relative_path"), 1)
        ContentUris.withAppendedId(uri, id)
    }
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class RepeatTest {
    @get:Rule(order = -1)
    val screen = ScreenRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val gallery = FakeGallery()
    private var answer = Activity.RESULT_OK
    private var visit by mutableIntStateOf(0)

    private val photo: Bitmap by lazy { Bitmap.createScaledBitmap(BitmapFactory.decodeFile(System.getProperty("photo")), 600, 800, true) }

    private fun add(id: Long, b: Bitmap, folder: String = "DCIM/Camera/", quality: Int = 92, time: Long = 1_760_000_000_000 + id * 86_400_000L) {
        val f = File(rule.activity.cacheDir, "f$id.jpg")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, quality, it) }
        gallery.items += FakeGallery.Item(id, f, folder, time)
    }

    private fun turned(d: Float) = Bitmap.createBitmap(photo, 0, 0, 600, 800, android.graphics.Matrix().apply { postRotate(d) }, true)

    @Before
    fun vorbereiten() {
        shadowOf(rule.activity.application).grantPermissions(*Gallery.permissions)
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, gallery.apply { attachInfo(rule.activity, ProviderInfo().apply { authority = MediaStore.AUTHORITY }) })
    }

    private fun open() {
        Print.thumbnail = { c, u -> Bitmap.createScaledBitmap(BitmapFactory.decodeStream(c.contentResolver.openInputStream(u)), 384, 512, true) }
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                    dispatchResult(requestCode, answer, null)
                }
            }
        }
        rule.show { CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) { key(visit) { CleanupRoute({ Fresh(emptyList(), null, null) }, {}, { all -> all.indexOfFirst { it.uri == uri(3) }.coerceAtLeast(0) }) } } }
    }

    private fun wait(text: String) = try {
        rule.await(15_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: ComposeTimeoutException) {
        val there = rule.onAllNodesWithText("", substring = true).fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.joinToString() }
        throw AssertionError("„$text“ fehlt, zu sehen ist: $there")
    }

    private fun again() {
        visit++
        rule.waitForIdle()
    }

    @Test
    fun kopienKommenNurEinmal() {
        for (i in 1L..5L) add(i, photo, "DCIM/Album $i/")
        add(9, turned(90f), quality = 40)
        open()
        wait("5× auf dem Handy")
        wait("noch 2")
        rule.onNodeWithText("Weg").performClick()
        wait("5 in den Papierkorb")
        wait("noch 1")
        // Zurück holt alle fünf wieder
        rule.onNodeWithText("Zurück").performClick()
        wait("5× auf dem Handy")
        assertEquals(0, Gallery.queue(rule.activity).size)
        rule.onNodeWithText("Weg").performClick()
        wait("5 in den Papierkorb")
        rule.onNodeWithText("5 in den Papierkorb", substring = true).performClick()
        wait("Papierkorb 5")
        assertEquals(setOf(1L, 2L, 3L, 4L, 5L), gallery.asked.single().toSet())
        // Eine neue Kopie unter neuer Nummer, in einem anderen Album
        add(77, photo, "Pictures/Von woanders/")
        again()
        wait("1 in den Papierkorb")
        wait("noch 1")
        assertEquals("Nur vorgemerkt, nicht gelöscht", 1, gallery.asked.size)
    }

    @Test
    fun behaltenesUndAehnliches() {
        add(1, photo)
        add(2, turned(180f), quality = 80)
        open()
        wait("noch 2")
        rule.onNodeWithText("Behalten").performClick()
        wait("noch 1")
        rule.onNodeWithText("Weg").performClick()
        wait("Hier bist du durch")
        // Dasselbe wie das Behaltene (gleiche Datei) und dasselbe wie das Weggewischte (schlechter gespeichert)
        add(3, photo)
        add(4, turned(180f), quality = 95)
        add(5, turned(90f), quality = 30)
        again()
        wait("noch 2")
        rule.onAllNodesWithText("Sieht aus wie eins, das du aussortiert hast.").fetchSemanticsNodes().let { assertTrue("Erst das neue Foto", it.isEmpty()) }
        rule.onNodeWithText("Behalten").performClick()
        wait("Sieht aus wie eins, das du aussortiert hast.")
        assertEquals("Ähnliches geht nie ungefragt weg", 1, Gallery.queue(rule.activity).size)
    }

    @Test
    fun wasNichtGehtKommtTrotzdemNichtWieder() {
        add(1, photo)
        add(2, turned(180f), quality = 40)
        gallery.stubborn += 1L
        open()
        wait("noch 2")
        rule.onNodeWithText("Weg").performClick()
        wait("1 in den Papierkorb")
        rule.onNodeWithText("1 in den Papierkorb", substring = true).performClick()
        rule.await(8000) { gallery.asked.isNotEmpty() }
        rule.waitForIdle()
        assertTrue(Gallery.trash(rule.activity).isEmpty())
        again()
        wait("noch 1")
        wait("1 in den Papierkorb")
        // Bis Version 1.4 wurde nicht nachgesehen: kommt im Zweifel noch einmal dran, statt still zu verschwinden
        val c = rule.activity
        c.getSharedPreferences("gallery", 0).edit().putString("trash:${uri(2)}", "5|${System.currentTimeMillis()}").commit()
        again()
        wait("noch 1")
        assertEquals(1, Gallery.queue(c).size)
        // Sicher gelöscht und dann in der Galerie zurückgeholt: gilt als behalten
        Gallery.trashed(c, listOf(Gallery.Gone(uri(2), 5, 0)))
        again()
        wait("Hier bist du durch")
        assertTrue(Gallery.trash(c).isEmpty())
        assertEquals(1, Gallery.queue(c).size)
    }

    @Test
    fun doppelteFinden() {
        add(1, photo, "DCIM/Camera/")
        add(2, photo, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/")
        add(3, photo, "Pictures/Kopien/")
        add(4, turned(180f), "DCIM/Screenshots/")
        add(5, turned(180f), "Pictures/Kopien/")
        add(6, turned(90f))
        open()
        wait("noch")
        // Behaltenes zählt mit, eins bleibt ja übrig
        Gallery.keep(rule.activity, ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, 1))
        rule.onNodeWithText("Doppelte").performClick()
        rule.onNodeWithText("Genau gleich").performClick()
        wait("3 Kopien in den Papierkorb")
        rule.onNodeWithText("Manche Kopien gehören zu einem Chat. Dort fehlt das Bild danach.").assertExists()
        rule.waitForIdle()
        shot("46_doppelte")
        rule.onNodeWithContentDescription("2× f4.jpg").performClick()
        wait("2 Kopien in den Papierkorb")
        rule.onNodeWithText("2 Kopien in den Papierkorb", substring = true).performClick()
        wait("Papierkorb 2")
        assertEquals("Das Foto im Kamera-Album bleibt", setOf(2L, 3L), gallery.asked.single().toSet())
        // Was alle Kopien behalten soll, bleibt so, auch beim nächsten Besuch
        wait("Nichts ausgewählt")
        again()
        rule.onNodeWithText("Doppelte").performClick()
        rule.onNodeWithText("Genau gleich").performClick()
        wait("Alle bleiben")
        wait("Nichts ausgewählt")
        val same = listOf("Pictures/A/", "Android/media/com.whatsapp/", "DCIM/Camera/").mapIndexed { i, f -> Media(Uri.parse("content://m/$i"), "$i", f, 5, i.toLong(), false) }
        assertEquals("DCIM/Camera/", Gallery.pair(same).keep.folder)
        assertTrue(Gallery.pair(same).extra.last().chat)
        assertEquals("Favorit geht vor", "Pictures/A/", Gallery.pair(same.map { it.copy(favorite = it.name == "0") }).keep.folder)
    }

    private fun uri(id: Long) = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

    @Test
    fun zurueckgeholtesWirdNieGeloescht() {
        add(1, photo)
        add(2, turned(180f), quality = 60)
        add(3, turned(90f), quality = 30)
        open()
        wait("noch 3")
        rule.onNodeWithText("Weg").performClick()
        wait("noch 2")
        rule.onNodeWithText("Weg").performClick()
        wait("2 in den Papierkorb")
        rule.onNodeWithText("2 in den Papierkorb", substring = true).performClick()
        wait("Papierkorb 2")
        rule.await(15_000) { rule.onAllNodesWithText("Ansehen").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Papierkorb 2").performClick()
        wait("2 Dateien")
        // In der Samsung-Galerie zurückgeholt, während diese Seite offen ist
        gallery.items.first { it.id == 1L }.trashed = false
        rule.onNodeWithText("endgültig löschen", substring = true).performClick()
        wait("1 Datei")
        assertEquals("Noch nichts gelöscht", 1, gallery.asked.size)
        rule.onNodeWithText("endgültig löschen", substring = true).performClick()
        wait("Der Papierkorb ist leer")
        assertEquals(listOf(1L, 3L), gallery.items.map { it.id })
        // Eine Kopie des zurückgeholten Bildes wird gezeigt, das Original bleibt behalten
        again()
        wait("noch 1")
        assertTrue(Gallery.queue(rule.activity).isEmpty())
    }

    @Test
    fun wiederherstellenUndAbbrechen() {
        add(1, photo)
        add(2, turned(90f), quality = 30)
        open()
        wait("noch 2")
        rule.onNodeWithText("Weg").performClick()
        wait("1 in den Papierkorb")
        answer = Activity.RESULT_CANCELED
        gallery.stubborn += 1L
        rule.onNodeWithText("1 in den Papierkorb", substring = true).performClick()
        rule.waitForIdle()
        wait("1 in den Papierkorb")
        gallery.stubborn.clear()
        answer = Activity.RESULT_OK
        rule.onNodeWithText("1 in den Papierkorb", substring = true).performClick()
        wait("Papierkorb 1")
        // Danach kommt dasselbe Bild als neue Datei, wird aussortiert und auch zurückgeholt
        add(5, photo, "Pictures/Neu/")
        again()
        wait("1 in den Papierkorb")
        rule.onNodeWithText("1 in den Papierkorb", substring = true).performClick()
        wait("Papierkorb 2")
        rule.onNodeWithText("Papierkorb 2").performClick()
        rule.onNodeWithText("Alles zurückholen").performClick()
        wait("Der Papierkorb ist leer")
        again()
        wait("2× auf dem Handy")
        wait("noch 2")
        assertTrue("Zurückgeholtes wird nicht wieder still aussortiert", Gallery.queue(rule.activity).isEmpty())
    }

    @Test
    fun verpassteAntwortUndFavorit() {
        add(1, photo)
        add(2, photo, "Pictures/Kopie/")
        add(3, turned(90f), quality = 30)
        gallery.favorites += 2L
        val c = rule.activity
        // Version 1.5 hielt Gelöschtes für nicht gelöscht: vorgemerkt, liegt aber längst im Papierkorb
        Gallery.discard(c, uri(1), 5)
        gallery.items.first { it.id == 1L }.trashed = true
        open()
        wait("Papierkorb 1")
        wait("noch 2")
        assertTrue(Gallery.queue(c).isEmpty())
        // Der Favorit ist eine Kopie von etwas Aussortiertem: kommt nur mit Hinweis dran
        val print = runBlocking { Print.of(c, Media(uri(2), "", "", 1, 1, false))!! }
        val memory = Memory(c)
        runBlocking { memory.load() }
        memory.add(uri(1), print, false)
        again()
        wait("noch 2")
        rule.waitForIdle()
        assertTrue("Favoriten werden nie von selbst aussortiert", Gallery.queue(c).isEmpty())
    }

    @Test
    fun gedaechtnisUeberstehtNeustartUndKaputteZeile() {
        val c = rule.activity
        fun fresh() = Memory(c).also { runBlocking { it.load() } }
        val m = fresh()
        val a = Print("a", 1f, ByteArray(256) { it.toByte() })
        m.add(uri(1), a, false)
        m.add(uri(2), Print("b"), true)
        File(c.filesDir, "entschieden.txt").appendText("w|content://halb")
        m.add(uri(3), Print("c"), false)
        fresh().let {
            assertEquals(listOf(false, true, false), listOf(a, Print("b"), Print("c")).map(it::kept))
            assertEquals("sieht aus wie Aussortiertes", false, it.like(Print("z", 1f, ByteArray(256) { i -> i.toByte() })))
            assertEquals("nichts Ähnliches", null, it.like(Print("z", 1f, ByteArray(256) { i -> (i * 7919 % 251).toByte() })))
            it.drop(a)
            it.restored(listOf(uri(2), uri(3)))
        }
        assertEquals("Behaltenes bleibt behalten", listOf(null, true, null), listOf(a, Print("b"), Print("c")).map(fresh()::kept))
    }

    @Test
    fun aussortiertesAnsehen() {
        add(1, photo)
        add(2, turned(90f), quality = 30)
        open()
        wait("noch 2")
        rule.onNodeWithText("Weg").performClick()
        wait("Ansehen")
        rule.onNodeWithText("Ansehen").performClick()
        wait("Tippe an, was doch bleiben soll.")
        shot("47_aussortiert")
        rule.onNodeWithContentDescription("Aussortiert", substring = true).performClick()
        wait("noch 1")
        assertTrue(Gallery.queue(rule.activity).isEmpty())
        // Die Seite darf beim nächsten Weg nicht von selbst wieder aufgehen
        rule.onNodeWithText("Weg").performClick()
        wait("Hier bist du durch")
        assertEquals(listOf(uri(2)), Gallery.queue(rule.activity).map { it.uri })
        again()
        wait("Hier bist du durch")
    }

    @Test
    fun wasBleibtIstNieVorgemerkt() {
        add(1, photo)
        add(2, photo, "Pictures/Kopie/")
        val c = rule.activity
        open()
        rule.onNodeWithText("Doppelte").performClick()
        rule.onNodeWithText("Genau gleich").performClick()
        wait("1 Kopie")
        // Während des Vergleichs im Hintergrund vorgemerkt
        Gallery.discard(c, uri(1), 5)
        rule.onNodeWithText("1 Kopie in den Papierkorb", substring = true).performClick()
        wait("Papierkorb 1")
        assertEquals(listOf(listOf(2L)), gallery.asked)
        assertTrue("Das letzte Exemplar darf nicht vorgemerkt sein", Gallery.queue(c).isEmpty())
    }

    @Test
    fun nichtZurueckgeholtesBleibtInDerListe() {
        add(1, photo)
        add(2, turned(90f), quality = 30)
        val c = rule.activity
        gallery.items.forEach { it.trashed = true }
        Gallery.trashed(c, gallery.items.map { Gallery.Gone(uri(it.id), 5, 0) })
        gallery.stubborn += 2L
        open()
        rule.onNodeWithText("Papierkorb 2").performClick()
        rule.onNodeWithText("Alles zurückholen").performClick()
        wait("1 Datei")
        assertEquals(listOf(uri(2)), Gallery.trash(c).map { it.uri })
    }

    @Test
    fun nochmalZeigenHoltKopienNichtZurueck() {
        val c = rule.activity
        Gallery.keep(c, uri(1))
        Gallery.keep(c, uri(2))
        Gallery.keep(c, uri(3))
        Gallery.startOver(c, listOf(uri(1), uri(2)))
        assertTrue("Früher Behaltenes ist geschützt", Gallery.spared(c, uri(2), "x"))
        Gallery.awayAgain(c, "x")
        assertFalse("bis derselbe Inhalt neu aussortiert ist", Gallery.spared(c, uri(2), "x"))
        Gallery.spare(c, listOf(uri(2)))
        assertTrue("Zurückgeholtes bleibt immer geschützt", Gallery.spared(c, uri(2), "x"))
    }

    /** Noch einmal abgedrückt: ein kleines Stück daneben. */
    private fun shaken(n: Int) = Bitmap.createBitmap(photo, 6 * n, 5 * n, 560, 746)

    @Test
    fun fastGleiche() {
        val c = rule.activity
        val t = 1_760_000_000_000
        for (i in 1L..4L) add(i, shaken(i.toInt()), time = t + i * 2_000)
        add(5, turned(180f), time = t + 12_000)
        add(6, shaken(2), "DCIM/Alt/", time = t - 5_000_000_000)
        // RAW neben dem Foto: dieselbe Aufnahme, kein fünftes Bild
        gallery.items += FakeGallery.Item(7, File(c.cacheDir, "f1.dng").also { gallery.items.first { i -> i.id == 1L }.file.copyTo(it, true) }, "DCIM/Camera/", t + 2_001)
        gallery.favorites += 4L
        open()
        rule.onNodeWithText("Doppelte").performClick()
        rule.onNodeWithText("Fast gleich").performClick()
        wait("4 fast gleiche")
        wait("letzte Serie")
        // Vorgeschlagen ist Bild 3, der Favorit bleibt von selbst
        wait("Mein Vorschlag")
        wait("2 weg")
        rule.waitForIdle()
        shot("49_fast_gleich")
        rule.onNodeWithContentDescription("Bild 2").performClick()
        rule.onNodeWithText("Auch behalten").performClick()
        wait("1 weg")
        rule.onNodeWithText("Bleibt").performClick()
        rule.onNodeWithText("2 weg", substring = true).performClick()
        wait("Keine Serien mehr")
        assertEquals(setOf(uri(1), uri(2)), Gallery.queue(c).map { it.uri }.toSet())
        assertTrue("Ohne Android wird nichts gelöscht", gallery.asked.isEmpty())
        // Zurückholen, dann doch alle behalten
        rule.onNodeWithText("Letzte Serie zurückholen").performClick()
        wait("4 fast gleiche")
        assertTrue(Gallery.queue(c).isEmpty())
        rule.onNodeWithText("Alle behalten").performClick()
        wait("Keine Serien mehr")
        assertTrue(Gallery.queue(c).isEmpty())
        again()
        // Bild 6 ist genau dasselbe wie das behaltene Bild 2
        wait("noch 1")
        rule.onNodeWithText("Doppelte").performClick()
        rule.onNodeWithText("Fast gleich").performClick()
        wait("Keine Serien mehr")
    }

    @Test
    fun rasterMachtWirklichPlatz() {
        val c = rule.activity
        val usual = room
        room = { 1_200_000_000L }
        try {
            for (i in 1L..3L) add(i, shaken(i.toInt()), time = 1_760_000_000_000 + i * 200_000)
            open()
            wait("noch 3")
            rule.onNodeWithText("1,2 GB frei").assertExists()
            rule.onNodeWithText("Raster").performClick()
            rule.onNodeWithContentDescription("${gallery.items[0].file.name}, ", substring = true).performClick()
            rule.onNodeWithContentDescription("${gallery.items[2].file.name}, ", substring = true).performClick()
            shot("47b_raster")
            rule.onNodeWithText("2 in den Papierkorb", substring = true).performClick()
            wait("Platz jetzt frei machen?")
            assertEquals(setOf(1L, 3L), gallery.asked.single().toSet())
            // Im Papierkorb ist noch nichts gewonnen: Die App fragt gleich weiter
            wait("Platz jetzt frei machen?")
            shot("47c_platz")
            assertEquals(2, Gallery.trash(c).size)
            rule.onNodeWithText("Noch 30 Tage aufheben").performClick()
            rule.onNodeWithText("Wischen").performClick()
            wait("noch 1")
            // Dieselben Bilder noch einmal auf dem Handy: Das Gedächtnis kennt sie
            add(8, shaken(3), "Pictures/Kopie/")
            again()
            wait("noch 1")
        } finally {
            room = usual
        }
    }

    /** Zweimal dasselbe Bild, eins angekreuzt: Das andere bleibt, auch später beim Wischen, und niemand sortiert es von selbst aus. */
    @Test
    fun rasterLaesstDieZweiteKopie() {
        val c = rule.activity
        add(1, shaken(1), time = 1_760_000_000_000)
        add(2, shaken(1), "Pictures/Kopie/", time = 1_760_000_500_000)
        add(3, shaken(3), time = 1_760_001_000_000)
        open()
        wait("noch 2")
        rule.onNodeWithText("Raster").performClick()
        // Beim Wischen lagen beide auf einer Karte, hier hat jedes seine eigene
        rule.await(8000) { rule.onAllNodesWithText("3 Dateien", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("${gallery.items[0].file.name}, ", substring = true).performClick()
        rule.onNodeWithText("1 in den Papierkorb", substring = true).performClick()
        wait("Papierkorb leeren macht")
        rule.waitForIdle()
        assertEquals(listOf(1L), gallery.asked.single())
        runCatching { rule.onNodeWithText("Noch 30 Tage aufheben").performClick() }
        rule.onNodeWithText("Wischen").performClick()
        wait("noch 2")
        assertEquals(emptyList<Any>(), Gallery.queue(c))
    }

    @Test
    fun serieGehtInDenPapierkorb() {
        val c = rule.activity
        for (i in 1L..3L) add(i, shaken(i.toInt()), time = 1_760_000_000_000 + i * 2_000)
        open()
        rule.onNodeWithText("Doppelte").performClick()
        rule.onNodeWithText("Fast gleich").performClick()
        wait("2 weg")
        rule.onNodeWithText("2 weg", substring = true).performClick()
        wait("2 in den Papierkorb")
        rule.waitForIdle()
        rule.onNodeWithText("2 in den Papierkorb", substring = true).performClick()
        rule.await(8000) { gallery.asked.isNotEmpty() }
        rule.waitForIdle()
        assertEquals(setOf(1L, 2L), gallery.asked.single().toSet())
        rule.onNodeWithText("Letzte Serie zurückholen").assertDoesNotExist()
        // Eine Kopie des Behaltenen gilt auch als behalten, eine des Aussortierten geht mit
        add(8, shaken(3), "Pictures/Kopie/")
        add(9, shaken(1), "Pictures/Kopie/")
        again()
        wait("Hier bist du durch")
        assertEquals(listOf(uri(9)), Gallery.queue(c).map { it.uri })
    }

    @Test
    fun schonBehaltenesInSerien() {
        val c = rule.activity
        val t = 1_760_000_000_000
        for (i in 1L..3L) add(i, shaken(i.toInt()), time = t + i * 2_000)
        for (i in 11L..13L) add(i, Bitmap.createBitmap(turned(180f), 6 * (i.toInt() - 10), 5, 560, 746), time = t + 9_000_000 + i * 2_000)
        // Alle drei der einen Serie sind schon behalten, von der anderen eins
        for (i in listOf(11L, 12L, 13L, 1L)) Gallery.keep(c, uri(i))
        // Von selbst vorgemerkt, während die Serie schon angezeigt wird
        open()
        rule.onNodeWithText("Doppelte").performClick()
        rule.onNodeWithText("Fast gleich").performClick()
        wait("letzte Serie")
        wait("1 weg")
        Gallery.discard(c, uri(3), 5)
        rule.onNodeWithText("1 weg", substring = true).performClick()
        wait("Keine Serien mehr")
        assertEquals("Was bleibt, ist nicht mehr vorgemerkt", listOf(uri(2)), Gallery.queue(c).map { it.uri })
        rule.onNodeWithText("Letzte Serie zurückholen").performClick()
        // Sofort weg von der Seite: Es darf nichts nachträglich als aussortiert gelten
        rule.onAllNodesWithText("Fotos")[0].performClick()
        wait("noch 2")
        rule.waitForIdle()
        assertTrue(Gallery.queue(c).isEmpty())
        assertTrue("Früher Behaltenes bleibt behalten", uri(1).toString() in Gallery.settled(c))
        assertFalse(uri(3).toString() in Gallery.settled(c))
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        File(System.getProperty("screenshots.dir")!!).apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.layoutCheck(name)
    }

    @Test
    fun reihenfolge() {
        for (i in 1L..3L) add(i, turned(i * 90f), quality = 40 + 15 * i.toInt())
        open()
        wait("noch 3")
        rule.onNodeWithText("Größte").performClick()
        wait("In welcher Reihenfolge?")
        val v = rule.activity.window.decorView
        rule.onNodeWithText("Neueste zuerst").performClick()
        wait("Neueste")
        wait("12. Oktober 2025")
        again()
        wait("Neueste")
        assertEquals(Order.NEW, Gallery.order(rule.activity))
        val all = (1..60).map { Media(Uri.parse("content://m/$it"), "$it", if (it % 2 == 0) PhotoStore.FOLDER else "DCIM/", it.toLong(), it.toLong(), false) }
        assertFalse(Gallery.sort(all, Order.RANDOM) == Gallery.sort(all, Order.RANDOM))
        assertEquals(all.toSet(), Gallery.sort(all, Order.RANDOM).toSet())
        assertEquals("Neueste wirklich zuerst, auch eigene", all.reversed(), Gallery.sort(all, Order.NEW))
        assertEquals(all, Gallery.sort(all, Order.OLD))
        assertTrue(v.isAttachedToWindow)
    }
}
