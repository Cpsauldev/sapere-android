package com.cpsauldev.sapere.sync

import com.cpsauldev.sapere.NOTE_EXTENSION
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.hasSameContents
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

private const val NOTE = ".$NOTE_EXTENSION"

/** The first format of the notes. They're converted when they arrive. */
internal const val OLD_NOTE = ".sbn"

/** The picture of a note that the Flutter app shows in its lists. */
private const val PREVIEW = ".p"

/** Some notes, and how their paths start on the server. */
internal class NotePlace(
    private val prefix: String,
    val store: NoteStore,
    /** Where the person finds the other version of a note that was changed on two devices. */
    private val copies: NoteStore = store,
    private val copyTitle: String? = null,
) {
    fun fileOf(path: String) = File(store.root, path.removePrefix(prefix))
    fun pathOf(file: File) = prefix + store.pathOf(file)

    /** Calls [change] with the store of the copies, and what the copy needs. */
    suspend fun keep(note: String, parts: Map<String, File>, change: suspend (NoteStore, NoteStore.() -> Unit) -> Unit) {
        val file = fileOf(note)
        val folder = if (copies == store) file.parentFile!! else copies.root
        change(copies) { addCopy(copyTitle ?: file.nameWithoutExtension, folder, parts) }
    }
}

/** One time that everything is compared. */
internal class Round(
    val server: Remote,
    private val cipher: FileCipher,
    val remote: Map<String, RemoteFile>,
    /** By path, how each file was after the last time. */
    val synced: ConcurrentHashMap<String, Synced>,
) {
    @Volatile
    var hasArrivals = false

    /** There are other versions of some notes, which are only here for now. */
    @Volatile
    var hasCopies = false

    fun nameOf(path: String) = remote[path]?.name ?: cipher.encryptPath(path)
    fun isThere(path: String) = (remote[path]?.size ?: 0) > 0

    /** Gets a file, and returns the version that it replaced. Null if it isn't there anymore. */
    fun fetch(path: String, file: RemoteFile, to: File, onBytes: (Long) -> Unit = {}): String? = withTemporary { encrypted ->
        if (!server.download(file, encrypted, onBytes)) return null
        try {
            encrypted.inputStream().buffered().use { input ->
                to.outputStream().buffered().use { cipher.decrypt(input, it, path) }
            }
        } catch (error: FileException) {
            throw error
        } catch (error: IOException) {
            // It isn't the connection, because the file is here already
            throw FileException("Couldn't decrypt a file", error)
        }
    }

    /** Uploads what [prepare] leaves in a file, unless it returns null. */
    suspend fun upload(path: String, prepare: suspend (encrypt: (File) -> Unit) -> LocalFile?): Boolean = withTemporary { encrypted ->
        val previous = remote[path]
        val name = nameOf(path)
        val state = prepare { plain ->
            plain.inputStream().buffered().use { input ->
                encrypted.outputStream().buffered().use { cipher.encrypt(input, it, path, previous?.version.orEmpty()) }
            }
        } ?: return false
        synced[path] = Synced(state, server.upload(name, encrypted, state.modified, previous))
        true
    }

    /** The images go before the note, so that a note never needs one that isn't there yet. */
    suspend fun syncNote(place: NotePlace, note: String, parts: List<String>, local: Map<String, LocalFile>) {
        val plans = parts.sortedDescending().associateWith { plan(local[it], remote[it], synced[it]) }
        val file = place.fileOf(note)
        if (parts.any { remote[it]?.older?.isNotEmpty() == true }) keepOlder(place, note, parts)
        val changesHere = plans.values.any {
            it == SyncAction.Download || it == SyncAction.Replace || it == SyncAction.DeleteHere
        }
        if (changesHere) {
            // It would change under the hands of the person. The next time, it's closed.
            if (place.store.isOpen(file)) return
            if (differs(place, plans, SyncAction.Replace)) {
                val here = parts.filter(local::containsKey).associate { it.removePrefix(note) to place.fileOf(it) }
                place.keep(note, here, ::here)
                hasArrivals = true
                hasCopies = true
            }
            // This takes its images to the trash too
            if (plans[note] == SyncAction.DeleteHere) deleteHere(place, note, local)
        }
        if (differs(place, plans, SyncAction.Overwrite)) keepFromServer(place, note, plans)
        for ((path, action) in plans) {
            when (action) {
                SyncAction.Upload, SyncAction.Overwrite -> uploadPart(place, path)
                SyncAction.Download, SyncAction.Replace -> download(place, path, local)
                SyncAction.DeleteHere -> deleteHere(place, path, local)
                SyncAction.DeleteOnServer -> deleteOnServer(path)
                SyncAction.Remember -> synced[path] = Synced(local.getValue(path), remote.getValue(path).version)
                SyncAction.Forget -> synced.remove(path)
                SyncAction.Nothing -> {}
            }
        }
    }

    // What changed on two devices

    /** Only the dates may be different, such as after restoring a backup. */
    private fun differs(place: NotePlace, plans: Map<String, SyncAction>, action: SyncAction) =
        plans.any { (path, planned) ->
            planned == action && withTemporary { other ->
                fetch(path, remote.getValue(path), other) != null && !hasSameContents(other, place.fileOf(path))
            }
        }

    private suspend fun keepFromServer(place: NotePlace, note: String, plans: Map<String, SyncAction>) {
        // The parts that didn't change are here
        val (same, others) = plans.keys.filter(::isThere).partition { plans[it] == SyncAction.Nothing }
        keep(place, note, others.associateWith(remote::getValue), same)
    }

    /** What two devices uploaded at the same time, before each other knew it. */
    private suspend fun keepOlder(place: NotePlace, note: String, parts: List<String>) {
        val newest = remote[note]
        if (newest != null && newest.size > 0) withTemporary { contents ->
            val replaced = fetch(note, newest, contents) ?: return
            for (older in newest.older.filter { it.version != replaced }) {
                val isOther = withTemporary { fetch(note, older, it) != null && !hasSameContents(it, contents) }
                if (!isOther) continue
                val images = parts.filter { it != note && isThere(it) }.associateWith { remote.getValue(it).run { this.older.firstOrNull() ?: this } }
                keep(place, note, images + (note to older), emptyList())
            }
        }
        server.forget(parts.flatMap { remote[it]?.older.orEmpty() })
    }

    /** Leaves another note here with these files of the server, and with the [same] ones that are already here. */
    private suspend fun keep(place: NotePlace, note: String, files: Map<String, RemoteFile>, same: List<String>) {
        val copies = HashMap<String, File>()
        try {
            for ((path, file) in files) {
                val copy = File.createTempFile("sync", null).also { copies[path.removePrefix(note)] = it }
                // Without the note there's nothing to keep
                if (fetch(path, file, copy) == null && path == note) return
            }
            place.keep(note, copies + same.associate { it.removePrefix(note) to place.fileOf(it) }, ::here)
            hasArrivals = true
            hasCopies = true
        } finally {
            copies.values.forEach { it.delete() }
        }
    }

    // Each file

    private suspend fun uploadPart(place: NotePlace, path: String) {
        val file = place.fileOf(path)
        val isDone = upload(path) { encrypt ->
            here(place.store) { if (file.exists()) stateOf(file).also { encrypt(file) } else null }
        }
        // It would show what is in a protected note
        if (isDone && path.endsWith(NOTE) && place.store.isProtected(file)) empty("$path$PREVIEW")
    }

    private suspend fun download(place: NotePlace, path: String, local: Map<String, LocalFile>): Unit = withTemporary { contents ->
        val found = remote.getValue(path)
        fetch(path, found, contents) ?: return
        val file = place.fileOf(path)
        here(place.store) {
            // It may have changed while the other one was on its way
            val current = if (file.exists()) stateOf(file) else null
            if (current != local[path] || isOpen(place.fileOf(noteOf(path)))) return@here
            save(file, contents)
            file.setLastModified(found.modified)
            synced[path] = Synced(stateOf(file), found.version)
            hasArrivals = true
        }
    }

    private suspend fun deleteHere(place: NotePlace, path: String, local: Map<String, LocalFile>) {
        val file = place.fileOf(path)
        here(place.store) {
            if (!file.exists() || stateOf(file) != local[path]) return@here
            when {
                isWhiteboard(file) -> clearWhiteboard()
                // It can still be restored
                path.endsWith(NOTE) -> discard(file)
                else -> file.delete()
            }
            deleteEmptyFolders(file.parentFile!!)
            hasArrivals = true
        }
        if (!file.exists()) synced.remove(path)
    }

    private fun deleteOnServer(path: String) {
        empty(path)
        if (path.endsWith(NOTE)) {
            empty("$path$PREVIEW")
            empty(path.removeSuffix(NOTE) + OLD_NOTE)
        }
        synced.remove(path)
    }

    private fun empty(path: String) {
        if (isThere(path)) server.delete(remote.getValue(path))
    }

    suspend fun importOldNote(place: NotePlace, path: String, local: Map<String, LocalFile>): Unit = withTemporary { encrypted ->
        val found = remote.getValue(path)
        val newPath = path.removeSuffix(OLD_NOTE) + NOTE
        if (found.size == 0L || newPath in remote || newPath in local || synced.containsKey(newPath)) return
        if (!server.download(found, encrypted)) return
        val contents = try {
            (cipher as RemoteCipher).decrypt(Base64.getDecoder().decode(encrypted.readText().trim()))
        } catch (error: IllegalArgumentException) {
            throw FileException("Damaged $path", error)
        }
        here(place.store) {
            val target = place.fileOf(newPath)
            if (target.exists()) return@here
            import(place.fileOf(path).name, contents, target.parentFile!!).setLastModified(found.modified)
            hasArrivals = true
        }
    }

    companion object {
        /** On each thread, whether it's changing files because of the server. Those changes don't have to be synced. */
        private val writing = ThreadLocal<Boolean>()
        val isWriting get() = writing.get() == true

        /** Changes files because of the server. */
        suspend fun <T> here(store: NoteStore, action: NoteStore.() -> T): T = try {
            store.change {
                writing.set(true)
                try {
                    action()
                } finally {
                    writing.remove()
                }
            }
        } catch (error: IOException) {
            throw FileException("Couldn't change a file", error)
        }

        fun stateOf(file: File) = LocalFile(file.length(), file.lastModified())

        /** The note that an image belongs to. */
        fun noteOf(path: String) = path.substringBeforeLast(NOTE, path.removeSuffix(NOTE)) + NOTE
    }
}
