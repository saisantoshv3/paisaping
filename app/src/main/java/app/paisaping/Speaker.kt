package app.paisaping

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.io.File
import java.util.Locale

/**
 * Speaks through the phone's own text-to-speech engine.
 *
 * The engine writes a sound file and this app plays it. If the engine played it directly, Android 17's
 * background audio rules would judge the engine, which is in the background, and could mute it.
 * Everything here runs on the main thread.
 */
class Speaker private constructor(private val context: Context) {
    private enum class State { STARTING, READY, FAILED }

    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<String>()
    private val clip = File(context.cacheDir, "speech.wav")
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private var state = State.STARTING
    private var busy = false
    private val tts: TextToSpeech = TextToSpeech(context) { status -> main.post { onReady(status) } }

    private fun onReady(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            state = State.FAILED
            queue.clear()
            Log.w(TAG, "Text-to-speech unavailable: $status")
            return
        }
        if (tts.setLanguage(Locale.forLanguageTag("en-IN")) < TextToSpeech.LANG_AVAILABLE) {
            tts.setLanguage(Locale.ENGLISH)
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) { main.post(::play) }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String) { main.post { finish("Speech engine failed") } }
        })
        state = State.READY
        next()
    }

    /** False if this phone has no working speech engine. */
    fun say(text: String): Boolean {
        if (state == State.FAILED) return false
        queue += text
        next()
        return true
    }

    private fun next() {
        if (busy || state != State.READY) return
        val text = queue.removeFirstOrNull() ?: return
        busy = true
        if (tts.synthesizeToFile(text, null, clip, "speech") != TextToSpeech.SUCCESS) finish("Speech engine refused")
    }

    private fun play() {
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(attributes)
            player.setDataSource(clip.path)
            player.setOnCompletionListener { it.release(); finish() }
            player.setOnErrorListener { p, what, _ -> p.release(); finish("Playback failed: $what"); true }
            player.prepare()
            player.start()
        } catch (e: java.io.IOException) {
            player.release()
            finish("Could not play speech: $e")
        }
    }

    private fun finish(problem: String? = null) {
        if (problem != null) Log.w(TAG, problem)
        clip.delete()
        busy = false
        next()
    }

    companion object {
        private const val TAG = "PaisaPing"
        @Volatile private var instance: Speaker? = null
        fun get(context: Context): Speaker =
            instance ?: synchronized(this) { instance ?: Speaker(context.applicationContext).also { instance = it } }
    }
}
