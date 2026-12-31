package com.cpsauldev.sapere

import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cpsauldev.sapere.books.Annotation
import com.cpsauldev.sapere.books.Book
import com.cpsauldev.sapere.books.BookStore
import com.cpsauldev.sapere.books.BookType
import com.cpsauldev.sapere.books.Bookmark
import com.cpsauldev.sapere.books.Dictionaries
import com.cpsauldev.sapere.books.DictionaryOffer
import com.cpsauldev.sapere.books.ProtectedBookException
import com.cpsauldev.sapere.books.Publications
import com.cpsauldev.sapere.books.ReaderViewModel
import com.cpsauldev.sapere.books.addToHead
import com.cpsauldev.sapere.books.cleanWord
import com.cpsauldev.sapere.books.highlightsAsText
import com.cpsauldev.sapere.books.readFreeDict
import com.cpsauldev.sapere.books.readableHtml
import com.cpsauldev.sapere.core.PageText
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import javax.xml.parsers.DocumentBuilderFactory
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val TIMEOUT = 30_000L

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es-w411dp-h891dp-xhdpi")
class BooksTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val store = BookStore.of(context)

    @Before
    fun skipWelcome() = with(Settings.of(context)) {
        hasSeenWelcome = true
        hasSeenAi = true
        hasDecidedCrashes = true
    }

    private fun file(name: String, contents: ByteArray) = Uri.fromFile(folder.newFile(name).apply { writeBytes(contents) })

    private fun html(title: String, author: String) =
        "<html><head><title>$title</title><meta name=author content='$author'></head><body><h1>Uno</h1><p>Texto.</p></body></html>".toByteArray()

    private fun waitFor(isReady: () -> Boolean) = compose.waitUntil(TIMEOUT) {
        // There may not be an activity
        shadowOf(Looper.getMainLooper()).idle()
        isReady()
    }

    private fun screenshot(name: String) {
        val file = File(System.getProperty("sapere.screenshots")!!, "$name.png")
        file.parentFile!!.mkdirs()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `keeps books on their own shelves`() {
        runBlocking {
            store.import(file("a.html", html("El viaje", "Ana Pérez")))
            val second = store.import(file("Cuento.txt", "Había una vez.".toByteArray()))
            store.update(second.id) { it.copy(openedAt = 1, progress = 0.4f, chapter = "Uno") }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Libros").performClick()
            waitFor { compose.onAllNodesWithText("El viaje").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Ana Pérez").assertExists()
            compose.onNodeWithText("Seguir leyendo").assertExists()
            screenshot("libros")

            compose.onAllNodesWithText("El viaje").onFirst().performTouchInput { longClick() }
            compose.onNodeWithContentDescription("Mover a un estante").performClick()
            compose.onNodeWithText("Estante nuevo").performClick()
            compose.onNodeWithText("Nombre").performTextReplacement("Viajes")
            compose.onNodeWithText("Guardar").performClick()
            waitFor { store.shelves == listOf("Viajes") }
            compose.onNodeWithText("Viajes").performClick()
            compose.onNodeWithText("Cuento").assertDoesNotExist()
            compose.onNodeWithText("El viaje").assertExists()
            screenshot("estante")

            // The notes don't have them
            compose.onNodeWithText("Apuntes").performClick()
            compose.onNodeWithText("El viaje").assertDoesNotExist()

            compose.onNodeWithText("Libros").performClick()
            compose.onAllNodesWithText("El viaje").onFirst().performTouchInput { longClick() }
            compose.onNodeWithContentDescription("Eliminar").performClick()
            compose.onNodeWithText("Eliminar").performClick()
            waitFor { store.books?.size == 1 }
            waitFor { store.root.list()?.size == 1 }
        }
    }

    private fun scrollsTheTitle(name: String, below: String) {
        runBlocking { for (i in 1..24) store.import(file("$i.html", html("Libro $i", "Ana Pérez"))) }
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Libros").performClick()
            waitFor { compose.onAllNodesWithText("Todos").fetchSemanticsNodes().isNotEmpty() }
            val title = compose.onNode(isHeading() and hasText("Libros"))
            val chip = compose.onNodeWithText("Todos")
            fun top(node: SemanticsNodeInteraction) = node.getUnclippedBoundsInRoot().top.value
            val before = top(title) to top(chip)
            screenshot("$name-arriba")

            // It moves as much as what is below it
            val list = compose.onNode(hasScrollToNodeAction())
            fun scroll(by: Dp) = list.performTouchInput {
                down(center)
                repeat(10) { moveBy(Offset(0f, by.toPx() / 10)) }
                // Without speed
                advanceEventTime(500)
                up()
            }
            scroll((-40).dp)
            assertTrue(top(title) < before.first)
            assertEquals(before.first - top(title), before.second - top(chip), 1f)
            screenshot("$name-a-medias")

            scroll((-300).dp)
            title.assertIsNotDisplayed()
            screenshot("$name-abajo")

            // The books don't move when one is selected
            val book = compose.onNodeWithText(below)
            val place = top(book)
            book.performTouchInput { longClick() }
            compose.onNodeWithContentDescription("Eliminar").assertIsDisplayed()
            assertEquals(place, top(book), 1f)
            screenshot("$name-seleccion")
            compose.onNodeWithContentDescription("Cancelar").performClick()

            scroll(600.dp)
            assertEquals(before.first, top(title), 1f)
        }
    }

    @Test
    fun `scrolls the title of the books with them`() = scrollsTheTitle("titulo-movil", "Libro 22")

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp-land-mdpi")
    fun `keeps the sections above the books on a tablet`() {
        runBlocking { repeat(24) { store.import(file("$it.html", html("Libro ${it + 1}", "Ana Pérez"))) } }
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Libros").performClick()
            waitFor { compose.onAllNodesWithText("Todos").fetchSemanticsNodes().isNotEmpty() }
            screenshot("secciones-libros-arriba")
            compose.onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
            compose.waitForIdle()
            compose.onNodeWithText("Todos").assertIsNotDisplayed()
            compose.onNodeWithText("Apuntes").assertIsDisplayed()
            screenshot("secciones-libros-abajo")
        }
    }

    @Test
    fun `scrolls the title of the books with them on electronic ink`() {
        val settings = Settings.of(context)
        val before = settings.screen
        settings.screen = ScreenChoice.Eink
        try {
            scrollsTheTitle("titulo-tinta", "Libro 22")
        } finally {
            settings.screen = before
        }
    }

    @Test
    fun `reads the books again`() = runBlocking {
        val book = store.import(file("b.md", "# Título\n\nTexto".toByteArray()))
        store.update(book.id) { it.copy(shelf = "Otro", isFinished = true) }
        waitFor { "Otro" in File(store.root, "${book.id}/book.json").readText() }
        val again = BookStore(context, store.root, NoteStore.of(context).vault)
        again.load()
        assertEquals("Otro", again[book.id]?.shelf)
        assertEquals("b", again[book.id]?.title)
        assertTrue(again.file(book).length() > 0)
    }

    @Test
    fun `asks for a tip only when a book has just been finished`() {
        val settings = Settings.of(context)
        settings.useDays = 7
        settings.lastUseDay = LocalDate.now().toEpochDay().toInt()
        settings.tipAsks = 0
        settings.hasOpenedTips = false
        Tips.close()
        val book = runBlocking { store.import(file("propina.html", html("Propina", "Ana"))) }

        fun read(page: Int): Boolean {
            val opened = store[book.id]!!.openedAt
            val reader = ReaderViewModel(context, book.id)
            waitFor { store[book.id]!!.openedAt > opened }
            reader.showedPage(page, 10)
            assertFalse(Tips.isAsking)
            reader.leave()
            return Tips.isAsking.also { Tips.close() }
        }
        try {
            assertFalse(read(page = 4))
            assertTrue(read(page = 9))
            // It was already finished, so not even when enough time has passed
            settings.tipAskDay -= 90
            assertFalse(read(page = 9))
        } finally {
            settings.useDays = 0
            settings.tipAsks = 0
        }
    }

    @Test
    fun `adapts the pages to the screen`() = runBlocking {
        val book = store.import(file("c.html", html("Ñandú", "Ana")))
        val publication = Publications.of(context).open(store.file(book))
        val page = publication.get(publication.readingOrder.first())!!.read().getOrNull()!!
        publication.close()
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(page.inputStream())
        assertTrue("sapere-picture" in document.getElementsByTagName("script").item(0).textContent)
        assertTrue("Texto." in document.getElementsByTagName("body").item(0).textContent)

        assertEquals("<HEAD>añ</HEAD>", addToHead("<HEAD>a</HEAD>".toByteArray(), "ñ".toByteArray()).decodeToString())
        assertEquals("<p>a</p>", addToHead("<p>a</p>".toByteArray(), "b".toByteArray()).decodeToString())
    }

    @Test
    fun `doesn't leave anything from a book that can't be added`() {
        assertThrows(ProtectedBookException::class.java) {
            runBlocking { store.import(file("p.kfx", byteArrayOf(0xea.toByte()) + "DRMION".toByteArray() + 0xee.toByte())) }
        }
        assertThrows(java.io.IOException::class.java) { runBlocking { store.import(file("x.bin", byteArrayOf(0, 1, 2))) } }
        assertEquals(store.books?.size, store.root.list()?.size ?: 0)
    }

    @Test
    fun `saves everything about a book`() {
        val book = Book(
            "id", BookType.Epub, "Título", "Autora", "Estante", 1, 2, "{}", "Uno", 0.5f, true,
            listOf(Annotation("a", "{}", "cita", 3, true, "nota", true, "Uno", 0.25f), Annotation("b", "{}", "otra", 3)),
            listOf(Bookmark("{}", "Dos", 0.75f)),
        )
        assertEquals(book, Book.read("id", JSONObject(book.toJson().toString())))
        assertEquals("Título · Autora\n\nUno\n\n“cita”\nnota\n\n\n\n“otra”", highlightsAsText(book))
    }

    @Test
    fun `finds the lines of a PDF`() {
        // Two lines of five letters, of 10 by 10 each
        val text = "uno a\r\ndos b"
        var x = 0
        var line = 0
        val boxes = text.map { letter ->
            when {
                letter == '\r' -> null
                letter == '\n' -> null.also { x = 0; line++ }
                letter == ' ' -> null.also { x++ }
                else -> RectF(10f * x, 20f * line, 10f * x + 10, 20f * line + 10).also { x++ }
            }
        }
        val page = PageText(text, boxes)
        assertEquals("dos", page.wordAt(15f, 25f)?.let(page::read))
        assertNull(page.wordAt(200f, 25f))
        val both = page.between(45f, 5f, 5f, 28f)!!
        assertEquals("a\nd", page.read(both))
        assertEquals(listOf(RectF(40f, 0f, 50f, 10f), RectF(0f, 20f, 10f, 30f)), page.lines(both))
        assertEquals("uno a\ndos b", page.inside(RectF(0f, 0f, 100f, 100f))?.let(page::read))
        assertEquals(listOf(RectF(0f, 0f, 30f, 10f)), page.lines(page.inside(RectF(0f, 0f, 31f, 12f))!!))
        assertNull(page.inside(RectF(60f, 0f, 90f, 90f)))
    }

    @Test
    fun `prepares words and definitions`() {
        assertEquals("hidalgo", cleanWord("«hidalgo», "))
        assertEquals("1. uno<br>2. <i>dos</i>", readableHtml("<style>a</style><ol><li>uno</li><li><i>dos</i></li></ol>"))
        assertEquals("casa<br>• a<br>• b", readableHtml("casa<ul><li>a</li><li>b</li></ul>"))
    }

    @Test
    fun `reads the list of FreeDict`() {
        val list = """[{"name":"deu-eng","releases":[{"URL":"https://x/a.dictd","platform":"dictd"},
            {"URL":"https://x/a.tar.xz","checksum":"AB","platform":"stardict","size":"12"}]},
            {"name":"bre-fra","releases":[]},{"software":{}}]"""
        assertEquals(listOf(DictionaryOffer("https://x/a.tar.xz", "de", "en", "FreeDict", 12, "AB")), readFreeDict(list))
    }

    private fun tar(files: Map<String, ByteArray>) = ByteArrayOutputStream().also { output ->
        GZIPOutputStream(output).use { zip ->
            for ((name, contents) in files) {
                val header = ByteArray(512)
                name.toByteArray().copyInto(header)
                "%011o".format(contents.size).toByteArray().copyInto(header, 124)
                header[156] = '0'.code.toByte()
                zip.write(header)
                zip.write(contents.copyOf((contents.size + 511) / 512 * 512))
            }
            zip.write(ByteArray(1024))
        }
    }.toByteArray()

    @Test
    fun `downloads a dictionary and looks up a word`() = MockWebServer().use { server ->
        val definition = "<b>noble</b>".toByteArray()
        val index = "hidalgo".toByteArray() + ByteArray(5) + byteArrayOf(0, 0, 0, definition.size.toByte())
        val info = "StarDict's dict ifo file\nversion=2.4.2\nbookname=X\nwordcount=1\nidxfilesize=${index.size}\nsametypesequence=h\n"
        val archive = tar(mapOf("x/x.ifo" to info.toByteArray(), "x/x.idx" to index, "x/x.dict" to definition))
        val checksum = MessageDigest.getInstance("SHA-512").digest(archive).joinToString("") { "%02x".format(it) }
        server.start()
        repeat(2) { server.enqueue(MockResponse.Builder().body(Buffer().write(archive)).build()) }
        val dictionaries = Dictionaries(context, folder.newFolder())
        val offer = DictionaryOffer("${server.url("/a.tar.gz")}", "es", "en", "FreeDict", archive.size.toLong(), checksum)

        compose.runOnUiThread { dictionaries.install(offer.copy(checksum = "00")) }
        waitFor { dictionaries.hasFailed && dictionaries.progress.isEmpty() }
        assertFalse(dictionaries.isInstalled(offer))

        compose.runOnUiThread { dictionaries.install(offer) }
        waitFor { dictionaries.isInstalled(offer) }
        val found = runBlocking { dictionaries.lookUp("Hidalgos", "es") }.single()
        assertEquals("html", found.meanings.single().kind)
        assertEquals("<b>noble</b>", found.meanings.single().text)
        assertTrue(runBlocking { dictionaries.lookUp("nada", "es") }.isEmpty())

        val again = Dictionaries(context, dictionaries.root)
        runBlocking { again.load() }
        assertEquals(1, again.installed?.single()?.wordCount)
    }
}
