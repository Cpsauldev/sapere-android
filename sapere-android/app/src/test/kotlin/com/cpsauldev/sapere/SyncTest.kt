package com.cpsauldev.sapere

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Looper
import android.security.NetworkSecurityPolicy
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cpsauldev.sapere.books.Annotation
import com.cpsauldev.sapere.books.ArrivalCount
import com.cpsauldev.sapere.books.Book
import com.cpsauldev.sapere.books.BookStore
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.Recording
import com.cpsauldev.sapere.sync.Account
import com.cpsauldev.sapere.sync.AccountStore
import com.cpsauldev.sapere.sync.LocalFile
import com.cpsauldev.sapere.sync.Nextcloud
import com.cpsauldev.sapere.sync.RemoteCipher
import com.cpsauldev.sapere.sync.RemoteFile
import com.cpsauldev.sapere.sync.SyncAction
import com.cpsauldev.sapere.sync.SyncProblem
import com.cpsauldev.sapere.sync.Synced
import com.cpsauldev.sapere.sync.Syncer
import com.cpsauldev.sapere.sync.WrongPasswordException
import com.cpsauldev.sapere.sync.plan
import com.cpsauldev.sapere.vault.Vault
import java.io.File
import java.net.UnknownServiceException
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

private const val PASSWORD = "contraseña"

/** Remembers files like Nextcloud does. */
private class FakeNextcloud : Dispatcher() {
    class Stored(val contents: ByteArray, val modified: Long, val version: Int)

    /** The ones of each folder. The other one doesn't exist in the Flutter app. */
    val folders = ConcurrentHashMap<String, ConcurrentHashMap<String, Stored>>()
    val files get() = folders.getOrPut("Saber") { ConcurrentHashMap() }
    val others get() = folders.getOrPut("Sapere") { ConcurrentHashMap() }

    /** Called before a file changes in the second folder. */
    var beforeUpload: (() -> Unit)? = null
    var isSignedIn = false
    var accepts = true
    private var versions = 0

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        val name = path.substringAfterLast('/')
        fun respond(code: Int, body: String = "") = MockResponse(code = code, body = body)
        if (path == "/index.php/login/v2") {
            return respond(200, """{"login":"$path/page","poll":{"token":"t","endpoint":"${request.url.resolve("/poll")}"}}""")
        }
        if (path == "/poll") {
            isSignedIn = !isSignedIn
            // The first time, the person hasn't finished
            if (isSignedIn) return respond(404)
            return respond(200, """{"server":"${request.url.resolve("/")}","loginName":"ana@example.com","appPassword":"app"}""")
        }
        if (!accepts || request.headers["Authorization"] == null) return respond(401)
        if (path == "/ocs/v2.php/cloud/user") {
            return respond(200, """{"ocs":{"data":{"id":"ana","quota":{"used":50,"total":200}}}}""")
        }
        check(path.startsWith("/remote.php/webdav/"))
        val folder = path.split('/')[3]
        check(folder == "Saber" || folder == "Sapere")
        val files = folders[folder]
        return when (request.method) {
            "MKCOL" -> respond(if (files != null) 405 else 201).also { folders.putIfAbsent(folder, ConcurrentHashMap()) }
            "PROPFIND" -> if (files != null) respond(207, list(folder, files)) else respond(404)
            "DELETE" -> respond(if (files?.remove(name) != null) 204 else 404)
            "GET" -> files?.get(name)?.let {
                MockResponse.Builder().body(okio.Buffer().write(it.contents)).build()
            } ?: respond(404)
            "PUT" -> {
                val modified = request.headers["X-OC-MTime"]!!.toLong() * 1000
                if (folder == "Sapere") beforeUpload?.also { beforeUpload = null }?.invoke()
                val expected = request.headers["If-Match"]
                val isLate = expected != null && expected != "\"${files!![name]?.version}\""
                if (isLate || request.headers["If-None-Match"] == "*" && files!!.containsKey(name)) return respond(412)
                put(name, request.body?.toByteArray() ?: ByteArray(0), modified, folder)
                MockResponse.Builder().code(201).addHeader("OC-ETag", "\"${files!![name]!!.version}\"").build()
            }
            else -> respond(405)
        }
    }

    fun put(name: String, contents: ByteArray, modified: Long, folder: String = "Saber") {
        folders.getOrPut(folder) { ConcurrentHashMap() }[name] = Stored(contents, modified, ++versions)
    }

    private fun list(folder: String, files: Map<String, Stored>) = files.entries.joinToString(
        "",
        """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns"><d:response>
        <d:href>/remote.php/webdav/$folder/</d:href><d:propstat><d:prop><d:getlastmodified>x</d:getlastmodified>
        <d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>""",
        "</d:multistatus>",
    ) { (name, file) ->
        val date = DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochMilli(file.modified).atOffset(ZoneOffset.UTC))
        """<d:response><d:href>/remote.php/webdav/$folder/$name</d:href><d:propstat><d:prop>
        <d:getcontentlength>${file.contents.size}</d:getcontentlength><d:getlastmodified>$date</d:getlastmodified>
        <d:getetag>&quot;${file.version}&quot;</d:getetag><d:resourcetype/></d:prop></d:propstat></d:response>"""
    }
}

