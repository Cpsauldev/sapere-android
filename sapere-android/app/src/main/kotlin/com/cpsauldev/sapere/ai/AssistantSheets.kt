package com.cpsauldev.sapere.ai

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.cpsauldev.sapere.LANGUAGES
import com.cpsauldev.sapere.Menu
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.core.MarginNote
import com.cpsauldev.sapere.core.ReadingTask
import com.cpsauldev.sapere.currentLanguage
import com.cpsauldev.sapere.editor.ActionButton
import com.cpsauldev.sapere.library.Group
import com.cpsauldev.sapere.vault.PasswordField
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val CHATGPT_USAGE_PAGE = "https://chatgpt.com/#settings/Usage"
private const val GEMINI_KEYS_PAGE = "https://aistudio.google.com/apikey"

/** An electronic ink screen can't show each word as it arrives. */
private const val REDRAW_TIME = 500L

/** It opens completely, because one with a long content that is dragged up stops answering to touches. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Sheet(
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp, 0.dp, 24.dp, 24.dp),
        Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** Asks about what the person circled. [takePicture] gives a PNG of it. */
@Composable
fun AssistantSheet(
    takePicture: suspend () -> ByteArray,
    onAnswer: (ReadingTask, String) -> Unit,
    onClose: () -> Unit,
    @StringRes question: Int = R.string.assistant_choose,
    /** Null if the answer isn't kept. */
    @StringRes saved: Int? = R.string.assistant_saved,
) {
    val assistant = ReadingAssistant.of(LocalContext.current)
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf<Job?>(null) }
    var task by remember { mutableStateOf<ReadingTask?>(null) }
    var answer by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<Int?>(null) }
    var isDone by remember { mutableStateOf(false) }
    var picture by remember { mutableStateOf<ByteArray?>(null) }

    fun ask(about: ReadingTask) {
        asking?.cancel()
        task = about
        answer = ""
        problem = null
        isDone = false
        asking = scope.launch {
            val text = StringBuilder()
            var shown = System.currentTimeMillis()
            try {
                val passage = picture ?: takePicture().also { picture = it }
                assistant.ask(about, passage, LANGUAGES.getValue(currentLanguage(resources))).collect {
                    text.append(it)
                    val now = System.currentTimeMillis()
                    if (now - shown > REDRAW_TIME) {
                        shown = now
                        answer = text.toString()
                    }
                }
                answer = text.toString().trim()
                if (answer.isEmpty()) throw assistant.emptyAnswer()
                isDone = true
                onAnswer(about, answer)
            } catch (error: AiException) {
                answer = text.toString().trim()
                problem = error.explanation
            }
        }
    }

    Sheet(onClose) {
        if (!assistant.isReady) return@Sheet Connect(assistant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in ReadingTask.entries) {
                FilterChip(
                    task == option,
                    { ask(option) },
                    { Text(stringResource(option.label)) },
                    leadingIcon = { Icon(painterResource(option.icon), contentDescription = null) },
                )
            }
        }
        when {
            task == null -> Text(stringResource(question))
            answer.isNotEmpty() -> SelectionContainer { Text(answer, style = MaterialTheme.typography.bodyLarge) }
            problem == null -> Text(stringResource(R.string.assistant_thinking))
        }
        problem?.let { Problem(it) }
        if (isDone && saved != null) Text(stringResource(saved), style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(usedService(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            UsageButton()
        }
    }
}

/** An answer that was kept in the margin. [onDelete] is null if the note can't be changed. */
@Composable
fun MarginNoteSheet(note: MarginNote, onDelete: (() -> Unit)?, onClose: () -> Unit) = Sheet(onClose) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(note.task.icon), contentDescription = null)
        Text(stringResource(note.task.label), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        ActionButton(R.drawable.ic_content_copy, R.string.copy) {
            scope.launch { clipboard.setClipEntry(ClipData.newPlainText(null, note.text).toClipEntry()) }
        }
        if (onDelete != null) {
            ActionButton(R.drawable.ic_delete, R.string.delete) {
                onDelete()
                onClose()
            }
        }
    }
    SelectionContainer { Text(note.text, style = MaterialTheme.typography.bodyLarge) }
}

