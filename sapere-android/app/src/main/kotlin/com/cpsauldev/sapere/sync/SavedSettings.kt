package com.cpsauldev.sapere.sync

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.vault.PasswordDialog
import java.io.IOException
import java.text.DateFormat
import org.json.JSONException
import org.json.JSONObject

/** Each device has its own file, because what is good for a phone may not be for a tablet. */
private const val SETTINGS = "settings:"

private val SETTINGS_PATH = Regex("""$SETTINGS[0-9a-f-]{36}""")

internal fun isSettingsPath(path: String) = SETTINGS_PATH.matches(path)

/** How the settings were on another device. */
class SavedSettings(val device: String, val savedAt: Long, val values: JSONObject)

/** Leaves the settings of this device on the server, if they've changed. */
internal suspend fun Round.saveSettings(settings: Settings) {
    val path = "$SETTINGS${settings.device}"
    val json = "${JSONObject().put("device", Build.MODEL.orEmpty()).put("values", settings.copy())}"
    // The date doesn't matter, so what they say takes its place
    val state = LocalFile(json.length.toLong(), json.hashCode().toLong())
    if (isThere(path) && synced[path]?.local == state) return
    withTemporary { file ->
        file.writeText(json)
        upload(path) { encrypt ->
            encrypt(file)
            LocalFile(0, System.currentTimeMillis())
        }
    }
    synced[path]?.let { synced[path] = Synced(state, it.version) }
}

/** The ones of every device except this one, the last ones first. */
internal fun Round.readSettings(own: String): List<SavedSettings> =
    remote.filterKeys { isSettingsPath(it) && it != "$SETTINGS$own" && isThere(it) }.mapNotNull { (path, file) ->
        withTemporary {
            try {
                fetch(path, file, it) ?: return@withTemporary null
                val json = JSONObject(it.readText())
                SavedSettings(json.getString("device"), file.modified, json.getJSONObject("values"))
            } catch (_: FileException) {
                null
            } catch (_: JSONException) {
                null
            }
        }
    }.sortedByDescending { it.savedAt }

/** Asks for the device whose settings the person wants here too. */
@Composable
fun RestoreSettingsDialog(find: suspend () -> List<SavedSettings>, settings: Settings, onClose: () -> Unit) {
    var saved by remember { mutableStateOf<List<SavedSettings>?>(null) }
    var hasFailed by remember { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    var chosen by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) {
        hasFailed = false
        try {
            saved = find()
        } catch (_: IOException) {
            hasFailed = true
        }
    }
    fun confirm() {
        if (hasFailed) {
            tries++
            return
        }
        saved?.getOrNull(chosen)?.let { settings.restore(it.values) }
        onClose()
    }
    PasswordDialog(
        title = R.string.restore_settings,
        confirm = if (hasFailed) R.string.retry else R.string.restore,
        isBusy = saved == null && !hasFailed,
        error = R.string.no_connection.takeIf { hasFailed },
        onConfirm = ::confirm,
        onDismiss = onClose,
        canConfirm = hasFailed || !saved.isNullOrEmpty(),
        canCancel = true,
    ) {
        val devices = saved ?: return@PasswordDialog
        if (devices.isEmpty()) Text(stringResource(R.string.restore_settings_none))
        val locale = LocalConfiguration.current.locales[0]
        val dates = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale) }
        Column(Modifier.selectableGroup()) {
            devices.forEachIndexed { index, device ->
                Row(
                    Modifier.fillMaxWidth().selectable(index == chosen, role = Role.RadioButton) { chosen = index }.padding(vertical = 8.dp),
                    Arrangement.spacedBy(12.dp),
                    Alignment.CenterVertically,
                ) {
                    RadioButton(index == chosen, onClick = null)
                    Column {
                        Text(device.device, style = MaterialTheme.typography.bodyLarge)
                        Text(dates.format(device.savedAt))
                    }
                }
            }
        }
    }
}
