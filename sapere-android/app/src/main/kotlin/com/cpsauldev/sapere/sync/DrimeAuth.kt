package com.cpsauldev.sapere.sync

import android.net.Uri
import androidx.core.net.toUri
import com.cpsauldev.sapere.BuildConfig
import com.cpsauldev.sapere.SignInServer
import com.cpsauldev.sapere.ai.ReturnPage
import com.cpsauldev.sapere.randomText
import com.cpsauldev.sapere.signInChallenge
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject

/** The same one that is in the settings of the app at https://app.drime.cloud/developers. */
private const val CALLBACK_PATH = "/callback"

/** Only for the folder of this app. */
private const val SCOPES = "files.write"

private const val CONNECTION_TRIES = 4
private const val CONNECTION_WAIT = 1000L

/** The person said no, or took too long. */
class SignInCancelledException : IOException("Cancelled")

/** What Drime gives when the person signs in. The [access] one only works for an hour. */
class DrimeSession(val access: String, val refresh: String)

/**
 * Signs in to Drime in the browser, so the app never sees the password.
 *
 * See https://docs.drime.cloud/oauth/authorization-flow
 */
class DrimeAuth(
    private val returnPage: ReturnPage,
    private val clientId: String = BuildConfig.DRIME_CLIENT_ID,
    val site: String = Drime.SITE,
) {
    /** Opens the browser, and waits until the person finishes. [onAnswer] is called when the browser has done its part. */
    suspend fun signIn(onAnswer: () -> Unit, openBrowser: (Uri) -> Unit): DrimeSession {
        val state = randomText()
        val verifier = randomText(64)
        return withContext(Dispatchers.IO) { SignInServer(returnPage, CALLBACK_PATH) }.use { server ->
            val page = "${site}oauth/authorize".toUri().buildUpon()
                .appendQueryParameter("client_id", clientId).appendQueryParameter("redirect_uri", server.address)
                .appendQueryParameter("response_type", "code").appendQueryParameter("scope", SCOPES)
                .appendQueryParameter("state", state).appendQueryParameter("code_challenge", signInChallenge(verifier))
                .appendQueryParameter("code_challenge_method", "S256").build()
            openBrowser(page)
            val answer = server.waitForAnswer(state) ?: throw SignInCancelledException()
            onAnswer()
            if (answer.getQueryParameter("error") == "access_denied") throw SignInCancelledException()
            val code = answer.getQueryParameter("code") ?: throw ServerException(400)
            withContext(Dispatchers.IO) {
                connecting {
                    ask("grant_type" to "authorization_code", "code" to code, "redirect_uri" to server.address, "code_verifier" to verifier)
                }
            }
        }
    }

    /** Android can take a moment to give the network back to an app that was behind the browser. */
    private fun <T> connecting(request: () -> T): T {
        repeat(CONNECTION_TRIES - 1) {
            try {
                return request()
            } catch (error: ServerException) {
                throw error
            } catch (_: IOException) {
                Thread.sleep(CONNECTION_WAIT)
            }
        }
        return request()
    }

    /** The previous ones don't work anymore after this. Throws a [ServerException] with 401 if the person has to sign in again. */
    fun refresh(token: String): DrimeSession = ask("grant_type" to "refresh_token", "refresh_token" to token)

    private fun ask(vararg fields: Pair<String, String>): DrimeSession = post("token", *fields) { code, json ->
        when {
            code == 200 -> try {
                DrimeSession(json.getString("access_token"), json.getString("refresh_token"))
            } catch (error: JSONException) {
                throw IOException("Unexpected answer", error)
            }
            json.optString("error") in setOf("invalid_grant", "invalid_client") -> throw ServerException(401)
            else -> throw ServerException(code)
        }
    }

    /** Tells Drime that this device doesn't need to come in anymore. */
    fun revoke(token: String) = post("revoke", "token" to token) { _, _ -> }

    private fun <T> post(action: String, vararg fields: Pair<String, String>, read: (Int, JSONObject) -> T): T {
        val body = FormBody.Builder().add("client_id", clientId).apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        val request = Request.Builder().url("${site}oauth/$action").header("Accept", "application/json").post(body).build()
        return Drime.client.newCall(request).execute().use {
            val json = try {
                JSONObject(it.body.string())
            } catch (_: JSONException) {
                JSONObject()
            }
            read(it.code, json)
        }
    }

    companion object {
        /** Without the identifier of this app at Drime, there's no way to sign in. */
        val isAvailable get() = BuildConfig.DRIME_CLIENT_ID.isNotEmpty()
    }
}
