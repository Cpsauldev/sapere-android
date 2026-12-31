package com.cpsauldev.sapere.books

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException

/** Plays a sentence with a voice, which comes with the app, so it isn't necessary to download it. */
class VoiceSample(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var player: MediaPlayer? = null
    var playing by mutableStateOf<Voice?>(null)
        private set

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(SPEECH_ATTRIBUTES)
        .setOnAudioFocusChangeListener { if (it < 0) stop() }.build()

    fun play(voice: Voice) {
        stop()
        // Not both at once
        BookSpeaker.current?.pause()
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        playing = voice
        val player = MediaPlayer().also { player = it }
        try {
            context.assets.openFd("voices/${voice.id}.ogg").use { player.setDataSource(it) }
            player.setAudioAttributes(SPEECH_ATTRIBUTES)
            player.setOnCompletionListener { stop() }
            player.setOnErrorListener { _, _, _ -> stop().let { true } }
            player.setOnPreparedListener { it.start() }
            player.prepareAsync()
        } catch (error: IOException) {
            Log.w("VoiceSample", "Couldn't play ${voice.id}", error)
            stop()
        }
    }

    fun stop() {
        playing = null
        player?.release()
        player = null
        audio.abandonAudioFocusRequest(focus)
    }
}
