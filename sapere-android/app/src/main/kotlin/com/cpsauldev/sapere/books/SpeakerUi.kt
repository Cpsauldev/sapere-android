package com.cpsauldev.sapere.books

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.cpsauldev.sapere.Menu
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.ai.Sheet
import com.cpsauldev.sapere.currentLanguage
import com.cpsauldev.sapere.editor.ActionButton
import java.text.NumberFormat
import java.util.Locale

/** The pages leave this room for the player. */
val PLAYER_HEIGHT = 72.dp

private val SLEEP_MINUTES = listOf(15, 30, 60)

/** The controls of the voice, over the end of the page. */
@Composable
fun Player(reader: ReaderViewModel, modifier: Modifier, onVoice: () -> Unit) {
    val speaker = reader.speaker
    Column(modifier.padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!reader.isFollowing) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.secondaryContainer) {
                Row {
                    TextButton(reader::follow) { Text(stringResource(R.string.back_to_voice)) }
                    TextButton(reader::listenFromHere) { Text(stringResource(R.string.listen_from_here)) }
                }
            }
        }
        Surface(
            Modifier.padding(vertical = 4.dp).height(PLAYER_HEIGHT - 8.dp).widthIn(max = 480.dp).fillMaxWidth(),
            MaterialTheme.shapes.extraLarge,
            MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(Modifier.padding(horizontal = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                ActionButton(R.drawable.ic_tune, R.string.voice, onClick = onVoice)
                ActionButton(R.drawable.ic_fast_rewind, R.string.previous_sentence) { speaker.skip(isForward = false) }
                FilledIconButton({ if (speaker.isPlaying) speaker.pause() else speaker.resume() }, Modifier.size(48.dp)) {
                    if (speaker.isPlaying && speaker.isLoading) {
                        CircularProgressIndicator(Modifier.size(24.dp), LocalContentColor.current, 3.dp)
                    } else if (speaker.isPlaying) {
                        Icon(painterResource(R.drawable.ic_pause), stringResource(R.string.pause))
                    } else {
                        Icon(painterResource(R.drawable.ic_play_arrow), stringResource(R.string.play))
                    }
                }
                ActionButton(R.drawable.ic_fast_forward, R.string.next_sentence) { speaker.skip(isForward = true) }
                SleepButton(speaker)
                ActionButton(R.drawable.ic_close, R.string.stop_listening, onClick = speaker::stop)
            }
        }
    }
}

@Composable
private fun SleepButton(speaker: BookSpeaker) = Box {
    var isOpen by remember { mutableStateOf(false) }
    val icon = @Composable { Icon(painterResource(R.drawable.ic_bedtime), stringResource(R.string.sleep_timer)) }
    if (speaker.sleepTimer == null) IconButton({ isOpen = true }, content = icon) else FilledTonalIconButton({ isOpen = true }, content = icon)
    Menu(isOpen, { isOpen = false }) {
        val options = listOf(null) + SLEEP_MINUTES.map { SleepTimer.Minutes(it) } + SleepTimer.Chapter
        for (option in options) {
            val label = when (option) {
                null -> stringResource(R.string.sleep_timer_off)
                is SleepTimer.Minutes -> stringResource(R.string.minutes, option.count)
                SleepTimer.Chapter -> stringResource(R.string.end_of_chapter)
            }
            DropdownMenuItem(
                { Text(label) },
                {
                    speaker.sleepAfter(option)
                    isOpen = false
                },
                trailingIcon = if (option == speaker.sleepTimer) ({ Icon(painterResource(R.drawable.ic_check), null) }) else null,
            )
        }
    }
}

/** To choose who reads the book, and how. [onListen] is called after starting, instead of [onClose]. */
@Composable
fun VoiceSheet(reader: ReaderViewModel, book: Book, onClose: () -> Unit, onListen: () -> Unit) = Sheet(onClose) {
    val speaker = reader.speaker
    val language = reader.spokenLanguage
    Text(stringResource(R.string.listen_to_book), style = MaterialTheme.typography.titleLarge)
    if (speaker.hasFailed) Text(stringResource(R.string.voice_failed), color = MaterialTheme.colorScheme.error)
    if (!reader.isSpoken && reader.voices.voiceOf(language) != null) {
        Button({
            reader.listenFromHere()
            onListen()
        }) { Text(stringResource(R.string.listen)) }
    }
    SpeedChips(reader.settings)
    Label(R.string.book_language)
    Chips(listOf("") + VOICE_LANGUAGES, book.spokenLanguage, reader::chooseSpokenLanguage) { code ->
        if (code.isEmpty()) stringResource(R.string.own_language) else languageName(code)
    }
    if (language in VOICE_LANGUAGES) VoiceList(language) else Text(stringResource(R.string.no_voices_in_language))
}
