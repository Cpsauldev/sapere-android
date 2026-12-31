package com.cpsauldev.sapere.ai

import android.content.Context
import androidx.annotation.StringRes
import com.cpsauldev.sapere.R
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class ChatGptProblem(@StringRes val explanation: Int) {
    /** The person closed the browser or didn't accept. */
    Cancelled(R.string.chatgpt_sign_in_failed),
    SignInFailed(R.string.chatgpt_sign_in_failed),

    /** Nobody is signed in, or the session has ended. */
    SignedOut(R.string.chatgpt_signed_out),

    /** The person is signed in, but didn't let the app use their plan. */
    PlanNotEnabled(R.string.chatgpt_plan_not_enabled),

    /** The plan, workspace, or region can't be used by other apps. */
    NotEligible(R.string.chatgpt_not_eligible),

    /** The limit of the plan, or the one that the person set for this app. */
    UsageLimit(R.string.chatgpt_usage_limit),

    /** OpenAI couldn't be reached. */
    Offline(R.string.chatgpt_offline),
    Unknown(R.string.chatgpt_unknown_problem),
}

/** The [details] are technical, and never have anything secret. */
class ChatGptException(val problem: ChatGptProblem, val details: String? = null) :
    AiException(problem.explanation, "$problem $details")

/** What "Sign in with ChatGPT" gives. The tokens must never be logged. */
data class ChatGptAccount(
    /** The one that OpenAI gave to this installation. It's kept after signing out, to not register it twice. */
    val clientId: String,
    val subject: String,
    val email: String? = null,
    val idToken: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    /** In milliseconds. */
    val expiresAt: Long = 0,
    val scopes: Set<String> = emptySet(),
) {
    val isSignedIn get() = refreshToken != null || accessToken != null

    /** Whether the person let the app use their plan. */
    val canUsePlan get() = isSignedIn && PLAN_SCOPE in scopes

    fun needsRefresh(now: Long) = accessToken == null || now >= expiresAt - 2 * 60_000

    fun signedOut() = ChatGptAccount(clientId, subject, email)

    override fun toString() = "ChatGptAccount(isSignedIn=$isSignedIn)"

    fun toJson(): JSONObject = JSONObject()
        .put("client_id", clientId).put("subject", subject).put("email", email).put("id_token", idToken)
        .put("access_token", accessToken).put("refresh_token", refreshToken).put("expires_at", expiresAt)
        .put("scopes", JSONArray(scopes))

    companion object {
        const val PLAN_SCOPE = "chatgpt.tokens.use.direct"

        fun read(json: JSONObject): ChatGptAccount {
            val scopes = json.getJSONArray("scopes")
            return ChatGptAccount(
                json.getString("client_id"),
                json.getString("subject"),
                json.text("email"),
                json.text("id_token"),
                json.text("access_token"),
                json.text("refresh_token"),
                json.optLong("expires_at"),
                List(scopes.length(), scopes::getString).toSet(),
            )
        }
    }
}

/** Unlike `optString`, null if it isn't there. */
internal fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).ifEmpty { null }

interface ChatGptAccountStore {
    fun load(): ChatGptAccount?
    fun save(account: ChatGptAccount)
}

class DeviceChatGptAccountStore(context: Context) : ChatGptAccountStore {
    private val secret = DeviceSecret(context, "chatgpt", "account")

    override fun load(): ChatGptAccount? = try {
        secret.load()?.let { ChatGptAccount.read(JSONObject(it)) }
    } catch (_: JSONException) {
        null
    }

    override fun save(account: ChatGptAccount) = secret.save(account.toJson().toString())
}
