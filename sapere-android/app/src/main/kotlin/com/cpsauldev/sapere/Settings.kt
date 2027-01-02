package com.cpsauldev.sapere

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.edit
import com.cpsauldev.sapere.books.BookFont
import com.cpsauldev.sapere.books.BookTheme
import com.cpsauldev.sapere.core.Background
import com.cpsauldev.sapere.core.Cover
import com.cpsauldev.sapere.editor.Tool
import java.util.UUID
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import org.json.JSONObject

enum class ThemeChoice { System, Light, Dark }

/** What only makes sense on one device, or what the person has to decide on each one. */
private val NOT_COPIED = setOf(
    "deviceId", "screen", "grayColors", "vaultEnvelope", "chatGptInstallation", "syncsInBackground", "sendsCrashes", "hasDecidedCrashes",
    "hasSeenWelcome", "hasSeenAi", "sendsHandwritingToOpenAi", "sendsHandwritingToGoogle", "useDays", "lastUseDay", "tipAsks", "tipAskDay", "hasOpenedTips",
)

/** What the person has chosen. The screens update when it changes. */
class Settings internal constructor(private val saved: SharedPreferences) {
    /** What has been read or changed. Reading it from a screen subscribes the screen. */
    private val values = mutableStateMapOf<String, Any>()

    var writesWithFinger by setting(true)
    var swipeTurnsPages by setting(true)
    var tapTurnsPages by setting(true)
    /** The paper is made as tall as the screen, which matters on phones. */
    var fillsScreen by setting(true)
    /** Two pages together when the screen is wide. */
    var showsPairs by setting(true)
    var isPageFitLocked by setting(false)
    var isZoomLocked by setting(false)
    var isFingerPanLocked by setting(false)
    var isPanAxisLocked by setting(false)

    var theme by enumSetting(ThemeChoice.System)

    /** The colors of the app come from this one. 0 for the colors of the device. */
    var accentColor by setting(0)

    /** Atkinson Hyperlegible for the text of the app. */
    var usesLegibleFont by setting(false)

    /** Whether the screen is of electronic ink, which is slow and often has no colors. */
    var screen by enumSetting(ScreenChoice.Automatic)
    val isEink
        get() = when (screen) {
            ScreenChoice.Automatic -> Eink.isDetected
            ScreenChoice.Eink -> true
            ScreenChoice.Normal -> false
        }

    /** Writes in plain black and white, which electronic ink shows sooner. */
    var hasFastInk by setting(true)

    /** The system already draws what the pen writes, so the app waits until the stroke is finished. */
    var usesInkingMode by setting(false)

    /** How many pages are turned on electronic ink before removing what is left of the previous ones. */
    var pagesUntilClean by setting(5)

    /** Tapping twice hides or shows the bars. */
    var doubleTapHidesBars by setting(true)

    /** Empty until the person chooses, because it depends on the screen. */
    private var grayColors by setting("")

    /** Shows everything in grays, without changing what is saved. Only electronic ink can need it. */
    var prefersGray: Boolean
        get() = isEink && (grayColors.toBooleanStrictOrNull() ?: !Eink.hasColors)
        set(value) {
            grayColors = value.toString()
        }

    /** The whiteboard is empty each time that the app starts. */
    var clearsWhiteboard by setting(false)

    /** The previous tool comes back after erasing. */
    var erasesOnce by setting(false)

    /** The eraser removes what is inside a line instead of what it touches. */
    var erasesByCircling by setting(false)

    var showsFingerButton by setting(true)

    /** [writesWithFinger] is turned off when a pen is used in a note. */
    var detectsPen by setting(true)

    /** The person has turned [writesWithFinger] on, so a pen doesn't turn it off again. */
    private var hasChosenFinger by setting(false)

    fun chooseFinger(writes: Boolean) {
        writesWithFinger = writes
        hasChosenFinger = writes
    }

    fun choosePenDetection(isOn: Boolean) {
        detectsPen = isOn
        if (isOn) hasChosenFinger = false
    }

    fun penDetected() {
        if (detectsPen && !hasChosenFinger) writesWithFinger = false
    }

    /** The gestures on the body of the pen, if the device has one with them. */
    var usesPenGestures by setting(true)

    /** Where the button of the tools is, from the left, 0, and the top, 0, to the right, 1, and the bottom, 1. */
    var toolsX by setting(1f)
    var toolsY by setting(1f)

    /** Whether the bar of the tools is open instead of only its button. */
    var showsTools by setting(false)
    var showsToolbarInFullScreen by setting(false)

    /** Asks for the name of a new note before creating it. */
    var asksName by setting(false)

    private var newCover by setting("")

    /** The one of new notes. Null if they don't have one. */
    var cover: Cover?
        get() = Cover.parse(newCover)
        set(value) {
            newCover = value?.toString().orEmpty()
        }

    /** Also brings the notes from other devices while the app is closed. */
    var syncsInBackground by setting(true)

    /** Which one this is among the devices that save their settings on a server. Empty until it's needed. */
    private var deviceId by setting("")
    val device: String get() = deviceId.ifEmpty { "${UUID.randomUUID()}".also { deviceId = it } }

    /** The envelope with the current password of the protected notes. */
    var vaultEnvelope by setting("")


    /** Uses the person's key of Gemini instead of their ChatGPT plan. */
    var usesGemini by setting(false)

    /** Whether the person knows that their handwriting is sent there to convert it to text. */
    private var sendsHandwritingToOpenAi by setting(false)
    private var sendsHandwritingToGoogle by setting(false)

