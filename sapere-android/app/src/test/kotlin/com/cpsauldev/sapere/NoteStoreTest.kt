package com.cpsauldev.sapere

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cpsauldev.sapere.core.Background
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.NoteFonts
import com.cpsauldev.sapere.core.PageContent
import com.cpsauldev.sapere.core.PagePainter
import com.cpsauldev.sapere.core.Pen
import com.cpsauldev.sapere.core.Recording
import com.cpsauldev.sapere.library.ThumbnailCache
import com.cpsauldev.sapere.vault.DeviceCipher
import com.cpsauldev.sapere.vault.DevicePin
import com.cpsauldev.sapere.vault.LockedException
import com.cpsauldev.sapere.vault.MAX_PIN_TRIES
import com.cpsauldev.sapere.vault.Vault
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NoteStoreTest {
    private val settings = Settings.of(ApplicationProvider.getApplicationContext())
    @get:Rule val folder = TemporaryFolder()
    private val store by lazy { NoteStore(folder.newFolder("notes"), folder.newFolder("trash"), Vault(settings)) }

    /** The settings outlive a test. */
    @Before
    fun forgetPassword() {
        settings.vaultEnvelope = ""
    }

    @Test
    fun `imports notes from the Flutter app without changing them`() {
        for (source in testNotes("demo_notes")) {
            val imported = store.import(source.name, source.readBytes())
            assertArrayEquals(source.readBytes(), imported.readBytes())
        }
        assertEquals(testNotes("demo_notes").size, store.list().size)
    }

    @Test
    fun `converts old notes`() {
        val source = testFile("sbn_examples/v6_stress_test_179.sbn")
        val imported = store.import(source.name, source.readBytes())
        assertEquals("v6_stress_test_179.sbn2", imported.name)
        store.open(imported).use { assert(it.strokes(0).isNotEmpty()) }
    }

    @Test
    fun `keeps the images of an archive`() {
        val note = testFile("sbn_examples/v19_separate_assets.sbn2").readBytes()
        val archive = ByteArrayOutputStream()
        ZipOutputStream(archive).use { zip ->
            for ((name, contents) in listOf("main.sbn2" to note, "main.sbn2.0" to byteArrayOf(1, 2), "../x" to note)) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(contents)
            }
        }
        store.import("Trip.sba", archive.toByteArray())
        assertEquals(setOf("Trip.sbn2", "Trip.sbn2.0"), store.root.list()!!.toSet())
    }

    @Test
    fun `recordings go everywhere with their note`() = runBlocking {
        val audio = byteArrayOf(5, 6, 7)
        fun check(file: File) {
            store.open(file).use { assertEquals(listOf("Clase"), it.recordings.map(Recording::name)) }
            assertArrayEquals(audio, store.read(store.asset(file, 0)))
        }
        val file = store.create("Mates")
        store.open(file).use {
            val number = store.addAsset(file, it, audio)
            it.recordings = listOf(Recording(number, "Clase", 1000, 1, 0))
            store.saveNote(file, it.write(0))
        }
        check(file)

        val archive = ByteArrayOutputStream()
        val fonts = NoteFonts(ApplicationProvider.getApplicationContext())
        Exporter(store, fonts, false).export(file, ExportFormat.Archive, 0, archive)
        check(store.import("Copia.sba", archive.toByteArray()))

        val moved = store.move(store.rename(file, "Física"), store.createFolder("Curso", store.root))
        check(moved)
        store.discard(moved)
        val restored = store.restore(store.trashed().single())
        check(restored)

        store.protect(restored, store.vault.createPassword("contraseña"))
        assertTrue(store.isProtected(store.asset(restored, 0)))
        check(restored)
        store.unprotect(restored)
        check(restored)
    }

    @Test
    fun `deletes the audio and not what is after it`() {
        val file = store.create("Mates")
        store.open(file).use { note -> repeat(2) { store.addAsset(file, note, byteArrayOf(5, 6, 7)) } }
        store.deleteAsset(file, 0)
        assertArrayEquals(byteArrayOf(0), store.asset(file, 0).readBytes())
        assertArrayEquals(byteArrayOf(5, 6, 7), store.asset(file, 1).readBytes())
        store.deleteAsset(file, 1)
        assertEquals(false, store.asset(file, 1).exists())
    }

    @Test
    fun `painting only what is new looks the same`() {
        val file = store.import("Note.sbn2", testFile("demo_notes/Golden ratio.sbn2").readBytes())
        store.open(file).use { note ->
            val painter = PagePainter(store.assetsOf(note) { file }, NoteFonts(ApplicationProvider.getApplicationContext()), invert = true)
            val toPixels = Matrix().apply { setScale(0.7f, 0.7f) }
            fun paint(page: PageContent) = createBitmap(700, 980).also { painter.paint(Canvas(it), page, toPixels) }

            val points = FloatArray(60) { 100f + it * 7 }
            note.add(0, Pen.Pencil, Color.RED, 8f, points)
            val before = note.page(0)
            note.add(0, Pen.Fountain, Color.GREEN, 8f, points.reversedArray())
            note.add(0, Pen.Fountain, Color.BLUE, 5f, FloatArray(60) { 300f + it % 9 * it })
            val after = note.page(0)
            val added = after.strokesAfter(before)!!
            assertEquals(2, added.size)
            val quick = paint(before).also { painter.paintMore(Canvas(it), after, added, toPixels) }
            assertTrue(quick.sameAs(paint(after)))

            note.add(0, Pen.Highlighter, Color.YELLOW, 50f, points)
            assertNull(note.page(0).strokesAfter(after))
            note.undo(0)
            note.undo(0)
            assertNull(note.page(0).strokesAfter(after))
            note.background = note.background.copy(pattern = "staffs")
            assertNull(note.page(0).strokesAfter(before))
        }
    }

    @Test
    fun `images keep their colors on dark pages`() {
        val file = store.create("Photo")
        store.open(file).use { note ->
            val photo = ByteArrayOutputStream().also {
                createBitmap(100, 100).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            // Half of it is transparent
            val drawing = ByteArrayOutputStream().also {
                val half = createBitmap(100, 100).apply { for (x in 0 until 50) for (y in 0 until 100) setPixel(x, y, Color.BLACK) }
                half.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            fun add(contents: ByteArrayOutputStream, top: Float): Long {
                val asset = store.addAsset(file, note, contents.toByteArray())
                return note.addImage(0, asset, ".png", 100f, 100f, RectF(100f, top, 200f, top + 100f)).images.single()
            }
            val red = add(photo, 100f)
            add(drawing, 300f)
            note.add(0, Pen.Fountain, Color.BLACK, 20f, FloatArray(60) { if (it % 3 == 0) 400f + it * 3 else if (it % 3 == 1) 500f else 1f })

            val painter = PagePainter(store.assetsOf(note) { file }, NoteFonts(ApplicationProvider.getApplicationContext()), invert = true)
            fun paint() = createBitmap(1000, 1400).also { painter.paint(Canvas(it), note.page(0), Matrix()) }
            val dark = paint()
            assertEquals(Color.RED, dark.getPixel(150, 150))
            assertEquals(Color.BLACK, dark.getPixel(125, 350))
            assertEquals(Color.WHITE, dark.getPixel(175, 350))
            assertEquals(Color.WHITE, dark.getPixel(480, 500))
            assertTrue(Color.red(dark.getPixel(800, 800)) < 60)

            note.setInvertible(0, red, true)
            assertTrue(paint().getPixel(150, 150) != Color.RED)
            note.setInvertible(0, red, false)

            // What is written over a document is like on paper
            note.setBackgroundImage(0, red)
            assertTrue(note.keepsColors(0))
            val document = paint()
            assertEquals(Color.RED, document.getPixel(500, 800))
            assertEquals(Color.BLACK, document.getPixel(480, 500))
            assertEquals(Color.WHITE, document.getPixel(500, 50))
        }
    }

    @Test
    fun `finds what the Flutter app left`() {
        val other = folder.newFolder("other")
        val old = testFile("sbn_examples/v6_stress_test_179.sbn").readBytes()
        val new = testFile("demo_notes/Golden ratio.sbn2").readBytes()
        File(other, "School").mkdirs()
        File(other, "School/Old.sbn").apply { writeBytes(old) }.setLastModified(1_000_000)
        File(other, "New.sbn2").writeBytes(new)
        File(other, "New.sbn2.0").writeBytes(byteArrayOf(1))
        File(other, "unrelated.txt").writeText("")
        store.save(File(store.root, "Broken.sbn"), byteArrayOf(1, 2, 3))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
        preferences.edit().putString("flutter.customDataDir", other.path).commit()
        val app = FlutterApp(context)
        app.bringNotes(store)
        assertNull(app.customFolder)
        assertEquals(listOf("Broken.sbn"), store.convertOldNotes().map { it.name })

        assertEquals(setOf("New", "Old"), store.list().map { it.nameWithoutExtension }.toSet())
        assertEquals(1_000_000, File(store.root, "School/Old.sbn2").lastModified())
        assertArrayEquals(new, File(store.root, "New.sbn2").readBytes())
        assertTrue(File(store.root, "New.sbn2.0").exists())
        // Deleting it doesn't bring the old one back
        store.discard(File(store.root, "School/Old.sbn2"))
        store.convertOldNotes()
        assertEquals(1, store.list().size)
        assertTrue(File(other, "School/Old.sbn").exists())

        preferences.edit().putString("flutter.customDataDir", "/not/there").commit()
        assertThrows(IOException::class.java) { app.bringNotes(store) }
        assertEquals("/not/there", app.customFolder?.path)
        preferences.edit().clear().commit()
    }

    @Test
    fun `forgets the thumbnails of what changes`() {
        val note = store.create("Note")
        val cache = ThumbnailCache(folder.newFolder("thumbnails"))
        cache.write(note, invert = false, createBitmap(48, 64))
        cache.keepOnly(listOf(note))
        assertEquals(48, cache.read(note, invert = false)?.width)
        assertNull(cache.read(note, invert = true))
        note.setLastModified(1_000_000)
        assertNull(cache.read(note, invert = false))
        cache.keepOnly(listOf(note))
        assertEquals(emptyList<String>(), folder.root.resolve("thumbnails").list()!!.toList())
    }

    @Test
    fun `the pencil leaves the grain of the paper`() {
        val note = store.import("Pencil.sbn2", testFile("sbn_examples/v18_pencil.sbn2").readBytes())
        val picture = ByteArrayOutputStream().also {
            Exporter(store, NoteFonts(ApplicationProvider.getApplicationContext()), hasPageNumbers = false).export(note, ExportFormat.Picture, 0, it)
        }.toByteArray()
        File(checkNotNull(System.getProperty("sapere.screenshots"))).apply { mkdirs() }.resolve("lapiz.png").writeBytes(picture)
        val bitmap = checkNotNull(BitmapFactory.decodeByteArray(picture, 0, picture.size))
        val pixels = IntArray(bitmap.width * bitmap.height).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }
        // A flat line has few different grays
        assertTrue(pixels.map(Color::red).distinct().size > 100)
    }

    @Test
    fun `opens notes that the Flutter app protected`() = runBlocking {
        val source = testFile("protected_examples/separate_assets.sbn2")
        val note = store.import(source.name, source.readBytes())
        store.save(store.asset(note, 0), File("${source.path}.0").readBytes())
        assertThrows(LockedException::class.java) { store.open(note) }

        val envelope = store.findEnvelope()!!
        assertEquals(null, store.vault.unlock(envelope, "contraseña"))
        store.vault.unlock(envelope, "contraseña de prueba")!!
        store.open(note).use { assert(it.pageCount > 0) }
        assertArrayEquals(testFile("sbn_examples/v19_separate_assets.sbn2.0").readBytes(), store.read(store.asset(note, 0)))

        store.unprotect(note)
        assertArrayEquals(testFile("sbn_examples/v19_separate_assets.sbn2").readBytes(), note.readBytes())
    }

    @Test
    fun `never saves a protected note without protection`() = runBlocking {
        val note = store.create("Diary")
        store.save(store.asset(note, 0), byteArrayOf(1))
        val preview = File("${note.path}.p").apply { writeText("preview") }
        val contents = note.readBytes()
        val old = store.vault.createPassword("password 1")
        store.protect(note, old)
        assertArrayEquals(contents, store.read(note))
        assert(store.isProtected(store.asset(note, 0)))
        assert(!preview.exists())

        val new = store.vault.changePassword(old, "password 2")
        store.replaceEnvelope(new.envelope)
        store.saveNote(note, contents)
        Note.create().use { store.addAsset(note, it, byteArrayOf(2)) }
        assert(store.isProtected(store.asset(note, 1)))

        store.vault.lock()
        assertThrows(LockedException::class.java) { store.saveNote(note, contents) }
        assertEquals(null, store.vault.unlock(store.envelopeOf(note)!!, "password 1"))
        store.vault.unlock(store.envelopeOf(note)!!, "password 2")!!
        assertArrayEquals(contents, store.read(note))
        assertArrayEquals(byteArrayOf(1), store.read(store.asset(note, 0)))
    }

    @Test
    fun `forgets the PIN after too many tries`() = runBlocking {
        val cipher = object : DeviceCipher {
            override fun encrypt(contents: ByteArray) = contents.reversedArray()
            override fun decrypt(encrypted: ByteArray) = encrypted.reversedArray()
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pin = DevicePin(context.getSharedPreferences("test", Context.MODE_PRIVATE), cipher)
        val key = store.vault.createPassword("password")
        pin.save("1234", key)
        repeat(MAX_PIN_TRIES - 1) { assertEquals(null, pin.read("0000")) }
        assertArrayEquals(key.secret, pin.read("1234"))

        repeat(MAX_PIN_TRIES) {
            assert(pin.isFor(key.envelope))
            assertEquals(null, pin.read("0000"))
        }
        assert(!pin.isFor(key.envelope))
        assertEquals(null, pin.read("1234"))
    }

    @Test
    fun `never replaces another note`() {
        val names = List(3) { store.create("a/b").name }
        assertEquals(listOf("a b.sbn2", "a b (2).sbn2", "a b (3).sbn2"), names)
    }

    @Test
    fun `renames and moves a note with its images`() {
        val note = store.create("Trip")
        store.save(store.asset(note, 0), byteArrayOf(1))
        val school = store.createFolder("School", store.root)
        val moved = store.move(store.rename(note, "Rome: day 1"), school)
        assertEquals("School/Rome  day 1.sbn2", store.pathOf(moved))
        assertArrayEquals(byteArrayOf(1), store.asset(moved, 0).readBytes())
        assertEquals(setOf("School"), store.root.list()!!.toSet())

        // Another note with that name stays as it is
        assertEquals("Rome  day 1 (2).sbn2", store.move(store.create("Rome  day 1"), school).name)
        assertThrows(IOException::class.java) { store.move(school, store.createFolder("Inside", school)) }
        assertThrows(IOException::class.java) { store.createFolder("School", store.root) }
    }

    @Test
    fun `restores what was deleted`() {
        val school = store.createFolder("School", store.root)
        val note = store.create("Maths", folder = school)
        store.save(store.asset(note, 0), byteArrayOf(1))
        store.create("Maths")
        store.discard(school)
        store.discard(File(store.root, "Maths.sbn2"))
        assertEquals(0, store.root.list()!!.size)
        assertEquals(listOf("Maths.sbn2", "School/Maths.sbn2"), store.trashed().map { it.path }.sorted())

        store.create("Maths")
        store.trashed().forEach(store::restore)
        assertArrayEquals(byteArrayOf(1), store.asset(note, 0).readBytes())
        assertEquals(setOf("School", "Maths.sbn2", "Maths (2).sbn2"), store.root.list()!!.toSet())
        assertEquals(0, store.trashed().size)
    }

    @Test
    fun `empties the trash after some time`() {
        val day = 24 * 60 * 60 * 1000L
        store.discard(store.create("Old"), now = day)
        store.discard(store.create("New"), now = 20 * day)
        store.cleanTrash(now = 35 * day)
        assertEquals(listOf("New.sbn2"), store.trashed().map { it.path })
    }

    @Test
    fun `doesn't list the whiteboard`() {
        store.whiteboard(Background("", 40f, 3f, null))
        assertEquals(0, store.list().size)
        assertEquals("whiteboard.sbn2", store.create("_whiteboard").name)
        store.clearWhiteboard()
        assertEquals(1, store.root.list()!!.size)
    }

    @Test
    fun `sorts names like a person`() {
        for (name in listOf("banana", "Árbol", "Casa")) store.create(name)
        val names = store.contents(store.root, NoteOrder.NameUp).notes.map { it.nameWithoutExtension }
        assertEquals(listOf("Árbol", "banana", "Casa"), names)
    }

    @Test
    fun `keeps broken files out`() {
        for (name in listOf("a.sbn2", "a.sbn", "a.sba", "a.txt")) {
            assertThrows(IOException::class.java) { store.import(name, byteArrayOf(1, 2, 3)) }
        }
        assertEquals(0, store.root.list()!!.size)
    }
}

fun testFile(path: String) = File(System.getProperty("sapere.notes")!!, path)

fun testNotes(directory: String) =
    testFile(directory).listFiles { file -> file.extension == NOTE_EXTENSION }!!.sorted()
