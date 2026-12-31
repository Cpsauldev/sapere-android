package com.cpsauldev.sapere.books

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.ai.Sheet
import com.cpsauldev.sapere.core.PagePainter
import com.cpsauldev.sapere.editor.ActionButton

@Composable
internal fun Label(@StringRes text: Int) = Text(stringResource(text), style = MaterialTheme.typography.labelLarge)

/** How the text looks. */
@Composable
fun LookSheet(settings: Settings, onClose: () -> Unit) = Sheet(onClose) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(stringResource(R.string.text_size), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        fun resize(step: Float) {
            settings.bookTextSize = (settings.bookTextSize + step).coerceIn(TEXT_SIZES)
        }
        ActionButton(R.drawable.ic_text_smaller, R.string.smaller, settings.bookTextSize > TEXT_SIZES.start) { resize(-TEXT_SIZE_STEP) }
        Text(percent(settings.bookTextSize), style = MaterialTheme.typography.titleMedium)
        ActionButton(R.drawable.ic_text_larger, R.string.larger, settings.bookTextSize < TEXT_SIZES.endInclusive) { resize(TEXT_SIZE_STEP) }
    }
    Label(R.string.theme)
    Chips(BookTheme.entries.filter { !settings.isEink || it != BookTheme.Sepia }, settings.bookTheme, { settings.bookTheme = it }) {
        stringResource(it.label)
    }
    Label(R.string.font)
    Chips(BookFont.entries, settings.bookFont, { settings.bookFont = it }) { stringResource(it.label) }
    Label(R.string.line_height)
    Chips(LINE_HEIGHTS, settings.bookLineHeight, { settings.bookLineHeight = it }) {
        if (it == 0f) stringResource(R.string.original) else "%.1f".format(it)
    }
    Label(R.string.margins)
    Chips(MARGINS, settings.bookMargins, { settings.bookMargins = it }) {
        stringResource(listOf(R.string.margins_narrow, R.string.margins_normal, R.string.margins_wide)[MARGINS.indexOf(it)])
    }
    Row(
        Modifier.fillMaxWidth().clickable { settings.bookJustifies = !settings.bookJustifies },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.justify), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Switch(settings.bookJustifies, onCheckedChange = null)
    }
}

@Composable
internal fun <T> Chips(options: List<T>, selected: T, onSelect: (T) -> Unit, label: @Composable (T) -> String) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in options) FilterChip(option == selected, { onSelect(option) }, { Text(label(option)) })
    }

/** With a list, which can be long. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ListSheet(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(24.dp, 0.dp), Arrangement.spacedBy(12.dp), content = content)
    }

private enum class ContentsTab(@StringRes val label: Int) {
    Chapters(R.string.contents), Highlights(R.string.highlights), Bookmarks(R.string.bookmarks)
}

/** Where to go in the book. [onClose] is also called after going there. */
@Composable
fun ContentsSheet(reader: ReaderViewModel, book: Book, onClose: () -> Unit) = ListSheet(onClose) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(ContentsTab.Chapters) }
    Chips(ContentsTab.entries, tab, { tab = it }) { stringResource(it.label) }

    fun go(place: String) {
        readLocator(place)?.let(reader::go)
        onClose()
    }
    when (tab) {
        ContentsTab.Chapters -> {
            if (reader.chapters.isEmpty()) Nothing(R.string.no_contents)
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(reader.chapters) { chapter ->
                    Entry(start = 16.dp * chapter.depth, onClick = {
                        reader.go(chapter)
                        onClose()
                    }) { Text(chapter.link.title ?: chapter.link.href.toString(), style = MaterialTheme.typography.bodyLarge) }
                }
            }
        }
        ContentsTab.Highlights -> {
            if (book.annotations.isEmpty()) return@ListSheet Nothing(R.string.no_highlights)
            TextButton({ shareText(context, highlightsAsText(book)) }) { Text(stringResource(R.string.share)) }
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(book.annotations, key = { it.id }) { annotation ->
                    Entry(onClick = { go(annotation.place) }, action = {
                        if (annotation.hasDrawing) {
                            ActionButton(R.drawable.ic_stylus, R.string.handwritten_note) {
                                onClose()
                                reader.draw(annotation)
                            }
                        }
                        ActionButton(R.drawable.ic_edit_note, R.string.note) {
                            onClose()
                            reader.openAnnotation = annotation.id
                        }
                    }) {
                        Quote(annotation, reader.settings, maxLines = 4)
                        if (annotation.note.isNotEmpty()) Text(annotation.note, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Where(annotation.chapter, annotation.progress)
                    }
                }
            }
        }
        ContentsTab.Bookmarks -> {
            if (book.bookmarks.isEmpty()) return@ListSheet Nothing(R.string.no_bookmarks)
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(book.bookmarks) { bookmark ->
                    Entry(onClick = { go(bookmark.place) }, action = {
                        ActionButton(R.drawable.ic_delete, R.string.delete) { reader.delete(bookmark) }
                    }) { Where(bookmark.chapter, bookmark.progress) }
                }
            }
        }
    }
}

