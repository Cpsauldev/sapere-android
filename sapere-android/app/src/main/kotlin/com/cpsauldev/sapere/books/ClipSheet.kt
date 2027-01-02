package com.cpsauldev.sapere.books

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.MainActivity
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.core.BookLink
import com.cpsauldev.sapere.core.Clipping
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.NoteFonts
import com.cpsauldev.sapere.core.addClipping
import com.cpsauldev.sapere.editor.NoteClipboard
import com.cpsauldev.sapere.noteFonts
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A part of a book that the person has cut out, which goes to a note. */
class Cutting(
    /** A PNG. */
    val picture: ByteArray,
    /** See [Clipping.share]. */
    val share: Float,
    val link: BookLink,
)

internal fun Bitmap.toPng(): ByteArray =
    ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

/** Where something is in a [book], for the person and for the app. [page] is the one of a PDF, from 0. */
suspend fun BookStore.linkTo(context: Context, book: Book, place: String, progress: Float, page: Int? = null, area: RectF? = null): BookLink {
    val where = if (page == null) {
        context.getString(R.string.zoom, (progress * 100).roundToInt())
    } else {
        context.getString(R.string.page_number, page + 1)
    }
    return BookLink(book.id, contentOf(book.id), "${book.title} · $where", place, area)
}

/** The book of a link, which can have another identifier if it's from another device. Null if it isn't here. */
suspend fun BookStore.find(link: BookLink): Book? {
    load()
    this[link.book]?.let { return it }
    if (link.content.isEmpty()) return null
    return books.orEmpty().map { it.id }.find { contentOf(it) == link.content }?.let(::get)
}

/** Puts a part of a book where a note can paste it. */
suspend fun copyCutting(context: Context, cutting: Cutting, fonts: NoteFonts) {
    val copied = withContext(Dispatchers.Default) {
        Note.create().use { note ->
            val (page, image) = note.addClipping(0, 0, Clipping(cutting.picture, cutting.share, cutting.link), fonts) ?: return@use null
            note.bounds(page, image)?.let { note.copy(page, image) to it }
        }
    } ?: return
    NoteClipboard.copy(context, copied.first, mapOf(0 to cutting.picture), copied.second, isCut = true)
}

/** Tells that something was added to a [note], which can be opened from there. */
suspend fun SnackbarHostState.tellSent(context: Context, note: File) {
    val message = context.getString(R.string.clipping_sent, note.nameWithoutExtension)
    val answer = showSnackbar(message, context.getString(R.string.open), duration = SnackbarDuration.Long)
    if (answer == SnackbarResult.ActionPerformed) MainActivity.openNote(context, note)
}

/** Asks for the note where a part of a book goes. [onSent] gets it once it's there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipSheet(cutting: Cutting, title: String, onClose: () -> Unit, onSent: (File) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val settings = Settings.of(context)
    val store = NoteStore.of(context)
    val fonts = noteFonts()
    val scope = rememberCoroutineScope()
    val notes by produceState<List<File>?>(null) { value = store.change { list().filter(::canAdd) } }
    // Null is a new one
    var chosen by remember { mutableStateOf<File?>(null) }
    var hasChosen by remember { mutableStateOf(false) }
    var isSending by remember { mutableStateOf(false) }
    val target = if (hasChosen) chosen else notes?.firstOrNull()

    fun send() {
        isSending = true
        scope.launch {
            try {
                val clipping = Clipping(cutting.picture, cutting.share, cutting.link.takeIf { settings.linksClippings })
                val note = target ?: store.change { create(title, settings.paper) }
                store.send(note, clipping, fonts)
                onSent(note)
            } catch (_: IOException) {
                isSending = false
                Toast.makeText(context, resources.getString(R.string.clipping_not_sent), Toast.LENGTH_LONG).show()
            }
        }
    }

    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val found = notes ?: return@ModalBottomSheet
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
            Text(stringResource(R.string.send_clipping), Modifier.padding(12.dp, 0.dp, 12.dp, 8.dp), style = MaterialTheme.typography.titleLarge)
            LazyColumn(Modifier.weight(1f, fill = false)) {
                item {
                    Target(R.drawable.ic_add, stringResource(R.string.new_note), title, target == null) {
                        chosen = null
                        hasChosen = true
                    }
                }
                items(found, { it.path }) { note ->
                    val folder = store.pathOf(note).substringBeforeLast('/', "")
                    val details = if (note == found.first()) stringResource(R.string.last_used_note) else folder
                    Target(R.drawable.ic_book_2, note.nameWithoutExtension, details, note == target) {
                        chosen = note
                        hasChosen = true
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .toggleable(settings.linksClippings, role = Role.Switch) { settings.linksClippings = it }
                    .padding(12.dp, 8.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.link_to_page), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.link_to_page_details),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Switch(settings.linksClippings, onCheckedChange = null)
            }
            Button(::send, Modifier.align(Alignment.End).padding(12.dp, 8.dp), enabled = !isSending) { Text(stringResource(R.string.send)) }
        }
    }
}

@Composable
private fun Target(@DrawableRes icon: Int, name: String, details: String, isChosen: Boolean, onClick: () -> Unit) = Surface(
    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).selectable(isChosen, role = Role.RadioButton, onClick = onClick),
    color = with(MaterialTheme.colorScheme) { if (isChosen) secondaryContainer else surfaceContainerLow },
    shape = MaterialTheme.shapes.medium,
) {
    Row(Modifier.heightIn(min = 56.dp).padding(12.dp, 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null)
        Column {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            if (details.isNotEmpty()) {
                Text(
                    details,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
