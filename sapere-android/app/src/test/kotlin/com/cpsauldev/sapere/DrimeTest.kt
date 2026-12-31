package com.cpsauldev.sapere

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cpsauldev.sapere.books.Annotation
import com.cpsauldev.sapere.books.Book
import com.cpsauldev.sapere.books.BookStore
import com.cpsauldev.sapere.books.BookType
import com.cpsauldev.sapere.books.Bookmark
import com.cpsauldev.sapere.sync.Account
import com.cpsauldev.sapere.sync.AccountStore
import com.cpsauldev.sapere.sync.Drime
import com.cpsauldev.sapere.sync.DrimeAuth
import com.cpsauldev.sapere.sync.DrimeTokens
import com.cpsauldev.sapere.sync.SealedCipher
import com.cpsauldev.sapere.sync.SignInCancelledException
import com.cpsauldev.sapere.sync.SyncProblem
import com.cpsauldev.sapere.sync.SyncService
import com.cpsauldev.sapere.sync.Syncer
import com.cpsauldev.sapere.sync.WrongPasswordException
import com.cpsauldev.sapere.sync.isBehind
import com.cpsauldev.sapere.sync.mergeBooks
import com.cpsauldev.sapere.vault.Vault
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers.Companion.toHeaders
import okhttp3.HttpUrl
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

private const val PASSWORD = "contraseña"

/** What the documentation of Drime says that it does. */
private class FakeDrime : Dispatcher() {
    class Stored(val id: Int, val name: String, val contents: ByteArray, val modified: Long, var isInTrash: Boolean = false)

    val server = MockWebServer().also { it.dispatcher = this }
    val files = mutableListOf<Stored>()
    private val parts = HashMap<String, MutableMap<Int, ByteArray>>()
    private var last = 0
    private var session = 0
    private var challenge = ""

    /** The lists don't have what is after this one yet. */
    var newestListed = Int.MAX_VALUE

    /** How many requests to answer that there have been too many. */
    var refusals = 0
    var uploads = 0

    val access get() = "access$session"
    val refresh get() = "refresh$session"

    /** Like after an hour. */
    fun expire() {
        session++
    }

    fun put(name: String, contents: ByteArray, modified: Long) = Stored(++last, name, contents, modified).also(files::add)

    @Synchronized
    override fun dispatch(request: RecordedRequest): MockResponse {
        fun respond(json: JSONObject, code: Int = 200) = MockResponse(code = code, body = "$json")
        val path = request.url.encodedPath
        if (refusals > 0) return respond(JSONObject(), 429).also { refusals-- }
        if (path.startsWith("/part/")) {
            val (_, key, number) = path.trim('/').split('/')
            parts.getValue(key)[number.toInt()] = request.body!!.toByteArray()
            return MockResponse(headers = mapOf("ETag" to "\"$number\"").toHeaders())
        }
        if (path.startsWith("/oauth/")) return signIn(path, form(request))
        if (request.headers["Authorization"] != "Bearer $access") return respond(JSONObject(), 401)
        val isForm = request.headers["Content-Type"].orEmpty().startsWith("multipart")
        val json = if (request.method == "POST" && !isForm) JSONObject(request.body!!.utf8()) else JSONObject()
        return when (path.removePrefix("/api/v1/")) {
            "users/me" -> respond(JSONObject("""{"user":{"id":1,"email":"ana@example.com"}}"""))
            "drive/file-entries" -> respond(list(request.url))
            "uploads" -> {
                val body = Buffer().write(request.body!!)
                val (name, contents) = readFile(body)
                uploads++
                respond(JSONObject().put("fileEntry", toJson(put(name, contents, readField(request, "lastModified").toLong()))))
            }
            "file-entries/delete" -> {
                val ids = json.getJSONArray("entryIds").let { ids -> List(ids.length(), ids::getInt) }
                if (json.getBoolean("deleteForever")) {
                    files.removeAll { it.id in ids && it.isInTrash }
                } else {
                    files.filter { it.id in ids }.forEach { it.isInTrash = true }
                }
                respond(JSONObject())
            }
            "s3/multipart/create" -> {
                val key = "key${parts.size}"
                parts[key] = sortedMapOf()
                respond(JSONObject().put("key", "uploads/$key").put("uploadId", "1"))
            }
            "s3/multipart/batch-sign-part-urls" -> {
                val key = json.getString("key").substringAfter('/')
                val numbers = json.getJSONArray("partNumbers")
                val urls = List(numbers.length(), numbers::getInt)
                    .map { JSONObject().put("partNumber", it).put("url", "${server.url("/part/$key/$it")}") }
                respond(JSONObject().put("urls", JSONArray(urls)))
            }
            "s3/multipart/complete" -> respond(JSONObject())
            "s3/entries" -> {
                val contents = parts.getValue(json.getString("filename")).values.reduce(ByteArray::plus)
                assertEquals(json.getInt("size"), contents.size)
                uploads++
                respond(JSONObject().put("fileEntry", toJson(put(json.getString("clientName"), contents, json.getLong("lastModified")))))
            }
            else -> {
                val hash = path.removePrefix("/api/v1/file-entries/download/")
                val file = files.find { "hash${it.id}" == hash } ?: return respond(JSONObject(), 404)
                MockResponse.Builder().body(Buffer().write(file.contents)).build()
            }
        }
    }

