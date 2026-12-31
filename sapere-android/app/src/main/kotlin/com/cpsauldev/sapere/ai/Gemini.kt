package com.cpsauldev.sapere.ai

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cpsauldev.sapere.R
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val SERVER = "https://generativelanguage.googleapis.com/v1beta"

enum class GeminiProblem(@StringRes val explanation: Int) {
    /** There isn't a key, Google doesn't know it, or it can't be used for this or from here. */
    WrongKey(R.string.gemini_wrong_key),
    UsageLimit(R.string.gemini_usage_limit),
    Offline(R.string.gemini_offline),
    Unknown(R.string.chatgpt_unknown_problem),
}

class GeminiException(val problem: GeminiProblem, details: String? = null) :
    AiException(problem.explanation, "$problem $details")

interface GeminiKeyStore {
    fun load(): String?

    /** Null to delete it. */
    fun save(key: String?)
}

class DeviceGeminiKeyStore(context: Context) : GeminiKeyStore {
    private val secret = DeviceSecret(context, "gemini", "key")
    override fun load() = secret.load()
    override fun save(key: String?) = secret.save(key)
}

/**
 * Makes requests with the person's own key. It must never be logged.
 *
 * See https://ai.google.dev/api/generate-content
 */
class Gemini(private val http: OkHttpClient, private val store: GeminiKeyStore, private val server: String = SERVER) : AiService {
    private var key by mutableStateOf(store.load())

    val hasKey get() = key != null

    /** Saves the key if Google accepts it. */
    suspend fun useKey(text: String) {
        val newKey = text.trim()
        models(newKey)
        store.save(newKey)
        key = newKey
    }

    fun removeKey() {
        store.save(null)
        key = null
    }

    override suspend fun models(): List<AiModel> = models(key)

    /** Only the names that always point to the latest version, because the others stop working after some time. */
    private suspend fun models(key: String?): List<AiModel> = withContext(Dispatchers.IO) {
        explaining {
            http.newCall(request("models?pageSize=1000", key).build()).execute().use { response ->
                val models = read(response).optJSONArray("models")?.objects().orEmpty()
                models.filter { "generateContent" in it.optJSONArray("supportedGenerationMethods")?.toString().orEmpty() }
                    .map { AiModel(it.getString("name").removePrefix("models/"), it.text("displayName") ?: it.getString("name")) }
                    .filter { it.id.matches(LATEST) }
                    .sortedBy { it.id != DEFAULT_MODEL }
            }
        }
    }

    override fun ask(model: String, instructions: String, text: String, picture: ByteArray): Flow<String> = flow {
        val image = JSONObject().put("mimeType", "image/png").put("data", Base64.getEncoder().encodeToString(picture))
        val parts = JSONArray().put(JSONObject().put("text", text)).put(JSONObject().put("inlineData", image))
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instructions))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("store", false)
        val request = request("models/$model:streamGenerateContent?alt=sse", key)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
        explaining {
            http.newCall(request.build()).execute().use { response ->
                if (!response.isSuccessful) read(response)
                val source = response.body.source()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = source.readUtf8Line() ?: throw GeminiException(GeminiProblem.Offline, "The answer ended early")
                    if (!line.startsWith("data:")) continue
                    if (readPiece(JSONObject(line.removePrefix("data:"))) { emit(it) }) break
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    /** Returns whether it's the last one. */
    private suspend fun readPiece(piece: JSONObject, onText: suspend (String) -> Unit): Boolean {
        val answer = piece.optJSONArray("candidates")?.optJSONObject(0)
        if (answer == null) {
            val reason = piece.optJSONObject("promptFeedback")?.text("blockReason") ?: return false
            throw GeminiException(GeminiProblem.Unknown, reason)
        }
        for (part in answer.optJSONObject("content")?.optJSONArray("parts")?.objects().orEmpty()) {
            if (!part.optBoolean("thought")) part.text("text")?.let { onText(it) }
        }
        val reason = answer.text("finishReason") ?: return false
        if (reason != "STOP") throw GeminiException(GeminiProblem.Unknown, reason)
        return true
    }

    private fun request(path: String, key: String?): Request.Builder {
        // Others can't be in a header
        if (key.isNullOrEmpty() || key.any { it !in '!'..'~' }) throw GeminiException(GeminiProblem.WrongKey)
        return Request.Builder().url("$server/$path").header("x-goog-api-key", key)
    }

    private fun read(response: Response): JSONObject {
        val json = readJson(response.body.string())
        if (response.isSuccessful) return json
        val error = json.optJSONObject("error") ?: JSONObject()
        val status = error.text("status")
        val reasons = error.optJSONArray("details")?.objects().orEmpty().mapNotNull { it.text("reason") }
        val problem = when {
            // The second one is for the places where Gemini needs a paid plan, or isn't available
            "API_KEY_INVALID" in reasons || status == "FAILED_PRECONDITION" -> GeminiProblem.WrongKey
            response.code in setOf(401, 403) -> GeminiProblem.WrongKey
            response.code == 429 -> GeminiProblem.UsageLimit
            response.code >= 500 -> GeminiProblem.Offline
            else -> GeminiProblem.Unknown
        }
        throw GeminiException(problem, "${response.code} $status $reasons")
    }

    private inline fun <T> explaining(action: () -> T): T = try {
        action()
    } catch (error: AiException) {
        throw error
    } catch (error: IOException) {
        throw GeminiException(GeminiProblem.Offline, error.javaClass.simpleName)
    } catch (error: JSONException) {
        throw GeminiException(GeminiProblem.Unknown, error.javaClass.simpleName)
    }

    companion object {
        /** Google keeps it pointing to its recommended model for most uses. */
        const val DEFAULT_MODEL = "gemini-flash-latest"
        private val LATEST = Regex("gemini-(flash|flash-lite|pro)-latest")
    }
}
