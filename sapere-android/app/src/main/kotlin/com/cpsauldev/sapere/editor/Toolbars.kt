package com.cpsauldev.sapere.editor

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import com.cpsauldev.sapere.CompactSlider
import com.cpsauldev.sapere.Menu
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.ai.AssistantSheet
import com.cpsauldev.sapere.books.DefinitionSheet
import com.cpsauldev.sapere.books.copy
import com.cpsauldev.sapere.ai.HandwritingSheet
import com.cpsauldev.sapere.core.MarginNote
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.PagePainter
import com.cpsauldev.sapere.isDarkTheme
import com.cpsauldev.sapere.isGray
import com.cpsauldev.sapere.isWide
import com.cpsauldev.sapere.noteFonts
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Opens and folds the [ToolBar], and can be dragged anywhere together with it. While the bar is
 * folded it's the only thing over the page, and it shows the tool and the color in use.
 */
@Composable
fun ToolsButton(
    editor: EditorViewModel,
    settings: Settings,
    note: Note,
    place: ToolsPlace,
    /** Whether the bar is there. */
    isOpen: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onMoved: () -> Unit,
) {
    val label = stringResource(if (isOpen) R.string.hide_tools else R.string.toolbar_side)
    val current = stringResource(editor.tool.label)
    val edge = with(LocalDensity.current) { TOOLS_EDGE.toPx() }
    val currentPlace by rememberUpdatedState(place)
    val moved by rememberUpdatedState(onMoved)
    Surface(
        onClick,
        modifier
            .absoluteOffset { (place.position + Offset(edge, edge)).round() }
            .size(TOOLS_BUTTON_SIZE)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { currentPlace.startDrag() },
                    onDragCancel = { currentPlace.endDrag(isMoved = false) },
                    onDragEnd = {
                        currentPlace.endDrag(isMoved = true)
                        moved()
                    },
                ) { change, amount ->
                    change.consume()
                    currentPlace.drag(amount)
                }
            }
            .semantics {
                contentDescription = label
                if (!isOpen && !note.isReadOnly) stateDescription = current
            },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        // Electronic ink can't show a shadow
        shadowElevation = if (settings.isEink) 0.dp else 6.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            val icon = when {
                isOpen -> R.drawable.ic_close
                note.isReadOnly && editor.tool != Tool.Laser -> R.drawable.ic_auto_stories
                else -> editor.tool.icon
            }
            Icon(painterResource(icon), contentDescription = null)
            if (!isOpen && editor.tool.isPen && !note.isReadOnly) {
                CurrentColor(editor.color, MaterialTheme.colorScheme.onPrimary, Modifier.align(Alignment.BottomEnd).padding(8.dp).size(14.dp))
            }
        }
    }
}

/** Takes the place of the [ToolsButton] in full screen, and brings the tools back. It's small, to leave the page free. */
@Composable
fun ToolsArrow(settings: Settings, place: ToolsPlace, modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(R.string.toolbar_side)
    val edge = with(LocalDensity.current) { TOOLS_EDGE.toPx() }
    val isAtLeft = place.isAtLeft
    val isAtSide = place.aside < 1.dp
    val (left, right) = (if (isAtSide && isAtLeft) 0.dp else 16.dp) to (if (isAtSide && !isAtLeft) 0.dp else 16.dp)
    Box(
        modifier
            // Against the side of the page, if the button was there
            .absoluteOffset { (place.position + Offset(if (!isAtSide) edge else if (isAtLeft) 0f else edge * 2, edge)).round() }
            .size(TOOLS_BUTTON_SIZE)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        if (isAtLeft) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight,
    ) {
        Surface(
            Modifier.size(28.dp, TOOLS_BUTTON_SIZE),
            shape = AbsoluteRoundedCornerShape(left, right, right, left),
            color = MaterialTheme.colorScheme.primary,
            shadowElevation = if (settings.isEink) 0.dp else 3.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                // It points to the page in every language
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Icon(painterResource(if (isAtLeft) R.drawable.ic_chevron_right else R.drawable.ic_chevron_left), contentDescription = null)
                }
            }
        }
    }
}

