package com.cpsauldev.sapere.sync

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.core.content.edit
import com.cpsauldev.sapere.vault.KeystoreCipher
import org.json.JSONException
import org.json.JSONObject

enum class SyncService { Nextcloud, Drime }

/** Where to sync, and how to read what is there. */
data class Account(
    val server: String,
    val name: String,
    /** The one that Nextcloud gives to this app, which isn't the one of the person. With Drime, it changes every hour. */
    val password: String,
    /** The name to show, because the other one can be an email address. */
    val user: String = "",
    /** Null until the person enters the password that encrypts the files. */
    val encryptionPassword: String? = null,
    /** The last contents of the file with the key, to write it again if it's lost. */
    val config: String = "",
    val configVersion: String = "",
    val service: SyncService = SyncService.Nextcloud,
    /** What Drime asks for to give another [password]. */
    val refreshToken: String = "",
    /** The same as [config] for the books, if they're in another folder. */
    val booksConfig: String = "",
    val booksConfigVersion: String = "",
) {
    /** Whether it's still the same place, although the passwords have changed. */
    fun isSame(other: Account?) = other != null && other.service == service && other.server == server && other.name == name
}

interface AccountStore {
    fun load(): Account?
    fun save(account: Account?)
}

/** Keeps the account encrypted with a key that never leaves the device. */
class DeviceAccountStore(context: Context) : AccountStore {
    private val saved: SharedPreferences = context.getSharedPreferences("account", Context.MODE_PRIVATE)
    private val cipher = KeystoreCipher("account")

    /** Null also in a backup that was restored on another device. */
    override fun load(): Account? = try {
        val encrypted = Base64.decode(saved.getString("account", null) ?: return null, Base64.NO_WRAP)
        cipher.decrypt(encrypted)?.let { read(JSONObject(String(it))) }
    } catch (_: JSONException) {
        null
    }

    override fun save(account: Account?) {
        if (account == null) return saved.edit { clear() }
        val encrypted = cipher.encrypt(write(account).toString().toByteArray())
        // Before it's used, because Drime only gives each one once
        saved.edit(commit = true) { putString("account", Base64.encodeToString(encrypted, Base64.NO_WRAP)) }
    }

    private fun write(account: Account) = JSONObject()
        .put("server", account.server)
        .put("name", account.name)
        .put("password", account.password)
        .put("user", account.user)
        .put("encryptionPassword", account.encryptionPassword)
        .put("config", account.config)
        .put("configVersion", account.configVersion)
        .put("service", account.service.name)
        .put("refreshToken", account.refreshToken)
        .put("booksConfig", account.booksConfig)
        .put("booksConfigVersion", account.booksConfigVersion)

    private fun read(json: JSONObject) = Account(
        json.getString("server"),
        json.getString("name"),
        json.getString("password"),
        json.optString("user"),
        json.optString("encryptionPassword").ifEmpty { null },
        json.optString("config"),
        json.optString("configVersion"),
        SyncService.entries.find { it.name == json.optString("service") } ?: SyncService.Nextcloud,
        json.optString("refreshToken"),
        json.optString("booksConfig"),
        json.optString("booksConfigVersion"),
    )
}
