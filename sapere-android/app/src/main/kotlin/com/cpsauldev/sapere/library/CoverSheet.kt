package com.cpsauldev.sapere.library

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cpsauldev.sapere.Choice
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.inGrays
import com.cpsauldev.sapere.readAll
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.core.DOT_JOURNAL
import com.cpsauldev.sapere.core.Cover
import com.cpsauldev.sapere.core.CoverDesign
import com.cpsauldev.sapere.core.openPicture
import com.cpsauldev.sapere.editor.ActionButton
import com.cpsauldev.sapere.editor.ColorPicker
import com.cpsauldev.sapere.editor.PATTERNS
import com.cpsauldev.sapere.editor.PaperPicture
import com.cpsauldev.sapere.isWide
import com.cpsauldev.sapere.windowWidth
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The papers of a new note. The last one is a whole set of pages. */
private val TEMPLATES = PATTERNS + (DOT_JOURNAL to R.string.dot_journal)

private val COLORS = listOf(
    0xFF31487A, 0xFF1F6F78, 0xFF3F7D4E, 0xFFA3B18A, 0xFFE0A93B, 0xFFD9743F, 0xFFB23A48, 0xFFD88C9A, 0xFF6D4C7D, 0xFF7A5C45, 0xFF2F3136,
).map { it.toInt() }

private val OPTION_WIDTH = 112.dp
private val OPTION_SPACE = 12.dp
private val WINDOW_MARGIN = 24.dp
/** Five designs in a row. */
private val WINDOW_WIDTH = OPTION_WIDTH * 5 + OPTION_SPACE * 4 + 48.dp

/** What the person chose. A new photo isn't in a file yet. */
class CoverChoice(val cover: Cover?, val photo: ByteArray?)

/** Chooses the cover of one or more notes. [photo] is the one that the note has now. */
@Composable
fun CoverSheet(title: String, initial: Cover?, photo: ImageBitmap?, onClose: () -> Unit, onChoose: (CoverChoice) -> Unit) {
    val settings = Settings.of(LocalContext.current)
    var isForNewNotes by remember { mutableStateOf(false) }
    CoverOptions(
        heading = R.string.cover,
        title = title,
        initial = initial,
        photo = photo,
        confirm = R.string.save,
        onClose = onClose,
        onConfirm = {
            if (isForNewNotes) settings.rememberCover(it.cover)
            onChoose(it)
        },
    ) { cover ->
        if (cover.isReusable) Toggle(R.string.cover_for_new_notes, isForNewNotes) { isForNewNotes = it }
    }
}

