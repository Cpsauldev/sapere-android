package com.cpsauldev.sapere.sync

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The ending of what tells the other devices that a file is deleted. */
private const val DELETED = ".deleted"

private const val PAGE = 1000

/** Larger files go in parts of this size. */
private const val PART = 5 * 1024 * 1024

/** How many addresses for parts to ask for at a time, because they expire. */
private const val PARTS = 10

private const val TRIES = 4
private const val FIRST_WAIT = 1000L

/** How long the lists of Drime can take to have the last changes. */
private const val SETTLING = 2 * 60_000L

private val BINARY = "application/octet-stream".toMediaType()
private val JSON = "application/json".toMediaType()

/** What lets the app in. [renew] is for when the server doesn't accept the [current] one anymore. */
interface DrimeTokens {
    fun current(): String
    fun renew(refused: String): String
}

/**
 * The folder that Drime gives to this app, which can't see anything else of the person.
 *
 * A file there never changes: each version is a new one with the same name, and
 * the previous one is deleted afterwards. So nothing is lost if two devices
 * upload the same file at once. The version is the number that Drime gives it,
 * which always goes up.
 *
 * See https://docs.drime.cloud
 */
class Drime(private val tokens: DrimeTokens, private val site: HttpUrl = SITE.toHttpUrl()) : Remote {
    override val format get() = SealedCipher
    override val hasBooks get() = true

    private class Entry(val id: Long, val name: String, val hash: String, val size: Long, val modified: Long, val at: Long = 0) {
        val isDeleted get() = name.endsWith(DELETED)
    }

    /** Where to download each version. */
    private val hashes = ConcurrentHashMap<String, String>()

    /** The last changes of this device, by name. The list may not have them yet. */
    private val recent = ConcurrentHashMap<String, Entry>()

    override fun list(): List<RemoteFile> {
        val entries = mutableListOf<Entry>()
        var page = 1
        do {
            val url = api("drive", "file-entries").newBuilder()
                .addQueryParameter("workspaceId", "0").addQueryParameter("perPage", "$PAGE").addQueryParameter("page", "$page")
                // New files don't move the others to another page
                .addQueryParameter("orderBy", "created_at").addQueryParameter("orderDir", "asc").build()
            val json = send(Request.Builder().url(url))
            val data = json.getJSONArray("data")
            for (index in 0 until data.length()) {
                val entry = data.getJSONObject(index)
                if (entry.optString("type") != "folder" && entry.isNull("deleted_at")) entries += read(entry)
            }
            val isLast = page >= json.optInt("last_page", 1)
            page++
        } while (!isLast)

        val groups = entries.groupByTo(HashMap()) { it.name.removeSuffix(DELETED) }
        val now = System.currentTimeMillis()
        for ((name, entry) in recent) {
            val group = groups[name]
            if (now - entry.at > SETTLING || group?.any { it.id >= entry.id } == true) recent.remove(name)
            // What it replaced may still be there
            else groups[name] = mutableListOf(entry)
        }
        return groups.map { (name, group) ->
            // With two keys the first one is the good one, because there may be files with it
            val sorted = group.distinctBy { it.id }.sortedBy { if (name == format.configName) it.id else -it.id }
            sorted.first().toFile(name, sorted.drop(1).filter { !it.isDeleted }.map { it.toFile(name) })
        }
    }

    private fun Entry.toFile(name: String, older: List<RemoteFile> = emptyList()): RemoteFile {
        hashes["$id"] = hash
        return RemoteFile(name, if (isDeleted) 0 else size, modified, "$id", older)
    }

    private fun read(json: JSONObject) = Entry(
        json.getLong("id"), json.getString("name"), json.optString("hash"), json.optLong("file_size"),
        json.optLong("client_last_modified"),
    )

    override fun download(file: RemoteFile, to: File, onBytes: (Long) -> Unit): Boolean {
        val hash = hashes[file.version] ?: return false
        return try {
            execute(Request.Builder().url(api("file-entries", "download", hash))) { response ->
                response.body.byteStream().save(to, onBytes)
            }
            true
        } catch (error: ServerException) {
            if (error.code == 404) false else throw error
        }
    }

    override fun upload(name: String, contents: File, modified: Long, previous: RemoteFile?): String {
        val entry = create(name, contents, modified)
        recent[name] = Entry(entry.id, name, entry.hash, contents.length(), modified, System.currentTimeMillis())
        hashes["${entry.id}"] = entry.hash
        if (previous != null) forget(listOf(previous))
        return "${entry.id}"
    }

    override fun delete(file: RemoteFile) = withTemporary { mark ->
        // It may not accept an empty one
        mark.writeText("deleted")
        val now = System.currentTimeMillis()
        val entry = create(file.name + DELETED, mark, now)
        recent[file.name] = Entry(entry.id, file.name + DELETED, entry.hash, mark.length(), now, now)
        forget(listOf(file) + file.older)
    }

