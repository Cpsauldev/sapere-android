package com.cpsauldev.sapere

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cpsauldev.sapere.books.BookStore
import com.cpsauldev.sapere.books.Further
import com.cpsauldev.sapere.books.ReaderActivity
import java.io.File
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

private const val TIMEOUT = 30_000L

@RunWith(AndroidJUnit4::class)
class DrimeScreensTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val settings = Settings.of(context)

    @Before
    fun skipWelcome() = with(settings) {
        hasSeenWelcome = true
        hasSeenAi = true
        hasDecidedCrashes = true
    }

    @After
    fun resetScreen() {
        settings.screen = ScreenChoice.Automatic
    }

    private fun screenshot(name: String, isInDialog: Boolean = false) {
        val file = File(System.getProperty("sapere.screenshots")!!, "$name.png")
        file.parentFile!!.mkdirs()
        val image = compose.onAllNodes(if (isInDialog) isDialog() else isRoot()).onFirst().captureToImage().asAndroidBitmap()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun offersDrime(name: String) {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Ajustes").performClick()
            compose.onNodeWithText("Nube y copias").performClick()
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Conectar con Drime"))
            screenshot("drime_${name}_ajustes")
            compose.onNodeWithText("Conectar con Drime").performClick()
            compose.onNodeWithText("Siguiente").assertExists()
            screenshot("drime_${name}_conectar", isInDialog = true)
        }
    }

    private fun offersFurtherPlace(name: String) {
        val store = BookStore.of(context)
        val book = runBlocking {
            store.import(Uri.fromFile(folder.newFile("Cuento.txt").apply { writeText("Había una vez.\n\n".repeat(200)) }))
        }
        store.further[book.id] = Further(book.place, 0.62f)
        ActivityScenario.launch<ReaderActivity>(ReaderActivity.intent(context, book)).use {
            compose.waitUntil(TIMEOUT) {
                shadowOf(Looper.getMainLooper()).idle()
                compose.onAllNodesWithText("Ir ahí").fetchSemanticsNodes().isNotEmpty()
            }
            screenshot("drime_${name}_lectura")
            compose.onNodeWithText("Ir ahí").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Ir ahí").assertDoesNotExist()
            assertEquals(0.62f, store[book.id]!!.progress)
        }
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `offers Drime on a phone`() = offersDrime("movil")

    @Test
    @Config(qualifiers = "es-w800dp-h1200dp-xhdpi")
    fun `offers Drime on a tablet`() = offersDrime("tablet")

    @Test
    @Config(qualifiers = "es-w800dp-h1060dp-xhdpi")
    fun `offers Drime on electronic ink`() {
        settings.screen = ScreenChoice.Eink
        offersDrime("tinta")
    }

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `offers the place of another device on a phone`() = offersFurtherPlace("movil")

    @Test
    @Config(qualifiers = "es-w800dp-h1060dp-xhdpi")
    fun `offers the place of another device on electronic ink`() {
        settings.screen = ScreenChoice.Eink
        offersFurtherPlace("tinta")
    }
}
