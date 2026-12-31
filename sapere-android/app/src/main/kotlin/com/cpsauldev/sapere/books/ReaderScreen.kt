package com.cpsauldev.sapere.books

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.RectF
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup.LayoutParams
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import com.cpsauldev.sapere.CompactSlider
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.ai.AssistantSheet
import com.cpsauldev.sapere.core.PagePainter
import com.cpsauldev.sapere.editor.ActionButton
import com.cpsauldev.sapere.editor.EditorScreen
import com.cpsauldev.sapere.editor.HIGHLIGHTER_COLORS
import com.cpsauldev.sapere.isDarkTheme
import com.cpsauldev.sapere.library.Empty
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.DragEvent
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.AbsoluteUrl

private const val HIGHLIGHTS = "highlights"
private const val FOUND = "found"
/** The sentence that is read aloud. */
internal const val SPOKEN = "spoken"
private const val PAGES = "pages"

/** The part of the width on each side that turns the page. */
private const val EDGE = 0.25f
private val FOOTER_HEIGHT = 28.dp

private val TOP_BAR_HEIGHT = 56.dp

/** The one at the bottom. */
private val BAR_HEIGHT = 56.dp

private enum class ReaderSheet { Look, Contents, Search, Dictionaries, Voice, MoreVoices }

@Composable
fun ReaderScreen(reader: ReaderViewModel, onClose: () -> Unit) {
    val book = reader.book
    val publication = reader.publication
    when {
        reader.hasFailed -> {
            BackHandler(onBack = onClose)
            Surface(Modifier.fillMaxSize()) { Empty(R.string.book_not_opened, Modifier) }
        }
        book == null -> {}
        book.type == BookType.Pdf -> Box {
            EditorScreen(
                reader.store.notes(book),
                reader.store.pdfNote(book),
                fixedTitle = book.title,
                initialPage = remember { book.place.toIntOrNull() ?: 0 },
                pageToShow = reader.pageToShow,
                onPageShown = { reader.pageToShow = null },
                onPage = reader::showedPage,
                isBook = true,
                onClose = onClose,
            )
            FurtherBar(reader, Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = TOP_BAR_HEIGHT))
        }
        publication != null -> OpenBook(reader, book, publication, onClose)
        // Nothing while it opens, because an indicator would only flash
        else -> Box(Modifier.fillMaxSize().background(reader.settings.pageColors(isDarkTheme()).background))
    }
    reader.wordToLookUp?.let { DefinitionSheet(it, reader.language) { reader.wordToLookUp = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpenBook(reader: ReaderViewModel, book: Book, publication: Publication, onClose: () -> Unit) {
    val settings = reader.settings
    val colors = settings.pageColors(isDarkTheme())
    var showsBars by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf<ReaderSheet?>(null) }
    val drawing = reader.openDrawing
    // The sheet tells it
    LaunchedEffect(reader.speaker.hasFailed) { if (reader.speaker.hasFailed) sheet = ReaderSheet.Voice }

    SystemBars(isVisible = showsBars || drawing != null, colors.isDark.takeIf { drawing == null && !showsBars })
    BackHandler { if (showsBars) showsBars = false else onClose() }
    Box(Modifier.fillMaxSize().background(colors.background)) {
        // The same size with and without bars, so that the text doesn't move
        Box(Modifier.windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout))) {
            val bottom = if (reader.isSpoken) FOOTER_HEIGHT + PLAYER_HEIGHT else FOOTER_HEIGHT
            Pages(reader, publication, settings, colors, Modifier.fillMaxSize().padding(bottom = bottom)) {
                showsBars = !showsBars
            }
            Footer(reader, colors, Modifier.align(Alignment.BottomCenter))
            // Its area is in the pages
            reader.selection?.let { selected ->
                SelectionBar(reader, selected, Modifier.fillMaxSize().padding(bottom = bottom)) {
                    if (reader.hasVoice) {
                        reader.listenFrom(selected)
                        showsBars = false
                    } else {
                        reader.clearSelection()
                        sheet = ReaderSheet.MoreVoices
                    }
                }
            }
        }
        if (showsBars) Bars(reader, book, onSheet = { sheet = it }, onListen = { showsBars = false }, onClose)
        if (reader.isSpoken) {
            Player(
                reader,
                Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout))
                    .padding(bottom = if (showsBars) BAR_HEIGHT else FOOTER_HEIGHT),
            ) { sheet = ReaderSheet.Voice }
        }
        val top = if (showsBars) TOP_BAR_HEIGHT else 0.dp
        if (drawing == null) FurtherBar(reader, Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = top))
    }
    val close = { sheet = null }
    when (sheet) {
        ReaderSheet.Look -> LookSheet(settings, close)
        ReaderSheet.Contents -> ContentsSheet(reader, book) {
            close()
            showsBars = false
        }
        ReaderSheet.Search -> SearchSheet(reader) {
            close()
            showsBars = false
        }
        ReaderSheet.Dictionaries -> DictionariesSheet(close)
        ReaderSheet.MoreVoices -> VoicesSheet(reader.spokenLanguage) { sheet = if (reader.hasVoice) ReaderSheet.Voice else null }
        ReaderSheet.Voice -> VoiceSheet(
            reader,
            book,
            onMore = { sheet = ReaderSheet.MoreVoices },
            onClose = {
                close()
                reader.speaker.hasFailed = false
            },
        ) {
            close()
            showsBars = false
        }
        null -> {}
    }
    book.annotations.find { it.id == reader.openAnnotation }?.let { annotation ->
        AnnotationSheet(reader, annotation) { reader.openAnnotation = null }
    }
    reader.askedAbout?.let { asked ->
        AssistantSheet(
            takePicture = { reader.pictureOf(asked.text) },
            onAnswer = { _, answer -> reader.annotate(note = answer, selected = asked) },
            onClose = { reader.askedAbout = null },
            question = R.string.assistant_choose_book,
            saved = R.string.assistant_saved_book,
        )
    }
    if (drawing != null) {
        reader.drawing(drawing)?.let { file ->
            EditorScreen(reader.store.notes(book), file, fixedTitle = stringResource(R.string.handwritten_note)) {
                reader.openDrawing = null
            }
        }
    }
}

