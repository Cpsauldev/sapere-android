package com.cpsauldev.sapere.books

import kotlin.math.abs
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.publication.services.content.content

/** How much text around a sentence is kept, to find it in the page. */
private const val CONTEXT = 50

/** How many letters are enough to know what is selected, and how many before it, if they are all read aloud. */
private const val SELECTED_LETTERS = 60
private val LETTERS_BEFORE = listOf(40, 15, 0)

/** Something to say in one go. */
class Utterance(val text: String, val language: String, val place: Locator)

/** Where an utterance is: the number of the file, and the number in it. */
data class SpokenPlace(val file: Int, val index: Int)

/** The text of a book in the order in which it's read aloud. */
@OptIn(ExperimentalReadiumApi::class)
class BookText(
    private val publication: Publication,
    private val chosenLanguage: String?,
    private val otherLanguage: String,
    /** The ones that have a voice. The rest is read with [otherLanguage]. */
    private val languages: Set<String>,
) {
    private val files = publication.readingOrder

    /** Only the last one, because they can be long. */
    private var read: Pair<Int, List<Utterance>>? = null

    /** The last chapter that has started when each file does. */
    private val titles: List<String> by lazy {
        fun flatten(links: List<Link>): List<Link> = links.flatMap { listOf(it) + flatten(it.children) }
        val chapters = flatten(publication.tableOfContents)
        var title = ""
        files.map { file ->
            val url = file.url()
            chapters.find { it.url().removeFragment() == url }?.title?.let { title = it }
            title
        }
    }

    fun title(place: SpokenPlace) = titles.getOrElse(place.file) { "" }

    private fun languageOf(text: Content.TextElement.Segment): String {
        val options = listOf(chosenLanguage, text.language?.code, publication.metadata.language?.code)
        return options.mapNotNull(::voiceLanguage).find { it in languages } ?: otherLanguage
    }

    private suspend fun read(number: Int): List<Utterance> {
        read?.let { (file, utterances) -> if (file == number) return utterances }
        val file = files[number]
        val start = publication.locatorFromLink(file) ?: return emptyList()
        val content = publication.content(start)?.iterator() ?: return emptyList()
        val found = buildList {
            while (content.hasNext()) {
                val element = content.next()
                if (element.locator.href != start.href) break
                // Images only have descriptions, which are often the name of the file
                if (element !is Content.TextElement || element.role is Content.TextElement.Role.Footnote) continue
                for (segment in element.segments) addAll(split(segment))
            }
        }
        read = number to found
        return found
    }

    private fun split(segment: Content.TextElement.Segment): List<Utterance> {
        val text = segment.text
        if (text.none { it.isLetterOrDigit() }) return emptyList()
        val language = languageOf(segment)
        var start = 0
        return NativeSpeech.split(text, language).map { end ->
            val part = text.substring(start, end)
            // The one of the page doesn't have the space at the end
            val last = start + part.trimEnd().length
            val around = Locator.Text(
                before = (segment.locator.text.before.orEmpty() + text.substring(0, start)).takeLast(CONTEXT),
                highlight = text.substring(start, last),
                after = text.substring(last).take(CONTEXT),
            )
            start = end
            Utterance(part, language, segment.locator.copy(text = around))
        }.filter { utterance -> utterance.text.any { it.isLetterOrDigit() } }
    }

    suspend fun at(place: SpokenPlace): Utterance? = if (place.file in files.indices) read(place.file).getOrNull(place.index) else null

    /** The next one, or null at the end of the book. */
    suspend fun after(place: SpokenPlace): SpokenPlace? {
        if (place.index + 1 < read(place.file).size) return place.copy(index = place.index + 1)
        return firstFrom(place.file + 1)
    }

    /** The previous one, or the same one at the start of the book. */
    suspend fun before(place: SpokenPlace): SpokenPlace {
        if (place.index > 0) return place.copy(index = place.index - 1)
        for (file in place.file - 1 downTo 0) {
            val count = read(file).size
            if (count > 0) return SpokenPlace(file, count - 1)
        }
        return place
    }

    private suspend fun firstFrom(file: Int): SpokenPlace? {
        for (number in file until files.size) if (read(number).isNotEmpty()) return SpokenPlace(number, 0)
        return null
    }

    /** The first one from a place of the pages. */
    suspend fun find(place: Locator?): SpokenPlace? {
        val file = files.indexOfFirst { it.url() == place?.href }
        if (place == null || file < 0) return firstFrom(0)
        val utterances = read(file)
        val inElement = selectorFrom(place)?.let { selector -> utterances.indices.filter { selectorOf(utterances[it].place) == selector } }
        val index = inElement?.find { utterances[it].place.text.highlight == place.text.highlight } ?: inElement?.firstOrNull()
            ?: findText(place, utterances)
            ?: utterances.indexOfFirst { (it.place.locations.progression ?: 0.0) >= (place.locations.progression ?: 0.0) }
        // After everything that can be read in this file
        return if (index >= 0) SpokenPlace(file, index) else firstFrom(file + 1)
    }

    /** The one where the text of a place starts. What the person selects doesn't tell which element it's in. */
    private fun findText(place: Locator, utterances: List<Utterance>): Int? {
        fun letters(text: String?) = text.orEmpty().filter { it.isLetterOrDigit() }
        val wanted = letters(place.text.highlight).take(SELECTED_LETTERS)
        if (wanted.isEmpty()) return null
        val before = letters(place.text.before)
        val starts = utterances.runningFold(0) { count, utterance -> count + letters(utterance.text).length }
        val all = utterances.joinToString("") { letters(it.text) }
        val progression = place.locations.progression ?: 0.0
        for (count in LETTERS_BEFORE) {
            val context = before.takeLast(count)
            val found = generateSequence(all.indexOf(context + wanted)) { all.indexOf(context + wanted, it + 1) }.takeWhile { it >= 0 }
            val indices = found.map { at -> starts.indexOfLast { it <= at + context.length } }
            indices.minByOrNull { abs((utterances[it].place.locations.progression ?: 0.0) - progression) }?.let { return it }
        }
        return null
    }

    private fun selectorOf(place: Locator) = place.locations.otherLocations["cssSelector"]

    /** The one of the first text from an element, which can be a picture or have others inside. */
    private suspend fun selectorFrom(place: Locator): Any? {
        if (selectorOf(place) == null) return null
        val content = publication.content(place)?.iterator() ?: return null
        while (content.hasNext()) {
            val element = content.next()
            if (element.locator.href != place.href) return null
            if (element is Content.TextElement && element.text.any { it.isLetterOrDigit() }) return selectorOf(element.locator)
        }
        return null
    }
}
