package com.cpsauldev.sapere.books

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import java.io.Closeable
import java.io.IOException
import kotlinx.coroutines.delay

/** For the voice of a book. */
val SPEECH_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

/** Where the voice is heard. */
interface SoundOutput : Closeable {
    val sampleRate: Int

    /** Faster or slower, with the same tone. */
    var speed: Float

    /** Returns once the sound has almost ended. While it's paused, it waits. */
    suspend fun write(sound: ShortArray)
    fun play()
    fun pause()
}

class SpeakerOutput(override val sampleRate: Int) : SoundOutput {
    private val track: AudioTrack

    init {
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val least = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        try {
            track = AudioTrack.Builder().setAudioAttributes(SPEECH_ATTRIBUTES).setAudioFormat(format)
                // Half a second, so that what is highlighted is what is heard. A fast voice needs more than the least.
                .setBufferSizeInBytes(maxOf(least * 2, sampleRate)).setTransferMode(AudioTrack.MODE_STREAM).build()
        } catch (error: UnsupportedOperationException) {
            throw IOException("Couldn't open the speaker", error)
        }
    }

    override var speed = 1f
        set(value) {
            field = value
            track.playbackParams = PlaybackParams().setSpeed(value).setPitch(1f)
        }

    override suspend fun write(sound: ShortArray) {
        var written = 0
        while (written < sound.size) {
            val count = track.write(sound, written, sound.size - written, AudioTrack.WRITE_NON_BLOCKING)
            if (count < 0) throw IOException("The speaker answered $count")
            written += count
            if (written < sound.size) delay(if (track.playState == AudioTrack.PLAYSTATE_PLAYING) 50 else 250)
        }
    }

    override fun play() = track.play()
    override fun pause() = track.pause()
    override fun close() = track.release()
}