/** Offers the place where the person got to on another device, if it's after this one. */
@Composable
private fun FurtherBar(reader: ReaderViewModel, modifier: Modifier) {
    val further = reader.further ?: return
    val isEink = reader.settings.isEink
    Surface(
        modifier.padding(16.dp, 8.dp).widthIn(max = 480.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        // Shadows are only dirt on electronic ink
        shadowElevation = if (isEink) 0.dp else 3.dp,
        border = if (isEink) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.further_elsewhere, percent(further.progress)),
                Modifier.weight(1f, fill = false).padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(reader::goFurther) { Text(stringResource(R.string.go_there)) }
            ActionButton(R.drawable.ic_close, R.string.cancel, onClick = reader::forgetFurther)
        }
    }
}

@Composable
private fun SystemBars(isVisible: Boolean, isDark: Boolean?) {
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    val appIsDark = isDarkTheme()
    LaunchedEffect(isVisible) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isVisible) controller.show(WindowInsetsCompat.Type.systemBars()) else controller.hide(WindowInsetsCompat.Type.systemBars())
    }
    LaunchedEffect(isDark, appIsDark) { controller.isAppearanceLightStatusBars = !(isDark ?: appIsDark) }
}

/** The text of the book, which Readium shows. */
@OptIn(ExperimentalReadiumApi::class)
@Composable
private fun Pages(
    reader: ReaderViewModel,
    publication: Publication,
    settings: Settings,
    colors: PageColors,
    modifier: Modifier,
    onCenterTap: () -> Unit,
) {
    val activity = LocalActivity.current as FragmentActivity
    val container = remember { View.generateViewId() }
    val preferences = settings.bookPreferences(colors)

    fun isRightToLeft() = reader.navigator?.overflow?.value?.readingProgression == ReadingProgression.RTL
    AndroidView(
        factory = { context ->
            PageFrame(context).apply {
                addView(
                    FragmentContainerView(context).apply { id = container },
                    LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT,
                )
                isSelecting = { reader.selection != null }
                onSwipe = { toLeft -> if (settings.swipeTurnsPages) reader.turn(toLeft != isRightToLeft()) }
            }
        },
        modifier,
    ) {
        it.holdsPages = settings.isEink || !settings.swipeTurnsPages
        it.isGray = settings.prefersGray
    }

    DisposableEffect(publication) {
        val manager = activity.supportFragmentManager
        manager.fragmentFactory = EpubNavigatorFactory(publication).createFragmentFactory(
            initialLocator = reader.place,
            initialPreferences = preferences,
            listener = object : EpubNavigatorFragment.Listener {
                override fun onExternalLinkActivated(url: AbsoluteUrl) {
                    try {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, url.toString().toUri()))
                    } catch (_: ActivityNotFoundException) {
                        // There isn't a browser
                    }
                }
            },
            paginationListener = object : EpubNavigatorFragment.PaginationListener {
                override fun onPageChanged(pageIndex: Int, totalPages: Int, locator: Locator) =
                    reader.showedPage(pageIndex, totalPages, locator)
            },
            configuration = EpubNavigatorFragment.Configuration(
                selectionActionModeCallback = SelectionWatcher(reader),
                shouldApplyInsetsPadding = false,
            ),
        )
        manager.commitNow { replace(container, EpubNavigatorFragment::class.java, null, PAGES) }
        val navigator = manager.findFragmentByTag(PAGES) as EpubNavigatorFragment
        val touches = object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                if (reader.selection != null) {
                    reader.clearSelection()
                    return true
                }
                val x = event.point.x / navigator.publicationView.width
                when {
                    !settings.tapTurnsPages || x in EDGE..1 - EDGE -> onCenterTap()
                    else -> reader.turn((x > 0.5f) != isRightToLeft())
                }
                return true
            }

            override fun onDrag(event: DragEvent) = false
        }
        navigator.addInputListener(touches)
        navigator.addDecorationListener(
            HIGHLIGHTS,
            object : DecorableNavigator.Listener {
                override fun onDecorationActivated(event: DecorableNavigator.OnActivatedEvent): Boolean {
                    reader.openAnnotation = event.decoration.id
                    return true
                }
            },
        )
        reader.navigator = navigator
        onDispose {
            reader.navigator = null
            if (!manager.isDestroyed) manager.commitNow(allowStateLoss = true) { remove(navigator) }
        }
    }
    val navigator = reader.navigator ?: return
    LaunchedEffect(navigator, preferences) { navigator.submitPreferences(preferences) }
    LaunchedEffect(navigator) { navigator.currentLocator.collect(reader::moved) }
    LaunchedEffect(navigator, settings.prefersGray) {
        snapshotFlow { reader.book?.annotations.orEmpty() }.collectLatest {
            navigator.applyDecorations(reader.decorations(it), HIGHLIGHTS)
        }
    }
    LaunchedEffect(navigator) {
        snapshotFlow { reader.shownResult }.collectLatest { result ->
            val style = reader.style(HIGHLIGHTER_COLORS.last(), isUnderline = false)
            navigator.applyDecorations(listOfNotNull(result?.let { Decoration("found", it, style) }), FOUND)
        }
    }
    val spokenColor = MaterialTheme.colorScheme.primary.toArgb()
    LaunchedEffect(navigator, spokenColor) {
        snapshotFlow { reader.speaker.place.takeIf { reader.isSpoken } }.collectLatest { spoken ->
            val style = Decoration.Style.Highlight(spokenColor)
            navigator.applyDecorations(listOfNotNull(spoken?.let { Decoration("spoken", it, style) }), SPOKEN)
        }
    }
}

