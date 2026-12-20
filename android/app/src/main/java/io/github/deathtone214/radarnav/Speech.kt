package io.github.deathtone214.radarnav

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Text to speech that ducks other audio (radio, music) while it talks. */
class Speech(ctx: Context, private val onDone: ((String) -> Unit)? = null) {
    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attrs).build()
    private var ready = false
    private val pendingBeforeReady = ArrayList<Triple<String, Boolean, String>>()
    private val active = AtomicInteger(0)
    private val seq = AtomicInteger(0)

    private lateinit var tts: TextToSpeech

    init {
        tts = TextToSpeech(ctx.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts.language = Locale.US
                tts.setAudioAttributes(attrs)
                pendingBeforeReady.forEach { say(it.first, it.second, it.third) }
            }
            pendingBeforeReady.clear()
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { finished(id) }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { finished(id) }
            override fun onStop(id: String?, interrupted: Boolean) { finished(id) }
        })
    }

    private fun finished(id: String?) {
        if (active.decrementAndGet() <= 0) {
            active.set(0)
            am.abandonAudioFocusRequest(focus)
        }
        if (id != null) onDone?.invoke(id)
    }

    /** flush = interrupt whatever is being said. Returns the utterance id. */
    fun say(text: String, flush: Boolean = false, id: String = "u" + seq.incrementAndGet()): String {
        if (!ready) { pendingBeforeReady.add(Triple(text, flush, id)); return id }
        am.requestAudioFocus(focus)
        active.incrementAndGet()
        tts.speak(text, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, Bundle(), id)
        return id
    }

    fun stop() {
        tts.stop()
        active.set(0)
        am.abandonAudioFocusRequest(focus)
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }
}
