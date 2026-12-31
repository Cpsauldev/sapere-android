package com.cpsauldev.sapere.books

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import android.text.format.Formatter
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.ai.Sheet
import com.cpsauldev.sapere.currentLanguage
import com.cpsauldev.sapere.editor.ActionButton
import java.text.NumberFormat
import java.util.Locale

/** The meanings of a word, without a connection. [language] is the one of the book. */
@Composable
fun DefinitionSheet(selected: String, language: String?, onClose: () -> Unit) {
    val dictionaries = Dictionaries.of(LocalContext.current)
    var isManaging by rememberSaveable { mutableStateOf(false) }
    if (isManaging) return DictionariesSheet { isManaging = false }
    var text by rememberSaveable { mutableStateOf(cleanWord(selected)) }
    var word by rememberSaveable { mutableStateOf(text) }
    // Also after adding a dictionary
    val found by produceState<List<Definition>?>(null, word, dictionaries.installed) { value = dictionaries.lookUp(word, language) }
    Sheet(onClose) {
        OutlinedTextField(
            text,
            { text = it },
            Modifier.fillMaxWidth(),
            leadingIcon = { Icon(painterResource(R.drawable.ic_dictionary), stringResource(R.string.dictionary)) },
            trailingIcon = { ActionButton(R.drawable.ic_search, R.string.search_word) { word = cleanWord(text) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { word = cleanWord(text) }),
        )
        val definitions = found
        when {
            definitions == null -> {}
            dictionaries.installed.orEmpty().isEmpty() -> Text(stringResource(R.string.no_dictionaries))
            definitions.isEmpty() -> Text(stringResource(R.string.no_definition, word))
        }
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { definitions.orEmpty().forEach { DefinitionView(it) } }
        }
        if (dictionaries.installed.orEmpty().isEmpty()) {
            Button({ isManaging = true }) { Text(stringResource(R.string.add_dictionary)) }
        } else {
            TextButton({ isManaging = true }) { Text(stringResource(R.string.dictionaries)) }
        }
    }
}

/** Without what is around a word in a text. */
internal fun cleanWord(text: String) = text.trim { !it.isLetterOrDigit() }.replace(Regex("\\s+"), " ").replace("\u00AD", "")

@Composable
private fun DefinitionView(definition: Definition) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for ((word, meanings) in definition.meanings.groupBy { it.word }) {
        Text(word, style = MaterialTheme.typography.titleLarge)
        for (meaning in meanings) {
            val shown = remember(meaning) {
                if (meaning.kind == "html") AnnotatedString.fromHtml(readableHtml(meaning.text)) else AnnotatedString(meaning.text)
            }
            Text(
                shown,
                style = MaterialTheme.typography.bodyLarge,
                fontStyle = if (meaning.kind == "form") FontStyle.Italic else null,
            )
        }
    }
    Text(
        titleOf(definition.dictionary),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Android shows numbered lists as if they weren't, and the styles as text. */
internal fun readableHtml(html: String): String {
    val clean = html.replace(Regex("(?is)<(style|script)\\b.*?</\\1>"), "")
    val numbers = ArrayDeque<Int>()
    return Regex("(?i)<(/?)(ol|ul|li)\\b[^>]*>").replace(clean) {
        val isEnd = it.groupValues[1].isNotEmpty()
        when (it.groupValues[2].lowercase()) {
            "li" -> when {
                isEnd -> ""
                (numbers.lastOrNull() ?: 0) > 0 -> "<br>${numbers.removeLast().also { number -> numbers.addLast(number + 1) }}. "
                else -> "<br>• "
            }
            else -> {
                if (!isEnd) numbers.addLast(if (it.groupValues[2].equals("ol", ignoreCase = true)) 1 else 0) else numbers.removeLastOrNull()
                if (isEnd && numbers.isEmpty()) "<br>" else ""
            }
        }
    }.replace(Regex("(?i)^(\\s*<br>)+|(<br>\\s*)+$"), "")
}

@Composable
private fun titleOf(dictionary: Dictionary): String =
    if (dictionary.from.isEmpty()) dictionary.name else "${languages(dictionary.from, dictionary.to)} · ${dictionary.source}"

@Composable
private fun languages(from: String, to: String): String {
    val shown = Locale.forLanguageTag(currentLanguage(LocalResources.current))
    fun name(code: String) = Locale.forLanguageTag(code).getDisplayLanguage(shown).replaceFirstChar { it.titlecase(shown) }
    return if (from == to) name(from) else "${name(from)} → ${name(to)}"
}

/** To add dictionaries and delete them. */
@Composable
fun DictionariesSheet(onClose: () -> Unit) {
    val context = LocalContext.current
    val dictionaries = Dictionaries.of(context)
    var filter by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { if (it != null) dictionaries.import(it) }
    LaunchedEffect(dictionaries) {
        dictionaries.hasFailed = false
        dictionaries.load()
        dictionaries.loadOffers()
    }
    ListSheet(onClose) {
        Text(stringResource(R.string.dictionaries), style = MaterialTheme.typography.titleLarge)
        if (dictionaries.hasFailed) Text(stringResource(R.string.dictionary_failed), color = MaterialTheme.colorScheme.error)
        OutlinedTextField(
            filter,
            { filter = it },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.search_language)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
            singleLine = true,
        )
        val offers = dictionaries.offers.orEmpty().filterNot(dictionaries::isInstalled)
            .map { it to languages(it.from, it.to) }
            .filter { filter.isBlank() || filter.trim().lowercase() in it.second.lowercase() }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(dictionaries.installed.orEmpty(), key = { it.id }) { dictionary ->
                Line(
                    titleOf(dictionary),
                    stringResource(R.string.word_count, NumberFormat.getInstance().format(dictionary.wordCount)) +
                        " · " + Formatter.formatShortFileSize(context, dictionary.size),
                ) { ActionButton(R.drawable.ic_delete, R.string.delete) { dictionaries.delete(dictionary) } }
            }
            item {
                TextButton({ picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.import_dictionary)) }
            }
            items(offers, key = { it.first.url }) { (offer, name) ->
                val progress = dictionaries.progress[offer.url]
                Line(name, "${offer.source} · ${Formatter.formatShortFileSize(context, offer.size)}") {
                    if (progress != null) {
                        // Preparing it comes after downloading it
                        Text(if (progress < 0.99f) percent(progress) else stringResource(R.string.preparing))
                    } else {
                        ActionButton(R.drawable.ic_download, R.string.download) {
                            dictionaries.hasFailed = false
                            dictionaries.install(offer)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Line(title: String, details: String, action: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action()
    }
