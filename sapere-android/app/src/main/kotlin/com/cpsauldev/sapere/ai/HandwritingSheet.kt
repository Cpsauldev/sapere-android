package com.cpsauldev.sapere.ai

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import kotlinx.coroutines.launch

/**
 * Converts the handwriting that the person circled to text that can be corrected and copied.
 *
 * [takePicture] gives a PNG of it. It's only sent after the person has seen where it goes.
 */
@Composable
fun HandwritingSheet(takePicture: suspend () -> ByteArray, onClose: () -> Unit) {
    val assistant = ReadingAssistant.of(LocalContext.current)
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val details =
        if (Settings.of(LocalContext.current).usesGemini) R.string.handwriting_details_gemini else R.string.handwriting_details
    var isConverting by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf<String?>(null) }
    var isEmpty by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }

    fun convert() {
        problem = null
        isEmpty = false
        isConverting = true
        scope.launch {
            try {
                val answer = assistant.transcribe(takePicture())
                if (answer.isEmpty()) isEmpty = true else text = answer
            } catch (error: AiException) {
                problem = error.explanation
            } finally {
                isConverting = false
            }
        }
    }

    Sheet(onClose) {
        if (!assistant.isReady) return@Sheet Connect(assistant, R.string.handwriting_details)
        Text(stringResource(R.string.handwriting_to_text), style = MaterialTheme.typography.titleMedium)
        val converted = text
        when {
            // Text instead of an animation, which would flicker on an electronic ink screen
            isConverting -> Text(stringResource(R.string.reading_handwriting))
            isEmpty -> Text(stringResource(R.string.no_text_found))
            converted == null -> Text(stringResource(details))
            else -> OutlinedTextField(
                converted,
                { text = it },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.converted_text)) },
                minLines = 3,
            )
        }
        problem?.let { Problem(it) }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            UsageButton()
            if (converted == null) {
                Button(::convert, enabled = !isConverting) {
                    Text(stringResource(if (problem == null && !isEmpty) R.string.convert_to_text else R.string.retry))
                }
            } else {
                Button({
                    scope.launch {
                        clipboard.setClipEntry(ClipData.newPlainText(null, converted).toClipEntry())
                        onClose()
                    }
                }) { Text(stringResource(R.string.copy)) }
            }
        }
    }
}
