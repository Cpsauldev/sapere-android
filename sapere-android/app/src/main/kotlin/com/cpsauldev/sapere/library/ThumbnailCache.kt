package com.cpsauldev.sapere.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Goes up when pages are painted in another way. */
private const val VERSION = 2

private const val QUALITY = 90

/** Whether pages are dark, and whether they are gray. */
private val LOOKS = listOf(false to false, true to false, false to true, true to true)

/**
 * The first pages of the notes, so that they aren't painted again each time
 * that the app starts. Never the ones of protected notes, because these files
 * aren't encrypted.
 */
class ThumbnailCache(private val folder: File) {
    /** Another one for each version of the note. */
    private fun fileFor(note: File, invert: Boolean, isGray: Boolean): File {
        val look = if (isGray) "$invert gray" else "$invert"
        val name = "$VERSION $look ${note.lastModified()} ${note.length()} ${note.path}"
        val hash = MessageDigest.getInstance("SHA-256").digest(name.toByteArray())
        return File(folder, hash.joinToString("") { "%02x".format(it) })
    }

    fun read(note: File, invert: Boolean, isGray: Boolean = false): Bitmap? =
        fileFor(note, invert, isGray).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    fun write(note: File, invert: Boolean, picture: Bitmap, isGray: Boolean = false) {
        val file = fileFor(note, invert, isGray)
        val temporary = File("${file.path}.tmp")
        try {
            folder.mkdirs()
            temporary.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
            temporary.renameTo(file)
        } catch (_: IOException) {
            // It's painted again the next time
            temporary.delete()
        }
    }

    /** Deletes the rest, which are from notes that have changed, or that are protected now. */
    fun keepOnly(notes: Collection<File>) {
        val files = folder.listFiles().orEmpty()
        if (files.isEmpty()) return
        val used = notes.flatMap { LOOKS.map { (invert, isGray) -> fileFor(it, invert, isGray) } }.toSet()
        files.filter { it !in used }.forEach { it.delete() }
    }
}
