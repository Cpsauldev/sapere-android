package com.cpsauldev.sapere.backup

import android.content.ActivityNotFoundException
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Working
import com.cpsauldev.sapere.vault.Envelope
import com.cpsauldev.sapere.vault.MIN_PASSWORD_LENGTH
import com.cpsauldev.sapere.vault.PasswordDialog
import com.cpsauldev.sapere.vault.PasswordField
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Any type, because each app says a different one for the same file. */
private const val ANY = "*/*"

/** Without a type of its own, apps would add another extension to the name. */
private const val UNKNOWN = "application/octet-stream"

/** Explains the automatic backup, asks for its password, and then for where to save it. */
@Composable
fun BackupDialog(backups: Backups, onClose: () -> Unit) {
    var isEncrypted by rememberSaveable { mutableStateOf(backups.place?.isEncrypted ?: true) }
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()

    fun placeChosen(uri: Uri?) {
        isBusy = uri != null
        if (uri == null) return
        scope.launch {
            try {
                backups.start(uri, isEncrypted)
                backups.request()
                onClose()
            } catch (error: CancellationException) {
                throw error
            } catch (_: RuntimeException) {
                // From the app that has the file, which may not let this one keep using it
                problem = R.string.backup_place_failed
            }
            isBusy = false
        }
    }
    val placePicker = rememberLauncherForActivityResult(CreateDocument(UNKNOWN), ::placeChosen)

    fun next() {
        if (isBusy) return
        problem = when {
            !isEncrypted -> null
            password.length < MIN_PASSWORD_LENGTH -> R.string.password_too_short
            password != repeated -> R.string.passwords_differ
            else -> null
        }
        if (problem != null) return
        isBusy = true
        scope.launch {
            try {
                backups.prepare(password.takeIf { isEncrypted })
                placePicker.launch(if (isEncrypted) "Sapere.sapere" else "Sapere.zip")
            } catch (_: IOException) {
                isBusy = false
                problem = R.string.vault_failed
            } catch (_: ActivityNotFoundException) {
                isBusy = false
                problem = R.string.backup_place_failed
            }
        }
    }

    PasswordDialog(R.string.backup_automatic, R.string.next, isBusy, problem, ::next, onClose) {
        Text(stringResource(R.string.backup_explanation))
        Row(
            Modifier.fillMaxWidth().toggleable(isEncrypted, enabled = !isBusy, role = Role.Switch) { isEncrypted = it }
                .padding(vertical = 8.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.backup_encrypt), Modifier.weight(1f))
            Switch(isEncrypted, onCheckedChange = null)
        }
        if (isEncrypted) {
            PasswordField(password, { password = it }, R.string.password)
            PasswordField(repeated, { repeated = it }, R.string.repeat_password, onDone = ::next)
            Text(stringResource(R.string.backup_password_warning))
        }
    }
}

/** Returns what asks for a backup and restores it. */
@Composable
fun rememberRestoring(backups: Backups): () -> Unit {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var locked by remember { mutableStateOf<Pair<Uri, Envelope>?>(null) }
    var isRestoring by remember { mutableStateOf(false) }

    fun restore(uri: Uri, secret: ByteArray?) {
        isRestoring = true
        scope.launch {
            val message = try {
                resources.getString(R.string.backup_restored, backups.restore(uri, secret))
            } catch (_: IOException) {
                resources.getString(R.string.backup_not_restored)
            }
            isRestoring = false
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isRestoring = true
        scope.launch {
            try {
                val envelope = backups.envelopeOf(uri)
                if (envelope == null) {
                    restore(uri, null)
                } else {
                    isRestoring = false
                    locked = uri to envelope
                }
            } catch (_: IOException) {
                isRestoring = false
                Toast.makeText(context, R.string.backup_not_restored, Toast.LENGTH_LONG).show()
            }
        }
    }
    locked?.let { (uri, envelope) ->
        UnlockDialog(backups, envelope, onDismiss = { locked = null }) {
            locked = null
            restore(uri, it)
        }
    }
    if (isRestoring) RestoringDialog()
    return {
        try {
            picker.launch(arrayOf(ANY))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.backup_not_restored, Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
private fun UnlockDialog(backups: Backups, envelope: Envelope, onDismiss: () -> Unit, onUnlock: (ByteArray) -> Unit) {
    var password by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    fun unlock() {
        if (isBusy || password.isEmpty()) return
        isBusy = true
        error = null
        scope.launch {
            try {
                val secret = backups.unlock(envelope, password)
                if (secret == null) error = R.string.wrong_password else onUnlock(secret)
            } catch (_: IOException) {
                error = R.string.vault_failed
            }
            isBusy = false
        }
    }
    PasswordDialog(R.string.backup_restore, R.string.unlock, isBusy, error, ::unlock, onDismiss) {
        PasswordField(password, { password = it }, R.string.password, takesFocus = true, onDone = ::unlock)
    }
}

@Composable
private fun RestoringDialog() = AlertDialog(
    // It has to finish
    onDismissRequest = {},
    title = { Text(stringResource(R.string.restoring)) },
    text = { Working() },
    confirmButton = {},
)
