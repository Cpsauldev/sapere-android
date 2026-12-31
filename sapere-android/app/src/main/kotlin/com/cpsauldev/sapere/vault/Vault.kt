package com.cpsauldev.sapere.vault

import android.os.SystemClock
import android.util.Base64
import androidx.compose.runtime.mutableStateMapOf
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.core.NativeCore
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long the notes stay unlocked without the app, or without a protected note, on screen. */
private const val LOCK_DELAY = 60_000L

private val MAGIC = "SAPERENC".toByteArray()

/** The start of a protected file. See `vault.rs` for the format. */
class Envelope private constructor(val bytes: ByteArray) {
    /** Which key it has, whatever its password is. */
    val id: String get() = Base64.encodeToString(bytes, 40, 16, Base64.NO_WRAP)

    /** Whether this version of the app knows the format. */
    val isSupported get() = (8..10).all { bytes[it] == 1.toByte() }

    override fun toString(): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    companion object {
        const val LENGTH = 128

        fun isProtected(start: ByteArray) = start.size >= MAGIC.size && MAGIC.indices.all { start[it] == MAGIC[it] }

        /** Returns null if the file isn't protected. Throws an IOException if it's damaged. */
        fun of(start: ByteArray): Envelope? {
            if (!isProtected(start)) return null
            if (start.size < LENGTH) throw IOException("The protected file is cut off")
            return Envelope(start.copyOf(LENGTH))
        }

        fun parse(text: String): Envelope? = of(Base64.decode(text, Base64.NO_WRAP))
    }
}

/** What encrypts the notes. */
class VaultKey(val envelope: Envelope, val secret: ByteArray) {
    val id get() = envelope.id
}

/** The note can't be read without the password. */
class LockedException : IOException("The note is locked")

/**
 * The password of the protected notes, and their keys while they're being used.
 *
 * There's usually only one key, unless notes were protected on another device with another password.
 */
class Vault(private val settings: Settings) {
    /** Reading it from a screen subscribes the screen. */
    private val keys = mutableStateMapOf<String, VaultKey>()
    private val scope = CoroutineScope(Dispatchers.Main.immediate)

    private var openNotes = 0
    private var isInBackground = false
    private var locking: Job? = null
    private var lockTime = Long.MAX_VALUE

    /** Has the key with the password that is in use now. Null until the person chooses one. */
    var envelope: Envelope?
        get() = settings.vaultEnvelope.ifEmpty { null }?.let(Envelope::parse)
        private set(value) {
            settings.vaultEnvelope = value.toString()
        }

    /** Null if it's locked. */
    fun keyFor(envelope: Envelope): VaultKey? = keys[envelope.id]

    fun encrypt(contents: ByteArray, key: VaultKey): ByteArray {
        // The password may have changed since the note was opened
        val current = keys[key.id] ?: key
        return NativeCore.encrypt(contents, current.envelope.bytes, current.secret)
    }

    /** Returns the file as it is if it isn't protected. */
    fun decrypt(file: ByteArray): ByteArray {
        val key = keyFor(Envelope.of(file) ?: return file) ?: throw LockedException()
        return NativeCore.decrypt(file, key.secret)
    }

    suspend fun createPassword(password: String): VaultKey {
        val key = work {
            val made = NativeCore.createKey(password.toByteArray())
            VaultKey(Envelope.of(made)!!, made.copyOfRange(Envelope.LENGTH, made.size))
        }
        envelope = key.envelope
        add(key)
        return key
    }

    /** Returns null if the password is wrong. */
    suspend fun unlock(envelope: Envelope, password: String): VaultKey? {
        val current = this.envelope
        // The note may still have the password from before it was changed
        val candidates = listOfNotNull(envelope, current?.takeIf { it.id == envelope.id && "$it" != "$envelope" })
        val key = work {
            candidates.firstNotNullOfOrNull { candidate ->
                NativeCore.unlock(candidate.bytes, password.toByteArray())?.let { VaultKey(candidate, it) }
            }
        } ?: return null
        if (current == null || current.id == key.id) this.envelope = key.envelope
        add(key)
        return key
    }

    /** With a key that was saved on this device. */
    fun unlock(envelope: Envelope, secret: ByteArray): VaultKey = VaultKey(envelope, secret).also(::add)

    /** The notes still have the old password. See `NoteStore.replaceEnvelope`. */
    suspend fun changePassword(key: VaultKey, password: String): VaultKey {
        val changed = work { NativeCore.changePassword(key.envelope.bytes, key.secret, password.toByteArray()) }
        val new = VaultKey(Envelope.of(changed)!!, key.secret)
        envelope = new.envelope
        add(new)
        return new
    }

    /** For notes that come from another device. */
    fun adopt(envelope: Envelope) {
        if (this.envelope == null) this.envelope = envelope
    }

    private suspend fun <T> work(action: () -> T) = withContext(Dispatchers.Default) { action() }

    private fun add(key: VaultKey) {
        keys[key.id] = key
        scheduleLock()
    }

    fun lock() {
        locking?.cancel()
        lockTime = Long.MAX_VALUE
        keys.clear()
    }

    private fun scheduleLock() {
        locking?.cancel()
        lockTime = Long.MAX_VALUE
        if (keys.isEmpty() || openNotes > 0 && !isInBackground) return
        lockTime = SystemClock.elapsedRealtime() + LOCK_DELAY
        locking = scope.launch {
            delay(LOCK_DELAY)
            lock()
        }
    }

    fun noteOpened() {
        openNotes++
        scheduleLock()
    }

    fun noteClosed() {
        openNotes--
        scheduleLock()
    }

    fun appHidden() {
        isInBackground = true
        scheduleLock()
    }

    fun appShown() {
        isInBackground = false
        // The wait may have been paused in the background
        if (SystemClock.elapsedRealtime() >= lockTime) lock() else scheduleLock()
    }
}
