package com.cpsauldev.sapere.vault

import android.app.Activity
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Working
import com.cpsauldev.sapere.editor.ActionButton
import com.cpsauldev.sapere.vault.VaultPrompts.Question.Kind
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

internal const val MIN_PASSWORD_LENGTH = 8

/** Asks for the password or the fingerprint, from any screen. */
class VaultPrompts(
    private val store: NoteStore,
    val deviceKey: DeviceKey,
    val pin: DevicePin,
    private val activity: Activity,
) {
    val vault get() = store.vault

    /** What a dialog is asking. */
    internal class Question(
        val kind: Kind,
        /** What to unlock. */
        val envelope: Envelope? = null,
        /** What gets another password or a PIN. */
        val key: VaultKey? = null,
        val offersFingerprint: Boolean = false,
    ) {
        enum class Kind { Password, NewPassword, Pin, NewPin }

        val answer = CompletableDeferred<VaultKey?>()
    }

    internal var question by mutableStateOf<Question?>(null)
        private set

    /** Returns null if the person cancels. */
    suspend fun unlock(envelope: Envelope): VaultKey? {
        vault.keyFor(envelope)?.let { return it }
        if (deviceKey.isFor(envelope)) deviceKey.read(activity)?.let { return vault.unlock(envelope, it) }
        if (!deviceKey.isAvailable && pin.isFor(envelope)) {
            ask(Question(Question.Kind.Pin, envelope))?.let { return it }
            // Null is also for the person who wants to use the password
            if (!wantsPassword) return null
        }
        val key = ask(Question(Question.Kind.Password, envelope)) ?: return null
        if (!deviceKey.isAvailable && !pin.isFor(envelope)) choosePin(key)
        return key
    }

    /** Set by the dialog of the PIN, also when there were too many wrong ones. */
    internal var wantsPassword = false

    /** For the devices without a fingerprint reader. */
    suspend fun choosePin(key: VaultKey) {
        ask(Question(Question.Kind.NewPin, key = key))
    }

    /** The key for another note. The first time, the person chooses the password. */
    suspend fun keyToProtect(): VaultKey? {
        val envelope = findEnvelope()
        return if (envelope == null) createPassword() else unlock(envelope)
    }

    suspend fun findEnvelope(): Envelope? = store.change { findEnvelope() }

    suspend fun createPassword(): VaultKey? {
        val key = ask(Question(Question.Kind.NewPassword, offersFingerprint = deviceKey.isAvailable)) ?: return null
        if (!deviceKey.isAvailable) choosePin(key)
        return key
    }

    suspend fun changePassword(key: VaultKey) {
        ask(Question(Question.Kind.NewPassword, key = key))
    }

    suspend fun useFingerprint(isOn: Boolean) {
        if (!isOn) return deviceKey.delete()
        val key = unlock(vault.envelope ?: return) ?: return
        deviceKey.save(activity, key)
    }

    private suspend fun ask(question: Question): VaultKey? {
        this.question?.answer?.complete(null)
        this.question = question
        return try {
            question.answer.await()
        } finally {
            if (this.question == question) this.question = null
        }
    }

    internal suspend fun choosePassword(question: Question, password: String, usesFingerprint: Boolean): VaultKey {
        if (question.key == null) {
            val key = vault.createPassword(password)
            if (usesFingerprint) deviceKey.save(activity, key)
            return key
        }
        // If the app closes before every note has it, the new password still opens them all
        return vault.changePassword(question.key, password).also { key -> store.change { replaceEnvelope(key.envelope) } }
    }
}

val LocalVaultPrompts = staticCompositionLocalOf<VaultPrompts> { error("There are no prompts here") }

/** The dialog of the current question. */
@Composable
fun VaultDialogs(prompts: VaultPrompts) {
    val question = prompts.question ?: return
    when (question.kind) {
        Kind.Password -> UnlockDialog(prompts, question, question.envelope!!)
        Kind.NewPassword -> NewPasswordDialog(prompts, question)
        Kind.Pin -> PinDialog(prompts, question, question.envelope!!)
        Kind.NewPin -> NewPinDialog(prompts, question, question.key!!)
    }
}