/** Chooses the cover of a new note, or none, and its paper, starting with the last choices. [asksName] also shows its name to change it. */
@Composable
fun NewNoteSheet(initialName: String, asksName: Boolean, onClose: () -> Unit, onCreate: (String, CoverChoice) -> Unit) {
    val settings = Settings.of(LocalContext.current)
    var name by rememberSaveable { mutableStateOf(initialName) }
    var paper by remember { mutableStateOf(settings.paper) }
    var part by rememberSaveable { mutableStateOf(NewNotePart.Cover) }
    val papers = rememberOptionsScroll(TEMPLATES.indexOfFirst { it.first == paper.pattern })
    CoverOptions(
        heading = R.string.new_note,
        title = name,
        initial = remember { settings.cover },
        photo = null,
        confirm = R.string.create,
        canConfirm = name.isNotBlank(),
        onClose = onClose,
        onConfirm = {
            settings.rememberCover(it.cover)
            // New notes have the last one
            settings.paper = paper
            onCreate(name, it)
        },
        top = {
            if (asksName) {
                OutlinedTextField(
                    name,
                    { name = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                )
            }
            Choice(NewNotePart.entries, part, { part = it }) { Text(stringResource(it.label)) }
        },
        insteadOfCover = if (part == NewNotePart.Cover) null else {
            {
                Options(papers) {
                    for ((pattern, label) in TEMPLATES) {
                        val option = paper.copy(pattern = pattern)
                        Option(stringResource(label), option == paper, { paper = option }) {
                            PaperPicture(option, Modifier.matchParentSize())
                        }
                    }
                }
            }
        },
    )
}

private enum class NewNotePart(val label: Int) { Cover(R.string.cover), Paper(R.string.paper) }

/** A photo belongs to its note. */
private val Cover?.isReusable get() = this?.design != CoverDesign.Photo

private fun Settings.rememberCover(chosen: Cover?) {
    if (chosen.isReusable) cover = chosen
}

@Composable
private fun CoverOptions(
    heading: Int,
    title: String,
    initial: Cover?,
    photo: ImageBitmap?,
    confirm: Int,
    canConfirm: Boolean = true,
    onClose: () -> Unit,
    onConfirm: (CoverChoice) -> Unit,
    top: @Composable () -> Unit = {},
    /** What to choose now, if it isn't the cover. */
    insteadOfCover: (@Composable () -> Unit)? = null,
    bottom: @Composable (Cover?) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cover by remember { mutableStateOf(initial) }
    var color by remember { mutableStateOf(initial?.color ?: COLORS.first()) }
    var showsTitle by remember { mutableStateOf(initial?.showsTitle ?: true) }
    var picture by remember { mutableStateOf(photo) }
    var newPhoto by remember { mutableStateOf<ByteArray?>(null) }
    var isPicking by remember { mutableStateOf(false) }

    val pickPhoto = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val (contents, bitmap) = readPhoto(context, uri) ?: return@launch
            newPhoto = contents
            picture = bitmap
            cover = Cover(CoverDesign.Photo, color, showsTitle)
        }
    }

    // After the one without a cover and the photo
    val designs = rememberOptionsScroll(if (initial == null || !initial.isReusable) 0 else initial.design.ordinal + 2)

    CoverPanel(
        floats(),
        onClose,
        button = { modifier ->
            Button(
                {
                    val isPhoto = cover?.design == CoverDesign.Photo
                    onConfirm(CoverChoice(cover, if (isPhoto) newPhoto else null))
                },
                modifier,
                enabled = canConfirm,
            ) { Text(stringResource(confirm)) }
        },
    ) {
        Text(stringResource(heading), style = MaterialTheme.typography.titleLarge)
        top()
        if (insteadOfCover != null) {
            insteadOfCover()
            return@CoverPanel
        }
        Options(designs) {
            Option(stringResource(R.string.cover_none), cover == null, { cover = null }) {
                Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.surfaceContainerLowest), Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_block), contentDescription = null)
                }
            }
            Option(stringResource(R.string.cover_photo), cover?.design == CoverDesign.Photo, {
                pickPhoto.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            }) {
                val shown = Cover(CoverDesign.Photo, color, showsTitle)
                if (picture != null) CoverView(shown, title, picture, Modifier.matchParentSize())
                else Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.surfaceContainerLowest), Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_photo_library), contentDescription = null)
                }
            }
            for (design in CoverDesign.entries - CoverDesign.Photo) {
                val option = Cover(design, color, showsTitle)
                Option(stringResource(design.label), cover?.design == design, { cover = option }) {
                    CoverView(option, title, photo = null, Modifier.matchParentSize())
                }
            }
        }
        if (cover != null && cover?.design != CoverDesign.Photo) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                fun choose(chosen: Int) {
                    color = chosen
                    cover = cover?.copy(color = chosen)
                }
                (COLORS + listOf(color).filter { it !in COLORS }).forEachIndexed { index, option ->
                    Swatch(option, stringResource(R.string.color, index + 1), option == color) { choose(option) }
                }
                ActionButton(R.drawable.ic_add, R.string.more_colors) { isPicking = true }
                if (isPicking) {
                    ColorPicker(color, { isPicking = false }) {
                        isPicking = false
                        choose(it)
                    }
                }
            }
        }
        if (cover != null) {
            Toggle(R.string.cover_title, showsTitle) {
                showsTitle = it
                cover = cover?.copy(showsTitle = it)
            }
        }
        bottom(cover)
    }
}

