package com.cpsauldev.sapere.library

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cpsauldev.sapere.FlutterApp
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.backup.Backups
import com.cpsauldev.sapere.books.BooksScreen
import com.cpsauldev.sapere.isWide
import com.cpsauldev.sapere.sync.Syncer
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.flow.drop

enum class Section(@StringRes val label: Int, @DrawableRes val icon: Int, @DrawableRes val selectedIcon: Int) {
    Folders(R.string.folders, R.drawable.ic_edit_document, R.drawable.ic_edit_document_fill),
    Books(R.string.books, R.drawable.ic_shelves, R.drawable.ic_shelves),
    Whiteboard(R.string.whiteboard, R.drawable.ic_draw, R.drawable.ic_draw),
    Settings(R.string.settings, R.drawable.ic_settings, R.drawable.ic_settings_fill),
}

private val TAB_HEIGHT = 48.dp
private val TAB_LINE = 2.dp
private val TAB_LINE_SPACE = 4.dp
/** On electronic ink, where the section changes when the finger is lifted. */
private val SWIPE_DISTANCE = 56.dp

/** The space at the sides of each name, and how small the names are, from the best to what fits in less space. */
private enum class TabSize(val padding: Dp, val isSmall: Boolean) {
    Large(12.dp, false),
    Medium(10.dp, false),
    Small(6.dp, true),
}

private val TabSize.style
    @Composable get() = with(MaterialTheme.typography) { if (isSmall) titleSmall else titleMedium }

/** The sections, which take the place of the title of the screen. */
val LocalSections = compositionLocalOf<@Composable () -> Unit> { {} }

/** How far a section is from its place while someone swipes, from 0 to 1. */
val LocalSectionDistance = compositionLocalOf<() -> Float> { { 0f } }

/** As wide as the buttons of the notes, so that the names of the sections are the same in all of them. */
@Composable
fun NoActions() = Spacer(Modifier.width(48.dp * if (isWide()) 4 else 1))

/** Everything except the notes themselves. */
@Composable
fun HomeScreen(
    store: NoteStore,
    section: Section,
    onSection: (Section) -> Unit,
    onOpen: (File) -> Unit,
    onOpenWhiteboard: () -> Unit,
) {
    val context = LocalContext.current
    val settings = Settings.of(context)
    val library = viewModel { LibraryViewModel(store, settings, context.cacheDir, FlutterApp(context)) }
    var isTrashOpen by rememberSaveable { mutableStateOf(false) }
    val syncer = Syncer.of(context)
    // Also when a note arrives from another device or from a backup
    LaunchedEffect(library, syncer.arrivals, Backups.of(context).restorations) { library.refresh() }
    BackHandler(section != Section.Folders) { onSection(Section.Folders) }

    fun choose(item: Section) {
        library.unselect()
        // The sections are also there inside a folder
        if (item == section && item == Section.Folders && !isTrashOpen && library.folder != store.root) library.open(store.root)
        isTrashOpen = false
        if (item == Section.Whiteboard) onOpenWhiteboard() else onSection(item)
    }

    @Composable
    fun Content(item: Section) = when (item) {
        Section.Folders -> LibraryScreen(library, onOpen) { isTrashOpen = true }
        Section.Books -> BooksScreen()
        Section.Whiteboard -> WhiteboardScreen(library, onOpenWhiteboard)
        Section.Settings -> SettingsScreen()
    }

    if (isTrashOpen) {
        TrashScreen(library) { isTrashOpen = false }
    } else if (isWide()) {
        // The whiteboard is only between the other sections on a phone
        val shown = if (section == Section.Whiteboard) Section.Folders else section
        CompositionLocalProvider(LocalSections provides { SectionTabs(shown, ::choose) }) { Content(shown) }
    } else {
        SectionPager(section, onSection, ::choose) { Content(it) }
    }
}