/** Like `runBlocking`, but the main thread keeps working for the syncer. */
internal fun <T> await(action: suspend () -> T): T {
    val result = CoroutineScope(Dispatchers.Default).async(SupervisorJob()) { action() }
    while (!result.isCompleted) {
        // The login waits before it asks the server again
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5))
        Thread.sleep(5)
    }
    return runBlocking { result.await() }
}

/** What network.xml says, which the tests don't read. */
@Implements(NetworkSecurityPolicy::class)
class OnlySecure {
    @Implementation
    fun isCleartextTrafficPermitted(host: String) = false

    companion object {
        @JvmStatic
        @Implementation
        fun getInstance(): NetworkSecurityPolicy = Shadow.newInstanceOf(NetworkSecurityPolicy::class.java)
    }
}

@RunWith(AndroidJUnit4::class)
class SyncTest {
    @get:Rule val folder = TemporaryFolder()
    private val nextcloud = FakeNextcloud()
    private val server = MockWebServer().apply { dispatcher = nextcloud; start() }

    private inner class Device(name: String) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val settings = Settings.of(context)
        val home: File = folder.newFolder(name)
        val store = NoteStore(File(home, "notes").apply { mkdirs() }, File(home, "trash"), Vault(settings))
        val accounts = object : AccountStore {
            var account: Account? = Account("${server.url("/")}", "ana", "app")
            override fun load() = account
            override fun save(account: Account?) { this.account = account }
        }
        val books = BookStore(context, File(home, "books").apply { mkdirs() }, Vault(settings))
        val own = Settings(context.getSharedPreferences(name, Context.MODE_PRIVATE))
        val syncer = Syncer(store, accounts, File(home, "synced.json"), books, settings = own)
        fun book() = books.books!!.single()
        fun change(id: String, change: (Book) -> Book) = await { withContext(Dispatchers.Main) { books.update(id, change = change) } }

        fun sync() = await {
            if (!syncer.isReady) {
                syncer.setPassword(PASSWORD)
                // It syncs by itself after that
                while (syncer.lastSync == 0L) delay(5)
            }
            syncer.sync()
            assertEquals(null, syncer.problem)
        }

