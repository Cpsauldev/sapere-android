package com.cpsauldev.sapere.books

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cpsauldev.sapere.NameDialog
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Working
import com.cpsauldev.sapere.ai.Sheet
import com.cpsauldev.sapere.displayName
import com.cpsauldev.sapere.editor.ActionButton
import com.cpsauldev.sapere.inGrays
import com.cpsauldev.sapere.isWide
import com.cpsauldev.sapere.library.Empty
import com.cpsauldev.sapere.library.LocalSections
import com.cpsauldev.sapere.library.SectionTitle
import com.cpsauldev.sapere.library.selectable
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val COVER_RATIO = 0.68f
private val MIN_BOOK_WIDTH = 120.dp

/** Which books are on the screen. A shelf has its name after this. */
private const val ALL = "all"
private const val READING = "reading"
private const val FINISHED_BOOKS = "finished"
private const val SHELF = "shelf "

private class BooksViewModel : ViewModel() {
    var selected by mutableStateOf(emptySet<String>())
    var isImporting by mutableStateOf(false)
        private set

    /** The books that couldn't be added, by what happened. */
    var problem by mutableStateOf<Pair<Int, String>?>(null)

    fun toggle(book: Book) {
        selected = if (book.id in selected) selected - book.id else selected + book.id
    }

    fun import(store: BookStore, context: android.content.Context, files: List<Uri>, shelf: String) {
        if (files.isEmpty()) return
        isImporting = true
        viewModelScope.launch {
            for (file in files) {
                problem = try {
                    val book = store.import(file)
                    if (shelf.isNotEmpty()) store.update(book.id) { it.copy(shelf = shelf) }
                    continue
                } catch (_: ProtectedBookException) {
                    R.string.book_protected to displayName(context, file)
                } catch (_: IOException) {
                    R.string.not_imported to displayName(context, file)
                } catch (_: SecurityException) {
                    R.string.not_imported to displayName(context, file)
                }
            }
            isImporting = false
        }
    }

    /** They only have to be deleted once, also if the screen turns. */
    fun deleteSelected(store: BookStore) {
        val ids = selected
        selected = emptySet()
        BookSpeaker.current?.takeIf { it.bookId in ids }?.stop()
        viewModelScope.launch { store.delete(ids) }
    }
}