/** The app shows its own bar for what is selected, instead of the menu of the system. */
private class SelectionWatcher(private val reader: ReaderViewModel) : ActionMode.Callback {
    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        menu.clear()
        reader.selectionChanged()
        return true
    }

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
        menu.clear()
        reader.selectionChanged()
        return true
    }

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = false
    override fun onDestroyActionMode(mode: ActionMode) = reader.selectionEnded()
}

/** How much of the book there is before this page. */
@Composable
private fun Footer(reader: ReaderViewModel, colors: PageColors, modifier: Modifier) {
    val place = reader.place ?: return
    val style = MaterialTheme.typography.labelSmall
    val color = colors.text.copy(alpha = if (reader.settings.isEink) 1f else 0.6f)
    Row(modifier.fillMaxWidth().padding(24.dp, 4.dp), Arrangement.spacedBy(16.dp)) {
        Text(place.title.orEmpty(), Modifier.weight(1f), color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(percent(reader.progress), color = color, style = style)
    }
}

@Composable
fun percent(progress: Float) = stringResource(R.string.zoom, (progress * 100).roundToInt())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxScope.Bars(reader: ReaderViewModel, book: Book, onSheet: (ReaderSheet) -> Unit, onListen: () -> Unit, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme.surfaceContainer
    TopAppBar(
        title = {
            Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        Modifier.align(Alignment.TopCenter),
        navigationIcon = { ActionButton(R.drawable.ic_arrow_back, R.string.back, onClick = onClose) },
        actions = {
            // Electronic ink readers are too slow for the voice, and many have no speaker
            if (!reader.settings.isEink) {
                ActionButton(R.drawable.ic_headphones, R.string.listen) {
                    if (!reader.isSpoken && reader.hasVoice) {
                        reader.listenFromHere()
                        onListen()
                    } else {
                        onSheet(if (reader.hasVoice) ReaderSheet.Voice else ReaderSheet.MoreVoices)
                    }
                }
            }
            ActionButton(R.drawable.ic_search, R.string.search_book) { onSheet(ReaderSheet.Search) }
            ActionButton(R.drawable.ic_text_fields, R.string.appearance) { onSheet(ReaderSheet.Look) }
            if (reader.currentBookmarks.isEmpty()) {
                ActionButton(R.drawable.ic_bookmark, R.string.add_bookmark, onClick = reader::toggleBookmark)
            } else {
                ActionButton(R.drawable.ic_bookmark_fill, R.string.remove_bookmark, onClick = reader::toggleBookmark)
            }
        },
        expandedHeight = 56.dp,
        colors = TopAppBarDefaults.topAppBarColors(colors),
    )
    Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), color = colors) {
        Column(Modifier.navigationBarsPadding().padding(8.dp, 4.dp)) {
            // The pages move when the finger is lifted
            var chosen by remember { mutableStateOf<Float?>(null) }
            val shown = chosen ?: reader.progress
            Row(verticalAlignment = Alignment.CenterVertically) {
                ActionButton(R.drawable.ic_toc, R.string.contents) { onSheet(ReaderSheet.Contents) }
                val label = stringResource(R.string.place_in_book)
                CompactSlider(
                    shown,
                    { chosen = it },
                    0f..1f,
                    Modifier.weight(1f).padding(horizontal = 8.dp).semantics { contentDescription = label },
                    onFinish = {
                        chosen?.let(reader::go)
                        chosen = null
                    },
                )
                Text(percent(shown), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.labelLarge)
                ActionButton(R.drawable.ic_dictionary, R.string.dictionaries) { onSheet(ReaderSheet.Dictionaries) }
            }
        }
    }
}

