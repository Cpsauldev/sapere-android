package com.cpsauldev.sapere

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
import android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentDialog
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.Insets
import androidx.core.graphics.createBitmap
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cpsauldev.sapere.ai.ChatGptAccount
import com.cpsauldev.sapere.ai.ChatGptAuth
import com.cpsauldev.sapere.ai.Gemini
import com.cpsauldev.sapere.ai.ReadingAssistant
import com.cpsauldev.sapere.core.Background
import com.cpsauldev.sapere.core.Cover
import com.cpsauldev.sapere.core.CoverDesign
import com.cpsauldev.sapere.core.BULLET_FUTURE
import com.cpsauldev.sapere.core.BULLET_INDEX
import com.cpsauldev.sapere.core.DOT_JOURNAL
import com.cpsauldev.sapere.core.NoteTextStyle
import com.cpsauldev.sapere.core.dotJournal
import com.cpsauldev.sapere.core.BULLET_MONTH
import com.cpsauldev.sapere.core.Heading
import com.cpsauldev.sapere.core.PageContent
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.NoteFonts
import com.cpsauldev.sapere.core.TextLine
import com.cpsauldev.sapere.core.PagePainter
import com.cpsauldev.sapere.core.ReadingTask
import com.cpsauldev.sapere.core.Shape
import com.cpsauldev.sapere.core.readText
import com.cpsauldev.sapere.editor.HIGHLIGHTER_COLORS
import com.cpsauldev.sapere.editor.NoteView
import com.cpsauldev.sapere.editor.Recorder
import com.cpsauldev.sapere.editor.TextInput
import com.cpsauldev.sapere.editor.Tool
import com.cpsauldev.sapere.editor.recordingFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowMediaPlayer.MediaInfo
import org.robolectric.shadows.util.DataSource

/** Computers that run these tests can be much slower than a tablet. */
/** Every language of the app. */
private val PAPER_LANGUAGES = listOf(
    "en", "es", "ar", "ca", "cs", "de", "eo", "eu", "fa", "fr", "hu", "id", "it", "he", "ja", "ko", "nl", "pl", "pt-PT", "pt-BR",
    "ru", "sl", "th", "tr", "uk", "vi", "zh-CN", "zh-TW",
)

private const val TIMEOUT = 30_000L

/** The sections of a phone are also a list, a horizontal one. */
internal val isVerticalList = hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

