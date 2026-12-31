package com.cpsauldev.sapere.sync

import com.cpsauldev.sapere.backup.EncryptedInput
import com.cpsauldev.sapere.backup.EncryptedOutput
import com.cpsauldev.sapere.core.NativeCore
import com.cpsauldev.sapere.vault.Envelope
import com.cpsauldev.sapere.vault.VaultKey
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val SIGNATURE = 16

/**
 * Encrypts what is on the servers that the Flutter app doesn't know.
 *
 * The contents are like the ones of an encrypted backup, so nobody can change
 * them. They start with their path, so that the server can't give one file
 * instead of another, and with the version that they replaced.
 *
 * A path is always encrypted into the same name, because its initialization
 * vector is a signature of the path itself.
 */
class SealedCipher(private val key: VaultKey) : FileCipher {
    private val signing = derive("Sapere names: signature")
    private val hiding = derive("Sapere names: encryption")

    private fun derive(use: String) = sign(SecretKeySpec(key.secret, "HmacSHA256"), use.toByteArray())

    private fun sign(key: SecretKeySpec, contents: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(key) }.doFinal(contents)

    override fun encrypt(from: InputStream, to: OutputStream, path: String, replaced: String) {
        val output = EncryptedOutput(to, key)
        DataOutputStream(output).run {
            writeUTF(path)
            writeUTF(replaced)
        }
        from.copyTo(output)
        output.finish()
    }

    override fun decrypt(from: InputStream, to: OutputStream, path: String): String {
        val input = DataInputStream(EncryptedInput(from, key.secret))
        if (input.readUTF() != path) throw FileException("The file is another one")
        val replaced = input.readUTF()
        input.copyTo(to)
        return replaced
    }

    override fun encryptPath(path: String): String {
        val contents = path.toByteArray()
        val signature = sign(SecretKeySpec(signing, "HmacSHA256"), contents).copyOf(SIGNATURE)
        val name = Base64.getUrlEncoder().withoutPadding().encodeToString(signature + hide(contents, signature)) + EXTENSION
        if (name.length > MAX_NAME) throw FileException("The name is too long")
        return name
    }

    override fun decryptPath(name: String): String? {
        val encoded = name.removeSuffix(EXTENSION)
        if (encoded == name) return null
        val bytes = try {
            Base64.getUrlDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (bytes.size <= SIGNATURE) return null
        val signature = bytes.copyOf(SIGNATURE)
        val contents = hide(bytes.copyOfRange(SIGNATURE, bytes.size), signature)
        val isRight = sign(SecretKeySpec(signing, "HmacSHA256"), contents).copyOf(SIGNATURE).contentEquals(signature)
        return if (isRight) String(contents) else null
    }

    /** Also undoes it. */
    private fun hide(contents: ByteArray, signature: ByteArray): ByteArray = Cipher.getInstance("AES/CTR/NoPadding")
        .apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(hiding, "AES"), IvParameterSpec(signature)) }.doFinal(contents)

    companion object : CipherFormat {
        private const val EXTENSION = ".sapere"

        /** The longest one that Drime allows. */
        private const val MAX_NAME = 255

        override val configName = "key.sapere"

        override fun open(password: String, config: String): FileCipher {
            val envelope = try {
                Envelope.parse(config)?.takeIf { it.isSupported }
            } catch (_: IllegalArgumentException) {
                null
            } ?: throw FileException("Unknown $configName")
            val secret = NativeCore.unlock(envelope.bytes, password.toByteArray()) ?: throw WrongPasswordException()
            return SealedCipher(VaultKey(envelope, secret))
        }

        override fun newConfig(password: String) = "${Envelope.of(NativeCore.createKey(password.toByteArray()))}"
    }
}
