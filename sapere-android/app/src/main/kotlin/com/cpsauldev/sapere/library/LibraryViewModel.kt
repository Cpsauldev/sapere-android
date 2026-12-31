package com.cpsauldev.sapere.library

import android.content.Context
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cpsauldev.sapere.FlutterApp
import com.cpsauldev.sapere.FolderContents
import com.cpsauldev.sapere.NoteOrder
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.Trashed
import com.cpsauldev.sapere.convertOldNotes
import com.cpsauldev.sapere.core.Cover
import com.cpsauldev.sapere.core.PreparedPage
import com.cpsauldev.sapere.deleteShared
import com.cpsauldev.sapere.editor.deleteLostRecording
import com.cpsauldev.sapere.displayName
import com.cpsauldev.sapere.import
import com.cpsauldev.sapere.vault.VaultPrompts
import java.io.File
import java.io.IOException
import kotlinx.coroutines.launch

/** Kilobytes of thumbnails to keep in memory. */
private const val THUMBNAIL_CACHE = 48 * 1024

/** What to tell the person. */
class Message(val text: Int, val details: String = "", val undo: (() -> Unit)? = null)

/** What represents a note: its first page or its cover. The [image] can be the photo of the cover. */
class Thumbnail(val image: ImageBitmap?, val cover: Cover?)

private class Found(val inFolder: FolderContents, val protected: Set<File>, val trashed: List<Trashed>)

