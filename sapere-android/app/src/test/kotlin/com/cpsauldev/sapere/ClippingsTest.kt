package com.cpsauldev.sapere

import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cpsauldev.sapere.books.Book
import com.cpsauldev.sapere.books.BookSelection
import com.cpsauldev.sapere.books.BookStore
import com.cpsauldev.sapere.books.BookType
import com.cpsauldev.sapere.books.Grip
import com.cpsauldev.sapere.books.ReaderActivity
import com.cpsauldev.sapere.books.ReaderViewModel
import com.cpsauldev.sapere.books.SelectionBar
import com.cpsauldev.sapere.books.find
import com.cpsauldev.sapere.books.gripAt
import com.cpsauldev.sapere.books.linkTo
import com.cpsauldev.sapere.books.moved
import com.cpsauldev.sapere.books.toPng
import com.cpsauldev.sapere.core.BookLink
import com.cpsauldev.sapere.core.Clipping
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.NoteFonts
import com.cpsauldev.sapere.core.PageText
import com.cpsauldev.sapere.core.Pen
import com.cpsauldev.sapere.core.PenMark
import com.cpsauldev.sapere.core.linkBounds
import com.cpsauldev.sapere.core.penMark
import com.cpsauldev.sapere.editor.NoteView
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

private const val TIMEOUT = 30_000L

