package com.cpsauldev.sapere

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkManager
import com.cpsauldev.sapere.backup.Backups
import com.cpsauldev.sapere.backup.EncryptedInput
import com.cpsauldev.sapere.backup.EncryptedOutput
import com.cpsauldev.sapere.core.NativeCore
import com.cpsauldev.sapere.vault.DeviceCipher
import com.cpsauldev.sapere.vault.Envelope
import com.cpsauldev.sapere.vault.Vault
import com.cpsauldev.sapere.vault.VaultKey
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

private const val PASSWORD = "una contraseña"

@RunWith(AndroidJUnit4::class)
class BackupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val saved = context.getSharedPreferences("test-backup", Context.MODE_PRIVATE)
    @get:Rule val folder = TemporaryFolder()

    private val store by lazy { newStore() }
    private val backups by lazy { backupsOf(store) }
    private val file by lazy { folder.newFile("Sapere.sapere") }

    /** The one of a device, or null for the one of another device. */
    private var hasKeys = true
    private val cipher = object : DeviceCipher {
        override fun encrypt(contents: ByteArray) = contents.reversedArray()
        override fun decrypt(encrypted: ByteArray) = if (hasKeys) encrypted.reversedArray() else null
    }

    @Before
    fun forgetPlace() {
        saved.edit().clear().commit()
        if (!WorkManager.isInitialized()) WorkManager.initialize(context, Configuration.Builder().build())
    }

    private fun newStore() = NoteStore(folder.newFolder(), folder.newFolder(), Vault(Settings.of(context)))
    private fun backupsOf(store: NoteStore) = Backups(context, store, cipher, saved)

    private fun addNotes() {
        val source = testFile("sbn_examples/v19_separate_assets.sbn2")
        File(store.root, "Clase/Física").mkdirs()
        source.copyTo(File(store.root, "Clase/Física/Óptica.sbn2"))
        File(store.root, "Clase/Física/Óptica.sbn2.0").writeBytes(Random(1).nextBytes(3_000_000))
        source.copyTo(File(store.root, "Suelta.sbn2")).setLastModified(1_700_000_000_000)
    }

    private fun backUp(password: String?) = runBlocking {
        backups.prepare(password)
        backups.start(Uri.fromFile(file), isEncrypted = password != null)
        assertTrue(backups.backUp(isForced = true))
        assertFalse(backups.hasFailed)
        assertTrue(backups.lastBackup > 0)
    }

    private fun contentsOf(store: NoteStore) = store.parts().associate { store.pathOf(it) to it.readBytes().contentHashCode() }

    @Test
    fun `restores an encrypted backup on another device`() = runBlocking {
        addNotes()
        backUp(PASSWORD)
        assertEquals(true, backups.place?.isEncrypted)
        val contents = String(file.readBytes(), Charsets.ISO_8859_1)
        assertFalse("ptica" in contents || "sbn2" in contents)

        val other = newStore()
        val restoring = backupsOf(other)
        val envelope = restoring.envelopeOf(Uri.fromFile(file))!!
        assertNull(restoring.unlock(envelope, "otra contraseña"))
        val secret = restoring.unlock(envelope, PASSWORD)
        assertNotNull(secret)
        assertEquals(2, restoring.restore(Uri.fromFile(file), secret))
        assertEquals(contentsOf(store), contentsOf(other))
        assertEquals(1_700_000_000_000, File(other.root, "Suelta.sbn2").lastModified())
    }

    @Test
    fun `other apps can open a backup without a password`() = runBlocking {
        addNotes()
        backUp(null)
        assertEquals(false, backups.place?.isEncrypted)
        assertNull(backups.envelopeOf(Uri.fromFile(file)))
        ZipFile(file).use { assertNotNull(it.getEntry("Clase/Física/Óptica.sbn2.0")) }
    }

    @Test
    fun `restoring keeps the notes that are here`() = runBlocking {
        addNotes()
        backUp(null)
        val mine = File(store.root, "Suelta.sbn2")
        store.save(mine, testFile("sbn_examples/v11_image_svg.sbn").readBytes())
        val changed = mine.readBytes()
        assertEquals(1, backups.restore(Uri.fromFile(file), null))
        assertArrayEquals(changed, mine.readBytes())
        assertTrue(File(store.root, "Suelta (2).sbn2").exists())
        assertEquals(3, store.list().size)
    }

    @Test
    fun `only backs up when something changed`() = runBlocking {
        addNotes()
        backUp(PASSWORD)
        file.writeText("")
        assertTrue(backups.backUp())
        assertEquals(0, file.length())
        store.save(File(store.root, "Suelta.sbn2"), byteArrayOf(1))
        assertTrue(backups.backUp())
        assertTrue(file.length() > 0)
    }

    @Test
    fun `an app without notes doesn't replace the backup`() = runBlocking {
        addNotes()
        backUp(null)
        val before = file.readBytes()
        store.root.deleteRecursively()
        assertTrue(backups.backUp(isForced = true))
        assertArrayEquals(before, file.readBytes())
    }

    @Test
    fun `never saves without encryption if the key is lost`() = runBlocking {
        addNotes()
        backUp(PASSWORD)
        val before = file.readBytes()
        hasKeys = false
        assertFalse(backups.backUp(isForced = true))
        assertTrue(backups.hasFailed)
        assertArrayEquals(before, file.readBytes())
    }

    @Test
    fun `a damaged backup changes nothing`() = runBlocking {
        addNotes()
        for (password in listOf(null, PASSWORD)) {
            backUp(password)
            val whole = file.readBytes()
            val other = newStore()
            val restoring = backupsOf(other)
            val secret = restoring.envelopeOf(Uri.fromFile(file))?.let { restoring.unlock(it, PASSWORD) }
            for (length in listOf(whole.size * 2 / 3, whole.size / 2, 0)) {
                file.writeBytes(whole.copyOf(length))
                assertThrows(IOException::class.java) { runBlocking { restoring.restore(Uri.fromFile(file), secret) } }
                assertTrue(other.parts().isEmpty())
            }
        }
    }

    @Test
    fun `encrypts files of any size, and notices changes`() {
        val made = NativeCore.createKey(PASSWORD.toByteArray())
        val key = VaultKey(Envelope.of(made)!!, made.copyOfRange(Envelope.LENGTH, made.size))
        fun encrypt(contents: ByteArray) = ByteArrayOutputStream().also { output ->
            EncryptedOutput(output, key).apply { write(contents) }.finish()
        }.toByteArray()

        fun decrypt(file: ByteArray) = EncryptedInput(file.inputStream(), key.secret).readBytes()

        for (size in listOf(0, 1, 1 shl 20, (1 shl 20) + 1, 2_500_000)) {
            val contents = Random(size).nextBytes(size)
            assertArrayEquals(contents, decrypt(encrypt(contents)))
        }

        val file = encrypt(ByteArray(2 shl 20))
        // Two whole pieces, of the same length
        val piece = (file.size - 9) / 2
        val start = file.copyOf(9)
        val first = file.copyOfRange(9, 9 + piece)
        val second = file.copyOfRange(9 + piece, file.size)
        assertArrayEquals(ByteArray(2 shl 20), decrypt(start + first + second))
        val other = encrypt(ByteArray(2 shl 20))
        for (damaged in listOf(start + second + first, start + second, start + first, other.copyOf(9 + piece) + second)) {
            assertThrows(IOException::class.java) { decrypt(damaged) }
        }
    }
}
