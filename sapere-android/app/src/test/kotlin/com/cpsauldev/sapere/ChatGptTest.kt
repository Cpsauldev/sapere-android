package com.cpsauldev.sapere

import android.app.Activity
import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cpsauldev.sapere.ai.AiException
import com.cpsauldev.sapere.ai.ChatGptAccount
import com.cpsauldev.sapere.ai.ChatGptAccountStore
import com.cpsauldev.sapere.ai.ChatGptAuth
import com.cpsauldev.sapere.ai.ChatGptException
import com.cpsauldev.sapere.ai.ChatGptProblem
import com.cpsauldev.sapere.ai.ChatGptServers
import com.cpsauldev.sapere.ai.Gemini
import com.cpsauldev.sapere.ai.ReadingAssistant
import com.cpsauldev.sapere.ai.ReturnPage
import com.cpsauldev.sapere.ai.SignInReturnActivity
import com.cpsauldev.sapere.ai.SignInService
import com.cpsauldev.sapere.ai.SignInStep
import com.cpsauldev.sapere.core.ReadingTask
import java.net.HttpURLConnection
import java.net.URI
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.toList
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
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

private const val PLAN = "openid ${ChatGptAccount.PLAN_SCOPE}"

val TEST_PAGE = ReturnPage("app://chatgpt", "en", isRightToLeft = false, "Accepted", "Denied <", "Back")

class MemoryAccountStore(var saved: ChatGptAccount? = null) : ChatGptAccountStore {
    override fun load() = saved
    override fun save(account: ChatGptAccount) {
        saved = account
    }
}

/** Answers like OpenAI. */
class FakeOpenAi : Dispatcher() {
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    val server = MockWebServer().also { it.dispatcher = this }
    val servers by lazy {
        fun at(path: String) = server.url(path).toString()
        ChatGptServers(at("/v1"), at("/authorize"), at("/token"), at("/discovery"))
    }

    var scope = PLAN
    var nonce = ""
    var challenge = ""
    var refreshError: String? = null
    val refreshes = AtomicInteger()
    var answer = listOf("Hola, ", "mundo")
    var lastQuestion = JSONObject()
    var revoked: String? = null

    override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
        "/discovery" -> json(
            JSONObject().put("jwks_uri", server.url("/keys").toString())
                .put("revocation_endpoint", server.url("/revoke").toString()),
        )
        "/keys" -> {
            val public = keys.public as RSAPublicKey
            val key = JSONObject().put("kty", "RSA").put("kid", "1")
                .put("n", encode(public.modulus.toByteArray())).put("e", encode(public.publicExponent.toByteArray()))
            json(JSONObject().put("keys", JSONArray().put(key)))
        }
        "/token" -> {
            val form = form(request)
            if (form["grant_type"] == "refresh_token") refresh() else exchange(form)
        }
        "/revoke" -> {
            revoked = form(request)["token"]
            json(JSONObject())
        }
        "/v1/models" -> json(
            JSONObject().put(
                "models",
                JSONArray().put(JSONObject().put("slug", "hidden").put("visibility", "hide"))
                    .put(JSONObject().put("slug", "best").put("visibility", "list").put("display_name", "Best")),
            ),
        )
        "/v1/responses" -> {
            lastQuestion = JSONObject(request.body!!.utf8())
            val events = answer.map { JSONObject().put("type", "response.output_text.delta").put("delta", it) } +
                JSONObject().put("type", "response.completed")
            MockResponse(body = events.joinToString("") { "event: x\ndata: $it\n\n" })
        }
        else -> MockResponse(code = 404)
    }

    private fun exchange(form: Map<String, String>): MockResponse {
        val hash = MessageDigest.getInstance("SHA-256").digest(form.getValue("code_verifier").toByteArray())
        if (encode(hash) != challenge || form["code"] != "code") return MockResponse(code = 400)
        return json(tokens("first").put("id_token", idToken(form.getValue("client_id"))))
    }

    private fun refresh(): MockResponse {
        val count = refreshes.incrementAndGet()
        val error = refreshError ?: return json(tokens("refreshed$count"))
        return MockResponse(code = 400, body = JSONObject().put("error", error).toString())
    }

    private fun tokens(name: String) = JSONObject().put("access_token", "access-$name").put("refresh_token", "refresh-$name")
        .put("expires_in", 3600).put("scope", scope)

    private fun idToken(clientId: String): String {
        val header = JSONObject().put("alg", "RS256").put("kid", "1")
        val claims = JSONObject().put("iss", "https://auth.openai.com").put("aud", clientId).put("nonce", nonce)
            .put("sub", "person").put("email", "a@example.com").put("exp", System.currentTimeMillis() / 1000 + 60)
        val content = encode("$header".toByteArray()) + "." + encode("$claims".toByteArray())
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(keys.private)
            update(content.toByteArray())
            sign()
        }
        return "$content.${encode(signature)}"
    }

    private fun json(content: JSONObject) = MockResponse(body = content.toString())
    private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    private fun form(request: RecordedRequest) =
        "http://x/?${request.body!!.utf8()}".toUri().let { uri -> uri.queryParameterNames.associateWith { uri.getQueryParameter(it)!! } }

    /** What the browser does when the person accepts, or not. */
    fun browse(page: Uri, answer: String = "code=code&client_id=given") {
        nonce = page.getQueryParameter("nonce")!!
        challenge = page.getQueryParameter("code_challenge")!!
        val redirect = page.getQueryParameter("redirect_uri")!!
        val state = page.getQueryParameter("state")!!
        thread {
            // Others can also ask the server
            assertEquals(404, open("$redirect?code=evil&state=wrong").responseCode)
            val response = open("$redirect?$answer&state=$state")
            val shown = response.inputStream.bufferedReader().readText()
            assertTrue(shown.contains("href=\"app://chatgpt\""))
            assertEquals("error" in answer, "Denied &lt;" in shown)
        }
    }

    private fun open(address: String) = URI(address).toURL().openConnection() as HttpURLConnection
}

