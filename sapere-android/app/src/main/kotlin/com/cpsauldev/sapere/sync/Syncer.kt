package com.cpsauldev.sapere.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cpsauldev.sapere.NOTE_EXTENSION
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.ai.DRIME
import com.cpsauldev.sapere.ai.ReturnPage
import com.cpsauldev.sapere.books.Book
import com.cpsauldev.sapere.books.BookStore
import java.io.File
import java.io.IOException
import java.net.UnknownServiceException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The notes and their images. */
private val SYNCED_NOTE = Regex("""/.*\.$NOTE_EXTENSION(\.\d+)?""")

/** How many notes to transfer at the same time. */
private const val TRANSFERS = 4

private const val SYNC_DELAY = 10_000L

/** Reading only changes the place in the book, and sending each page would use too much battery. */
private const val READING_DELAY = 5 * 60_000L
private const val LOGIN_CHECK_DELAY = 2_000L

enum class SyncProblem {
    /** There's no connection, or the server doesn't answer. */
    Offline,

    /** The address starts with `http://`, which older versions accepted. */
    NotSecure,

    /** Nextcloud doesn't let the app in anymore. */
    SignedOut,

    /** Another device changed the encryption password. */
    WrongPassword,

    /** Some of the files couldn't be synced. */
    SomeFiles,
}

/**
 * Keeps the notes the same here and on a server. In Nextcloud they have the
 * format of the Flutter app. In Drime there are books too.
 */