@Composable
private fun UnlockDialog(prompts: VaultPrompts, question: VaultPrompts.Question, envelope: Envelope) {
    // Not saveable, because that would write the password outside of the app
    var password by remember(question) { mutableStateOf("") }
    var isBusy by remember(question) { mutableStateOf(false) }
    var error by remember(question) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    fun unlock() {
        if (isBusy || password.isEmpty()) return
        isBusy = true
        error = null
        scope.launch {
            try {
                val key = prompts.vault.unlock(envelope, password)
                if (key != null) question.answer.complete(key) else error = R.string.wrong_password
            } catch (_: IOException) {
                error = R.string.vault_failed
            }
            isBusy = false
        }
    }
    PasswordDialog(
        title = R.string.unlock_notes,
        confirm = R.string.unlock,
        isBusy = isBusy,
        error = error,
        onConfirm = ::unlock,
        onDismiss = { question.answer.complete(null) },
    ) {
        PasswordField(password, { password = it }, R.string.password, takesFocus = true, onDone = ::unlock)
    }
}

@Composable
private fun PinDialog(prompts: VaultPrompts, question: VaultPrompts.Question, envelope: Envelope) {
    var pin by remember(question) { mutableStateOf("") }
    var isBusy by remember(question) { mutableStateOf(false) }
    var error by remember(question) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    fun answer(key: VaultKey?, wantsPassword: Boolean = false) {
        prompts.wantsPassword = wantsPassword
        question.answer.complete(key)
    }
    fun unlock() {
        if (isBusy || pin.isEmpty()) return
        isBusy = true
        error = null
        scope.launch {
            val secret = prompts.pin.read(pin)
            when {
                secret != null -> answer(prompts.vault.unlock(envelope, secret))
                !prompts.pin.isFor(envelope) -> answer(null, wantsPassword = true)
                else -> error = R.string.wrong_pin
            }
            pin = ""
            isBusy = false
        }
    }
    PasswordDialog(R.string.unlock_notes, R.string.unlock, isBusy, error, ::unlock, onDismiss = { answer(null) }) {
        PasswordField(pin, { pin = it }, R.string.pin, takesFocus = true, isPin = true, onDone = ::unlock)
        TextButton({ answer(null, wantsPassword = true) }, enabled = !isBusy) { Text(stringResource(R.string.use_password)) }
    }
}

@Composable
private fun NewPinDialog(prompts: VaultPrompts, question: VaultPrompts.Question, key: VaultKey) {
    var pin by remember(question) { mutableStateOf("") }
    var repeated by remember(question) { mutableStateOf("") }
    var isBusy by remember(question) { mutableStateOf(false) }
    var error by remember(question) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    fun save() {
        if (isBusy) return
        error = when {
            pin.length < MIN_PIN_LENGTH -> R.string.pin_too_short
            pin != repeated -> R.string.pins_differ
            else -> null
        }
        if (error != null) return
        isBusy = true
        scope.launch {
            prompts.pin.save(pin, key)
            question.answer.complete(key)
        }
    }
    PasswordDialog(R.string.choose_pin, R.string.save, isBusy, error, ::save, onDismiss = { question.answer.complete(null) }) {
        Text(stringResource(R.string.pin_details))
        PasswordField(pin, { pin = it }, R.string.pin, takesFocus = true, isPin = true)
        PasswordField(repeated, { repeated = it }, R.string.repeat_pin, isPin = true, onDone = ::save)
    }
}

