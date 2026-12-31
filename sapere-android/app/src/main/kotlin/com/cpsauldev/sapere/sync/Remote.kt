package com.cpsauldev.sapere.sync

import java.io.File
import java.io.InputStream
import java.io.IOException

/** The server answered that it couldn't do it. */
class ServerException(val code: Int) : IOException("The server answered $code")

/** [modified] is in milliseconds, but some servers only have whole seconds. An empty file is a deleted one. */
class RemoteFile(
    val name: String,
    val size: Long,
    val modified: Long,
    val version: String,
    /** What two devices uploaded with this name at the same time, before this one. */
    val older: List<RemoteFile> = emptyList(),
)

class Quota(val used: Long, val total: Long)

/** A folder on a server, where the files are encrypted. Everything here blocks the thread. */
interface Remote {
    val format: CipherFormat

    /** Whether the books are there too, or only the notes. */
    val hasBooks: Boolean

    /** Every file, or null if there isn't a folder yet. */
    fun list(): List<RemoteFile>?

    /** Returns false if it isn't there anymore. [onBytes] gets how many there are already. */
    fun download(file: RemoteFile, to: File, onBytes: (Long) -> Unit = {}): Boolean

    /** Replaces the [previous] one, if there's one. Returns the version that the file has now. */
    fun upload(name: String, contents: File, modified: Long, previous: RemoteFile?): String

    /** Leaves something there for the other devices to know that it's deleted. */
    fun delete(file: RemoteFile)

    /** Deletes some of the [RemoteFile.older] ones. */
    fun forget(files: List<RemoteFile>) = Unit

    fun createFolder()

    /** Null if the server doesn't say it. */
    fun quota(): Quota?
}

/** Saves what a server sends. */
internal fun InputStream.save(to: File, onBytes: (Long) -> Unit) = to.outputStream().use { output ->
    val piece = ByteArray(1 shl 14)
    var bytes = 0L
    while (true) {
        val size = read(piece)
        if (size < 0) break
        output.write(piece, 0, size)
        bytes += size
        onBytes(bytes)
    }
}

/** Uses a file that is only needed for a moment. */
internal inline fun <T> withTemporary(action: (File) -> T): T {
    val file = File.createTempFile("sync", null)
    return try {
        action(file)
    } finally {
        file.delete()
    }
}