/** The account or key, and the model, for the settings. */
@Composable
fun AssistantAccountSheet(onClose: () -> Unit) {
    val context = LocalContext.current
    val assistant = ReadingAssistant.of(context)
    val settings = Settings.of(context)
    val scope = rememberCoroutineScope()
    var isUnconfirmed by remember { mutableStateOf(false) }
    var isSigningOut by remember { mutableStateOf(false) }
    Sheet(onClose) {
        if (!assistant.isReady) {
            if (isUnconfirmed && !settings.usesGemini) Text(stringResource(R.string.sign_out_not_confirmed))
            AiUses()
            return@Sheet Connect(assistant)
        }
        ServiceChoice(settings)
        Text(usedService(), style = MaterialTheme.typography.titleMedium)
        if (settings.usesGemini) {
            Text(stringResource(R.string.gemini_privacy), style = MaterialTheme.typography.bodySmall)
            ModelChoice(assistant.service, settings.geminiModel) { settings.geminiModel = it }
        } else {
            assistant.auth.account?.email?.let { Text(it) }
            ModelChoice(assistant.service, settings.chatGptModel) { settings.chatGptModel = it }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UsageButton()
            if (settings.usesGemini) {
                TextButton({
                    settings.geminiModel = ""
                    assistant.gemini.removeKey()
                }) { Text(stringResource(R.string.gemini_remove_key)) }
            } else {
                TextButton(
                    {
                        isSigningOut = true
                        settings.chatGptModel = ""
                        scope.launch {
                            isUnconfirmed = !assistant.auth.signOut()
                            isSigningOut = false
                        }
                    },
                    enabled = !isSigningOut,
                ) { Text(stringResource(R.string.sign_out)) }
            }
        }
    }
}

@Composable
private fun ModelChoice(service: AiService, chosen: String, onChoose: (String) -> Unit) {
    var models by remember(service) { mutableStateOf(emptyList<AiModel>()) }
    var problem by remember(service) { mutableStateOf<Int?>(null) }
    LaunchedEffect(service) {
        try {
            models = service.models()
        } catch (error: AiException) {
            problem = error.explanation
        }
    }
    problem?.let { Problem(it) }
    if (models.isEmpty()) return
    var isOpen by remember { mutableStateOf(false) }
    OutlinedButton({ isOpen = true }) {
        Text(stringResource(R.string.ai_model, (models.find { it.id == chosen } ?: models.first()).name))
        Menu(isOpen, { isOpen = false }) {
            for (model in models) {
                DropdownMenuItem({ Text(model.name) }, {
                    isOpen = false
                    onChoose(model.id)
                })
            }
        }
    }
}

@Composable
private fun ServiceChoice(settings: Settings) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    FilterChip(!settings.usesGemini, { settings.usesGemini = false }, { Text(stringResource(R.string.chatgpt)) })
    FilterChip(settings.usesGemini, { settings.usesGemini = true }, { Text(stringResource(R.string.gemini)) })
}

/** What the requests count for. */
@Composable
internal fun usedService() = stringResource(
    if (Settings.of(LocalContext.current).usesGemini) R.string.using_gemini_key else R.string.using_chatgpt_plan,
)

/** Invites to use the person's own plan or key. The [chatGptDetails] are what for. */
@Composable
internal fun Connect(assistant: ReadingAssistant, @StringRes chatGptDetails: Int = R.string.chatgpt_details) {
    ServiceChoice(Settings.of(LocalContext.current))
    ConnectService(assistant, chatGptDetails)
}

/** A row for each way to connect. What is sent and to whom is explained in the sheet that it opens, before connecting. */
@Composable
internal fun ConnectRows(assistant: ReadingAssistant) {
    val settings = Settings.of(LocalContext.current)
    // Signing in leaves the app for a while
    var isOpen by rememberSaveable { mutableStateOf(false) }

    fun open(usesGemini: Boolean) {
        settings.usesGemini = usesGemini
        isOpen = true
    }

    Group {
        if (assistant.isReady) {
            note(R.drawable.ic_check, if (settings.usesGemini) R.string.using_gemini_key else R.string.using_chatgpt_plan)
        } else {
            action(R.drawable.ic_account_circle, R.string.chatgpt_title, null) { open(usesGemini = false) }
            action(R.drawable.ic_key, R.string.gemini_title, null) { open(usesGemini = true) }
        }
    }
    if (isOpen && !assistant.isReady) Sheet({ isOpen = false }) { ConnectService(assistant, R.string.chatgpt_details) }
}

