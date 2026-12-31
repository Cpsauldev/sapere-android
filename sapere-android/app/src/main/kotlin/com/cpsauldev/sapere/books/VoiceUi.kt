package com.cpsauldev.sapere.books

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.ai.Sheet
import com.cpsauldev.sapere.currentLanguage
import com.cpsauldev.sapere.editor.ActionButton
import java.text.NumberFormat
import java.util.Locale

/** All the voices, to add and delete them. It starts with the ones of [first]. */
@Composable
fun VoicesSheet(first: String? = null, onClose: () -> Unit) = Sheet(onClose) {
    val shown = first ?: currentLanguage(LocalResources.current).substringBefore('-')
    var language by rememberSaveable { mutableStateOf(shown.takeIf { it in VOICE_LANGUAGES } ?: VOICE_LANGUAGES.first()) }
    Text(stringResource(R.string.voices), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.voices_details))
    SpeedChips(Settings.of(LocalContext.current))
    Label(R.string.language)
    Chips(VOICE_LANGUAGES, language, { language = it }) { languageName(it) }
    VoiceList(language)
}

@Composable
internal fun languageName(code: String): String {
    val shown = Locale.forLanguageTag(currentLanguage(LocalResources.current))
    return Locale.forLanguageTag(code).getDisplayLanguage(shown).replaceFirstChar { it.titlecase(shown) }
}

@Composable
internal fun SpeedChips(settings: Settings) {
    Label(R.string.speed)
    Chips(VOICE_SPEEDS, settings.bookVoiceSpeed, {
        settings.bookVoiceSpeed = it
        BookSpeaker.current?.speedChanged()
    }) { speedName(it) }
}

internal fun speedName(speed: Float) = "${NumberFormat.getInstance().format(speed)}×"

/** The voices of a language, to try them, download them, and choose one. With [isOnlyToChoose], only the ones that are here. */
@Composable
internal fun VoiceList(language: String, isOnlyToChoose: Boolean = false) {
    val context = LocalContext.current
    val voices = Voices.of(context)
    val sample = remember { VoiceSample(context) }
    DisposableEffect(sample) { onDispose(sample::stop) }
    val chosen = voices.voiceOf(language)?.second
    val shown = Locale.forLanguageTag(currentLanguage(LocalResources.current))
    val all = voices.downloads.filter { it.model.language == language && (it.isInstalled || !isOnlyToChoose) }
    for ((region, downloads) in all.groupBy { it.voice.region.takeIf { !isOnlyToChoose } }) {
        if (region != null) {
            Text(Locale.Builder().setRegion(region).build().getDisplayCountry(shown), style = MaterialTheme.typography.titleMedium)
        }
        Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(vertical = 4.dp)) {
                for (download in downloads) VoiceLine(download, download.voice == chosen, voices, sample, isOnlyToChoose)
            }
        }
    }
}

@Composable
private fun VoiceLine(download: VoiceDownload, isChosen: Boolean, voices: Voices, sample: VoiceSample, isOnlyToChoose: Boolean) {
    val voice = download.voice
    val progress = download.progress
    // One that isn't here can only be tried
    val select = Modifier.selectable(isChosen, role = if (download.isInstalled) Role.RadioButton else Role.Button) {
        if (download.isInstalled && !isChosen) voices.choose(download)
        if (BookSpeaker.current?.isPlaying != true) sample.play(voice)
    }
    Row(select.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        if (download.isInstalled) RadioButton(isChosen, onClick = null, Modifier.padding(end = 8.dp))
        Column(Modifier.weight(1f)) {
            Text(voice.name, style = MaterialTheme.typography.bodyLarge)
            val size = download.missingSize.takeIf { it > 0 && !download.isInstalled }?.let { Formatter.formatShortFileSize(LocalContext.current, it) }
            val details = listOfNotNull(progress?.let { percent(it) }, size).joinToString(" · ")
            if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (progress != null) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().padding(vertical = 4.dp))
            if (download.hasFailed) {
                Text(stringResource(R.string.dictionary_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        if (sample.playing == voice) {
            ActionButton(R.drawable.ic_stop, R.string.stop_sample, onClick = sample::stop)
        } else {
            ActionButton(R.drawable.ic_play_arrow, R.string.play_sample) { sample.play(voice) }
        }
        if (!isOnlyToChoose) when {
            progress != null -> ActionButton(R.drawable.ic_close, R.string.cancel, onClick = download::cancel)
            download.isInstalled -> ActionButton(R.drawable.ic_delete, R.string.delete) {
                if (isChosen) BookSpeaker.current?.takeIf { it.model == download.model }?.stop()
                download.delete()
            }
            else -> ActionButton(R.drawable.ic_download, R.string.download, onClick = download::install)
        }
    }
}
