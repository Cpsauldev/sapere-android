package com.cpsauldev.sapere.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.Menu
import com.cpsauldev.sapere.NameDialog
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.core.Heading
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.readText

private const val MAX_SUGGESTION = 80

/** The titles of the pages, to go to them. */
@Composable
fun ContentsList(editor: EditorViewModel, note: Note, onOpen: (page: Int) -> Unit) {
    val headings = editor.headings
    /** Where the page on screen is. */
    val current = headings.indexOfLast { it.page <= editor.currentPage }
    val hasTopic = headings.any { !it.isPart }
    var isNaming by rememberSaveable { mutableStateOf(false) }
    if (isNaming) HeadingDialog(editor, note, editor.currentPage) { isNaming = false }

    LazyColumn(
        Modifier.fillMaxWidth(),
        // The one before it is visible too
        rememberLazyListState((current - 1).coerceAtLeast(0)),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
    ) {
        if (headings.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.no_headings),
                    Modifier.padding(16.dp, 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        items(headings, key = Heading::page) {
            HeadingItem(editor, note, it, isInside = it.isPart && hasTopic, isCurrent = it == headings.getOrNull(current)) {
                onOpen(it.page)
            }
        }
        if (!note.isReadOnly && headings.none { it.page == editor.currentPage }) {
            item {
                Button({ isNaming = true }, Modifier.padding(16.dp, 12.dp)) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.add_this_page))
                }
            }
        }
    }
}

@Composable
private fun HeadingItem(
    editor: EditorViewModel,
    note: Note,
    heading: Heading,
    isInside: Boolean,
    isCurrent: Boolean,
    onOpen: () -> Unit,
) {
    var isMenuOpen by remember { mutableStateOf(false) }
    var isNaming by rememberSaveable { mutableStateOf(false) }
    if (isNaming) HeadingDialog(editor, note, heading.page) { isNaming = false }
    Row(
        Modifier
            .fillMaxWidth()
            .semantics { selected = isCurrent }
            .clickable(onClickLabel = stringResource(R.string.go_to_page), onClick = onOpen)
            .heightIn(min = 48.dp)
            .padding(start = if (isInside) 40.dp else 16.dp, end = if (note.isReadOnly) 16.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Also bold, because electronic ink may not have colors
        val color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        val weight = if (isCurrent) FontWeight.Bold else null
        Text(
            heading.title,
            Modifier.weight(1f).padding(vertical = 8.dp),
            color = color,
            fontWeight = weight,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            style = if (isInside) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
        )
        Text(
            "${heading.page + 1}",
            Modifier.padding(start = 16.dp),
            color = color,
            fontWeight = weight,
            style = MaterialTheme.typography.bodyLarge,
        )
        if (note.isReadOnly) return@Row
        Box {
            ActionButton(R.drawable.ic_more_vert, R.string.more) { isMenuOpen = true }
            Menu(isMenuOpen, { isMenuOpen = false }) {
                MenuItem(R.drawable.ic_edit, R.string.contents_title) {
                    isMenuOpen = false
                    isNaming = true
                }
                MenuItem(R.drawable.ic_delete, R.string.remove_from_contents) {
                    isMenuOpen = false
                    editor.removeHeading(heading.page)
                }
            }
        }
    }
}

/** Asks for the title of a page. */
@Composable
fun HeadingDialog(editor: EditorViewModel, note: Note, page: Int, onClose: () -> Unit) {
    val heading = editor.headings.find { it.page == page }
    val hasTopicBefore = editor.headings.any { it.page < page && !it.isPart }
    var isPart by rememberSaveable { mutableStateOf(heading?.isPart == true) }
    val initial = remember { heading?.title ?: firstLine(note, page) }
    NameDialog(
        R.string.contents_title,
        initial,
        onDismiss = onClose,
        options = {
            if (hasTopicBefore) {
                Row(
                    Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .toggleable(isPart, role = Role.Checkbox) { isPart = it }
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(isPart, onCheckedChange = null)
                    Text(stringResource(R.string.part_of_topic), Modifier.padding(start = 12.dp))
                }
            }
        },
    ) {
        onClose()
        editor.setHeading(Heading(page, it.trim(), isPart && hasTopicBefore))
    }
}

/** What is typed at the top of a page is often its title. */
private fun firstLine(note: Note, page: Int): String {
    val lines = note.text(page)?.let(::readText).orEmpty()
    return lines.map { line -> line.runs.joinToString("") { it.text }.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty().take(MAX_SUGGESTION)
}
