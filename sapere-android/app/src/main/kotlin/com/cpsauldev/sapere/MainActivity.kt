package com.cpsauldev.sapere

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.cpsauldev.sapere.ai.ReadingAssistant
import com.cpsauldev.sapere.backup.BackupWorker
import com.cpsauldev.sapere.backup.Backups
import com.cpsauldev.sapere.books.BookStore
import com.cpsauldev.sapere.books.ProtectedBookException
import com.cpsauldev.sapere.books.ReaderActivity
import com.cpsauldev.sapere.books.isBook
import com.cpsauldev.sapere.editor.EditorScreen
import com.cpsauldev.sapere.library.HomeScreen
import com.cpsauldev.sapere.library.Section
import com.cpsauldev.sapere.sync.SyncWorker
import com.cpsauldev.sapere.sync.Syncer
import com.cpsauldev.sapere.vault.DeviceKey
import com.cpsauldev.sapere.vault.DevicePin
import com.cpsauldev.sapere.vault.KeystoreCipher
import com.cpsauldev.sapere.vault.LocalVaultPrompts
import com.cpsauldev.sapere.vault.ProtectedNote
import com.cpsauldev.sapere.vault.VaultDialogs
import com.cpsauldev.sapere.vault.VaultPrompts
import java.io.File
import java.io.IOException
import kotlinx.coroutines.launch

private const val OPEN_NOTE = "openNote"

/** Other apps can also ask for it, so it only opens notes of this one. */
private const val SHOW_NOTE = "com.cpsauldev.sapere.SHOW_NOTE"
private const val OPENED = "opened"
private const val SECTION = "section"

class MainActivity : ComponentActivity() {
    private val store by lazy { NoteStore.of(this) }
    private val syncer by lazy { Syncer.of(this) }
    private val prompts by lazy { 
        val pin = DevicePin(getSharedPreferences("pin", MODE_PRIVATE), KeystoreCipher("pin"))
        VaultPrompts(store, DeviceKey(this), pin, this)
    }

    private val pen by lazy { XiaomiPen(applicationContext) }

    /** The open note is there, also after it's renamed. Null in the library. */
    private var openNote by mutableStateOf<String?>(null)

    /** Goes up with each note that's opened, so that each one has its own screen. */
    private var opened by mutableIntStateOf(0)
    private var section by mutableStateOf(Section.Folders)

    /** Empty when there is nothing else to show. */
    private var welcome by mutableStateOf(emptyList<WelcomeStep>())

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        openNote = savedInstanceState?.getString(OPEN_NOTE)
        welcome = welcomeSteps(Settings.of(this), isUpdated(), { ReadingAssistant.of(this).isReady })
        // The same one, so that the editor goes on when the screen turns
        opened = savedInstanceState?.getInt(OPENED) ?: 0
        savedInstanceState?.getInt(SECTION)?.let { section = Section.entries[it] }
        if (savedInstanceState == null) {
            // The process may be the one of the last time
            Tips.close()
            openFrom(intent)
            val clears = Settings.of(this).clearsWhiteboard
            if (clears) lifecycleScope.launch { store.change { clearWhiteboard() } }
        }
        setContent {
            val isDark = isDarkTheme()
            LaunchedEffect(isDark) {
                // The icons of the system have to be seen on the theme of the app
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark }
                enableEdgeToEdge(style, style)
            }
            SapereTheme {
                CompositionLocalProvider(LocalVaultPrompts provides prompts, LocalXiaomiPen provides pen) {
                    when (val path = openNote) {
                        null -> if (welcome.isEmpty()) {
                            HomeScreen(store, section, { section = it }, onOpen = ::open, onOpenWhiteboard = ::openWhiteboard)
                            TipDialog()
                        } else {
                            Welcome(welcome) { welcome = emptyList() }
                        }
                        else -> key(opened) { Note(File(path)) }
                    }
                    VaultDialogs(prompts)
                }
            }
        }
    }

    @Composable
    private fun Note(file: File) = ProtectedNote(store, file, onClose = { openNote = null }) {
        EditorScreen(
            store,
            file,
            fixedTitle = if (store.isWhiteboard(file)) stringResource(R.string.whiteboard) else null,
            isBoard = store.isWhiteboard(file),
            onMove = { openNote = it.path },
            onClose = {
                openNote = null
                Tips.finished(Settings.of(this))
            },
        )
    }

    /** Here because the gestures have to work whatever has the focus. Lint mistakes it for a method of AndroidX. */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent) = pen.use(event) || super.dispatchKeyEvent(event)

    override fun onStart() {
        super.onStart()
        store.vault.appShown()
        syncer.request(0)
        if (syncer.isReady && Settings.of(this).syncsInBackground) SyncWorker.setRegular(this, true)
        if (Backups.of(this).place != null) BackupWorker.setRegular(this, true)
    }

    override fun onStop() {
        super.onStop()
        store.vault.appHidden()
        if (syncer.isBusy) SyncWorker.finish(this)
        if (Backups.of(this).isBackingUp) BackupWorker.finish(this)
    }

    private fun open(note: File) {
        Tips.used(Settings.of(this))
        opened++
        openNote = note.path
    }

    /** If it's already open, it stays as it is. */
    private fun show(path: String) {
        lifecycleScope.launch {
            val note = store.change { noteAt(path) } ?: return@launch
            if (openNote?.let(::File)?.canonicalFile != note.canonicalFile) open(note)
        }
    }

    private fun openWhiteboard() {
        lifecycleScope.launch {
            try {
                open(store.change { whiteboard(Settings.of(this@MainActivity).paper) })
            } catch (_: IOException) {
                Toast.makeText(this@MainActivity, R.string.not_opened, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(OPEN_NOTE, openNote)
        outState.putInt(OPENED, opened)
        outState.putInt(SECTION, section.ordinal)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** Imports the note or PDF that another app opened or shared with this one. */
    private fun openFrom(intent: Intent) {
        if (intent.action == SHOW_NOTE) return show(intent.getStringExtra(OPEN_NOTE).orEmpty())
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        } ?: return
        lifecycleScope.launch {
            try {
                if (isBook(this@MainActivity, uri)) {
                    val book = BookStore.of(this@MainActivity).import(uri)
                    // Where the person comes back to
                    section = Section.Books
                    ReaderActivity.open(this@MainActivity, book)
                    return@launch
                }
                open(store.change { import(this@MainActivity, uri) })
            } catch (_: ProtectedBookException) {
                val message = getString(R.string.book_protected, displayName(this@MainActivity, uri))
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
            } catch (_: IOException) {
                notImported(uri)
            } catch (_: SecurityException) {
                notImported(uri)
            }
        }
    }

    private fun notImported(uri: Uri) {
        val message = getString(R.string.not_imported, displayName(this, uri))
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        /** Shows a note, over what there is. */
        fun openNote(context: Context, note: File) = context.startActivity(
            Intent(context, MainActivity::class.java).setAction(SHOW_NOTE).putExtra(OPEN_NOTE, note.path),
        )
    }
}
