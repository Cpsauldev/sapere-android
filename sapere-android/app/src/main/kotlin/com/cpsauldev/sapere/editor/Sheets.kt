package com.cpsauldev.sapere.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.cpsauldev.sapere.Choice
import com.cpsauldev.sapere.CompactSlider
import com.cpsauldev.sapere.Menu
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.core.BULLET_FUTURE
import com.cpsauldev.sapere.core.BULLET_INDEX
import com.cpsauldev.sapere.core.DOT_JOURNAL
import com.cpsauldev.sapere.core.BULLET_MONTH
import com.cpsauldev.sapere.core.Background
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.PageContent
import com.cpsauldev.sapere.core.PagePainter
import com.cpsauldev.sapere.inGrays
import com.cpsauldev.sapere.invertsPages
import com.cpsauldev.sapere.isGray
import com.cpsauldev.sapere.isPhone
import com.cpsauldev.sapere.noteFonts
import com.cpsauldev.sapere.windowWidth
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val THUMBNAIL_WIDTH = 240

/** Of the part of a page in its picture, which is larger than it would be so that the lines can be told apart. */
private const val PAPER_PICTURE_WIDTH = 500f
private val ROW_PAGE_WIDTH = 128.dp

/** The names in the file, and what the person sees. */
val PATTERNS = listOf(
    "" to R.string.pattern_none,
    "college" to R.string.pattern_college,
    "college-rtl" to R.string.pattern_college_rtl,
    "lined" to R.string.pattern_lined,
    "grid" to R.string.pattern_grid,
    "dots" to R.string.pattern_dots,
    "staffs" to R.string.pattern_staffs,
    "tablature" to R.string.pattern_tablature,
    "cornell" to R.string.pattern_cornell,
    "eisenhower" to R.string.pattern_eisenhower,
    "franklin" to R.string.pattern_franklin,
)

/** For a single page. */
private val PAGE_PATTERNS = PATTERNS + listOf(
    BULLET_INDEX to R.string.contents,
    BULLET_FUTURE to R.string.bullet_future,
    BULLET_MONTH to R.string.bullet_month,
)

private val PATTERNS_WITH_PARTS = listOf("eisenhower", "franklin", BULLET_INDEX, BULLET_FUTURE, BULLET_MONTH)

/** Every page, to go to one or to arrange them, or the contents of the note. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagesSheet(
    editor: EditorViewModel,
    note: Note,
    showsContents: Boolean,
    onChoose: (showsContents: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    // On a phone it starts with a single row, so that the page is still visible
    val canExpand = isPhone()
    var isRow by rememberSaveable { mutableStateOf(canExpand) }

    @Composable
    fun Page(page: Int, modifier: Modifier = Modifier) = PageCard(editor, note, page, modifier) {
        editor.pageToShow = page
        onClose()
    }
    val expanding = if (isRow && !showsContents) Modifier.onSwipeUp { isRow = false } else Modifier
    ModalBottomSheet(
        onClose,
        // Half of it could leave out the current page
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        sheetMaxWidth = maxOf(BottomSheetDefaults.SheetMaxWidth, minOf(windowWidth() * 0.92f, 1000.dp)),
        dragHandle = { Box(expanding) { BottomSheetDefaults.DragHandle() } },
    ) {
        Row(expanding.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Choice(listOf(false, true), showsContents, onChoose) {
                    Text(stringResource(if (it) R.string.contents else R.string.pages), maxLines = 1)
                }
            }
            if (isRow && !showsContents) {
                ActionButton(R.drawable.ic_expand_less, R.string.show_all_pages) { isRow = false }
            }
        }
        if (showsContents) {
            ContentsList(editor, note) { page ->
                editor.pageToShow = page
                onClose()
            }
        } else if (isRow) {
            Column(expanding) {
                // Some of the previous page is visible too
                val before = with(LocalDensity.current) { (ROW_PAGE_WIDTH / 2).roundToPx() }
                val row = rememberLazyListState(editor.currentPage, if (editor.currentPage > 0) -before else 0)
                LazyRow(
                    Modifier.fillMaxWidth(),
                    row,
                    contentPadding = PaddingValues(16.dp, 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Bottom,
                    flingBehavior = rememberSnapFlingBehavior(row),
                ) {
                    items(editor.pageCount) { Page(it, Modifier.width(ROW_PAGE_WIDTH)) }
                }
            }
        } else {
            LazyVerticalGrid(
                GridCells.Adaptive(140.dp),
                state = rememberLazyGridState(editor.currentPage),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(editor.pageCount) { Page(it) }
            }
        }
    }
}

/** Swiping down is for whatever is behind. */
private fun Modifier.onSwipeUp(action: () -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val swipe = awaitVerticalTouchSlopOrCancellation(down.id) { change, distance -> if (distance < 0) change.consume() }
        // What is touched can't disappear until the finger leaves, or the next tap would be lost
        if (swipe != null && verticalDrag(swipe.id) { it.consume() }) action()
    }
}