/** The books, which are never with the notes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BooksScreen() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val store = BookStore.of(context.applicationContext)
    val screen = viewModel { BooksViewModel() }
    var shown by rememberSaveable { mutableStateOf(ALL) }
    var isMoving by rememberSaveable { mutableStateOf(false) }
    var isDeleting by rememberSaveable { mutableStateOf(false) }
    val messages = remember { SnackbarHostState() }
    LaunchedEffect(store) { store.load() }
    LaunchedEffect(screen.problem) {
        val (text, name) = screen.problem ?: return@LaunchedEffect
        messages.showSnackbar(resources.getString(text, name))
        screen.problem = null
    }
    BackHandler(screen.selected.isNotEmpty()) { screen.selected = emptySet() }

    val shelves = store.shelves
    // The last book of a shelf may have left it
    if (shown.startsWith(SHELF) && shown.removePrefix(SHELF) !in shelves) shown = ALL
    val shelf = if (shown.startsWith(SHELF)) shown.removePrefix(SHELF) else ""
    val books = store.books
    val visible = books.orEmpty().filter {
        when (shown) {
            ALL -> true
            READING -> it.openedAt > 0 && !it.isFinished
            FINISHED_BOOKS -> it.isFinished
            else -> it.shelf == shelf
        }
    }
    val picker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { screen.import(store, context, it, shelf) }
    val hasSections = LocalSections.current != null
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        if (hasSections) Modifier.nestedScroll(scroll.nestedScrollConnection) else Modifier,
        topBar = {
            if (screen.selected.isEmpty() && hasSections) {
                TopAppBar({ SectionTitle(stringResource(R.string.books)) }, scrollBehavior = scroll)
            } else if (screen.selected.isEmpty()) {
                // The title moves with the books, but they don't go under the clock
                Spacer(
                    Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .windowInsetsTopHeight(TopAppBarDefaults.windowInsets),
                )
            } else {
                SelectionBar(store, screen, onMove = { isMoving = true }, onDelete = { isDeleting = true })
            }
        },
        floatingActionButton = {
            if (screen.selected.isEmpty()) {
                // Many apps don't know the types of the books
                FloatingActionButton({ picker.launch(arrayOf("*/*")) }) {
                    Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_books))
                }
            }
        },
        snackbarHost = { SnackbarHost(messages) },
    ) { padding ->
        if (books?.isEmpty() == true && !screen.isImporting) Empty(R.string.no_books, Modifier.padding(padding))
        val direction = LocalLayoutDirection.current
        LazyVerticalGrid(
            GridCells.Adaptive(MIN_BOOK_WIDTH),
            contentPadding = PaddingValues(
                start = padding.calculateStartPadding(direction) + 16.dp,
                end = padding.calculateEndPadding(direction) + 16.dp,
                // The bar of the selection goes over the title, so that the books don't move
                top = if (hasSections) padding.calculateTopPadding() else TopAppBarDefaults.windowInsets.asPaddingValues().calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 96.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
            if (!hasSections) {
                item(span = full) {
                    // With the space below, as tall as the bar of the selection
                    Box(Modifier.padding(top = 16.dp).heightIn(min = 32.dp), Alignment.CenterStart) {
                        if (screen.selected.isEmpty()) {
                            Text(stringResource(R.string.books), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
            if (screen.isImporting) item(span = full) { Working() }
            val current = books?.maxByOrNull { it.openedAt }?.takeIf { it.openedAt > 0 && !it.isFinished }
            if (current != null && shown == ALL && screen.selected.isEmpty()) {
                item(span = full) { CurrentBook(store, current) { ReaderActivity.open(context, current) } }
            }
            if (!books.isNullOrEmpty()) {
                item(span = full) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                        @Composable
                        fun Chip(value: String, label: String) = FilterChip(value == shown, { shown = value }, { Text(label) })
                        Chip(ALL, stringResource(R.string.all_books))
                        Chip(READING, stringResource(R.string.reading_books))
                        Chip(FINISHED_BOOKS, stringResource(R.string.finished_books))
                        for (name in shelves) Chip(SHELF + name, name)
                    }
                }
            }
            items(visible, key = { it.id }) { book ->
                BookCard(store, book, book.id in screen.selected, onLongClick = { screen.toggle(book) }) {
                    if (screen.selected.isEmpty()) ReaderActivity.open(context, book) else screen.toggle(book)
                }
            }
        }
    }
    if (isMoving) {
        ShelfSheet(shelves, books.orEmpty().filter { it.id in screen.selected }.map { it.shelf }.distinct().singleOrNull(), { isMoving = false }) { name ->
            isMoving = false
            screen.selected.forEach { id -> store.update(id) { it.copy(shelf = name) } }
            screen.selected = emptySet()
        }
    }
    if (isDeleting) {
        AlertDialog(
            onDismissRequest = { isDeleting = false },
            title = { Text(stringResource(R.string.delete_books)) },
            text = { Text(stringResource(R.string.delete_books_details)) },
            confirmButton = {
                TextButton({
                    isDeleting = false
                    screen.deleteSelected(store)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton({ isDeleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(store: BookStore, screen: BooksViewModel, onMove: () -> Unit, onDelete: () -> Unit) {
    val selected = screen.selected
    TopAppBar(
        title = {
            val label = pluralStringResource(R.plurals.selected, selected.size, selected.size)
            Text(if (isWide()) label else "${selected.size}", Modifier.semantics { contentDescription = label }, maxLines = 1)
        },
        navigationIcon = { ActionButton(R.drawable.ic_close, R.string.cancel) { screen.selected = emptySet() } },
        actions = {
            ActionButton(R.drawable.ic_shelves, R.string.move_to_shelf, onClick = onMove)
            val areFinished = selected.all { store[it]?.isFinished == true }
            ActionButton(R.drawable.ic_check, if (areFinished) R.string.mark_unfinished else R.string.mark_finished) {
                selected.forEach { id -> store.update(id) { it.copy(isFinished = !areFinished) } }
                screen.selected = emptySet()
            }
            ActionButton(R.drawable.ic_delete, R.string.delete, onClick = onDelete)
        },
        colors = TopAppBarDefaults.topAppBarColors(MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

/** The last one that was open. */
@Composable
private fun CurrentBook(store: BookStore, book: Book, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .background(colors.primaryContainer)
            .fillMaxWidth()
            .padding(16.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        Cover(store, book, Modifier.width(72.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            val color = colors.onPrimaryContainer
            Text(stringResource(R.string.continue_reading), color = color, style = MaterialTheme.typography.labelLarge)
            Text(book.title, color = color, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (book.chapter.isNotEmpty()) {
                Text(book.chapter, color = color, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Progress(book)
        }
    }
}

@Composable
private fun Progress(book: Book) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    val track = MaterialTheme.colorScheme.outlineVariant
    LinearProgressIndicator({ book.progress }, Modifier.weight(1f), trackColor = track, drawStopIndicator = {})
    Text(percent(book.progress), style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun BookCard(store: BookStore, book: Book, isSelected: Boolean, onLongClick: () -> Unit, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .selectable(isSelected, onLongClick, onClick)
            .background(if (isSelected) colors.primaryContainer else colors.surface)
            .padding(4.dp),
        Arrangement.spacedBy(6.dp),
    ) {
        Box {
            Cover(store, book, Modifier.fillMaxWidth())
            if (isSelected || book.isFinished) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    if (isSelected) null else stringResource(R.string.finished_books),
                    Modifier.align(Alignment.TopEnd).padding(8.dp)
                        .background(if (isSelected) colors.primary else colors.tertiary, CircleShape).padding(4.dp),
                    tint = if (isSelected) colors.onPrimary else colors.onTertiary,
                )
            }
        }
        Text(book.title, style = MaterialTheme.typography.titleSmall, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            book.author, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (book.openedAt > 0 && !book.isFinished) Progress(book)
    }
}

@Composable
private fun Cover(store: BookStore, book: Book, modifier: Modifier) {
    val picture by produceState<ImageBitmap?>(null, book.id) {
        value = withContext(Dispatchers.IO) { readCover(store.cover(book)) }
    }
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .aspectRatio(COVER_RATIO)
            .clip(MaterialTheme.shapes.small)
            .border(1.dp, colors.outlineVariant, MaterialTheme.shapes.small)
            .background(colors.secondaryContainer),
        Alignment.Center,
    ) {
        // Its title is there while it's read, and if it doesn't have one
        when (val image = picture) {
            null -> Text(
                book.title, Modifier.padding(8.dp), colors.onSecondaryContainer,
                style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis,
            )
            else -> Image(image, null, Modifier.fillMaxSize().inGrays(), contentScale = ContentScale.Crop)
        }
    }
}

private fun readCover(file: File) = if (file.exists()) BitmapFactory.decodeFile(file.path)?.asImageBitmap() else null

/** [current] is null if the books are in different ones. */
@Composable
private fun ShelfSheet(shelves: List<String>, current: String?, onClose: () -> Unit, onSelect: (String) -> Unit) {
    var isNaming by rememberSaveable { mutableStateOf(false) }
    if (isNaming) return NameDialog(R.string.new_shelf, "", { isNaming = false }) { onSelect(it.trim()) }
    Sheet(onClose) {
        Text(stringResource(R.string.move_to_shelf), style = MaterialTheme.typography.titleLarge)
        for (shelf in listOf("") + shelves) {
            Row(
                Modifier.fillMaxWidth().clickable { onSelect(shelf) }.padding(vertical = 12.dp),
                Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
            ) {
                RadioButton(shelf == current, onClick = null)
                Text(shelf.ifEmpty { stringResource(R.string.no_shelf) }, style = MaterialTheme.typography.bodyLarge)
            }
        }
        TextButton({ isNaming = true }) { Text(stringResource(R.string.new_shelf)) }
    }
}
