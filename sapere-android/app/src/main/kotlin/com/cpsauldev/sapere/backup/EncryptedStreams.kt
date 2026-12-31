package com.cpsauldev.sapere.backup

import com.cpsauldev.sapere.core.NativeCore
import com.cpsauldev.sapere.vault.Envelope
import com.cpsauldev.sapere.vault.VaultKey
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom

private val MAGIC = "SAPEREBK".toByteArray()
private const val VERSION = 1

/** How much is encrypted at a time, because a backup doesn't fit in the memory. */
private const val PIECE = 1 shl 20

private const val ID = 16
private const val PIECE_HEADER = ID + Int.SIZE_BYTES + 1

/** More than what the encryption adds to a piece. */
private const val MAX_OVERHEAD = 4096

/**
 * Encrypts a file of any size.
 *
 * After [MAGIC] and the version, there are pieces with their length before
 * them. Each one is encrypted like a protected note, and starts with a random
 * identifier of the file, its position, and whether it's the last one. So
 * nobody can remove, repeat, or reorder pieces, or mix the ones of two files.
 */
class EncryptedOutput(output: OutputStream, private val key: VaultKey) : OutputStream() {
    private val output = DataOutputStream(output)
    private val id = ByteArray(ID).also(SecureRandom()::nextBytes)
    private val piece = ByteBuffer.allocate(PIECE_HEADER + PIECE)
    private var count = 0

    init {
        this.output.write(MAGIC)
        this.output.write(VERSION)
        startPiece()
    }

    private fun startPiece() {
        piece.clear()
        piece.put(id).putInt(count++).put(0)
    }

    private fun writePiece(isLast: Boolean) {
        if (isLast) piece.put(PIECE_HEADER - 1, 1)
        val encrypted = NativeCore.encrypt(piece.array().copyOf(piece.position()), key.envelope.bytes, key.secret)
        output.writeInt(encrypted.size)
        output.write(encrypted)
    }

    override fun write(byte: Int) = write(byteArrayOf(byte.toByte()))

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        var written = 0
        while (written < length) {
            if (!piece.hasRemaining()) {
                writePiece(isLast = false)
                startPiece()
            }
            val part = minOf(piece.remaining(), length - written)
            piece.put(bytes, offset + written, part)
            written += part
        }
    }

    /** Without this, the file counts as cut off. It doesn't close the other stream. */
    fun finish() {
        writePiece(isLast = true)
        output.flush()
    }
}

/** Reads what [EncryptedOutput] wrote. Throws an IOException if something is missing or was changed. */
class EncryptedInput(input: InputStream, private val secret: ByteArray) : InputStream() {
    private val input = DataInputStream(input)
    private var piece: ByteBuffer
    private var id: ByteBuffer? = null
    private var count = 0
    private var isLast = false

    init {
        readStart(this.input)
        piece = readPiece()
    }

    private fun readPiece(): ByteBuffer {
        val contents = ByteBuffer.wrap(NativeCore.decrypt(readEncrypted(input), secret))
        if (contents.remaining() < PIECE_HEADER) throw IOException("Damaged backup")
        val found = ByteBuffer.wrap(ByteArray(ID).also(contents::get))
        if (found != (id ?: found) || contents.getInt() != count) throw IOException("Damaged backup")
        id = found
        count++
        isLast = contents.get() == 1.toByte()
        return contents
    }

    override fun read(): Int {
        val byte = ByteArray(1)
        return if (read(byte) < 0) -1 else byte[0].toInt() and 0xff
    }

    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (!piece.hasRemaining()) {
            if (isLast) return -1
            piece = readPiece()
        }
        val part = minOf(piece.remaining(), length)
        piece.get(bytes, offset, part)
        return part
    }

    companion object {
        /** What the password opens. Null if the file isn't encrypted. */
        fun envelopeOf(input: InputStream): Envelope? {
            val data = DataInputStream(input)
            try {
                if (!readStart(data, isRequired = false)) return null
                return Envelope.of(readEncrypted(data))?.takeIf { it.isSupported } ?: throw IOException("Unknown encryption")
            } catch (error: EOFException) {
                throw IOException("The backup is cut off", error)
            }
        }

        private fun readStart(input: DataInputStream, isRequired: Boolean = true): Boolean {
            val start = ByteArray(MAGIC.size)
            input.readFully(start)
            if (!start.contentEquals(MAGIC)) {
                if (isRequired) throw IOException("It isn't an encrypted backup")
                return false
            }
            if (input.read() != VERSION) throw IOException("A newer app made the backup")
            return true
        }

        private fun readEncrypted(input: DataInputStream): ByteArray {
            val length = input.readInt()
            if (length !in 1..PIECE + MAX_OVERHEAD) throw IOException("Damaged backup")
            return ByteArray(length).also(input::readFully)
        }
    }
}
