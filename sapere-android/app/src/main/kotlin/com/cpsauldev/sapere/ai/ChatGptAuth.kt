package com.cpsauldev.sapere.ai

import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import com.cpsauldev.sapere.SignInServer
import com.cpsauldev.sapere.randomText
import com.cpsauldev.sapere.signInChallenge
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject

private const val TAG = "ChatGptAuth"

/** The name that the person sees when they're asked for permission. */
private const val APP_NAME = "Sapere"

/** The client ID to register the app the first time. */
private const val REGISTRATION_CLIENT_ID = "dynamic_agent_client"
private const val SCOPES = "openid profile email offline_access resource.invoke ${ChatGptAccount.PLAN_SCOPE}"
private const val CALLBACK_PATH = "/auth/callback"
private const val PREFERRED_PORT = 1455
private const val CONNECTION_TRIES = 4
private const val CONNECTION_WAIT = 1000L

private val UNUSABLE_TOKEN = setOf(
    "invalid_grant", "invalid_refresh_token", "token_expired", "refresh_token_expired", "refresh_token_invalidated",
    "refresh_token_reused",
)

/** Where OpenAI is. The tests have their own. */
class ChatGptServers(
    val api: String = "https://api.openai.com/v1",
    val authorize: String = "https://auth.openai.com/api/accounts/authorize",
    val token: String = "https://auth.openai.com/api/accounts/oauth/token",
    val discovery: String = "https://auth.openai.com/.well-known/openid-configuration",
)

/**
 * Lets people use their own ChatGPT plan, with the official "Sign in with
 * ChatGPT" for open source apps.
 *
 * See https://developers.openai.com/siwc/token-sharing-open-source/sign-in
 */
