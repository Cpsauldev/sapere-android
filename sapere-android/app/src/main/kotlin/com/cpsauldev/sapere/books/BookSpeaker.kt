package com.cpsauldev.sapere.books

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.PowerManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.currentLanguage
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.produce
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import kotlin.time.TimeSource

/** Sentences that are ready before they're needed. */
private const val AHEAD = 2

/**
 * Of a sentence, in milliseconds, before it's heard. The rest is made while
 * it's read. If the device is too slow for that, it becomes longer.
 */
private const val MARGIN = 1500
private const val LONGEST_MARGIN = 12_000

/** A part that takes longer than this has been missed. */
private const val LONGEST_WAIT = 400

/** Between sentences, in milliseconds. */
private const val PAUSE = 250
private const val PARAGRAPH_PAUSE = 500

/** It takes memory, so it doesn't stay paused for longer. */
private const val LONGEST_PAUSE = 30 * 60_000L

val VOICE_SPEEDS = listOf(0.8f, 1f, 1.2f, 1.5f, 1.8f)

/** When the voice stops by itself. */
sealed interface SleepTimer {
    data class Minutes(val count: Int) : SleepTimer
    data object Chapter : SleepTimer
}

/**
 * Reads a book aloud, also when it isn't on the screen. There is only one.
 * Everything is on the main thread, except making the sound.
 */