    /** For the service in use. */
    var sendsHandwriting
        get() = if (usesGemini) sendsHandwritingToGoogle else sendsHandwritingToOpenAi
        set(value) = if (usesGemini) sendsHandwritingToGoogle = value else sendsHandwritingToOpenAi = value

    /** Empty for the one that Google recommends. */
    var geminiModel by setting("")

    /** Empty for the one that OpenAI recommends. */
    var chatGptModel by setting("")

    /** A random identifier, or empty until the first time that it's needed. */
    var chatGptInstallation by setting("")

    /** How the text of the books is. 1 is the size of the book. */
    var bookTextSize by setting(1f)
    var bookFont by enumSetting(BookFont.Original)
    var bookTheme by enumSetting(BookTheme.Automatic)

    /** Times the height of the text, or 0 for the one of the book. */
    var bookLineHeight by setting(0f)
    var bookMargins by setting(1f)
    var bookJustifies by setting(true)

    /** The one that was used last to highlight text in a book. */
    var bookHighlight by setting(0)

    /** The parts of books that are sent to a note have a link to go back to their page. */
    var linksClippings by setting(true)

    /** The voices that read the books aloud, one for each language, and how fast they are. */
    var bookVoices by setting("")
    var bookVoiceSpeed by setting(1f)

    /** See [CrashReports]. */
    var sendsCrashes by setting(false)
    var hasDecidedCrashes by setting(false)

    var hasSeenWelcome by setting(false)
    var hasSeenAi by setting(false)

    /** See [Tips]. The days are counted since 1970. */
    var useDays by setting(0)
    var lastUseDay by setting(0)
    var tipAsks by setting(0)
    var tipAskDay by setting(0)
    var hasOpenedTips by setting(false)

    var exportsPageNumbers by setting(false)
    var noteOrder by enumSetting(NoteOrder.NameUp)

    /** Dark pages in the dark theme. */
    var invertsPages by setting(true)


    /** Handwritten lines become completely straight. */
    var straightensLines by setting(true)

    var lastTool by enumSetting(Tool.FountainPen)

    /** One of [Tool.PENS]. */
    var lastPen by enumSetting(Tool.FountainPen)

    fun color(tool: Tool) = get("color${tool.name}", tool.colors(isGray = false, isEink).first())
    fun setColor(tool: Tool, color: Int) = set("color${tool.name}", color)
    fun size(tool: Tool) = get("size${tool.name}", tool.defaultSize)
    fun setSize(tool: Tool, size: Float) = set("size${tool.name}", size)

    var recentColorCount by setting(5)
    private var colors by setting("")

    /** Colors other than the ones that are always there, the last one first. */
    val recentColors get() = colors.split(',').mapNotNull { it.toIntOrNull() }.take(recentColorCount)

    fun addRecentColor(color: Int) {
        colors = (listOf(color) + (recentColors - color)).take(recentColorCount).joinToString(",")
    }

    private var pattern by setting("")
    private var lineHeight by setting(40f)
    private var lineThickness by setting(3f)

    /** The paper of new notes, which is the one that was chosen last. */
    var paper: Background
        get() = Background(pattern, lineHeight, lineThickness, null)
        set(value) {
            pattern = value.pattern
            lineHeight = value.lineHeight
            lineThickness = value.lineThickness
        }

    /** To save them somewhere else, each one with its type. */
    fun copy() = JSONObject().apply {
        for ((name, value) in saved.all.toSortedMap()) {
            if (name !in NOT_COPIED && value != null) put(name, JSONObject().put(value.javaClass.simpleName, value))
        }
    }

    /** Leaves them like in a [copy]. What it doesn't have stays as it is. */
    fun restore(copy: JSONObject) {
        for (name in copy.keys()) {
            val value = copy.optJSONObject(name) ?: continue
            if (name in NOT_COPIED) continue
            when (value.keys().asSequence().singleOrNull()) {
                "Boolean" -> set(name, value.getBoolean("Boolean"))
                "Integer" -> set(name, value.getInt("Integer"))
                "Float" -> set(name, value.getDouble("Float").toFloat())
                "String" -> set(name, value.getString("String"))
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> get(name: String, default: T): T = values.getOrPut(name) {
        when (default) {
            is Boolean -> saved.getBoolean(name, default)
            is Int -> saved.getInt(name, default)
            is Float -> saved.getFloat(name, default)
            else -> saved.getString(name, default as String) ?: default
        }
    } as T

    private fun set(name: String, value: Any) {
        values[name] = value
        saved.edit {
            when (value) {
                is Boolean -> putBoolean(name, value)
                is Int -> putInt(name, value)
                is Float -> putFloat(name, value)
                else -> putString(name, value as String)
            }
        }
    }

    private fun <T : Any> setting(default: T) = object : ReadWriteProperty<Settings, T> {
        override fun getValue(thisRef: Settings, property: KProperty<*>) = get(property.name, default)
        override fun setValue(thisRef: Settings, property: KProperty<*>, value: T) = set(property.name, value)
    }

    private inline fun <reified T : Enum<T>> enumSetting(default: T) = object : ReadWriteProperty<Settings, T> {
        override fun getValue(thisRef: Settings, property: KProperty<*>): T {
            val name = get(property.name, default.name)
            return enumValues<T>().find { it.name == name } ?: default
        }
        override fun setValue(thisRef: Settings, property: KProperty<*>, value: T) = set(property.name, value.name)
    }

    companion object {
        private var instance: Settings? = null

        fun of(context: Context): Settings = instance
            ?: Settings(context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE))
                .also { instance = it }
    }
}
