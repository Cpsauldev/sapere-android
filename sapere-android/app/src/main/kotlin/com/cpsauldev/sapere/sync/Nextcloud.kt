package com.cpsauldev.sapere.sync

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.TimeUnit
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory

/** The Flutter app has it too, and would show the notes of the books that are here. */
private const val NOTES_FOLDER = "Saber"

/** Everything else, which only this app reads. */
private const val FOLDER = "Sapere"

private const val DAV = "DAV:"

class User(val name: String, val quota: Quota?)

/** What the person has to open in the browser, and how to know when they've finished. */
class LoginPage(val url: String, val token: String, val endpoint: HttpUrl)

class Login(val server: String, val name: String, val password: String)

/** The part of Nextcloud that the app uses. Everything here blocks the thread. */
class Nextcloud(
    server: String,
    name: String = "",
    password: String = "",
    /** Whether it's the folder that the Flutter app has too, which only has notes. */
    private val isShared: Boolean = true,
) : Remote {
    override val format: CipherFormat get() = if (isShared) RemoteCipher else SealedCipher
    override val hasBooks get() = !isShared
    private val folder = if (isShared) NOTES_FOLDER else FOLDER

    private val server = parse(server) ?: throw IOException("Bad address")
    private val credentials = Credentials.basic(name, password, Charsets.UTF_8)

    // Files

    private fun url(name: String) = path("remote.php", "webdav", folder, name)

    override fun list(): List<RemoteFile>? {
        val body = """
            <d:propfind xmlns:d="DAV:"><d:prop>
            <d:getcontentlength/><d:getlastmodified/><d:getetag/><d:resourcetype/>
            </d:prop></d:propfind>
        """.trimIndent()
        val request = request(url("")).header("Depth", "1").method("PROPFIND", body.toRequestBody())
        return ifFound { send(request) { readFiles(it.body.byteStream()) } }
    }

    override fun download(file: RemoteFile, to: File, onBytes: (Long) -> Unit): Boolean = ifFound {
        send(request(url(file.name))) { response -> response.body.byteStream().save(to, onBytes) }
    } != null

    override fun upload(name: String, contents: File, modified: Long, previous: RemoteFile?): String =
        upload(name, contents.asRequestBody(), modified, previous)

    /**
     * A file is replaced in its place. Another device could have changed what is
     * in a book since the list was made, and then the server answers 412.
     */
    private fun upload(name: String, contents: RequestBody, modified: Long, previous: RemoteFile?): String {
        val request = request(url(name)).header("X-OC-MTime", "${modified / 1000}").put(contents)
        if (!isShared) when {
            previous == null -> request.header("If-None-Match", "*")
            previous.version.isNotEmpty() -> request.header("If-Match", "\"${previous.version}\"")
        }
        return send(request) { version(it.header("OC-ETag") ?: it.header("ETag")) }
    }

    /** The other devices see that a file is deleted because it's empty. */
    override fun delete(file: RemoteFile) {
        upload(file.name, ByteArray(0).toRequestBody(), System.currentTimeMillis(), file)
    }

    /** What nobody looks for anymore. */
    override fun forget(files: List<RemoteFile>) {
        for (file in files) ifFound { send(request(url(file.name)).delete()) {} }
    }

    override fun createFolder() {
        try {
            send(request(url("")).method("MKCOL", null)) {}
        } catch (error: ServerException) {
            // It exists already
            if (error.code != 405) throw error
        }
    }

    // Account

    override fun quota(): Quota? = user().quota

    fun user(): User = send(request(path("ocs", "v2.php", "cloud", "user", query = "format=json")).header("OCS-APIRequest", "true")) {
        val data = json(it).getJSONObject("ocs").getJSONObject("data")
        val quota = data.optJSONObject("quota")
        val total = quota?.optLong("total") ?: 0
        User(data.getString("id"), if (total > 0) Quota(quota!!.optLong("used"), total) else null)
    }

    fun startLogin(): LoginPage {
        val request = Request.Builder().url(path("index.php", "login", "v2")).post(FormBody.Builder().build())
        return send(request) {
            val json = json(it)
            val poll = json.getJSONObject("poll")
            LoginPage(json.getString("login"), poll.getString("token"), sameScheme(poll.getString("endpoint")))
        }
    }

    /** Returns null while the person hasn't finished. */
    fun finishLogin(page: LoginPage): Login? = ifFound {
        val form = FormBody.Builder().add("token", page.token).build()
        send(Request.Builder().url(page.endpoint).post(form)) {
            val json = json(it)
            Login("${sameScheme(json.getString("server"))}", json.getString("loginName"), json.getString("appPassword"))
        }
    }

    /** A server behind a proxy may not know that its address is a secure one. */
    private fun sameScheme(address: String): HttpUrl {
        val url = address.toHttpUrlOrNull() ?: throw IOException("Bad address")
        return if (server.isHttps && !url.isHttps) url.newBuilder().scheme("https").build() else url
    }

    // Requests

    private fun path(vararg segments: String, query: String? = null) = server.newBuilder().apply {
        for (segment in segments) addPathSegment(segment)
        query(query)
    }.build()

    private fun request(url: HttpUrl) = Request.Builder().url(url).header("Authorization", credentials)

    private fun <T> send(request: Request.Builder, read: (Response) -> T): T =
        client.newCall(request.header("User-Agent", "Sapere (Android)").build()).execute().use {
            if (!it.isSuccessful) throw ServerException(it.code)
            read(it)
        }

    private fun <T> ifFound(action: () -> T): T? = try {
        action()
    } catch (error: ServerException) {
        if (error.code == 404) null else throw error
    }

    private fun json(response: Response) = try {
        JSONObject(response.body.string())
    } catch (error: JSONException) {
        throw IOException("It isn't a Nextcloud server", error)
    }

    companion object {
        private val client = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()

        /** Adds what people leave out of an address. Returns null if it isn't one. */
        fun parse(address: String): HttpUrl? {
            val text = address.trim().removeSuffix("/").removeSuffix("/index.php")
            return (if ("://" in text) text else "https://$text").toHttpUrlOrNull()
        }

        /** Without the quotes, which only some of the answers have. */
        private fun version(etag: String?) = etag.orEmpty().removePrefix("W/").trim('"')

        internal fun readFiles(xml: InputStream): List<RemoteFile> = try {
            val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
            parser.setInput(xml, null)
            val files = mutableListOf<RemoteFile>()
            var name = ""
            var isFolder = false
            val values = mutableMapOf<String, String>()
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.namespace != DAV && parser.eventType != XmlPullParser.TEXT) continue
                if (parser.eventType == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "response" -> { name = ""; isFolder = false; values.clear() }
                        "collection" -> isFolder = true
                        "href" -> if (name.isEmpty()) name = parser.nextText().trimEnd('/').substringAfterLast('/')
                        "getcontentlength", "getlastmodified", "getetag" -> {
                            val key = parser.name
                            parser.nextText().takeIf { it.isNotEmpty() }?.let { values[key] = it }
                        }
                    }
                } else if (parser.eventType == XmlPullParser.END_TAG && parser.name == "response" && !isFolder) {
                    files += RemoteFile(
                        name,
                        values["getcontentlength"]?.toLongOrNull() ?: 0,
                        values["getlastmodified"]?.let(::readDate) ?: 0,
                        version(values["getetag"]),
                    )
                }
            }
            files
        } catch (error: XmlPullParserException) {
            throw IOException("It isn't a Nextcloud server", error)
        }

        private fun readDate(text: String) = try {
            ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            0
        }
    }
}