/** As it looks on the page. */
@Composable
private fun CurrentColor(color: Int, edge: Color, modifier: Modifier) {
    val visible = PagePainter.inverted(color or Color.Black.toArgb(), LocalInvertsPage.current)
        .let { if (isGray()) PagePainter.gray(it) else it }
    Box(modifier.background(Color(visible), CircleShape).border(1.5.dp, edge, CircleShape))
}

/**
 * Everything in a narrow column in line with the [ToolsButton]. It stays until the person folds
 * it. There is nothing behind the buttons, so that the page can be read between them. It goes
 * over or under the round button, or on at its other side when it doesn't fit.
 */
@Composable
fun BoxScope.ToolBar(
    editor: EditorViewModel,
    settings: Settings,
    note: Note,
    layout: NoteLayout?,
    place: ToolsPlace,
    /** Tells the page where each part is. */
    covers: @Composable Modifier.(name: String) -> Modifier,
    /** Shows or hides the [ToolPanel]. */
    onOptions: () -> Unit,
    /** Chooses if a finger writes. Null if it's next to the title. */
    finger: (@Composable () -> Unit)?,
) {
    val tools = barTools(editor, settings, note)
    val first = @Composable {
        for (tool in tools) {
            ToolButton(editor.tool == tool, tool, settings.color(tool).takeIf { tool.isPen }) {
                // The second time shows what can be chosen
                if (editor.tool == tool && tool.hasOptions) onOptions() else editor.tool = tool
            }
        }
        if (!note.isReadOnly) finger?.invoke()
    }
    val last = @Composable { if (!note.isReadOnly) HistoryButtons(editor, layout) }
    @Composable
    fun Part(name: String, alignment: Alignment.Vertical, padding: PaddingValues, height: Dp, content: @Composable () -> Unit) {
        val scroll = rememberScrollState()
        Column(
            Modifier
                .align(AbsoluteAlignment.Left + alignment)
                .padding(padding)
                .absolutePadding(left = place.left + TOOLS_EDGE + (TOOLS_BUTTON_SIZE - BAR_WIDTH) / 2)
                .covers(name)
                .width(BAR_WIDTH)
                .heightIn(max = height)
                .outlined()
                .fadingEnds(scroll, isVertical = true)
                .verticalScroll(scroll)
                .padding(vertical = BAR_PADDING),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { content() }
    }

    val button = TOOLS_BUTTON_SIZE + TOOLS_EDGE
    val (above, below) = place.barAbove to place.barBelow
    if (above > 0.dp) {
        Part("tools", Alignment.Bottom, PaddingValues(bottom = place.below + button), above) {
            first()
            if (below == 0.dp) last()
        }
    }
    if (below > 0.dp) {
        Part(if (above > 0.dp) "more tools" else "tools", Alignment.Top, PaddingValues(top = place.above + button), below) {
            if (above == 0.dp) first()
            last()
        }
    }
}

/** The ones that have a button in the bar. */
private fun barTools(editor: EditorViewModel, settings: Settings, note: Note): List<Tool> {
    val pen = editor.tool.takeIf { it in Tool.PENS } ?: settings.lastPen
    return Tool.available(settings.isEink).filter { if (note.isReadOnly) it == Tool.Laser else it !in Tool.PENS || it == pen }
}

@Composable
fun rememberToolsPlace(editor: EditorViewModel, settings: Settings, note: Note, area: IntSize, isOpen: Boolean, hasFinger: Boolean): ToolsPlace {
    val first = barTools(editor, settings, note).size + if (hasFinger && !note.isReadOnly) 1 else 0
    // Undoing and redoing
    return ToolsPlace.remember(settings, note, area, isOpen, first, last = if (note.isReadOnly) 0 else 2)
}

/**
 * Turns the pages, at the bottom. After the last one of a note there is always another, which is
 * created when going to it. The number shows every page. It moves aside for the tools.
 */
@Composable
fun PageBar(
    editor: EditorViewModel,
    note: Note,
    layout: NoteLayout?,
    place: ToolsPlace,
    onPages: () -> Unit,
    modifier: Modifier,
    /** Tells the page where it is. */
    covers: @Composable Modifier.() -> Modifier,
) {
    val (start, width) = place.pageBar()

    val shown = layout?.shownPages ?: editor.currentPage..editor.currentPage
    val isLast = shown.last >= editor.pageCount - 1
    CompositionLocalProvider(LocalButtonWidth provides PAGE_BUTTON_WIDTH, LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier.absolutePadding(left = start, bottom = TOOLS_EDGE).covers().width(width).outlined(), verticalAlignment = Alignment.CenterVertically) {
            ActionButton(R.drawable.ic_chevron_left, R.string.previous_page, shown.first > 0) { layout?.pages?.showPrevious() }
            Box(
                Modifier
                    .weight(1f)
                    .height(PAGE_BAR_HEIGHT)
                    .clip(CircleShape)
                    .clickable(onClickLabel = stringResource(R.string.pages), role = Role.Button, onClick = onPages),
                Alignment.Center,
            ) {
                Text(
                    pageNumber(editor, shown),
                    autoSize = TextAutoSize.StepBased(10.sp, 13.sp, 1.sp),
                    maxLines = 1,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            if (isLast && !note.isReadOnly && !editor.isBook && !editor.isBoard) {
                ActionButton(R.drawable.ic_chevron_right, R.string.add_page_after) { editor.insertPage(editor.pageCount) }
            } else {
                ActionButton(R.drawable.ic_chevron_right, R.string.next_page, !isLast) { layout?.pages?.showNext() }
            }
        }
    }
}

/** What can be chosen about the current tool: which pen it is, its color and its thickness, or how it erases. */
@Composable
fun ToolPanel(editor: EditorViewModel, settings: Settings, modifier: Modifier) {
    val title = stringResource(if (editor.tool.isPen) R.string.color_and_thickness else editor.tool.label)
    FloatingSurface(settings, modifier.widthIn(max = 340.dp).semantics { paneTitle = title }) {
        if (editor.tool == Tool.Eraser) {
            EraserOption(settings)
        } else {
            Column(Modifier.padding(8.dp, 6.dp)) {
                if (editor.tool in Tool.PENS) Pens(editor)
                FlowRow { Colors(editor.tool.colors(settings.prefersGray, settings.isEink), editor.color, settings, editor::selectColor) }
                Thickness(editor, settings)
            }
        }
    }
}

@Composable
private fun Pens(editor: EditorViewModel) = Row(verticalAlignment = Alignment.CenterVertically) {
    for (pen in Tool.PENS) ToolButton(editor.tool == pen, pen) { editor.tool = pen }
    // Their icons are alike
    Text(
        stringResource(editor.tool.label),
        Modifier.weight(1f).padding(horizontal = 8.dp).clearAndSetSemantics {},
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
private fun EraserOption(settings: Settings) = Row(
    Modifier
        .toggleable(settings.erasesByCircling, role = Role.Checkbox) { settings.erasesByCircling = it }
        .padding(16.dp, 12.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    Icon(painterResource(R.drawable.ic_lasso_select), contentDescription = null)
    Text(stringResource(R.string.erase_by_circling), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge)
    Checkbox(settings.erasesByCircling, onCheckedChange = null)
}

/** What can be done with the selection. It can't wait for the panel. */
@Composable
fun SelectionBar(editor: EditorViewModel, selection: PageSelection, settings: Settings, modifier: Modifier) =
    FloatingSurface(settings, modifier) {
        Box(Modifier.padding(horizontal = 8.dp).height(TOOLS_BUTTON_SIZE), Alignment.Center) {
            ToolLine { SelectionOptions(editor, selection, settings) }
        }
    }

/** The format of the text. It isn't over the page, where it would hide what is being typed. */
@Composable
fun TextBar(input: TextInput, format: Map<String, Any>) =
    Box(Modifier.fillMaxWidth().padding(8.dp, 2.dp).height(BUTTON_HEIGHT), Alignment.Center) {
        ToolLine { TextOptions(input, format) }
    }

@Composable
private fun FloatingSurface(settings: Settings, modifier: Modifier, content: @Composable () -> Unit) = Surface(
    modifier,
    shape = RoundedCornerShape(24.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    shadowElevation = if (settings.isEink) 0.dp else 6.dp,
    border = BorderStroke(1.dp, if (settings.isEink) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant),
    content = content,
)

/** [color] is the one that it writes with. Null to not show it. */
@Composable
private fun ToolButton(isSelected: Boolean, tool: Tool, color: Int? = null, onClick: () -> Unit) =
    FilledIconToggleButton(
        isSelected,
        { onClick() },
        Modifier.size(BUTTON_HEIGHT),
        colors = IconButtonDefaults.filledIconToggleButtonColors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            checkedContainerColor = MaterialTheme.colorScheme.primary,
            checkedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Icon(painterResource(tool.icon), stringResource(tool.label))
            if (color != null) {
                val edge = with(MaterialTheme.colorScheme) { if (isSelected) onPrimary else outline }
                CurrentColor(color, edge, Modifier.align(Alignment.BottomEnd).padding(4.dp).size(12.dp))
            }
        }
    }

private val BAR_WIDTH = 48.dp
private val PAGE_BUTTON_WIDTH = 40.dp
private val OUTLINE_WIDTH = 2.dp
private const val OUTLINE_STEPS = 12

/** Null for the usual size. */
val LocalButtonWidth = compositionLocalOf<Dp?> { null }

/** Whether light and dark are swapped on the page on screen. */
val LocalInvertsPage = compositionLocalOf { false }

/** The space is for the page. */
@Composable
fun CompactButtons(content: @Composable () -> Unit) = CompositionLocalProvider(
    LocalButtonWidth provides if (isWide()) 40.dp else 34.dp,
    LocalMinimumInteractiveComponentSize provides Dp.Unspecified,
    content = content,
)

/** A row that scrolls if there isn't enough space. */
@Composable
private fun ToolLine(content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    Row(Modifier.fadingEnds(scroll, isVertical = false).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) { content() }
}

/** Surrounds what is drawn with the opposite of its color, to tell it apart from the page, which can be light in the dark theme. */
@Composable
private fun Modifier.outlined(): Modifier {
    val paper = Color(PagePainter.inverted(Color.White.toArgb(), isDarkTheme()))
    val shape = rememberGraphicsLayer()
    return drawWithContent {
        shape.colorFilter = ColorFilter.tint(paper)
        shape.record { this@drawWithContent.drawContent() }
        for (step in 0 until OUTLINE_STEPS) {
            val angle = 2 * PI.toFloat() * step / OUTLINE_STEPS
            translate(cos(angle) * OUTLINE_WIDTH.toPx(), sin(angle) * OUTLINE_WIDTH.toPx()) { drawLayer(shape) }
        }
        drawContent()
    }
}

/** Shows that there is more to scroll to. */
private fun Modifier.fadingEnds(scroll: ScrollState, isVertical: Boolean) =
    graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        val length = if (isVertical) size.height else size.width
        val fade = (24.dp.toPx() / length).coerceAtMost(0.5f)
        val isMirrored = !isVertical && layoutDirection == LayoutDirection.Rtl
        val (hasBefore, hasAfter) = Pair(scroll.canScrollBackward, scroll.canScrollForward).let { if (isMirrored) it.second to it.first else it }
        val stops = arrayOf(
            0f to if (hasBefore) Color.Transparent else Color.Black,
            fade to Color.Black,
            1 - fade to Color.Black,
            1f to if (hasAfter) Color.Transparent else Color.Black,
        )
        val brush = if (isVertical) Brush.verticalGradient(*stops) else Brush.horizontalGradient(*stops)
        if (hasBefore || hasAfter) drawRect(brush, blendMode = BlendMode.DstIn)
    }

@Composable
fun HistoryButtons(editor: EditorViewModel, layout: NoteLayout?) {
    ActionButton(R.drawable.ic_undo, R.string.undo, editor.canUndo) { editor.undo()?.let { layout?.showChange(it) } }
    ActionButton(R.drawable.ic_redo, R.string.redo, editor.canRedo) { editor.redo()?.let { layout?.showChange(it) } }
}

/** The number of pages may have changed too. */
fun NoteLayout.showChange(page: Int) {
    update()
    pages.showPage(page)
}

@Composable
private fun Thickness(editor: EditorViewModel, settings: Settings) {
    val tool = editor.tool
    val name = stringResource(R.string.thickness)
    Row(Modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_line_weight), contentDescription = null)
        CompactSlider(
            editor.size,
            { settings.setSize(tool, it.roundToInt().toFloat()) },
            tool.sizes,
            Modifier.weight(1f).semantics { contentDescription = name },
        )
        Text("${editor.size.roundToInt()}", Modifier.widthIn(min = 24.dp), style = MaterialTheme.typography.labelLarge)
    }
}

/** [current] is null if there isn't one, such as when several strokes are selected. */
@Composable
private fun Colors(presets: List<Int>, current: Int?, settings: Settings, onSelect: (Int) -> Unit) {
    var isPicking by remember { mutableStateOf(false) }
    val opaque = presets.map { it or Color.Black.toArgb() }
    val colors = opaque + settings.recentColors.filterNot { it in opaque }
    colors.forEachIndexed { index, color ->
        ColorButton(index, color, color == current?.or(Color.Black.toArgb())) { onSelect(color) }
    }
    ActionButton(R.drawable.ic_palette, R.string.more_colors) { isPicking = true }
    if (isPicking) {
        ColorPicker(current ?: opaque.first(), onDismiss = { isPicking = false }) {
            isPicking = false
            settings.addRecentColor(it)
            onSelect(it)
        }
    }
}

@Composable
private fun ColorButton(index: Int, color: Int, isSelected: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.color, index + 1)
    // As it looks on the page
    val visible = PagePainter.inverted(color, LocalInvertsPage.current).let { if (isGray()) PagePainter.gray(it) else it }
    val ring = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
    Box(
        Modifier
            .size(LocalButtonWidth.current ?: 48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = label
                selected = isSelected
            }
            .border(3.dp, ring, CircleShape)
            .padding(if (LocalButtonWidth.current != null) 6.dp else 8.dp)
            .background(Color(visible), CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
    )
}

@Composable
fun ColorPicker(initial: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val start = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var saturation by remember { mutableFloatStateOf(start[1]) }
    var brightness by remember { mutableFloatStateOf(start[2]) }
    // The others can't be told apart on a screen without colors
    val onlyGrays = isGray()
    val color = Color.hsv(hue.coerceIn(0f, 360f), if (onlyGrays) 0f else saturation, brightness)

    @Composable
    fun Channel(@StringRes label: Int, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
        val name = stringResource(label)
        Text(name, style = MaterialTheme.typography.labelLarge)
        CompactSlider(value, onChange, range, Modifier.semantics { contentDescription = name })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton({ onPick(color.toArgb()) }) { Text(stringResource(R.string.use_color)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.more_colors)) },
        text = {
            Column {
                Box(Modifier.fillMaxWidth().height(56.dp).background(color, MaterialTheme.shapes.large))
                if (!onlyGrays) {
                    Channel(R.string.hue, hue, 0f..360f) { hue = it }
                    Channel(R.string.saturation, saturation, 0f..1f) { saturation = it }
                }
                Channel(R.string.brightness, brightness, 0f..1f) { brightness = it }
            }
        },
    )
}

@Composable
private fun SelectionOptions(editor: EditorViewModel, selection: PageSelection, settings: Settings) {
    val context = LocalContext.current
    var isAsking by remember { mutableStateOf(false) }
    val fonts = noteFonts()
    val passage = editor.passage
    val askAi = @Composable { ActionButton(R.drawable.ic_ask_ai, R.string.ask_ai) { isAsking = true } }
    if (passage == null) askAi()
    if (isAsking) {
        AssistantSheet(
            takePicture = { editor.selectedPicture(fonts) },
            onAnswer = { task, answer -> editor.addMarginNote(selection.page, MarginNote(task, answer, selection.area)) },
            onClose = { isAsking = false },
        )
    }
    passage?.let { PassageOptions(editor, it, settings, askAi) }
    if (selection.selection.isEmpty) return
    ActionButton(R.drawable.ic_content_cut, R.string.cut) { editor.copySelection(context, isCut = true) }
    ActionButton(R.drawable.ic_content_copy, R.string.copy) { editor.copySelection(context, isCut = false) }
    ActionButton(R.drawable.ic_library_add, R.string.duplicate, onClick = editor::duplicateSelection)
    ActionButton(R.drawable.ic_delete, R.string.delete, onClick = editor::deleteSelection)
    if (selection.selection.strokes.isNotEmpty()) {
        var isConverting by remember { mutableStateOf(false) }
        ActionButton(R.drawable.ic_abc, R.string.convert_to_text) { isConverting = true }
        if (isConverting) HandwritingSheet({ editor.convertSelection(fonts, it) }) { isConverting = false }
        Colors(Tool.ShapePen.colors(settings.prefersGray), null, settings, editor::selectColor)
    }
    editor.changes
    val image = editor.selectedImage() ?: return
    var isOpen by remember { mutableStateOf(false) }
    Box {
        ActionButton(R.drawable.ic_more_vert, R.string.more) { isOpen = true }
        Menu(isOpen, { isOpen = false }) {
            MenuItem(R.drawable.ic_wallpaper, R.string.use_as_background) {
                isOpen = false
                editor.useAsBackground()
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.invert_in_dark_theme)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_invert_colors), contentDescription = null) },
                trailingIcon = { Checkbox(image.isInvertible, onCheckedChange = null) },
                onClick = { editor.setInvertible(!image.isInvertible) },
            )
        }
    }
}