/** The parts of books that go to the notes. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es-w411dp-h891dp-xhdpi")
class ClippingsTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val books = BookStore.of(context)
    private val notes = NoteStore.of(context)
    private val fonts by lazy { NoteFonts(context) }
    private val settings = Settings.of(context)

    @Before
    fun skipWelcome() {
        settings.hasSeenWelcome = true
        settings.hasSeenAi = true
        settings.hasDecidedCrashes = true
        settings.showsTools = false
        settings.writesWithFinger = false
        settings.linksClippings = true
        settings.screen = ScreenChoice.Automatic
    }

    private fun waitFor(isReady: () -> Boolean) = compose.waitUntil(TIMEOUT) {
        shadowOf(Looper.getMainLooper()).idle()
        isReady()
    }

    private fun picture(width: Int = 600, height: Int = 300) = createBitmap(width, height).apply { eraseColor(Color.LTGRAY) }.toPng()

    private val link = BookLink("id", "texto", "El viaje · Página 12", "11", RectF(10f, 20f, 300f, 400f))

    // The pen

    /** The points of a path that goes from 0 to 1. */
    private fun line(path: (Float) -> Pair<Float, Float>) =
        FloatArray(122).also { points -> for (i in 0..60) path(i / 60f).let { (x, y) -> points[2 * i] = x; points[2 * i + 1] = y } }

    private fun arc(turns: Float, width: Float, height: Float) =
        line { 300 + width * cos(2 * PI * turns * it).toFloat() to 300 + height * sin(2 * PI * turns * it).toFloat() }

    @Test
    fun `tells a line over words from one around them`() {
        fun expect(mark: PenMark, points: FloatArray) = assertEquals(mark, penMark(points, density = 2f))
        expect(PenMark.Along, line { 400 * it to 100f })
        expect(PenMark.Along, line { 400 * it to 100 + 12 * sin(it * 20) })
        // Comes back over two lines of text, without going around them
        expect(PenMark.Along, line { if (it < 0.5f) 800 * it to 100f else 800 * (1 - it) to 104f })
        expect(PenMark.Along, arc(turns = 0.5f, 200f, 100f))
        expect(PenMark.Along, arc(turns = 1f, 8f, 8f))
        expect(PenMark.Around, arc(turns = 1f, 200f, 100f))
        // In the other direction, and without closing it
        expect(PenMark.Around, arc(turns = -0.9f, 200f, 60f))
        expect(PenMark.Around, arc(turns = 1.2f, 90f, 200f))
        expect(PenMark.Along, floatArrayOf(1f, 1f))
    }

    @Test
    fun `completes the words that the pen goes over`() {
        val text = PageText("uno dos tres", List(12) { RectF(10f * it, 0f, 10f * it + 9, 15f) })
        assertEquals(4..6, text.wordAround(5))
        assertNull(text.wordAround(3))
    }

    // The frame

    @Test
    fun `changes the size of the frame without leaving the page`() {
        val limits = Rect(0f, 0f, 400f, 600f)
        val frame = Rect(100f, 100f, 300f, 200f)
        fun change(from: Offset, by: Offset) = frame.moved(frame.gripAt(from, 20f)!!, by, limits, 50f)

        assertEquals(Rect(60f, 100f, 300f, 230f), change(Offset(105f, 195f), Offset(-40f, 30f)))
        assertEquals(Rect(100f, 50f, 300f, 200f), change(Offset(200f, 90f), Offset(7f, -50f)))
        // The sides don't cross
        assertEquals(Rect(250f, 100f, 300f, 200f), change(Offset(100f, 150f), Offset(500f, 0f)))
        // It moves from the middle
        assertEquals(Rect(200f, 0f, 400f, 100f), change(Offset(200f, 150f), Offset(900f, -900f)))
        assertNull(frame.gripAt(Offset(10f, 10f), 20f))
        val small = Rect(100f, 100f, 110f, 110f)
        assertEquals(Rect(100f, 100f, 150f, 150f), small.moved(small.gripAt(Offset(112f, 112f), 20f)!!, Offset(40f, 40f), limits, 10f))
        assertTrue(Grip(left = true, top = true, right = true, bottom = true).left)
    }

    // In the notes

    @Test
    fun `puts a clipping with its link after what there is`() {
        assertEquals(link, BookLink.read(JSONObject(link.toJson().toString())))
        assertEquals(link.copy(area = null), BookLink.read(JSONObject(link.copy(area = null).toJson().toString())))

        val file = notes.create("Recortes")
        val first = runBlocking { notes.send(file, Clipping(picture(), 1f, link), fonts) }
        val second = runBlocking { notes.send(file, Clipping(picture(), 0.5f, null), fonts) }
        assertEquals(0, first)
        assertEquals(0, second)
        // It doesn't fit under them
        assertEquals(1, runBlocking { notes.send(file, Clipping(picture(600, 900), 1f, link), fonts) })
        notes.open(file).use { note ->
            val (linked, plain) = note.page(0).images.sortedBy { it.bounds.top }
            assertEquals(link, linked.link)
            assertNull(plain.link)
            assertNull(plain.linkBounds())
            assertTrue(linked.linkBounds()!!.top > linked.bounds.bottom)
            assertTrue(plain.bounds.top > linked.linkBounds()!!.bottom)
            assertTrue(plain.bounds.width() < linked.bounds.width())
            assertEquals(link, note.page(1).images.single().link)
            // The link goes with the picture
            val image = note.select(0, floatArrayOf(0f, 0f, 2000f, 0f, 2000f, linked.bounds.bottom + 5, 0f, linked.bounds.bottom + 5))
            val pasted = note.paste(1, note.copy(0, image), 0f, 0f)
            assertEquals(listOf(link), note.page(1).images.filter { it.id in pasted.images }.map { it.link })
        }
    }

    @Test
    fun `finds the book of a link from another device`() = runBlocking {
        val book = books.import(Uri.fromFile(folder.newFile("viaje.txt").apply { writeText("Había una vez.") }))
        val link = books.linkTo(context, book, "{}", 0.424f)
        assertEquals("viaje · 42 %", link.label)
        assertEquals(book.id, books.find(link)?.id)
        assertEquals(book.id, books.find(link.copy(book = "otro"))?.id)
        assertNull(books.find(link.copy(book = "otro", content = "otra cosa")))
        assertNull(books.find(link.copy(book = "otro", content = "")))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `adds a clipping to the note that is open`() {
        val name = notes.create("Abierto").nameWithoutExtension
        val file = notes.list().first { it.nameWithoutExtension == name }
        val intent = Intent(context, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            scenario.onActivity { MainActivity.openNote(it, file) }
            val request = shadowOf(context).nextStartedActivity
            scenario.onActivity { it.callNewIntent(request) }
            waitFor { scenario.noteView() != null }
            val sending = kotlinx.coroutines.MainScope().async { notes.send(file, Clipping(picture(), 1f, link), fonts) }
            waitFor { sending.isCompleted }
            assertEquals(0, sending.getCompleted())
            waitFor { notes.open(file).use { it.page(0).images.size } == 1 }
            pause()
            screenshot("recorte-en-cuaderno")

            // The link opens the book, which isn't here
            val place = notes.open(file).use { it.page(0).images.single().linkBounds()!! }
            waitFor {
                // The page may not be painted yet
                scenario.touch(MotionEvent.TOOL_TYPE_FINGER) { place.centerX() to place.centerY() }
                compose.onAllNodesWithText("Este libro no está en este dispositivo").fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    private fun MainActivity.callNewIntent(intent: Intent) =
        Activity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java).apply { isAccessible = true }.invoke(this, intent)

    // In a PDF

    /** A book of two pages, with some lines and a chart. Android can't read a PDF in these tests, so they're pictures. */
    private fun importPdf(name: String): Book = runBlocking {
        val text = Uri.fromFile(folder.newFile("$name.txt").apply { writeText("PDF") })
        val book = books.import(text).let { new -> books.update(new.id) { it.copy(type = BookType.Pdf) }.let { books[new.id]!! } }
        val store = books.notes(book)
        val file = store.create("book")
        store.open(file).use { note ->
            val page = createBitmap(note.pageWidth(0).toInt(), note.pageHeight(0).toInt())
            Canvas(page).apply {
                drawColor(Color.WHITE)
                val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 26f }
                for (i in 0..11) drawText("La capacidad de concentrarse sin distraerse en una tarea exigente.", 90f, 110f + 42 * i, ink)
                ink.style = Paint.Style.STROKE
                ink.strokeWidth = 4f
                drawLine(180f, 680f, 180f, 1060f, ink)
                drawLine(180f, 1060f, 880f, 1060f, ink)
                ink.color = 0xFFC2512B.toInt()
                drawPath(Path().apply { moveTo(180f, 1060f); cubicTo(400f, 560f, 660f, 560f, 880f, 1060f) }, ink)
            }
            val asset = store.addAsset(file, note, page.toPng())
            note.insertPage(1)
            val (width, height) = page.width.toFloat() to page.height.toFloat()
            for (i in 0..1) {
                val image = note.addImage(i, asset, ".png", width, height, RectF(0f, 0f, width, height))
                note.setBackgroundImage(i, image.images.single())
            }
            store.saveNote(file, note.write(0))
        }
        book
    }

    private fun openBook(intent: Intent, test: (ActivityScenario<ReaderActivity>) -> Unit) =
        ActivityScenario.launch<ReaderActivity>(intent).use { scenario ->
            waitFor { scenario.noteView()?.camera?.isReady == true }
            pause()
            test(scenario)
        }

    @Test
    fun `cuts out a part of a PDF with the pen and sends it to a note`() {
        val book = importPdf("Deep Work")
        val target = notes.create("Apuntes de estudio")
        openBook(ReaderActivity.intent(context, book)) { scenario ->
            // The notes don't change how a book opens
            settings.showsTools = true
            val pdf = books.pdfNote(book)
            fun strokes() = books.notes(book).open(pdf).use { note -> note.strokes(0) }
            compose.waitForIdle()

            scenario.touch(MotionEvent.TOOL_TYPE_STYLUS) { 150 + 500 * it to 300f }

            val circle: (Float) -> Pair<Float, Float> = { 480 + 380 * cos(2 * PI * it).toFloat() to 900 + 260 * sin(2 * PI * it).toFloat() }
            scenario.touch(MotionEvent.TOOL_TYPE_STYLUS, circle)
            compose.onNodeWithTag("crop").assertIsDisplayed()
            pause()
            screenshot("recortar-pdf")
            compose.onNodeWithContentDescription("Preguntar a la IA").assertIsDisplayed()
            compose.onNodeWithText("Al cuaderno").performClick()
            waitFor { compose.onAllNodesWithText("Enviar recorte").fetchSemanticsNodes().isNotEmpty() }
            waitFor { compose.onAllNodesWithText("Apuntes de estudio").fetchSemanticsNodes().isNotEmpty() }
            sheetScreenshot(scenario, "enviar-recorte")
            compose.onNodeWithText("Apuntes de estudio").performClick()
            compose.onNodeWithText("Enviar").performClick()
            waitFor { compose.onAllNodesWithText("Añadido a «Apuntes de estudio»").fetchSemanticsNodes().isNotEmpty() }
            screenshot("recorte-enviado")

            val link = notes.open(target).use { it.page(0).images.single().link!! }
            assertEquals("Deep Work · Página 1", link.label)
            assertEquals("0", link.place)
            assertEquals(760f, link.area!!.width(), 40f)
            compose.onNodeWithText("Abrir").performClick()
            waitFor { shadowOf(context).peekNextStartedActivity() != null }
            assertEquals(target.path, shadowOf(context).nextStartedActivity.getStringExtra("openNote"))

            // What the pen went over was highlighted, and the circle left nothing
            scenario.moveToState(Lifecycle.State.CREATED)
            waitFor { strokes().size == 1 }
            assertEquals(Pen.Highlighter, strokes().single().pen)
        }
    }

    @Test
    fun `writes on a PDF only with the tools open`() {
        val book = importPdf("Con herramientas")
        openBook(ReaderActivity.intent(context, book)) { scenario ->
            compose.onNodeWithContentDescription("Herramientas").performClick()
            compose.waitForIdle()
            assertFalse(settings.showsTools)
            scenario.touch(MotionEvent.TOOL_TYPE_STYLUS) { 480 + 300 * cos(2 * PI * it).toFloat() to 900 + 260 * sin(2 * PI * it).toFloat() }
            compose.onNodeWithTag("crop").assertDoesNotExist()
            scenario.moveToState(Lifecycle.State.CREATED)
            waitFor { books.notes(book).open(books.pdfNote(book)).use { it.strokes(0).size } == 1 }
        }
    }

    @Test
    fun `visits the page of a link and goes back to the note`() {
        val book = importPdf("Visita")
        books.update(book.id) { it.copy(place = "0", progress = 0f) }
        val link = runBlocking { books.linkTo(context, book, "1", 0f, page = 1, area = RectF(100f, 700f, 900f, 1250f)) }
        fun visit(): Intent {
            var opened: Intent? = null
            val screen = object : ContextWrapper(context) {
                override fun startActivity(intent: Intent) {
                    opened = intent
                }
            }
            ReaderActivity.visit(screen, book, link)
            return opened!!
        }
        openBook(visit()) { scenario ->
            assertEquals(1, scenario.noteView()!!.camera.page)
            assertEquals(1, scenario.noteView()!!.shownArea!!.first)
            screenshot("volver-al-cuaderno")
            compose.onNodeWithText("Volver al cuaderno").performClick()
            scenario.onActivity { assertTrue(it.isFinishing) }
        }
        assertEquals("0", books[book.id]!!.place)
        openBook(visit()) { scenario ->
            compose.onNodeWithContentDescription("Seguir leyendo aquí").performClick()
            compose.onNodeWithText("Volver al cuaderno").assertDoesNotExist()
            assertEquals("1", books[book.id]!!.place)
            assertNull(scenario.noteView()!!.shownArea)
        }
    }

    // In an EPUB

    @Test
    fun `has a short menu for the text of a book`() {
        val book = runBlocking { books.import(Uri.fromFile(folder.newFile("menu.txt").apply { writeText("Había una vez.") })) }
        val reader = ReaderViewModel(context, book.id)
        val selected = BookSelection(Locator(Url("a.html")!!, MediaType.HTML), "Había", RectF(200f, 600f, 500f, 640f))
        var crops = 0
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.setContent { SapereTheme { SelectionBar(reader, selected, Modifier.fillMaxSize(), onCrop = { crops++ }, onListen = {}) } }
            }
            for (name in listOf("Subrayador", "Nota", "Copiar", "Recortar", "Preguntar a la IA", "Más")) {
                compose.onNodeWithContentDescription(name).assertIsDisplayed()
            }
            compose.onNodeWithContentDescription("Diccionario").assertDoesNotExist()
            screenshot("menu-corto")
            compose.onNodeWithContentDescription("Más").performClick()
            compose.onNodeWithContentDescription("Diccionario").assertIsDisplayed()
            screenshot("menu-corto-mas")
            compose.onNodeWithContentDescription("Recortar").performClick()
            assertEquals(1, crops)
        }
    }

    // Helpers

    private fun find(view: View): NoteView? = when (view) {
        is NoteView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
        else -> null
    }

    private fun <A : Activity> ActivityScenario<A>.noteView(): NoteView? {
        var found: NoteView? = null
        onActivity { found = find(it.window.decorView) }
        return found
    }

    /** Goes over the page on screen, in its coordinates. */
    private fun <A : Activity> ActivityScenario<A>.touch(tool: Int, path: (Float) -> Pair<Float, Float>) {
        val view = noteView()!!
        onActivity {
            for (i in 0..40) {
                val action = when (i) {
                    0 -> MotionEvent.ACTION_DOWN
                    40 -> MotionEvent.ACTION_UP
                    else -> MotionEvent.ACTION_MOVE
                }
                val (x, y) = path(i / 40f)
                val place = view.toScreen(view.camera.page, RectF(x, y, x, y)).let { PointF(it.left, it.top) }
                val properties = arrayOf(MotionEvent.PointerProperties().also { it.toolType = tool })
                val coordinates = arrayOf(MotionEvent.PointerCoords().also { it.x = place.x; it.y = place.y; it.pressure = 0.5f })
                val event = MotionEvent.obtain(1000, 1000 + i * 4L, action, 1, properties, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0)
                view.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        compose.waitForIdle()
    }

    /** The pages are painted in the background. */
    private fun pause() = repeat(10) {
        Thread.sleep(50)
        compose.waitForIdle()
    }

    private fun save(name: String, image: Bitmap) {
        val file = File(System.getProperty("sapere.screenshots")!!, "$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun screenshot(name: String) = save(name, compose.onRoot().captureToImage().asAndroidBitmap())

    /** The sheet has its own window, so it's drawn over the one of the app. */
    private fun <A : Activity> sheetScreenshot(scenario: ActivityScenario<A>, name: String) = scenario.onActivity {
        val app = it.window.decorView
        val image = createBitmap(app.width, app.height)
        Canvas(image).apply {
            app.draw(this)
            drawColor(0x52000000)
            ShadowDialog.getLatestDialog().window!!.decorView.draw(this)
        }
        save(name, image)
    }
}
