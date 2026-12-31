package com.cpsauldev.sapere

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cpsauldev.sapere.sync.RestoreSettingsDialog
import com.cpsauldev.sapere.sync.SavedSettings
import java.io.File
import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class RestoreSettingsTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val settings = Settings(context.getSharedPreferences("restored", Context.MODE_PRIVATE))

    private fun saved(device: String, color: Int) =
        SavedSettings(device, 1_798_700_000_000, JSONObject("""{"accentColor":{"Integer":$color}}"""))

    @Test
    @Config(qualifiers = "es-w400dp-h850dp-xhdpi")
    fun `restores the ones of the chosen device`() {
        var tries = 0
        var isClosed = false
        compose.setContent {
            RestoreSettingsDialog({
                if (tries++ == 0) throw IOException("There's no connection")
                listOf(saved("Xiaomi Pad 7", 3), saved("Lenovo Smart Paper", 5))
            }, settings) { isClosed = true }
        }
        compose.onNodeWithText("Reintentar").performClick()
        compose.onNodeWithText("Lenovo Smart Paper").performClick()
        val file = File(System.getProperty("sapere.screenshots")!!, "recuperar_ajustes.png")
        file.parentFile!!.mkdirs()
        val image = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        compose.onNodeWithText("Restaurar").performClick()
        assertEquals(5, settings.accentColor)
        assertTrue(isClosed)
    }

    @Test
    @Config(qualifiers = "es")
    fun `says when there are none`() {
        compose.setContent { RestoreSettingsDialog({ emptyList() }, settings) {} }
        compose.onNodeWithText("Todavía no hay ajustes de otros dispositivos").assertExists()
    }
}
