package com.cpsauldev.sapere.editor

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.io.IOException

private const val SAMPLES = 44_100

/** Enough for voices. An hour takes about 29 MB. */
private const val BITS = 64_000

/** A recording of a note that is still going grows all the time. */
private const val LOST_AFTER = 60_000L

/** Records what the microphone hears. */
interface Recorder {
    /** Throws an IOException if the microphone can't be used. */
    fun start(file: File)

    /** Returns whether there is something in the file. */
    fun stop(): Boolean

    companion object {
        /** Tests don't have a microphone. */
        var create: (Context) -> Recorder = ::Microphone
    }
}

private class Microphone(private val context: Context) : Recorder {
    private var recorder: MediaRecorder? = null

    override fun start(file: File) {
        @Suppress("DEPRECATION")
        val recorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        try {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioChannels(1)
            recorder.setAudioSamplingRate(SAMPLES)
            recorder.setAudioEncodingBitRate(BITS)
            recorder.setOutputFile(file.path)
            recorder.prepare()
            recorder.start()
        } catch (error: IOException) {
            recorder.release()
            throw error
        } catch (error: RuntimeException) {
            // Another app has the microphone, or the permission is gone
            recorder.release()
            throw IOException("Couldn't record", error)
        }
        this.recorder = recorder
    }

    override fun stop(): Boolean {
        val recorder = recorder ?: return false
        this.recorder = null
        return try {
            recorder.stop()
            true
        } catch (_: RuntimeException) {
            // It was stopped before anything was recorded
            false
        } finally {
            recorder.release()
        }
    }
}

/** Where the audio is until it's saved with the note. */
fun recordingFile(cache: File) = File(cache, "recording.m4a")

/** Deletes what was being recorded when the app was killed. It can't be played without its end. */
fun deleteLostRecording(cache: File, now: Long = System.currentTimeMillis()) {
    val file = recordingFile(cache)
    if (now - file.lastModified() > LOST_AFTER) file.delete()
}
