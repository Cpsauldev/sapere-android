package com.cpsauldev.sapere.editor

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.core.ByteSource
import com.cpsauldev.sapere.core.Recording
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Plays the recordings of a note, one at a time. */
class AudioPlayer(private val store: NoteStore, private val file: () -> File) {
    private var player: MediaPlayer? = null

    /** The number of the file of the recording that is playing or paused. */
    var asset by mutableStateOf<Int?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set

    /** In milliseconds. It only changes with [update]. */
    var position by mutableLongStateOf(0)
        private set

    /** Continues if it was paused. Throws an IOException if it can't be played. */
    suspend fun play(recording: Recording) {
        if (asset != recording.asset) {
            stop()
            asset = recording.asset
        }
        val ready = player ?: prepare(recording.asset) ?: return
        ready.start()
        isPlaying = true
    }

    /** Null if the person chose another one in the meantime. */
    private suspend fun prepare(number: Int): MediaPlayer? {
        val new = MediaPlayer()
        try {
            withContext(Dispatchers.IO) { new.open(number) }
        } catch (error: Exception) {
            new.release()
            if (asset == number) asset = null
            throw if (error is RuntimeException) IOException("Couldn't play the audio", error) else error
        }
        if (asset != number || player != null) {
            new.release()
            return null
        }
        new.setOnCompletionListener {
            isPlaying = false
            seek(0)
        }
        new.setOnErrorListener { _, _, _ ->
            stop()
            true
        }
        new.seekTo(position.toInt())
        player = new
        return new
    }

    private fun MediaPlayer.open(number: Int) {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        setAudioAttributes(attributes.setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        val audio = store.asset(file(), number)
        if (store.isProtected(audio)) setDataSource(ByteSource(store.read(audio))) else setDataSource(audio.path)
        prepare()
    }

    fun pause() {
        if (!isPlaying) return
        player?.pause()
        isPlaying = false
        update()
    }

    fun seek(to: Long) {
        player?.seekTo(to.toInt())
        position = to
    }

    /** Reads where it is now. */
    fun update() {
        player?.let { position = it.currentPosition.toLong() }
    }

    fun stop() {
        player?.release()
        player = null
        asset = null
        isPlaying = false
        position = 0
    }
}