/** For the text of a PDF. */
@Composable
private fun PassageOptions(editor: EditorViewModel, passage: Passage, settings: Settings, askAi: @Composable () -> Unit) {
    val context = LocalContext.current
    var isLookingUp by remember(passage) { mutableStateOf(false) }
    if (isLookingUp) DefinitionSheet(passage.text, language = null) { isLookingUp = false }
    // What is used the most is first, like in the other books
    val canWrite = editor.note?.isReadOnly == false
    if (canWrite) ActionButton(R.drawable.ic_ink_highlighter, R.string.highlighter) { editor.highlightPassage(settings.color(Tool.Highlighter)) }
    ActionButton(R.drawable.ic_content_copy, R.string.copy) { copy(context, passage.text) }
    if (editor.isBook) ActionButton(R.drawable.ic_crop, R.string.crop, onClick = editor::cropPassage)
    askAi()
    if (canWrite) ActionButton(R.drawable.ic_format_underlined, R.string.underline) { editor.underlinePassage(settings.color(Tool.BallpointPen)) }
    ActionButton(R.drawable.ic_dictionary, R.string.dictionary) { isLookingUp = true }
}

@Composable
private fun TextOptions(input: TextInput, format: Map<String, Any>) {
    @Composable
    fun Toggle(@DrawableRes icon: Int, label: String, isOn: Boolean, onClick: () -> Unit) {
        IconToggleButton(isOn, { onClick() }) { Icon(painterResource(icon), label) }
    }

    @Composable
    fun Style(@DrawableRes icon: Int, @StringRes label: Int, name: String) =
        Toggle(icon, stringResource(label), format[name] == true) { input.toggle(name, true) }

    @Composable
    fun Block(@DrawableRes icon: Int, @StringRes label: Int, name: String, value: Any) =
        Toggle(icon, stringResource(label), format[name] == value) { input.toggleLine(name, value) }

    Style(R.drawable.ic_format_bold, R.string.bold, "bold")
    Style(R.drawable.ic_format_italic, R.string.italic, "italic")
    Style(R.drawable.ic_format_underlined, R.string.underline, "underline")
    Style(R.drawable.ic_strikethrough_s, R.string.strikethrough, "strike")
    Style(R.drawable.ic_code, R.string.inline_code, "code")
    TextColorButton(input)
    val headings = listOf(R.drawable.ic_format_h1, R.drawable.ic_format_h2, R.drawable.ic_format_h3)
    headings.forEachIndexed { index, icon ->
        val level = (format["header"] as? Number)?.toInt()
        Toggle(icon, stringResource(R.string.heading, index + 1), level == index + 1) {
            input.toggleLine("header", index + 1)
        }
    }
    Block(R.drawable.ic_format_list_bulleted, R.string.bulleted_list, "list", "bullet")
    Block(R.drawable.ic_format_list_numbered, R.string.numbered_list, "list", "ordered")
    // The second time marks the task as done, and the third one takes it out of the list
    val isTask = format["list"] == "unchecked" || format["list"] == "checked"
    Toggle(R.drawable.ic_checklist, stringResource(R.string.checklist), isTask) {
        input.toggleLine("list", if (isTask) "checked" else "unchecked")
    }
    Block(R.drawable.ic_format_quote, R.string.quote, "blockquote", true)
    Block(R.drawable.ic_data_object, R.string.code_block, "code-block", true)
    ActionButton(R.drawable.ic_format_indent_decrease, R.string.decrease_indent) { input.indent(-1) }
    ActionButton(R.drawable.ic_format_indent_increase, R.string.increase_indent) { input.indent(1) }
}

