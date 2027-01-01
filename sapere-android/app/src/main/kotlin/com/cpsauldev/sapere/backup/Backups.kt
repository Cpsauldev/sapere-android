package com.cpsauldev.sapere.backup

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.core.net.toUri
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.core.NativeCore
import com.cpsauldev.sapere.displayName
import com.cpsauldev.sapere.vault.DeviceCipher
import com.cpsauldev.sapere.vault.Envelope
import com.cpsauldev.sapere.vault.KeystoreCipher
import com.cpsauldev.sapere.vault.VaultKey
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val PLACE = "place"
private const val NAME = "name"
private const val KEY = "key"
private const val NEXT_KEY = "nextKey"
private const val FINGERPRINT = "fingerprint"
private const val LAST_BACKUP = "lastBackup"
private const val HAS_FAILED = "hasFailed"

private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

/** Where a backup is, for the screens. */
data class BackupPlace(val name: String, val isEncrypted: Boolean)

/**
 * Keeps a copy of all the notes in one file that the person chose.
 *
 * It's a file and not a folder because the apps of some clouds always let other
 * apps create files, but don't offer their folders to everyone.
 */
class Backups(
    private val context: Context,
    private val store: NoteStore,
    private val cipher: DeviceCipher,
    private val saved: SharedPreferences,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val order = Mutex()
    private val resolver: ContentResolver get() = context.contentResolver

    /** Null if there are no automatic backups. */
    var place by mutableStateOf(readPlace())
        private set
    var isBackingUp by mutableStateOf(false)
        private set

    /** In milliseconds, or 0. */
    var lastBackup by mutableStateOf(saved.getLong(LAST_BACKUP, 0))
        private set
    var hasFailed by mutableStateOf(saved.getBoolean(HAS_FAILED, false))
        private set

    /** Goes up when notes are restored, so that the lists show them. */
    var restorations by mutableIntStateOf(0)
        private set

    private fun readPlace() = saved.getString(NAME, null)?.let { BackupPlace(it, saved.contains(KEY)) }

    /**
     * Makes the key of the next place, or none without a password. It's saved
     * because Android can close the app while the person chooses the place.
     */
    suspend fun prepare(password: String?) = withContext(Dispatchers.Default) {
        val key = password?.let { cipher.encrypt(NativeCore.createKey(it.toByteArray())) }
        saved.edit { if (key == null) remove(NEXT_KEY) else putString(NEXT_KEY, Base64.encodeToString(key, Base64.NO_WRAP)) }
    }

    /** From now on, backs up to [uri]. Throws a SecurityException if the app can't keep using it. */
    suspend fun start(uri: Uri, isEncrypted: Boolean) {
        val key = saved.getString(NEXT_KEY, null)
        check((key != null) == isEncrypted) { "The key is missing" }
        val name = withContext(Dispatchers.IO) {
            resolver.takePersistableUriPermission(uri, ACCESS)
            // The app of a cloud can take a moment
            displayName(context, uri)
        }
        if (uri.toString() != saved.getString(PLACE, null)) release()
        saved.edit {
            clear()
            putString(PLACE, uri.toString())
            putString(NAME, name)
            if (key != null) putString(KEY, key)
        }
        refresh()
        BackupWorker.setRegular(context, true)
    }

    /** The file stays where it is. */
    fun stop() {
        BackupWorker.setRegular(context, false)
        release()
        saved.edit { clear() }
        refresh()
    }

    private fun release() {
        val old = saved.getString(PLACE, null) ?: return
        try {
            resolver.releasePersistableUriPermission(old.toUri(), ACCESS)
        } catch (_: SecurityException) {
            // The app that has the file could have been removed
        }
    }

    private fun refresh() {
        place = readPlace()
        lastBackup = saved.getLong(LAST_BACKUP, 0)
        hasFailed = saved.getBoolean(HAS_FAILED, false)
    }

    /** Backs up now, also if nothing changed. */
    fun request() {
        scope.launch { backUp(isForced = true) }
    }

    /** Returns false if it has to be tried again. */
    suspend fun backUp(isForced: Boolean = false): Boolean = order.withLock {
        val uri = saved.getString(PLACE, null) ?: return true
        val key = saved.getString(KEY, null)
        // Without notes, it would replace a backup that may be the only copy
        val fingerprint = store.change { fingerprint() } ?: return true
        if (!isForced && fingerprint == saved.getString(FINGERPRINT, null)) return true
        isBackingUp = true
        val isDone = try {
            withContext(Dispatchers.IO) { write(uri.toUri(), key) }
            true
        } catch (error: CancellationException) {
            throw error
        } catch (_: IOException) {
            false
        } catch (_: RuntimeException) {
            // From the app that has the file
            false
        } finally {
            isBackingUp = false
        }
        // The person may have chosen another place in the meantime
        if (saved.getString(PLACE, null) != uri || saved.getString(KEY, null) != key) return true
        saved.edit {
            putBoolean(HAS_FAILED, !isDone)
            if (isDone) {
                putString(FINGERPRINT, fingerprint)
                putLong(LAST_BACKUP, System.currentTimeMillis())
            }
        }
        refresh()
        isDone
    }

    private suspend fun write(uri: Uri, savedKey: String?) {
        // It's never saved without encryption if the person asked for it
        val key = savedKey?.let { readKey(it) ?: throw IOException("The key can't be read") }
        val temporary = File(context.noBackupFilesDir, "backup.tmp")
        try {
            // It's complete before it replaces the previous one
            temporary.outputStream().buffered().use { file ->
                if (key == null) {
                    store.writeBackup(file)
                } else {
                    val encrypted = EncryptedOutput(file, key)
                    store.writeBackup(encrypted)
                    encrypted.finish()
                }
            }
            openToReplace(uri).use { output -> temporary.inputStream().use { it.copyTo(output) } }
        } finally {
            temporary.delete()
        }
    }

    private fun openToReplace(uri: Uri): OutputStream =
        resolver.openOutputStream(uri, "wt") ?: throw IOException("Couldn't open the backup")

    private fun readKey(text: String): VaultKey? {
        val key = cipher.decrypt(Base64.decode(text, Base64.NO_WRAP)) ?: return null
        val envelope = Envelope.of(key) ?: return null
        return VaultKey(envelope, key.copyOfRange(Envelope.LENGTH, key.size))
    }

    // Restoring

    /** What the password of a backup opens. Null if it doesn't have one. Throws an IOException. */
    suspend fun envelopeOf(uri: Uri): Envelope? = read(uri) { EncryptedInput.envelopeOf(it) }

    /** Null if the password is wrong. */
    suspend fun unlock(envelope: Envelope, password: String): ByteArray? =
        withContext(Dispatchers.Default) { NativeCore.unlock(envelope.bytes, password.toByteArray()) }

    /** Returns how many notes weren't here. Throws an IOException if the backup is damaged. */
    suspend fun restore(uri: Uri, secret: ByteArray?): Int = order.withLock {
        val count = read(uri) {
            store.readBackup(if (secret == null) it else EncryptedInput(it, secret), File(context.noBackupFilesDir, "restoring"))
        }
        restorations++
        count
    }

    private suspend fun <T> read(uri: Uri, action: suspend (InputStream) -> T): T = withContext(Dispatchers.IO) {
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("Couldn't open the backup")
            input.buffered().use { action(it) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: RuntimeException) {
            // From the app that has the file, or from a damaged one
            throw IOException("Couldn't read the backup", error)
        }
    }

    companion object {
        private var instance: Backups? = null

        fun of(context: Context): Backups {
            val store = NoteStore.of(context)
            val app = context.applicationContext
            return instance?.takeIf { it.store == store }
                ?: Backups(app, store, KeystoreCipher("backup"), app.getSharedPreferences("backup", Context.MODE_PRIVATE))
                    .also { instance = it }
        }
    }
}