        fun names() = store.parts().map { store.pathOf(it) }.toSet()
        fun file(path: String) = File(store.root, path)
    }

    /** The server only has whole seconds, so changes have to be further apart. */
    private fun File.age(seconds: Int) = setLastModified(System.currentTimeMillis() / 1000 * 1000 - seconds * 1000)

    @Test
    fun `encrypts like the Flutter app`() {
        // From the package that the Flutter app uses
        val config = """{"key":"rNtauxK+JHc4095bMnhla5Cl/2KBhY37tifNEoKuvRYFTbMSTDjVZjENoInDvmZn","iv":"//79/Pv6+fj39vX08/Lx8A=="}"""
        val cipher = RemoteCipher.open(PASSWORD, config)
        val name = "c2d77e8c36ba5a70b905d23240077945bad6e11dc9f1c0a5ff438c4bc8f0e842.sbe"
        assertEquals(name, cipher.encryptPath("/Mates/Año 1.sbn2.0"))
        assertEquals("/Mates/Año 1.sbn2.0", cipher.decryptPath(name))
        assertEquals(null, cipher.decryptPath("Readme.md"))
        val contents = Base64.getDecoder().decode("nvNnjDasGxEYzcl3AgllTMT03z3V7dy541+QV9Ts9F4=")
        assertEquals("sixteen bytes ok", String(cipher.decrypt(contents)))
        assertArrayEquals(contents, cipher.encrypt("sixteen bytes ok".toByteArray()))
        assertThrows(WrongPasswordException::class.java) { RemoteCipher.open("another", config) }
        RemoteCipher.open(PASSWORD, RemoteCipher.newConfig(PASSWORD))
    }

    @Test
    fun `decides who has the newest file`() {
        val here = LocalFile(5, 10_000)
        val synced = Synced(here, "1")
        fun remote(version: String, modified: Long, size: Long = 5) = RemoteFile("", size, modified, version)
        val cases = listOf(
            // Without having synced before
            plan(here, null, null) to SyncAction.Upload,
            plan(null, remote("1", 10_000), null) to SyncAction.Download,
            plan(null, remote("1", 10_000, 0), null) to SyncAction.Nothing,
            plan(here, remote("1", 10_000), null) to SyncAction.Remember,
            plan(here, remote("1", 12_000), null) to SyncAction.Replace,
            plan(here, remote("1", 8_000), null) to SyncAction.Overwrite,
            plan(here, remote("1", 12_000, 0), null) to SyncAction.DeleteHere,
            plan(here, remote("1", 8_000, 0), null) to SyncAction.Upload,
            // Nothing or one side has changed
            plan(here, remote("1", 10_000), synced) to SyncAction.Nothing,
            plan(here.copy(modified = 1), remote("1", 10_000), synced) to SyncAction.Upload,
            plan(here, remote("2", 1), synced) to SyncAction.Download,
            plan(null, remote("1", 10_000), synced) to SyncAction.DeleteOnServer,
            plan(here, remote("2", 1, 0), synced) to SyncAction.DeleteHere,
            // Both have
            plan(null, remote("2", 12_000), synced) to SyncAction.Download,
            plan(null, remote("2", 12_000, 0), synced) to SyncAction.Forget,
            plan(here.copy(modified = 14_000), remote("2", 12_000), synced) to SyncAction.Overwrite,
            plan(here.copy(modified = 11_000), remote("2", 12_000), synced) to SyncAction.Replace,
            plan(here.copy(modified = 14_000), remote("2", 12_000, 0), synced) to SyncAction.Upload,
        )
        cases.forEachIndexed { index, (actual, expected) -> assertEquals("case $index", expected, actual) }
    }

    @Test
    fun `keeps two devices the same`() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        val note = tablet.store.create("Año 1", folder = tablet.store.createFolder("Mates", tablet.store.root))
        Note.create().use { tablet.store.addAsset(note, it, byteArrayOf(1, 2, 3)) }
        note.age(100)
        tablet.sync()
        phone.sync()
        assertEquals(setOf("Mates/Año 1.sbn2", "Mates/Año 1.sbn2.0"), phone.names())
        assertArrayEquals(note.readBytes(), phone.file("Mates/Año 1.sbn2").readBytes())
        assertEquals(note.lastModified(), phone.file("Mates/Año 1.sbn2").lastModified())

        // Nothing is transferred again
        val versions = nextcloud.files.values.sumOf { it.version }
        tablet.sync()
        phone.sync()
        assertEquals(versions, nextcloud.files.values.sumOf { it.version })

        // A new name is another file for the server
        phone.store.rename(phone.file("Mates/Año 1.sbn2"), "Año 2")
        phone.sync()
        tablet.sync()
        assertEquals(setOf("Mates/Año 2.sbn2", "Mates/Año 2.sbn2.0"), tablet.names())

        // It's deleted here, but can be restored with its images
        phone.store.discard(phone.file("Mates"))
        phone.sync()
        tablet.sync()
        assertEquals(emptySet<String>(), tablet.names())
        assertEquals(false, tablet.file("Mates").exists())
        assertEquals("Mates/Año 2.sbn2", tablet.store.pathOf(tablet.store.restore(tablet.store.trashed().first())))
        assertEquals(setOf("Mates/Año 2.sbn2", "Mates/Año 2.sbn2.0"), tablet.names())
        tablet.sync()
        phone.sync()
        assertEquals(tablet.names(), phone.names())
    }

    @Test
    fun `recordings arrive on the other device`() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        val note = tablet.store.create("Clase")
        tablet.store.open(note).use {
            val number = tablet.store.addAsset(note, it, byteArrayOf(5, 6, 7))
            it.recordings = listOf(Recording(number, "Tema 1", 1000, 1, 0))
            tablet.store.saveNote(note, it.write(0))
        }
        note.age(100)
        tablet.sync()
        phone.sync()
        val copy = phone.file("Clase.sbn2")
        assertArrayEquals(byteArrayOf(5, 6, 7), phone.store.asset(copy, 0).readBytes())
        phone.store.open(copy).use {
            assertEquals(listOf("Tema 1"), it.recordings.map(Recording::name))
            it.recordings = emptyList()
            phone.store.saveNote(copy, it.write(0))
            phone.store.deleteAsset(copy, 0)
        }
        phone.sync()
        tablet.sync()
        assertEquals(setOf("Clase.sbn2"), tablet.names())
    }

    @Test
    fun `the newest change wins and the other one stays as another note`() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        val note = tablet.store.create("Plan").apply { age(100) }
        tablet.sync()
        phone.sync()
        val other = phone.file("Plan.sbn2")
        val original = note.readBytes()
        tablet.store.save(note, original + 1)
        note.age(50)
        phone.store.save(other, original + 2)
        other.age(20)
        tablet.sync()
        phone.sync()
        assertArrayEquals(original + 2, other.readBytes())
        // It isn't replaced while the person writes
        tablet.store.setOpen(note, true)
        tablet.sync()
        assertArrayEquals(original + 1, note.readBytes())
        tablet.store.setOpen(note, false)
        tablet.sync()
        assertArrayEquals(original + 2, note.readBytes())
        // Now the one on the server is the newest
        tablet.store.save(note, original + 3)
        note.age(10)
        phone.store.save(other, original + 4)
        other.age(15)
        tablet.sync()
        phone.sync()
        assertArrayEquals(original + 3, other.readBytes())
        fun copies(device: Device) = device.store.list().filter { it.name != "Plan.sbn2" }.map { it.readBytes().last().toInt() }.toSet()
        phone.sync()
        tablet.sync()
        phone.sync()
        assertEquals(setOf(1, 4), copies(phone))
        assertEquals(phone.names(), tablet.names())
        assertEquals(3, tablet.names().size)
    }

    @Test
    fun `reads what the Flutter app uploaded`() {
        val config = RemoteCipher.newConfig(PASSWORD)
        val cipher = RemoteCipher.open(PASSWORD, config)
        nextcloud.put("config.sbc", config.toByteArray(), 0)
        nextcloud.put("Readme.md", "Hi".toByteArray(), 0)
        fun upload(path: String, contents: ByteArray) = nextcloud.put(cipher.encryptPath(path), contents, 1_700_000_000_000)
        val new = testFile("sbn_examples/v19_separate_assets.sbn2")
        val old = testFile("sbn_examples/v6_stress_test_179.sbn").readBytes()
        upload("null/New.sbn2", cipher.encrypt(new.readBytes()))
        upload("/New.sbn2.p", cipher.encrypt(byteArrayOf(1)))
        upload("/School/Old.sbn", Base64.getEncoder().encode(cipher.encrypt(old)))
        upload("/Deleted.sbn2", ByteArray(0))
        upload("/../../escaped.sbn2", cipher.encrypt(new.readBytes()))

        val phone = Device("phone")
        phone.sync()
        assertEquals(setOf("New.sbn2", "School/Old.sbn2"), phone.store.list().map(phone.store::pathOf).toSet())
        assertArrayEquals(new.readBytes(), phone.file("New.sbn2").readBytes())
        phone.store.open(phone.file("School/Old.sbn2")).use { assert(it.strokes(0).isNotEmpty()) }

        // The converted note replaces the old one, and is deleted with it
        phone.sync()
        phone.store.discard(phone.file("School/Old.sbn2"))
        phone.store.discard(phone.file("New.sbn2"))
        phone.sync()
        val remaining = nextcloud.files.filterValues { it.contents.isNotEmpty() }.keys.mapNotNull(cipher::decryptPath)
        assertEquals(listOf("/../../escaped.sbn2"), remaining)
        phone.sync()
        assertEquals(emptySet<String>(), phone.names())
    }

    @Test
    fun `brings the books too, apart from the notes`() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        tablet.store.create("Plan")
        val file = File(tablet.home, "viaje.txt").apply { writeText("Había una vez.\n\n".repeat(50)) }
        val book = await { tablet.books.import(Uri.fromFile(file)) }
        val note = tablet.books.notes(book).create("one")
        tablet.change(book.id) { it.copy(place = "a", progress = 0.2f, annotations = listOf(Annotation("one", "a", "Texto", 1))) }
        tablet.sync()
        phone.sync()
        assertEquals(ArrivalCount(1, 1), phone.books.received.count)
        assertEquals(0, phone.books.received.books.size)
        assertEquals(null, tablet.books.received.count)
        assertEquals(tablet.book(), phone.book())
        assertArrayEquals(File(tablet.books.folder(book.id), "book.epub").readBytes(), File(phone.books.folder(book.id), "book.epub").readBytes())
        assertArrayEquals(note.readBytes(), File(phone.books.notes(phone.book()).root, note.name).readBytes())
        // The Flutter app only finds its key and the note
        assertEquals(2, nextcloud.files.size)
        assertEquals(setOf("Plan.sbn2"), phone.names())
        val versions = nextcloud.others.values.sumOf { it.version }
        tablet.sync()
        phone.sync()
        assertEquals(versions, nextcloud.others.values.sumOf { it.version })

        // One finishes while the other one is uploading, and nothing is lost
        tablet.change(book.id) { it.copy(annotations = it.annotations + Annotation("two", "b", "Dos", 1)) }
        phone.change(book.id) { it.copy(annotations = it.annotations + Annotation("three", "c", "Tres", 1)) }
        nextcloud.beforeUpload = { runBlocking(Dispatchers.Default) { phone.syncer.sync() } }
        assertEquals(false, await { tablet.syncer.sync() })
        assertEquals(SyncProblem.SomeFiles, tablet.syncer.problem)
        tablet.sync()
        phone.sync()
        assertEquals(setOf("one", "two", "three"), tablet.book().annotations.map { it.id }.toSet())
        assertEquals(tablet.book(), phone.book())

        await { withContext(Dispatchers.Main) { phone.books.delete(setOf(book.id)) } }
        phone.sync()
        tablet.sync()
        assertEquals(emptyList<Book>(), tablet.books.books)
        // The key, the settings of both, and what tells that the book was deleted
        assertEquals(4, nextcloud.others.size)
    }

    @Test
    fun `an account with only notes gets the books too`() {
        val config = RemoteCipher.newConfig(PASSWORD)
        nextcloud.put("config.sbc", config.toByteArray(), 0)
        val phone = Device("phone")
        phone.accounts.save(phone.accounts.load()!!.copy(encryptionPassword = PASSWORD, config = config))
        val syncer = Syncer(phone.store, phone.accounts, File(phone.home, "synced.json"), phone.books)
        assertEquals(true, await { syncer.sync() })
        assertEquals(1, nextcloud.others.size)
        assertEquals(true, syncer.account!!.booksConfig.isNotEmpty())
        Device("tablet").sync()
        assertEquals(2, nextcloud.others.size)
    }

    @Test
    fun `restores the settings of another device`() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        tablet.own.accentColor = 7
        tablet.own.bookTextSize = 1.5f
        tablet.own.theme = ThemeChoice.Dark
        tablet.own.erasesOnce = true
        tablet.own.sendsCrashes = true
        tablet.sync()
        phone.sync()
        val versions = nextcloud.others.values.sumOf { it.version }
        tablet.sync()
        assertEquals(versions, nextcloud.others.values.sumOf { it.version })
        phone.own.restore(await { phone.syncer.savedSettings() }.single().values)
        assertEquals(7, phone.own.accentColor)
        assertEquals(1.5f, phone.own.bookTextSize)
        assertEquals(ThemeChoice.Dark, phone.own.theme)
        assertEquals(true, phone.own.erasesOnce)
        // Each device decides this
        assertEquals(false, phone.own.sendsCrashes)
        assertEquals(false, phone.own.device == tablet.own.device)
        phone.sync()
        assertEquals(phone.own.copy().toString(), await { tablet.syncer.savedSettings() }.single().values.toString())
    }

    @Test
    fun `signs in`() {
        val phone = Device("phone")
        var page = ""
        await { phone.syncer.signIn(server.url("/").toString()) { page = it } }
        assertEquals("/index.php/login/v2/page", page)
        assertEquals("ana@example.com" to "ana", phone.syncer.account!!.let { it.name to it.user })
        assertEquals(false, await { phone.syncer.hasPassword() })
        await { phone.syncer.setPassword(PASSWORD) }
        assertEquals(200L, await { phone.syncer.quota() }!!.total)

        val tablet = Device("tablet")
        assertEquals(true, await { tablet.syncer.hasPassword() })
        assertThrows(WrongPasswordException::class.java) { await { tablet.syncer.setPassword("another") } }

        nextcloud.accepts = false
        assertEquals(false, await { phone.syncer.sync() })
        assertEquals(SyncProblem.SignedOut, phone.syncer.problem)
    }

    @Test
    @Config(shadows = [OnlySecure::class])
    fun `doesn't connect without HTTPS`() {
        val phone = Device("phone")
        assertThrows(UnknownServiceException::class.java) { await { phone.syncer.signIn("${server.url("/")}") {} } }

        // An account from before
        phone.accounts.save(Account("${server.url("/")}", "ana", "app", encryptionPassword = PASSWORD))
        val syncer = Syncer(phone.store, phone.accounts, File(phone.home, "synced.json"))
        assertEquals(false, await { syncer.sync() })
        assertEquals(SyncProblem.NotSecure, syncer.problem)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `accepts addresses like people write them`() {
        assertEquals("https://cloud.example.com/", Nextcloud.parse(" cloud.example.com/ ").toString())
        assertEquals("http://192.168.1.2:8080/nextcloud", Nextcloud.parse("http://192.168.1.2:8080/nextcloud/index.php").toString())
        assertEquals(null, Nextcloud.parse("a b"))
    }
}
