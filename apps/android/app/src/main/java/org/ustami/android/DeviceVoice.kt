package org.ustami.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred

/** Reads a German text with a voice of the device when the server has no recording. Only voices that work offline are used. */
open class DeviceVoice(private val context: Context) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener({ if (it < 0) stop() }, Handler(Looper.getMainLooper())).build()
    private var engine: TextToSpeech? = null
    private var ready: CompletableDeferred<Boolean>? = null
    private var turn = 0
    /** Becomes true when the text has been read or stopped and false when the engine has failed. */
    private var reading: CompletableDeferred<Boolean>? = null
    /** The headphones were disconnected: the rest must not sound aloud. */
    private val noisy = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = stop() }

    init { context.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) }

    /** Starting the engine takes a moment, so it happens at the first use. A failed start is tried again next time. */
    private suspend fun start(): Boolean {
        val waiting = ready ?: CompletableDeferred<Boolean>().also { started ->
            ready = started
            engine = TextToSpeech(context) { started.complete(it == TextToSpeech.SUCCESS) }
        }
        if (waiting.await()) return true
        if (ready === waiting) shutdown()
        return false
    }

    /** Returns at the end. False if the device has no German voice that works offline or the engine fails. [wanted] tells whether the text is still asked for. */
    open suspend fun speak(text: String, wanted: () -> Boolean): Boolean {
        if (!start()) return false
        val speech = engine ?: return false
        val voice = runCatching { speech.voices }.getOrNull().orEmpty().filter {
            it.locale.language in LANGUAGE && !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        }.maxWithOrNull(compareBy({ it.locale.country in COUNTRY }, { it.quality })) ?: return false
        if (!wanted()) return true
        stop()
        if (speech.setVoice(voice) != TextToSpeech.SUCCESS || manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        val id = "${++turn}"
        val ended = CompletableDeferred<Boolean>()
        reading = ended
        // A text that was stopped has let the focus go already, and the next one may hold it.
        fun end(read: Boolean) { if (ended.complete(read)) manager.abandonAudioFocusRequest(focus) }
        speech.setAudioAttributes(attributes)
        // The engine only queues the text. Whether it was read is known later, and the answers come on another thread.
        speech.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit
            override fun onDone(utteranceId: String) { if (utteranceId == id) end(true) }
            @Deprecated("Required by the class") override fun onError(utteranceId: String) { if (utteranceId == id) end(false) }
        })
        if (speech.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) end(false)
        return ended.await()
    }

    open fun stop() {
        reading?.complete(true)
        reading = null
        engine?.stop()
        manager.abandonAudioFocusRequest(focus)
    }

    fun release() {
        stop()
        shutdown()
        context.unregisterReceiver(noisy)
    }

    private fun shutdown() {
        engine?.shutdown()
        engine = null
        ready = null
    }

    private companion object {
        /** Some engines name the locale with three letters. */
        val LANGUAGE = setOf("de", "deu", "ger")
        val COUNTRY = setOf("DE", "DEU")
    }
}
