package com.cpsauldev.sapere.editor

import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toAndroidRect
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeRect
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cpsauldev.sapere.Eink
import com.cpsauldev.sapere.ExportSheet
import com.cpsauldev.sapere.LocalXiaomiPen
import com.cpsauldev.sapere.Menu
import com.cpsauldev.sapere.NameDialog
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.PenGesture
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.ai.AssistantSheet
import com.cpsauldev.sapere.ai.MarginNoteSheet
import com.cpsauldev.sapere.books.BookStore
import com.cpsauldev.sapere.books.ClipSheet
import com.cpsauldev.sapere.books.CropFrame
import com.cpsauldev.sapere.books.Cutting
import com.cpsauldev.sapere.books.ReaderActivity
import com.cpsauldev.sapere.books.copyCutting
import com.cpsauldev.sapere.books.find
import com.cpsauldev.sapere.books.tellSent
import com.cpsauldev.sapere.core.BookLink
import com.cpsauldev.sapere.core.MarginNote
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.PenMark
import com.cpsauldev.sapere.core.openPicture
import com.cpsauldev.sapere.invertsPages
import com.cpsauldev.sapere.isTall
import com.cpsauldev.sapere.isWide
import com.cpsauldev.sapere.library.CoverSheet
import com.cpsauldev.sapere.ai.HandwritingSheet
import com.cpsauldev.sapere.noteFonts
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TEXT_DELAY = 200L

/** How long the number of the page is over it after turning to it. */
private const val NUMBER_TIME = 1500L

private enum class Sheet { Pages, Contents, Paper }

