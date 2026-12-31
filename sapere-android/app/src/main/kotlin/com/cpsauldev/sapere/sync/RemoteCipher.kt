package com.cpsauldev.sapere.sync

import com.cpsauldev.sapere.readAll
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONException
import org.json.JSONObject

private const val SALT = "8MnPs64@R&mF8XjWeLrD"
private const val BLOCK = 16

/** The encryption password isn't the one of the files on the server. */
class WrongPasswordException : IOException("Wrong encryption password")

/** Something is wrong with one file, but the others can still be synced. */
class FileException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Encrypts the files and their names. */
interface FileCipher {
    /** The [replaced] version is the one that the file had on the server. */
    fun encrypt(from: InputStream, to: OutputStream, path: String, replaced: String)

    /**
     * Returns the version that this one replaced, or nothing if it isn't known.
     * Throws an IOException if it was encrypted in another way.
     */
    fun decrypt(from: InputStream, to: OutputStream, path: String): String

    /** The name on the server of a file, such as `/School/Maths.sbn2`. */
    fun encryptPath(path: String): String

    /** Returns null if it isn't the name of an encrypted file. */
    fun decryptPath(name: String): String?
}

/** One of the ways to encrypt a folder. */
interface CipherFormat {
    /** The name of the file with what every device needs to have the same key. */
    val configName: String

    /** Checks the password with the [config] on the server. Throws a [WrongPasswordException]. */
    fun open(password: String, config: String): FileCipher

    /** The contents of a new [configName]. */
    fun newConfig(password: String): String
}

/**
 * Encrypts what is on the server like the Flutter app does, so that both can share a folder.
 *
 * It's AES-CTR with PKCS #7 padding. The key comes from the password, and all
 * the files have the same initialization vector. A file keeps its name on the
 * server when it changes because its path is always encrypted into the same one.
 */
class RemoteCipher(password: String, private val iv: ByteArray) : FileCipher {
    private val key = SecretKeySpec(MessageDigest.getInstance("SHA-256").digest((password + SALT).toByteArray()), "AES")

    override fun encrypt(from: InputStream, to: OutputStream, path: String, replaced: String) = to.write(encrypt(from.readAll()))

    override fun decrypt(from: InputStream, to: OutputStream, path: String): String {
        to.write(decrypt(from.readAll()))
        return ""
    }

    fun encrypt(contents: ByteArray): ByteArray {
        val padding = BLOCK - contents.size % BLOCK
        val padded = contents.copyOf(contents.size + padding)
        padded.fill(padding.toByte(), contents.size)
        return cipher(Cipher.ENCRYPT_MODE).doFinal(padded)
    }

    /** Throws a [FileException] if it was encrypted in another way. */
    fun decrypt(encrypted: ByteArray): ByteArray {
        val padded = cipher(Cipher.DECRYPT_MODE).doFinal(encrypted)
        val padding = padded.lastOrNull()?.toInt() ?: 0
        val length = padded.size - padding
        val isPadded = padding in 1..BLOCK && length >= 0 && (length until padded.size).all { padded[it].toInt() == padding }
        if (!isPadded) throw FileException("The file isn't encrypted with this password")
        return padded.copyOf(length)
    }

    private fun cipher(mode: Int) = Cipher.getInstance("AES/CTR/NoPadding").apply { init(mode, key, IvParameterSpec(this@RemoteCipher.iv)) }

    override fun encryptPath(path: String): String =
        encrypt(path.toByteArray()).joinToString("") { "%02x".format(it) } + EXTENSION

    override fun decryptPath(name: String): String? {
        val hex = name.removeSuffix(EXTENSION)
        if (hex == name || hex.length % 2 != 0) return null
        val bytes = ByteArray(hex.length / 2) {
            hex.substring(2 * it, 2 * it + 2).toIntOrNull(16)?.toByte() ?: return null
        }
        return try {
            // Older versions of the Flutter app started some paths like this
            String(decrypt(bytes)).replace(Regex("^null/"), "/")
        } catch (_: IOException) {
            null
        }
    }

    companion object : CipherFormat {
        private const val EXTENSION = ".sbe"

        override val configName = "config.sbc"

        override fun open(password: String, config: String): RemoteCipher = try {
            val json = JSONObject(config)
            val cipher = RemoteCipher(password, Base64.getDecoder().decode(json.getString("iv")))
            val key = Base64.getDecoder().decode(cipher.decrypt(Base64.getDecoder().decode(json.getString("key"))))
            if (key.size != 32) throw WrongPasswordException()
            cipher
        } catch (_: JSONException) {
            throw IOException("Damaged $configName")
        } catch (_: IllegalArgumentException) {
            throw WrongPasswordException()
        } catch (_: IOException) {
            throw WrongPasswordException()
        }

        /** The Flutter app needs a key there too. */
        override fun newConfig(password: String): String {
            val random = SecureRandom()
            val iv = ByteArray(BLOCK).also(random::nextBytes)
            val key = Base64.getEncoder().encode(ByteArray(32).also(random::nextBytes))
            return JSONObject()
                .put("key", Base64.getEncoder().encodeToString(RemoteCipher(password, iv).encrypt(key)))
                .put("iv", Base64.getEncoder().encodeToString(iv))
                .toString()
        }
    }
}
