package app.blickwinkel

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.blickwinkel.composer.Composer
import app.blickwinkel.composer.ModelFiles
import app.blickwinkel.composer.PROBED
import app.blickwinkel.composer.PortraitFinder
import app.blickwinkel.composer.coach
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Was der Selbsttest zu einem Teil der App sagt. [detail] steht nur im Bericht. */
data class Finding(val title: String, val text: String, val state: State = State.GOOD, val detail: String = "") {
    enum class State { GOOD, HINT, BAD }
}

/**
 * Prüft, ob alles geht, worauf die App baut, und sagt in einfachen Worten, was zu tun ist. Gedacht für die Zeit ohne Updates: Ändert ein
 * neues Android etwas, sieht man hier, woran es liegt.
 */
object Check {
    /** [eye]: wie es der Kamera zuletzt ging; [ai]: die KI, null oder ein Fehler = sie startet nicht. [files]: die Modelle, null = Posen nicht prüfen. */
    suspend fun run(context: Context, eye: CameraEngine.Eye, files: ModelFiles? = null, ai: suspend () -> Composer?): List<Finding> = withContext(Dispatchers.Default) {
        listOfNotNull(search(ai), files?.takeIf { !Starts.careful }?.let { poses(context, it) }, camera(context, eye), sensor(context), gallery(context), space(context))
    }