/** For when the app leaves the screen. */
private fun EditorViewModel.stopAudio() {
    player.pause()
    if (!isRecording) return
    problem = Problem.RecordingStopped
    finishRecording()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    store: NoteStore,
    initialFile: File,
    /** Instead of the name of the file, for a note that can't be renamed. */
    fixedTitle: String? = null,
    onMove: (File) -> Unit = {},
    /** Where to start, instead of the page where the note was. */
    initialPage: Int? = null,
    /** Where to go once the note is open. */
    pageToShow: Int? = null,
    onPageShown: () -> Unit = {},
    /** Gets the page on screen and how many there are. */
    onPage: (page: Int, count: Int) -> Unit = { _, _ -> },
    /** The note is the pages of a book, which is a PDF. */
    isBook: Boolean = false,
    /** Where a link of a note goes: a part of a page. */
    shownArea: Pair<Int, RectF>? = null,
    /** What goes with a part of the book that is put in a note. */
    linkTo: (suspend (page: Int, area: RectF) -> BookLink)? = null,
    /** The person starts or stops choosing what to cut out of a book. */
    onCropping: (Boolean) -> Unit = {},
    /** The note is the whiteboard, which is as big as the screen. */
    isBoard: Boolean = false,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val settings = Settings.of(context)
    // Its own owner, so that the note is closed with the screen
    val editor = viewModel(viewModelStoreOwner = rememberViewModelStoreOwner()) {
        EditorViewModel(store, initialFile, settings, initialPage, isBook, isBoard)
    }
    val messages = remember { SnackbarHostState() }
    val resources = LocalResources.current
    var isFullScreen by rememberSaveable { mutableStateOf(false) }
    /** How many times the person has asked for a clean screen. */
    var cleanings by remember { mutableIntStateOf(0) }
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }

    /** Whether the screen and the pages leave space for two together. */
    var fitsPairs by remember { mutableStateOf(false) }

    var shownPages by remember { mutableStateOf(0..0) }
    /** The page that is being converted to text. */
    var pageToConvert by remember { mutableStateOf<Int?>(null) }
    pageToConvert?.let { page ->
        val fonts = noteFonts()
        HandwritingSheet({ editor.convertPage(page, fonts, it) }) { pageToConvert = null }
    }

    var showsAudio by rememberSaveable { mutableStateOf(false) }
    var isNaming by rememberSaveable { mutableStateOf(false) }
    var isChoosingCover by rememberSaveable { mutableStateOf(false) }
    var isExporting by rememberSaveable { mutableStateOf(false) }
    val file = editor.file

    LaunchedEffect(file) { onMove(file) }
    LaunchedEffect(editor.cropping != null) { onCropping(editor.cropping != null) }
    LaunchedEffect(editor.note != null, pageToShow) {
        val note = editor.note
        if (note == null || pageToShow == null) return@LaunchedEffect
        editor.pageToShow = pageToShow.coerceIn(0, note.pageCount - 1)
        onPageShown()
    }
    LaunchedEffect(editor.note, editor.currentPage) {
        val note = editor.note ?: return@LaunchedEffect
        onPage(editor.currentPage, note.pageCount)
        // Not for each page that only goes by
        delay(TEXT_DELAY)
        editor.readText(editor.currentPage)
    }
    BackHandler { if (isFullScreen) isFullScreen = false else editor.leave(onClose) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        // It's still on screen after it's turned
        if (activity?.isChangingConfigurations != true) editor.stopAudio()
        editor.save()
    }
    if (editor.isRecording) KeepScreenOn()
    LaunchedEffect(editor.problem) {
        val message = when (editor.problem) {
            null -> return@LaunchedEffect
            Problem.Open -> R.string.not_opened
            Problem.Save -> R.string.not_saved
            Problem.AddImage -> R.string.image_not_added
            Problem.AddPdf -> R.string.pdf_not_added
            Problem.Rename -> R.string.not_renamed
            Problem.Export -> R.string.not_exported
            Problem.AddAudio -> R.string.audio_not_added
            Problem.Record -> R.string.audio_not_recorded
            Problem.PlayAudio -> R.string.audio_not_played
            Problem.Microphone -> R.string.microphone_denied
            Problem.RecordingStopped -> R.string.recording_stopped
            Problem.BookMissing -> R.string.book_missing
        }
        messages.showSnackbar(resources.getString(message))
        editor.problem = null
    }
    LaunchedEffect(editor.conversion, editor.changes) {
        val conversion = editor.conversion ?: return@LaunchedEffect
        // After another change, this would undo that one
        if (conversion == editor.changes) {
            val message = resources.getString(R.string.handwriting_converted)
            val result = messages.showSnackbar(message, resources.getString(R.string.undo), duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) editor.pageToShow = editor.undo()
        }
        editor.conversion = null
    }
    if (isFullScreen) HideSystemBars()
    if (isNaming) {
        NameDialog(R.string.rename, file.nameWithoutExtension, onDismiss = { isNaming = false }) {
            isNaming = false
            editor.rename(it)
        }
    }
    val note = editor.note
    if (isChoosingCover && note != null) {
        val cover = remember { note.cover }
        val photo = remember { cover?.photo?.let(editor.assets::contents)?.let(::openPicture)?.asImageBitmap() }
        CoverSheet(file.nameWithoutExtension, cover, photo, onClose = { isChoosingCover = false }) {
            isChoosingCover = false
            editor.setCover(it.cover, it.photo)
        }
    }
    if (isExporting) {
        ExportSheet(store, listOf(file), editor.currentPage, fixedTitle, onClose = { isExporting = false }) {
            isExporting = false
            editor.problem = Problem.Export
        }
    }

    // Different from the paper, also in the dark theme. The bars have the same one.
    val around = with(MaterialTheme.colorScheme) { if (invertsPages()) surface else surfaceContainer }
    Scaffold(
        containerColor = around,
        topBar = {
            if (!isFullScreen) {
                TopAppBar(
                    expandedHeight = 48.dp,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = around, scrolledContainerColor = around),
                    title = {
                        val canRename = fixedTitle == null
                        Text(
                            fixedTitle ?: file.nameWithoutExtension,
                            Modifier.clickable(canRename, stringResource(R.string.rename)) { isNaming = true },
                            autoSize = TextAutoSize.StepBased(12.sp, 16.sp, 1.sp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium.copy(lineHeight = 1.2.em),
                        )
                    },
                    navigationIcon = { ActionButton(R.drawable.ic_arrow_back, R.string.back) { editor.leave(onClose) } },
                    actions = {
                        val note = editor.note ?: return@TopAppBar
                        if (fitsPairs) PairsButton(settings)
                        if (!note.isReadOnly && !isTall()) FingerButton(settings)
                        if (!note.isReadOnly) {
                            InsertMenu(editor, context) { showsAudio = true }
                        }
                        if (!note.isReadOnly && !isBook) {
                            // When there are two, the first one that isn't converted yet
                            val page = remember(editor.changes, shownPages) { shownPages.firstOrNull(editor::hasStrokes) }
                            ActionButton(R.drawable.ic_abc, R.string.convert_page_to_text, page != null) { pageToConvert = page }
                        }
                        val onPaper = { sheet = Sheet.Paper }.takeUnless { note.isReadOnly }
                        val isWide = isWide()
                        if (isWide && onPaper != null) ActionButton(R.drawable.ic_grid_on, R.string.paper, onClick = onPaper)
                        ActionButton(R.drawable.ic_fullscreen, R.string.full_screen) { isFullScreen = true }
                        MoreMenu(
                            settings,
                            hasPages = !editor.isOneSheet,
                            onContents = { sheet = Sheet.Contents },
                            onPaper = onPaper.takeUnless { isWide },
                            onClean = { cleanings += 1 }.takeIf { settings.isEink && Eink.canClean },
                            onRename = { isNaming = true }.takeIf { fixedTitle == null },
                            onCover = { isChoosingCover = true }.takeIf { fixedTitle == null && !note.isReadOnly },
                            onExport = {
                                editor.save()
                                isExporting = true
                            },
                        )
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(messages) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            // Nothing while it opens, because an indicator would only flash
            if (note != null) {
                OpenNote(
                    editor, note, settings, cleanings, constraints.maxHeight, isFullScreen,
                    onPages = { sheet = Sheet.Pages },
                    shownArea,
                    onFitsPairs = { fitsPairs = it },
                    onShownPages = { shownPages = it },
                    onAudio = { showsAudio = true },
                ) { isFullScreen = it }
                if (linkTo != null) Cropping(editor, fixedTitle ?: file.nameWithoutExtension, messages, linkTo)
                if (showsAudio) AudioSheet(editor, note.isReadOnly, settings.isEink) { showsAudio = false }
                when (sheet) {
                    Sheet.Pages, Sheet.Contents -> PagesSheet(
                        editor, note,
                        showsContents = sheet == Sheet.Contents,
                        onChoose = { sheet = if (it) Sheet.Contents else Sheet.Pages },
                    ) { sheet = null }
                    Sheet.Paper -> PaperSheet(editor, note) { sheet = null }
                    null -> {}
                }
            }
        }
    }
}

@Composable
private fun HideSystemBars() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
private fun InsertMenu(editor: EditorViewModel, context: Context, onAudio: () -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    val pickImages = rememberLauncherForActivityResult(OpenMultipleDocuments()) { images ->
        if (images.isNotEmpty()) editor.addImages(context, images)
    }
    val pickPdf = rememberLauncherForActivityResult(OpenDocument()) { pdf ->
        if (pdf != null) editor.addPdf(context, pdf)
    }

    val record = rememberRecordAction(editor)

    @Composable
    fun Item(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) = MenuItem(icon, label) {
        isOpen = false
        onClick()
    }
    Box {
        ActionButton(R.drawable.ic_attach_file, R.string.insert) { isOpen = true }
        Menu(isOpen, { isOpen = false }) {
            Item(R.drawable.ic_image, R.string.insert_image) { pickImages.launch(arrayOf("image/*")) }
            Item(R.drawable.ic_picture_as_pdf, R.string.insert_pdf) { pickPdf.launch(arrayOf("application/pdf")) }
            if (record != null && !editor.isRecording) Item(R.drawable.ic_mic, R.string.record_audio, record)
            Item(R.drawable.ic_graphic_eq, R.string.audio_notes, onAudio)
            Item(R.drawable.ic_content_paste, R.string.paste) { editor.paste(context) }
        }
    }
}

@Composable
fun MenuItem(@DrawableRes icon: Int, @StringRes label: Int, isEnabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        enabled = isEnabled,
        onClick = onClick,
    )
}

/** How the pages move and zoom, and what isn't done often. */
@Composable
private fun MoreMenu(
    settings: Settings,
    /** Whether there are pages to find and to turn. */
    hasPages: Boolean,
    onContents: () -> Unit,
    /** Null if it has its own button. */
    onPaper: (() -> Unit)?,
    onClean: (() -> Unit)?,
    onRename: (() -> Unit)?,
    onCover: (() -> Unit)?,
    onExport: () -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        ActionButton(R.drawable.ic_more_vert, R.string.more) { isOpen = true }
        Menu(isOpen, { isOpen = false }) {
            if (hasPages) {
                MenuItem(R.drawable.ic_toc, R.string.contents) {
                    isOpen = false
                    onContents()
                }
            }
            if (onPaper != null) {
                MenuItem(R.drawable.ic_grid_on, R.string.paper) {
                    isOpen = false
                    onPaper()
                }
            }
            if (onRename != null) {
                MenuItem(R.drawable.ic_edit, R.string.rename) {
                    isOpen = false
                    onRename()
                }
            }
            if (onCover != null) {
                MenuItem(R.drawable.ic_book_2, R.string.cover) {
                    isOpen = false
                    onCover()
                }
            }
            MenuItem(R.drawable.ic_ios_share, R.string.export) {
                isOpen = false
                onExport()
            }
            if (onClean != null) {
                MenuItem(R.drawable.ic_mop, R.string.clean_screen) {
                    isOpen = false
                    onClean()
                }
            }
            HorizontalDivider()
            if (hasPages) {
                Option(R.string.lock_page_fit, settings.isPageFitLocked) {
                    settings.isPageFitLocked = it
                    // Only one of them can decide the zoom
                    if (it) settings.isZoomLocked = false
                }
            }
            Option(R.string.lock_zoom, settings.isZoomLocked) {
                settings.isZoomLocked = it
                if (it) settings.isPageFitLocked = false
            }
            Option(R.string.lock_finger_pan, settings.isFingerPanLocked) { settings.isFingerPanLocked = it }
            Option(R.string.lock_pan_axis, settings.isPanAxisLocked) { settings.isPanAxisLocked = it }
            if (hasPages) {
                Option(R.string.swipe_turns_pages, settings.swipeTurnsPages) { settings.swipeTurnsPages = it }
                Option(R.string.tap_turns_pages, settings.tapTurnsPages) { settings.tapTurnsPages = it }
                Option(R.string.two_pages, settings.showsPairs) { settings.showsPairs = it }
            }
            Option(R.string.double_tap_hides_bars, settings.doubleTapHidesBars) { settings.doubleTapHidesBars = it }
        }
    }
}