/** What can be done with the text that is selected, next to it. It's never over it. */
@Composable
private fun SelectionBar(reader: ReaderViewModel, selected: BookSelection, modifier: Modifier, onListen: () -> Unit) {
    val context = LocalContext.current
    val settings = reader.settings
    val isEink = settings.isEink
    var showsMore by remember { mutableStateOf(false) }
    Surface(
        modifier.nextTo(selected.area).width(IntrinsicSize.Min),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = if (isEink) 0.dp else 6.dp,
        border = if (isEink) BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface) else null,
    ) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HighlightColor(settings, reader.highlightColor, stringResource(R.string.highlighter)) { reader.annotate() }
                ActionButton(R.drawable.ic_format_underlined, R.string.underline) { reader.annotate(isUnderline = true) }
                ActionButton(R.drawable.ic_edit_note, R.string.note) { reader.openAnnotation = reader.annotate()?.id }
                ActionButton(R.drawable.ic_dictionary, R.string.dictionary) {
                    reader.wordToLookUp = selected.text
                    reader.clearSelection()
                }
                // Electronic ink readers are too slow for the voice, and many have no speaker
                if (!isEink) ActionButton(R.drawable.ic_play_arrow, R.string.listen_from_here, onClick = onListen)
                ActionButton(R.drawable.ic_content_copy, R.string.copy) {
                    copy(context, selected.text)
                    reader.clearSelection()
                }
                ActionButton(R.drawable.ic_more_vert, R.string.more) { showsMore = !showsMore }
            }
            // A menu in a window of its own would end the selection
            if (showsMore) {
                if (!settings.prefersGray) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) { HighlightColors(settings, null) { reader.annotate(it) } }
                }
                MoreAction(R.drawable.ic_stylus, R.string.handwritten_note) { reader.annotate()?.let(reader::draw) }
                MoreAction(R.drawable.ic_star_shine, R.string.ask_ai) {
                    reader.askedAbout = selected
                    reader.clearSelection()
                }
            }
        }
    }
}