class ChatGptAuth(
    private val store: ChatGptAccountStore,
    /** What the browser shows at the end. */
    private val returnPage: ReturnPage,
    val servers: ChatGptServers = ChatGptServers(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        // Models can take a while to think before they answer
        .readTimeout(2, TimeUnit.MINUTES)
        .build()

    /** Null if nobody has ever signed in. */
    var account by mutableStateOf(store.load())
        private set

    private val refreshing = Mutex()

    private fun save(account: ChatGptAccount) {
        store.save(account)
        this.account = account
    }

    /**
     * Opens the browser for the person to sign in, and waits until they finish.
     *
     * With [askForPlan], they're asked for permission again, in case they had
     * said no to sharing their plan. [onAnswer] is called when the browser has
     * done its part, and the app only has to finish.
     */
    suspend fun signIn(
        installation: String,
        useAnotherAccount: Boolean = false,
        askForPlan: Boolean = false,
        onAnswer: () -> Unit = {},
        openBrowser: (Uri) -> Unit,
    ): ChatGptAccount {
        val previous = account.takeUnless { useAnotherAccount }
        val state = randomText()
        val nonce = randomText()
        val verifier = randomText(64)
        return try {
            withContext(Dispatchers.IO) { SignInServer(returnPage, CALLBACK_PATH, PREFERRED_PORT) }.use { server ->
                val redirect = server.address
                val page = servers.authorize.toUri().buildUpon().apply {
                    fun put(name: String, value: String?) {
                        if (value != null) appendQueryParameter(name, value)
                    }
                    put("client_id", previous?.clientId ?: REGISTRATION_CLIENT_ID)
                    put("agent_name_hint", APP_NAME.takeIf { previous == null })
                    put("ext_agent_host_id", installation)
                    put("id_token_hint", previous?.idToken)
                    put("login_hint", previous?.email)
                    put("response_type", "code")
                    put("redirect_uri", redirect)
                    put("scope", SCOPES)
                    put("resource", servers.api)
                    put("state", state)
                    put("nonce", nonce)
                    put("code_challenge_method", "S256")
                    put("code_challenge", signInChallenge(verifier))
                    put("prompt", "consent".takeIf { askForPlan && previous != null })
                }.build()
                val answer = coroutineScope {
                    // It's already listening, so nothing is lost if the browser is fast
                    openBrowser(page)
                    server.waitForAnswer(state) ?: throw ChatGptException(ChatGptProblem.Cancelled, "Timed out")
                }
                onAnswer()
                withContext(Dispatchers.IO) { finishSigningIn(answer, previous, redirect, verifier, nonce) }.also(::save)
            }
        } catch (error: ChatGptException) {
            Log.i(TAG, "Couldn't sign in: ${error.message}")
            throw error
        } catch (error: IOException) {
            // Not the error itself, because it can have the address
            Log.w(TAG, "Couldn't sign in: ${error.javaClass.simpleName}")
            throw ChatGptException(ChatGptProblem.Offline, error.javaClass.simpleName)
        }
    }

    private fun finishSigningIn(
        answer: Uri, previous: ChatGptAccount?, redirect: String, verifier: String, nonce: String,
    ): ChatGptAccount {
        val error = answer.getQueryParameter("error")
        if (error == "access_denied") throw ChatGptException(ChatGptProblem.Cancelled)
        if (error != null) failSigningIn(error)
        val code = answer.getQueryParameter("code") ?: failSigningIn("No code")

        val issued = answer.getQueryParameter("client_id")
        val clientId = if (previous != null) {
            if (issued != null && issued != previous.clientId) failSigningIn("Unexpected client ID")
            previous.clientId
        } else {
            issued?.takeIf { it != REGISTRATION_CLIENT_ID } ?: failSigningIn("No client ID")
        }

        val (status, json) = connecting {
            post(
                servers.token,
                "grant_type" to "authorization_code", "client_id" to clientId, "code" to code,
                "code_verifier" to verifier, "redirect_uri" to redirect, "resource" to servers.api,
            )
        }
        if (status != 200) failSigningIn("Token exchange: $status ${errorCode(json)}")
        return try {
            val keys = connecting { get(get(servers.discovery).getString("jwks_uri")) }
            val claims = readIdToken(json.getString("id_token"), keys, clientId, nonce, now())
            val subject = claims.getString("sub")
            if (previous != null && subject != previous.subject) failSigningIn("Unexpected account")
            withTokens(ChatGptAccount(clientId, subject, claims.text("email")), json)
        } catch (error: JSONException) {
            failSigningIn(error.javaClass.simpleName)
        } catch (error: IllegalArgumentException) {
            failSigningIn(error.message)
        } catch (error: GeneralSecurityException) {
            failSigningIn(error.javaClass.simpleName)
        }
    }

    /**
     * Android can take a moment to give the network back to an app that was
     * behind the browser. Without an answer there's nothing to lose by asking again.
     */
    private fun <T> connecting(request: () -> T): T {
        repeat(CONNECTION_TRIES - 1) {
            try {
                return request()
            } catch (error: IOException) {
                Log.i(TAG, "Trying again after ${error.javaClass.simpleName}")
                Thread.sleep(CONNECTION_WAIT)
            }
        }
        return request()
    }

    private fun failSigningIn(details: String?): Nothing = throw ChatGptException(ChatGptProblem.SignInFailed, details)

    /** Returns a token for the requests, renewing it if needed. */
    suspend fun accessToken(): String {
        // A refresh token can only be used once, so there can't be two renewals at the same time
        return refreshing.withLock {
            val account = account
            if (account == null || !account.isSignedIn) throw ChatGptException(ChatGptProblem.SignedOut)
            if (!account.canUsePlan) throw ChatGptException(ChatGptProblem.PlanNotEnabled)
            val current = if (account.needsRefresh(now())) {
                // The new token would be lost if this stopped in the middle
                withContext(NonCancellable) { refresh(account) }
            } else {
                account
            }
            current.accessToken ?: throw ChatGptException(ChatGptProblem.SignedOut)
        }
    }

    private suspend fun refresh(account: ChatGptAccount): ChatGptAccount {
        val token = account.refreshToken ?: throw ChatGptException(ChatGptProblem.SignedOut)
        val (status, json) = try {
            withContext(Dispatchers.IO) {
                post(
                    servers.token,
                    "grant_type" to "refresh_token", "client_id" to account.clientId, "refresh_token" to token,
                    "resource" to servers.api,
                )
            }
        } catch (error: IOException) {
            throw ChatGptException(ChatGptProblem.Offline, error.javaClass.simpleName)
        }
        // They may have signed out in the meantime
        if (this.account?.refreshToken != token) throw ChatGptException(ChatGptProblem.SignedOut)
        if (status == 200) {
            return try {
                withTokens(account, json).also(::save)
            } catch (error: JSONException) {
                throw ChatGptException(ChatGptProblem.Unknown, error.javaClass.simpleName)
            }
        }
        val code = errorCode(json)
        Log.w(TAG, "Couldn't renew the session: $status $code")
        if (code !in UNUSABLE_TOKEN) {
            throw ChatGptException(if (status >= 500) ChatGptProblem.Offline else ChatGptProblem.Unknown, code)
        }
        save(account.signedOut())
        throw ChatGptException(ChatGptProblem.SignedOut, code)
    }

    /** Signs out here and then at OpenAI. Returns false if OpenAI didn't confirm it. */
    suspend fun signOut(): Boolean {
        val account = account ?: return true
        save(account.signedOut())
        val token = account.refreshToken ?: return true
        return try {
            withContext(Dispatchers.IO) {
                val address = get(servers.discovery).getString("revocation_endpoint")
                post(address, "token" to token, "token_type_hint" to "refresh_token", "client_id" to account.clientId).first == 200
            }
        } catch (error: IOException) {
            Log.w(TAG, "Couldn't end the session: ${error.javaClass.simpleName}")
            false
        } catch (_: JSONException) {
            false
        }
    }

    private fun withTokens(previous: ChatGptAccount, json: JSONObject) = previous.copy(
        idToken = json.text("id_token") ?: previous.idToken,
        accessToken = json.getString("access_token"),
        refreshToken = json.text("refresh_token") ?: previous.refreshToken,
        expiresAt = now() + json.optLong("expires_in", 3600) * 1000,
        scopes = json.text("scope")?.split(' ')?.filter { it.isNotEmpty() }?.toSet() ?: previous.scopes,
    )

    private fun post(address: String, vararg fields: Pair<String, String>): Pair<Int, JSONObject> {
        val body = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        return http.newCall(Request.Builder().url(address).post(body).build()).execute().use {
            it.code to readJson(it.body.string())
        }
    }

    private fun get(address: String): JSONObject = http.newCall(Request.Builder().url(address).build()).execute().use {
        if (!it.isSuccessful) throw IOException("Status ${it.code}")
        readJson(it.body.string())
    }

    companion object {
        fun newInstallation() = "urn:uuid:${UUID.randomUUID()}"

    }
}

/** An error doesn't always come with JSON. */
internal fun readJson(text: String): JSONObject = try {
    JSONObject(text)
} catch (_: JSONException) {
    JSONObject()
}

internal fun errorCode(json: JSONObject): String? = when (val error = json.opt("error")) {
    is String -> error
    is JSONObject -> error.text("code")
    else -> null
}