@Composable
private fun TextColorButton(input: TextInput) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        ActionButton(R.drawable.ic_palette, R.string.more_colors) { isOpen = true }
        Menu(isOpen, { isOpen = false }) {
            Row(Modifier.padding(horizontal = 8.dp).horizontalScroll(rememberScrollState())) {
                Tool.BallpointPen.colors(isGray()).forEachIndexed { index, color ->
                    ColorButton(index, color, isSelected = false) {
                        isOpen = false
                        input.toggle("color", "#%08X".format(color))
                    }
                }
            }
        }
    }
}

private val Tool.icon
    get() = when (this) {
        Tool.FountainPen -> R.drawable.ic_ink_pen
        Tool.BallpointPen -> R.drawable.ic_stylus
        Tool.Pencil -> R.drawable.ic_edit
        Tool.Highlighter -> R.drawable.ic_ink_highlighter
        Tool.ShapePen -> R.drawable.ic_shapes
        Tool.Eraser -> R.drawable.ic_ink_eraser
        Tool.Select -> R.drawable.ic_lasso_select
        Tool.Laser -> R.drawable.ic_stylus_laser_pointer
        Tool.Text -> R.drawable.ic_text_fields
    }

private val Tool.label
    get() = when (this) {
        Tool.FountainPen -> R.string.fountain_pen
        Tool.BallpointPen -> R.string.ballpoint_pen
        Tool.Pencil -> R.string.pencil
        Tool.Highlighter -> R.string.highlighter
        Tool.ShapePen -> R.string.shape_pen
        Tool.Eraser -> R.string.eraser
        Tool.Select -> R.string.select
        Tool.Laser -> R.string.laser_pointer
        Tool.Text -> R.string.type_text
    }
