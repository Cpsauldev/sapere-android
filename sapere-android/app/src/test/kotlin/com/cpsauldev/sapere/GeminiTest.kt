package com.cpsauldev.sapere

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cpsauldev.sapere.ai.ChatGptAuth
import com.cpsauldev.sapere.ai.Gemini
import com.cpsauldev.sapere.ai.GeminiException
import com.cpsauldev.sapere.ai.GeminiKeyStore
import com.cpsauldev.sapere.ai.GeminiProblem
import com.cpsauldev.sapere.ai.ReadingAssistant
import com.cpsauldev.sapere.core.ReadingTask
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

class MemoryKeyStore(var saved: String? = null) : GeminiKeyStore {
    override fun load() = saved
    override fun save(key: String?) {
        saved = key
    }
}

/** Answers like Google. */
class FakeGemini : Dispatcher() {
    val server = MockWebServer().also { it.dispatcher = this }
    val address by lazy { server.url("/v1beta").toString() }
    var answer = listOf("Hola, ", "mundo")
    var end = "STOP"
    var failure: MockResponse? = null
    var lastPath = ""
    var lastQuestion = JSONObject()

    override fun dispatch(request: RecordedRequest): MockResponse {
        failure?.let { return it }
        if (request.headers["x-goog-api-key"] != "right-key") return error(400, "INVALID_ARGUMENT", "API_KEY_INVALID")
        if (request.url.encodedPath == "/v1beta/models") {
            val models = listOf(
                "gemini-pro-latest" to "generateContent", "gemini-flash-latest" to "generateContent",
                "gemini-3.8-flash" to "generateContent", "gemini-embedding-latest" to "embedContent",
            ).map { (name, method) ->
                JSONObject().put("name", "models/$name").put("displayName", name.uppercase())
                    .put("supportedGenerationMethods", JSONArray().put(method))
            }
            return MockResponse(body = JSONObject().put("models", JSONArray(models)).toString())
        }
        lastPath = request.url.encodedPath
        lastQuestion = JSONObject(request.body!!.utf8())
        val pieces = listOf(piece("Thinking", isThought = true)) + answer.map { piece(it) } + piece("", end = end)
        return MockResponse(body = pieces.joinToString("") { "data: $it\r\n\r\n" })
    }

    private fun piece(text: String, isThought: Boolean = false, end: String? = null): JSONObject {
        val part = JSONObject().put("text", text).put("thought", isThought)
        val content = JSONObject().put("role", "model").put("parts", JSONArray().put(part))
        val candidate = JSONObject().put("content", content).put("finishReason", end)
        return JSONObject().put("candidates", JSONArray().put(candidate))
    }

    fun error(code: Int, status: String, reason: String? = null): MockResponse {
        val details = JSONArray().put(JSONObject().put("reason", reason))
        val error = JSONObject().put("code", code).put("status", status).put("details", details)
        return MockResponse(code = code, body = JSONObject().put("error", error).toString())
    }
}

@RunWith(AndroidJUnit4::class)
class GeminiTest {
    private val google = FakeGemini()
    private val keys = MemoryKeyStore()
    private val gemini by lazy { Gemini(OkHttpClient(), keys, google.address) }
    private val settings = Settings.of(ApplicationProvider.getApplicationContext())

    @Before
    fun start() {
        google.server.start()
        settings.usesGemini = true
    }

    @After
    fun stop() {
        google.server.close()
        settings.usesGemini = false
        settings.geminiModel = ""
    }

    private fun expect(problem: GeminiProblem, action: suspend () -> Unit) = try {
        runBlocking { action() }
        fail("There should be a problem")
    } catch (error: GeminiException) {
        assertEquals(problem, error.problem)
        assertFalse(error.toString().contains("-key"))
    }

    @Test
    fun `only keeps a key that works`() {
        for (key in listOf("wrong-key", "", "two\nlines", "clavé")) expect(GeminiProblem.WrongKey) { gemini.useKey(key) }
        assertNull(keys.saved)
        assertFalse(gemini.hasKey)
        runBlocking { gemini.useKey(" right-key\n") }
        assertEquals("right-key", keys.saved)
        assertTrue(gemini.hasKey)
        gemini.removeKey()
        assertNull(keys.saved)
        assertFalse(gemini.hasKey)
    }

    @Test
    fun `asks with the key of the person`() = runBlocking {
        val assistant = ReadingAssistant(ChatGptAuth(MemoryAccountStore(), TEST_PAGE), gemini, settings)
        assertFalse(assistant.isReady)
        gemini.useKey("right-key")
        assertTrue(assistant.isReady)
        assertEquals(listOf("gemini-flash-latest", "gemini-pro-latest"), gemini.models().map { it.id })

        assertEquals("Hola, mundo", assistant.transcribe(byteArrayOf(1, 2)))
        assertEquals("/v1beta/models/gemini-flash-latest:streamGenerateContent", google.lastPath)
        assertTrue(google.lastQuestion.toString().contains("inlineData"))
        assertFalse(google.lastQuestion.getBoolean("store"))

        settings.geminiModel = "gemini-pro-latest"
        assertEquals(listOf("Hola, ", "mundo"), assistant.ask(ReadingTask.Explain, byteArrayOf(1, 2), "Español").toList())
        assertEquals("/v1beta/models/gemini-pro-latest:streamGenerateContent", google.lastPath)

        google.answer = listOf("[NO TEXT]")
        assertEquals("", assistant.transcribe(byteArrayOf(1, 2)))
    }

    @Test
    fun `explains what goes wrong`() {
        keys.saved = "right-key"
        suspend fun ask() = gemini.ask("m", "i", "t", ByteArray(1)).toList()
        google.end = "SAFETY"
        expect(GeminiProblem.Unknown) { ask() }
        for ((response, problem) in listOf(
            google.error(429, "RESOURCE_EXHAUSTED") to GeminiProblem.UsageLimit,
            google.error(403, "PERMISSION_DENIED") to GeminiProblem.WrongKey,
            google.error(400, "FAILED_PRECONDITION") to GeminiProblem.WrongKey,
            google.error(400, "INVALID_ARGUMENT") to GeminiProblem.Unknown,
            google.error(503, "UNAVAILABLE") to GeminiProblem.Offline,
            // It ends before the answer does
            MockResponse(body = "") to GeminiProblem.Offline,
        )) {
            google.failure = response
            expect(problem) { ask() }
        }
    }
}
