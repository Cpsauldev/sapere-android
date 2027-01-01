package com.cpsauldev.sapere.library

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.cpsauldev.sapere.ExportSheet
import com.cpsauldev.sapere.NameDialog
import com.cpsauldev.sapere.NoteOrder
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.Menu
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.assetsOf
import com.cpsauldev.sapere.core.DOT_JOURNAL
import com.cpsauldev.sapere.core.NoteFonts
import com.cpsauldev.sapere.core.PageContent
import com.cpsauldev.sapere.core.PagePainter
import com.cpsauldev.sapere.core.dotJournal
import com.cpsauldev.sapere.core.openPicture
import com.cpsauldev.sapere.editor.ActionButton
import com.cpsauldev.sapere.editor.MenuItem
import com.cpsauldev.sapere.isGray
import com.cpsauldev.sapere.invertsPages
import com.cpsauldev.sapere.isWide
import com.cpsauldev.sapere.noteFonts
import com.cpsauldev.sapere.vault.LocalVaultPrompts
import com.cpsauldev.sapere.vault.VaultPrompts
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val THUMBNAIL_WIDTH = 480
/** So that two fit on a small phone. */
private val MIN_CARD_WIDTH = 140.dp
/** From the middle of the screen to the first line of the text of an empty section. */
private val EMPTY_TEXT_RISE = 32.dp

const val PAGE_RATIO = 1000f / 1400

private enum class Dialog { NewNote, NewFolder, Rename, Move, Export, Cover }

/** The notes and the folders in a folder. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibraryScreen(library: LibraryViewModel, onOpen: (File) -> Unit, onTrash: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val settings = Settings.of(context)
    var dialog by rememberSaveable { mutableStateOf<Dialog?>(null) }
    val selected = library.selected
    val prompts = LocalVaultPrompts.current

    // New notes go to the folder on screen
    val folder = library.folder
    val folders = library.contents?.folders.orEmpty()
    val notes = library.contents?.notes

    val picker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { library.import(context, it, folder) }
    BackHandler(folder != library.store.root) { library.openParent() }
    BackHandler(selected.isNotEmpty(), library::unselect)

    fun newNoteName(): String {
        val date = LocalDate.now().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
        return resources.getString(R.string.note_name, date)
    }

    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            if (selected.isNotEmpty()) {
                SelectionBar(library, folders + notes.orEmpty(), prompts) {
                    if (it == Dialog.Export || it == Dialog.Cover) library.unlockSelected(prompts) { dialog = it } else dialog = it
                }
            } else {
                TopAppBar(
                    title = { LocalSections.current() },
                    navigationIcon = {
                        // On a phone there's only space for the path below, which also goes back
                        if (folder != library.store.root && isWide()) {
                            ActionButton(R.drawable.ic_arrow_back, R.string.back) { library.openParent() }
                        }
                    },
                    actions = {
                        val import = { picker.launch(arrayOf("*/*")) }
                        val createFolder = { dialog = Dialog.NewFolder }
                        if (isWide()) {
                            ActionButton(R.drawable.ic_download, R.string.import_notes, onClick = import)
                            ActionButton(R.drawable.ic_create_new_folder, R.string.new_folder, onClick = createFolder)
                            OrderMenu(settings.noteOrder, library::sort)
                            ActionButton(R.drawable.ic_auto_delete, R.string.trash, onClick = onTrash)
                        } else {
                            LibraryMenu(settings.noteOrder, library::sort, import, createFolder, onTrash)
                        }
                    },
                    scrollBehavior = scroll,
                )
            }
        },
        floatingActionButton = {
            if (selected.isEmpty()) {
                FloatingActionButton({ dialog = Dialog.NewNote }) {
                    Icon(painterResource(R.drawable.ic_add), stringResource(R.string.new_note))
                }
            }
        },
        snackbarHost = { Messages(library) },
    ) { padding ->
        if (notes?.isEmpty() == true && folders.isEmpty()) {
            Empty(
                if (folder == library.store.root) R.string.no_notes else R.string.empty_folder,
                Modifier.padding(padding),
            )
        }
        val direction = LocalLayoutDirection.current
        val grid = rememberLazyGridState()
        // A new folder appears above what is on screen
        LaunchedEffect(folder, folders.size) { grid.scrollToItem(0) }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(MIN_CARD_WIDTH),
            state = grid,
            contentPadding = PaddingValues(
                start = padding.calculateStartPadding(direction) + 16.dp,
                end = padding.calculateEndPadding(direction) + 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 96.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (folder != library.store.root) {
                item(span = { GridItemSpan(maxLineSpan) }) { FolderPath(library, folder) }
            }
            items(folders, key = { it.path }, span = { GridItemSpan(minOf(2, maxLineSpan)) }) { item ->
                FolderCard(item, item in selected, onLongClick = { library.toggle(item) }) {
                    if (selected.isEmpty()) library.open(item) else library.toggle(item)
                }
            }
            // The notes start in a new line
            if (folders.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier) }
            items(notes.orEmpty(), key = { it.path }) { file ->
                NoteCard(library, file, file in selected, onLongClick = { library.toggle(file) }) {
                    if (selected.isEmpty()) onOpen(file) else library.toggle(file)
                }
            }
        }
    }

    val close = { dialog = null }
    when (dialog) {
        null -> {}
        Dialog.NewNote -> NewNoteSheet(newNoteName(), settings.asksName, close) { name, cover ->
            close()
            val prepared = if (settings.paper.pattern == DOT_JOURNAL) dotJournal(context) else emptyList()
            library.createNote(name, cover, folder, prepared, onOpen)
        }
        Dialog.NewFolder -> NameDialog(R.string.new_folder, "", close) {
            close()
            library.createFolder(it, folder)
        }
        Dialog.Rename -> selected.singleOrNull()?.let { file ->
            NameDialog(R.string.rename, if (file.isDirectory) file.name else file.nameWithoutExtension, close) {
                close()
                library.rename(file, it)
            }
        }
        Dialog.Cover -> selected.minOrNull()?.let { first ->
            // The one of the first note is where to start
            val current = library.thumbnails.snapshot().entries.find { it.key.startsWith("${first.path} ") }?.value
            CoverSheet(first.nameWithoutExtension, current?.cover, current?.image?.takeIf { current.cover != null }, close) {
                close()
                library.setCover(it)
            }
        }
        Dialog.Move -> MoveSheet(library, close)
        Dialog.Export -> ExportSheet(library.store, selected.sorted(), page = 0, onClose = {
            close()
            library.unselect()
        }) {
            close()
            library.message = Message(R.string.not_exported)
        }
    }
}

