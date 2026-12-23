package app.blickwinkel

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Liest Ansagen laut vor. Kann das Handy kein Deutsch sprechen, piept es und der Text steht groß auf dem Bildschirm. */
class Voice(context: Context) {
    private val app = context.applicationContext
    private var ready: Boolean? = null
    private var waiting: String? = null
    private var asked = 0L
    private val tones = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 90) }.getOrNull()
    private val tts: TextToSpeech = TextToSpeech(app) { status -> started(status == TextToSpeech.SUCCESS) }

    private fun started(ok: Boolean) {
        ready = ok && runCatching { tts.setLanguage(Locale.GERMANY) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false)
        waiting?.let(::say)
        waiting = null
    }

    /** Läuft die letzte Ansage noch? Nach acht Sekunden gilt sie als fertig, auch wenn die Sprachausgabe hängt. */
    val speaking: Boolean
        get() {
            val time = SystemClock.uptimeMillis() - asked
            if (time > 8000) return false
            // Bis das erste Wort kommt, vergeht ein Moment. Ohne Stimme: Zeit zum Lesen
            return if (ready == true) time < 400 || tts.isSpeaking else time < if (ready == null) 4000 else 1500
        }

    /** Steht die Lautstärke auf null, hört man keine Ansage. */
    val mute get() = (app.getSystemService(Context.AUDIO_SERVICE) as AudioManager).getStreamVolume(AudioManager.STREAM_MUSIC) == 0

    fun say(text: String) {
        asked = SystemClock.uptimeMillis()
        when (ready) {
            true -> tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ansage")
            false -> beep()
            null -> waiting = text
        }
    }

    /** [last]: hoher Ton, gleich löst die Kamera aus. */
    fun beep(last: Boolean = false) {
        tones?.startTone(if (last) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP, if (last) 300 else 130)
    }

    fun close() {
        tts.stop()
        tts.shutdown()
        tones?.release()
    }
}