class BookSpeaker(
    private val context: Context,
    private val voices: VoiceSource = Voices.of(context),
    private val openOutput: (sampleRate: Int) -> SoundOutput = ::SpeakerOutput,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val settings = Settings.of(context)
    private val store = BookStore.of(context)
    private val audio = context.getSystemService(AudioManager::class.java)

    var bookId by mutableStateOf<String?>(null)
        private set
    val book get() = bookId?.let { store[it] }
    var chapter by mutableStateOf("")
        private set

    /** The person wants to listen, even if it isn't ready yet. */
    var isPlaying by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set

    /** The sentence that is heard. */
    var place by mutableStateOf<Locator?>(null)
        private set

    /** Something went wrong, and it has stopped. */
    var hasFailed by mutableStateOf(false)
    var sleepTimer by mutableStateOf<SleepTimer?>(null)
        private set

    /** For the notification. */
    var onChange: () -> Unit = {}

    private var publication: Publication? = null
    private var text: BookText? = null

    /** The model that is open. They take much memory, so there's only one. */
    var model: VoiceModel? = null
        private set
    private var synthesizer: Synthesizer? = null
    private var margin = MARGIN
    private var output: SoundOutput? = null
    private var spoken: SpokenPlace? = null
    private var reading: Job? = null
    private var sleeping: Job? = null
    private var waiting: Job? = null

    /** What is ready has another voice. */
    private var isStale = false

    /** Another app has the sound for a moment. */
    private var isInterrupted = false

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(SPEECH_ATTRIBUTES).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> if (isInterrupted) resume()
                AudioManager.AUDIOFOCUS_LOSS -> pause()
                else -> if (isPlaying) {
                    pauseSound()
                    isInterrupted = true
                }
            }
        }.build()

    private val lock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sapere:book").apply { setReferenceCounted(false) }

    /** The headphones have been unplugged. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = pause()
    }
    private var isListening = false

    /** Reads a book from a place of its pages. */
    fun play(id: String, from: Locator?) {
        val previous = reading
        if (id != bookId) close()
        bookId = id
        hasFailed = false
        start(previous) { text -> text.find(from) }
    }

    private fun start(previous: Job? = reading, find: suspend (BookText) -> SpokenPlace?) {
        previous?.cancel()
        if (!takeSound()) return
        isStale = false
        isLoading = true
        reading = scope.launch {
            try {
                previous?.join()
                val text = text ?: openText()
                val first = find(text)
                if (first != null) read(text, first)
                stop()
            } catch (error: IOException) {
                Log.w("BookSpeaker", "Couldn't read aloud", error)
                fail()
            }
        }
        SpeechService.start(context)
        onChange()
    }

    private fun fail() {
        stop()
        hasFailed = true
    }

    private suspend fun openText(): BookText {
        store.load()
        val book = book ?: throw IOException("There isn't a book")
        val opened = Publications.of(context).open(store.file(book))
        publication = opened
        val languages = voices.languages
        val shown = currentLanguage(context.resources).substringBefore('-')
        val other = shown.takeIf { it in languages } ?: languages.firstOrNull() ?: throw IOException("There aren't any voices")
        return BookText(opened, book.spokenLanguage.ifEmpty { null }, other, languages).also { text = it }
    }

    private suspend fun open(model: VoiceModel): Synthesizer {
        synthesizer?.let { if (this.model === model) return it }
        closeModel()
        // It isn't lost if it's cancelled while it opens
        return withContext(NonCancellable) {
            val opened = voices.open(model)
            if (bookId == null) {
                opened.close()
                throw CancellationException("It has stopped")
            }
            this@BookSpeaker.model = model
            opened.also { synthesizer = it }
        }
    }

    private fun closeModel() {
        synthesizer?.close()
        synthesizer = null
        model = null
    }

    /** The [parts] come while it's being read. */
    private class Sound(val place: SpokenPlace, val utterance: Utterance, val sampleRate: Int, val parts: ReceiveChannel<ShortArray>)

    /** Returns at the end of the book. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun read(text: BookText, first: SpokenPlace) = coroutineScope {
        val sounds = produce(capacity = AHEAD) {
            var next: SpokenPlace? = first
            while (next != null) {
                val utterance = text.at(next) ?: break
                val (model, voice) = voices.voiceOf(utterance.language) ?: throw IOException("There isn't a voice for ${utterance.language}")
                val synthesizer = open(model)
                val parts = Channel<ShortArray>(Channel.UNLIMITED)
                send(Sound(next, utterance, synthesizer.sampleRate, parts))
                synthesizer.speak(utterance.text, utterance.language, voice) { parts.trySend(it) }
                parts.close()
                next = text.after(next)
            }
        }
        var last: SpokenPlace? = null
        try {
            while (true) {
                isLoading = sounds.isEmpty
                val sound = sounds.receiveCatching().getOrNull() ?: break
                val hasNewFile = last != null && last.file != sound.place.file
                if (hasNewFile && sleepTimer == SleepTimer.Chapter) {
                    spoken = sound.place
                    sleepAfter(null)
                    pause()
                }
                val isNewParagraph = last != null && spokenElement != elementOf(sound.utterance)
                last = sound.place
                spokenElement = elementOf(sound.utterance)
                var ready = gather(sound)
                val output = outputFor(sound.sampleRate)
                if (isNewParagraph) output.write(silence(PARAGRAPH_PAUSE - PAUSE, sound.sampleRate))
                arrived(text, sound)
                while (ready.isNotEmpty()) {
                    isLoading = false
                    for (part in ready) output.write(part)
                    ready = nextParts(sound)
                }
                output.write(silence(PAUSE, sound.sampleRate))
            }
            // What is still in the speaker
            delay(700)
        } finally {
            output?.close()
            output = null
        }
    }

    private suspend fun outputFor(sampleRate: Int): SoundOutput {
        output?.let {
            if (it.sampleRate == sampleRate) return it
            // What is still in the speaker
            delay(700)
            it.close()
            output = null
        }
        return openOutput(sampleRate).also {
            output = it
            it.speed = settings.bookVoiceSpeed
            if (isPlaying) it.play()
        }
    }

    /** Enough of a sentence to start, or all of it. */
    private suspend fun gather(sound: Sound): List<ShortArray> = buildList {
        var missing = (sound.sampleRate * (margin / 1000f) * settings.bookVoiceSpeed).toInt()
        while (missing > 0) {
            val part = sound.parts.tryReceive().getOrNull() ?: run {
                isLoading = true
                sound.parts.receiveCatching().getOrNull() ?: return@buildList
            }
            add(part)
            missing -= part.size
        }
    }

    /** Empty at the end of the sentence. */
    private suspend fun nextParts(sound: Sound): List<ShortArray> {
        val start = TimeSource.Monotonic.markNow()
        val part = sound.parts.receiveCatching().getOrNull() ?: return emptyList()
        if (start.elapsedNow().inWholeMilliseconds < LONGEST_WAIT) return listOf(part)
        margin = (margin * 2).coerceAtMost(LONGEST_MARGIN)
        return listOf(part) + gather(sound)
    }

    private var spokenElement: Any? = null
    private fun elementOf(utterance: Utterance) = utterance.place.href to utterance.place.locations.otherLocations["cssSelector"]
    private fun silence(milliseconds: Int, sampleRate: Int) = ShortArray(sampleRate * milliseconds / 1000)

    private fun arrived(text: BookText, sound: Sound) {
        spoken = sound.place
        place = sound.utterance.place
        val title = text.title(sound.place)
        val hasChanged = title != chapter
        chapter = title
        val place = sound.utterance.place
        bookId?.let { id ->
            store.update(id) {
                val progress = place.locations.totalProgression?.toFloat() ?: it.progress
                it.copy(place = place.copy(title = title).toJSON().toString(), chapter = title, progress = progress)
            }
        }
        if (hasChanged) onChange()
    }

    /** From the sentence where it was. */
    fun resume() {
        if (bookId == null || isPlaying) return
        if (!takeSound()) return
        val output = output
        if (output != null && !isStale) output.play() else restart()
        onChange()
    }

    fun pause() {
        isInterrupted = false
        audio.abandonAudioFocusRequest(focus)
        pauseSound()
    }

    private fun pauseSound() {
        if (!isPlaying) return
        isPlaying = false
        output?.pause()
        released()
        waiting?.cancel()
        waiting = scope.launch {
            delay(LONGEST_PAUSE)
            stop()
        }
        onChange()
    }

    /** False if another app doesn't let it go, such as a call. */
    private fun takeSound(): Boolean {
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            pauseSound()
            return false
        }
        isInterrupted = false
        isPlaying = true
        waiting?.cancel()
        // The processor makes the sound also while the screen is off. It's released when it stops.
        lock.acquire(24 * 60 * 60_000L)
        if (!isListening) context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        isListening = true
        return true
    }

    private fun released() {
        if (lock.isHeld) lock.release()
        if (isListening) context.unregisterReceiver(unplugged)
        isListening = false
    }

    /** The sentence starts again with the new one. */
    fun voiceChanged() {
        if (isPlaying) restart() else isStale = true
    }

    fun speedChanged() {
        output?.speed = settings.bookVoiceSpeed
    }

    private fun restart() {
        val from = spoken ?: return
        if (bookId != null) start { from }
    }

    fun skip(isForward: Boolean) {
        val from = spoken ?: return
        start { text -> if (isForward) text.after(from) ?: from else text.before(from) }
    }

    fun languageChanged() {
        text = null
        publication?.close()
        publication = null
        // The sentences are others in another language
        val from = place
        if (isPlaying) start { it.find(from) } else stop()
    }

    fun sleepAfter(timer: SleepTimer?) {
        sleepTimer = timer
        sleeping?.cancel()
        if (timer !is SleepTimer.Minutes) return
        sleeping = scope.launch {
            delay(timer.count * 60_000L)
            sleepTimer = null
            pause()
        }
    }

    fun stop() {
        val reading = reading
        close()
        bookId = null
        this.reading = null
        onChange()
        // The last thing, because it can be what is running
        reading?.cancel()
    }

    private fun close() {
        pause()
        waiting?.cancel()
        sleepAfter(null)
        isLoading = false
        place = null
        spoken = null
        chapter = ""
        text = null
        publication?.close()
        publication = null
        closeModel()
    }

    companion object {
        /** Null if nothing has been read aloud yet. */
        var current: BookSpeaker? = null
            private set

        fun of(context: Context): BookSpeaker =
            current ?: BookSpeaker(context.applicationContext).also { current = it }

        /** For the tests. */
        internal fun use(speaker: BookSpeaker?) {
            current = speaker
        }
    }
}
