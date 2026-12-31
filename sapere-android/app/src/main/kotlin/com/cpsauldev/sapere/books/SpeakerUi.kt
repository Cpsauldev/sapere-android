package com.cpsauldev.sapere.books

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.Menu
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.ai.Sheet
import com.cpsauldev.sapere.editor.ActionButton

/** The pages leave this room for the player. */
val PLAYER_HEIGHT = 56.dp

private val SLEEP_MINUTES = listOf(15, 30, 60)

/** The controls of the voice, under the page. */
@Composable
fun Player(reader: ReaderViewModel, modifier: Modifier, onVoice: () -> Unit) = Surface(
    modifier.padding(horizontal = 4.dp, vertical = 4.dp).height(PLAYER_HEIGHT - 8.dp),
    CircleShape,
    MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    val speaker = reader.speaker
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        ActionButton(R.drawable.ic_fast_rewind, R.string.previous_sentence) { reader.skip(isForward = false) }
        FilledIconButton(reader::playOrPause, Modifier.size(40.dp)) {
            if (speaker.isPlaying && speaker.isLoading) {
                CircularProgressIndicator(Modifier.size(20.dp), LocalContentColor.current, 3.dp)
            } else if (speaker.isPlaying) {
                Icon(painterResource(R.drawable.ic_pause), stringResource(R.string.pause))
            } else {
                Icon(painterResource(R.drawable.ic_play_arrow), stringResource(R.string.play))
            }
        }
        ActionButton(R.drawable.ic_fast_forward, R.string.next_sentence) { reader.skip(isForward = true) }
        SpeedButton(reader.settings)
        ActionButton(R.drawable.ic_read_page, R.string.read_this_page, onClick = reader::listenFromHere)
        VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp))
        MoreButton(reader, onVoice)
    }
}

@Composable
private fun SpeedButton(settings: Settings) = Box {
    var isOpen by remember { mutableStateOf(false) }
    val label = stringResource(R.string.speed)
    IconButton({ isOpen = true }, Modifier.semantics { contentDescription = label }) {
        Text(speedName(settings.bookVoiceSpeed), style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
    Menu(isOpen, { isOpen = false }) {
        for (speed in VOICE_SPEEDS) {
            Option(speedName(speed), speed == settings.bookVoiceSpeed) {
                settings.bookVoiceSpeed = speed
                BookSpeaker.current?.speedChanged()
                isOpen = false
            }
        }
    }
}

/** What isn't needed so often. */
@Composable
private fun MoreButton(reader: ReaderViewModel, onVoice: () -> Unit) = Box {
    val speaker = reader.speaker
    var isOpen by remember { mutableStateOf(false) }
    var showsTimer by remember { mutableStateOf(false) }
    ActionButton(R.drawable.ic_more_vert, R.string.more) {
        showsTimer = false
        isOpen = true
    }
    Menu(isOpen, { isOpen = false }) {
        if (showsTimer) {
            for (option in listOf(null) + SLEEP_MINUTES.map { SleepTimer.Minutes(it) } + SleepTimer.Chapter) {
                Option(timerName(option), option == speaker.sleepTimer) {
                    speaker.sleepAfter(option)
                    isOpen = false
                }
            }
            return@Menu
        }
        Action(R.drawable.ic_headphones, R.string.voice, reader.voices.voiceOf(reader.spokenLanguage)?.second?.name.orEmpty()) {
            isOpen = false
            onVoice()
        }
        Action(R.drawable.ic_bedtime, R.string.sleep_timer, timerName(speaker.sleepTimer)) { showsTimer = true }
        HorizontalDivider()
        Action(R.drawable.ic_close, R.string.stop_listening) {
            isOpen = false
            speaker.stop()
        }
    }
}

@Composable
private fun timerName(timer: SleepTimer?) = when (timer) {
    null -> stringResource(R.string.sleep_timer_off)
    is SleepTimer.Minutes -> stringResource(R.string.minutes, timer.count)
    SleepTimer.Chapter -> stringResource(R.string.end_of_chapter)
}

@Composable
private fun Option(name: String, isChosen: Boolean, onClick: () -> Unit) = DropdownMenuItem(
    { Text(name) },
    onClick,
    trailingIcon = if (isChosen) ({ Icon(painterResource(R.drawable.ic_check), null) }) else null,
)

@Composable
private fun Action(icon: Int, label: Int, now: String = "", onClick: () -> Unit) = DropdownMenuItem(
    { Text(stringResource(label)) },
    onClick,
    leadingIcon = { Icon(painterResource(icon), null) },
    trailingIcon = if (now.isEmpty()) null else ({ Text(now) }),
)

/** To choose who reads the book, among the voices that are here. [onListen] is called after starting, instead of [onClose]. */
@Composable
fun VoiceSheet(reader: ReaderViewModel, book: Book, onMore: () -> Unit, onClose: () -> Unit, onListen: () -> Unit) = Sheet(onClose) {
    val language = reader.spokenLanguage
    val isKnown = language in VOICE_LANGUAGES
    var showsLanguages by rememberSaveable { mutableStateOf(false) }
    Column {
        Text(stringResource(R.string.voice), style = MaterialTheme.typography.titleLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(languageName(language), Modifier.weight(1f), MaterialTheme.colorScheme.onSurfaceVariant)
            if (isKnown) TextButton({ showsLanguages = !showsLanguages }) { Text(stringResource(R.string.change_language)) }
        }
    }
    if (reader.speaker.hasFailed) Text(stringResource(R.string.voice_failed), color = MaterialTheme.colorScheme.error)
    if (!isKnown) Text(stringResource(R.string.no_voices_in_language))
    // The book may not tell the right one
    if (showsLanguages || !isKnown) {
        Chips(listOf("") + VOICE_LANGUAGES, book.spokenLanguage, reader::chooseSpokenLanguage) { code ->
            if (code.isEmpty()) stringResource(R.string.own_language) else languageName(code)
        }
    }
    if (!reader.isSpoken && reader.hasVoice) {
        Button({
            reader.listenFromHere()
            onListen()
        }) { Text(stringResource(R.string.listen)) }
    }
    if (isKnown) {
        VoiceList(language, isOnlyToChoose = true)
        Surface(onMore, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_add), null)
                Text(stringResource(R.string.add_voices), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