    private fun form(request: RecordedRequest) = request.body?.utf8().orEmpty().split('&').filter { '=' in it }.associate {
        val (name, value) = it.split('=')
        name to URLDecoder.decode(value, "UTF-8")
    }

    private fun signIn(path: String, form: Map<String, String>): MockResponse {
        assertEquals("app", form["client_id"])
        if (path == "/oauth/revoke") return MockResponse(body = "{}").also { if (form["token"] == refresh) session++ }
        val isValid = when (form["grant_type"]) {
            "authorization_code" -> form["code"] == "code" && signInChallenge(form.getValue("code_verifier")) == challenge
            else -> form["refresh_token"] == refresh || form["refresh_token"] == "refresh${session - 1}"
        }
        if (!isValid) return MockResponse(code = 400, body = """{"error":"invalid_grant"}""")
        session += 2
        return MockResponse(body = """{"access_token":"$access","refresh_token":"$refresh","expires_in":3600}""")
    }

    /** What the browser does. */
    fun answer(page: Uri, isAccepted: Boolean) {
        assertEquals("files.write", page.getQueryParameter("scope"))
        assertEquals("S256", page.getQueryParameter("code_challenge_method"))
        challenge = page.getQueryParameter("code_challenge")!!
        val state = URLEncoder.encode(page.getQueryParameter("state"), "UTF-8")
        val back = page.getQueryParameter("redirect_uri")!!
        assertTrue(back, Regex("""http://127\.0\.0\.1:\d+/callback""").matches(back))
        thread {
            val connection = URI("$back?state=$state&${if (isAccepted) "code=code" else "error=access_denied"}").toURL().openConnection()
            assertEquals(200, (connection as HttpURLConnection).responseCode)
        }
    }

    private fun list(url: HttpUrl): JSONObject {
        val listed = files.filter { !it.isInTrash && it.id <= newestListed }
        // Smaller pages than the ones that the app asks for
        val pages = listed.chunked(3)
        val page = url.queryParameter("page")!!.toInt()
        val data = JSONArray(pages.getOrElse(page - 1) { emptyList() }.map(::toJson))
        return JSONObject().put("data", data).put("current_page", page).put("last_page", maxOf(1, pages.size))
    }

    private fun toJson(file: Stored) = JSONObject().put("id", file.id).put("name", file.name).put("hash", "hash${file.id}")
        .put("file_size", file.contents.size).put("client_last_modified", file.modified).put("type", "file").put("deleted_at", JSONObject.NULL)