@Composable
private fun MoreAction(icon: Int, label: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(CircleShape).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    Icon(painterResource(icon), null)
    Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
}

/** Above an area, or below it if there isn't room. If there isn't room there either, at the bottom. */
private fun Modifier.nextTo(area: RectF?) = layout { measurable, constraints ->
    val margin = 8.dp.roundToPx()
    val content = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val width = constraints.maxWidth
    val lowest = constraints.maxHeight - content.height - margin
    layout(width, constraints.maxHeight) {
        val center = area?.centerX() ?: (width / 2f)
        val x = (center - content.width / 2f).roundToInt().coerceIn(margin, maxOf(margin, width - content.width - margin))
        val above = area?.let { it.top.roundToInt() - content.height - margin } ?: lowest
        // The handles are below the text
        val below = area?.let { it.bottom.roundToInt() + 32.dp.roundToPx() } ?: lowest
        content.place(x, if (above >= 0) above else minOf(below, lowest))
    }
}

@Composable
fun HighlightColors(settings: Settings, current: Int?, onSelect: (Int) -> Unit) {
    // Two grays are enough to tell them apart
    val options = if (settings.prefersGray) HIGHLIGHTER_COLORS.take(1) else HIGHLIGHTER_COLORS
    options.forEachIndexed { index, color ->
        val label = if (options.size == 1) stringResource(R.string.highlighter) else stringResource(R.string.color, index + 1)
        HighlightColor(settings, color, label, isChosen = color == current) { onSelect(color) }
    }
}

@Composable
private fun HighlightColor(settings: Settings, color: Int, label: String, isChosen: Boolean = false, onClick: () -> Unit) = Box(
    Modifier
        .size(44.dp)
        .clip(CircleShape)
        .clickable(onClickLabel = label, onClick = onClick)
        .semantics { contentDescription = label },
    Alignment.Center,
) {
    val outline = MaterialTheme.colorScheme.onSurface
    Surface(
        Modifier.size(28.dp),
        CircleShape,
        Color(if (settings.prefersGray) PagePainter.grayHighlight(color) else color).copy(alpha = 1f),
        border = if (isChosen) BorderStroke(3.dp, outline) else BorderStroke(1.dp, outline.copy(alpha = 0.3f)),
    ) {}
}

fun copy(context: Context, text: String) =
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))

fun shareText(context: Context, text: String) =
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
