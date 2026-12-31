package com.cpsauldev.sapere.library

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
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

enum class Section(@StringRes val label: Int, @DrawableRes val icon: Int, @DrawableRes val selectedIcon: Int) {
    Folders(R.string.folders, R.drawable.ic_edit_document, R.drawable.ic_edit_document_fill),
    Books(R.string.books, R.drawable.ic_shelves, R.drawable.ic_shelves),
    Whiteboard(R.string.whiteboard, R.drawable.ic_draw, R.drawable.ic_draw),
    Settings(R.string.settings, R.drawable.ic_settings, R.drawable.ic_settings_fill),
}

private val TAB_PADDING = 12.dp
private val TAB_HEIGHT = 48.dp
private val TAB_LINE = 2.dp
private val TAB_LINE_SPACE = 4.dp

/** The sections, which take the place of the title of the screen on a tablet. Null on a phone, which has them at the bottom. */
val LocalSections = compositionLocalOf<(@Composable () -> Unit)?> { null }

/** What goes at the top of a section: the sections themselves, or only its name on a phone. */
@Composable
fun SectionTitle(name: String) {
    val sections = LocalSections.current
    if (sections != null) sections() else Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Everything except the notes themselves. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    fun Content() = when {
        isTrashOpen -> TrashScreen(library) { isTrashOpen = false }
        section == Section.Books -> BooksScreen()
        section == Section.Settings -> SettingsScreen()
        else -> LibraryScreen(library, onOpen) { isTrashOpen = true }
    }

    if (isWide()) {
        CompositionLocalProvider(LocalSections provides { SectionTabs(section, ::choose) }) { Content() }
    } else {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars)) { Content() }
            ShortNavigationBar {
                for (item in Section.entries) {
                    ShortNavigationBarItem(
                        selected = item == section,
                        onClick = { choose(item) },
                        icon = { SectionIcon(item, section) },
                        label = { Text(stringResource(item.label)) },
                    )
                }
            }
        }
    }
}

/** The sections next to each other. If their names don't fit, only the current one has it and the others have their icons. */
@Composable
private fun SectionTabs(section: Section, onChoose: (Section) -> Unit) {
    val style = MaterialTheme.typography.titleMedium
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        val names = Section.entries.map { stringResource(it.label) }
        val density = LocalDensity.current
        val hasNames = remember(names, style, density, maxWidth) {
            val texts = with(density) { names.sumOf { measurer.measure(it, style, maxLines = 1).size.width }.toDp() }
            texts + TAB_PADDING * 2 * names.size <= maxWidth
        }
        Row(Modifier.selectableGroup()) {
            for (item in Section.entries) SectionTab(item, section, hasNames || item == section) { onChoose(item) }
        }
    }
}

@Composable
private fun SectionTab(item: Section, current: Section, hasName: Boolean, onClick: () -> Unit) {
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
        Box(Modifier.height(TAB_HEIGHT).padding(horizontal = TAB_PADDING), Alignment.Center) {
            if (hasName) {
                Text(
                    name,
                    if (isSelected) Modifier.underlined(colors.onSurface) else Modifier,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
            } else {
                SectionIcon(item, current)
            }
        }
    }
}

/** A line below, as wide as the text. */
private fun Modifier.underlined(color: Color) = drawBehind {
    drawRect(color, Offset(0f, size.height + TAB_LINE_SPACE.toPx()), Size(size.width, TAB_LINE.toPx()))
}

@Composable
private fun SectionIcon(item: Section, current: Section) =
    Icon(painterResource(if (item == current) item.selectedIcon else item.icon), contentDescription = null)