class Syncer(
    private val store: NoteStore,
    private val accounts: AccountStore,
    private val stateFile: File,
    private val books: BookStore? = null,
    private val drimeAuth: DrimeAuth? = null,
    /** Whether the person may pay for what is transferred now. */
    private val isMetered: () -> Boolean = { false },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val order = Mutex()
    private var pending: Job? = null
    private var running: Job? = null
    private var later: Job? = null

    /** By path, such as `/School/Maths.sbn2`. */
    private val synced by lazy { ConcurrentHashMap(readState()) }

    /** How each book was then. */
    private val syncedBooks by lazy { ConcurrentHashMap(readBooks()) }
    private val booksFile = File("${stateFile.path.removeSuffix(".json")}_books.json")

    /** Making the key from the password takes a while on purpose. */
    private var opened: Triple<String, String, FileCipher>? = null

    private val accountLock = Any()

    private var savedAccount by mutableStateOf(accounts.load())

    /** Null if the person hasn't signed in. */
    var account: Account?
        get() = savedAccount
        private set(value) {
            accounts.save(value)
            savedAccount = value
        }

    /** Changes the account, unless the person has left it in the meantime. */
    private fun change(from: Account, change: (Account) -> Account) = synchronized(accountLock) {
        savedAccount?.takeIf(from::isSame)?.let { account = change(it) }
    }

    /** Only one, because it knows the last changes before the lists of Drime do. */
    private var drime: Drime? = null

    private val tokens = object : DrimeTokens {
        override fun current() = account?.password ?: throw ServerException(401)

        // A refresh token only works once
        @Synchronized
        override fun renew(refused: String): String {
            val account = account ?: throw ServerException(401)
            if (account.password != refused) return account.password
            val session = checkNotNull(drimeAuth).refresh(account.refreshToken)
            change(account) { it.copy(password = session.access, refreshToken = session.refresh) }
            return session.access
        }
    }

    val hasDrime get() = drimeAuth != null

    val isReady get() = account?.encryptionPassword != null

    var isSyncing by mutableStateOf(false)
        private set
    var problem by mutableStateOf<SyncProblem?>(null)
        private set

    /** In milliseconds. 0 if it hasn't finished since the app started. */
    var lastSync by mutableStateOf(0L)
        private set

    /** There are new books that wait for a connection without limits, or for the person to ask for them. */
    var hasWaitingBooks by mutableStateOf(false)
        private set
    private var takesAll = false

    /** Goes up when notes arrive, so that the lists show them. */
    var arrivals by mutableIntStateOf(0)
        private set

    init {
        store.onChange = { if (!Round.isWriting) request() }
        books?.onChange = { isPlace ->
            if (account?.service == SyncService.Drime && !Round.isWriting) if (isPlace) requestLater() else request()
        }
    }

    // Account

    /** Waits until the person signs in. [onPage] has to open the page in the browser. Throws an IOException. */
    suspend fun signIn(server: String, onPage: (String) -> Unit) {
        val nextcloud = Nextcloud(server)
        val page = withContext(Dispatchers.IO) { nextcloud.startLogin() }
        onPage(page.url)
        while (true) {
            delay(LOGIN_CHECK_DELAY)
            val login = try {
                withContext(Dispatchers.IO) { nextcloud.finishLogin(page) }
            } catch (error: ServerException) {
                throw error
            } catch (_: IOException) {
                // Android stops the connections of an app that isn't on screen
                null
            } ?: continue
            val user = withContext(Dispatchers.IO) { Nextcloud(login.server, login.name, login.password).user() }
            signOut()
            account = Account(login.server, login.name, login.password, user.name)
            return
        }
    }

    /** The same with Drime. [onAnswer] is called when the browser has done its part. */
    suspend fun signInToDrime(onAnswer: () -> Unit, onPage: (Uri) -> Unit) {
        val auth = checkNotNull(drimeAuth)
        val session = auth.signIn(onAnswer, onPage)
        val user = withContext(Dispatchers.IO) {
            val first = object : DrimeTokens {
                override fun current() = session.access
                override fun renew(refused: String) = throw ServerException(401)
            }
            Drime(first, auth.site.toHttpUrl()).user()
        }
        signOut()
        account = Account(auth.site, user, session.access, user, service = SyncService.Drime, refreshToken = session.refresh)
    }

    /** Whether there are notes already, with a password that the person has to know. */
    suspend fun hasPassword(): Boolean = withContext(Dispatchers.IO) { readConfig(connect()) != null }

    /** What is in the file with the key, and its version. */
    private fun readConfig(server: Remote, files: List<RemoteFile>? = server.list()): Pair<String, String>? {
        val file = files?.find { it.name == server.format.configName && it.size > 0 } ?: return null
        return withTemporary { if (server.download(file, it)) it.readText() to file.version else null }
    }

    private fun writeConfig(server: Remote, config: String): String = withTemporary {
        it.writeText(config)
        server.upload(server.format.configName, it, System.currentTimeMillis(), null)
    }

    /** Throws a [WrongPasswordException] if the files on the server have another one. */
    suspend fun setPassword(password: String) {
        val account = checkNotNull(account)
        val config = withContext(Dispatchers.IO) {
            val server = connect()
            val config = readConfig(server)?.first ?: server.format.newConfig(password).let {
                server.createFolder()
                writeConfig(server, it)
                // Another device could have been faster
                readConfig(server)?.first ?: it
            }
            opened = Triple(password, config, server.format.open(password, config))
            config
        }
        change(account) { it.copy(encryptionPassword = password, config = config, configVersion = "") }
        problem = null
        request(0)
    }

    suspend fun quota(): Quota? = withContext(Dispatchers.IO) { connect().quota() }

    /** The notes stay here and on the server. */
    fun signOut() {
        pending?.cancel()
        running?.cancel()
        later?.cancel()
        val left = account
        if (left?.service == SyncService.Drime) scope.launch(Dispatchers.IO) {
            try {
                drimeAuth?.revoke(left.refreshToken)
            } catch (_: IOException) {
                // The person can also do it at Drime
            }
        }
        account = null
        drime = null
        opened = null
        hasWaitingBooks = false
        problem = null
        lastSync = 0
        synced.clear()
        syncedBooks.clear()
        stateFile.delete()
        booksFile.delete()
    }

    private fun connect(account: Account = checkNotNull(this.account)): Remote = when (account.service) {
        SyncService.Nextcloud -> Nextcloud(account.server, account.name, account.password)
        SyncService.Drime -> synchronized(accountLock) { drime ?: Drime(tokens, account.server.toHttpUrl()).also { drime = it } }
    }

    // Syncing

    /** Syncs after a moment without more changes. */
    fun request(wait: Long = SYNC_DELAY) {
        if (!isReady) return
        scope.launch {
            pending?.cancel()
            pending = scope.launch {
                delay(wait)
                // A new request doesn't stop one that has started
                running = scope.launch { sync() }
            }
        }
    }

    /** The person asks for it, so everything can be transferred. */
    fun requestAll() {
        takesAll = true
        request(0)
    }

    /** Syncs at some moment, or when the person leaves the book. */
    private fun requestLater() {
        if (!isReady) return
        scope.launch {
            if (later?.isActive == true) return@launch
            later = scope.launch {
                delay(READING_DELAY)
                request(0)
            }
        }
    }

    /** Whether there's something to do that would stop if the app closes. */
    val isBusy get() = pending?.isActive == true || later?.isActive == true || isSyncing

    /** Returns whether everything is synced. */
    suspend fun sync(): Boolean = order.withLock {
        val account = account?.takeIf { isReady } ?: return true
        isSyncing = true
        later?.cancel()
        val takesBooks = takesAll || !isMetered()
        takesAll = false
        val result = try {
            withContext(Dispatchers.IO) { sync(account, takesBooks) }
        } catch (_: WrongPasswordException) {
            change(account) { it.copy(encryptionPassword = null) }
            SyncProblem.WrongPassword
        } catch (error: ServerException) {
            if (error.code == 401) SyncProblem.SignedOut else SyncProblem.Offline
        } catch (_: UnknownServiceException) {
            SyncProblem.NotSecure
        } catch (_: IOException) {
            SyncProblem.Offline
        } finally {
            isSyncing = false
        }
        // The person may have signed out in the meantime
        if (!account.isSame(this.account)) return false
        problem = result
        if (result == null) lastSync = System.currentTimeMillis()
        result == null
    }

    private suspend fun sync(account: Account, takesBooks: Boolean): SyncProblem? {
        val server = connect(account)
        val files = server.list() ?: emptyList<RemoteFile>().also { server.createFolder() }
        val cipher = readCipher(account, server, files)

        val remote = HashMap<String, RemoteFile>()
        for (file in files) {
            val path = cipher.decryptPath(file.name)?.takeIf(::isSafe) ?: continue
            // An older version could have uploaded the same path twice
            remote.merge(path, file) { one, other -> if (one.modified > other.modified) one else other }
        }
        val place = NotePlace("/", store)
        val local = store.change { parts().associate { place.pathOf(it) to Round.stateOf(it) } }
        val paths = (remote.keys + local.keys + synced.keys).filter(SYNCED_NOTE::matches)
        val round = Round(server, cipher, remote, synced)
        val bookRound = books?.takeIf { server.hasBooks }?.let { BookRound(round, it, store, syncedBooks, takesBooks) }

        val failures = AtomicInteger()
        val limit = Semaphore(TRANSFERS)
        suspend fun attempt(task: suspend () -> Unit) = limit.withPermit {
            try {
                task()
            } catch (error: ServerException) {
                if (error.code == 401) throw error
                failures.incrementAndGet()
            } catch (_: FileException) {
                failures.incrementAndGet()
            }
        }
        try {
            coroutineScope {
                val notes = paths.groupBy(Round::noteOf).map { (note, parts) -> suspend { round.syncNote(place, note, parts, local) } }
                val oldNotes = remote.keys.filter { it.endsWith(OLD_NOTE) }.map { suspend { round.importOldNote(place, it, local) } }
                val bookTasks = bookRound?.tasks().orEmpty()
                (notes + oldNotes + bookTasks).map { task -> async { attempt(task) } }.awaitAll()
            }
        } finally {
            if (account.isSame(this.account)) writeState()
            if (round.hasArrivals) withContext(NonCancellable + Dispatchers.Main) { arrivals++ }
        }
        hasWaitingBooks = bookRound?.hasWaiting == true
        if (round.hasCopies) request()
        return if (failures.get() > 0) SyncProblem.SomeFiles else null
    }

    private fun readCipher(account: Account, server: Remote, files: List<RemoteFile>): FileCipher {
        val password = checkNotNull(account.encryptionPassword)
        val known = files.find { it.name == server.format.configName && it.size > 0 }
        val (config, version) = when {
            // Someone emptied the folder
            known == null -> account.config to writeConfig(server, account.config)
            known.version == account.configVersion && known.version.isNotEmpty() -> account.config to known.version
            else -> readConfig(server, files) ?: throw IOException("The key isn't there anymore")
        }
        val cipher = opened?.takeIf { it.first == password && it.second == config }?.third ?: server.format.open(password, config)
        opened = Triple(password, config, cipher)
        if (config != account.config || version != account.configVersion) change(account) { it.copy(config = config, configVersion = version) }
        return cipher
    }

    /** A path from the server could try to get out of the folder of the notes. */
    private fun isSafe(path: String) =
        (path.startsWith("/") || isBookPath(path)) && '\\' !in path && path.split('/').none { it == ".." || it == "." }

    // What was synced before

    private fun readState(): Map<String, Synced> = readJson(stateFile) { json ->
        json.keys().asSequence().associateWith { path ->
            val values = json.getJSONArray(path)
            Synced(LocalFile(values.getLong(0), values.getLong(1)), values.getString(2))
        }
    }

    private fun readBooks(): Map<String, Book> = readJson(booksFile) { json ->
        json.keys().asSequence().associateWith { Book.read(it, json.getJSONObject(it)) }
    }

    private fun <T> readJson(file: File, read: (JSONObject) -> Map<String, T>): Map<String, T> = try {
        read(JSONObject(file.readText()))
    } catch (_: IOException) {
        emptyMap()
    } catch (_: JSONException) {
        // Everything is compared again by date
        emptyMap()
    }

    private fun writeState() {
        val json = JSONObject()
        for ((path, state) in synced) {
            json.put(path, JSONArray().put(state.local.size).put(state.local.modified).put(state.version))
        }
        // The books first. Without theirs, a file that says that they're synced isn't enough.
        if (books != null) write(booksFile, JSONObject().apply { syncedBooks.forEach { (id, book) -> put(id, book.toJson()) } })
        write(stateFile, json)
    }

    /** Not with the store, because it isn't a note. */
    private fun write(file: File, json: JSONObject) {
        val temporary = File("${file.path}.tmp")
        temporary.writeText(json.toString())
        temporary.renameTo(file)
    }

    companion object {
        private var instance: Syncer? = null

        fun of(context: Context): Syncer {
            val store = NoteStore.of(context)
            instance?.takeIf { it.store == store }?.let { return it }
            val app = context.applicationContext
            val auth = if (DrimeAuth.isAvailable) DrimeAuth(ReturnPage.of(app, DRIME)) else null
            val network = app.getSystemService(ConnectivityManager::class.java)
            return Syncer(
                store, DeviceAccountStore(app), File(app.filesDir, "synced.json"), BookStore.of(app), auth, network::isActiveNetworkMetered,
            ).also { instance = it }
        }
    }
}