/** Reaching the bottom of a big screen is uncomfortable, and electronic ink can't slide a sheet well. */
@Composable
private fun floats() = isWide() || Settings.of(LocalContext.current).isEink

/** The [chosen] option is on screen from the start, after the one before it. */
@Composable
private fun rememberOptionsScroll(chosen: Int): ScrollState {
    val step = with(LocalDensity.current) { (OPTION_WIDTH + OPTION_SPACE).roundToPx() }
    return rememberScrollState((chosen - 1).coerceAtLeast(0) * step)
}

@Composable
private fun Options(scroll: ScrollState, content: @Composable () -> Unit) {
    // With enough space all of them are visible
    if (floats() && windowWidth() >= WINDOW_WIDTH + WINDOW_MARGIN * 2) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(OPTION_SPACE), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    } else {
        Row(Modifier.horizontalScroll(scroll), Arrangement.spacedBy(OPTION_SPACE)) { content() }
    }
}

/** A window in the middle of the screen if it [floats], or else a sheet at the bottom, which is closer to the thumb. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CoverPanel(
    floats: Boolean,
    onClose: () -> Unit,
    button: @Composable (Modifier) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!floats) {
        ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 24.dp),
                Arrangement.spacedBy(16.dp),
            ) {
                content()
                button(Modifier.fillMaxWidth().padding(bottom = 16.dp))
            }
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    val isEink = Settings.of(LocalContext.current).isEink
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.padding(WINDOW_MARGIN).widthIn(max = WINDOW_WIDTH),
            MaterialTheme.shapes.extraLarge,
            color = if (isEink) colors.surface else colors.surfaceContainerHigh,
            // There are no shadows without grays
            border = if (isEink) BorderStroke(2.dp, colors.onSurface) else null,
        ) {
            Column(Modifier.padding(24.dp), Arrangement.spacedBy(16.dp)) {
                // The buttons stay on screen
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    Arrangement.spacedBy(16.dp),
                    content = content,
                )
                Row(Modifier.align(Alignment.End), Arrangement.spacedBy(8.dp)) {
                    TextButton(onClose) { Text(stringResource(R.string.cancel)) }
                    button(Modifier)
                }
            }
        }
    }
}

private val CoverDesign.label
    get() = when (this) {
        CoverDesign.Plain -> R.string.cover_plain
        CoverDesign.Band -> R.string.cover_band
        CoverDesign.Stripes -> R.string.cover_stripes
        CoverDesign.Dots -> R.string.cover_dots
        CoverDesign.Squares -> R.string.cover_squares
        CoverDesign.Waves -> R.string.cover_waves
        CoverDesign.Triangles -> R.string.cover_triangles
        CoverDesign.Leaves -> R.string.cover_leaves
        CoverDesign.Photo -> R.string.cover_photo
    }

@Composable
private fun Option(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.width(OPTION_WIDTH).clip(MaterialTheme.shapes.medium).semantics { selected = isSelected }.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(PAGE_RATIO)
                .clip(MaterialTheme.shapes.medium)
                .border(if (isSelected) 3.dp else 1.dp, if (isSelected) colors.primary else colors.outlineVariant, MaterialTheme.shapes.medium),
            content = content,
        )
        Text(label, Modifier.padding(4.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Swatch(color: Int, label: String, isSelected: Boolean, onClick: () -> Unit) {
    val ring = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .semantics { contentDescription = label; selected = isSelected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(4.dp)
            .border(3.dp, ring, CircleShape)
            .padding(5.dp)
            .inGrays()
            .background(Color(color), CircleShape),
    )
}

@Composable
private fun Toggle(label: Int, isOn: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(isOn, role = Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(isOn, onCheckedChange = null)
    }
}

private suspend fun readPhoto(context: Context, uri: Uri): Pair<ByteArray, ImageBitmap>? = withContext(Dispatchers.IO) {
    try {
        val contents = context.contentResolver.openInputStream(uri)?.use { it.readAll() }
        contents?.let(::openPicture)?.let { contents to it.asImageBitmap() }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}
