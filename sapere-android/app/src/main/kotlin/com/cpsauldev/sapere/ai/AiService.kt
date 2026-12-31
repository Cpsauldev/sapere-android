package com.cpsauldev.sapere.ai

import android.content.Context
import android.util.Base64
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.cpsauldev.sapere.vault.KeystoreCipher
import java.io.IOException
import kotlinx.coroutines.flow.Flow

class AiModel(val id: String, val name: String)

/** Someone that answers questions about pictures. */
interface AiService {
    /** The first one is the recommended one. */
    suspend fun models(): List<AiModel>

    /** Asks about a [text] and a [picture] in PNG. The answer arrives in pieces, and is complete if there are no errors. */
    fun ask(model: String, instructions: String, text: String, picture: ByteArray): Flow<String>
}

/** The [explanation] is for the person. The [details] are for the logs, and never have tokens or keys. */
open class AiException(@StringRes val explanation: Int, details: String?) : IOException(details)

/** A text that is saved encrypted with a key that never leaves the device. */
class DeviceSecret(context: Context, private val file: String, private val name: String) {
    private val saved = context.getSharedPreferences(file, Context.MODE_PRIVATE)
    private val cipher by lazy { KeystoreCipher(file) }

    fun load(): String? =
        saved.getString(name, null)?.let { cipher.decrypt(Base64.decode(it, Base64.NO_WRAP)) }?.let { String(it) }

    fun save(text: String?) = saved.edit {
        if (text == null) {
            remove(name)
        } else {
            putString(name, Base64.encodeToString(cipher.encrypt(text.toByteArray()), Base64.NO_WRAP))
        }
    }
}
