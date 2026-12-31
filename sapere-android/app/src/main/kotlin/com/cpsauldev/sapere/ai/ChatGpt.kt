package com.cpsauldev.sapere.ai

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
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Makes requests that count for the person's ChatGPT plan.
 *
 * See https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference
 */
class ChatGpt(private val auth: ChatGptAuth) : AiService {
    /** In the order that OpenAI recommends. */
    override suspend fun models(): List<AiModel> {
        val token = auth.accessToken()
        return withContext(Dispatchers.IO) {
            explaining {
                val request = Request.Builder().url("${auth.servers.api}/models").header("Authorization", "Bearer $token")
                auth.http.newCall(request.build()).execute().use { response ->
                    val json = readJson(response.body.string())
                    if (!response.isSuccessful) throw problem(errorCode(json), response.code)
                    json.getJSONArray("models").objects().filter { it.optString("visibility") == "list" }.map {
                        val id = it.getString("slug")
                        AiModel(id, it.text("display_name") ?: id)
                    }
                }
            }
        }
    }

    override fun ask(model: String, instructions: String, text: String, picture: ByteArray): Flow<String> = flow {
        val token = auth.accessToken()
        val content = JSONArray()
            .put(JSONObject().put("type", "input_text").put("text", text))
            .put(
                JSONObject().put("type", "input_image")
                    .put("image_url", "data:image/png;base64," + Base64.getEncoder().encodeToString(picture)),
            )
        val body = JSONObject()
            .put("model", model).put("instructions", instructions)
            .put("input", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
            .put("store", false).put("stream", true)
        val request = Request.Builder().url("${auth.servers.api}/responses").header("Authorization", "Bearer $token")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
        explaining {
            auth.http.newCall(request.build()).execute().use { response ->
                if (!response.isSuccessful) throw problem(errorCode(readJson(response.body.string())), response.code)
                readAnswer(response.body.source()) { emit(it) }
            }
        }
    }.flowOn(Dispatchers.IO)

    /** Reads server-sent events. */
    private suspend fun readAnswer(source: BufferedSource, onText: suspend (String) -> Unit) {
        while (true) {
            currentCoroutineContext().ensureActive()
            val line = source.readUtf8Line() ?: throw ChatGptException(ChatGptProblem.Offline, "The answer ended early")
            val data = line.takeIf { it.startsWith("data:") }?.removePrefix("data:")?.trim() ?: continue
            if (data.isEmpty() || data == "[DONE]") continue
            val event = JSONObject(data)
            when (event.optString("type")) {
                "response.output_text.delta", "response.refusal.delta" -> onText(event.getString("delta"))
                "response.completed" -> return
                "response.failed" -> throw problem(errorCode(event.optJSONObject("response") ?: JSONObject()), null)
                "response.incomplete" -> throw ChatGptException(ChatGptProblem.Unknown, "Incomplete answer")
                "error" -> throw problem(errorCode(event) ?: event.text("code"), null)
            }
        }
    }

    private inline fun <T> explaining(action: () -> T): T = try {
        action()
    } catch (error: ChatGptException) {
        throw error
    } catch (error: IOException) {
        throw ChatGptException(ChatGptProblem.Offline, error.javaClass.simpleName)
    } catch (error: JSONException) {
        throw ChatGptException(ChatGptProblem.Unknown, error.javaClass.simpleName)
    }

    private fun problem(code: String?, status: Int?): ChatGptException {
        val problem = when (code) {
            "subscription_sharing_user_not_eligible" -> ChatGptProblem.NotEligible
            "subscription_sharing_usage_limit_exceeded" -> ChatGptProblem.UsageLimit
            "subscription_sharing_usage_unavailable", "subscription_sharing_user_unavailable" -> ChatGptProblem.Offline
            "subscription_sharing_invalid_user" -> ChatGptProblem.SignedOut
            "chatpass_v2_scope_not_authorized", "chatpass_v2_invalid_authorization_context" -> ChatGptProblem.PlanNotEnabled
            else -> when (status) {
                401 -> ChatGptProblem.SignedOut
                403 -> ChatGptProblem.NotEligible
                429 -> ChatGptProblem.UsageLimit
                in 500..599 -> ChatGptProblem.Offline
                else -> ChatGptProblem.Unknown
            }
        }
        return ChatGptException(problem, "$status $code")
    }
}