class LibraryViewModel(
    val store: NoteStore,
    private val settings: Settings,
    cache: File,
    flutterApp: FlutterApp,
) : ViewModel() {
    /** The one on screen. */
    var folder by mutableStateOf(store.root)
        private set

    /** Null until they've been read. */
    var contents by mutableStateOf<FolderContents?>(null)
        private set
    var trashed by mutableStateOf<List<Trashed>?>(null)
        private set

    var protectedNotes by mutableStateOf(emptySet<File>())
        private set

    /** Notes and folders to do something with. */
    var selected by mutableStateOf(emptySet<File>())
        private set
    var message by mutableStateOf<Message?>(null)

    val thumbnails = object : LruCache<String, Thumbnail>(THUMBNAIL_CACHE) {
        override fun sizeOf(key: String, value: Thumbnail) = 1 + (value.image?.run { width * height * 4 / 1024 } ?: 0)
    }

    /** The ones from other times. */
    val savedThumbnails = ThumbnailCache(File(cache, "thumbnails"))

    init {
        change {
            cleanTrash()
            deleteShared(cache)
            deleteLostRecording(cache)
        }
        viewModelScope.launch {
            val failed = store.change {
                try {
                    flutterApp.stopWork()
                    flutterApp.bringNotes(this)
                    convertOldNotes()
                } catch (_: IOException) {
                    listOfNotNull(flutterApp.customFolder)
                }
            }
            if (failed.isNotEmpty()) message = Message(R.string.not_imported, failed.joinToString { it.name })
            read()
        }
    }

    fun open(folder: File) {
        this.folder = folder
        contents = null
        unselect()
        refresh()
    }

    /** Opens the folder that has this one. Returns false if this is the first one. */
    fun openParent(): Boolean {
        if (folder == store.root) return false
        open(folder.parentFile ?: store.root)
        return true
    }

    fun toggle(file: File) {
        selected = if (file in selected) selected - file else selected + file
    }

    fun unselect() {
        selected = emptySet()
    }

    fun select(files: Collection<File>) {
        selected = files.toSet()
    }

    fun sort(order: NoteOrder) {
        settings.noteOrder = order
        refresh()
    }

    /** Reads what there is, for example after a note was open. */
    fun refresh() {
        viewModelScope.launch { read() }
    }

    private suspend fun read() {
        val folder = folder
        val order = settings.noteOrder
        val found = store.change {
            val all = list()
            val protected = all.filter(::isProtected).toSet()
            savedThumbnails.keepOnly(all - protected)
            Found(contents(folder, order), protected, trashed())
        }
        protectedNotes = found.protected
        trashed = found.trashed
        // Another one may have been opened in the meantime
        if (folder == this.folder) contents = found.inFolder
    }

    /** Shows [failure] if a file can't be changed. */
    private fun change(failure: Int = R.string.not_changed, action: NoteStore.() -> Unit) {
        viewModelScope.launch {
            try {
                store.change(action)
            } catch (_: IOException) {
                message = Message(failure)
            }
            read()
        }
    }

    fun createNote(name: String, choice: CoverChoice, folder: File, prepared: List<PreparedPage>, onOpen: (File) -> Unit) {
        viewModelScope.launch {
            try {
                val note = store.change {
                    create(name, settings.paper, folder, choice.cover, prepared).also {
                        if (choice.photo != null) setCover(it, choice.cover, choice.photo)
                    }
                }
                onOpen(note)
            } catch (_: IOException) {
                message = Message(R.string.not_changed)
            }
        }
    }

    fun createFolder(name: String, parent: File) = change(R.string.folder_not_created) { createFolder(name, parent) }

    fun rename(file: File, name: String) {
        unselect()
        change(R.string.not_renamed) { rename(file, name) }
    }

    fun moveSelected(target: File) {
        val files = selected
        unselect()
        change(R.string.not_moved) { files.forEach { move(it, target) } }
    }

    fun discardSelected() {
        val files = selected
        unselect()
        viewModelScope.launch {
            try {
                val old = store.change { trashed().map { it.deletedAt }.toSet().also { files.forEach(::discard) } }
                message = Message(R.string.moved_to_trash) {
                    change { trashed().filter { it.deletedAt !in old }.forEach(::restore) }
                }
            } catch (_: IOException) {
                message = Message(R.string.not_changed)
            }
            read()
        }
    }

    fun setCover(choice: CoverChoice) {
        val files = selected
        unselect()
        change { files.forEach { setCover(it, choice.cover, choice.photo) } }
    }

    val isSelectionProtected get() = selected.isNotEmpty() && protectedNotes.containsAll(selected)

    /** Protects the selected notes, or removes the password if they all have it. */
    fun protectSelected(prompts: VaultPrompts) {
        val files = selected
        val removes = isSelectionProtected
        viewModelScope.launch {
            try {
                if (removes) {
                    if (!unlock(files, prompts)) return@launch
                    store.change { files.forEach(::unprotect) }
                } else {
                    val key = prompts.keyToProtect() ?: return@launch
                    store.change { files.forEach { protect(it, key) } }
                }
                unselect()
            } catch (_: IOException) {
                message = Message(R.string.vault_failed)
            }
            read()
        }
    }

    /** Continues once the selected notes can be read, unless the person cancels. */
    fun unlockSelected(prompts: VaultPrompts, then: () -> Unit) {
        viewModelScope.launch { if (unlock(selected, prompts)) then() }
    }

    private suspend fun unlock(files: Collection<File>, prompts: VaultPrompts) = files.all { file ->
        val envelope = store.change { envelopeOf(file) }
        envelope == null || prompts.unlock(envelope) != null
    }

    fun restore(trashed: Trashed) = change { restore(trashed) }
    fun deleteForever(trashed: Trashed) = change { deleteForever(trashed) }
    fun emptyTrash() = change { emptyTrash() }

    fun import(context: Context, uris: List<Uri>, folder: File) {
        viewModelScope.launch {
            val failed = store.change {
                uris.filter { uri ->
                    try {
                        import(context, uri, folder)
                        false
                    } catch (_: IOException) {
                        true
                    } catch (_: SecurityException) {
                        true
                    }
                }.map { displayName(context, it) }
            }
            if (failed.isNotEmpty()) message = Message(R.string.not_imported, failed.joinToString())
            read()
        }
    }
}