@Composable
private fun ConnectService(assistant: ReadingAssistant, @StringRes chatGptDetails: Int) =
    if (Settings.of(LocalContext.current).usesGemini) AskForKey(assistant.gemini) else ConnectChatGpt(assistant, chatGptDetails)

@Composable
private fun AskForKey(gemini: Gemini) {
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var isChecking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }

    fun save() {
        if (isChecking || key.isBlank()) return
        isChecking = true
        problem = null
        scope.launch {
            try {
                gemini.useKey(key)
            } catch (error: AiException) {
                problem = error.explanation
            } finally {
                isChecking = false
            }
        }
    }

    Text(stringResource(R.string.gemini_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.gemini_privacy), style = MaterialTheme.typography.bodyMedium)
    PasswordField(key, { key = it }, R.string.gemini_key, onDone = ::save)
    problem?.let { Problem(it) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(::save, enabled = !isChecking && key.isNotBlank()) { Text(stringResource(R.string.save)) }
        LinkButton(R.string.gemini_get_key, GEMINI_KEYS_PAGE)
    }
}

@Composable
private fun ConnectChatGpt(assistant: ReadingAssistant, @StringRes details: Int) {
    val context = LocalContext.current
    val account = assistant.auth.account
    val signIn = assistant.signIn

    fun start(useAnotherAccount: Boolean) =
        signIn.start(context, assistant.installation(), useAnotherAccount, askForPlan = account?.isSignedIn == true)

    Text(stringResource(R.string.chatgpt_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(details), style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(R.string.chatgpt_privacy), style = MaterialTheme.typography.bodyMedium)
    val shown = signIn.problem?.problem ?: ChatGptProblem.PlanNotEnabled.takeIf { account?.isSignedIn == true && !account.canUsePlan }
    shown?.let { Problem(it.explanation) }
    // So that whoever asks for help can say what happened
    signIn.problem?.details?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    if (signIn.step != SignInStep.None) {
        val isWaiting = signIn.step == SignInStep.Browser
        Text(stringResource(if (isWaiting) R.string.chatgpt_waiting else R.string.chatgpt_finishing))
        TextButton({ signIn.cancel(context) }) { Text(stringResource(R.string.cancel)) }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ start(useAnotherAccount = false) }) { Text(stringResource(R.string.continue_with_chatgpt)) }
            if (account != null) {
                TextButton({ start(useAnotherAccount = true) }) { Text(stringResource(R.string.use_another_account)) }
            }
        }
    }
}

@Composable
internal fun UsageButton() = LinkButton(
    R.string.manage_usage,
    if (Settings.of(LocalContext.current).usesGemini) GEMINI_KEYS_PAGE else CHATGPT_USAGE_PAGE,
)

@Composable
private fun LinkButton(@StringRes label: Int, page: String) {
    val context = LocalContext.current
    TextButton({
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, page.toUri()))
        } catch (_: ActivityNotFoundException) {
            // There isn't a browser to see it
        }
    }) { Text(stringResource(label)) }
}

@Composable
internal fun Problem(@StringRes explanation: Int) = Text(stringResource(explanation), color = MaterialTheme.colorScheme.error)

val ReadingTask.label
    @StringRes get() = when (this) {
        ReadingTask.Explain -> R.string.explain
        ReadingTask.Translate -> R.string.translate
        ReadingTask.Summarize -> R.string.summarize
        ReadingTask.Formula -> R.string.formula
    }

val ReadingTask.icon
    @DrawableRes get() = when (this) {
        ReadingTask.Explain -> R.drawable.ic_lightbulb
        ReadingTask.Translate -> R.drawable.ic_translate
        ReadingTask.Summarize -> R.drawable.ic_short_text
        ReadingTask.Formula -> R.drawable.ic_functions
    }