@Composable
fun Messages(library: LibraryViewModel) {
    val host = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(library.message) {
        val message = library.message ?: return@LaunchedEffect
        val result = host.showSnackbar(
            resources.getString(message.text, message.details),
            message.undo?.let { resources.getString(R.string.undo) },
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) message.undo?.invoke()
        // Another one may be waiting
        if (library.message == message) library.message = null
    }
    SnackbarHost(host)
}

/**
 * The first line is a bit above the middle of the screen, whatever bars each section has, so that the text
 * starts at the same height in all the sections, also where it has fewer lines.
 */
@Composable
fun Empty(text: Int, modifier: Modifier) {
    val style = MaterialTheme.typography.titleLarge
    Text(
        stringResource(text),
        modifier.fillMaxSize().layout { measurable, constraints ->
            val label = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val place = coordinates
                val middle = if (place == null) constraints.maxHeight / 2f else {
                    place.findRootCoordinates().size.height / 2f - place.positionInRoot().y
                }
                val top = (middle - EMPTY_TEXT_RISE.toPx() - style.lineHeight.toPx() / 2).roundToInt()
                label.place((constraints.maxWidth - label.width) / 2, top.coerceIn(0, maxOf(0, constraints.maxHeight - label.height)))
            }
        }.padding(horizontal = 32.dp),
        style = style,
        textAlign = TextAlign.Center,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(library: LibraryViewModel, all: List<File>, prompts: VaultPrompts, onDialog: (Dialog) -> Unit) {
    val selected = library.selected
    TopAppBar(
        title = {
            val label = pluralStringResource(R.plurals.selected, selected.size, selected.size)
            // Only the number fits next to the buttons on a phone
            Text(if (isWide()) label else "${selected.size}", Modifier.semantics { contentDescription = label }, maxLines = 1)
        },
        navigationIcon = { ActionButton(R.drawable.ic_close, R.string.cancel, onClick = library::unselect) },
        actions = {
            if (selected.size == 1) ActionButton(R.drawable.ic_edit, R.string.rename) { onDialog(Dialog.Rename) }
            ActionButton(R.drawable.ic_drive_file_move, R.string.move) { onDialog(Dialog.Move) }
            if (selected.none { it.isDirectory }) {
                ActionButton(R.drawable.ic_ios_share, R.string.export) { onDialog(Dialog.Export) }
            }
            ActionButton(R.drawable.ic_delete, R.string.delete, onClick = library::discardSelected)
            SelectionMenu(library, all, prompts) { onDialog(Dialog.Cover) }
        },
        colors = TopAppBarDefaults.topAppBarColors(MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

/** What doesn't fit on a phone. */
@Composable
private fun SelectionMenu(library: LibraryViewModel, all: List<File>, prompts: VaultPrompts, onCover: () -> Unit) {
    var isOpen by remember { mutableStateOf(false) }

    @Composable
    fun Item(icon: Int, label: Int, onClick: () -> Unit) = MenuItem(icon, label) {
        isOpen = false
        onClick()
    }
    Box {
        ActionButton(R.drawable.ic_more_vert, R.string.more) { isOpen = true }
        Menu(isOpen, { isOpen = false }) {
            if (library.selected.none { it.isDirectory }) {
                Item(R.drawable.ic_book_2, R.string.cover, onCover)
                if (library.isSelectionProtected) {
                    Item(R.drawable.ic_lock_open, R.string.unprotect) { library.protectSelected(prompts) }
                } else {
                    Item(R.drawable.ic_lock, R.string.protect) { library.protectSelected(prompts) }
                }
            }
            Item(R.drawable.ic_select_all, R.string.select_all) { library.select(all) }
        }
    }
}

/** What has its own buttons on a tablet, because next to the sections there's only space for one. */
@Composable
private fun LibraryMenu(
    order: NoteOrder,
    onOrder: (NoteOrder) -> Unit,
    onImport: () -> Unit,
    onCreateFolder: () -> Unit,
    onTrash: () -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    var isSorting by remember { mutableStateOf(false) }

    @Composable
    fun Item(icon: Int, label: Int, onClick: () -> Unit) = MenuItem(icon, label) {
        isOpen = false
        onClick()
    }
    val distance = LocalSectionDistance.current
    // Gone before it goes under the names of the sections
    Box(Modifier.graphicsLayer { alpha = (1 - 7 * distance()).coerceIn(0f, 1f) }) {
        ActionButton(R.drawable.ic_more_vert, R.string.more) { isOpen = true }
        Menu(isOpen, { isOpen = false }) {
            Item(R.drawable.ic_download, R.string.import_notes, onImport)
            Item(R.drawable.ic_create_new_folder, R.string.new_folder, onCreateFolder)
            Item(R.drawable.ic_sort, R.string.sort) { isSorting = true }
            Item(R.drawable.ic_auto_delete, R.string.trash, onTrash)
        }
        Orders(isSorting, { isSorting = false }, order, onOrder)
    }
}

@Composable
private fun OrderMenu(current: NoteOrder, onSelect: (NoteOrder) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        ActionButton(R.drawable.ic_sort, R.string.sort) { isOpen = true }
        Orders(isOpen, { isOpen = false }, current, onSelect)
    }
}

@Composable
private fun Orders(isOpen: Boolean, onClose: () -> Unit, current: NoteOrder, onSelect: (NoteOrder) -> Unit) =
    Menu(isOpen, onClose) {
        for (order in NoteOrder.entries) {
            DropdownMenuItem(
                text = { Text(stringResource(order.label)) },
                leadingIcon = { RadioButton(order == current, onClick = null) },
                onClick = {
                    onClose()
                    onSelect(order)
                },
            )
        }
    }

private val NoteOrder.label
    get() = when (this) {
        NoteOrder.NameUp -> R.string.sort_name_up
        NoteOrder.NameDown -> R.string.sort_name_down
        NoteOrder.Newest -> R.string.sort_newest
        NoteOrder.Oldest -> R.string.sort_oldest
    }

/** The folders above this one, to go back to them. */
@Composable
private fun FolderPath(library: LibraryViewModel, folder: File) {
    val root = library.store.root
    val above = generateSequence(folder.parentFile) { it.parentFile.takeIf { _ -> it != root } }.toList().asReversed()
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        for (parent in above) {
            TextButton({ library.open(parent) }) {
                Text(if (parent == root) stringResource(R.string.folders) else parent.name)
            }
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, Modifier.size(18.dp))
        }
        Text(folder.name, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun FolderCard(folder: File, isSelected: Boolean, onLongClick: () -> Unit, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .clip(MaterialTheme.shapes.large)
            .selectable(isSelected, onLongClick, onClick)
            .background(if (isSelected) colors.primaryContainer else colors.surfaceContainerHigh)
            .fillMaxWidth()
            .padding(16.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_folder_fill), contentDescription = null, tint = colors.primary)
        Text(folder.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NoteCard(
    library: LibraryViewModel,
    file: File,
    isSelected: Boolean,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val fonts = noteFonts()
    val invert = invertsPages()
    val isGray = isGray()
    val key = "${file.path} ${file.lastModified()} $invert $isGray"
    val isProtected = file in library.protectedNotes
    val thumbnail by produceState(library.thumbnails[key], key, isProtected) {
        value = if (isProtected) null else library.thumbnails[key] ?: withContext(Dispatchers.Default) {
            thumbnail(library.store, library.savedThumbnails, file, fonts, invert, isGray)?.also { library.thumbnails.put(key, it) }
        }
    }
    Column(
        Modifier
            // The same corners as the covers of the books
            .clip(MaterialTheme.shapes.small)
            .border(1.dp, colors.outlineVariant, MaterialTheme.shapes.small)
            .selectable(isSelected, onLongClick, onClick)
            .background(if (isSelected) colors.primaryContainer else colors.surfaceContainerHigh),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(PAGE_RATIO).background(Color(PagePainter.inverted(Color.White.toArgb(), invert)))) {
            thumbnail?.cover?.let { CoverView(it, file.nameWithoutExtension, thumbnail?.image, Modifier.fillMaxSize()) }
            thumbnail?.image?.takeIf { thumbnail?.cover == null }?.let {
                Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillWidth, alignment = Alignment.TopCenter)
            }
            if (isProtected) {
                Icon(
                    painterResource(R.drawable.ic_lock),
                    stringResource(R.string.note_is_protected),
                    Modifier.align(Alignment.Center).size(40.dp),
                    tint = colors.primary,
                )
            }
            if (isSelected) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    Modifier.align(Alignment.TopEnd).padding(8.dp).background(colors.primary, CircleShape).padding(4.dp),
                    tint = colors.onPrimary,
                )
            }
        }
        Text(
            file.nameWithoutExtension,
            Modifier.padding(16.dp, 12.dp),
            style = MaterialTheme.typography.titleSmall,
            // Always two, so that the cards of a row end together
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun Modifier.selectable(isSelected: Boolean, onLongClick: () -> Unit, onClick: () -> Unit) =
    semantics { selected = isSelected }
        .combinedClickable(
            onLongClickLabel = stringResource(R.string.select),
            onLongClick = onLongClick,
            onClick = onClick,
        )

/** Null if the note can't be read. */
private fun thumbnail(
    store: NoteStore, saved: ThumbnailCache, file: File, fonts: NoteFonts, invert: Boolean, isGray: Boolean,
): Thumbnail? = try {
    saved.read(file, invert, isGray)?.let { return Thumbnail(it.asImageBitmap(), cover = null) }
    store.open(file).use { note ->
        store.assetsOf(note) { file }.use { assets ->
            note.cover?.let { return Thumbnail(it.photo?.let(assets::contents)?.let(::openPicture)?.let(::small), it) }
            val bitmap = PagePainter(assets, fonts, invert, isGray = isGray).picture(note.page(0), THUMBNAIL_WIDTH, 2 * THUMBNAIL_WIDTH)
            if (!store.isProtected(file)) saved.write(file, invert, bitmap, isGray)
            Thumbnail(bitmap.asImageBitmap(), cover = null)
        }
    }
} catch (_: IOException) {
    null
}

/** The bottom of a very long page is left out. */
internal fun PagePainter.picture(page: PageContent, width: Int, maxHeight: Int): Bitmap {
    val scale = width / page.width
    val bitmap = createBitmap(width, (page.height * scale).toInt().coerceIn(1, maxHeight))
    paint(Canvas(bitmap), page, Matrix().apply { setScale(scale, scale) })
    return bitmap
}

/** A photo doesn't need more pixels than a page. */
private fun small(photo: Bitmap): ImageBitmap {
    val height = (photo.height.toFloat() * THUMBNAIL_WIDTH / photo.width).toInt().coerceIn(1, 2 * THUMBNAIL_WIDTH)
    return if (photo.width <= THUMBNAIL_WIDTH) photo.asImageBitmap() else photo.scale(THUMBNAIL_WIDTH, height).asImageBitmap()
}
