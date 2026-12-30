package app.blickwinkel

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class CheckTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val before = room
    private fun run(eye: CameraEngine.Eye = CameraEngine.Eye.GOOD, ai: suspend () -> app.blickwinkel.composer.Composer? = { null }) = runBlocking { Check.run(context, eye, ai = ai) }.associateBy { it.title }

    @After
    fun zurueck() {
        room = before
        Starts.forget()
        File(context.filesDir, "gerettet").deleteRecursively()
    }

    @Test
    fun `sagt, was fehlt, und stuerzt selbst nie ab`() {
        shadowOf(context).denyPermissions(Manifest.permission.CAMERA)
        room = { 150_000_000L }
        for (ai in listOf<suspend () -> app.blickwinkel.composer.Composer?>({ null }, { throw UnsatisfiedLinkError("weg") })) {
            val all = run(ai = ai)
            assertEquals(Finding.State.BAD, all.getValue("Motivsuche").state)
            assertEquals(Finding.State.BAD, all.getValue("Kamera").state)
            assertEquals(Finding.State.BAD, all.getValue("Speicherplatz").state)
            assertTrue(Check.verdict(all.values.toList()).endsWith("Sachen gehen nicht"))
        }
        assertTrue(Check.line(run { throw UnsatisfiedLinkError("weg") }.values.toList()).contains("Motivsuche Problem (java.lang.UnsatisfiedLinkError: weg"))
    }

    @Test
    fun `gerettete Fotos und wenig Platz`() {
        room = { 1_500_000_000L }
        assertEquals("1,5 GB frei, das reicht nicht mehr lange. Unter „Aufräumen“ wirst du schnell etwas los.", run().getValue("Speicherplatz").text)
        room = { 9_000_000_000L }
        assertEquals(Finding.State.GOOD, run().getValue("Speicherplatz").state)
        File(context.filesDir, "gerettet").apply { mkdirs() }.resolve("1.jpg").writeText("x")
        assertEquals("9,0 GB frei. Ein Foto wartet noch in der App. Öffne sie neu, dann kommt alles in die Galerie.", run().getValue("Speicherplatz").text)
        room = { 100_000_000L }
        assertTrue(run().getValue("Speicherplatz").text.contains("Räum etwas weg"))
    }
}