private val AUDIO = byteArrayOf(1, 2, 3)

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es-w800dp-h1200dp-xhdpi")
class AppTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val store = NoteStore.of(ApplicationProvider.getApplicationContext())

    /** The settings outlive a test. */
    @Before
    fun takePen() {
        Settings.of(ApplicationProvider.getApplicationContext()).apply {
            lastTool = Tool.FountainPen
            lastPen = Tool.FountainPen
            writesWithFinger = false
            showsTools = false
            screen = ScreenChoice.Automatic
            toolsX = 1f
            toolsY = 1f
            vaultEnvelope = ""
            asksName = false
            cover = null
            paper = Background("", 40f, 3f, null)
            showsPairs = true
            hasSeenWelcome = true
            hasSeenAi = true
            hasDecidedCrashes = true
            useDays = 0
            lastUseDay = 0
            tipAsks = 0
            tipAskDay = 0
            hasOpenedTips = false
        }
        Tips.close()
        store.vault.lock()
    }

    @Before
    fun importNotes() {
        for (note in testNotes("demo_notes") + testNotes("sbn_examples")) {
            val copy = store.import(note.name, note.readBytes())
            for (image in note.parentFile!!.listFiles()!!.filter { it.name.matches(Regex(Regex.escape(note.name) + "\\.\\d+")) }) {
                image.copyTo(File("${copy.path}.${image.extension}"))
            }
        }
        store.import("SVG.sbn", testFile("sbn_examples/v11_image_svg.sbn").readBytes())
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `welcomes on a phone`() = welcomes("movil")

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp-mdpi")
    fun `welcomes on a tablet`() = welcomes("tablet")

    @Test
    fun `welcomes on electronic ink`() {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.screen = ScreenChoice.Eink
        try {
            welcomes("tinta")
        } finally {
            settings.screen = ScreenChoice.Automatic
        }
    }

    private fun welcomes(name: String) {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.hasSeenWelcome = false
        settings.hasSeenAi = false
        settings.hasDecidedCrashes = false
        launch { activity ->
            compose.onNodeWithText("Te damos la bienvenida a Sapere").assertIsDisplayed()
            compose.onNodeWithText("Al continuar aceptas el aviso legal", substring = true).assertIsDisplayed().performFirstLinkClick()
            activity.onActivity { assertEquals("https://sapere.cpsaul.com/aviso-legal.html", shadowOf(it).nextStartedActivity.dataString) }
            screenshot("bienvenida_${name}_1")
            compose.onNodeWithText("Siguiente").performClick()
            compose.onNodeWithText("Pasa las páginas como en un libro").assertIsDisplayed()
            screenshot("bienvenida_${name}_2")
            compose.onNodeWithText("Siguiente").performClick()
            compose.onNodeWithText("Escribe con el lápiz o con el dedo").assertIsDisplayed()
            screenshot("bienvenida_${name}_3")
            compose.onNodeWithText("Siguiente").performClick()
            compose.onNodeWithText("Pregunta a la IA sobre lo que lees y escribes").assertIsDisplayed()
            compose.onNodeWithText("Usa tu clave de Gemini").assertIsDisplayed()
            screenshot("bienvenida_${name}_ia")
            compose.onNodeWithText("Usa tu clave de Gemini").performClick()
            compose.onNodeWithText("Guardar").performScrollTo().assertIsDisplayed()
            dialogScreenshot(activity, "bienvenida_${name}_ia_gemini")
            compose.runOnUiThread { ShadowDialog.getLatestDialog().onBackPressed() }
            compose.waitForIdle()
            compose.onNodeWithText("Usa tu plan de ChatGPT").performClick()
            compose.onNodeWithText("Continuar con ChatGPT").performScrollTo().assertIsDisplayed()
            dialogScreenshot(activity, "bienvenida_${name}_ia_chatgpt")
            compose.runOnUiThread { ShadowDialog.getLatestDialog().onBackPressed() }
            compose.waitForIdle()
            compose.onNodeWithText("Siguiente").performClick()
            compose.onNodeWithText("Ten una copia de tus cuadernos y libros").assertIsDisplayed()
            compose.onNodeWithText("Conectar con Drime").assertIsDisplayed()
            compose.onNodeWithText("Política de privacidad").performScrollTo().assertIsDisplayed()
            screenshot("bienvenida_${name}_copias")
            compose.onNodeWithText("Conectar con Nextcloud").performScrollTo().performClick()
            compose.onNodeWithText("Servidor").assertIsDisplayed()
            compose.onNodeWithText("Cancelar").performClick()
            compose.onNodeWithText("Servidor").assertDoesNotExist()
            if (CrashReports.isAvailable) {
                compose.onNodeWithText("Siguiente").performClick()
                compose.onNodeWithText("¿Quieres enviar informes de fallos?").assertIsDisplayed()
                screenshot("bienvenida_${name}_4")
                assertFalse(settings.sendsCrashes)
                compose.onNodeWithText("No enviar").performClick()
                assertFalse(settings.sendsCrashes)
                assertTrue(settings.hasDecidedCrashes)
            } else {
                compose.onNodeWithText("Empezar").performClick()
            }
            compose.onAllNodesWithText("Apuntes").onFirst().assertExists()
            assertTrue(settings.hasSeenWelcome)
        }
    }

    @Test
    fun `skips the basics after an update`() {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.hasSeenWelcome = false
        settings.hasSeenAi = false
        settings.hasDecidedCrashes = false
        fun steps(isUpdate: Boolean, isAiReady: Boolean = true, canSendCrashes: Boolean = true) =
            welcomeSteps(settings, isUpdate, { isAiReady }, canSendCrashes)
        assertEquals(listOf(WelcomeStep.Crashes), steps(isUpdate = true))
        assertEquals(listOf(WelcomeStep.Ai, WelcomeStep.Crashes), steps(isUpdate = true, isAiReady = false))
        assertEquals(emptyList<WelcomeStep>(), steps(isUpdate = true, canSendCrashes = false))
        assertEquals(WelcomeStep.entries, steps(isUpdate = false, isAiReady = false))
        settings.hasDecidedCrashes = true
        settings.hasSeenAi = true
        assertEquals(emptyList<WelcomeStep>(), steps(isUpdate = true, isAiReady = false))
    }

    @Test
    fun `shows the notes`() = launch {
        scrollTo("Golden ratio")
        waitForPainting()
        screenshot("notas")
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `fits on a phone`() = launch {
        scrollTo("Golden ratio")
        waitForPainting()
        screenshot("notas_movil")
        openNote("Golden ratio")
        screenshot("movil")
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `the empty sections start above the middle of a phone`() = alignsEmptySections("movil", "Crea un cuaderno", "Añade un libro")

    @Test
    fun `the empty sections start above the middle of a tablet`() = alignsEmptySections("tablet", "Crea un cuaderno", "Añade un libro")

    @Test
    @Config(qualifiers = "zh-rTW-w400dp-h850dp-xhdpi")
    fun `the empty sections start at the same height with fewer lines`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        alignsEmptySections("chino", context.getString(R.string.no_notes), context.getString(R.string.no_books))
    }

    private fun alignsEmptySections(name: String, notes: String, books: String) {
        store.root.deleteRecursively()
        store.root.mkdirs()
        launch {
            val screen = compose.onRoot().getBoundsInRoot()
            fun check(text: String, step: String): Float {
                compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
                screenshot("vacio_${name}_$step")
                val layouts = mutableListOf<TextLayoutResult>()
                val node = compose.onNodeWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNode()
                node.config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
                val bounds = node.boundsInRoot
                val density = node.layoutInfo.density.density
                assertEquals("center of $step", (screen.left + screen.right).value / 2, bounds.center.x / density, 1f)
                // One line starts where the first of two does
                assertTrue("${layouts.single().lineCount} lines in $step", layouts.single().lineCount <= 2)
                assertEquals("first line of $step", screen.bottom.value / 2 - 32, bounds.top / density + 14, 1f)
                return bounds.top
            }
            val top = check(notes, "cuadernos")
            compose.onNode(hasText(ApplicationProvider.getApplicationContext<Context>().getString(R.string.books)) and isSelectable()).performClick()
            assertEquals(top, check(books, "libros"), 0.5f)
        }
    }

    @Test
    fun `has the sections at the top of a tablet`() = launch {
        waitForPainting()
        screenshot("secciones_apuntes")
        for (section in listOf("Libros", "Ajustes", "Apuntes")) {
            compose.onNodeWithText(section).performClick()
            compose.onNodeWithText(section).assertIsSelected()
            for (other in listOf("Apuntes", "Libros", "Pizarra", "Ajustes")) compose.onNode(hasText(other) and isSelectable()).assertIsDisplayed()
            screenshot("secciones_${section.lowercase()}")
        }

        // They are also inside a folder, where the one of the notes goes back to the start
        compose.onNodeWithContentDescription("Carpeta nueva").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Física")
        compose.onNodeWithText("Guardar").performClick()
        compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText("Física").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Física").performClick()
        waitForPainting()
        screenshot("secciones_carpeta")
        compose.onAllNodesWithText("Apuntes").onFirst().performClick()
        compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText("Golden ratio").fetchSemanticsNodes().isNotEmpty() || compose.onAllNodesWithText("CM Welcome Back").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Atrás").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `has the sections at the top of a phone`() = hasSectionsOnPhone("movil")

    @Test
    @Config(qualifiers = "es-w360dp-h740dp-night-xhdpi")
    fun `has the sections at the top of a small phone`() = hasSectionsOnPhone("movil_pequeno")

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `has the sections at the top of a phone with electronic ink`() {
        Settings.of(ApplicationProvider.getApplicationContext()).screen = ScreenChoice.Eink
        hasSectionsOnPhone("movil_tinta")
    }

    private fun hasSectionsOnPhone(name: String) = launch {
        val sections = listOf("Apuntes", "Libros", "Pizarra", "Ajustes")
        fun choose(item: String) {
            compose.onNodeWithContentDescription("Más").performClick()
            compose.onNodeWithText(item).performClick()
        }
        waitForPainting()
        for (section in listOf("Libros", "Ajustes", "Apuntes")) {
            compose.onNodeWithText(section).performClick()
            compose.onNodeWithText(section).assertIsSelected()
            for (other in sections) compose.onNode(hasText(other) and isSelectable()).assertIsDisplayed()
            screenshot("secciones_${name}_${section.lowercase()}")
        }
        compose.onNodeWithContentDescription("Más").performClick()
        screenshotMenu("secciones_${name}_menu")
        compose.onNodeWithText("Ordenar").performClick()
        compose.onNodeWithText("Más recientes primero").performClick()
        assertEquals(NoteOrder.Newest, Settings.of(ApplicationProvider.getApplicationContext()).noteOrder)
        choose("Ordenar")
        compose.onNodeWithText("Nombre, de la A a la Z").performClick()

        choose("Carpeta nueva")
        compose.onNode(hasSetTextAction()).performTextReplacement("Física")
        compose.onNodeWithText("Guardar").performClick()
        compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText("Física").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Física").performClick()
        waitForPainting()
        for (other in sections) compose.onNode(hasText(other) and isSelectable()).assertIsDisplayed()
        screenshot("secciones_${name}_carpeta")
        compose.onNode(hasText("Apuntes") and isSelectable()).performClick()
        compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText("Física").fetchSemanticsNodes().isNotEmpty() }
        choose("Papelera")
        compose.onNodeWithText("La papelera está vacía").assertIsDisplayed()
    }

    /** The menu is in its own window. */
    private fun screenshotMenu(name: String) {
        compose.waitForIdle()
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        val image = compose.runOnIdle { createBitmap(view.width, view.height).also { view.draw(Canvas(it)) } }
        File(System.getProperty("sapere.screenshots")!!, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `swipes between the sections on a phone`() = launch { activity ->
        compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText("Annotate images and diagrams").fetchSemanticsNodes().isNotEmpty() }
        val place = compose.onNodeWithText("Pizarra").getBoundsInRoot()
        fun expect(section: String) {
            compose.waitForIdle()
            compose.onNodeWithText(section).assertIsSelected()
            // The names don't move
            assertEquals(place, compose.onNodeWithText("Pizarra").getBoundsInRoot())
        }
        expect("Apuntes")
        compose.onRoot().performTouchInput {
            down(Offset(width * 0.8f, centerY))
            repeat(10) { moveBy(Offset(-width * 0.045f, 0f)) }
        }
        screenshot("deslizar_a_medias")
        compose.onRoot().performTouchInput { up() }
        for (section in listOf("Libros", "Pizarra", "Ajustes")) {
            expect(section)
            if (section != "Ajustes") compose.onRoot().performTouchInput { swipeLeft() }
        }
        // There's nothing after the last one, and no swiping inside a topic
        compose.onRoot().performTouchInput { swipeLeft() }
        expect("Ajustes")
        compose.onNodeWithText("Cuadernos").performClick()
        compose.onRoot().performTouchInput { swipeRight() }
        compose.onNodeWithText("Pizarra").assertDoesNotExist()
        press("Atrás")

        // The whiteboard opens when it's touched, and comes back to its section
        compose.onRoot().performTouchInput { swipeRight() }
        expect("Pizarra")
        screenshot("deslizar_pizarra_vacia")
        compose.onNodeWithText("Toca para dibujar").performClick()
        waitForPainting()
        draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
        press("Atrás")
        expect("Pizarra")
        waitFor { screenshot("deslizar_pizarra").let { image -> (0 until image.width).any { x -> hasInk(image, x) } } }

        // Pressing the names works as before
        compose.onNodeWithText("Libros").performClick()
        expect("Libros")
        compose.onNodeWithText("Pizarra").performClick()
        waitForPainting()
        press("Atrás")
        expect("Libros")
        compose.onNodeWithText("Ajustes").performClick()
        expect("Ajustes")
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        expect("Apuntes")

        // Not while there are selected notes
        compose.onNodeWithText("Annotate images and diagrams").performTouchInput { longClick() }
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.onNodeWithText("Annotate images and diagrams").assertIsSelected()
        press("Cancelar")
        expect("Apuntes")
        compose.onNodeWithContentDescription("Más").performClick()
        compose.onNodeWithText("Papelera").performClick()
        compose.onNodeWithText("Pizarra").assertDoesNotExist()
        press("Atrás")
        expect("Apuntes")
    }

    /** Whether something is drawn in the middle part of the sheet, over the words. */
    private fun hasInk(image: Bitmap, x: Int) =
        (image.height * 6 / 10 until image.height * 85 / 100).any { y -> x in image.width / 10 until image.width * 9 / 10 && ColorUtils.calculateLuminance(image.getPixel(x, y)) < 0.1 }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `swipes without animations on electronic ink`() {
        Settings.of(ApplicationProvider.getApplicationContext()).screen = ScreenChoice.Eink
        launch {
            for (section in listOf("Libros", "Pizarra", "Ajustes", "Ajustes")) {
                compose.onRoot().performTouchInput { swipeLeft() }
                compose.onNodeWithText(section).assertIsSelected()
                if (section == "Pizarra") screenshot("deslizar_tinta")
            }
            compose.onRoot().performTouchInput { swipeRight() }
            compose.onNodeWithText("Pizarra").assertIsSelected()
        }
    }

    @Test
    @Config(qualifiers = "ar-w400dp-h850dp-xhdpi")
    fun `swipes the other way in Arabic`() = launch {
        val books = ApplicationProvider.getApplicationContext<Context>().getString(R.string.books)
        compose.onRoot().performTouchInput { swipeRight() }
        compose.onNodeWithText(books).assertIsSelected()
        screenshot("deslizar_arabe")
    }

    @Test
    fun `doesn't swipe on a tablet`() = launch {
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.onNodeWithText("Apuntes").assertIsSelected()
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `opens the topics of the settings on a phone`() = launch { activity ->
        compose.onNodeWithText("Ajustes").performClick()
        val topics = mapOf(
            "Apariencia" to "Tema", "Escritura" to "Escribir con el dedo", "Cuadernos" to "Dos páginas en apaisado",
            "Lectura" to "Asistente de lectura", "Nube y copias" to "Copia de seguridad", "Privacidad" to "Diagnósticos",
            "Acerca de" to "Licencias",
        )
        for ((topic, setting) in topics) {
            compose.onNodeWithText(topic).assertIsDisplayed().performClick()
            compose.onNode(isVerticalList).performScrollToNode(hasText(setting))
            compose.onNodeWithText("Apuntes").assertDoesNotExist()
            screenshot("tema_movil_$topic")
            compose.onNodeWithContentDescription("Atrás").performClick()
        }
        // Also with the button of the system
        compose.onNodeWithText("Privacidad").performClick()
        compose.waitForIdle()
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Apariencia").assertIsDisplayed()
        compose.onNodeWithText("Ajustes").assertIsSelected()
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp-land-mdpi")
    fun `has the topics of the settings next to them on a tablet`() = launch {
        compose.onNodeWithText("Ajustes").performClick()
        compose.onNode(hasText("Apariencia") and isSelectable()).assertIsSelected()
        compose.onNodeWithText("Letra fácil de leer").assertIsDisplayed()
        screenshot("temas_apaisado")
        compose.onNodeWithText("Escritura").performClick()
        compose.onNode(hasText("Escritura") and isSelectable()).assertIsSelected()
        compose.onNodeWithText("Letra fácil de leer").assertDoesNotExist()
        compose.onNodeWithText("Escribir con el dedo").assertIsDisplayed()
        screenshot("temas_apaisado_escritura")
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp-night-xhdpi")
    fun `has the sections at the top of a wide tablet`() = launch {
        waitForPainting()
        compose.onNodeWithText("Ajustes").assertIsDisplayed()
        screenshot("secciones_apaisado")
    }

    @Test
    fun `has the sections at the top on electronic ink`() {
        Settings.of(ApplicationProvider.getApplicationContext()).screen = ScreenChoice.Eink
        launch {
            waitForPainting()
            compose.onNodeWithText("Apuntes").assertIsSelected()
            screenshot("secciones_tinta")
        }
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun `the names of the sections may not fit`() = launch {
        waitForPainting()
        screenshot("secciones_estrecho")
        compose.onNodeWithText("Einstellungen").assertDoesNotExist()
        compose.onNodeWithContentDescription("Einstellungen").performClick()
        compose.onNodeWithText("Einstellungen").assertIsSelected()
    }

    @Test
    @Config(qualifiers = "es-w800dp-h360dp-land-xhdpi")
    fun `the sections fit on a phone that is lying down`() = launch {
        waitForPainting()
        screenshot("secciones_movil_tumbado")
        compose.onNodeWithText("Ajustes").performClick()
        compose.onNodeWithText("Tinta electrónica").assertExists()
    }

    @Test
    @Config(qualifiers = "ar-w1280dp-h800dp-mdpi")
    fun `speaks arabe`() = speaks("arabe")

    @Test
    @Config(qualifiers = "de-w400dp-h850dp-xhdpi")
    fun `speaks aleman`() = speaks("aleman")

    @Test
    @Config(qualifiers = "zh-rTW-w400dp-h850dp-xhdpi")
    fun `speaks chino`() = speaks("chino")

    private fun speaks(name: String) = launch { activity ->
        var texts = emptyList<String>()
        activity.onActivity { texts = listOf(R.string.settings, R.string.folders, R.string.toolbar_side).map(it::getString) }
        val (settings, folders, tools) = texts
        compose.onNodeWithText(settings).performClick()
        screenshot("${name}_ajustes")
        compose.onAllNodesWithText(folders).onFirst().performClick()
        scrollTo("Golden ratio")
        compose.onNodeWithText("Golden ratio").performClick()
        compose.waitUntil(TIMEOUT) { compose.onAllNodesWithContentDescription(tools).fetchSemanticsNodes().isNotEmpty() }
        waitForPainting()
        screenshot("${name}_nota")
    }

    @Test
    fun `electronic ink shows grays, or colors if the person wants them`() {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.screen = ScreenChoice.Eink
        settings.accentColor = 0xFF1A73E8.toInt()
        try {
            launch {
                val covers = CoverDesign.entries - CoverDesign.Photo
                for ((note, design) in store.list().zip(covers)) store.setCover(note, Cover(design, 0xFF1F6F78.toInt()), null)
                for ((prefersGray, name) in listOf(true to "grises", false to "colores")) {
                    settings.prefersGray = prefersGray
                    compose.onAllNodesWithText("Apuntes").onFirst().performClick()
                    waitForPainting()
                    compose.onNode(isVerticalList).performTouchInput { swipeDown() }
                    waitForPainting()
                    assertEquals(prefersGray, isGray(screenshot("tinta_${name}_cuadernos")))
                    openNote("Annotate images and diagrams")
                    waitForPainting()
                    assertEquals(prefersGray, isGray(screenshot("tinta_${name}_nota")))
                    press("Atrás")
                    compose.onNodeWithText("Ajustes").performClick()
                    waitForPainting()
                    assertEquals(prefersGray, isGray(screenshot("tinta_${name}_ajustes")))
                }
                // Only what is on the screen changes
                assertEquals(0xFF1F6F78.toInt(), store.open(store.list().first()).use { it.cover!!.color })
            }
        } finally {
            settings.accentColor = 0
            settings.prefersGray = true
            settings.screen = ScreenChoice.Automatic
        }
    }

    /** Rounding can move a channel a little. */
    private fun isGray(image: Bitmap): Boolean {
        val pixels = IntArray(image.width * image.height)
        image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
        return pixels.all {
            val channels = listOf(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF)
            channels.max() - channels.min() <= 2
        }
    }

    @Test
    fun `shows images and typed text`() = launch {
        val notes = listOf(
            "Annotate images and diagrams" to "imagen",
            "Import PDFs" to "pdf",
            "You can type notes too!" to "texto",
            "Uni Y3 course unit selection" to "texto2",
            "v19_quill_languages" to "idiomas",
            "SVG" to "svg",
        )
        for ((name, file) in notes) {
            openNote(name)
            waitForPainting()
            screenshot(file)
            compose.onNodeWithContentDescription("Atrás").performClick()
        }
    }

    @Test
    fun `protects a note with a password`() = launch {
        fun type(field: String, text: String) = compose.onNodeWithText(field).performTextReplacement(text)
        scrollTo("Golden ratio")
        compose.onNodeWithText("Golden ratio").performTouchInput { longClick() }
        press("Más")
        compose.onNodeWithText("Proteger con contraseña").performClick()
        waitForPainting()
        screenshot("contrasena_nueva")
        type("Contraseña", "secreto 1")
        type("Repite la contraseña", "secreto 2")
        compose.onNodeWithText("Guardar").performClick()
        compose.onNodeWithText("Las contraseñas no coinciden").assertExists()
        type("Repite la contraseña", "secreto 1")
        compose.onNodeWithText("Guardar").performClick()
        compose.waitUntil(TIMEOUT) { store.isProtected(noteFile("Golden ratio")) }
        waitForPainting()
        scrollTo("Golden ratio")
        screenshot("nota_protegida")

        store.vault.lock()
        compose.onNodeWithText("Golden ratio").performClick()
        waitForPainting()
        type("Contraseña", "otra cosa")
        compose.onAllNodesWithText("Desbloquear").onLast().performClick()
        compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText("Contraseña incorrecta").fetchSemanticsNodes().isNotEmpty() }
        screenshot("contrasena")
        type("Contraseña", "secreto 1")
        compose.onAllNodesWithText("Desbloquear").onLast().performClick()
        compose.waitUntil(TIMEOUT) { compose.onAllNodesWithContentDescription("Herramientas").fetchSemanticsNodes().isNotEmpty() }
        waitForPainting()
        store.vault.lock()
        compose.waitForIdle()
        compose.onNodeWithText("Este cuaderno está protegido").assertExists()
    }

    @Test
    @Config(qualifiers = "es-w800dp-h1200dp-xhdpi")
    fun `gives a note a cover`() = launch {
        val covers = CoverDesign.entries - CoverDesign.Photo
        val notes = store.list().dropLast(1)
        for ((note, design) in notes.zip(covers)) store.setCover(note, Cover(design, 0xFF1F6F78.toInt()), null)
        val photo = testFile("sbn_examples/v19_pens.sbn2.light.png").readBytes()
        store.setCover(notes[covers.size], Cover(CoverDesign.Photo, 0), photo)
        val last = store.list().last()
        val name = last.nameWithoutExtension
        scrollTo(name)
        compose.onNodeWithText(name).performTouchInput { longClick() }
        press("Más")
        compose.onNodeWithText("Portada").performClick()
        waitForPainting()
        compose.onNodeWithText("Ondas").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Color 7").performScrollTo().performClick()
        waitForPainting()
        screenshot("elegir_portada")
        compose.onNodeWithText("Guardar").performClick()
        compose.waitUntil(TIMEOUT) { store.open(last).use { it.cover != null } }
        assertEquals(CoverDesign.Waves, store.open(last).use { it.cover!!.design })
        waitForPainting()
        compose.onNode(isVerticalList).performTouchInput { swipeDown() }
        waitForPainting()
        screenshot("portadas")
    }

    @Test
    fun `creates a note with or without a cover`() = launch {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        fun create(choose: () -> Unit): File {
            val before = store.list().toSet()
            compose.onNodeWithContentDescription("Cuaderno nuevo").performClick()
            waitForPainting()
            choose()
            compose.onNodeWithText("Crear").performClick()
            compose.waitUntil(TIMEOUT) { (store.list() - before).isNotEmpty() }
            compose.waitUntil(TIMEOUT) { compose.onAllNodesWithContentDescription("Herramientas").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Atrás").performClick()
            waitForPainting()
            return (store.list() - before).single()
        }
        fun coverOf(note: File) = store.open(note).use { it.cover }

        assertNull(coverOf(create { screenshot("nota_nueva") }))
        val covered = create {
            compose.onNodeWithText("Ondas").performScrollTo().performClick()
            compose.onNodeWithContentDescription("Color 7").performScrollTo().performClick()
            waitForPainting()
            screenshot("nota_nueva_con_portada")
        }
        assertEquals(CoverDesign.Waves, coverOf(covered)!!.design)

        // The last choice is the first one the next time, and the name can be changed there too
        settings.asksName = true
        val named = create {
            compose.onNode(hasSetTextAction()).performTextReplacement("Mates")
            waitForPainting()
            screenshot("nota_nueva_con_nombre")
        }
        assertEquals("Mates", named.nameWithoutExtension)
        assertEquals(coverOf(covered), coverOf(named))
        assertNull(coverOf(create { compose.onNodeWithText("Sin portada").performScrollTo().performClick() }))
        assertNull(settings.cover)
    }

    @Test
    fun `creates a note with the chosen paper`() = launch {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.paper = Background("lined", 60f, 2f, null)
        val before = store.list().toSet()
        fun choosePaper(name: String) {
            compose.onNodeWithContentDescription("Cuaderno nuevo").performClick()
            waitForPainting()
            compose.onNodeWithText("Ondas").performScrollTo().performClick()
            compose.onNodeWithText("Plantilla").performClick()
            compose.onNodeWithText("Rayado").assertIsSelected()
            compose.onNodeWithText(name).performScrollTo().performClick()
            waitForPainting()
        }

        choosePaper("Puntos")
        compose.onNodeWithText("Cancelar").performClick()
        waitForPainting()
        assertEquals("lined", settings.paper.pattern)

        choosePaper("Cuadrícula")
        screenshot("nota_nueva_plantilla")
        // Choosing one doesn't lose the other
        compose.onNodeWithText("Portada").performClick()
        compose.onNodeWithText("Ondas").assertIsSelected()
        compose.onNodeWithText("Crear").performClick()
        compose.waitUntil(TIMEOUT) { (store.list() - before).isNotEmpty() }
        val paper = Background("grid", 60f, 2f, null)
        store.open((store.list() - before).single()).use {
            assertEquals(paper, it.background)
            assertEquals(CoverDesign.Waves, it.cover!!.design)
        }
        assertEquals(paper, settings.paper)
    }

    @Test
    fun `creates a dot journal and changes the paper of a page`() = createsDotJournal("bullet_tablet")

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `creates a dot journal on a phone`() = createsDotJournal("bullet_movil")

    @Test
    fun `creates a dot journal on electronic ink`() = createsDotJournal("bullet_tinta", isEink = true)

    private fun createsDotJournal(name: String, isEink: Boolean = false) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (isEink) Settings.of(context).screen = ScreenChoice.Eink
        launch {
            val before = store.list().toSet()
            compose.onNodeWithContentDescription("Cuaderno nuevo").performClick()
            waitForPainting()
            compose.onNodeWithText("Plantilla").performClick()
            compose.onNodeWithText("Diario por puntos").performScrollTo().performClick()
            waitForPainting()
            screenshot("${name}_elegir")
            compose.onNodeWithText("Crear").performClick()
            compose.waitUntil(TIMEOUT) { (store.list() - before).isNotEmpty() }
            val file = (store.list() - before).single()
            store.open(file).use { note ->
                assertEquals("dots", note.background.pattern)
                val patterns = List(note.pageCount, note::pagePattern)
                assertEquals(listOf(BULLET_INDEX, BULLET_FUTURE, BULLET_FUTURE, null, BULLET_MONTH, null, null), patterns)
                val titles = listOf("Índice", "Registro futuro", "Colecciones", "Registro mensual", "Registro diario")
                assertEquals(titles, note.headings.map { it.title })
                val painter = PagePainter(store.assetsOf(note) { file }, NoteFonts(context), invert = false, isGray = isEink)
                for (page in listOf(0, 1, 4, 5)) savePage(painter, note.page(page), "${name}_$page")
                val darkPainter = PagePainter(store.assetsOf(note) { file }, NoteFonts(context), invert = true, isGray = isEink)
                for (page in listOf(0, 1)) savePage(darkPainter, note.page(page), "${name}_oscuro_$page")
                for (pattern in listOf("eisenhower", "franklin")) {
                    note.background = note.background.copy(pattern = pattern)
                    savePage(painter, note.page(6), "${name}_$pattern")
                }
            }

            compose.waitUntil(TIMEOUT) {
                listOf("Herramientas", "Plegar las herramientas").any { compose.onAllNodesWithContentDescription(it).fetchSemanticsNodes().isNotEmpty() }
            }
            waitForPainting()
            screenshot("${name}_abierto")
            if (compose.onAllNodesWithContentDescription("Plantilla").fetchSemanticsNodes().isEmpty()) {
                compose.onNodeWithContentDescription("Más").performClick()
                compose.onNodeWithText("Plantilla").performClick()
            } else {
                compose.onNodeWithContentDescription("Plantilla").performClick()
            }
            waitForPainting()
            compose.onNodeWithText("Matriz de Eisenhower").performScrollTo().performClick()
            waitForPainting()
            saveSheet("${name}_pagina")
            compose.onNodeWithText("Todo el cuaderno").performClick()
            compose.onNodeWithText("Día de Franklin").performScrollTo().performClick()
            waitForPainting()
            saveSheet("${name}_cuaderno")
            compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
            val name = file.nameWithoutExtension
            closeAndRead(name) {
                assertEquals("eisenhower", it.pagePattern(0))
                assertEquals("franklin", it.background.pattern)
                assertEquals("franklin", it.page(3).background.pattern)
                // Also on a screen that is taller
                for (page in 0 until it.pageCount) assertEquals(1400f, it.pageHeight(page), 0.5f)
            }
        }
    }

    @Test
    fun `the words of the papers fit in every language`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (language in PAPER_LANGUAGES) {
            val configuration = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
            val translated = context.createConfigurationContext(configuration)
            val fonts = NoteFonts(translated)
            val file = store.create("Hojas $language", Background(DOT_JOURNAL, 40f, 3f, null), prepared = dotJournal(translated))
            store.open(file).use { note ->
                val painter = PagePainter(store.assetsOf(note) { file }, fonts, invert = false)
                assertEquals(language, 5, note.headings.size)
                for (page in listOf(0, 1, 4)) savePage(painter, note.page(page), "idioma_${language}_$page")
                // The title and the key are above the lines of the index
                assertTrue(language, linesOfText(note.page(0), fonts) <= 3)
                for (page in 1..5) assertEquals(language, 1, linesOfText(note.page(page), fonts))
                for (pattern in listOf("eisenhower", "franklin")) {
                    note.background = note.background.copy(pattern = pattern)
                    savePage(painter, note.page(6), "idioma_${language}_$pattern")
                }
            }
        }
    }

    private fun linesOfText(page: PageContent, fonts: NoteFonts): Int {
        val style = NoteTextStyle(page.background.lineHeight, fonts, invert = false)
        val paint = TextPaint().also(style::applyTo)
        return page.text.sumOf { line ->
            val text = SpannableString(line.runs.joinToString("") { it.text })
            for (span in style.lineSpans(line.attributes, null)) text.setSpan(span, 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            StaticLayout.Builder.obtain(text, 0, text.length, paint, style.width(page.width)).build().lineCount
        }
    }

    private fun savePage(painter: PagePainter, page: PageContent, name: String) {
        val bitmap = Bitmap.createBitmap(page.width.toInt(), page.height.toInt(), Bitmap.Config.ARGB_8888)
        painter.paint(Canvas(bitmap), page, Matrix())
        val file = File(System.getProperty("sapere.screenshots")!!, "$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `chooses the cover of a new note on a phone`() = launch {
        compose.onNodeWithContentDescription("Cuaderno nuevo").performClick()
        waitForPainting()
        compose.onNodeWithText("Rayas").performScrollTo().performClick()
        waitForPainting()
        screenshot("nota_nueva_movil")
        compose.onNodeWithText("Plantilla").performClick()
        compose.onNodeWithText("Cuadrícula").performScrollTo().performClick()
        waitForPainting()
        screenshot("nota_nueva_movil_plantilla")
        compose.onNodeWithText("Cancelar").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp-mdpi")
    fun `chooses the cover of a new note in a window on a wide tablet`() = choosesCoverInWindow("nota_nueva_apaisada")

    @Test
    fun `chooses the cover of a new note in a window on electronic ink`() = choosesCoverInWindow("nota_nueva_tinta", isEink = true)

    @Test
    @Config(qualifiers = "es-w400dp-h800dp-xhdpi")
    fun `chooses the cover of a new note in a window on small electronic ink`() =
        choosesCoverInWindow("nota_nueva_tinta_movil", isEink = true)

    private fun choosesCoverInWindow(name: String, isEink: Boolean = false) {
        if (isEink) Settings.of(ApplicationProvider.getApplicationContext()).screen = ScreenChoice.Eink
        launch {
            val before = store.list()
            compose.onNodeWithContentDescription("Cuaderno nuevo").performClick()
            waitForPainting()
            compose.onNodeWithText("Ondas").performScrollTo().performClick()
            waitForPainting()
            screenshot(name)
            compose.onNodeWithText("Crear").assertIsDisplayed()
            compose.onNodeWithText("Plantilla").performClick()
            compose.onNodeWithText("Cuadrícula").performScrollTo().performClick()
            waitForPainting()
            screenshot("${name}_plantilla")
            compose.onNodeWithText("Crear").assertIsDisplayed()
            compose.onNodeWithText("Cancelar").performClick()
            waitForPainting()
            compose.onNodeWithText("Crear").assertDoesNotExist()
            assertEquals(before, store.list())
        }
    }

    @Test
    fun `puts notes in folders`() = launch {
        press("Carpeta nueva")
        compose.onNode(hasSetTextAction()).performTextInput("Mates")
        compose.onNodeWithText("Guardar").performClick()
        waitForPainting()
        scrollTo("Golden ratio")
        compose.onNodeWithText("Golden ratio").performTouchInput { longClick() }
        press("Mover")
        waitForPainting()
        compose.onAllNodesWithText("Mates").onLast().performClick()
        waitForPainting()
        screenshot("carpetas")
        compose.onNodeWithText("Mates").performClick()
        waitForPainting()
        screenshot("carpeta")
        assertEquals("Mates/Golden ratio.sbn2", store.pathOf(noteFile("Golden ratio")))

        compose.onNodeWithText("Golden ratio").performTouchInput { longClick() }
        screenshot("seleccionada")
        press("Eliminar")
        waitForPainting()
        press("Papelera")
        screenshot("papelera")
        press("Restaurar")
        waitForPainting()
        assertEquals("Mates/Golden ratio.sbn2", store.pathOf(noteFile("Golden ratio")))
    }

    @Test
    fun `renames an open note`() = launch { activity ->
        openNote("Golden ratio")
        val before = strokeCount("Golden ratio")
        draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
        compose.onNodeWithText("Golden ratio").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Proporción áurea")
        compose.onNodeWithText("Guardar").performClick()
        waitForPainting()
        compose.onNodeWithText("Proporción áurea").assertExists()
        draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
        press("Atrás")
        waitForPainting()
        assertEquals(before + 2, strokeCount("Proporción áurea"))
        assertEquals(null, store.list().find { it.nameWithoutExtension == "Golden ratio" })
    }

    @Test
    @Config(qualifiers = "es-w350dp-h750dp-night-xhdpi")
    fun `is readable in the dark`() = launch {
        waitForPainting()
        screenshot("oscuro_notas")
        for ((name, file) in listOf("v18_highlighter" to "subrayado", "Import PDFs" to "pdf", "Annotate images and diagrams" to "imagen", "You can type notes too!" to "texto")) {
            openNote(name)
            waitForPainting()
            screenshot("oscuro_$file")
            press("Atrás")
        }
        openNote("Topology week 1")
        press("Más")
        compose.onNodeWithText("Plantilla").performClick()
        waitForPainting()
        screenshot("oscuro_papel")
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-night-xhdpi")
    fun `a PDF keeps its colors in the dark`() = launch { activity ->
        openNote("Import PDFs")
        waitForPainting()
        draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
        openTools()
        waitForPainting()
        screenshot("oscuro_pdf_escrito")
        activity.onActivity {
            val view = find<NoteView>(it)!!
            val page = view.camera.bounds(view.camera.page)
            val picture = createBitmap(view.width, view.height).also { bitmap -> view.draw(Canvas(bitmap)) }
            // At the start of the wave, and next to it
            assertTrue(ColorUtils.calculateLuminance(picture.getPixel((page.left + 0.02f * page.width()).toInt(), page.centerY().toInt())) > 0.9)
        }
    }

    @Test
    fun `asks for a tip twice at most`() {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        fun asks(today: Int): Boolean {
            Tips.close()
            Tips.finished(settings, today)
            return Tips.isAsking
        }
        // Many notes in a day are only a day of use
        repeat(10) { Tips.used(settings, 100) }
        for (day in 101..105) Tips.used(settings, day)
        assertFalse(asks(105))
        Tips.used(settings, 120)
        assertTrue(asks(120))
        assertFalse(asks(120))
        assertFalse(asks(209))
        assertTrue(asks(210))
        assertFalse(asks(1000))
    }

    @Test
    fun `never asks for a tip again after opening the page`() {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.useDays = 7
        settings.hasOpenedTips = true
        Tips.finished(settings)
        assertFalse(Tips.isAsking)
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `asks for a tip on a phone`() = asksForTip("movil")

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `asks for a tip in the dark`() {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.theme = ThemeChoice.Dark
        try {
            asksForTip("oscuro")
        } finally {
            settings.theme = ThemeChoice.System
        }
    }

    @Test
    fun `asks for a tip on a tablet`() = asksForTip("tablet")

    @Test
    @Config(qualifiers = "es-w850dp-h380dp-xhdpi")
    fun `asks for a tip on a phone that is lying down`() = asksForTip("tumbado")

    @Test
    @Config(qualifiers = "de-w360dp-h740dp-xhdpi")
    fun `asks for a tip in German`() = asksForTip("aleman", "Gefällt dir Sapere?", "Kaffee spendieren", "Zurück")

    @Test
    fun `asks for a tip on electronic ink`() = asksOnInk("tinta")

    @Test
    @Config(qualifiers = "es-w750dp-h540dp-xhdpi")
    fun `asks for a tip on electronic ink that is lying down`() = asksOnInk("tinta_tumbada")

    private fun asksOnInk(name: String) {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.screen = ScreenChoice.Eink
        try {
            asksForTip(name)
        } finally {
            settings.screen = ScreenChoice.Automatic
        }
    }

    @Test
    fun `offers to star the app or to close the question`() {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.useDays = 7
        launch {
            Tips.finished(settings)
            compose.onNodeWithContentDescription("Cerrar").performClick()
            compose.onNodeWithText("¿Disfrutando de Sapere?").assertDoesNotExist()
            assertFalse(settings.hasOpenedTips)
            settings.tipAskDay -= 90
            Tips.finished(settings)
            compose.onNodeWithText("Dar una estrella en GitHub").performClick()
            compose.onNodeWithText("¿Disfrutando de Sapere?").assertDoesNotExist()
            assertTrue(settings.hasOpenedTips)
            assertEquals(STAR_PAGE, shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity.dataString)
        }
    }

    private fun asksForTip(
        name: String, title: String = "¿Disfrutando de Sapere?", button: String = "Invitar a un café", back: String = "Atrás",
    ) {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.useDays = 6
        launch { activity ->
            compose.onNodeWithText(title).assertDoesNotExist()
            scrollTo("Golden ratio")
            compose.onNodeWithText("Golden ratio").performClick()
            compose.waitUntil(TIMEOUT) { compose.onAllNodesWithContentDescription(back).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(7, settings.useDays)
            compose.onNodeWithText(title).assertDoesNotExist()
            compose.onNodeWithContentDescription(back).performClick()
            compose.onNodeWithText(title).assertIsDisplayed()
            if (settings.isEink) {
                // The code is already there
                compose.onNodeWithText("Si te acompaña", substring = true).assertIsDisplayed()
                compose.onNodeWithText(button).assertDoesNotExist()
                return@launch showsTipCode(activity, "propina_$name")
            }
            compose.onNodeWithText(button).assertIsDisplayed()
            dialogScreenshot(activity, "propina_$name")
            compose.onNodeWithText(button).performClick()
            compose.onNodeWithText(title).assertDoesNotExist()
            assertTrue(settings.hasOpenedTips)
            val opened = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
            assertEquals(TIP_PAGE, opened.dataString)
        }
    }

    private fun showsTipCode(activity: ActivityScenario<MainActivity>, name: String) {
        compose.onNodeWithText("Escanéalo con el móvil").assertIsDisplayed()
        compose.onNodeWithText("ko-fi.com/cpsauldev").assertIsDisplayed()
        dialogScreenshot(activity, name)
        compose.onNodeWithContentDescription("Cerrar").performClick()
        compose.onNodeWithText("Escanéalo con el móvil").assertDoesNotExist()
    }

    private fun dialogScreenshot(activity: ActivityScenario<MainActivity>, name: String) {
        val dialog = ShadowDialog.getLatestDialog().window!!.decorView
        activity.onActivity {
            // The dialog has its own window, so it's drawn over the one of the app
            val app = it.window.decorView
            val picture = createBitmap(app.width, app.height)
            Canvas(picture).apply {
                app.draw(this)
                drawColor(0x52000000)
                translate((app.width - dialog.width) / 2f, (app.height - dialog.height) / 2f)
                dialog.draw(this)
            }
            val file = File(System.getProperty("sapere.screenshots")!!, "$name.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun `shows the code of the tips from the settings of electronic ink`() = showsCodeFromSettings("propina_ajustes_qr")

    @Test
    @Config(qualifiers = "es-w750dp-h440dp-xhdpi")
    fun `the code of the tips fits on a low screen`() = showsCodeFromSettings("propina_ajustes_qr_bajo")

    @Test
    fun `the code of the tips can be read in the dark`() {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.theme = ThemeChoice.Dark
        try {
            showsCodeFromSettings("propina_ajustes_qr_oscuro")
        } finally {
            settings.theme = ThemeChoice.System
        }
    }

    private fun showsCodeFromSettings(name: String) {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.screen = ScreenChoice.Eink
        try {
            launch {
                openSettings("Acerca de")
                compose.onNode(isVerticalList).performScrollToNode(hasText("Licencias"))
                compose.onNodeWithText("Invitar a un café").performScrollTo().performClick()
                showsTipCode(it, name)
            }
        } finally {
            settings.screen = ScreenChoice.Automatic
        }
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `has the tips in the settings`() = launch {
        openSettings("Acerca de")
        compose.onNode(isVerticalList).performScrollToNode(hasText("Licencias"))
        compose.onNode(isVerticalList).performTouchInput { swipeUp() }
        screenshot("propina_ajustes")
        compose.onNodeWithText("Invitar a un café").performClick()
        assertTrue(Settings.of(ApplicationProvider.getApplicationContext()).hasOpenedTips)
        val app = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        assertEquals(TIP_PAGE, app.nextStartedActivity.dataString)
        compose.onNodeWithText("Dar una estrella en GitHub").performClick()
        assertEquals(STAR_PAGE, app.nextStartedActivity.dataString)
    }

    /** Only with `-Pplay`. The other tests about tips are for the version without it. */
    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `the version for Google Play has a link to rate it instead of the tips`() {
        assumeTrue(BuildConfig.PLAY)
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.useDays = 7
        Tips.finished(settings)
        assertFalse(Tips.isAsking)
        launch {
            openSettings("Acerca de")
            compose.onNode(isVerticalList).performScrollToNode(hasText("Licencias"))
            compose.onNode(isVerticalList).performTouchInput { swipeUp() }
            screenshot("play_ajustes")
            compose.onNodeWithText("Invitar a un café").assertDoesNotExist()
            compose.onNodeWithText("Dar una estrella en GitHub").assertDoesNotExist()
            compose.onNodeWithText("Valorar en Google Play").performClick()
            val opened = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
            assertEquals("https://play.google.com/store/apps/details?id=com.cpsauldev.sapere", opened.dataString)
        }
    }

    @Test
    fun `shows the licenses`() = launch {
        openSettings("Acerca de")
        compose.onNode(isVerticalList).performScrollToNode(hasText("Licencias"))
        compose.onNodeWithText("Licencias").performClick()
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodesWithText("SOFTWARE", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        screenshot("licencias")
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `opens the privacy policy and the legal notice`() = opensTheWebsite(
        "Ajustes", "Acerca de", "Política de privacidad" to "privacidad.html", "Aviso legal" to "aviso-legal.html",
    )

    @Test
    @Config(qualifiers = "fr-w400dp-h850dp-xhdpi")
    fun `opens the policies in English for other languages`() = opensTheWebsite(
        "Paramètres", "À propos", "Politique de confidentialité" to "privacy.html", "Mentions légales" to "legal.html",
    )

    private fun opensTheWebsite(settings: String, about: String, vararg pages: Pair<String, String>) = launch {
        compose.onNodeWithText(settings).performClick()
        compose.onNodeWithText(about).performClick()
        val app = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        for ((label, page) in pages) {
            compose.onNode(isVerticalList).performScrollToNode(hasText(label))
            compose.onNode(isVerticalList).performTouchInput { swipeUp() }
            compose.onNodeWithText(label).performClick()
            var opened: Intent? = null
            compose.waitUntil(TIMEOUT) { app.nextStartedActivity?.let { opened = it } != null }
            assertEquals("https://sapere.cpsaul.com/$page", opened?.dataString)
        }
        screenshot("acerca_$settings")
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `shares the diagnostics`() = launch {
        openSettings("Privacidad")
        screenshot("diagnosticos")
        compose.onNodeWithText("Compartir diagnósticos").performClick()
        val app = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        var shared: Intent? = null
        compose.waitUntil(TIMEOUT) { app.nextStartedActivity?.let { shared = it } != null }
        val file = IntentCompat.getParcelableExtra(shared!!, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals("text/plain", file.type)
        val address = IntentCompat.getParcelableExtra(file, Intent.EXTRA_STREAM, Uri::class.java)!!
        val text = ApplicationProvider.getApplicationContext<Application>().contentResolver.openInputStream(address)!!.bufferedReader().readText()
        assertTrue(text, text.startsWith("Sapere ") && "CRASHES" in text)
    }

    @Test
    fun `asks for a server to sync with`() = launch {
        openSettings("Nube y copias")
        compose.onNodeWithText("Conectar con Nextcloud").performClick()
        compose.onNodeWithText("Siguiente").assertIsNotEnabled()
        compose.onNodeWithText("Servidor").performTextInput("nube.example.com")
        screenshot("servidor")
        compose.onNodeWithText("Siguiente").assertIsEnabled()
    }

    @Test
    fun `changes the settings`() = launch {
        compose.onNodeWithText("Ajustes").performClick()
        screenshot("ajustes")
        compose.onNodeWithText("Oscuro").performClick()
        press("Color 3")
        compose.onNodeWithText("Letra fácil de leer").performClick()
        compose.onRoot().performTouchInput { swipeUp() }
        screenshot("ajustes_oscuro")
        compose.onNodeWithText("Apuntes").performClick()
        Settings.of(ApplicationProvider.getApplicationContext()).toolsX = 0f
        openNote("Golden ratio")
        waitForPainting()
        openTools()
        screenshot("herramientas_izquierda")
        with(Settings.of(ApplicationProvider.getApplicationContext())) {
            theme = ThemeChoice.System
            accentColor = 0
            usesLegibleFont = false
        }
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `asks for the password of the backups`() = launch {
        openSettings("Nube y copias")
        compose.onNode(isVerticalList).performScrollToNode(hasText("Copia automática"))
        screenshot("copia_ajustes")
        compose.onNodeWithText("Copia automática").performClick()
        compose.onNodeWithText("Contraseña").performTextInput("corta")
        compose.onNodeWithText("Siguiente").performClick()
        compose.onNodeWithText("Usa al menos 8 caracteres").assertExists()
        screenshot("copia")
        compose.onNodeWithText("Cifrar con contraseña").performClick()
        compose.onNodeWithText("Repite la contraseña").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp-night-mdpi")
    fun `is light on electronic ink`() = launch { activity ->
        assertTrue(Eink.isEink("ONYX", "Onyx", "NoteAir3C"))
        assertTrue(Eink.isEink("LENOVO", "Lenovo", "Lenovo SP101FU"))
        assertFalse(Eink.isEink("LENOVO", "Lenovo", "TB-J606F"))
        assertFalse(Eink.isEink("Xiaomi", "Xiaomi", "24091RPADG"))
        assertTrue(Eink.hasColors("ONYX", "Onyx", "NoteAir3C"))
        assertFalse(Eink.hasColors("ONYX", "Onyx", "NoteAir2P"))
        assertFalse(Eink.hasColors("LENOVO", "Lenovo", "Lenovo SP101FU"))

        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        assertFalse(settings.prefersGray)
        compose.onNodeWithText("Ajustes").performClick()
        compose.onNodeWithText("Colores grises").assertDoesNotExist()
        compose.onNodeWithText("Tinta electrónica").performClick()
        compose.onNodeWithText("Colores grises").assertExists()
        screenshot("ajustes_tinta")
        assertTrue(settings.prefersGray)
        // Bright colors are almost like the paper there
        assertTrue(Tool.Highlighter.colors(settings.prefersGray, settings.isEink).none { it in HIGHLIGHTER_COLORS })
        assertTrue(ColorUtils.calculateLuminance(PagePainter.grayHighlight(HIGHLIGHTER_COLORS.first())) < 0.2)
        compose.onNodeWithText("Apuntes").performClick()
        waitForPainting()
        screenshot("notas_tinta")
        openNote("Golden ratio")
        waitForPainting()
        val before = strokeCount("Golden ratio")
        drag(activity, path = circle(0.5f, 0.5f, 0.2f))
        compose.waitForIdle()
        screenshot("editor_tinta")
        press("Atrás")
        compose.waitUntil(TIMEOUT) { strokeCount("Golden ratio") == before + 1 }
        settings.screen = ScreenChoice.Automatic
    }

    @Test
    fun `converts handwriting to text`() = convertsHandwriting("escritura_a_texto")

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `converts handwriting to text on a phone`() = convertsHandwriting("escritura_a_texto_movil")

    private fun convertsHandwriting(name: String) = withChatGpt { openAi ->
        openAi.answer = listOf("[NO TEXT]")
        launch { activity ->
            val title = "Third year projects"
            val before = store.open(noteFile(title)).use { it.strokes(0).size }
            openNote(title)
            waitForPainting()
            press("Convertir la página en texto")
            // Nothing is sent before the person knows where it goes
            compose.onNodeWithText("Se envía a OpenAI", substring = true).assertExists()
            saveSheet("${name}_aviso")
            assertEquals(0, openAi.lastQuestion.length())
            compose.onNodeWithText("Convertir en texto").performClick()
            waitForText("No se ha encontrado texto")

            openAi.answer = listOf("Hola\n", "mundo ")
            compose.onNodeWithText("Reintentar").performClick()
            waitForText("La escritura ahora es texto")
            waitForPainting()
            screenshot(name)
            assertEquals(0, readView(activity) { it.note.strokes(0).size })
            compose.onNodeWithContentDescription("Convertir la página en texto").assertIsNotEnabled()

            // One step brings everything back
            compose.onNodeWithText("Deshacer").performClick()
            waitForPainting()
            assertEquals(before, readView(activity) { it.note.strokes(0).size })
            assertNull(readView(activity) { it.note.text(0) })

            // Now the person knows it
            press("Convertir la página en texto")
            waitForText("La escritura ahora es texto")
            // Undoing would undo what is written later instead
            draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
            compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText("La escritura ahora es texto").fetchSemanticsNodes().isEmpty() }
            val text = closeAndRead(title) { note -> note.strokes(0).size to readText(note.text(0)!!).map { line -> line.runs.joinToString("") { it.text } } }
            assertEquals(1 to listOf("Hola", "mundo"), text)
        }
    }

    @Test
    fun `converts only what is circled to text`() = withChatGpt { openAi ->
        openAi.answer = listOf("Hola")
        Settings.of(ApplicationProvider.getApplicationContext()).sendsHandwriting = true
        launch { activity ->
            openNote("Golden ratio")
            waitForPainting()
            val before = readView(activity) { it.note.strokes(0).size }
            press("Seleccionar")
            drag(activity, path = circle(0.45f, 0.35f, 0.2f))
            press("Convertir en texto")
            waitForText("La escritura ahora es texto")
            waitForPainting()
            screenshot("trozo_a_texto")
            assertTrue(readView(activity) { it.note.strokes(0).size } in 1..<before)
            val lines = readView(activity) { readText(it.note.text(0)!!) }
            // At the height of what was circled
            assertTrue("${lines.size}", lines.size > 3)
            assertEquals("Hola", lines.last().runs.single().text)
            compose.onNodeWithText("Deshacer").performClick()
            waitForPainting()
            assertEquals(before, readView(activity) { it.note.strokes(0).size })
        }
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `converts to text on electronic ink, with more pages if it doesn't fit`() = withChatGpt { openAi ->
        openAi.answer = listOf((1..120).joinToString("\n") { "Línea $it" })
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.screen = ScreenChoice.Eink
        settings.sendsHandwriting = true
        try {
            launch { activity ->
                openNote("Golden ratio")
                waitForPainting()
                val pages = readView(activity) { it.note.pageCount }
                press("Convertir la página en texto")
                waitForText("La escritura ahora es texto")
                waitForPainting()
                screenshot("escritura_a_texto_tinta")
                assertTrue(readView(activity) { it.note.pageCount } > pages)
                compose.onNodeWithText("Deshacer").performClick()
                waitForPainting()
                assertEquals(pages, readView(activity) { it.note.pageCount })
            }
        } finally {
            settings.screen = ScreenChoice.Automatic
        }
    }

    @Test
    fun `puts text where there is space`() {
        val style = NoteTextStyle(40f, NoteFonts(ApplicationProvider.getApplicationContext()), invert = false)
        fun lines(vararg texts: String) = readText(JSONArray().put(JSONObject().put("insert", texts.joinToString("") { "$it\n" })))
        fun List<TextLine>.texts() = map { line -> line.runs.joinToString("") { it.text } }
        fun insert(at: Int, text: String, vararg before: String) = style.insert(lines(*before), text, style.top + at * 40f, 1000f).texts()
        assertEquals(listOf("", "", "new"), insert(2, "new"))
        assertEquals(listOf("one", "", "new"), insert(2, "new", "one"))
        assertEquals(listOf("one", "new", "two"), insert(1, "new", "one", "", "two"))
        assertEquals(listOf("one", "new", "lines", "two"), insert(1, "new\nlines", "one", "", "two"))
        assertEquals(listOf("new", "one"), insert(0, "new", "one"))
        // Not in the middle of a long line
        val long = "long ".repeat(60).trim()
        assertEquals(listOf(long, "new", "two"), insert(1, "new", long, "two"))
        assertEquals(listOf("one", "", "new"), style.append(lines("one", "", ""), "new").texts())
        assertEquals(listOf("new"), style.append(emptyList(), "new").texts())
        val (first, rest) = style.split(lines("one", "two", "three"), 1000f, style.top + 90f)
        assertEquals(listOf("one", "two") to listOf("three"), first.texts() to rest.texts())
        assertEquals(1, style.split(lines(long, "two"), 1000f, 50f).first.size)
    }

    private fun waitForText(text: String) =
        compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun useAssistant(auth: ChatGptAuth, geminiServer: String) {
        val gemini = Gemini(auth.http, MemoryKeyStore(), geminiServer)
        ReadingAssistant.use(ReadingAssistant(auth, gemini, Settings.of(ApplicationProvider.getApplicationContext())))
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `uses a key of Gemini`() {
        val google = FakeGemini().apply { server.start() }
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        useAssistant(ChatGptAuth(MemoryAccountStore(), TEST_PAGE), google.address)
        try {
            launch { activity ->
                openNote("Third year projects")
                waitForPainting()
                press("Seleccionar")
                drag(activity, path = circle(0.5f, 0.5f, 0.45f))
                press("Convertir en texto")
                compose.onNodeWithText("Se envía a OpenAI", substring = true).assertExists()
                compose.onNodeWithText("Gemini").performClick()
                compose.onNodeWithText("se envía a Google", substring = true).assertExists()
                compose.onNodeWithText("Clave de API de Gemini").performTextReplacement("wrong-key")
                compose.onNodeWithText("Guardar").performClick()
                waitForText("Google no acepta esta clave, o no se puede usar desde tu región sin un plan de pago.")
                screenshot("gemini_clave")
                compose.onNodeWithText("•••••••••").assertExists()
                compose.onNodeWithText("Clave de API de Gemini").performTextReplacement("right-key")
                compose.onNodeWithText("Guardar").performClick()
                waitForText("Escritura a texto")
                compose.onNodeWithText("Se envía a Google", substring = true).assertExists()
                screenshot("gemini_aviso")
                compose.onNodeWithText("Convertir en texto").performClick()
                waitForText("La escritura ahora es texto")
                assertEquals("Hola, mundo", readView(activity) { readText(it.note.text(0)!!).last().runs.single().text })
            }
        } finally {
            settings.sendsHandwriting = false
            settings.usesGemini = false
            ReadingAssistant.use(null)
            google.server.close()
        }
    }

    /** With someone who is signed in to a false ChatGPT. */
    private fun withChatGpt(action: (FakeOpenAi) -> Unit) {
        val openAi = FakeOpenAi().apply { server.start() }
        val account = ChatGptAccount(
            "id", "person", "a@example.com", null, "token", "refresh", Long.MAX_VALUE, setOf(ChatGptAccount.PLAN_SCOPE),
        )
        val auth = ChatGptAuth(MemoryAccountStore(account), TEST_PAGE, openAi.servers)
        useAssistant(auth, "http://localhost")
        try {
            action(openAi)
        } finally {
            Settings.of(ApplicationProvider.getApplicationContext()).sendsHandwriting = false
            ReadingAssistant.use(null)
            openAi.server.close()
        }
    }

    @Test
    fun `asks about a passage of a PDF`() = withChatGpt { openAi ->
        openAi.answer = listOf("La razón áurea ", "aparece en muchas figuras.")
        launch { activity ->
            openNote("Import PDFs")
            waitForPainting()
            press("Seleccionar")
            drag(activity, path = circle(0.3f, 0.2f, 0.15f))
            press("Preguntar a la IA")
            compose.onNodeWithText("Explicar").performClick()
            compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText("Guardado en el margen de la página").fetchSemanticsNodes().isNotEmpty() }
            screenshot("asistente")
            val note = noteFile("Import PDFs")
            compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
            waitForPainting()
            screenshot("nota_al_margen")
            press("Atrás")
            compose.waitUntil(TIMEOUT) { store.open(note).use { it.marginNotes(0).size == 1 } }
            val saved = store.open(note).use { it.marginNotes(0).single() }
            assertEquals(ReadingTask.Explain, saved.task)
            assertEquals("La razón áurea aparece en muchas figuras.", saved.text)
        }
    }

    @Test
    fun `opens the whiteboard`() = launch { activity ->
        compose.onNodeWithText("Pizarra").performClick()
        waitForPainting()
        draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
        press("Atrás")
        waitForPainting()
        compose.onNodeWithText("Pizarra").performClick()
        waitForPainting()
        screenshot("pizarra")
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp-land-mdpi")
    fun `the whiteboard fills a tablet that is lying down`() = checksWhiteboard("tablet_tumbada")

    @Test
    fun `the whiteboard fills a tablet`() = checksWhiteboard("tablet")

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `the whiteboard fills a phone`() = checksWhiteboard("movil")

    private fun checksWhiteboard(name: String) = launch { activity ->
        compose.onNodeWithText("Pizarra").performClick()
        waitForPainting()
        fun check(step: String) = compose.waitForIdle().let { readView(activity) {
            val page = it.camera.bounds(it.camera.page)
            val place = "$step: $page in ${it.width} x ${it.height}"
            assertTrue(place, abs(page.left) < 1 && abs(page.right - it.width) < 1)
            assertTrue(place, abs(page.top) < 1 && abs(page.bottom - it.height) < 1)
            page.roundedToInts()
        } }
        val open = check("open")
        draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
        press("Pantalla completa")
        check("full screen")
        press("Salir de pantalla completa")
        assertEquals(open, check("with the bars again"))
        waitForPainting()
        screenshot("pizarra_$name")
        if (name == "tablet_tumbada") {
            press("Plantilla")
            for (whole in listOf(false, true)) {
                if (whole) compose.onNodeWithText("Todo el cuaderno").performClick()
                compose.onNodeWithText("Matriz de Eisenhower").performScrollTo().performClick()
                waitForPainting()
                check("with a template, $whole")
            }
            compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
            waitForPainting()
            screenshot("pizarra_plantilla")
        }

        // It's one sheet, also after writing on it
        assertEquals(1, readView(activity) { it.camera.pages.size })
        compose.onNodeWithContentDescription("Página siguiente").assertDoesNotExist()
        compose.onNodeWithText("1 / 1").assertDoesNotExist()
        press("Más")
        for (option in listOf("Exportar", "Bloquear el zoom")) compose.onNodeWithText(option).assertExists()
        for (option in listOf("Índice", "Ver siempre la página completa", "Deslizar para pasar página", "Dos páginas en apaisado")) {
            compose.onNodeWithText(option).assertDoesNotExist()
        }
        screenshot("pizarra_${name}_menu")
    }

    @Test
    fun `the whiteboard keeps the pages that it had`() {
        val board = store.whiteboard(Settings.of(ApplicationProvider.getApplicationContext()).paper)
        store.open(board).use {
            for (page in 0..1) it.setText(page, JSONArray("""[{"insert": "Escrito antes\\n"}]"""), false)
            board.writeBytes(it.write(0))
        }
        launch { activity ->
            compose.onNodeWithText("Pizarra").performClick()
            waitForPainting()
            assertEquals(2, readView(activity) { it.camera.pages.size })
            compose.onNodeWithContentDescription("Página siguiente").assertExists()
        }
    }

    /** Without a microphone, and with audio that only the tests can play. */
    private fun withAudio(note: String, test: (ActivityScenario<MainActivity>, String) -> Unit) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_MICROPHONE, true)
        Recorder.create = {
            object : Recorder {
                override fun start(file: File) = file.writeBytes(AUDIO)
                override fun stop() = true
            }
        }
        launchWith(note) { activity, name ->
            val path = File(store.root, "$name.sbn2").path
            for ((key, value) in listOf(METADATA_KEY_HAS_AUDIO to "yes", METADATA_KEY_DURATION to "65000")) {
                ShadowMediaMetadataRetriever.addMetadata("$path.new.tmp", key, value)
            }
            for (number in 0..1) ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource("$path.$number"), MediaInfo(65_000, 0))
            test(activity, name)
        }
    }

    private fun recordAudio() {
        compose.onNodeWithContentDescription("Insertar").performClick()
        compose.onNodeWithText("Grabar audio").performClick()
        compose.onNodeWithContentDescription("Detener la grabación").assertExists()
    }

    @Test
    fun `records while writing`() = recordsWhileWriting("audio")

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `records while writing on a phone`() = recordsWhileWriting("audio_movil")

    @Test
    @Config(qualifiers = "es-w350dp-h750dp-xhdpi")
    fun `records while writing on electronic ink`() {
        Settings.of(ApplicationProvider.getApplicationContext()).screen = ScreenChoice.Eink
        recordsWhileWriting("audio_tinta")
    }

    /** Saving goes back and forth between the background and the screen. */
    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(TIMEOUT) {
        compose.waitForIdle()
        condition()
    }

    private fun recordsWhileWriting(name: String) = withAudio("Clase $name") { activity, note ->
        openNote(note)
        recordAudio()
        draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
        waitForPainting()
        screenshot("${name}_grabando")
        compose.onNodeWithContentDescription("Detener la grabación").performClick()
        waitFor { compose.onAllNodesWithContentDescription("Notas de audio").fetchSemanticsNodes().isNotEmpty() }
        // Undoing what was written doesn't lose what was heard
        press("Deshacer")
        compose.onNodeWithContentDescription("Notas de audio").performClick()
        compose.onNodeWithText("1:05 · Página 1", substring = true).assertExists()
        compose.onNodeWithContentDescription("Reproducir").performClick()
        waitFor { compose.onAllNodesWithContentDescription("Pausar").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Pausar").performClick()
        compose.waitForIdle()
        saveSheet("${name}_lista")

        compose.onAllNodesWithContentDescription("Más").onLast().performClick()
        compose.onNodeWithText("Renombrar").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Tema 1")
        compose.onNodeWithText("Guardar").performClick()
        waitFor { compose.onAllNodesWithText("Tema 1").fetchSemanticsNodes().isNotEmpty() }
        waitFor { store.open(noteFile(note)).use { it.recordings.singleOrNull()?.name } == "Tema 1" }
        assertArrayEquals(AUDIO, File("${noteFile(note).path}.0").readBytes())
        assertFalse(recordingFile(ApplicationProvider.getApplicationContext<Context>().cacheDir).exists())

        compose.onAllNodesWithContentDescription("Más").onLast().performClick()
        compose.onNodeWithText("Eliminar").performClick()
        compose.onNodeWithText("Eliminar").performClick()
        waitFor { !File("${noteFile(note).path}.0").exists() }
        assertTrue(store.open(noteFile(note)).use { it.recordings.isEmpty() })
    }

    @Test
    fun `keeps what was recorded when the note closes`() = withAudio("Reunión") { _, note ->
        openNote(note)
        recordAudio()
        press("Atrás")
        waitFor { store.open(noteFile(note)).use { it.recordings.size } == 1 }
        assertArrayEquals(AUDIO, File("${noteFile(note).path}.0").readBytes())
    }

    @Test
    fun `keeps what was recorded when the app leaves the screen`() = withAudio("Entrevista") { activity, note ->
        openNote(note)
        recordAudio()
        // It isn't the end if the screen turns
        activity.recreate()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Detener la grabación").assertExists()
        activity.moveToState(Lifecycle.State.CREATED)
        waitFor { store.open(noteFile(note)).use { it.recordings.size } == 1 }
        activity.moveToState(Lifecycle.State.RESUMED)
        waitForText("La grabación se guardó al salir de la app")
        compose.onNodeWithContentDescription("Detener la grabación").assertDoesNotExist()
    }

    @Test
    fun `exports a note`() {
        val exporter = Exporter(store, NoteFonts(ApplicationProvider.getApplicationContext()), true)
        fun export(name: String, format: ExportFormat) =
            ByteArrayOutputStream().also { exporter.export(noteFile(name), format, 0, it) }.toByteArray()

        val picture = export("Golden ratio", ExportFormat.Picture)
        File(System.getProperty("sapere.screenshots")!!, "exportada.png").writeBytes(picture)
        assertEquals(3000, BitmapFactory.decodeByteArray(picture, 0, picture.size).height)

        val note = noteFile("Annotate images and diagrams")
        val copy = store.import("Copia.sba", export(note.nameWithoutExtension, ExportFormat.Archive))
        assertArrayEquals(note.readBytes(), copy.readBytes())
        assertArrayEquals(store.asset(note, 0).readBytes(), store.asset(copy, 0).readBytes())
    }

    @Test
    fun `turns pages at once on electronic ink`() = launch { activity ->
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.screen = ScreenChoice.Eink
        openNote("Golden ratio")
        openTools()
        compose.onNodeWithContentDescription("Puntero láser").assertDoesNotExist()

        fun left(view: NoteView) = view.camera.bounds(0).left
        activity.onActivity {
            val view = find<NoteView>(it)!!
            val before = left(view)
            fun touch(action: Int, x: Float, time: Long) = view.dispatchTouchEvent(
                pointerEvent(action, x, view.height / 2f, 1f, time, MotionEvent.TOOL_TYPE_FINGER),
            )
            touch(MotionEvent.ACTION_DOWN, view.width * 0.7f, 0)
            touch(MotionEvent.ACTION_MOVE, view.width * 0.4f, 1000)
            assertEquals(before, left(view), 0f)
            touch(MotionEvent.ACTION_UP, view.width * 0.4f, 2000)
            assertEquals(1, view.camera.page)

            // Too short to turn the page
            touch(MotionEvent.ACTION_DOWN, view.width * 0.4f, 3000)
            touch(MotionEvent.ACTION_UP, view.width * 0.45f, 5000)
            assertEquals(1, view.camera.page)
        }
        compose.waitForIdle()
        compose.onNodeWithText("2 / ", substring = true).assertExists()
        settings.screen = ScreenChoice.Automatic
    }

    @Test
    @Config(qualifiers = "es-w360dp-h780dp-night-xhdpi")
    fun `writes with a finger on a phone`() = launchWith("Nota 27 dic 2026 21.30") { activity, name ->
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.writesWithFinger = true
        openNote(name)
        fun touch(vararg events: MotionEvent) {
            activity.onActivity { events.forEach(find<NoteView>(it)!!::dispatchTouchEvent) }
            compose.waitForIdle()
        }
        fun tapTwice() = touch(
            *listOf(0L, 150L).flatMap { time ->
                listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).map {
                    pointerEvent(it, 400f, 600f, 1f, time, MotionEvent.TOOL_TYPE_FINGER)
                }
            }.toTypedArray(),
        )
        val exit = compose.onNodeWithContentDescription("Salir de pantalla completa")
        tapTwice()
        exit.assertExists()
        tapTwice()
        exit.assertDoesNotExist()
        openTools()
        compose.onNodeWithText("1 / 1").assertExists()

        draw(activity, MotionEvent.TOOL_TYPE_FINGER)
        compose.onNodeWithText("1 / 2").assertExists()
        screenshot("movil_dedo")
        val folding = compose.onNodeWithContentDescription("Plegar las herramientas").getBoundsInRoot()
        press("Plegar las herramientas")
        // The same button opens them
        assertEquals(folding, compose.onNodeWithContentDescription("Herramientas").getBoundsInRoot())
        compose.onNodeWithContentDescription("Pluma").assertDoesNotExist()
        screenshot("movil_plegado")
        moveTools()
        openTools()
        press("Pluma")
        screenshot("movil_herramientas")
        compose.onNodeWithContentDescription("Más colores").assertIsDisplayed()
        for (tool in listOf("Lápiz de formas", "Escribir texto", "Puntero láser", "Deshacer")) compose.onNodeWithContentDescription(tool).assertIsDisplayed()
        press("Escribir texto")
        waitForPainting()
        screenshot("movil_teclado")
        press("Pluma")

        // Two fingers never keep the same distance
        val steps = 0..20
        touch(
            pointerEvent(MotionEvent.ACTION_DOWN, 600f, 700f, 1f, 1000, MotionEvent.TOOL_TYPE_FINGER),
            *steps.map { step ->
                val x = 600f - 20 * step
                twoFingers(
                    if (step == 0) MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT) else MotionEvent.ACTION_MOVE,
                    x, x - 200 - 1.2f * step, 700f, 1010L + 10 * step,
                )
            }.toTypedArray(),
            twoFingers(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 200f, -24f, 700f, 1220),
            pointerEvent(MotionEvent.ACTION_UP, 200f, 700f, 1f, 1230, MotionEvent.TOOL_TYPE_FINGER),
        )
        compose.onNodeWithText("2 / 2").assertExists()
        press("Añadir una página detrás")
        compose.onNodeWithText("3 / 3").assertExists()

        // From now on the finger moves the page
        draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
        assertFalse(settings.writesWithFinger)
        compose.onNodeWithContentDescription("Más colores").assertDoesNotExist()

        // Unless the person has chosen that it writes
        press("Escribir con el dedo")
        assertTrue(settings.writesWithFinger)
        settings.penDetected()
        assertTrue(settings.writesWithFinger)
        settings.choosePenDetection(true)
        settings.penDetected()
        assertFalse(settings.writesWithFinger)
        val strokes = closeAndRead(name) { note -> List(note.pageCount) { note.strokes(it).size } }
        assertEquals(listOf(1, 0, 1, 0), strokes)
    }

    @Test
    @Config(qualifiers = "es-w360dp-h780dp-xhdpi")
    fun `the bar goes around its button`() = launch {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        openNote("Golden ratio")
        val labels = listOf("Pluma", "Borrador", "Puntero láser", "Escribir con el dedo", "Deshacer")
        /** The arrows and the number are on the page, and apart from the tools. */
        fun checkPages(step: String) {
            val pages = listOf(compose.onNodeWithContentDescription("Página anterior"), compose.onNodeWithText("1 / 2"), compose.onNodeWithContentDescription("Página siguiente"))
                .map { it.assertIsDisplayed().getBoundsInRoot() }
            for (page in pages) {
                assertTrue(step, page.left >= 0.dp && page.right <= 360.dp)
                for (tool in (labels + "Plegar las herramientas").map { compose.onNodeWithContentDescription(it).getBoundsInRoot() }) {
                    assertTrue(step, tool.bottom <= page.top || tool.right <= page.left || tool.left >= page.right)
                }
            }
        }
        for ((name, x, y) in listOf(
            Triple("arriba", 0f, 0f), Triple("medio", 0f, 0.5f), Triple("abajo", 1f, 1f), Triple("cerca", 0.88f, 0.9f), Triple("suelto", 0.5f, 0.5f),
            Triple("centro", 0.5f, 1f), Triple("casi_centro", 0.35f, 1f),
        )) {
            settings.toolsX = x
            settings.toolsY = y
            compose.waitForIdle()
            openTools()
            val button = compose.onNodeWithContentDescription("Plegar las herramientas").getBoundsInRoot()
            for (label in labels) {
                val tool = compose.onNodeWithContentDescription(label).assertIsDisplayed().getBoundsInRoot()
                val isApart = tool.bottom <= button.top || tool.top >= button.bottom || tool.right <= button.left || tool.left >= button.right
                assertTrue("$label, $name", isApart)
                assertEquals("$label, $name", (button.left + button.right).value, (tool.left + tool.right).value, 2f)
            }
            checkPages(name)
            press("Pluma")
            // The other pens don't cover the one in the bar
            compose.onNodeWithContentDescription("Lápiz de formas").assertIsDisplayed()
            screenshot("barra_$name")
            compose.onAllNodesWithContentDescription("Pluma").onFirst().performClick()
            compose.onNodeWithContentDescription("Lápiz de formas").assertDoesNotExist()

            // They move together, and the whole bar stays on the page
            fun places() = (labels + "Plegar las herramientas").map { compose.onNodeWithContentDescription(it).getBoundsInRoot() }
            for (move in listOf(Offset(-15f, -10f), Offset(12f, 15f), Offset(0f, -200f), Offset(0f, 200f))) {
                val before = places()
                compose.onNodeWithContentDescription("Plegar las herramientas").performTouchInput {
                    down(center)
                    repeat(10) { moveBy(move) }
                }
                compose.waitForIdle()
                checkPages("$name, $move")
                val during = places()
                compose.onNodeWithContentDescription("Plegar las herramientas").performTouchInput { up() }
                compose.waitForIdle()
                val after = places()
                for (moved in listOf(during, after)) {
                    for (index in before.indices) {
                        val label = "$name, $move, $index"
                        assertEquals(label, (moved.last().left - before.last().left).value, (moved[index].left - before[index].left).value, 1f)
                        assertEquals(label, (moved.last().top - before.last().top).value, (moved[index].top - before[index].top).value, 1f)
                    }
                }
                for (label in labels) compose.onNodeWithContentDescription(label).assertIsDisplayed()
            }
            press("Plegar las herramientas")
        }
    }

    @Test
    @Config(qualifiers = "es-w360dp-h780dp-night-xhdpi")
    fun `typing leaves space for the page`() = launchWith("Teclado") { activity, name ->
        fun <T> view(read: (NoteView) -> T) = readView(activity, read)
        fun keyboard(height: Int) = showKeyboard(activity, height)
        openNote(name)
        openTools()
        val (page, height) = view { it.camera.bounds(0) to it.height }
        assertEquals(view { it.width }.toFloat(), page.width(), 1f)

        press("Escribir texto")
        // Only the button that opens them stays
        compose.onNodeWithContentDescription("Borrador").assertDoesNotExist()
        compose.onNodeWithContentDescription("Herramientas").assertIsDisplayed()
        compose.onNodeWithContentDescription("Negrita").assertIsDisplayed()
        // It goes up little by little
        for (covered in listOf(100, 300, 600)) {
            keyboard(covered)
            assertTrue(view { it.height } <= height - covered)
            assertEquals(page.width(), view { it.camera.bounds(0).width() }, 1f)
            assertEquals(page.height(), view { it.camera.bounds(0).height() }, 1f)
        }
        waitForPainting()
        screenshot("movil_escribir")
        keyboard(0)

        press("Pluma")
        compose.onNodeWithContentDescription("Borrador").assertIsDisplayed()
        assertEquals(page, view { it.camera.bounds(0) })
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `margins on a phone`() = checksMargins("movil", hasSides = false)

    @Test
    @Config(qualifiers = "es-w850dp-h400dp-land-xhdpi")
    fun `margins on a phone that is lying down`() = checksMargins("movil_tumbado", hasSides = true)

    @Test
    fun `margins on a tablet`() = checksMargins("tablet", hasSides = false)

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp-land-mdpi")
    fun `margins on a tablet that is lying down`() = checksMargins("tablet_tumbada", hasSides = true)

    /** [hasSides] is whether the paper is narrower than the screen. */
    private fun checksMargins(name: String, hasSides: Boolean) {
        // Version 2.1.3 could make the paper this tall while the keyboard opened
        val stretched = store.create("Estirada").nameWithoutExtension
        store.open(noteFile(stretched)).use {
            it.fillHeight(2.2f)
            noteFile(stretched).writeBytes(it.write(0))
        }
        launchWith("Papel") { activity, paper ->
            for ((note, file) in listOf(paper to "papel", stretched to "estirada", "Import PDFs" to "pdf")) {
                openNote(note)
                waitForPainting()
                fun check(step: String) = compose.waitForIdle().let { readView(activity) {
                    val page = RectF()
                    for (shown in it.camera.shownPages) page.union(it.camera.bounds(shown))
                    val place = "$file, $step: $page in ${it.width} x ${it.height}"
                    // Either there is a margin that is the same at both sides, or the page covers the screen
                    assertTrue(place, abs(page.left - (it.width - page.right)) < 1 || page.left < 1 && page.right > it.width - 1)
                    assertTrue(place, abs(page.top - (it.height - page.bottom)) < 1 || page.top < 1 && page.bottom > it.height - 1)
                    if (file == "papel" && step == "open") assertEquals(place, hasSides, page.left > 1)
                    if (file == "estirada" && name == "movil") assertTrue(place, page.left < 1)
                    page.roundedToInts()
                } }
                val open = check("open")
                screenshot("margen_${name}_$file")
                press("Pantalla completa")
                check("full screen")
                screenshot("margen_${name}_${file}_completa")
                press("Salir de pantalla completa")
                assertEquals(open, check("with the bars again"))

                press("Escribir texto")
                val height = readView(activity) { it.height }
                showKeyboard(activity, height / 2)
                val typing = check("typing")
                assertEquals(open.width(), typing.width(), 1f)
                assertEquals(open.left, typing.left, 1f)
                showKeyboard(activity, 0)
                press("Pluma")
                assertEquals(open, check("after typing"))

                activity.onActivity { find<NoteView>(it)!!.zoomTo(2f) }
                compose.waitForIdle()
                val zoomed = check("zoomed")
                press("Escribir texto")
                showKeyboard(activity, height / 2)
                val typingZoomed = check("typing with zoom")
                assertEquals(zoomed.width(), typingZoomed.width(), 1f)
                assertEquals(zoomed.left, typingZoomed.left, 1f)
                showKeyboard(activity, 0)
                press("Pluma")
                activity.onActivity { find<NoteView>(it)!!.zoomTo(1f) }
                compose.waitForIdle()
                assertEquals(open, check("without zoom again"))
                press("Atrás")
                compose.waitForIdle()
            }
        }
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `there is one bar with a selection on a phone`() = launch { activity ->
        openNote("Golden ratio")
        press("Seleccionar")
        screenshot("movil_sin_seleccion")
        drag(activity, path = circle(0.5f, 0.3f, 0.2f))
        waitForPainting()
        compose.onNodeWithContentDescription("Borrador").assertDoesNotExist()
        compose.onNodeWithContentDescription("Cortar").assertIsDisplayed()
        screenshot("movil_seleccion")
        // They come back when nothing is selected
        press("Eliminar")
        compose.onNodeWithContentDescription("Cortar").assertDoesNotExist()
        compose.onNodeWithContentDescription("Borrador").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `an arrow brings back the tools in full screen on a phone`() = bringsBackTools("movil")

    @Test
    fun `an arrow brings back the tools in full screen on a tablet`() = bringsBackTools("tablet")

    private fun bringsBackTools(name: String) = launch { activity ->
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        openNote("Golden ratio")
        openTools()
        press("Pantalla completa")
        // It's folded even if the tools were open
        compose.onNodeWithContentDescription("Borrador").assertDoesNotExist()
        compose.onNodeWithContentDescription("Plegar las herramientas").assertDoesNotExist()
        screenshot("flecha_$name")
        openTools()
        compose.onNodeWithContentDescription("Borrador").assertIsDisplayed()
        compose.onNodeWithContentDescription("Salir de pantalla completa").assertExists()
        screenshot("flecha_${name}_abierta")
        // What is selected can be used there too
        press("Seleccionar")
        drag(activity, path = circle(0.5f, 0.3f, 0.2f))
        waitForPainting()
        compose.onNodeWithContentDescription("Cortar").assertIsDisplayed()
        openTools()
        compose.onNodeWithContentDescription("Cortar").assertDoesNotExist()
        press("Plegar las herramientas")
        compose.onNodeWithContentDescription("Borrador").assertDoesNotExist()
        compose.onNodeWithContentDescription("Salir de pantalla completa").assertExists()
        // The tools are as they were
        press("Salir de pantalla completa")
        compose.onNodeWithContentDescription("Borrador").assertIsDisplayed()
        settings.showsToolbarInFullScreen = true
        press("Pantalla completa")
        compose.onNodeWithContentDescription("Borrador").assertIsDisplayed()
        press("Salir de pantalla completa")
        settings.showsToolbarInFullScreen = false
        settings.toolsX = 0f
        press("Pantalla completa")
        screenshot("flecha_${name}_izquierda")
        settings.toolsX = 1f
    }

    @Test
    fun `hides the bars with two taps `() = launch { activity ->
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        fun tapTwice() {
            activity.onActivity {
                val view = find<NoteView>(it)!!
                for (time in listOf(0L, 150L)) {
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        view.dispatchTouchEvent(
                            pointerEvent(action, view.width / 2f, view.height / 2f, 1f, time, MotionEvent.TOOL_TYPE_FINGER),
                        )
                    }
                }
            }
            compose.waitForIdle()
        }
        openNote("Golden ratio")
        settings.doubleTapHidesBars = false
        compose.waitForIdle()
        tapTwice()
        compose.onNodeWithContentDescription("Salir de pantalla completa").assertDoesNotExist()
        settings.doubleTapHidesBars = true
        compose.waitForIdle()
        tapTwice()
        compose.onNodeWithContentDescription("Salir de pantalla completa").assertExists()
        screenshot("pantalla_completa")
        // The button to leave and the arrow of the tools
        activity.onActivity { assertEquals(2, find<NoteView>(it)!!.covered.size) }
        tapTwice()
        compose.onNodeWithContentDescription("Salir de pantalla completa").assertDoesNotExist()
    }

    @Test
    fun `erases what is circled`() = launch { activity ->
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.screen = ScreenChoice.Eink
        openNote("Golden ratio")
        val before = strokeCount("Golden ratio")
        drag(activity, path = circle(0.5f, 0.85f, 0.03f))
        press("Borrador")
        press("Borrador")
        compose.onNodeWithText("Borrar rodeando").performClick()
        screenshot("borrar_rodeando")
        drag(activity, path = circle(0.5f, 0.85f, 0.08f))
        compose.onNodeWithContentDescription("Rehacer").assertIsNotEnabled()
        press("Deshacer")
        compose.onNodeWithContentDescription("Rehacer").assertIsEnabled()
        press("Rehacer")
        press("Más")
        screenshot("menu_tinta")
        compose.onNodeWithText("Exportar").assertExists()
        compose.onNodeWithText("Limpiar la pantalla").assertDoesNotExist()
        compose.onNodeWithText("Ver siempre la página completa").performClick()
        press("Más")
        compose.onNodeWithText("Ver siempre la página completa").performClick()
        press("Pantalla completa")
        press("Salir de pantalla completa")
        closeAndExpect(before)
        settings.erasesByCircling = false
        settings.screen = ScreenChoice.Automatic
    }

    @Test
    fun `writes with the pen and saves`() = launch { activity ->
        openNote("Golden ratio")
        screenshot("nota")
        val before = strokeCount("Golden ratio")

        openTools()
        compose.onNodeWithContentDescription("Deshacer").assertIsNotEnabled()
        draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
        compose.onNodeWithContentDescription("Deshacer").assertIsEnabled()
        fun pressKeys(keyCode: Int, modifiers: Int) {
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                activity.onActivity { it.dispatchKeyEvent(KeyEvent(0, 0, action, keyCode, 0, modifiers)) }
            }
        }
        pressKeys(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON)
        compose.onNodeWithContentDescription("Deshacer").assertIsNotEnabled()
        pressKeys(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
        compose.onNodeWithContentDescription("Deshacer").assertIsEnabled()
        screenshot("escrito")
        closeAndExpect(before + 1)
    }

    @Test
    fun `erases and undoes`() = launch { activity ->
        openNote("Golden ratio")
        val before = strokeCount("Golden ratio")
        draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
        draw(activity, MotionEvent.TOOL_TYPE_ERASER)
        press("Deshacer")
        compose.onNodeWithContentDescription("Rehacer").assertIsEnabled()
        closeAndExpect(before + 1)
    }

    @Test
    fun `a finger turns pages and doesn't write`() = launch { activity ->
        openNote("Golden ratio")
        openTools()
        val pages = compose.onNodeWithText("1 / ", substring = true)
        pages.assertExists()
        draw(activity, MotionEvent.TOOL_TYPE_FINGER)
        compose.onNodeWithContentDescription("Deshacer").assertIsNotEnabled()

        compose.onRoot().performTouchInput { swipeLeft() }
        compose.onNodeWithText("2 / ", substring = true).assertExists()
        compose.onRoot().performTouchInput {
            down(centerLeft + Offset(20f, 0f))
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("1 / ", substring = true).assertExists()
    }

    @Test
    fun `draws shapes, and moves, copies, and pastes them`() = launchWith("Formas") { activity, name ->
        openNote(name)
        // The pens share a button
        compose.onNodeWithContentDescription("Lápiz de formas").assertDoesNotExist()
        press("Pluma")
        press("Lápiz de formas")
        compose.onNodeWithContentDescription("Pluma").performClick()
        compose.onAllNodesWithContentDescription("Lápiz de formas").assertCountEquals(1)
        press("Lápiz de formas")
        screenshot("lapices")
        drag(activity, path = circle(0.3f, 0.3f, 0.1f))
        press("Seleccionar")
        // The one that was used last stays there
        compose.onNodeWithContentDescription("Lápiz de formas").assertExists()
        compose.onNodeWithContentDescription("Pluma").assertDoesNotExist()
        drag(activity, path = circle(0.3f, 0.3f, 0.2f))
        waitForPainting()
        // Its options are the only bar
        for (tool in listOf("Lápiz de formas", "Borrador", "Deshacer")) compose.onNodeWithContentDescription(tool).assertDoesNotExist()
        compose.onNodeWithContentDescription("Cortar").assertIsDisplayed()
        screenshot("seleccion")
        // The round button brings the tools back
        openTools()
        compose.onNodeWithContentDescription("Borrador").assertIsDisplayed()
        compose.onNodeWithContentDescription("Cortar").assertDoesNotExist()
        drag(activity, path = circle(0.3f, 0.3f, 0.2f))
        waitForPainting()
        drag(activity) { 0.3f + 0.3f * it to 0.3f + 0.3f * it }
        waitForPainting()
        screenshot("movido")
        press("Copiar")
        press("Insertar")
        compose.onNodeWithText("Pegar").performClick()
        waitForPainting()
        screenshot("pegado")
        val (height, circles) = closeAndRead(name) { note -> note.pageHeight(0) to note.strokes(0).map { it.shape as Shape.Circle } }
        // As tall as the screen
        assertTrue(height > 1400)
        assertEquals(2, circles.size)
        assertEquals(600f, circles[0].x, 10f)
        assertEquals(0.6f * height, circles[0].y, 10f)
        assertEquals(100f, circles[0].radius, 5f)
        assertEquals(25f, circles[1].x - circles[0].x, 0.5f)
    }

    @Test
    fun `types text with a list`() = launchWith("Texto") { activity, name ->
        openNote(name)
        press("Escribir texto")
        activity.onActivity { find<TextInput>(it)!!.append("Compra") }
        compose.waitForIdle()
        press("Título 1")
        activity.onActivity { find<TextInput>(it)!!.append("\n") }
        compose.waitForIdle()
        press("Lista con viñetas")
        press("Negrita")
        activity.onActivity { find<TextInput>(it)!!.append("Pan") }
        compose.waitForIdle()
        press("Negrita")
        activity.onActivity { find<TextInput>(it)!!.append(" integral\nLeche") }
        waitForPainting()
        screenshot("escribir_texto")
        val lines = closeAndRead(name) { readText(it.text(0)!!) }
        assertEquals(listOf("Compra", "Pan integral", "Leche"), lines.map { line -> line.runs.joinToString("") { it.text } })
        assertEquals(mapOf("header" to 1), lines[0].attributes)
        assertEquals(mapOf("list" to "bullet"), lines[1].attributes)
        assertEquals(mapOf("list" to "bullet"), lines[2].attributes)
        assertEquals(mapOf("bold" to true), lines[1].runs[0].attributes)
        assertEquals("Pan", lines[1].runs[0].text)
        assertEquals(emptyMap<String, Any>(), lines[1].runs[1].attributes)

        openNote(name)
        waitForPainting()
        screenshot("texto_escrito")
    }

    @Test
    fun `duplicates a page`() = launchWith("Hojas") { activity, name ->
        openNote(name)
        press("Pluma")
        draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
        compose.onNodeWithText("1 / 2").performClick()
        // The first one is in the bar of the note
        compose.onAllNodesWithContentDescription("Más")[1].performClick()
        compose.onNodeWithText("Duplicar").performClick()
        waitForPainting()
        compose.onNodeWithText("Página 3").assertExists()
        compose.onNodeWithText("Página 1").assertExists()
        val close = { activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }.let {} }
        val strokes = closeAndRead(name, close) { note -> List(note.pageCount) { note.strokes(it).size } }
        assertEquals(listOf(1, 1, 0), strokes)
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `makes the contents of a note on a phone`() = makesContents("movil")

    @Test
    fun `makes the contents of a note on a tablet`() = makesContents("tablet")

    @Test
    fun `makes the contents of a note on electronic ink`() {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.screen = ScreenChoice.Eink
        makesContents("tinta")
        settings.screen = ScreenChoice.Automatic
    }

    private fun makesContents(screen: String) = launchWith("Biología $screen") { _, name ->
        fun openContents() {
            compose.onNodeWithContentDescription("Más").performClick()
            compose.onNodeWithText("Índice").performClick()
        }
        fun answer(title: String) {
            compose.onNode(hasSetTextAction()).performTextReplacement(title)
            compose.onNodeWithText("Guardar").performClick()
            compose.waitForIdle()
        }
        openNote(name)
        openContents()
        compose.onNodeWithText("Añade la página", substring = true).assertExists()
        waitForPainting()
        saveSheet("indice_${screen}_vacio")
        compose.onNodeWithText("Añadir esta página").performClick()
        // There isn't anything that it could be a part of
        compose.onNodeWithText("Apartado del tema anterior").assertDoesNotExist()
        answer("Tema 1. La célula")
        compose.onNodeWithText("Añadir esta página").assertDoesNotExist()

        // From the menu of another page
        compose.onNodeWithText("Páginas").performClick()
        compose.onAllNodesWithContentDescription("Más").onLast().performClick()
        compose.onNodeWithText("Añadir al índice").performClick()
        compose.onNodeWithText("Apartado del tema anterior").performClick()
        answer("Membrana")
        waitForPainting()
        saveSheet("indice_${screen}_paginas")
        compose.onNodeWithText("Índice").performClick()
        waitForPainting()
        saveSheet("indice_$screen")

        compose.onNodeWithText("Membrana").performClick()
        compose.waitForIdle()
        press("Herramientas")
        compose.onNodeWithText("2 / 3").assertExists()
        openContents()
        compose.onAllNodesWithContentDescription("Más").onLast().performClick()
        compose.onNodeWithText("Título en el índice").performClick()
        answer("La membrana")
        compose.onAllNodesWithContentDescription("Más")[1].performClick()
        compose.onNodeWithText("Quitar del índice").performClick()
        compose.onNodeWithText("Tema 1. La célula").assertDoesNotExist()
        compose.onNodeWithText("La membrana").performClick()
        compose.waitForIdle()
        press("Deshacer")
        val expected = listOf(Heading(0, "Tema 1. La célula", isPart = false), Heading(1, "La membrana", isPart = true))
        assertEquals(expected, closeAndRead(name) { it.headings })
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp-xhdpi")
    fun `shows two pages in landscape`() = launch { activity ->
        openNote("Golden ratio")
        openTools()
        compose.onNodeWithText("1–2 / ", substring = true).assertExists()
        waitForPainting()
        screenshot("dos_paginas")
        press("Añadir una página detrás")
        compose.onNodeWithText("3 / 3").assertExists()
        waitForPainting()
        screenshot("dos_paginas_ultima")
        press("Página anterior")
        compose.onNodeWithText("1–2 / ", substring = true).assertExists()

        // The button at the top changes to one page and back
        compose.onNodeWithContentDescription("Dos páginas en apaisado").performClick()
        compose.onNodeWithText("1 / 3").assertExists()
        compose.onNodeWithContentDescription("Dos páginas en apaisado").performClick()
        compose.onNodeWithText("1–2 / 3").assertExists()
        compose.onNodeWithContentDescription("Dos páginas en apaisado").performClick()
        waitForPainting()
        screenshot("una_pagina_apaisada")
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `shows the number of the page after turning`() = launch { activity ->
        fun number(text: String) = compose.onAllNodesWithContentDescription(text)
        openNote("Golden ratio")
        // Otherwise it's always at the bottom
        press("Pantalla completa")
        number("1 / 2").assertCountEquals(0)
        compose.onNodeWithContentDescription("Dos páginas en apaisado").assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        activity.onActivity { find<NoteView>(it)!!.showNext() }
        repeat(5) {
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(100)
        }
        number("2 / 2").assertCountEquals(1)
        screenshot("numero_de_pagina")
        repeat(30) {
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(100)
        }
        number("2 / 2").assertCountEquals(0)
        compose.mainClock.autoAdvance = true
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `creates pages by turning them on a phone`() = createsPages("movil")

    @Test
    fun `creates pages by turning them on a tablet`() = createsPages("tablet")

    @Test
    fun `creates pages by turning them on electronic ink`() {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        settings.screen = ScreenChoice.Eink
        createsPages("tinta")
        settings.screen = ScreenChoice.Automatic
    }

    private fun createsPages(name: String) = launch {
        openNote("Golden ratio")
        waitForPainting()
        screenshot("paginas_$name")
        press("Página siguiente")
        compose.onNodeWithText("2 / 2").assertExists()
        press("Añadir una página detrás")
        compose.onNodeWithText("3 / 3").assertExists()
        waitForPainting()
        screenshot("paginas_${name}_nueva")

        compose.onNodeWithText("3 / 3").performClick()
        waitForPainting()
        compose.onNodeWithText("Página 3").assertExists()
        screenshot("paginas_${name}_selector")
        if (name == "movil") {
            compose.onNodeWithText("Página 2").performTouchInput {
                down(center)
                repeat(10) { moveBy(Offset(0f, -20f)) }
                up()
            }
            waitForPainting()
            compose.onNodeWithContentDescription("Ver todas las páginas").assertDoesNotExist()
            compose.onNodeWithText("Página 3").assertExists()
            screenshot("paginas_${name}_ampliado")
        }
        compose.onNode(SemanticsMatcher("goes to page 1") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Página 1" }).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1 / 3").assertExists()
        repeat(2) { press("Página siguiente") }
        // Going to a page that already exists doesn't create another
        compose.onNodeWithText("3 / 3").assertExists()
        assertEquals(3, closeAndRead("Golden ratio") { it.pageCount })
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp-xhdpi")
    fun `writes and types on either of two pages`() = launchWith("Libro") { activity, name ->
        openNote(name)
        openTools()
        press("Añadir una página detrás")
        compose.onNodeWithText("1–2 / 2").assertExists()
        activity.onActivity { assertEquals(1, find<NoteView>(it)!!.camera.page) }
        draw(activity, MotionEvent.TOOL_TYPE_STYLUS)
        // From one page to the other
        drag(activity, onPage = 0) { 0.2f + 0.2f * it to 0.3f }
        activity.onActivity { assertEquals(0, find<NoteView>(it)!!.camera.page) }
        drag(activity, onPage = 0) { 0.2f + 0.2f * it to 0.4f }

        press("Escribir texto")
        activity.onActivity { find<TextInput>(it)!!.append("Izquierda") }
        compose.waitForIdle()
        activity.onActivity {
            val view = find<NoteView>(it)!!
            val page = view.camera.bounds(1)
            for ((action, time) in listOf(MotionEvent.ACTION_DOWN to 0L, MotionEvent.ACTION_UP to 50L)) {
                view.dispatchTouchEvent(pointerEvent(action, page.centerX(), page.height() * 0.9f, 1f, time, MotionEvent.TOOL_TYPE_FINGER))
            }
            assertEquals(1, find<NoteView>(it)!!.camera.page)
            assertTrue(find<TextInput>(it)!!.isFocused)
            find<TextInput>(it)!!.append("Derecha")
        }
        waitForPainting()
        screenshot("dos_paginas_texto")
        val (strokes, texts) = closeAndRead(name) { note ->
            List(2) { note.strokes(it).size } to List(2) { page -> readText(note.text(page)!!).joinToString { it.runs.joinToString("") { it.text } } }
        }
        assertEquals(listOf(2, 1), strokes)
        assertEquals(listOf("Izquierda", "Derecha"), texts)
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp-xhdpi")
    fun `drags a selection to the other page`() = launchWith("Mover") { activity, name ->
        openNote(name)
        openTools()
        press("Añadir una página detrás")
        drag(activity, onPage = 0) { 0.4f + 0.2f * it to 0.5f }
        press("Seleccionar")
        drag(activity, onPage = 0, path = circle(0.5f, 0.5f, 0.3f))
        waitForPainting()
        drag(activity, onPage = 0) { 0.5f + it to 0.5f }
        waitForPainting()
        screenshot("dos_paginas_mover")
        assertEquals(listOf(0, 1), closeAndRead(name) { note -> List(2) { note.strokes(it).size } })
    }

    @Test
    @Config(qualifiers = "es-w850dp-h400dp-xhdpi")
    fun `shows two pages on a phone in landscape`() = launch {
        openNote("Golden ratio")
        openTools()
        waitForPainting()
        screenshot("dos_paginas_movil")
    }

    @Test
    fun `turns pages and erases with the gestures of the pen`() = launch { activity ->
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        fun press(keyCode: Int, source: Int = InputDevice.SOURCE_KEYBOARD) {
            for ((action, repeats) in listOf(KeyEvent.ACTION_DOWN to 0, KeyEvent.ACTION_DOWN to 1, KeyEvent.ACTION_UP to 0)) {
                val event = KeyEvent(0, 0, action, keyCode, repeats, 0, 0, 0, 0, source)
                activity.onActivity { it.dispatchKeyEvent(event) }
            }
            compose.waitForIdle()
        }
        openNote("Golden ratio")
        openTools()
        press(KeyEvent.KEYCODE_BUTTON_10)
        compose.onNodeWithText("2 / ", substring = true).assertExists()
        press(KeyEvent.KEYCODE_BUTTON_10, InputDevice.SOURCE_GAMEPAD)
        compose.onNodeWithText("2 / ", substring = true).assertExists()
        press(KeyEvent.KEYCODE_BUTTON_9)
        compose.onNodeWithText("1 / ", substring = true).assertExists()

        press(KeyEvent.KEYCODE_BUTTON_7)
        assertEquals(Tool.Eraser, settings.lastTool)
        press(KeyEvent.KEYCODE_BUTTON_7)
        assertEquals(Tool.FountainPen, settings.lastTool)

        // The pen is writing
        fun touch(action: Int) = activity.onActivity {
            val view = find<NoteView>(it)!!
            view.dispatchTouchEvent(pointerEvent(action, view.width / 2f, view.height / 2f, 0.5f, 0, MotionEvent.TOOL_TYPE_STYLUS))
        }
        touch(MotionEvent.ACTION_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_10)
        press(KeyEvent.KEYCODE_BUTTON_7)
        touch(MotionEvent.ACTION_UP)
        compose.onNodeWithText("1 / ", substring = true).assertExists()
        assertEquals(Tool.FountainPen, settings.lastTool)

        settings.usesPenGestures = false
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BUTTON_10)
        compose.onNodeWithText("1 / ", substring = true).assertExists()
        settings.usesPenGestures = true
    }

    private fun launch(test: (ActivityScenario<MainActivity>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use(test)
    }

    /** Creates a note first, because the app doesn't notice what is created behind its back. */
    private fun launchWith(note: String, test: (ActivityScenario<MainActivity>, String) -> Unit) {
        val name = store.create(note).nameWithoutExtension
        launch { test(it, name) }
    }

    private fun openSettings(topic: String) {
        compose.onNodeWithText("Ajustes").performClick()
        compose.onNodeWithText(topic).performScrollTo().performClick()
    }

    private fun scrollTo(name: String) = compose.waitUntil(TIMEOUT) {
        runCatching { compose.onNode(isVerticalList).performScrollToNode(hasText(name)) }.isSuccess
    }

    private fun openNote(name: String) {
        scrollTo(name)
        compose.onNodeWithText(name).performClick()
        compose.waitUntil(TIMEOUT) {
            listOf("Herramientas", "Plegar las herramientas").any { compose.onAllNodesWithContentDescription(it).fetchSemanticsNodes().isNotEmpty() }
        }
        compose.waitForIdle()
    }

    /** Saving goes on in the background after the editor closes. */
    private fun closeAndExpect(strokes: Int) {
        compose.onNodeWithContentDescription("Atrás").performClick()
        compose.waitUntil(TIMEOUT) { strokeCount("Golden ratio") == strokes }
    }

    private fun noteFile(name: String) = store.list().first { it.nameWithoutExtension == name }

    private fun strokeCount(name: String) = store.open(noteFile(name)).use { note ->
        (0 until note.pageCount).sumOf { note.strokes(it).size }
    }

    /** Draws a wave across the visible page. */
    private fun draw(scenario: ActivityScenario<MainActivity>, toolType: Int) =
        drag(scenario, toolType) { 0.25f + 0.5f * it to 0.8f + 0.06f * sin(it * 13) }

    /** Moves over the visible page. [path] gives the position from the start, 0, to the end, 1, as a part of its size. */
    private fun drag(
        scenario: ActivityScenario<MainActivity>,
        toolType: Int = MotionEvent.TOOL_TYPE_STYLUS,
        onPage: Int? = null,
        path: (Float) -> Pair<Float, Float>,
    ) {
        scenario.onActivity { activity ->
            val view = find<NoteView>(activity)!!
            val page = view.camera.bounds(onPage ?: view.camera.page)
            val steps = 80
            for (i in 0..steps) {
                val action = when (i) {
                    0 -> MotionEvent.ACTION_DOWN
                    steps -> MotionEvent.ACTION_UP
                    else -> MotionEvent.ACTION_MOVE
                }
                val (x, y) = path(i / steps.toFloat())
                val pressure = 0.3f + 0.6f * i / steps
                val event = pointerEvent(
                    action, page.left + x * page.width(), page.top + y * page.height(), pressure, i * 8L, toolType,
                )
                view.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        compose.waitForIdle()
    }

    private fun circle(x: Float, y: Float, radius: Float): (Float) -> Pair<Float, Float> = {
        x + radius * cos(it * 2 * PI.toFloat()) to y + radius * sin(it * 2 * PI.toFloat()) * 1000 / 1400
    }

    /** Drags the button of the tools to the left without writing. */
    private fun moveTools() {
        val settings = Settings.of(ApplicationProvider.getApplicationContext())
        compose.onNodeWithContentDescription("Herramientas").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(-100f, -20f)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(0f, settings.toolsX, 0f)
        assertTrue(settings.toolsY in 0.5f..0.95f)
        assertFalse(settings.showsTools)
    }

    private fun openTools() = compose.onNodeWithContentDescription("Herramientas").performClick()

    /** Opens the tools if it's one of them. */
    private fun press(label: String) {
        val isHidden = compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isEmpty()
        if (isHidden) openTools()
        compose.onNodeWithContentDescription(label).apply { runCatching { performScrollTo() } }.performClick()
    }

    /** What a note has once it's closed and saved. */
    private fun <T> closeAndRead(name: String, close: () -> Unit = { press("Atrás") }, read: (Note) -> T): T {
        close()
        waitForPainting()
        return store.open(noteFile(name)).use(read)
    }

    private fun pointerEvent(action: Int, x: Float, y: Float, pressure: Float, time: Long, toolType: Int): MotionEvent {
        val properties = MotionEvent.PointerProperties().also { it.toolType = toolType }
        val coordinates = MotionEvent.PointerCoords().also {
            it.x = x
            it.y = y
            it.pressure = pressure
        }
        return MotionEvent.obtain(
            0, time, action, 1, arrayOf(properties), arrayOf(coordinates), 0, 0, 1f, 1f, 0, 0, 0, 0,
        )
    }

    private fun twoFingers(action: Int, x: Float, otherX: Float, y: Float, time: Long) = MotionEvent.obtain(
        1000, time, action, 2,
        Array(2) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } },
        Array(2) { MotionEvent.PointerCoords().apply { this.x = if (it == 0) x else otherX; this.y = y; pressure = 1f } },
        0, 0, 1f, 1f, 0, 0, 0, 0,
    )

    private fun RectF.roundedToInts() = RectF(Rect().also(::round))

    private fun <T> readView(scenario: ActivityScenario<MainActivity>, read: (NoteView) -> T): T {
        var result: Result<T>? = null
        scenario.onActivity { activity -> result = runCatching { read(find<NoteView>(activity)!!) } }
        return result!!.getOrThrow()
    }

    private fun showKeyboard(scenario: ActivityScenario<MainActivity>, height: Int) {
        scenario.onActivity {
            val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height)).build()
            ViewCompat.dispatchApplyWindowInsets(it.window.decorView, insets)
        }
        compose.waitForIdle()
    }

    private inline fun <reified T : View> find(activity: Activity): T? = views(activity.window.decorView).firstNotNullOfOrNull { it as? T }

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
    }

    /** Pages are painted in the background. */
    private fun waitForPainting() {
        repeat(20) {
            Thread.sleep(50)
            compose.waitForIdle()
        }
    }

    /** The sheet that is open. */
    private fun saveSheet(name: String) {
        val file = File(System.getProperty("sapere.screenshots")!!, "$name.png")
        file.parentFile!!.mkdirs()
        val view = ShadowDialog.getShownDialogs().last { it.isShowing }.window!!.decorView
        val image = createBitmap(view.width, view.height)
        compose.runOnUiThread { view.draw(Canvas(image)) }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun screenshot(name: String): Bitmap {
        val file = File(System.getProperty("sapere.screenshots")!!, "$name.png")
        file.parentFile!!.mkdirs()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return image
    }
}