    private fun readField(request: RecordedRequest, name: String) =
        request.body!!.string(Charsets.ISO_8859_1).substringAfter("name=\"$name\"").substringAfter("\r\n\r\n").substringBefore("\r\n")

    /** The file is the last field. */
    private fun readFile(body: Buffer): Pair<String, ByteArray> {
        val text = body.readString(Charsets.ISO_8859_1)
        val name = text.substringAfter("filename=\"").substringBefore('"')
        val contents = text.substringAfter("filename=\"").substringAfter("\r\n\r\n").substringBeforeLast("\r\n--")
        return name to contents.toByteArray(Charsets.ISO_8859_1)
    }
}

@RunWith(AndroidJUnit4::class)
class DrimeTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val drime = FakeDrime().apply { server.start() }
    private val auth = DrimeAuth(TEST_PAGE, "app", "${drime.server.url("/")}")

    private inner class Device(name: String) {
        val home: File = folder.newFolder(name)
        val vault = Vault(Settings.of(context))
        val store = NoteStore(File(home, "notes").apply { mkdirs() }, File(home, "trash"), vault)
        val books = BookStore(context, File(home, "books").apply { mkdirs() }, vault)
        var isMetered = false
        val accounts = object : AccountStore {
            var account: Account? = Account(auth.site, "ana", drime.access, service = SyncService.Drime, refreshToken = drime.refresh)
            override fun load() = account
            override fun save(account: Account?) { this.account = account }
        }
        val syncer = Syncer(store, accounts, File(home, "synced.json"), books, auth) { isMetered }

        fun sync() = await {
            // Only one device has the last access
            syncer.syncAs(this)
            assertEquals(null, syncer.problem)
        }

        fun names() = store.parts().map { store.pathOf(it) }.toSet()
        fun file(path: String) = File(store.root, path)
        fun book() = books.books!!.single()

        fun import(name: String, contents: ByteArray): Book = await {
            books.import(Uri.fromFile(File(home, name).apply { writeBytes(contents) }))
        }

        fun change(id: String, change: (Book) -> Book) = await { onMain { books.update(id, change = change) } }
    }

    /** The devices of these tests share the session, except when they renew it. */
    private suspend fun Syncer.syncAs(device: Device) {
        if (!isReady) {
            setPassword(PASSWORD)
            while (lastSync == 0L && problem == null) delay(5)
        }
        sync()
        assertEquals(drime.access, device.syncer.account!!.password)
    }

    private suspend fun <T> onMain(action: suspend () -> T): T =
        withContext(Dispatchers.Main) { action() }

    private fun File.age(seconds: Int) = setLastModified(System.currentTimeMillis() / 1000 * 1000 - seconds * 1000)

    private fun html(title: String) =
        "<html><head><title>$title</title></head><body><h1>Uno</h1><p>${"Texto. ".repeat(50)}</p></body></html>".toByteArray()

    private fun Device.contentsOf(book: Book) = File(books.folder(book.id), "book.epub").readBytes()

    @Test
    fun `signs in and keeps the session`() {
        val phone = Device("phone")
        phone.syncer.signOut()
        assertThrows(SignInCancelledException::class.java) {
            await { phone.syncer.signInToDrime({}) { drime.answer(it, isAccepted = false) } }
        }
        assertNull(phone.syncer.account)
        var hasAnswer = false
        await { phone.syncer.signInToDrime({ hasAnswer = true }) { drime.answer(it, isAccepted = true) } }
        assertTrue(hasAnswer)
        assertEquals("ana@example.com", phone.syncer.account!!.user)
        phone.store.create("Plan")
        phone.sync()

        // Each token only works for a while, and the one that renews it only once
        drime.expire()
        val before = phone.syncer.account!!.refreshToken
        phone.sync()
        assertFalse(before == phone.syncer.account!!.refreshToken)
        drime.expire()
        drime.expire()
        assertFalse(await { phone.syncer.sync() })
        assertEquals(SyncProblem.SignedOut, phone.syncer.problem)
    }

    @Test
    fun `asks for the same password on every device`() {
        Device("phone").sync()
        val tablet = Device("tablet")
        assertTrue(await { tablet.syncer.hasPassword() })
        assertThrows(WrongPasswordException::class.java) { await { tablet.syncer.setPassword("another") } }
        tablet.sync()
        assertEquals(1, drime.files.count { it.name == SealedCipher.configName })
    }

    @Test
    fun `keeps the notes of two devices the same`() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        repeat(5) { tablet.store.create("Nota $it", folder = tablet.store.root) }
        val note = tablet.store.create("Año 1", folder = tablet.store.createFolder("Mates", tablet.store.root))
        note.age(100)
        tablet.sync()
        phone.sync()
        assertEquals(tablet.names(), phone.names())
        assertArrayEquals(note.readBytes(), phone.file("Mates/Año 1.sbn2").readBytes())
        // Nothing of the person can be read there
        for (file in drime.files) {
            assertFalse("Mates" in file.name || "Nota" in file.name)
            assertFalse("sbn2" in String(file.contents, Charsets.ISO_8859_1))
        }

        val uploads = drime.uploads
        tablet.sync()
        phone.sync()
        assertEquals(uploads, drime.uploads)

        // There's only one of each file, although each version is another one
        note.writeBytes(note.readBytes() + 1)
        tablet.sync()
        assertEquals(drime.files.size, drime.files.map { it.name }.toSet().size)
        phone.sync()
        assertArrayEquals(note.readBytes(), phone.file("Mates/Año 1.sbn2").readBytes())

        phone.store.discard(phone.file("Mates"))
        phone.sync()
        tablet.sync()
        assertEquals(5, tablet.names().size)
        assertFalse(note.exists())
        assertEquals(1, tablet.store.trashed().size)
    }

    @Test
    fun `doesn't undo its own changes when the list is late`() {
        val phone = Device("phone")
        val note = phone.store.create("Plan").apply { age(100) }
        phone.sync()
        drime.newestListed = drime.files.maxOf { it.id }
        note.writeBytes(note.readBytes() + 1)
        val contents = note.readBytes()
        phone.sync()
        phone.sync()
        assertArrayEquals(contents, note.readBytes())
        phone.store.discard(note)
        phone.sync()
        phone.sync()
        assertEquals(emptySet<String>(), phone.names())
        drime.newestListed = Int.MAX_VALUE
        phone.sync()
        assertEquals(emptySet<String>(), phone.names())
    }

    @Test
    fun `keeps both versions of a note that changed on two devices`() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        val note = tablet.store.create("Plan").apply { age(100) }
        tablet.sync()
        phone.sync()
        val original = note.readBytes()
        note.writeBytes(original + 1)
        note.age(50)
        phone.file("Plan.sbn2").run {
            writeBytes(original + 2)
            age(20)
        }
        repeat(2) {
            tablet.sync()
            phone.sync()
        }
        tablet.sync()
        for (device in listOf(tablet, phone)) {
            assertEquals(2, device.names().size)
            assertArrayEquals(original + 2, device.file("Plan.sbn2").readBytes())
            val copy = device.store.list().single { it.name != "Plan.sbn2" }
            assertArrayEquals(original + 1, copy.readBytes())
        }
    }

    @Test
    fun `keeps what two devices upload at the same time`() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        val note = tablet.store.create("Plan").apply { age(100) }
        tablet.sync()
        phone.sync()
        val original = note.readBytes()
        val before = drime.files.toList()
        note.writeBytes(original + 1)
        tablet.sync()
        // The phone doesn't know it yet, and what it replaced is still there
        val newest = drime.files - before.toSet()
        drime.files.removeAll(newest)
        drime.files += before - drime.files.toSet()
        drime.files.forEach { it.isInTrash = false }
        phone.file("Plan.sbn2").writeBytes(original + 2)
        phone.sync()
        drime.files.addAll(0, newest)

        repeat(2) {
            tablet.sync()
            phone.sync()
        }
        tablet.sync()
        val contents = tablet.store.list().map { it.readBytes().last().toInt() }.toSet()
        assertEquals(setOf(1, 2), contents)
        assertEquals(tablet.names(), phone.names())
        assertEquals(2, phone.names().size)
        assertEquals(drime.files.size, drime.files.map { it.name }.toSet().size)
    }

    @Test
    fun `brings the books and what the person does in them`() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        val book = tablet.import("viaje.html", html("El viaje"))
        tablet.change(book.id) {
            it.copy(
                shelf = "Viajes", place = "a", progress = 0.2f,
                annotations = listOf(Annotation("one", "a", "Texto", 1)), bookmarks = listOf(Bookmark("a", "Uno", 0.1f)),
            )
        }
        tablet.sync()
        phone.sync()
        assertEquals(tablet.book(), phone.book())
        assertArrayEquals(tablet.contentsOf(book), phone.contentsOf(book))

        // Each one highlights something, and the last place is the one that stays
        tablet.change(book.id) { it.copy(place = "b", progress = 0.5f, annotations = it.annotations + Annotation("two", "b", "Dos", 1)) }
        Thread.sleep(5)
        phone.change(book.id) {
            it.copy(place = "c", progress = 0.7f, annotations = listOf(Annotation("three", "c", "Tres", 1)), bookmarks = emptyList())
        }
        tablet.sync()
        phone.sync()
        tablet.sync()
        assertEquals(tablet.book(), phone.book())
        assertEquals("c", tablet.book().place)
        assertEquals(setOf("two", "three"), tablet.book().annotations.map { it.id }.toSet())
        assertEquals(emptyList<Bookmark>(), tablet.book().bookmarks)

        await { onMain { phone.books.delete(setOf(book.id)) } }
        phone.sync()
        tablet.sync()
        assertEquals(emptyList<Book>(), tablet.books.books)
        assertFalse(tablet.books.folder(book.id).exists())
        // Only the key and what tells that it was deleted
        assertEquals(2, drime.files.count { !it.isInTrash })
    }

    @Test
    fun `offers the place that is further`() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        val book = tablet.import("viaje.html", html("El viaje"))
        tablet.sync()
        phone.sync()
        tablet.change(book.id) { it.copy(place = "far", progress = 0.8f) }
        Thread.sleep(5)
        phone.change(book.id) { it.copy(place = "near", progress = 0.1f) }
        tablet.sync()
        phone.sync()
        assertEquals("near", phone.book().place)
        assertEquals("far", phone.books.further[book.id]?.place)
        // It's open there
        await { onMain { tablet.books.setOpen(book.id, true) } }
        tablet.sync()
        assertEquals("near", tablet.books.arrivals[book.id])
    }

    @Test
    fun `brings the handwritten notes of a book and keeps both versions`() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        val book = tablet.import("viaje.html", html("El viaje"))
        val note = tablet.books.notes(book).create("one").apply { age(100) }
        tablet.sync()
        phone.sync()
        val other = File(phone.books.notes(phone.book()).root, note.name)
        assertArrayEquals(note.readBytes(), other.readBytes())
        val original = note.readBytes()
        note.writeBytes(original + 1)
        note.age(50)
        other.writeBytes(original + 2)
        other.age(20)
        repeat(2) {
            tablet.sync()
            phone.sync()
        }
        tablet.sync()
        assertArrayEquals(original + 2, note.readBytes())
        assertArrayEquals(original + 1, tablet.file("El viaje.sbn2").readBytes())
        assertEquals(setOf("El viaje.sbn2"), phone.names())
    }

    @Test
    fun `joins the same book added on two devices`() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        // The same bytes, because converting a book writes the date
        val book = tablet.import("viaje.html", html("El viaje"))
        val epub = tablet.contentsOf(book)
        val other = phone.import("viaje.epub", epub)
        assertArrayEquals(epub, phone.contentsOf(other))
        tablet.change(book.id) { it.copy(annotations = listOf(Annotation("one", "a", "Uno", 1))) }
        phone.change(other.id) { it.copy(annotations = listOf(Annotation("two", "b", "Dos", 1))) }
        tablet.sync()
        phone.sync()
        tablet.sync()
        assertEquals(book.id, phone.book().id)
        assertEquals(setOf("one", "two"), tablet.book().annotations.map { it.id }.toSet())
        assertEquals(tablet.book(), phone.book())
        assertEquals(1, phone.books.root.list()!!.size)
    }

    @Test
    fun `new books wait for a connection without limits`() {
        val tablet = Device("tablet")
        val phone = Device("phone").apply { isMetered = true }
        tablet.import("viaje.html", html("El viaje"))
        tablet.store.create("Plan")
        tablet.sync()
        phone.sync()
        assertTrue(phone.syncer.hasWaitingBooks)
        assertEquals(setOf("Plan.sbn2"), phone.names())
        assertEquals(emptyList<Book>(), phone.books.books)
        await {
            phone.syncer.requestAll()
            while (phone.books.books!!.isEmpty()) delay(5)
            while (phone.syncer.isSyncing) delay(5)
        }
        assertFalse(phone.syncer.hasWaitingBooks)
    }

    @Test
    fun `uploads large files in parts and waits when there are too many requests`() {
        val tokens = object : DrimeTokens {
            override fun current() = drime.access
            override fun renew(refused: String) = error("It's valid")
        }
        val client = Drime(tokens, drime.server.url("/"))
        val large = folder.newFile().apply { writeBytes(Random(1).nextBytes(12 * 1024 * 1024 + 7)) }
        drime.refusals = 1
        client.upload("large", large, 5_000, null)
        val listed = client.list().single()
        assertEquals(large.length() to 5_000L, listed.size to listed.modified)
        val copy = folder.newFile()
        assertTrue(client.download(listed, copy))
        assertArrayEquals(large.readBytes(), copy.readBytes())
    }

    @Test
    fun `joins what was done in a book on two devices`() {
        fun mark(id: String, note: String = "") = Annotation(id, id, "", 1, note = note)
        val base = Book("id", BookType.Epub, "Title", place = "a", placedAt = 10, annotations = listOf(mark("1"), mark("2"), mark("3")))
        // One deletes the first one and the other one changes the second one
        val mine = base.copy(annotations = listOf(mark("2"), mark("3")), title = "New", place = "b", placedAt = 20, progress = 0.2f)
        val theirs = base.copy(annotations = listOf(mark("1"), mark("2", "Note"), mark("3")), shelf = "Shelf", place = "c", placedAt = 15, progress = 0.6f)
        val merged = mergeBooks(base, mine, theirs)
        assertEquals(listOf(mark("2", "Note"), mark("3")), merged.annotations)
        assertEquals(listOf("New", "Shelf", "b"), listOf(merged.title, merged.shelf, merged.place))
        assertEquals(merged, mergeBooks(base, theirs, mine))
        assertTrue(isBehind(base, mine, theirs))
        assertFalse(isBehind(base, theirs, mine))
        assertFalse(isBehind(base, mine, base))
        // Without knowing how it was, nothing is deleted
        assertEquals(3, mergeBooks(null, mine, theirs).annotations.size)
    }

    @Test
    fun `reads the account that was saved`() = runBlocking {
        val account = Account("https://app.drime.cloud/", "ana", "a", "ana", "p", "c", "v", SyncService.Drime, "r")
        assertTrue(account.isSame(account.copy(password = "b", refreshToken = "s")))
        assertFalse(account.isSame(account.copy(service = SyncService.Nextcloud)))
    }
}