@Composable
private fun Option(@StringRes label: Int, isOn: Boolean, onChange: (Boolean) -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        trailingIcon = { Checkbox(isOn, onCheckedChange = null) },
        onClick = { onChange(!isOn) },
    )
}

@Composable
private fun OpenNote(
    editor: EditorViewModel,
    note: Note,
    settings: Settings,
    cleanings: Int,
    /** Also what the keyboard covers. */
    fullHeight: Int,
    isFullScreen: Boolean,
    /** Shows every page. */
    onPages: () -> Unit,
    shownArea: Pair<Int, RectF>?,
    onFitsPairs: (Boolean) -> Unit,
    onShownPages: (IntRange) -> Unit,
    /** Shows the recordings. */
    onAudio: () -> Unit,
    onFullScreen: (Boolean) -> Unit,
) {
    var layout by remember { mutableStateOf<NoteLayout?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var format by remember { mutableStateOf(emptyMap<String, Any>()) }
    val fonts = noteFonts()
    val invert = invertsPages()
    val isGray = settings.prefersGray
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    val edge = MaterialTheme.colorScheme.outlineVariant.toArgb()
    val onAccent = MaterialTheme.colorScheme.onPrimary.toArgb()
    /** How many times the person has turned the page. */
    var turns by remember { mutableIntStateOf(0) }
    var openMarginNote by remember { mutableStateOf<Pair<Int, MarginNote>?>(null) }
    openMarginNote?.let { (page, marginNote) ->
        val delete = { editor.deleteMarginNote(page, marginNote) }
        MarginNoteSheet(marginNote, delete.takeUnless { note.isReadOnly }) { openMarginNote = null }
    }

    val fitsPairs = layout?.fitsPairs == true
    LaunchedEffect(fitsPairs) { onFitsPairs(fitsPairs) }
    val shownPages = layout?.shownPages
    LaunchedEffect(shownPages) { shownPages?.let(onShownPages) }
    LaunchedEffect(cleanings) { if (cleanings > 0) layout?.pages?.clean() }
    LaunchedEffect(editor.pageToShow, layout) {
        val page = editor.pageToShow ?: return@LaunchedEffect
        layout?.apply {
            update()
            pages.showPage(page)
        }
        editor.pageToShow = null
    }

    val pen = LocalXiaomiPen.current
    if (pen != null && settings.usesPenGestures) {
        LifecycleResumeEffect(pen) {
            pen.start { gesture -> layout?.pages?.let { editor.usePen(gesture, it) } == true }
            onPauseOrDispose { pen.stop() }
        }
    }

    /** Where the buttons that are over the pages are. */
    val covered = remember { mutableStateMapOf<String, Rect>() }
    @Composable
    fun Modifier.coversPages(name: String): Modifier {
        DisposableEffect(name) { onDispose { covered -= name } }
        return onGloballyPositioned {
            val bounds = it.boundsInParent().roundToIntRect().toAndroidRect()
            if (covered[name] != bounds) covered[name] = bounds
        }
    }
    val showsTools = !isFullScreen || settings.showsToolbarInFullScreen
    /** Books open to read them, whatever the notes do. */
    var showsBookTools by rememberSaveable { mutableStateOf(false) }
    val areToolsShown = if (editor.isBook) showsBookTools else settings.showsTools
    fun showTools(areShown: Boolean) {
        if (editor.isBook) showsBookTools = areShown else settings.showsTools = areShown
    }
    /** Whether the tools were brought back in full screen, where there is only an arrow for them. */
    var isBroughtBack by rememberSaveable(isFullScreen) { mutableStateOf(false) }
    var isChoosingPen by rememberSaveable { mutableStateOf(false) }
    BackHandler(isChoosingPen) { isChoosingPen = false }
    // The keyboard and the format of the text already take a lot of space
    LaunchedEffect(editor.tool) {
        if (editor.tool == Tool.Text && !note.isReadOnly) {
            showTools(false)
            isBroughtBack = false
        }
    }
    /** The size of the pages on the screen, where the tools are. */
    var area by remember { mutableStateOf(IntSize.Zero) }

    // The view keeps the first ones
    val currentlyFullScreen by rememberUpdatedState(isFullScreen)
    val changeFullScreen by rememberUpdatedState(onFullScreen)

    @Composable
    fun Pages(modifier: Modifier) {
        Box(modifier.onSizeChanged { area = it }) {
            // Colors can't change once the pages are painted
            key(invert, isGray) {
                AndroidView(
                    factory = { context ->
                        val pages = NoteView(context, note, editor.assets, fonts, invert, isGray, editor.isBoard).apply {
                            onZoomChange = { zoom = it }
                            onTurn = { turns++ }
                            onStroke = editor::add
                            onErase = editor::erase
                            onFinishErasing = editor::finishErasing
                            onEraseInside = editor::eraseInside
                            onEraseAt = editor::eraseAt
                            onDoubleTap = { hasLeftDot ->
                                if (hasLeftDot) editor.undo()
                                changeFullScreen(!currentlyFullScreen)
                            }
                            onSelect = editor::select
                            onSelectAt = editor::selectAt
                            onTransform = editor::transform
                            onOpenMarginNote = { page, marginNote -> openMarginNote = page to marginNote }
                            // People with a pen don't expect the hand to write
                            onPenDetected = settings::penDetected
                            onTouch = {
                                isChoosingPen = false
                                editor.leaveText()
                            }
                            if (editor.isBook) onHold = editor::hold
                            onPen = { page, line, mark ->
                                if (mark == PenMark.Around) editor.cropAround(page, line) else editor.markAlong(page, line)
                            }
                            onOpenLink = { link -> openLink(context, editor, link) }
                            onShortcut = { keyCode, event ->
                                editor.useShortcut(context, keyCode, event) { layout?.showChange(it) }
                            }
                            showPage(editor.currentPage, animate = false)
                        }
                        NoteLayout(context, note, pages, fonts, invert, isGray).apply {
                            onTextChange = editor::setText
                            onFormatChange = { format = it }
                            this.pages.onPageChange = {
                                editor.currentPage = it
                                update()
                            }
                            layout = this
                        }
                    },
                    Modifier.fillMaxSize().clipToBounds(),
                    onRelease = NoteLayout::release,
                ) {
                    it.pages.tool = editor.tool
                    if (editor.tool.isPen) {
                        it.pages.color = editor.color
                        it.pages.size = editor.size
                    } else {
                        it.pages.size = editor.tool.defaultSize
                    }
                    it.pages.accentColor = accent
                    it.pages.edgeColor = edge
                    it.pages.onAccentColor = onAccent
                    it.pages.selection = editor.selection
                    it.pages.shownArea = shownArea
                    val isReading = editor.isBook && !areToolsShown && !isBroughtBack
                    it.pages.options = NoteViewOptions(
                        // A book is mostly read, so the finger only writes with the tools at hand
                        settings.writesWithFinger && !isReading,
                        settings.swipeTurnsPages,
                        settings.tapTurnsPages,
                        // It isn't in the menu then
                        settings.isPageFitLocked && !editor.isOneSheet,
                        settings.isZoomLocked,
                        settings.isFingerPanLocked,
                        settings.isPanAxisLocked,
                        settings.isEink,
                        // Without the bars a page would grow, and then not fit with them. A board can shrink again.
                        settings.fillsScreen && (editor.isBoard || !isFullScreen),
                        settings.isEink && settings.hasFastInk && !isReading,
                        settings.isEink && settings.usesInkingMode && Eink.hasInkingMode && !isReading,
                        settings.erasesByCircling,
                        settings.pagesUntilClean,
                        settings.doubleTapHidesBars,
                        settings.showsPairs,
                        settings.fillsScreen,
                        isReading,
                    )
                    // The banner is apart from the page, and there is nothing to type then
                    it.pages.fullHeight = if (note.isReadOnly) 0 else fullHeight
                    it.pages.covered = covered.values.toList()
                    // Read here, so that a change updates the view
                    editor.changes
                    it.update()
                }
            }
            if (zoom > MIN_ZOOM) {
                AssistChip(
                    onClick = { layout?.pages?.zoomTo(MIN_ZOOM) },
                    label = { Text(stringResource(R.string.zoom, (zoom * 100).roundToInt())) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).coversPages("zoom"),
                    enabled = !settings.isZoomLocked,
                    colors = AssistChipDefaults.assistChipColors(MaterialTheme.colorScheme.surfaceContainerHigh),
                )
            }
            val isTyping = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val showsPageBar = showsTools && !isTyping && area != IntSize.Zero && !editor.isOneSheet
            if (editor.selection == null && !showsPageBar && !editor.isOneSheet) {
                layout?.let { PageNumber(editor, it.shownPages, turns, settings.isEink, Modifier.align(Alignment.BottomCenter)) }
            }
            // In full screen there is only the page, unless something is going on
            if (editor.selection == null && (!isFullScreen || editor.isRecording || editor.player.isPlaying)) {
                AudioChip(editor, settings.isEink, onAudio, Modifier.align(Alignment.TopCenter).padding(8.dp).coversPages("audio"))
            }
            if (isFullScreen) {
                FilledTonalIconButton(
                    { onFullScreen(false) },
                    Modifier.align(Alignment.TopStart).padding(8.dp).coversPages("full screen"),
                ) {
                    Icon(painterResource(R.drawable.ic_fullscreen_exit), stringResource(R.string.leave_full_screen))
                }
            }
            val hasFinger = isTall() && settings.showsFingerButton
            val selection = editor.selection.takeUnless { note.isReadOnly }
            // Its options take the place of the tools
            val isOpen = (if (showsTools) areToolsShown else isBroughtBack) && selection == null
            val place = rememberToolsPlace(editor, settings, note, area, isOpen, hasFinger)
            val isAtLeft = place.isAtLeft
            val isAside = place.aside < TOOLS_BUTTON_SIZE
            /** The other one is for the page. */
            fun Modifier.besideTools() = (if (isAside) place.aside + TOOLS_BUTTON_SIZE + TOOLS_EDGE else TOOLS_EDGE).let {
                absolutePadding(if (isAtLeft) it else TOOLS_EDGE, TOOLS_EDGE, if (isAtLeft) TOOLS_EDGE else it, TOOLS_EDGE)
            }
            val density = LocalDensity.current
            /** Beside the first tools, or under the first one if it doesn't fit there. */
            val besideFirst = Alignment { size, space, _ ->
                val tools = covered["tools"] ?: Rect()
                val mostX = (space.width - size.width).coerceAtLeast(0)
                val x = when {
                    isAside -> if (isAtLeft) 0 else mostX
                    isAtLeft -> tools.right
                    else -> tools.left - size.width
                }
                val y = if (x in 0..mostX) tools.top else tools.top + with(density) { BUTTON_HEIGHT.roundToPx() }
                IntOffset(x.coerceIn(0, mostX), y.coerceIn(0, (space.height - size.height).coerceAtLeast(0)))
            }
            // Only the page is under the frame
            if (editor.cropping == null) CompactButtons {
                // The options of a selection go in the same place
                if (showsPageBar && selection == null) {
                    PageBar(editor, note, layout, place, onPages, Modifier.align(AbsoluteAlignment.BottomLeft)) { coversPages("page bar") }
                }
                if (area != IntSize.Zero && !showsTools && !isBroughtBack) {
                    ToolsArrow(settings, place, Modifier.align(AbsoluteAlignment.TopLeft).coversPages("tools arrow")) {
                        isBroughtBack = true
                        editor.unselect()
                    }
                } else if (area != IntSize.Zero) {
                    ToolsButton(
                        editor, settings, note, place, isOpen, Modifier.align(AbsoluteAlignment.TopLeft).coversPages("tools button"),
                        onClick = {
                            if (showsTools) showTools(!isOpen) else isBroughtBack = !isOpen
                            editor.unselect()
                        },
                        onMoved = { layout?.pages?.clean() },
                    )
                }
                if (isOpen && area != IntSize.Zero) {
                    val finger = @Composable { FingerButton(settings) }
                    ToolBar(
                        editor, settings, note, layout, place,
                        covers = { coversPages(it) },
                        onOptions = { isChoosingPen = !isChoosingPen },
                        finger = finger.takeIf { hasFinger },
                    )
                    if (isChoosingPen && editor.tool.hasOptions && !note.isReadOnly) {
                        ToolPanel(editor, settings, Modifier.align(besideFirst).besideTools().coversPages("pen"))
                    }
                }
                if (selection != null) {
                    // Away from the round button if it's in the middle
                    val end = if (isAside || place.above < place.below) Alignment.BottomCenter else Alignment.TopCenter
                    SelectionBar(editor, selection, settings, Modifier.align(end).besideTools().coversPages("selection"))
                }
            }
            val pages = layout?.pages
            val crop = editor.cropping
            if (crop != null && pages != null) {
                val page = note.page(crop.page)
                val limits = pages.toScreen(crop.page, RectF(0f, 0f, page.width, page.height)).toComposeRect()
                fun choose(use: CropUse): (ComposeRect) -> Unit = {
                    editor.cropping = null
                    editor.cropped = use to PageCrop(crop.page, pages.toPage(crop.page, it.toAndroidRectF()))
                }
                CropFrame(
                    remember(crop, area) { pages.toScreen(crop.page, crop.area).toComposeRect() },
                    limits.intersect(ComposeRect(0f, 0f, area.width.toFloat(), area.height.toFloat())),
                    settings.isEink,
                    onClose = { editor.cropping = null },
                    onAsk = choose(CropUse.Ask),
                    onCopy = choose(CropUse.Copy),
                    onSend = choose(CropUse.Send),
                )
            }
        }
    }

    // Read here, because the background can change
    editor.changes
    CompositionLocalProvider(LocalInvertsPage provides (invert && !note.keepsColors(editor.currentPage))) {
        Column(Modifier.imePadding()) {
            if (note.isReadOnly) Banner(R.string.read_only)
            Pages(Modifier.weight(1f).fillMaxWidth())
            val isTyping = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val input = layout?.input.takeIf { (showsTools || isTyping) && editor.tool == Tool.Text && !note.isReadOnly }
            if (input != null) CompactButtons { TextBar(input, format) }
        }
    }
}

@Composable
private fun Banner(@StringRes text: Int) {
    Text(
        stringResource(text),
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .padding(16.dp, 8.dp),
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun FingerButton(settings: Settings) {
    if (!settings.showsFingerButton) return
    IconToggleButton(settings.writesWithFinger, settings::chooseFinger) {
        Icon(painterResource(R.drawable.ic_touch_app), stringResource(R.string.write_with_finger))
    }
}

@Composable
private fun PairsButton(settings: Settings) {
    IconToggleButton(settings.showsPairs, { settings.showsPairs = it }) {
        Icon(painterResource(R.drawable.ic_two_pager), stringResource(R.string.two_pages))
    }
}

@Composable
fun pageNumber(editor: EditorViewModel, shown: IntRange) = if (shown.first < shown.last) {
    stringResource(R.string.pages_of, shown.first + 1, shown.last + 1, editor.pageCount)
} else {
    stringResource(R.string.page_of, shown.first + 1, editor.pageCount)
}

/** The number of the page, for a moment after turning to it. It lets touches through. */
@Composable
private fun PageNumber(editor: EditorViewModel, shown: IntRange, turns: Int, isEink: Boolean, modifier: Modifier) {
    var isVisible by remember { mutableStateOf(false) }
    LaunchedEffect(turns) {
        if (turns == 0) return@LaunchedEffect
        isVisible = true
        delay(NUMBER_TIME)
        isVisible = false
    }
    AnimatedVisibility(
        isVisible,
        modifier.padding(16.dp),
        enter = EnterTransition.None,
        // Electronic ink is too slow for it
        exit = if (isEink) ExitTransition.None else fadeOut(),
    ) {
        val number = pageNumber(editor, shown)
        Text(
            number,
            Modifier
                .clearAndSetSemantics {
                    contentDescription = number
                    liveRegion = LiveRegionMode.Polite
                }
                .background(MaterialTheme.colorScheme.inverseSurface, CircleShape)
                .padding(12.dp, 6.dp),
            color = MaterialTheme.colorScheme.inverseOnSurface,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
fun ActionButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    isEnabled: Boolean = true,
    onClick: () -> Unit,
) {
    val width = LocalButtonWidth.current
    IconButton(onClick, if (width != null) Modifier.size(width, 40.dp) else Modifier, enabled = isEnabled) { Icon(painterResource(icon), stringResource(label)) }
}

/** What the person does with what they have cut out of a book. */
@Composable
private fun Cropping(
    editor: EditorViewModel, title: String, messages: SnackbarHostState, linkTo: suspend (page: Int, area: RectF) -> BookLink,
) {
    val context = LocalContext.current
    val fonts = noteFonts()
    val scope = rememberCoroutineScope()
    val (use, crop) = editor.cropped ?: return
    val close = { editor.cropped = null }
    if (use == CropUse.Ask) {
        AssistantSheet(
            takePicture = { editor.pictureOf(crop.page, crop.area, fonts) },
            onAnswer = { task, answer -> editor.addMarginNote(crop.page, MarginNote(task, answer, crop.area)) },
            onClose = close,
        )
        return
    }
    val cutting by produceState<Cutting?>(null, crop) { value = editor.cut(crop, fonts, linkTo(crop.page, crop.area)) }
    val cut = cutting ?: return
    if (use == CropUse.Copy) {
        LaunchedEffect(cut) {
            copyCutting(context, cut, fonts)
            close()
        }
        return
    }
    ClipSheet(cut, title, close) { note ->
        close()
        scope.launch { messages.tellSent(context, note) }
    }
}

/** Opens the book of a link where it was cut out. */
private fun openLink(context: Context, editor: EditorViewModel, link: BookLink) {
    editor.viewModelScope.launch {
        val book = BookStore.of(context).find(link)
        if (book == null) editor.problem = Problem.BookMissing else ReaderActivity.visit(context, book, link)
    }
}

/** Returns whether the gesture has a use here. */
private fun EditorViewModel.usePen(gesture: PenGesture, pages: NoteView): Boolean {
    if (pages.isInUse) return true
    when (gesture) {
        PenGesture.SlideDown -> pages.showNext()
        PenGesture.SlideUp -> pages.showPrevious()
        PenGesture.Squeeze -> if (note?.isReadOnly == false) switchEraser() else return false
    }
    return true
}

/** Returns whether these keys did something. [onChange] gets the page that was undone or redone. */
private fun EditorViewModel.useShortcut(context: Context, keyCode: Int, event: KeyEvent, onChange: (Int) -> Unit): Boolean {
    val isEditable = note?.isReadOnly == false
    val hasSelection = selection != null
    when {
        keyCode == KeyEvent.KEYCODE_FORWARD_DEL || keyCode == KeyEvent.KEYCODE_DEL ->
            if (hasSelection && isEditable) deleteSelection() else return false
        !event.isCtrlPressed -> return false
        keyCode == KeyEvent.KEYCODE_C -> if (hasSelection) copySelection(context, isCut = false) else return false
        !isEditable -> return false
        keyCode == KeyEvent.KEYCODE_Y || keyCode == KeyEvent.KEYCODE_Z && event.isShiftPressed ->
            if (canRedo) redo()?.let(onChange)
        keyCode == KeyEvent.KEYCODE_Z -> if (canUndo) undo()?.let(onChange)
        keyCode == KeyEvent.KEYCODE_X -> if (hasSelection) copySelection(context, isCut = true) else return false
        keyCode == KeyEvent.KEYCODE_V -> paste(context)
        else -> return false
    }
    return true
}
