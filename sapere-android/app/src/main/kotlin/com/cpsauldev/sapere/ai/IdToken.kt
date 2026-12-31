package com.cpsauldev.sapere.ai

import java.math.BigInteger
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

private const val ISSUER = "https://auth.openai.com"

/**
 * Checks that OpenAI signed an ID token for this app, and returns what it says.
 *
 * [keys] are the public ones of OpenAI. Throws an IllegalArgumentException if
 * the token isn't valid.
 */
internal fun readIdToken(token: String, keys: JSONObject, clientId: String, nonce: String, now: Long): JSONObject {
    val parts = token.split('.')
    require(parts.size == 3) { "Malformed ID token" }
    val header = JSONObject(String(decode(parts[0])))
    require(header.optString("alg") == "RS256") { "Unsupported algorithm" }

    val key = keys.getJSONArray("keys").objects().find {
        it.optString("kty") == "RSA" && it.optString("kid") == header.optString("kid")
    }
    requireNotNull(key) { "Unknown signing key" }
    val spec = RSAPublicKeySpec(BigInteger(1, decode(key.getString("n"))), BigInteger(1, decode(key.getString("e"))))
    val isSigned = Signature.getInstance("SHA256withRSA").run {
        initVerify(KeyFactory.getInstance("RSA").generatePublic(spec))
        update("${parts[0]}.${parts[1]}".toByteArray())
        verify(decode(parts[2]))
    }
    require(isSigned) { "Invalid signature" }

    val claims = JSONObject(String(decode(parts[1])))
    require(claims.optString("iss") == ISSUER) { "Wrong issuer" }
    val audience = claims.opt("aud")
    val isForThisApp = if (audience is JSONArray) {
        List(audience.length(), audience::getString).contains(clientId)
    } else {
        audience == clientId
    }
    require(isForThisApp) { "Wrong audience" }
    require(claims.optString("nonce") == nonce) { "Wrong nonce" }
    // The clock of the device can be slightly off
    require(now <= claims.getLong("exp") * 1000 + 5 * 60_000) { "Expired ID token" }
    require(claims.text("sub") != null) { "No subject" }
    return claims
}

private fun decode(text: String): ByteArray = Base64.getUrlDecoder().decode(text)

internal fun JSONArray.objects(): List<JSONObject> = List(length(), ::getJSONObject)
