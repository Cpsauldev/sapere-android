package com.cpsauldev.sapere

import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cpsauldev.sapere.books.Book
import com.cpsauldev.sapere.books.BookSpeaker
import com.cpsauldev.sapere.books.BookStore
import com.cpsauldev.sapere.books.BookText
import com.cpsauldev.sapere.books.Publications
import com.cpsauldev.sapere.books.SleepTimer
import com.cpsauldev.sapere.books.SoundOutput
import com.cpsauldev.sapere.books.SpokenPlace
import com.cpsauldev.sapere.books.Synthesizer
import com.cpsauldev.sapere.books.VOICE_LANGUAGES
import com.cpsauldev.sapere.books.VOICE_MODELS
import com.cpsauldev.sapere.books.Voice
import com.cpsauldev.sapere.books.VoiceFile
import com.cpsauldev.sapere.books.VoiceModel
import com.cpsauldev.sapere.books.VoiceSource
import com.cpsauldev.sapere.books.Voices
import com.cpsauldev.sapere.books.readLocator
import com.cpsauldev.sapere.books.voiceLanguage
import java.io.IOException
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Locator
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val TEXT = """# Uno

La primera frase de este libro es bastante larga para que vaya sola. La segunda frase también es bastante larga para que vaya sola.

Otro párrafo que también es largo para que no se junte con nada más.

# Dos

El segundo capítulo tiene una sola frase que es larga."""

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es")
class SpeechTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val store = BookStore.of(context)

    private fun waitFor(isReady: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!isReady()) {
            assertTrue("It takes too long", System.currentTimeMillis() < end)
            // The clock of the main thread only moves like this
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(5)
        }
    }

    private fun addBook(): Book = runBlocking { store.import(Uri.fromFile(folder.newFile("a.md").apply { writeText(TEXT) })) }

    /** What has been said, with the language and the voice. */
    private val said = CopyOnWriteArrayList<String>()

    private inner class Output(override val sampleRate: Int) : SoundOutput {
        override var speed = 1f
        var isPlaying = false
        var isClosed = false

        override suspend fun write(sound: ShortArray) {
            while (!isPlaying) delay(5)
            delay(200)
        }

        override fun play() {
            isPlaying = true
        }

        override fun pause() {
            isPlaying = false
        }

        override fun close() {
            isClosed = true
        }
    }

    /** The languages that are open. */
    private val opened = CopyOnWriteArrayList<String>()
    private val outputs = CopyOnWriteArrayList<Output>()

    private fun model(language: String) = VoiceModel(language, language, "", emptyList(), listOf(Voice(language, "A", "0", 1f)))

    private fun speaker(fails: Boolean = false, languages: Set<String> = VOICE_LANGUAGES.toSet()): BookSpeaker {
        val models = languages.map(::model)
        val voices = object : VoiceSource {
            override val languages = languages
            override fun voiceOf(language: String) = models.find { it.language == language }?.let { it to it.voices.first() }
            override suspend fun open(model: VoiceModel) = object : Synthesizer {
                init {
                    opened += model.language
                }

                override val sampleRate = if (model.language == "de") 24_000 else 22_050

                override suspend fun speak(text: String, language: String, voice: Voice, onSound: (ShortArray) -> Unit) {
                    if (fails) throw IOException("No voice")
                    said += "$language ${voice.id} ${text.trim()}"
                    repeat(3) { onSound(ShortArray(10_000)) }
                }

                override fun close() {
                    opened -= model.language
                }
            }
        }
        return BookSpeaker(context, voices) { rate -> Output(rate).also { outputs += it } }
    }

    @Test
    fun `reads a book in order and saves where it is`() {
        val book = addBook()
        val speaker = speaker()
        speaker.play(book.id, null)
        assertTrue(speaker.isPlaying)
        waitFor { speaker.bookId == null }
        assertEquals(
            listOf(
                "es es Uno",
                "es es La primera frase de este libro es bastante larga para que vaya sola.",
                "es es La segunda frase también es bastante larga para que vaya sola.",
                "es es Otro párrafo que también es largo para que no se junte con nada más.",
                "es es Dos",
                "es es El segundo capítulo tiene una sola frase que es larga.",
            ),
            said.toList(),
        )
        assertFalse(speaker.isPlaying)
        assertFalse(speaker.hasFailed)
        assertTrue(opened.isEmpty())
        assertTrue(outputs.all { it.isClosed })
        val saved = readLocator(store[book.id]!!.place)
        assertEquals("El segundo capítulo tiene una sola frase que es larga.", saved?.text?.highlight)
    }

    @Test
    fun `pauses, skips, and changes the language`() {
        val book = addBook()
        val speaker = speaker()
        speaker.play(book.id, null)
        waitFor { speaker.place != null }
        speaker.pause()
        val first = speaker.place
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        assertEquals(first, speaker.place)
        assertEquals(book.id, speaker.bookId)

        speaker.skip(isForward = true)
        waitFor { speaker.place != first }
        assertTrue(speaker.isPlaying)
        speaker.pause()
        store.update(book.id) { it.copy(spokenLanguage = "de") }
        said.clear()
        speaker.languageChanged()
        assertNull(speaker.bookId)
        speaker.play(book.id, null)
        waitFor { said.isNotEmpty() }
        assertEquals("de de Uno", said.first())
        assertEquals(listOf("de"), opened.toList())
        waitFor { outputs.last().sampleRate == 24_000 }
        Settings.of(context).bookVoiceSpeed = 1.5f
        speaker.speedChanged()
        assertEquals(1.5f, outputs.last().speed)
        speaker.stop()
        assertNull(speaker.place)
    }

    @Test
    fun `tells when the voice doesn't work`() {
        val speaker = speaker(fails = true)
        speaker.play(addBook().id, null)
        waitFor { speaker.hasFailed }
        assertNull(speaker.bookId)
        assertFalse(speaker.isPlaying)
    }

    @Test
    fun `sleeps after some time`() {
        val speaker = speaker()
        speaker.play(addBook().id, null)
        speaker.sleepAfter(SleepTimer.Minutes(15))
        assertEquals(SleepTimer.Minutes(15), speaker.sleepTimer)
        speaker.stop()
        assertNull(speaker.sleepTimer)
    }

    @Test
    fun `finds what is on the page`() = runBlocking {
        val book = addBook()
        val publication = Publications.of(context).open(store.file(book))
        val text = BookText(publication, null, "es", setOf("es"))
        val third = SpokenPlace(0, 2)
        val sentence = text.at(third)!!
        assertEquals(third, text.find(sentence.place))
        assertTrue(sentence.place.text.before!!.endsWith("larga para que vaya sola. "))
        // Only the paragraph is known
        val paragraph = sentence.place.copy(text = Locator.Text())
        assertEquals(SpokenPlace(0, 1), text.find(paragraph))
        // What is selected has text, but no element
        val page = sentence.place.locations.copy(otherLocations = emptyMap())
        fun select(before: String, selected: String) =
            runBlocking { text.find(sentence.place.copy(locations = page, text = Locator.Text(before = before, highlight = selected))) }
        assertEquals(third, select("para que vaya sola.\nLa segunda ", "frase también"))
        assertEquals(SpokenPlace(0, 1), select("Uno\nLa primera ", "frase de este libro es bastante larga para que vaya sola. La segunda"))
        assertEquals(SpokenPlace(0, 3), select("(sin leer) ", "Otro párrafo"))
        assertEquals(SpokenPlace(0, 0), text.find(null))
        assertEquals(SpokenPlace(0, 1), text.before(third))
        assertEquals(SpokenPlace(0, 0), text.before(SpokenPlace(0, 0)))
        publication.close()
    }

    @Test
    fun `reads with the voices that there are`() {
        val book = addBook()
        val speaker = speaker(languages = setOf("fr"))
        speaker.play(book.id, null)
        waitFor { said.isNotEmpty() }
        assertEquals("fr fr Uno", said.first())
        speaker.stop()

        val mute = speaker(languages = emptySet())
        mute.play(book.id, null)
        waitFor { mute.hasFailed }
    }

    private fun checksum(text: String) = checksum(text.toByteArray())

    private fun checksum(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `downloads a voice once, deletes it, and chooses another`() = MockWebServer().use { server ->
        server.start()
        for (body in listOf("uno", "mal", "dos", "tres")) server.enqueue(MockResponse.Builder().body(body).build())
        fun model(id: String, language: String, vararg files: VoiceFile) =
            VoiceModel(id, language, "${server.url("/")}", files.toList(), listOf(Voice("$id-0", "A", "0", 1f), Voice("$id-1", "B", "1", 1f)))
        val models = listOf(
            model("one", "es", VoiceFile("a", 3, checksum("uno")), VoiceFile("in/b", 3, checksum("dos"))),
            model("two", "es", VoiceFile("c", 4, checksum("tres"))),
        )
        val root = folder.newFolder()
        // From an earlier version
        root.resolve("old").mkdirs()
        root.resolve("old/old.onnx").writeText("old")
        val settings = Settings.of(context)
        // Other tests choose voices too
        settings.bookVoices = ""
        val voices = Voices(root, settings, models)
        waitFor { !root.resolve("old").exists() }
        val (one, other, two) = voices.downloads
        assertNull(voices.voiceOf("es"))
        assertEquals(6, one.missingSize)
        one.install()
        waitFor { one.progress == null }
        assertTrue(one.hasFailed)
        assertTrue(root.resolve("one/a").exists())

        one.install()
        waitFor { one.progress == null }
        assertTrue(one.isInstalled)
        assertFalse(one.hasFailed)
        // The first file wasn't downloaded again
        assertEquals(3, server.requestCount)
        assertEquals("one-0", voices.voiceOf("es")?.second?.id)
        assertEquals(setOf("es"), voices.languages)

        // It comes in the same file, but nobody has asked for it
        assertFalse(other.isInstalled)
        assertEquals(listOf(true, false), Voices(root, settings, models).downloads.take(2).map { it.isInstalled })
        assertEquals(0, other.missingSize)
        other.install()
        waitFor { other.isInstalled }
        assertEquals(3, server.requestCount)
        assertEquals(listOf(true, true), Voices(root, settings, models).downloads.take(2).map { it.isInstalled })

        two.install()
        waitFor { two.isInstalled }
        assertEquals("two-0", settings.bookVoices)
        voices.choose(other)
        assertEquals("one-1", settings.bookVoices)
        assertEquals("one-1", Voices(root, settings, models).voiceOf("es")?.second?.id)

        other.delete()
        assertFalse(other.isInstalled)
        waitFor { root.resolve("one/1.out").exists() }
        assertEquals("one-0", voices.voiceOf("es")?.second?.id)
        one.delete()
        waitFor { !root.resolve("one").exists() }
        assertEquals("two-0", voices.voiceOf("es")?.second?.id)
    }

    @Test
    fun `voices share what they need`() = MockWebServer().use { server ->
        server.start()
        for (body in listOf("todos", "a", "bb")) server.enqueue(MockResponse.Builder().body(body).build())
        fun voice(name: String) = Voice(name, name, name, 1f, VoiceFile("in/$name", name.length.toLong(), checksum(name)))
        val model = VoiceModel("one", "es", "${server.url("/")}", listOf(VoiceFile("all", 5, checksum("todos"))), listOf(voice("a"), voice("bb"), voice("ccc")))
        val root = folder.newFolder()
        val (a, b, c) = Voices(root, Settings.of(context), listOf(model)).downloads
        assertEquals(listOf(6L, 7L, 8L), listOf(a, b, c).map { it.missingSize })
        // One waits for the other
        a.install()
        b.install()
        waitFor { a.isInstalled && b.isInstalled }
        assertEquals(3, server.requestCount)
        assertEquals(3, c.missingSize)

        a.delete()
        waitFor { !root.resolve("one/a").exists() }
        assertTrue(root.resolve("one/all").exists())
        assertTrue(b.isInstalled)
        b.delete()
        waitFor { !root.resolve("one").exists() }
        assertEquals(6, a.missingSize)
    }

    @Test
    fun `a voice of the app only needs what it shares`() = MockWebServer().use { server ->
        server.start()
        server.enqueue(MockResponse.Builder().body("todos").build())
        val voices = listOf("a", "b").map { Voice(it, it, it, 1f, VoiceFile("in/$it", 4, "", isIncluded = true)) }
        val model = VoiceModel("one", "es", "${server.url("/")}", listOf(VoiceFile("all", 5, checksum("todos"))), voices)
        val root = folder.newFolder()
        val (a, b) = Voices(root, Settings.of(context), listOf(model), openIncluded = { it.byteInputStream() }).downloads
        assertEquals(5, a.missingSize)
        a.install()
        waitFor { a.isInstalled }
        assertEquals("in/a", root.resolve("one/a").readText())
        assertEquals(0, b.missingSize)
        b.install()
        waitFor { b.isInstalled }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `deletes the voices that aren't in the app any more`() {
        val root = folder.newFolder()
        fun write(path: String, text: String) = root.resolve(path).apply { parentFile?.mkdirs() }.writeText(text)
        fun model(id: String) =
            VoiceModel(id, "es", "", listOf(VoiceFile("all", 5, "")), listOf(Voice(id, id, "a.safetensors", 1f, VoiceFile("in/a.safetensors", 1, ""))))
        for (id in listOf("one", "two", "three")) write("$id/all", "todos")
        for (path in listOf("one/a.safetensors", "one/old.safetensors", "two/old.safetensors")) write(path, "a")
        val voices = Voices(root, Settings.of(context), listOf("one", "two", "three").map(::model))
        waitFor { !root.resolve("two").exists() && !root.resolve("one/old.safetensors").exists() }
        assertEquals(listOf(true, false, false), voices.downloads.map { it.isInstalled })
        assertTrue(root.resolve("one/a.safetensors").exists())
        // A download that was cut
        assertTrue(root.resolve("three/all").exists())
    }

    @Test
    fun `goes on with a download that was cut`() = MockWebServer().use { server ->
        server.start()
        server.enqueue(MockResponse.Builder().code(206).body("tres").build())
        val model = VoiceModel("one", "es", "${server.url("/")}", listOf(VoiceFile("a", 7, checksum("unotres"))), listOf(Voice("a", "A", "0", 1f)))
        val root = folder.newFolder()
        root.resolve("one").mkdirs()
        root.resolve("one/a.part").writeText("uno")
        val download = Voices(root, Settings.of(context), listOf(model)).downloads.single()
        download.install()
        waitFor { download.progress == null }
        assertTrue(download.isInstalled)
        assertEquals("bytes=3-", server.takeRequest().headers["Range"])
        assertEquals("unotres", root.resolve("one/a").readText())
    }

    @Test
    fun `knows the language of a book`() {
        assertEquals(listOf("es", "es", "de", "it", null, null), listOf("es-MX", "spa", "GER", "it", "und", "").map(::voiceLanguage))
    }

    @Test
    fun `every voice has a sample`() {
        val samples = context.assets.list("voices")!!.filter { it.endsWith(".ogg") }.toSet()
        val voices = VOICE_MODELS.flatMap { it.voices }
        assertEquals(voices.map { "${it.id}.ogg" }.toSet(), samples)
        assertEquals(voices.size, voices.map { it.id }.toSet().size)
        for (file in voices.mapNotNull { it.file }.filter { it.isIncluded }) {
            val bytes = context.assets.open(file.path).use { it.readBytes() }
            assertEquals(file.size, bytes.size.toLong())
            assertEquals(file.checksum, checksum(bytes))
        }
        assertEquals(VOICE_LANGUAGES.toSet(), VOICE_MODELS.map { it.language }.toSet())
        // They're told apart by their names
        for (models in VOICE_MODELS.groupBy { it.language }.values) {
            val names = models.flatMap { it.voices }.map { it.name }
            assertEquals(names.distinct(), names)
        }
    }
}
