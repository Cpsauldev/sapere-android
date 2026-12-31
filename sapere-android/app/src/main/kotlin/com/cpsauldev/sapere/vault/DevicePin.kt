package com.cpsauldev.sapere.vault

import android.content.SharedPreferences
import android.util.Base64
import androidx.core.content.edit
import com.cpsauldev.sapere.core.NativeCore
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val KEY_ID = "keyId"
private const val WRAPPED = "wrapped"
private const val TRIES = "tries"

const val MIN_PIN_LENGTH = 4
const val MAX_PIN_TRIES = 5

/** Encrypts with something that can't be taken out of the device. */
interface DeviceCipher {
    fun encrypt(contents: ByteArray): ByteArray

    /** Returns null if it was encrypted on another device. */
    fun decrypt(encrypted: ByteArray): ByteArray?
}

/**
 * A PIN for the protected notes, on a device without a fingerprint reader.
 *
 * It would be easy to guess for someone with the files, so the notes don't
 * depend on it. It only opens a copy of their key on this device. That copy
 * can't be read elsewhere, and it's deleted after a few wrong PINs. Then the
 * password is needed.
 */
class DevicePin(private val saved: SharedPreferences, private val cipher: DeviceCipher) {
    fun isFor(envelope: Envelope) = saved.getString(KEY_ID, null) == envelope.id

    suspend fun save(pin: String, key: VaultKey) = withContext(Dispatchers.Default) {
        // The same key, with the PIN instead of the password
        val wrapped = NativeCore.changePassword(key.envelope.bytes, key.secret, pin.toByteArray())
        val encrypted = cipher.encrypt(wrapped)
        saved.edit {
            putString(KEY_ID, key.id)
            putString(WRAPPED, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            remove(TRIES)
        }
    }

    /** Returns null if the PIN is wrong. After too many, [isFor] is false. */
    suspend fun read(pin: String): ByteArray? = withContext(Dispatchers.Default) {
        val encrypted = Base64.decode(saved.getString(WRAPPED, null) ?: return@withContext null, Base64.NO_WRAP)
        // It counts before trying, so closing the app doesn't give another one
        val tries = saved.getInt(TRIES, 0) + 1
        saved.edit(commit = true) { putInt(TRIES, tries) }
        val wrapped = cipher.decrypt(encrypted)
        val key = try {
            wrapped?.let { NativeCore.unlock(it, pin.toByteArray()) }
        } catch (_: IOException) {
            null
        }
        if (key != null) saved.edit { remove(TRIES) } else if (wrapped == null || tries >= MAX_PIN_TRIES) delete()
        key
    }

    fun delete() = saved.edit { clear() }
}