    override fun forget(files: List<RemoteFile>) {
        if (files.isEmpty()) return
        val ids = JSONArray(files.map { it.version.toLong() })
        try {
            // Only what is in the trash can be deleted from there
            for (isForever in listOf(false, true)) {
                val body = JSONObject().put("entryIds", ids).put("deleteForever", isForever)
                send(post(api("file-entries", "delete"), body))
            }
        } catch (error: ServerException) {
            // They're older, so they don't matter. Another device may have been faster.
            if (error.code == 401) throw error
        }
    }

    /** Drime creates it when it's needed. */
    override fun createFolder() = Unit

    /** It would need another permission. */
    override fun quota(): Quota? = null

    /** What the person calls their account. */
    fun user(): String {
        val user = send(Request.Builder().url(api("users", "me"))).getJSONObject("user")
        return listOf("email", "display_name").firstNotNullOfOrNull { key -> user.optString(key).takeIf { it.isNotEmpty() && !user.isNull(key) } }.orEmpty()
    }

    // Uploads

    private fun create(name: String, contents: File, modified: Long): Entry {
        val json = if (contents.length() < PART) {
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("workspaceId", "0").addFormDataPart("lastModified", "$modified")
                .addFormDataPart("file", name, contents.asRequestBody(BINARY)).build()
            send(Request.Builder().url(api("uploads")).post(body))
        } else {
            uploadParts(name, contents, modified)
        }
        return read(json.getJSONObject("fileEntry"))
    }

    private fun uploadParts(name: String, contents: File, modified: Long): JSONObject {
        val size = contents.length()
        val extension = name.substringAfterLast('.')
        val file = JSONObject().put("filename", name).put("mime", "$BINARY").put("size", size)
            .put("extension", extension).put("workspaceId", 0)
        val upload = send(post(api("s3", "multipart", "create"), file))
        val key = upload.getString("key")
        fun request(action: String, fill: JSONObject.() -> Unit = {}) = send(
            post(api("s3", "multipart", action), JSONObject().put("key", key).put("uploadId", upload.getString("uploadId")).apply(fill)),
        )
        try {
            val parts = JSONArray()
            RandomAccessFile(contents, "r").use { input ->
                val count = ((size + PART - 1) / PART).toInt()
                for (numbers in (1..count).chunked(PARTS)) {
                    val urls = request("batch-sign-part-urls") { put("partNumbers", JSONArray(numbers)) }.getJSONArray("urls")
                    val addresses = List(urls.length(), urls::getJSONObject).associate { it.getInt("partNumber") to it.getString("url") }
                    for (number in numbers) {
                        val start = (number - 1L) * PART
                        val bytes = ByteArray(minOf(PART.toLong(), size - start).toInt())
                        input.seek(start)
                        input.readFully(bytes)
                        val address = addresses[number] ?: throw IOException("There's no place for a part")
                        // The address itself is the permission
                        val tag = execute(Request.Builder().url(address).put(bytes.toRequestBody()), isSigned = false) { it.header("ETag") }
                        parts.put(JSONObject().put("PartNumber", number).put("ETag", tag ?: throw IOException("A part didn't arrive")))
                    }
                }
            }
            request("complete") { put("parts", parts) }
        } catch (error: IOException) {
            try {
                request("abort")
            } catch (_: IOException) {
                // Drime cleans it at some moment
            }
            throw error
        }
        val entry = JSONObject().put("filename", key.substringAfterLast('/')).put("size", size).put("clientName", name)
            .put("clientMime", "$BINARY").put("clientExtension", extension).put("workspaceId", 0).put("lastModified", modified)
        return send(post(api("s3", "entries"), entry))
    }

    // Requests

    private fun api(vararg path: String) = site.newBuilder().addPathSegments("api/v1").apply { path.forEach(::addPathSegment) }.build()

    private fun post(url: HttpUrl, body: JSONObject) = Request.Builder().url(url).post("$body".toRequestBody(JSON))

    private fun send(request: Request.Builder): JSONObject = execute(request) {
        try {
            JSONObject(it.body.string())
        } catch (error: JSONException) {
            throw IOException("Unexpected answer", error)
        }
    }

    private fun <T> execute(request: Request.Builder, isSigned: Boolean = true, read: (Response) -> T): T {
        request.header("Accept", "application/json").header("User-Agent", "Sapere (Android)")
        var wait = FIRST_WAIT
        var hasRenewed = false
        var tries = 0
        while (true) {
            val token = if (isSigned) tokens.current() else null
            if (token != null) request.header("Authorization", "Bearer $token")
            val code = client.newCall(request.build()).execute().use {
                if (it.isSuccessful) {
                    return try {
                        read(it)
                    } catch (error: JSONException) {
                        throw IOException("Unexpected answer", error)
                    }
                }
                it.code
            }
            if (code == 401 && token != null && !hasRenewed) {
                tokens.renew(token)
                hasRenewed = true
                continue
            }
            tries++
            if (code != 429 && code < 500 || tries == TRIES) throw ServerException(code)
            Thread.sleep(wait)
            wait *= 2
        }
    }

    companion object {
        const val SITE = "https://app.drime.cloud/"

        internal val client = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
    }
}
