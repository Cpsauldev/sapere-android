package com.cpsauldev.sapere.vault

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import com.cpsauldev.sapere.R
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val ALIAS = "vault"
private const val KEY_ID = "keyId"
private const val IV = "iv"
private const val SECRET = "secret"

/**
 * The key of the protected notes on this device, encrypted with another one from
 * the Android Keystore that can only be used right after the fingerprint (or
 * another secure biometric) of the person is recognized.
 */
class DeviceKey(context: Context) {
    private val saved = context.getSharedPreferences("vault", Context.MODE_PRIVATE)

    /** Older versions can't tell whether the biometrics are secure. */
    private val biometrics =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) null else context.getSystemService(BiometricManager::class.java)

    @get:SuppressLint("NewApi")
    val isAvailable: Boolean
        get() = biometrics?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS

    fun isFor(envelope: Envelope) = saved.getString(KEY_ID, null) == envelope.id

    /** Asks for the fingerprint first. Returns false if it's cancelled or fails. */
    @SuppressLint("NewApi")
    suspend fun save(activity: Activity, key: VaultKey): Boolean = withKeystore {
        // The previous key can't be decrypted anymore
        saved.edit { clear() }
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, createKey()) }
        val encrypted = authenticate(activity, cipher)?.doFinal(key.secret) ?: return@withKeystore null
        saved.edit {
            putString(KEY_ID, key.id)
            putString(IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            putString(SECRET, Base64.encodeToString(encrypted, Base64.NO_WRAP))
        }
    } != null

    /** Asks for the fingerprint. Returns null if the password is needed. */
    @SuppressLint("NewApi")
    suspend fun read(activity: Activity): ByteArray? = withKeystore {
        val iv = saved.getString(IV, null) ?: return@withKeystore null
        val secret = saved.getString(SECRET, null) ?: return@withKeystore null
        val key = keyStore().getKey(ALIAS, null) as SecretKey? ?: return@withKeystore null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        authenticate(activity, cipher)?.doFinal(Base64.decode(secret, Base64.NO_WRAP))
    }

    fun delete() {
        saved.edit { clear() }
        try {
            keyStore().deleteEntry(ALIAS)
        } catch (_: GeneralSecurityException) {
            // It's useless without the rest
        }
    }

    private inline fun <T> withKeystore(action: () -> T?): T? {
        if (!isAvailable) return null
        return try {
            action()
        } catch (_: KeyPermanentlyInvalidatedException) {
            // Android does this when the person adds another fingerprint
            delete()
            null
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun createKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            .setInvalidatedByBiometricEnrollment(true)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    /** Returns null if the person cancels. */
    @SuppressLint("MissingPermission")
    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun authenticate(activity: Activity, cipher: Cipher): Cipher? =
        suspendCancellableCoroutine { result ->
            val cancellation = CancellationSignal()
            result.invokeOnCancellation { cancellation.cancel() }
            fun finish(cipher: Cipher?) {
                if (result.isActive) result.resume(cipher)
            }
            BiometricPrompt.Builder(activity)
                .setTitle(activity.getString(R.string.unlock_notes))
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setConfirmationRequired(false)
                .setNegativeButton(activity.getString(R.string.use_password), activity.mainExecutor) { _, _ -> finish(null) }
                .build()
                .authenticate(
                    BiometricPrompt.CryptoObject(cipher),
                    cancellation,
                    activity.mainExecutor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(authentication: BiometricPrompt.AuthenticationResult) =
                            finish(authentication.cryptoObject?.cipher)

                        override fun onAuthenticationError(code: Int, message: CharSequence) = finish(null)
                    },
                )
        }
}
