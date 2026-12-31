package com.cpsauldev.sapere.editor

import android.Manifest.permission.RECORD_AUDIO
import android.content.pm.PackageManager
import android.os.SystemClock
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.CompactSlider
import com.cpsauldev.sapere.Menu
import com.cpsauldev.sapere.NameDialog
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.core.Recording
import kotlinx.coroutines.delay

private const val SECOND = 1000L

/** Starts to record once the person allows it. Null on a device without a microphone. */
@Composable
fun rememberRecordAction(editor: EditorViewModel): (() -> Unit)? {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(RequestPermission()) { isAllowed ->
        if (isAllowed) editor.startRecording(context) else editor.problem = Problem.Microphone
    }
    val hasMicrophone = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) }
    if (!hasMicrophone) return null
    return {
        val isAllowed = context.checkSelfPermission(RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (isAllowed) editor.startRecording(context) else ask.launch(RECORD_AUDIO)
    }
}

/** Every recording of the note, to listen to it or to go to its page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioSheet(editor: EditorViewModel, isReadOnly: Boolean, isEink: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val pickAudio = rememberLauncherForActivityResult(OpenDocument()) { audio ->
        if (audio != null) editor.addAudio(context, audio)
    }
    val record = rememberRecordAction(editor)
    ModalBottomSheet(onClose) {
        LazyColumn(contentPadding = PaddingValues(24.dp, 0.dp, 24.dp, 24.dp)) {
            item { Text(stringResource(R.string.audio_notes), style = MaterialTheme.typography.titleLarge) }
            if (editor.recordings.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.no_audio_notes),
                        Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            items(editor.recordings, key = Recording::asset) {
                RecordingItem(editor, it, isReadOnly, isEink) { page ->
                    editor.pageToShow = page
                    onClose()
                }
            }
            if (!isReadOnly && !editor.isRecording) {
                item {
                    FlowRow(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                        if (record != null) {
                            Button({
                                record()
                                onClose()
                            }) { ButtonContent(R.drawable.ic_mic, R.string.record_audio) }
                        }
                        FilledTonalButton({ pickAudio.launch(arrayOf("audio/*")) }) {
                            ButtonContent(R.drawable.ic_add, R.string.add_audio_file)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ButtonContent(@DrawableRes icon: Int, @StringRes label: Int) {
    Icon(painterResource(icon), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    Text(stringResource(label))
}

@Composable
private fun RecordingItem(
    editor: EditorViewModel,
    recording: Recording,
    isReadOnly: Boolean,
    isEink: Boolean,
    onPage: (Int) -> Unit,
) {
    val player = editor.player
    val isCurrent = player.asset == recording.asset
    val isPlaying = isCurrent && player.isPlaying
    val title = titleOf(recording)
    var isMenuOpen by remember { mutableStateOf(false) }
    var isNaming by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }

    if (isNaming) {
        NameDialog(R.string.rename, title, onDismiss = { isNaming = false }) {
            isNaming = false
            editor.renameRecording(recording, it.trim())
        }
    }
    if (isDeleting) {
        AlertDialog(
            onDismissRequest = { isDeleting = false },
            title = { Text(stringResource(R.string.delete_note, title)) },
            text = { Text(stringResource(R.string.cannot_be_undone)) },
            confirmButton = {
                TextButton({
                    isDeleting = false
                    editor.deleteRecording(recording)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton({ isDeleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    Column(Modifier.padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // It would record itself
            FilledTonalIconButton(
                { if (isPlaying) player.pause() else editor.play(recording) },
                enabled = !editor.isRecording,
            ) {
                val icon = if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow
                Icon(painterResource(icon), stringResource(if (isPlaying) R.string.pause else R.string.play))
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                val page = recording.page?.let { stringResource(R.string.page_number, it + 1) }
                Text(
                    listOfNotNull(timeOf(recording.duration), page).joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Box {
                if (recording.page != null || !isReadOnly) {
                    ActionButton(R.drawable.ic_more_vert, R.string.more) { isMenuOpen = true }
                }
                Menu(isMenuOpen, { isMenuOpen = false }) {
                    if (recording.page != null) MenuItem(R.drawable.ic_auto_stories, R.string.go_to_page) {
                        isMenuOpen = false
                        onPage(recording.page)
                    }
                    if (!isReadOnly) {
                        MenuItem(R.drawable.ic_edit, R.string.rename) {
                            isMenuOpen = false
                            isNaming = true
                        }
                        MenuItem(R.drawable.ic_delete, R.string.delete) {
                            isMenuOpen = false
                            isDeleting = true
                        }
                    }
                }
            }
        }
        if (isCurrent) Position(player, recording, isEink)
    }
}

@Composable
private fun Position(player: AudioPlayer, recording: Recording, isEink: Boolean) {
    // On electronic ink each change flickers, so there it only moves when the person does something
    LaunchedEffect(player.isPlaying) {
        while (player.isPlaying && !isEink) {
            player.update()
            delay(SECOND / 2)
        }
    }
    /** Where the person is dragging it to. */
    var target by remember { mutableStateOf<Float?>(null) }
    val end = recording.duration.coerceAtLeast(1).toFloat()
    val position = (target ?: player.position.toFloat()).coerceAtMost(end)
    Row(verticalAlignment = Alignment.CenterVertically) {
        CompactSlider(position, { target = it }, 0f..end, Modifier.weight(1f)) {
            target?.let { player.seek(it.toLong()) }
            target = null
        }
        if (!isEink || !player.isPlaying) {
            Text(timeOf(position.toLong()), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Over the pages: stops what is being recorded, or shows the recordings if this page has any. */
@Composable
fun AudioChip(editor: EditorViewModel, isEink: Boolean, onOpen: () -> Unit, modifier: Modifier) {
    val since = editor.recordingSince
    val count = editor.recordings.count { it.page == editor.currentPage }
    val isPlaying = editor.player.isPlaying
    if (since == null && count == 0 && !isPlaying) return
    AssistChip(
        onClick = { if (since == null) onOpen() else editor.finishRecording() },
        label = {
            when {
                since != null && isEink -> Text(stringResource(R.string.recording))
                since != null -> Text("${stringResource(R.string.recording)} ${timeOf(elapsed(since))}")
                isPlaying -> Text(stringResource(R.string.playing))
                else -> Text("$count")
            }
        },
        modifier = modifier,
        leadingIcon = {
            val size = Modifier.size(AssistChipDefaults.IconSize)
            if (since != null) {
                Icon(painterResource(R.drawable.ic_stop), stringResource(R.string.stop_recording), size)
            } else {
                Icon(painterResource(R.drawable.ic_graphic_eq), stringResource(R.string.audio_notes), size)
            }
        },
        colors = if (since == null) {
            AssistChipDefaults.assistChipColors(MaterialTheme.colorScheme.surfaceContainerHigh)
        } else {
            AssistChipDefaults.assistChipColors(
                MaterialTheme.colorScheme.errorContainer,
                MaterialTheme.colorScheme.onErrorContainer,
                MaterialTheme.colorScheme.onErrorContainer,
            )
        },
    )
}

/** The milliseconds since a moment of [SystemClock.elapsedRealtime], each second. */
@Composable
private fun elapsed(since: Long): Long {
    var elapsed by remember(since) { mutableLongStateOf(0) }
    LaunchedEffect(since) {
        while (true) {
            elapsed = SystemClock.elapsedRealtime() - since
            delay(SECOND - elapsed % SECOND)
        }
    }
    return elapsed
}

/** Android stops the microphone when the screen turns off. */
@Composable
fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/** The day and the time if it doesn't have a name. */
@Composable
private fun titleOf(recording: Recording): String = recording.name.ifEmpty {
    DateUtils.formatDateTime(
        LocalContext.current,
        recording.date,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
    )
}

private fun timeOf(milliseconds: Long): String = DateUtils.formatElapsedTime(milliseconds / SECOND)