@Composable
private fun NewPasswordDialog(prompts: VaultPrompts, question: VaultPrompts.Question) {
    var password by remember(question) { mutableStateOf("") }
    var repeated by remember(question) { mutableStateOf("") }
    var usesFingerprint by remember(question) { mutableStateOf(question.offersFingerprint) }
    var isBusy by remember(question) { mutableStateOf(false) }
    var error by remember(question) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    fun save() {
        if (isBusy) return
        error = when {
            password.length < MIN_PASSWORD_LENGTH -> R.string.password_too_short
            password != repeated -> R.string.passwords_differ
            else -> null
        }
        if (error != null) return
        isBusy = true
        scope.launch {
            try {
                question.answer.complete(prompts.choosePassword(question, password, usesFingerprint))
            } catch (_: IOException) {
                error = R.string.vault_failed
            }
            isBusy = false
        }
    }
    PasswordDialog(
        title = if (question.key == null) R.string.vault_password else R.string.change_password,
        confirm = R.string.save,
        isBusy = isBusy,
        error = error,
        onConfirm = ::save,
        onDismiss = { question.answer.complete(null) },
    ) {
        Text(stringResource(R.string.vault_warning))
        PasswordField(password, { password = it }, R.string.password, takesFocus = true)
        PasswordField(repeated, { repeated = it }, R.string.repeat_password, onDone = ::save)
        if (question.offersFingerprint) {
            Row(
                Modifier.fillMaxWidth().toggleable(usesFingerprint, role = Role.Checkbox) { usesFingerprint = it }
                    .padding(vertical = 8.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                Checkbox(usesFingerprint, onCheckedChange = null)
                Text(stringResource(R.string.use_fingerprint))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PasswordDialog(
    title: Int,
    confirm: Int,
    isBusy: Boolean,
    error: Int?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    canConfirm: Boolean = true,
    /** Also while it's busy. */
    canCancel: Boolean = false,
    content: @Composable () -> Unit,
) = AlertDialog(
    onDismissRequest = { if (!isBusy) onDismiss() },
    title = { Text(stringResource(title)) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            content()
            if (isBusy) Working()
            if (error != null) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
        }
    },
    confirmButton = { TextButton(onConfirm, enabled = canConfirm && !isBusy) { Text(stringResource(confirm)) } },
    dismissButton = { TextButton(onDismiss, enabled = canCancel || !isBusy) { Text(stringResource(R.string.cancel)) } },
)

@Composable
fun PasswordField(
    password: String,
    onChange: (String) -> Unit,
    label: Int,
    takesFocus: Boolean = false,
    isPin: Boolean = false,
    onDone: (() -> Unit)? = null,
) {
    val focus = remember { FocusRequester() }
    var isVisible by remember { mutableStateOf(false) }
    OutlinedTextField(
        password,
        { if (!isPin || it.all(Char::isDigit)) onChange(it) },
        Modifier.fillMaxWidth().focusRequester(focus),
        label = { Text(stringResource(label)) },
        singleLine = true,
        visualTransformation = if (isVisible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton({ isVisible = !isVisible }) {
                Icon(
                    painterResource(if (isVisible) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                    stringResource(if (isVisible) R.string.hide_password else R.string.show_password),
                )
            }
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isPin) KeyboardType.NumberPassword else KeyboardType.Password,
            imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done,
        ),
        keyboardActions = if (onDone == null) KeyboardActions.Default else KeyboardActions(onDone = { onDone() }),
    )
    if (takesFocus) LaunchedEffect(focus) { focus.requestFocus() }
}

/** Shows [content] only while the note is unlocked, if it's protected. */
@Composable
fun ProtectedNote(store: NoteStore, file: File, onClose: () -> Unit, content: @Composable () -> Unit) {
    val envelope = remember {
        try {
            store.envelopeOf(file)
        } catch (_: IOException) {
            // The editor explains it
            null
        }
    }
    if (envelope == null) return content()
    if (store.vault.keyFor(envelope) == null) return Locked(envelope, file, onClose)

    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        // Out of screenshots and of the list of recent apps
        window?.addFlags(FLAG_SECURE)
        store.vault.noteOpened()
        onDispose {
            window?.clearFlags(FLAG_SECURE)
            store.vault.noteClosed()
        }
    }
    content()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Locked(envelope: Envelope, file: File, onClose: () -> Unit) {
    val prompts = LocalVaultPrompts.current
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onClose)
    if (envelope.isSupported) LaunchedEffect(envelope) { prompts.unlock(envelope) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(file.nameWithoutExtension) },
                navigationIcon = { ActionButton(R.drawable.ic_arrow_back, R.string.back, onClick = onClose) },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            Icon(painterResource(R.drawable.ic_lock), null, Modifier.size(48.dp), MaterialTheme.colorScheme.primary)
            Text(
                stringResource(if (envelope.isSupported) R.string.note_is_protected else R.string.vault_too_new),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            if (envelope.isSupported) {
                Button({ scope.launch { prompts.unlock(envelope) } }) { Text(stringResource(R.string.unlock)) }
            }
        }
    }
}