    private suspend fun search(ai: suspend () -> Composer?): Finding {
        val title = "Motivsuche"
        if (Starts.careful) return Finding(title, "Aus, weil die App zweimal gleich nach dem Öffnen abgestürzt ist. Schließ sie ganz und öffne sie neu, dann versucht sie es wieder.", Finding.State.BAD, "sparsamer Start")
        return try {
            val c = ai() ?: return Finding(title, BROKEN, Finding.State.BAD, "KI fehlt")
            c.probe()
            // Der zweite Durchgang zählt, beim ersten wärmt sie sich erst auf
            val start = SystemClock.elapsedRealtime()
            val f = c.probe()
            val ms = SystemClock.elapsedRealtime() - start
            val detail = "$ms ms, " + (f?.let { String.format(Locale.ROOT, "%.4f %.4f %.4f", it.left, it.top, it.width) } ?: "nichts")
            when {
                f == null -> Finding(title, "Läuft, hat das Testmotiv aber nicht gefunden. Starte das Handy neu und prüf noch mal.", Finding.State.HINT, detail)
                abs(f.width - PROBED) > 0.02f -> Finding(title, "Läuft (${seconds(ms)}). Dein Handy rundet etwas anders als geplant, Vorschläge können leicht abweichen.", Finding.State.HINT, detail)
                else -> Finding(title, "Findet das Testmotiv in ${seconds(ms)}.", detail = detail)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Finding(title, BROKEN, Finding.State.BAD, Journal.trace(e).take(300))
        }
    }

    /** Erkennt die App auf einem mitgelieferten Vorbild Gesicht und Hand so wie beim Bauen? */
    private suspend fun poses(context: Context, files: ModelFiles): Finding {
        val title = "Posen"
        return try {
            val t = Templates.builtIn(context).first { it.portrait?.hands?.isNotEmpty() == true }
            val img = PhotoStore.rgb(checkNotNull(Templates.photo(context, t)) { "Vorbild fehlt" })
            PortraitFinder(files, 4).use { f ->
                f.find(img)
                val start = SystemClock.elapsedRealtime()
                val me = f.find(img)
                val detail = "${SystemClock.elapsedRealtime() - start} ms, " + (me?.let { "${it.hands.size} Hand" + String.format(Locale.ROOT, ", %.2f", coach(t.portrait!!, it, mirror = true, held = true).match) } ?: "niemand")
                if (me != null && coach(t.portrait!!, me, mirror = true, held = true).ready) Finding(title, "Erkennt Gesicht und Hände.", detail = detail)
                else Finding(title, "Gesicht oder Hände werden nicht richtig erkannt. Die Vorbilder kannst du trotzdem benutzen.", Finding.State.HINT, detail)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Finding(title, "Die Ansagen gehen gerade nicht. Die Vorbilder kannst du trotzdem benutzen.", Finding.State.HINT, Journal.trace(e).take(300))
        }
    }

    private fun seconds(ms: Long) = String.format(Locale.GERMANY, "%.1f Sekunden", ms / 1000f)

    private fun camera(context: Context, eye: CameraEngine.Eye): Finding {
        val title = "Kamera"
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            return Finding(title, "Nicht erlaubt. Handy-Einstellungen, Apps, Blickwinkel, Berechtigungen, Kamera.", Finding.State.BAD)
        return try {
            val manager = context.getSystemService(CameraManager::class.java)
            val back = manager.cameraIdList.map { manager.getCameraCharacteristics(it) }.filter { it.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
            val main = back.firstOrNull() ?: return Finding(title, "Android meldet keine Rückkamera. Starte das Handy neu.", Finding.State.BAD)
            val zoom = main.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            val detail = "${eye.name}, ${back.size} hinten, ${main.physicalCameraIds.size} Linsen, Zoom $zoom"
            val reach = zoom?.let { String.format(Locale.GERMANY, "Zoom von %.1fx bis %.0fx. ", it.lower, it.upper) }.orEmpty()
            when (eye) {
                CameraEngine.Eye.BUSY -> Finding(title, "Eine andere App hat sie gerade. Schließ andere Kamera-Apps und Videoanrufe.", Finding.State.BAD, detail)
                CameraEngine.Eye.DEAD -> Finding(title, "Ging zuletzt nicht an. Schließ andere Kamera-Apps und öffne die Kamera noch mal, sonst starte das Handy neu.", Finding.State.BAD, detail)
                CameraEngine.Eye.SIMPLE -> Finding(title, "Fotografieren geht, die Suche im Sucher gerade nicht. Schließ die App ganz und öffne sie neu.", Finding.State.HINT, detail)
                // Ob Android sie in den Schnelleinstellungen gesperrt hat, sagt es keiner App
                else -> Finding(title, "${reach}Bleibt der Sucher schwarz, schau in den Schnelleinstellungen nach „Kamerazugriff“.", detail = detail)
            }
        } catch (e: Exception) {
            Finding(title, "Android gibt die Kamera gerade nicht her. Schließ andere Kamera-Apps oder starte das Handy neu.", Finding.State.BAD, "$e")
        }
    }

    private fun sensor(context: Context): Finding {
        val m = context.getSystemService(SensorManager::class.java)
        val there = listOf(Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR).any { m.getDefaultSensor(it) != null }
        return if (there) Finding("Gerade Fotos", "Der Lagesensor ist da.") else Finding("Gerade Fotos", "Ohne Lagesensor kann ich Fotos nicht von selbst gerade rücken.", Finding.State.HINT)
    }

    private fun gallery(context: Context) = when (Gallery.access(context)) {
        Gallery.Access.ALL -> if (Gallery.version(context) != null) Finding("Galerie", "Alle Fotos sind freigegeben.")
        else Finding("Galerie", "Android antwortet gerade nicht. Starte das Handy neu.", Finding.State.BAD, "keine Version")
        Gallery.Access.SOME -> Finding("Galerie", "Ich sehe nur einen Teil. Für „Schätze“ und „Aufräumen“ gib alle frei: Handy-Einstellungen, Apps, Blickwinkel, Berechtigungen, Fotos und Videos.", Finding.State.HINT)
        Gallery.Access.NONE -> Finding("Galerie", "Nicht freigegeben. „Schätze“ und „Aufräumen“ gehen erst, wenn du es dort erlaubst.", Finding.State.HINT)
    }

    private fun space(context: Context): Finding {
        val free = room(context)
        val saved = rescued(context)
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        val detail = "${free / 1_000_000} MB frei, $saved gerettet, ${memory.totalMem / 1_000_000} MB Arbeitsspeicher"
        val amount = String.format(Locale.GERMANY, "%.1f GB frei", free / 1e9)
        val wait = if (saved == 1) "Ein Foto wartet" else "$saved Fotos warten"
        return when {
            saved > 0 && free < TIGHT -> Finding("Speicherplatz", "$amount. $wait noch auf Platz. Räum etwas weg und öffne dann die Kamera.", Finding.State.BAD, detail)
            saved > 0 -> Finding("Speicherplatz", "$amount. $wait noch in der App. Öffne sie neu, dann kommt alles in die Galerie.", Finding.State.HINT, detail)
            free < LITTLE -> Finding("Speicherplatz", "$amount, das reicht nicht mehr lange. Unter „Aufräumen“ wirst du schnell etwas los.", if (free < TIGHT) Finding.State.BAD else Finding.State.HINT, detail)
            else -> Finding("Speicherplatz", "$amount.", detail = detail)
        }
    }

    /** Für den Bericht, eine Zeile. */
    fun line(all: List<Finding>) = all.joinToString("; ") { f -> "${f.title} ${mapOf(Finding.State.GOOD to "gut", Finding.State.HINT to "Hinweis", Finding.State.BAD to "Problem")[f.state]}" + if (f.detail.isEmpty()) "" else " (${f.detail})" }

    fun verdict(all: List<Finding>) = when (val bad = all.count { it.state == Finding.State.BAD }) {
        0 -> if (all.any { it.state == Finding.State.HINT }) "Läuft, mit kleinen Hinweisen" else "Alles in Ordnung"
        1 -> "Eine Sache geht nicht"
        else -> "$bad Sachen gehen nicht"
    }

    private const val BROKEN = "Startet nicht. Fotografieren geht trotzdem. Schließ die App ganz und öffne sie neu, sonst starte das Handy neu."
    private const val LITTLE = 2_000_000_000L
    private const val TIGHT = 200_000_000L
}

/** [all]: null, solange geprüft wird. */
@Composable
fun CheckScreen(all: List<Finding>?, onAgain: () -> Unit, onReport: () -> Unit, onBack: () -> Unit) = Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
    BackHead("Selbsttest", onBack)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(18.dp)) {
        Text(all?.let(Check::verdict) ?: "Ich prüfe alles durch …", Modifier.padding(top = 8.dp), style = Heading)
        all?.forEach { f ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val (icon, color, word) = when (f.state) {
                    Finding.State.GOOD -> Triple(Icons.Rounded.Check, Green, "Gut")
                    Finding.State.HINT -> Triple(Icons.Rounded.PriorityHigh, Yellow, "Hinweis")
                    Finding.State.BAD -> Triple(Icons.Rounded.Close, Red, "Problem")
                }
                Icon(icon, word, tint = color)
                Column {
                    Text(f.title, style = Label)
                    Text(f.text, Modifier.padding(top = 2.dp))
                }
            }
        }
    }
    if (all != null) Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(8.dp)) {
        ActionButton("Noch mal prüfen", Modifier.weight(1f), onClick = onAgain)
        ActionButton("Bericht teilen", Modifier.weight(1f), strong = true, onClick = onReport)
    }
}