@Composable
private fun PageCard(editor: EditorViewModel, note: Note, page: Int, modifier: Modifier, onOpen: () -> Unit) {
    val painter = PagePainter(editor.assets, noteFonts(), invertsPages(), isGray = isGray())
    editor.changes
    val revision = note.revision(page)
    val picture by produceState<ImageBitmap?>(null, page, revision) {
        val content = note.page(page)
        value = withContext(Dispatchers.Default) { paintThumbnail(painter, content) }
    }
    val isCurrent = page == editor.currentPage
    val border = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(note.pageWidth(page) / note.pageHeight(page))
                .clip(MaterialTheme.shapes.medium)
                .border(if (isCurrent) 3.dp else 1.dp, border, MaterialTheme.shapes.medium)
                .semantics { selected = isCurrent }
                .clickable(onClickLabel = stringResource(R.string.page_number, page + 1), onClick = onOpen),
        ) {
            picture?.let { Image(it, contentDescription = null, Modifier.fillMaxSize()) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.page_number, page + 1),
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
            )
            if (!note.isReadOnly) PageMenu(editor, note, page)
        }
        if (editor.headings.isNotEmpty()) {
            // Also without a title, so that the pages stay in line
            val title = editor.headings.find { it.page == page }?.title.orEmpty()
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun PageMenu(editor: EditorViewModel, note: Note, page: Int) {
    var isOpen by remember { mutableStateOf(false) }
    var isNaming by rememberSaveable { mutableStateOf(false) }
    if (isNaming) HeadingDialog(editor, note, page) { isNaming = false }

    @Composable
    fun Item(icon: Int, @StringRes label: Int, isEnabled: Boolean = true, action: (Int) -> Unit) =
        MenuItem(icon, label, isEnabled) {
            isOpen = false
            action(page)
        }
    Box {
        ActionButton(R.drawable.ic_more_vert, R.string.more) { isOpen = true }
        Menu(isOpen, { isOpen = false }) {
            val isInContents = editor.headings.any { it.page == page }
            Item(R.drawable.ic_toc, if (isInContents) R.string.contents_title else R.string.add_to_contents) { isNaming = true }
            Item(R.drawable.ic_note_add, R.string.add_page_after, !editor.isBoard) { editor.insertPage(it + 1) }
            Item(R.drawable.ic_library_add, R.string.duplicate, action = editor::duplicatePage)
            Item(R.drawable.ic_arrow_upward, R.string.move_earlier, page > 0) { editor.movePage(it, it - 1) }
            Item(R.drawable.ic_arrow_downward, R.string.move_later, page < editor.pageCount - 1) {
                editor.movePage(it, it + 1)
            }
            if (isOpen && note.page(page).backgroundImage != null) {
                Item(R.drawable.ic_wallpaper, R.string.background_to_image, action = editor::removeBackground)
            }
            Item(R.drawable.ic_mop, R.string.clear_page, action = editor::clearPage)
            Item(R.drawable.ic_delete, R.string.delete, editor.pageCount > 1, editor::deletePage)
        }
    }
}

private fun paintThumbnail(painter: PagePainter, page: PageContent): ImageBitmap {
    val scale = THUMBNAIL_WIDTH / page.width
    val bitmap = createBitmap(THUMBNAIL_WIDTH, (page.height * scale).roundToInt().coerceAtLeast(1))
    val toPixels = android.graphics.Matrix().apply { setScale(scale, scale) }
    painter.paint(android.graphics.Canvas(bitmap), page, toPixels)
    return bitmap.asImageBitmap()
}

/** The background of the pages. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaperSheet(editor: EditorViewModel, note: Note, onClose: () -> Unit) {
    editor.changes
    // Moving a slider is a single change
    var paper by remember(editor.changes) { mutableStateOf(note.background) }
    val page = editor.currentPage
    val pagePattern = note.pagePattern(page)
    var isForPage by rememberSaveable { mutableStateOf(pagePattern != null) }
    ModalBottomSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp)) {
            Text(stringResource(R.string.paper), Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.titleLarge)
            Choice(listOf(false, true), isForPage, { isForPage = it }) {
                Text(stringResource(if (it) R.string.paper_of_page else R.string.paper_of_note), maxLines = 1)
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 16.dp),
                Arrangement.spacedBy(16.dp),
            ) {
                if (isForPage) {
                    PaperPreview(paper, R.string.paper_like_note, pagePattern == null) { editor.setPagePattern(page, null) }
                    for ((pattern, label) in PAGE_PATTERNS) {
                        PaperPreview(paper.copy(pattern = pattern), label, pattern == pagePattern) {
                            editor.setPagePattern(page, pattern)
                        }
                    }
                } else {
                    for ((pattern, label) in PATTERNS) {
                        val option = paper.copy(pattern = pattern)
                        PaperPreview(option, label, pattern == paper.pattern) { editor.setPaper(option) }
                    }
                }
            }
            // They're the same on every page
            if (!isForPage) {
                Measure(R.string.line_height, paper.lineHeight, 20f..100f, { paper = paper.copy(lineHeight = it) }) {
                    editor.setPaper(paper)
                }
                Measure(R.string.line_thickness, paper.lineThickness, 1f..10f, { paper = paper.copy(lineThickness = it) }) {
                    editor.setPaper(paper)
                }
            }
        }
    }
}

@Composable
private fun Measure(
    @StringRes label: Int,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onFinish: () -> Unit,
) {
    Text("${stringResource(label)}: ${value.roundToInt()}", style = MaterialTheme.typography.labelLarge)
    CompactSlider(value, { onChange(it.roundToInt().toFloat()) }, range, onFinish = onFinish)
}

@Composable
private fun PaperPreview(
    paper: Background,
    @StringRes label: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val border = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
    Column(
        Modifier
            .width(120.dp)
            .clip(MaterialTheme.shapes.large)
            .semantics { selected = isSelected }
            .clickable(onClick = onClick)
            .border(3.dp, border, MaterialTheme.shapes.large)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PaperPicture(paper, Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium))
        Text(
            stringResource(label),
            Modifier.padding(top = 4.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** The top left of a page, or all of its width if it has different parts. */
@Composable
fun PaperPicture(paper: Background, modifier: Modifier) {
    val invert = invertsPages()
    val fonts = noteFonts()
    // The month is what a dot journal is recognized by
    val shown = if (paper.pattern == DOT_JOURNAL) paper.copy(pattern = BULLET_MONTH) else paper
    val hasParts = shown.pattern in PATTERNS_WITH_PARTS
    val width = if (hasParts) PAPER_PICTURE_WIDTH * 2 else PAPER_PICTURE_WIDTH
    Canvas(modifier.inGrays()) {
        val scale = size.width / width
        scale(scale, Offset.Zero) {
            drawIntoCanvas { PagePainter.paintPaper(it.nativeCanvas, shown, width, size.height / scale, invert, fonts) }
        }
    }
}