@Composable
private fun Nothing(@StringRes text: Int) =
    Text(stringResource(text), Modifier.padding(bottom = 32.dp), style = MaterialTheme.typography.bodyLarge)

@Composable
private fun Entry(
    start: Dp = 0.dp, onClick: () -> Unit, action: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = start), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(vertical = 12.dp), Arrangement.spacedBy(4.dp), content = content)
    action()
}

@Composable
private fun Where(chapter: String, progress: Float) = Text(
    listOf(chapter, percent(progress)).filter { it.isNotEmpty() }.joinToString(" · "),
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** What was highlighted, in its color. */
@Composable
private fun Quote(annotation: Annotation, settings: Settings, maxLines: Int = Int.MAX_VALUE) {
    val color = if (settings.prefersGray) PagePainter.grayHighlight(annotation.color) else annotation.color
    val style = if (annotation.isUnderline) {
        SpanStyle(textDecoration = TextDecoration.Underline)
    } else {
        SpanStyle(background = Color(color))
    }
    Text(
        buildAnnotatedString { withStyle(style) { append(annotation.quote) } },
        style = MaterialTheme.typography.bodyLarge, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    )
}

/** The highlights and notes of a book, for other apps. */
internal fun highlightsAsText(book: Book) = buildString {
    append(book.title)
    if (book.author.isNotEmpty()) append(" · ").append(book.author)
    var chapter = ""
    for (annotation in book.annotations) {
        if (annotation.chapter != chapter) {
            chapter = annotation.chapter
            append("\n\n").append(chapter)
        }
        append("\n\n“").append(annotation.quote).append('”')
        if (annotation.note.isNotEmpty()) append('\n').append(annotation.note)
    }
}

/** A highlight and its note, which is saved when the sheet closes. */
@Composable
fun AnnotationSheet(reader: ReaderViewModel, annotation: Annotation, onClose: () -> Unit) {
    val context = LocalContext.current
    var note by rememberSaveable(annotation.id) { mutableStateOf(annotation.note) }
    fun save() = reader.change(annotation.id) { it.copy(note = note.trim()) }
    Sheet({
        save()
        onClose()
    }) {
        Quote(annotation, reader.settings, maxLines = 6)
        FlowRow(verticalArrangement = Arrangement.Center) {
            HighlightColors(reader.settings, annotation.color.takeIf { !annotation.isUnderline }) { color ->
                reader.settings.bookHighlight = color
                reader.change(annotation.id) { it.copy(color = color, isUnderline = false) }
            }
            ActionButton(R.drawable.ic_format_underlined, R.string.underline) {
                reader.change(annotation.id) { it.copy(isUnderline = true) }
            }
        }
        OutlinedTextField(
            note,
            { note = it },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.note)) },
            minLines = 2,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
        )
        FlowRow {
            ActionButton(R.drawable.ic_stylus, R.string.handwritten_note) {
                save()
                onClose()
                reader.draw(annotation)
            }
            ActionButton(R.drawable.ic_dictionary, R.string.dictionary) {
                save()
                onClose()
                reader.wordToLookUp = annotation.quote
            }
            ActionButton(R.drawable.ic_content_copy, R.string.copy) { copy(context, annotation.quote) }
            ActionButton(R.drawable.ic_ios_share, R.string.share) { shareText(context, "“${annotation.quote}”\n${reader.book?.title.orEmpty()}") }
            ActionButton(R.drawable.ic_delete, R.string.delete) {
                onClose()
                reader.delete(annotation)
            }
        }
    }
}

@Composable
fun SearchSheet(reader: ReaderViewModel, onClose: () -> Unit) = ListSheet(onClose) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focus) { if (reader.results == null) focus.requestFocus() }
    OutlinedTextField(
        text,
        { text = it },
        Modifier.fillMaxWidth().focusRequester(focus),
        label = { Text(stringResource(R.string.search_book)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            keyboard?.hide()
            reader.search(text)
        }),
    )
    val results = reader.results
    if (results != null && results.isEmpty() && !reader.isSearching) Nothing(R.string.no_results)
    LazyColumn(Modifier.weight(1f, fill = false)) {
        items(results.orEmpty()) { result ->
            Entry(onClick = {
                reader.showResult(result)
                onClose()
            }) {
                Text(
                    buildAnnotatedString {
                        append(result.text.before.orEmpty().takeLast(60).replace('\n', ' '))
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(result.text.highlight.orEmpty()) }
                        append(result.text.after.orEmpty().take(80).replace('\n', ' '))
                    },
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Where(result.title.orEmpty(), reader.progressOf(result))
            }
        }
    }
}
