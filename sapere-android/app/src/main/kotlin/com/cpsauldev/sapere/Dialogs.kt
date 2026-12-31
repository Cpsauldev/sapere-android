package com.cpsauldev.sapere

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import kotlinx.coroutines.launch

/** Asks for the name of a note or a folder. */
@Composable
fun NameDialog(
    @StringRes title: Int,
    initial: String,
    onDismiss: () -> Unit,
    /** What else there is to choose. */
    options: @Composable () -> Unit = {},
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
    }
    val focus = remember { FocusRequester() }
    fun confirm() {
        if (name.text.isNotBlank()) onConfirm(name.text)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column {
                OutlinedTextField(
                    name,
                    { name = it },
                    Modifier.fillMaxWidth().focusRequester(focus),
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                )
                options()
            }
            LaunchedEffect(focus) { focus.requestFocus() }
        },
        confirmButton = {
            TextButton(::confirm, enabled = name.text.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Buttons that are together, to choose one. Those that don't fit go below. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> Choice(options: List<T>, selected: T, onSelect: (T) -> Unit, label: @Composable (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { index, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { onSelect(option) },
                modifier = Modifier.semantics { role = Role.RadioButton },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) { label(option) }
        }
    }
}

/** Shares notes in another format, or saves them where the person chooses. [page] is the one for a picture. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExportSheet(
    store: NoteStore,
    notes: List<File>,
    page: Int,
    /** Instead of the name of the only note. */
    title: String? = null,
    onClose: () -> Unit,
    onFail: () -> Unit,
) {
    val context = LocalContext.current
    val exporter = Exporter(store, noteFonts(), Settings.of(context).exportsPageNumbers)
    val scope = rememberCoroutineScope()
    var format by rememberSaveable { mutableStateOf(ExportFormat.Pdf) }
    var isWorking by remember { mutableStateOf(false) }

    fun export(action: Exporter.() -> Unit, then: () -> Unit = {}) {
        isWorking = true
        scope.launch {
            try {
                // After the changes that are still being saved
                store.change { exporter.action() }
                then()
                onClose()
            } catch (_: IOException) {
                onFail()
            } catch (_: SecurityException) {
                onFail()
            }
        }
    }

    val saveOne = rememberLauncherForActivityResult(CreateDocument("*/*")) { place ->
        if (place != null) export({ exportTo(context, place, notes.single(), format, page) })
    }
    val saveAll = rememberLauncherForActivityResult(OpenDocumentTree()) { folder ->
        if (folder != null) {
            export({ notes.forEach { exportTo(context, newFile(context, folder, it, format), it, format, page) } })
        }
    }

    ModalBottomSheet(onClose) {
        Column(Modifier.fillMaxWidth().padding(24.dp, 0.dp, 24.dp, 24.dp), Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.export), style = MaterialTheme.typography.titleLarge)
            Choice(ExportFormat.entries, format, { format = it }) { Text(it.extension.uppercase()) }
            val explanation = when (format) {
                ExportFormat.Pdf -> R.string.export_pdf
                ExportFormat.Picture -> if (notes.size == 1) R.string.export_picture else R.string.export_pictures
                ExportFormat.Archive -> R.string.export_archive
            }
            Text(stringResource(explanation), style = MaterialTheme.typography.bodyMedium)
            if (isWorking) Working()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        var files = emptyList<File>()
                        export({ files = exportToShare(context, notes, format, page, title) }) { share(context, files, format) }
                    },
                    enabled = !isWorking,
                ) { Text(stringResource(R.string.share)) }
                FilledTonalButton(
                    onClick = {
                        if (notes.size == 1) {
                            saveOne.launch("${title ?: notes.single().nameWithoutExtension}.${format.extension}")
                        } else {
                            saveAll.launch(null)
                        }
                    },
                    enabled = !isWorking,
                ) { Text(stringResource(R.string.save_to_device)) }
            }
        }
    }
}

/** Creates a file in the [folder] that the person chose. */
private fun newFile(context: Context, folder: Uri, note: File, format: ExportFormat): Uri {
    val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
    val name = "${note.nameWithoutExtension}.${format.extension}"
    return DocumentsContract.createDocument(context.contentResolver, parent, format.type, name)
        ?: throw IOException("Couldn't create $name")
}

/** Something takes a while. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Working() {
    if (Settings.of(LocalContext.current).isEink) {
        Text(stringResource(R.string.preparing))
    } else {
        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
    }
}

/** On electronic ink it's only black and white, so that it can open sooner. */
@Composable
fun Menu(isOpen: Boolean, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (!Settings.of(LocalContext.current).isEink) return DropdownMenu(isOpen, onClose, content = content)
    DropdownMenu(
        isOpen,
        onClose,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        // There are no shadows without grays
        shadowElevation = 0.dp,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface),
    ) {
        val view = LocalView.current
        SideEffect { Eink.setMode(view, ScreenMode.Quick) }
        content()
    }
}
