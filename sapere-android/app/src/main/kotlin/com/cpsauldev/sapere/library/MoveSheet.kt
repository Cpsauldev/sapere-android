package com.cpsauldev.sapere.library

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.R
import java.io.File

/** Asks for the folder to move the selected notes and folders to. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveSheet(library: LibraryViewModel, onClose: () -> Unit) {
    val store = library.store
    val folders by produceState(emptyList<File>()) { value = store.change { folders() } }
    ModalBottomSheet(onClose) {
        Text(
            stringResource(R.string.move_to),
            Modifier.padding(horizontal = 24.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        LazyColumn(contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 24.dp)) {
            items(folders) { folder ->
                // A folder can't be inside itself, and nothing changes if all of them are there already
                val isPossible = library.selected.none { folder.startsWith(it) } &&
                    library.selected.any { it.parentFile != folder }
                val depth = if (folder == store.root) 0 else store.pathOf(folder).count { it == '/' } + 1
                TextButton(
                    onClick = {
                        library.moveSelected(folder)
                        onClose()
                    },
                    modifier = Modifier.padding(start = 24.dp * depth),
                    enabled = isPossible,
                ) {
                    Icon(painterResource(R.drawable.ic_folder), contentDescription = null)
                    Text(
                        if (folder == store.root) stringResource(R.string.first_folder) else folder.name,
                        Modifier.padding(start = 12.dp),
                    )
                }
            }
        }
    }
}