@RunWith(AndroidJUnit4::class)
class ChatGptTest {
    private val openAi = FakeOpenAi()
    private val store = MemoryAccountStore()
    private var now = System.currentTimeMillis()

    @Before
    fun start() = openAi.server.start()

    @After
    fun stop() = openAi.server.close()

    private fun auth() = ChatGptAuth(store, TEST_PAGE, openAi.servers) { now }

    /** The main thread has to keep working meanwhile. */
    private fun <T> await(action: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.IO).async { runCatching { action() } }
        while (!result.isCompleted) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        return result.getCompleted().getOrThrow()
    }

    private fun expect(problem: ChatGptProblem, action: suspend () -> Unit) = try {
        await(action)
        fail("There should be a problem")
    } catch (error: ChatGptException) {
        assertEquals(problem, error.problem)
    }

    @Test
    fun `signs in and asks`() {
        val auth = auth()
        val account = await {
            auth.signIn("installation") {
                assertEquals("dynamic_agent_client", it.getQueryParameter("client_id"))
                openAi.browse(it)
            }
        }
        assertEquals("given", account.clientId)
        assertEquals("a@example.com", store.saved?.email)
        assertTrue(auth.account!!.canUsePlan)

        val assistant = ReadingAssistant(auth, Gemini(OkHttpClient(), MemoryKeyStore()), Settings.of(ApplicationProvider.getApplicationContext()))
        val answer = await { assistant.ask(ReadingTask.Explain, byteArrayOf(1, 2), "Español").toList() }
        assertEquals(listOf("Hola, ", "mundo"), answer)
        assertEquals("best", openAi.lastQuestion.getString("model"))
        assertFalse(openAi.lastQuestion.getBoolean("store"))
        assertTrue(openAi.lastQuestion.getString("instructions").contains("in Español"))

        assertEquals("Hola, mundo", await { assistant.transcribe(byteArrayOf(1, 2)) })
        assertTrue(openAi.lastQuestion.toString().contains("input_image"))
        assertFalse(openAi.lastQuestion.getBoolean("store"))
        openAi.answer = listOf("[NO ", "TEXT]\n")
        assertEquals("", await { assistant.transcribe(byteArrayOf(1, 2)) })
        openAi.answer = emptyList()
        assertThrows(AiException::class.java) { await { assistant.transcribe(byteArrayOf(1, 2)) } }

        assertTrue(await { auth.signOut() })
        assertEquals("refresh-first", openAi.revoked)
        assertFalse(auth.account!!.isSignedIn)
        // The next time it's the same client
        val again = await { auth.signIn("installation") { openAi.browse(it, "code=code") } }
        assertEquals("given", again.clientId)
    }

    @Test
    fun `comes back to the screen that started it`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val assistant = ReadingAssistant(auth(), Gemini(OkHttpClient(), MemoryKeyStore()), Settings.of(app))
        ReadingAssistant.use(assistant)
        val signIn = assistant.signIn
        val screen = Robolectric.buildActivity(Activity::class.java).get()
        fun wait(isDone: () -> Boolean) {
            while (!isDone()) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5)
            }
        }
        fun start(): Uri {
            signIn.start(screen, "installation", useAnotherAccount = false, askForPlan = false)
            assertEquals(SignInStep.Browser, signIn.step)
            assertEquals(SignInService::class.java.name, shadowOf(app).nextStartedService.component?.className)
            wait { shadowOf(screen).peekNextStartedActivity() != null }
            return shadowOf(screen).nextStartedActivity.data!!
        }

        // The screen goes away meanwhile
        val page = start()
        Robolectric.buildActivity(SignInReturnActivity::class.java).create().get().let {
            assertTrue(it.isFinishing)
            assertEquals(Activity::class.java.name, shadowOf(it).nextStartedActivity.component?.className)
        }
        screen.finish()
        openAi.browse(page)
        wait { signIn.step == SignInStep.None }
        assertEquals(Activity::class.java.name, shadowOf(app).nextStartedActivity.component?.className)
        assertTrue(assistant.isReady)
        assertNull(signIn.problem)

        await { assistant.auth.signOut() }
        openAi.browse(start(), "code=other")
        wait { signIn.step == SignInStep.None }
        assertTrue(signIn.problem!!.details!!.startsWith("Token exchange: 400"))
        assertEquals(Activity::class.java.name, shadowOf(app).nextStartedActivity.component?.className)
        start()
        signIn.cancel(app)
        assertEquals(SignInStep.None, signIn.step)
        ReadingAssistant.use(null)
    }

    @Test
    fun `says why it couldn't sign in`() {
        val auth = auth()
        expect(ChatGptProblem.Cancelled) { auth.signIn("x") { openAi.browse(it, "error=access_denied") } }
        expect(ChatGptProblem.SignInFailed) { auth.signIn("x") { openAi.browse(it, "code=code") } }
        expect(ChatGptProblem.SignInFailed) { auth.signIn("x") { openAi.browse(it, "code=other&client_id=given") } }
        expect(ChatGptProblem.SignInFailed) {
            auth.signIn("x") {
                openAi.browse(it)
                openAi.nonce = "another"
            }
        }
        assertNull(store.saved)
        openAi.scope = "openid"
        await { auth.signIn("x") { openAi.browse(it) } }
        expect(ChatGptProblem.PlanNotEnabled) { auth.accessToken() }
    }

    @Test
    fun `renews the session only once`() {
        store.saved = ChatGptAccount("given", "person", null, null, "old", "refresh", now + 60_000, setOf(ChatGptAccount.PLAN_SCOPE))
        val auth = auth()
        val tokens = await { CoroutineScope(Dispatchers.IO).run { List(5) { async { auth.accessToken() } }.awaitAll() } }
        assertEquals(setOf("access-refreshed1"), tokens.toSet())

        now += 2 * 3_600_000
        openAi.refreshError = "server_is_tired"
        expect(ChatGptProblem.Unknown) { auth.accessToken() }
        assertTrue(auth.account!!.isSignedIn)
        openAi.refreshError = "invalid_grant"
        expect(ChatGptProblem.SignedOut) { auth.accessToken() }
        assertFalse(auth.account!!.isSignedIn)
    }

    @Test
    fun `an answer that ends early is a problem`() {
        store.saved = ChatGptAccount("given", "person", null, null, "token", "refresh", now + 3_600_000, setOf(ChatGptAccount.PLAN_SCOPE))
        val chatGpt = ReadingAssistant(auth(), Gemini(OkHttpClient(), MemoryKeyStore()), Settings.of(ApplicationProvider.getApplicationContext())).chatGpt
        openAi.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                if (request.url.encodedPath == "/v1/models") {
                    MockResponse(code = 429, body = """{"error":{"code":"subscription_sharing_usage_limit_exceeded"}}""")
                } else {
                    MockResponse(body = "data: {\"type\":\"response.output_text.delta\",\"delta\":\"Ho\"}\n\n")
                }
        }
        expect(ChatGptProblem.Offline) { chatGpt.ask("m", "i", "t", ByteArray(1)).toList() }
        expect(ChatGptProblem.UsageLimit) { chatGpt.models() }
    }
}
