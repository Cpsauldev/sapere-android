package com.cpsauldev.sapere.library

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.TRASH_DAYS
import com.cpsauldev.sapere.Trashed
import com.cpsauldev.sapere.editor.ActionButton

/** What is deleted forever once the person confirms it. [note] is null for everything. */
private data class Deletion(val note: Trashed?)

/** The deleted notes, which can still be restored. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TrashScreen(library: LibraryViewModel, onClose: () -> Unit) {
    val trashed = library.trashed.orEmpty()
    var deletion by remember { mutableStateOf<Deletion?>(null) }
    BackHandler(onBack = onClose)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.trash)) },
                navigationIcon = { ActionButton(R.drawable.ic_arrow_back, R.string.back, onClick = onClose) },
                actions = {
                    if (trashed.isNotEmpty()) {
                        TextButton({ deletion = Deletion(null) }) { Text(stringResource(R.string.empty_trash)) }
                    }
                },
            )
        },
        snackbarHost = { Messages(library) },
    ) { padding ->
        if (trashed.isEmpty()) Empty(R.string.trash_is_empty, Modifier.padding(padding))
        LazyColumn(
            contentPadding = PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            if (trashed.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.trash_days, TRASH_DAYS),
                        Modifier.padding(16.dp, 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            itemsIndexed(trashed, key = { _, note -> note.deletedAt }) { index, note ->
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(index, trashed.size),
                    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    supportingContent = {
                        val time = DateUtils.getRelativeTimeSpanString(note.deletedAt)
                        val folder = note.path.substringBeforeLast('/', "")
                        Text(if (folder.isEmpty()) "$time" else "$folder · $time")
                    },
                    trailingContent = {
                        Row {
                            ActionButton(R.drawable.ic_restore_from_trash, R.string.restore) { library.restore(note) }
                            ActionButton(R.drawable.ic_delete_forever, R.string.delete_forever) { deletion = Deletion(note) }
                        }
                    },
                ) { Text(note.file.nameWithoutExtension) }
            }
        }
    }
    deletion?.let { (note) ->
        AlertDialog(
            onDismissRequest = { deletion = null },
            title = {
                val name = note?.file?.nameWithoutExtension
                Text(if (name == null) stringResource(R.string.empty_trash_question) else stringResource(R.string.delete_note, name))
            },
            text = { Text(stringResource(R.string.cannot_be_undone)) },
            confirmButton = {
                TextButton({
                    deletion = null
                    if (note == null) library.emptyTrash() else library.deleteForever(note)
                }) { Text(stringResource(R.string.delete_forever)) }
            },
            dismissButton = { TextButton({ deletion = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
