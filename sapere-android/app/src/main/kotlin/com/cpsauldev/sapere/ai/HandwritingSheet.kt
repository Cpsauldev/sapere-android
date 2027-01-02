package com.cpsauldev.sapere.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import kotlinx.coroutines.launch

/**
 * Puts text in the place of handwriting, and closes when it's there.
 *
 * [convert] gets what reads a PNG of the handwriting, and returns false if there isn't any. The
 * first time, it only starts after the person has seen where the picture goes.
 */
@Composable
fun HandwritingSheet(convert: suspend (read: suspend (ByteArray) -> String) -> Boolean, onClose: () -> Unit) {
    val assistant = ReadingAssistant.of(LocalContext.current)
    val settings = Settings.of(LocalContext.current)
    val scope = rememberCoroutineScope()
    val startsNow = remember { assistant.isReady && settings.sendsHandwriting }
    var isConverting by remember { mutableStateOf(startsNow) }
    var isEmpty by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }

    fun start() {
        problem = null
        isEmpty = false
        isConverting = true
        settings.sendsHandwriting = true
        scope.launch {
            try {
                if (convert(assistant::transcribe)) onClose() else isEmpty = true
            } catch (error: AiException) {
                problem = error.explanation
            } finally {
                isConverting = false
            }
        }
    }
    LaunchedEffect(Unit) { if (startsNow) start() }

    Sheet(onClose) {
        if (!assistant.isReady) return@Sheet Connect(assistant, R.string.handwriting_details)
        Text(stringResource(R.string.handwriting_to_text), style = MaterialTheme.typography.titleMedium)
        val shownProblem = problem
        when {
            // Text instead of an animation, which would flicker on an electronic ink screen
            isConverting -> Text(stringResource(R.string.reading_handwriting))
            isEmpty -> Text(stringResource(R.string.no_text_found))
            shownProblem != null -> Problem(shownProblem)
            else -> Text(stringResource(if (settings.usesGemini) R.string.handwriting_details_gemini else R.string.handwriting_details))
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            UsageButton()
            Button(::start, enabled = !isConverting) {
                Text(stringResource(if (problem == null && !isEmpty) R.string.convert_to_text else R.string.retry))
            }
        }
    }
}
