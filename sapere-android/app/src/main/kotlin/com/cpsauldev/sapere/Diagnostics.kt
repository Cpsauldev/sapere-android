package com.cpsauldev.sapere

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Locale

/**
 * What the person can send to the developer on their own when something fails.
 * It stays on the device until then. As in [CrashReports], there's nothing from
 * the notes.
 */
class Diagnostics(private val context: Context) {
    private val folder = File(context.filesDir, "diagnostics")

    /** Saves why the app closes, and lets Android close it as usual. */
    fun watch() {
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Another error here would hide the first one
            runCatching { save(error) }
            next?.uncaughtException(thread, error)
        }
    }

    internal fun save(error: Throwable, time: Instant = Instant.now()) {
        folder.mkdirs()
        File(folder, "${time.toEpochMilli()}.txt").writeText("$time, version ${BuildConfig.VERSION_NAME}\n${describe(error)}")
        crashes().dropLast(MAX_CRASHES).forEach { it.delete() }
    }

    /** From the oldest one. */
    private fun crashes() = folder.listFiles().orEmpty().sortedBy { it.nameWithoutExtension.toLongOrNull() }

    /** In English, because it's for the developer. */
    fun report() = buildString {
        val settings = Settings.of(context)
        val screen = context.resources.displayMetrics
        appendLine("Sapere ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        // To find the names of the code of this version
        appendLine("Mapping: ${BuildConfig.SENTRY_MAPPING}")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Android: ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), ${Build.DISPLAY}")
        appendLine("Screen: ${screen.widthPixels}x${screen.heightPixels}, ${screen.densityDpi} dpi")
        appendLine("Electronic ink: ${settings.isEink}, fast ink: ${settings.hasFastInk}, inking mode: ${settings.usesInkingMode}")
        appendLine("Language: ${Locale.getDefault().toLanguageTag()}")
        appendLine("Crash reports: ${if (settings.sendsCrashes) "on" else "off"}")
        appendLine("\nCRASHES")
        crashes().reversed().ifEmpty { null }?.forEach { appendLine(it.readText()) } ?: appendLine("None")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            appendLine("\nWHY ANDROID CLOSED THE APP")
            exits().ifEmpty { listOf("Unknown") }.forEach(::appendLine)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun exits(): List<String> = context.getSystemService(ActivityManager::class.java)
        .getHistoricalProcessExitReasons(null, 0, MAX_EXITS)
        .mapNotNull { exit ->
            val reason = when (exit.reason) {
                ApplicationExitInfo.REASON_ANR -> "Not responding"
                ApplicationExitInfo.REASON_CRASH -> "Crash"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Couldn't start"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "Low memory"
                // The person or the system closed it, which isn't a problem
                else -> return@mapNotNull null
            }
            val main = if (exit.reason == ApplicationExitInfo.REASON_ANR) mainThread(exit) else null
            listOfNotNull("${Instant.ofEpochMilli(exit.timestamp)}: $reason (${exit.status}), ${exit.pss / 1024} MB", main).joinToString("\n")
        }

    /** What the app was doing when it stopped responding. */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun mainThread(exit: ApplicationExitInfo): String? = try {
        exit.traceInputStream?.bufferedReader()?.useLines { lines ->
            lines.dropWhile { !it.startsWith("\"main\"") }.takeWhile { it.isNotBlank() }.joinToString("\n")
        }
    } catch (_: IOException) {
        null
    }

    companion object {
        private const val MAX_CRASHES = 5
        private const val MAX_EXITS = 20

        /** Only these messages are kept. Android writes them, while the others can have the name of a note. */
        private val SAFE_MESSAGES = setOf(
            "ArithmeticException",
            "ArrayIndexOutOfBoundsException",
            "IndexOutOfBoundsException",
            "NegativeArraySizeException",
            "NoSuchFieldError",
            "NoSuchMethodError",
            "NullPointerException",
            "OutOfMemoryError",
            "StackOverflowError",
            "StringIndexOutOfBoundsException",
            "UnsatisfiedLinkError",
        )

        fun isMessageSafe(type: String?) = type in SAFE_MESSAGES

        internal fun describe(error: Throwable) = generateSequence(error) { it.cause }.take(5).joinToString("\nCaused by: ") {
            val message = it.message.takeIf { _ -> isMessageSafe(it.javaClass.simpleName) }
            (listOf(listOfNotNull(it.javaClass.name, message).joinToString(": ")) + it.stackTrace.map { frame -> "    at $frame" })
                .joinToString("\n")
        }
    }
}
