package com.cpsauldev.sapere.sync

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.ai.DRIME
import com.cpsauldev.sapere.ai.SignInService
import com.cpsauldev.sapere.ai.comeBackToApp
import com.cpsauldev.sapere.ai.openPage
import com.cpsauldev.sapere.vault.PasswordDialog
import com.cpsauldev.sapere.vault.PasswordField
import java.io.IOException
import java.net.UnknownServiceException
import kotlinx.coroutines.launch

/** Only shows what an address looks like. There's no server unless the person writes one. */
private const val EXAMPLE_SERVER = "cloud.example.com"

/** Continues also when the screen turns or the browser is in front. */
private class SignInViewModel(private val syncer: Syncer, private val context: Context) : ViewModel() {
    var server by mutableStateOf(syncer.account?.server.orEmpty())
    var password by mutableStateOf("")
    var repeated by mutableStateOf("")
    var isBusy by mutableStateOf(false)
        private set
    var error by mutableStateOf<Int?>(null)
        private set

    /** What to open in the browser. */
    var page by mutableStateOf<String?>(null)

    /** Whether there's a password on the server already. Null until it's known. */
    var hasPassword by mutableStateOf<Boolean?>(null)
        private set

    val isSignedIn get() = syncer.account != null

    fun signIn() {
        if (server.isBlank()) return
        work(R.string.not_nextcloud) {
            syncer.signIn(server) { page = it }
            hasPassword = syncer.hasPassword()
        }
    }

    fun signInToDrime() = work(R.string.drime_failed) {
        // Otherwise Android stops the app behind the browser
        SignInService.start(context, R.string.sign_in_drime, DRIME)
        try {
            syncer.signInToDrime(onAnswer = { comeBackToApp(context) }) { page = it.toString() }
        } finally {
            SignInService.stop(context)
        }
        hasPassword = syncer.hasPassword()
    }

    fun checkPassword() = work(R.string.no_connection) { hasPassword = syncer.hasPassword() }

    fun setPassword(onDone: () -> Unit) {
        if (password.isEmpty()) return
        if (hasPassword == false && password != repeated) {
            error = R.string.passwords_differ
            return
        }
        work(R.string.no_connection) {
            syncer.setPassword(password)
            onDone()
        }
    }

    private fun work(failure: Int, action: suspend () -> Unit) {
        if (isBusy) return
        isBusy = true
        error = null
        viewModelScope.launch {
            try {
                action()
            } catch (_: WrongPasswordException) {
                error = R.string.wrong_password
            } catch (_: SignInCancelledException) {
                // The person knows it already
            } catch (_: UnknownServiceException) {
                // Android doesn't let the app connect without HTTPS
                error = R.string.server_not_secure
            } catch (_: IOException) {
                error = failure
            }
            isBusy = false
        }
    }
}

/** Signs in in the browser, and then asks for the password that encrypts the notes. */
@Composable
fun SignInDialog(syncer: Syncer, service: SyncService, onClose: () -> Unit) {
    val context = LocalContext.current
    val model = viewModel(viewModelStoreOwner = rememberViewModelStoreOwner()) { SignInViewModel(syncer, context.applicationContext) }
    LaunchedEffect(model.page) {
        val page = model.page ?: return@LaunchedEffect
        model.page = null
        try {
            openPage(context, page.toUri())
        } catch (_: ActivityNotFoundException) {
            // Without a browser there's no way to sign in
            onClose()
        }
    }
    if (!model.isSignedIn && service == SyncService.Drime) {
        PasswordDialog(
            title = R.string.sign_in_drime,
            confirm = R.string.next,
            isBusy = model.isBusy,
            error = model.error,
            onConfirm = model::signInToDrime,
            onDismiss = onClose,
            canCancel = true,
        ) {
            Text(stringResource(if (model.isBusy) R.string.sign_in_waiting else R.string.drime_details))
        }
        return
    }
    if (!model.isSignedIn) {
        PasswordDialog(
            title = R.string.sign_in,
            confirm = R.string.next,
            isBusy = model.isBusy,
            error = model.error,
            onConfirm = model::signIn,
            onDismiss = onClose,
            canConfirm = model.server.isNotBlank(),
            canCancel = true,
        ) {
            Text(stringResource(if (model.isBusy) R.string.sign_in_waiting else R.string.sign_in_details))
            OutlinedTextField(
                model.server,
                { model.server = it },
                Modifier.fillMaxWidth(),
                enabled = !model.isBusy,
                label = { Text(stringResource(R.string.server)) },
                placeholder = { Text(EXAMPLE_SERVER) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { model.signIn() }),
            )
        }
        return
    }

    val hasPassword = model.hasPassword
    if (hasPassword == null) LaunchedEffect(model) { model.checkPassword() }
    val save = { if (hasPassword == null) model.checkPassword() else model.setPassword(onClose) }
    PasswordDialog(
        title = R.string.encryption_password,
        confirm = if (hasPassword == null) R.string.retry else R.string.save,
        isBusy = model.isBusy,
        error = model.error,
        onConfirm = save,
        onDismiss = onClose,
        canCancel = true,
    ) {
        if (hasPassword == null) return@PasswordDialog
        val known = if (service == SyncService.Drime) R.string.drime_password_known else R.string.encryption_password_known
        Text(stringResource(if (hasPassword) known else R.string.encryption_password_new))
        PasswordField(
            model.password, { model.password = it }, R.string.encryption_password, takesFocus = true,
            onDone = save.takeIf { hasPassword },
        )
        if (!hasPassword) PasswordField(model.repeated, { model.repeated = it }, R.string.repeat_password, onDone = save)
    }
}