/** The sections of a phone, which also change by swiping. Their names stay in their place meanwhile. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SectionPager(section: Section, onSection: (Section) -> Unit, onChoose: (Section) -> Unit, content: @Composable (Section) -> Unit) {
    val isEink = Settings.of(LocalContext.current).isEink
    val pager = rememberPagerState(section.ordinal) { Section.entries.size }
    val current by rememberUpdatedState(section)
    val onSwipe by rememberUpdatedState(onSection)
    LaunchedEffect(section) {
        // Each frame of an animation leaves a trace on electronic ink
        if (isEink) pager.scrollToPage(section.ordinal) else pager.animateScrollToPage(section.ordinal)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage.takeIf { !pager.isScrollInProgress } }.drop(1).collect { page ->
            if (page != null) onSwipe(Section.entries[page])
        }
    }
    // Something else takes their place while there are selected notes, for example, and then there's no swiping either
    val hasTabs = remember { mutableStateMapOf<Section, Boolean>() }
    val isFree = hasTabs[Section.entries[pager.currentPage]] != false
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(Modifier.semantics { isTraversalGroup = true }) {
        HorizontalPager(
            pager,
            if (isEink && isFree) Modifier.onSwipe { isLeft ->
                Section.entries.getOrNull(current.ordinal + if (isLeft != isRtl) 1 else -1)?.let(onSwipe)
            } else Modifier,
            userScrollEnabled = isFree && !isEink,
        ) { page ->
            val item = Section.entries[page]
            CompositionLocalProvider(
                LocalSections provides {
                    DisposableEffect(Unit) {
                        hasTabs[item] = true
                        onDispose { hasTabs[item] = false }
                    }
                },
                LocalSectionDistance provides { abs(pager.getOffsetDistanceInPages(page)) },
            ) { content(item) }
        }
        if (isFree) {
            Box(
                Modifier
                    // The same place as the title of the bar that is below
                    .semantics { traversalIndex = -1f }
                    .windowInsetsPadding(TopAppBarDefaults.windowInsets)
                    .padding(start = 16.dp, end = 40.dp)
                    .fillMaxWidth()
                    .height(TopAppBarDefaults.TopAppBarExpandedHeight),
                Alignment.CenterStart,
            ) {
                SectionTabs(Section.entries[pager.currentPage], onChoose) { pager.currentPage + pager.currentPageOffsetFraction }
            }
        }
    }
}

/** Without following the finger. */
private fun Modifier.onSwipe(onSwipe: (isLeft: Boolean) -> Unit) = pointerInput(onSwipe) {
    var distance = 0f
    detectHorizontalDragGestures(
        onDragStart = { distance = 0f },
        onDragEnd = { if (abs(distance) >= SWIPE_DISTANCE.toPx()) onSwipe(distance < 0) },
    ) { change, amount ->
        change.consume()
        distance += amount
    }
}

/**
 * The sections next to each other. If their names don't fit, only the current one has it and the others have their icons.
 * With a [position], which can be between two of them, the line is there instead of below the current one.
 */
@Composable
private fun SectionTabs(section: Section, onChoose: (Section) -> Unit, position: (() -> Float)? = null) {
    val color = MaterialTheme.colorScheme.onSurface
    val places = remember { mutableStateMapOf<Section, Rect>() }
    val measurer = rememberTextMeasurer()
    // On a phone, the first name starts where the notes do
    val start = if (isWide()) 0.dp else TabSize.Medium.padding
    BoxWithConstraints(Modifier.offset(x = -start)) {
        val names = Section.entries.map { stringResource(it.label) }
        val styles = TabSize.entries.associateWith { it.style }
        val density = LocalDensity.current
        val space = maxWidth + start
        val fitting = remember(names, styles, density, space) {
            styles.entries.find { (size, style) ->
                val texts = with(density) { names.sumOf { measurer.measure(it, style, maxLines = 1).size.width }.toDp() }
                texts + size.padding * 2 * names.size <= space
            }?.key
        }
        val size = fitting ?: TabSize.Medium
        val moves = position != null && fitting != null
        var row by remember { mutableStateOf<LayoutCoordinates?>(null) }
        Row(
            Modifier
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .onPlaced { row = it }
                .drawBehind {
                    if (position == null || !moves) return@drawBehind
                    val from = position().toInt().coerceIn(0, Section.entries.lastIndex)
                    val start = places[Section.entries[from]] ?: return@drawBehind
                    val end = places[Section.entries.getOrNull(from + 1)] ?: start
                    val line = lerp(start, end, (position() - from).coerceIn(0f, 1f))
                    drawRect(color, Offset(line.left, line.bottom + TAB_LINE_SPACE.toPx()), Size(line.width, TAB_LINE.toPx()))
                }
                .selectableGroup(),
        ) {
            for (item in Section.entries) {
                val name = when {
                    moves -> Modifier.onPlaced { text -> row?.let { places[item] = it.localBoundingBoxOf(text) } }
                    item == section -> Modifier.underlined(color)
                    else -> Modifier
                }
                SectionTab(item, section, size, fitting != null || item == section, name) { onChoose(item) }
            }
        }
    }
}

@Composable
private fun SectionTab(item: Section, current: Section, size: TabSize, hasName: Boolean, nameModifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val name = stringResource(item.label)
    val isSelected = item == current
    Surface(
        selected = isSelected,
        onClick = onClick,
        modifier = Modifier.semantics {
            role = Role.Tab
            if (!hasName) contentDescription = name
        },
        shape = MaterialTheme.shapes.small,
        color = Color.Transparent,
        contentColor = if (isSelected) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.8f),
    ) {
        Box(Modifier.height(TAB_HEIGHT).padding(horizontal = size.padding), Alignment.Center) {
            if (hasName) {
                Text(
                    name,
                    nameModifier,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = size.style,
                )
            } else {
                SectionIcon(item, current)
            }
        }
    }
}

/** A line below, as wide as the text. */
internal fun Modifier.underlined(color: Color) = drawBehind {
    drawRect(color, Offset(0f, size.height + TAB_LINE_SPACE.toPx()), Size(size.width, TAB_LINE.toPx()))
}

@Composable
private fun SectionIcon(item: Section, current: Section) =
    Icon(painterResource(if (item == current) item.selectedIcon else item.icon), contentDescription = null)
