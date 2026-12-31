package com.cpsauldev.sapere

import android.content.Context
import androidx.core.content.edit
import androidx.work.WorkManager
import java.io.File
import java.io.IOException

private const val CUSTOM_FOLDER = "flutter.customDataDir"

/** It asked Android to run this from time to time, and it isn't here anymore. */
private const val WORKER = "dev.fluttercommunity.workmanager.BackgroundWorker"

/** What the Flutter app left on this device, if this one was installed over it. */
class FlutterApp(private val context: Context) {
    private val preferences = context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)

    /** Where the person chose to have the notes. This app always has them in its own folder. */
    var customFolder: File?
        get() = preferences.getString(CUSTOM_FOLDER, null)?.let(::File)
        private set(value) = preferences.edit { if (value == null) remove(CUSTOM_FOLDER) else putString(CUSTOM_FOLDER, value.path) }

    fun stopWork() {
        if (preferences.all.isNotEmpty()) WorkManager.getInstance(context).cancelAllWorkByTag(WORKER)
    }

    /** Copies the notes from [customFolder]. They also stay there. Throws an IOException to try again the next time. */
    fun bringNotes(store: NoteStore) {
        val folder = customFolder ?: return
        if (folder != store.root) store.copyFrom(folder)
        customFolder = null
    }
}

/** Copies the notes and images that aren't here yet. */
fun NoteStore.copyFrom(folder: File) {
    if (folder.listFiles() == null) throw IOException("Couldn't read $folder")
    for (file in folder.walkTopDown().filter { it.isFile && (isPart(it) || it.extension == OLD_NOTE_EXTENSION) }) {
        val target = File(root, file.toRelativeString(folder))
        if (target.exists()) continue
        save(target, file.readBytes())
        target.setLastModified(file.lastModified())
    }
}

/**
 * Converts the notes that the Flutter app left in its first format, because
 * this app doesn't show them. The old ones stay with another name. Returns the
 * ones that can't be read.
 */
fun NoteStore.convertOldNotes(): List<File> =
    root.walkTopDown().filter { it.isFile && it.extension == OLD_NOTE_EXTENSION }.toList().filter { old ->
        try {
            // The Flutter app doesn't delete the old one when it saves the new one
            if (!File(old.parentFile, "${old.nameWithoutExtension}.$NOTE_EXTENSION").exists()) {
                import(old.name, old.readBytes(), old.parentFile!!).setLastModified(old.lastModified())
            }
            !old.renameTo(File("${old.path}.old"))
        } catch (_: IOException) {
            true
        }
    }
