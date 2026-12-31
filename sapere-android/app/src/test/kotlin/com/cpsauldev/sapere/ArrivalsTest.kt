package com.cpsauldev.sapere

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cpsauldev.sapere.books.ArrivalCount
import com.cpsauldev.sapere.books.Book
import com.cpsauldev.sapere.books.BookStore
import com.cpsauldev.sapere.books.BookType
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private val TITLES = listOf(
    "Niebla", "Luces de bohemia", "Platero y yo", "Trafalgar", "La vida es sueño", "Campos de Castilla", "La Regenta",
    "Fortunata y Jacinta", "Rimas y leyendas", "Los pazos de Ulloa", "Cañas y barro", "Marianela", "La Celestina", "Pepita Jiménez",
)

/** Several books that arrive together. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ArrivalsTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val settings = Settings.of(context)
    private val store = BookStore.of(context)

    @Before
    fun skipWelcome() = with(settings) {
        hasSeenWelcome = true
        hasSeenAi = true
        hasDecidedCrashes = true
        theme = ThemeChoice.Dark
    }

    /** The pictures of Robolectric only find their classes if the thread of the tests is the first one to use them. */
    @Before
    fun preparePictures() = createBitmap(1, 1).copyPixelsToBuffer(ByteBuffer.allocate(4))

    @After
    fun resetScreen() {
        settings.screen = ScreenChoice.Automatic
        settings.theme = ThemeChoice.System
    }

    private fun file(name: String, text: String) = Uri.fromFile(folder.newFile(name).apply { writeText(text) })

    private fun screenshot(name: String) {
        val file = File(System.getProperty("sapere.screenshots")!!, "$name.png")
        file.parentFile!!.mkdirs()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitFor(isReady: () -> Boolean) = compose.waitUntil(30_000) {
        shadowOf(Looper.getMainLooper()).idle()
        isReady()
    }

    /** Adding a book needs the main thread, which is the one of the tests. */
    private fun await(action: suspend () -> Unit) {
        val job = CoroutineScope(Dispatchers.Main.immediate).async { action() }
        waitFor { job.isCompleted }
        job.getCompletionExceptionOrNull()?.let { throw it }
    }

    private fun drawCover(book: Book, index: Int) {
        val picture = createBitmap(300, 441)
        with(Canvas(picture)) {
            drawColor(Color.HSVToColor(floatArrayOf(index * 67f % 360, 0.55f, 0.6f)))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 38f
            }
            book.title.split(" ").forEachIndexed { line, word -> drawText(word, 26f, 64f + 44 * line, paint) }
            drawCircle(150f, 320f, 70f, paint)
        }
        store.folder(book.id).mkdirs()
        store.cover(book).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    private fun newBook(index: Int) =
        Book(UUID.randomUUID().toString(), BookType.Epub, TITLES[index], "Autora de ejemplo", addedAt = 1000L - index)

    private suspend fun add(book: Book, index: Int) = store.add(book) { drawCover(book, index) }

    /** The first six arrive, and the others were there. */
    private fun shows(name: String) {
        val books = TITLES.indices.map(::newBook)
        await {
            store.load()
            for (index in 6..books.lastIndex) add(books[index], index)
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Libros").performClick()
            waitFor { compose.onAllNodesWithText("La Regenta").fetchSemanticsNodes().isNotEmpty() }
            store.received.expect(books.take(6))
            waitFor { compose.onAllNodesWithText("Recibiendo 1 de 6").fetchSemanticsNodes().isNotEmpty() }
            compose.waitForIdle()
            screenshot("llegada-$name-1")
            // Its place is the one that it will have
            compose.onAllNodesWithText("Niebla")[0].assertIsDisplayed()

            await { for (index in 0..1) add(books[index], index) }
            for (index in 2..3) {
                drawCover(books[index], index)
                store.received[books[index].id]!!.apply {
                    hasCover = true
                    progress = 0.3f * index
                }
            }
            waitFor { compose.onAllNodesWithText("Recibiendo 3 de 6").fetchSemanticsNodes().isNotEmpty() }
            // The covers are read in the background
            Thread.sleep(500)
            compose.waitForIdle()
            screenshot("llegada-$name-2")

            // Otherwise the time to say it could pass while the books are added
            compose.mainClock.autoAdvance = false
            await { for (index in 2..5) add(books[index], index) }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(500)
            shadowOf(Looper.getMainLooper()).idle()
            // With the clock stopped nobody else tells the screen what has changed, if a test before this one left its thread halfway
            Snapshot.sendApplyNotifications()
            compose.mainClock.advanceTimeBy(900)
            assertEquals(ArrivalCount(6, 6), store.received.count)
            compose.onNodeWithText("6 libros recibidos").assertExists()
            screenshot("llegada-$name-3")
            compose.mainClock.autoAdvance = true
            assertEquals(TITLES, store.books!!.map { it.title })
        }
    }

    @Test
    @Config(qualifiers = "es-w411dp-h891dp-xhdpi")
    fun `shows the books that arrive on a phone`() = shows("movil")

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp-land-hdpi")
    fun `shows the books that arrive on a tablet`() = shows("tablet")

    @Test
    @Config(qualifiers = "es-w800dp-h1060dp-hdpi")
    fun `shows the books that arrive on electronic ink`() {
        settings.screen = ScreenChoice.Eink
        settings.theme = ThemeChoice.Light
        shows("tinta")
    }

    @Test
    fun `adds several books in the order of the person`() = runBlocking {
        val files = listOf(file("Uno.txt", "Texto."), Uri.fromFile(File(folder.root, "missing.txt")), file("Dos.txt", "Texto."))
        val problems = mutableListOf<String>()
        store.importAll(files, "Viajes") { name, _ -> problems += name }
        assertEquals(listOf("Uno", "Dos"), store.books!!.map { it.title })
        assertEquals(listOf("Viajes", "Viajes"), store.books!!.map { it.shelf })
        assertEquals(1, problems.size)
        // The one that couldn't be added doesn't count
        assertEquals(ArrivalCount(2, 2), store.imports.count)
        assertEquals(0, store.imports.books.size)
    }
}
