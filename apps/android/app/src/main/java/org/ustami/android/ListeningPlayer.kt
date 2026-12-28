package org.ustami.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** Plays only files that are already on the device. The network does not affect listening. */
class ListeningPlayer(private val context: Context, private val saved: (String, Int) -> Unit, private val finished: (String) -> Unit,
                      private val broken: (String) -> Unit) {
    var current by mutableStateOf<String?>(null); private set
    var playing by mutableStateOf(false); private set
    var time by mutableIntStateOf(0); private set
    var duration by mutableIntStateOf(0); private set
    /** Share of the maximum volume. */
    var volume by mutableStateOf(1f); private set

    private val manager = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { if (it != AudioManager.AUDIOFOCUS_GAIN) pause() }.build()
    /** The headphones were disconnected: pause so that the learner misses nothing. */
    private val noisy = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = pause() }
    private var player: MediaPlayer? = null
    private var seeking = false

    init { context.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) }

    fun readVolume() {
        volume = manager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }

    fun play(file: File, name: String, from: Int = 0) { load(file, name, from); resume() }

    /** Prepares a recording without starting it. With [rewinds] it goes back to the start at its end instead of counting as played. */
    fun load(file: File, name: String, from: Int = 0, rewinds: Boolean = false) {
        stop()
        val next = MediaPlayer()
        try {
            next.setAudioAttributes(attributes)
            next.setDataSource(file.path)
            next.prepare()
        } catch (failure: Exception) { next.release(); throw failure }
        next.seekTo(from.coerceIn(0, maxOf(0, next.duration - 100)))
        next.setOnSeekCompleteListener { seeking = false }
        next.setOnCompletionListener {
            if (rewinds) { playing = false; manager.abandonAudioFocusRequest(focus); seek(0) } else { stop(remember = false); finished(name) }
        }
        // Without a handler Android would report the error as completion, and the recording would wrongly count as played.
        next.setOnErrorListener { _, _, _ -> stop(remember = false); broken(name); true }
        player = next
        current = name
        duration = next.duration
        time = next.currentPosition
    }

    fun resume() {
        val ready = player ?: return
        if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        ready.start()
        playing = true
    }

    fun pause() {
        val active = player ?: return
        if (!playing) return
        active.pause()
        playing = false
        tick()
    }

    /** Moves to any place of the recording. It keeps playing or stays paused. */
    fun seek(to: Int) {
        val active = player ?: return
        // The very end would finish the recording at once.
        time = to.coerceIn(0, maxOf(0, duration - 100))
        seeking = true
        active.seekTo(time.toLong(), MediaPlayer.SEEK_CLOSEST)
        current?.let { saved(it, time) }
    }

    /** Remembers the position to continue after a call or a restart. */
    fun tick() {
        val active = player ?: return
        // Until the seek ends, the player still reports the old position.
        if (!seeking) time = active.currentPosition
        current?.let { saved(it, time) }
    }

    fun stop(remember: Boolean = true) {
        if (remember) pause()
        player?.release()
        player = null
        seeking = false
        playing = false
        current = null
        time = 0
        duration = 0
        manager.abandonAudioFocusRequest(focus)
    }

    fun release() { stop(); context.unregisterReceiver(noisy) }
}
