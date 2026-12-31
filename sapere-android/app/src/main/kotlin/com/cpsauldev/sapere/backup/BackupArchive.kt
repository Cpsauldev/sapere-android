package com.cpsauldev.sapere.backup

import com.cpsauldev.sapere.NOTE_EXTENSION
import com.cpsauldev.sapere.NoteStore
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val NOTE = ".$NOTE_EXTENSION"

/** The last file, which shows that nothing is missing. */
private const val END = "sapere-backup"

/** The note that an image belongs to. */
private fun noteOf(part: File) = part.path.substringBeforeLast(NOTE) + NOTE

/** Changes when any note does. Null if there are no notes. */
fun NoteStore.fingerprint(): String? {
    val parts = parts().ifEmpty { return null }
    val digest = MessageDigest.getInstance("SHA-256")
    for (line in parts.map { "${pathOf(it)}\n${it.length()}\n${it.lastModified()}\n" }.sorted()) digest.update(line.toByteArray())
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/**
 * Writes a ZIP file with the notes as they are in their folders, so that
 * protected notes are still protected.
 */
suspend fun NoteStore.writeBackup(output: OutputStream) {
    val zip = ZipOutputStream(output)
    for (parts in change { parts() }.groupBy(::noteOf).values) {
        // Nothing changes a note while it's copied, but the person can keep using the others
        change {
            for (part in parts) {
                // It may have been deleted since the list was made
                if (!part.exists()) continue
                val entry = ZipEntry(pathOf(part)).apply { lastModifiedTime = FileTime.fromMillis(part.lastModified()) }
                zip.putNextEntry(entry)
                part.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
    zip.putNextEntry(ZipEntry(END))
    zip.finish()
}

/**
 * Adds the notes of a backup that aren't here, and returns how many. If a note
 * is different, both are kept. Nothing changes if the backup is damaged.
 *
 * [temporary] is a folder on the same storage as the notes.
 */
suspend fun NoteStore.readBackup(input: InputStream, temporary: File): Int {
    temporary.deleteRecursively()
    try {
        extract(input, temporary)
        val notes = temporary.walkTopDown().filter { it.isFile && it.extension == NOTE_EXTENSION }.toList()
        if (notes.isEmpty()) throw IOException("The backup has no notes")
        return change { notes.count { addFrom(temporary, it) } }
    } finally {
        temporary.deleteRecursively()
    }
}

private fun NoteStore.extract(input: InputStream, folder: File) {
    val zip = ZipInputStream(input)
    var isComplete = false
    for (entry in generateSequence { zip.nextEntry }) {
        if (entry.name == END) isComplete = true
        val file = File(folder, entry.name)
        // The path could try to get out of the folder
        if (!file.canonicalFile.startsWith(folder.canonicalFile) || !isPart(file)) continue
        file.parentFile?.mkdirs()
        file.outputStream().use { zip.copyTo(it) }
        entry.lastModifiedTime?.let { file.setLastModified(it.toMillis()) }
    }
    if (!isComplete) throw IOException("The backup is cut off, or isn't one")
}
