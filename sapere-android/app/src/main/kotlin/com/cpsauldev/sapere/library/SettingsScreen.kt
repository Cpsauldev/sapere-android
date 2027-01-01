package com.cpsauldev.sapere.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.format.Formatter
import android.provider.Settings.ACTION_APP_LOCALE_SETTINGS
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.cpsauldev.sapere.BuildConfig
import com.cpsauldev.sapere.Choice
import com.cpsauldev.sapere.CrashReports
import com.cpsauldev.sapere.Diagnostics
import com.cpsauldev.sapere.Eink
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.ScreenChoice
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.ThemeChoice
import com.cpsauldev.sapere.Tips
import com.cpsauldev.sapere.WebPage
import com.cpsauldev.sapere.XiaomiPen
import com.cpsauldev.sapere.ai.AssistantAccountSheet
import com.cpsauldev.sapere.ai.ReadingAssistant
import com.cpsauldev.sapere.ai.usedService
import com.cpsauldev.sapere.backup.BackupDialog
import com.cpsauldev.sapere.backup.Backups
import com.cpsauldev.sapere.backup.rememberRestoring
import com.cpsauldev.sapere.books.DictionariesSheet
import com.cpsauldev.sapere.books.VOICE_LANGUAGES
import com.cpsauldev.sapere.books.Voices
import com.cpsauldev.sapere.books.VoicesSheet
import com.cpsauldev.sapere.editor.ActionButton
import com.cpsauldev.sapere.editor.ColorPicker
import com.cpsauldev.sapere.isWide
import com.cpsauldev.sapere.shareFile
import com.cpsauldev.sapere.sync.Quota
import com.cpsauldev.sapere.sync.RestoreSettingsDialog
import com.cpsauldev.sapere.sync.SignInDialog
import com.cpsauldev.sapere.sync.SyncProblem
import com.cpsauldev.sapere.sync.SyncService
import com.cpsauldev.sapere.sync.SyncWorker
import com.cpsauldev.sapere.sync.Syncer
import com.cpsauldev.sapere.vault.LocalVaultPrompts
import com.cpsauldev.sapere.windowWidth
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.reflect.KMutableProperty0
import kotlinx.coroutines.launch

private val ACCENTS = listOf(0xFF6750A4, 0xFF1A73E8, 0xFF00796B, 0xFF2E7D32, 0xFFF9A825, 0xFFD84315, 0xFFC2185B).map { it.toInt() }

/** What the settings are about. */
private enum class Topic(@StringRes val label: Int, @StringRes val summary: Int, @DrawableRes val icon: Int) {
    Appearance(R.string.appearance, R.string.appearance_summary, R.drawable.ic_palette),
    Writing(R.string.writing, R.string.writing_summary, R.drawable.ic_stylus),
    Notes(R.string.notes, R.string.notes_summary, R.drawable.ic_edit_document),
    Reading(R.string.reading, R.string.reading_summary, R.drawable.ic_auto_stories),
    Cloud(R.string.cloud, R.string.cloud_summary, R.drawable.ic_cloud),
    Privacy(R.string.privacy, R.string.privacy_summary, R.drawable.ic_lock),
    About(R.string.about, R.string.about_summary, R.drawable.ic_info),
}

private val TOPICS_WIDTH = 280.dp
private val WIDE_TOPICS_WIDTH = 360.dp
/** From this width of the window, the topics can use more. */
private val WIDE_WINDOW = 840.dp
/** Longer lines are hard to follow to their switch. */
private val MAX_DETAILS_WIDTH = 720.dp

/** The topics, with the settings of one of them next to them, or in their place on a phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    // Null if the person hasn't chosen one yet
    var chosen by rememberSaveable { mutableStateOf<Topic?>(null) }
    val isWide = isWide()
    val alone = chosen.takeIf { !isWide }
    val shown = chosen ?: Topic.Appearance
    BackHandler(alone != null) { chosen = null }
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    if (alone == null) {
                        LocalSections.current()
                    } else {
                        Text(stringResource(alone.label), Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { if (alone != null) ActionButton(R.drawable.ic_arrow_back, R.string.back) { chosen = null } },
                actions = { if (alone == null) NoActions() },
                // Two lists can't share it
                scrollBehavior = scroll.takeIf { !isWide },
            )
        },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        val sides = Modifier
            .fillMaxSize()
            .padding(start = padding.calculateStartPadding(direction), end = padding.calculateEndPadding(direction))
            .padding(top = padding.calculateTopPadding())
        val bottom = padding.calculateBottomPadding() + 16.dp
        when {
            isWide -> Row(sides) {
                Topics(shown, bottom, Modifier.width(if (windowWidth() >= WIDE_WINDOW) WIDE_TOPICS_WIDTH else TOPICS_WIDTH)) { chosen = it }
                VerticalDivider(Modifier.padding(bottom = bottom))
                TopicSettings(shown, hasTitle = true, PaddingValues(24.dp, 0.dp, 16.dp, bottom))
            }
            alone != null -> Box(sides) { TopicSettings(alone, hasTitle = false, PaddingValues(16.dp, 0.dp, 16.dp, bottom)) }
            else -> Topics(null, bottom, sides) { chosen = it }
        }
    }
}

/** [current] is the one whose settings are next to them, if there's space for that. */
@Composable
private fun Topics(current: Topic?, bottom: Dp, modifier: Modifier, onChoose: (Topic) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = bottom).selectableGroup()) {
        for (topic in Topic.entries) {
            val isCurrent = topic == current
            val action = if (current == null) {
                Modifier.clickable { onChoose(topic) }
            } else {
                Modifier.selectable(isCurrent, role = Role.Tab) { onChoose(topic) }
            }
            Row(
                action.fillMaxWidth().padding(16.dp, 12.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterVertically,
            ) {
                val tint = if (isCurrent) colors.onSurface else colors.onSurfaceVariant
                Icon(painterResource(topic.icon), contentDescription = null, tint = tint)
                Column(Modifier.weight(1f), Arrangement.spacedBy(if (current == null) 0.dp else 8.dp)) {
                    Text(
                        stringResource(topic.label),
                        if (isCurrent) Modifier.underlined(colors.onSurface) else Modifier,
                        color = if (isCurrent || current == null) colors.onSurface else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(stringResource(topic.summary), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                if (current == null) Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TopicSettings(topic: Topic, hasTitle: Boolean, padding: PaddingValues) {
    val context = LocalContext.current
    val settings = Settings.of(context)
    // Each one starts at the top
    key(topic) {
        LazyColumn(
            Modifier.widthIn(max = MAX_DETAILS_WIDTH).fillMaxHeight(),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (hasTitle) {
                item {
                    Text(
                        stringResource(topic.label),
                        Modifier.padding(top = 12.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
            when (topic) {
                Topic.Appearance -> item { Appearance(settings, context) }
                Topic.Writing -> item { Writing(settings, context) }
                Topic.Notes -> item { Notes(settings) }
                Topic.Reading -> {
                    item { BookSettings(settings) }
                    item { Assistant() }
                }
                Topic.Cloud -> {
                    item { Sync(settings, context) }
                    item { BackupSettings() }
                }
                Topic.Privacy -> {
                    item { Protection() }
                    item { DiagnosticSettings(context) }
                }
                Topic.About -> item { About(context) }
            }
        }
    }
}

@Composable
private fun Appearance(settings: Settings, context: Context) = Group {
    choice(R.drawable.ic_dark_mode, R.string.theme, ThemeChoice.entries, settings::theme) { stringResource(it.label) }
    val detected = if (Eink.isDetected) R.string.eink_detected else R.string.eink_not_detected
    choice(R.drawable.ic_tablet, R.string.screen, ScreenChoice.entries, settings::screen, detected) { stringResource(it.label) }
    if (settings.isEink) toggle(R.drawable.ic_monochrome_photos, R.string.gray_colors, settings::prefersGray, R.string.gray_colors_details)
    if (!settings.prefersGray) row { ChoiceRow(it, R.drawable.ic_palette, stringResource(R.string.accent_color)) { Accents(settings) } }
    toggle(R.drawable.ic_text_fields, R.string.legible_font, settings::usesLegibleFont, R.string.legible_font_details)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        link(R.drawable.ic_language, R.string.language) {
            context.startActivity(Intent(ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
}

@Composable
private fun Writing(settings: Settings, context: Context) = Group {
    toggle(R.drawable.ic_draw, R.string.write_with_finger, settings.writesWithFinger, null, settings::chooseFinger)
    toggle(R.drawable.ic_stylus, R.string.detect_pen, settings.detectsPen, R.string.detect_pen_details, settings::choosePenDetection)
    toggle(R.drawable.ic_touch_app, R.string.show_finger_button, settings::showsFingerButton)
    if (XiaomiPen.isSupported(context)) {
        toggle(R.drawable.ic_gesture, R.string.pen_gestures, settings::usesPenGestures, R.string.pen_gestures_details)
    }
    toggle(R.drawable.ic_straighten, R.string.straighten_lines, settings::straightensLines, R.string.straighten_lines_details)
    toggle(R.drawable.ic_ink_eraser, R.string.erase_once, settings::erasesOnce, R.string.erase_once_details)
    if (settings.isEink) toggle(R.drawable.ic_ink_pen, R.string.fast_ink, settings::hasFastInk, R.string.fast_ink_details)
    if (settings.isEink && Eink.hasInkingMode) {
        toggle(R.drawable.ic_gesture, R.string.inking_mode, settings::usesInkingMode, R.string.inking_mode_details)
    }
    if (settings.isEink && Eink.canClean) {
        choice(R.drawable.ic_mop, R.string.pages_until_clean, listOf(1, 5, 10, 20), settings::pagesUntilClean, R.string.pages_until_clean_details) { "$it" }
    }
    choice(R.drawable.ic_palette, R.string.recent_color_count, listOf(5, 10), settings::recentColorCount) { "$it" }
    toggle(R.drawable.ic_mop, R.string.clear_whiteboard, settings::clearsWhiteboard, R.string.clear_whiteboard_details)
}

@Composable
private fun Notes(settings: Settings) = Group {
    toggle(R.drawable.ic_fullscreen, R.string.tools_in_full_screen, settings::showsToolbarInFullScreen)
    toggle(R.drawable.ic_tablet, R.string.fill_screen, settings::fillsScreen, R.string.fill_screen_details)
    toggle(R.drawable.ic_auto_stories, R.string.two_pages, settings::showsPairs, R.string.two_pages_details)
    toggle(R.drawable.ic_swipe, R.string.swipe_turns_pages, settings::swipeTurnsPages)
    toggle(R.drawable.ic_auto_stories, R.string.tap_turns_pages, settings::tapTurnsPages)
    toggle(R.drawable.ic_touch_app, R.string.double_tap_hides_bars, settings::doubleTapHidesBars)
    toggle(R.drawable.ic_invert_colors, R.string.dark_pages, settings::invertsPages)
    toggle(R.drawable.ic_edit, R.string.ask_name, settings::asksName)
    toggle(R.drawable.ic_numbers, R.string.export_page_numbers, settings::exportsPageNumbers)
}

@Composable
private fun BookSettings(settings: Settings) {
    val voices = Voices.of(LocalContext.current)
    var showsVoices by rememberSaveable { mutableStateOf(false) }
    var showsDictionaries by rememberSaveable { mutableStateOf(false) }
    val chosen = VOICE_LANGUAGES.mapNotNull { voices.voiceOf(it)?.second?.name }.joinToString()
    val details = chosen.ifEmpty { stringResource(R.string.voices_details) }
    Group(R.string.books) {
        // Electronic ink readers are too slow for them
        if (!settings.isEink) action(R.drawable.ic_headphones, R.string.voices, details) { showsVoices = true }
        action(R.drawable.ic_dictionary, R.string.dictionaries, R.string.dictionaries_details) { showsDictionaries = true }
    }
    if (showsVoices) VoicesSheet { showsVoices = false }
    if (showsDictionaries) DictionariesSheet { showsDictionaries = false }
}

@Composable
private fun Sync(settings: Settings, context: Context) {
    val syncer = Syncer.of(context)
    var signingIn by rememberSaveable { mutableStateOf<SyncService?>(null) }
    var restores by rememberSaveable { mutableStateOf(false) }
    val account = syncer.account
    val quota by produceState<Quota?>(null, account?.server, syncer.lastSync) {
        value = try {
            if (account == null) null else syncer.quota()
        } catch (_: IOException) {
            value
        }
    }
    val resources = LocalResources.current
    Group(R.string.sync) {
        if (account == null) {
            action(R.drawable.ic_cloud, R.string.sign_in, R.string.sync_details) { signingIn = SyncService.Nextcloud }
            if (syncer.hasDrime) {
                action(R.drawable.ic_cloud, R.string.sign_in_drime, R.string.sync_details) { signingIn = SyncService.Drime }
            }
            return@Group
        }
        row { shapes ->
            val server = account.server.toUri().host.orEmpty()
            Row(shapes, R.drawable.ic_cloud, account.user, server) {
                quota?.let {
                    val used = Formatter.formatShortFileSize(context, it.used)
                    val total = Formatter.formatShortFileSize(context, it.total)
                    LinearProgressIndicator({ it.used.toFloat() / it.total }, Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    Text(stringResource(R.string.quota, used, total))
                }
            }
        }
        if (!syncer.isReady) {
            action(R.drawable.ic_lock, R.string.encryption_password, R.string.encryption_password_needed) { signingIn = account.service }
        } else {
            action(
                R.drawable.ic_sync,
                R.string.sync_now,
                when {
                    syncer.isSyncing -> resources.getString(R.string.syncing)
                    syncer.problem != null -> resources.getString(syncer.problem!!.explanation(account.service))
                    syncer.hasWaitingBooks -> resources.getString(R.string.books_wait_wifi)
                    syncer.lastSync == 0L -> null
                    else -> resources.getString(R.string.synced_at, DateFormat.getTimeFormat(context).format(syncer.lastSync))
                },
            ) { syncer.requestAll() }
            toggle(R.drawable.ic_schedule, R.string.sync_in_background, settings.syncsInBackground, R.string.sync_in_background_details) {
                settings.syncsInBackground = it
                SyncWorker.setRegular(context, it)
            }
            action(R.drawable.ic_settings_backup_restore, R.string.restore_settings, R.string.restore_settings_details) { restores = true }
        }
        action(R.drawable.ic_logout, R.string.sign_out, R.string.sign_out_details) {
            SyncWorker.setRegular(context, false)
            syncer.signOut()
        }
    }
    signingIn?.let { SignInDialog(syncer, it) { signingIn = null } }
    if (restores) RestoreSettingsDialog(syncer::savedSettings, settings) { restores = false }
}

/** Only what it takes to start syncing. The rest is in the settings. */
@Composable
internal fun ConnectSync(syncer: Syncer) {
    var signingIn by rememberSaveable { mutableStateOf<SyncService?>(null) }
    val account = syncer.account
    Group {
        when {
            account == null -> {
                if (syncer.hasDrime) action(R.drawable.ic_cloud, R.string.sign_in_drime, null) { signingIn = SyncService.Drime }
                action(R.drawable.ic_cloud, R.string.sign_in, null) { signingIn = SyncService.Nextcloud }
            }
            !syncer.isReady -> action(R.drawable.ic_lock, R.string.encryption_password, R.string.encryption_password_needed) {
                signingIn = account.service
            }
            else -> row { Row(it, R.drawable.ic_check, account.user, account.server.toUri().host.orEmpty()) }
        }
    }
    signingIn?.let { SignInDialog(syncer, it) { signingIn = null } }
}

private fun SyncProblem.explanation(service: SyncService) = when (this) {
    SyncProblem.Offline -> R.string.no_connection
    SyncProblem.NotSecure -> R.string.server_not_secure
    SyncProblem.SignedOut -> if (service == SyncService.Drime) R.string.drime_signed_out else R.string.signed_out
    SyncProblem.WrongPassword -> R.string.encryption_password_needed
    SyncProblem.SomeFiles -> R.string.some_not_synced
}

@Composable
private fun BackupSettings() {
    val context = LocalContext.current
    val backups = Backups.of(context)
    var isChoosing by rememberSaveable { mutableStateOf(false) }
    val restore = rememberRestoring(backups)
    val place = backups.place
    val status = when {
        backups.isBackingUp -> stringResource(R.string.backing_up)
        backups.hasFailed -> stringResource(R.string.backup_failed)
        backups.lastBackup == 0L -> null
        else -> {
            val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
            stringResource(R.string.backed_up_at, DateUtils.formatDateTime(context, backups.lastBackup, flags))
        }
    }
    Group(R.string.backup) {
        if (place == null) {
            action(R.drawable.ic_cloud, R.string.backup_automatic, R.string.backup_details) { isChoosing = true }
        } else {
            action(R.drawable.ic_sync, R.string.backup_now, status) { if (!backups.isBackingUp) backups.request() }
            val icon = if (place.isEncrypted) R.drawable.ic_lock else R.drawable.ic_lock_open
            action(icon, R.string.backup_change, place.name) { isChoosing = true }
            action(R.drawable.ic_close, R.string.backup_stop, R.string.backup_stop_details, backups::stop)
        }
        action(R.drawable.ic_download, R.string.backup_restore, R.string.backup_restore_details, restore)
    }
    if (isChoosing) BackupDialog(backups) { isChoosing = false }
}

@Composable
private fun Protection() {
    val prompts = LocalVaultPrompts.current
    val scope = rememberCoroutineScope()
    val vault = prompts.vault
    LaunchedEffect(prompts) { prompts.findEnvelope() }
    val envelope = vault.envelope
    var usesFingerprint by remember(envelope?.id) { mutableStateOf(envelope != null && prompts.deviceKey.isFor(envelope)) }
    Group(R.string.protected_notes) {
        action(
            R.drawable.ic_lock,
            if (envelope == null) R.string.vault_password else R.string.change_password,
            R.string.protected_notes_details,
        ) {
            scope.launch {
                if (envelope == null) prompts.createPassword() else prompts.unlock(envelope)?.let { prompts.changePassword(it) }
                usesFingerprint = vault.envelope?.let(prompts.deviceKey::isFor) == true
            }
        }
        if (envelope != null && !prompts.deviceKey.isAvailable) {
            action(R.drawable.ic_pin, R.string.choose_pin, R.string.pin_details) {
                scope.launch {
                    // Without a PIN, entering the password asks for one already
                    val asksAlready = vault.keyFor(envelope) == null && !prompts.pin.isFor(envelope)
                    val key = prompts.unlock(envelope) ?: return@launch
                    if (!asksAlready) prompts.choosePin(key)
                }
            }
        }
        if (envelope != null && prompts.deviceKey.isAvailable) {
            toggle(R.drawable.ic_fingerprint, R.string.use_fingerprint, usesFingerprint, R.string.use_fingerprint_details) {
                scope.launch {
                    prompts.useFingerprint(it)
                    usesFingerprint = prompts.deviceKey.isFor(envelope)
                }
            }
        }
    }
}

@Composable
private fun Assistant() {
    val context = LocalContext.current
    val assistant = ReadingAssistant.of(context)
    val details = when {
        !assistant.isReady -> stringResource(R.string.reading_assistant_details)
        Settings.of(context).usesGemini -> usedService()
        else -> assistant.auth.account?.email
    }
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Group(R.string.reading_assistant) {
        action(R.drawable.ic_star_shine, R.string.ai_services, details) { isOpen = true }
    }
    if (isOpen) AssistantAccountSheet { isOpen = false }
}

@Composable
private fun DiagnosticSettings(context: Context) {
    val scope = rememberCoroutineScope()
    Group(R.string.diagnostics) {
        if (CrashReports.isAvailable) {
            toggle(R.drawable.ic_bug_report, R.string.send_crashes, Settings.of(context).sendsCrashes, R.string.send_crashes_details) {
                CrashReports.turn(context, it)
            }
        }
        action(R.drawable.ic_ios_share, R.string.share_diagnostics, R.string.share_diagnostics_details) {
            scope.launch {
                val report = withContext(Dispatchers.IO) { Diagnostics(context).report() }
                shareFile(context, "Sapere-diagnostics.txt", report)
            }
        }
    }
}

@Composable
private fun About(context: Context) {
    var showsLicenses by rememberSaveable { mutableStateOf(false) }
    if (showsLicenses) LicensesSheet { showsLicenses = false }
    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    Group {
        row { Row(it, R.drawable.ic_info, context.getString(R.string.app_name), context.getString(R.string.version, version)) }
        link(R.drawable.ic_draw, R.string.credits) {
            context.startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/Cpsauldev".toUri()))
        }
        if (BuildConfig.PLAY) {
            link(R.drawable.ic_star, R.string.rate) { Tips.rate(context) }
        } else {
            link(R.drawable.ic_local_cafe, R.string.tip) { Tips.open(context) }
            link(R.drawable.ic_star, R.string.star) { Tips.star(context) }
        }
        link(R.drawable.ic_code, R.string.based_on_saber) {
            context.startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/saber-notes/saber".toUri()))
        }
        link(R.drawable.ic_info, R.string.licenses) { showsLicenses = true }
        link(R.drawable.ic_lock, WebPage.Privacy.title) { WebPage.Privacy.open(context) }
        link(R.drawable.ic_info, WebPage.Legal.title) { WebPage.Legal.open(context) }
    }
}

/** What the licenses of Sapere and of what it includes ask to show. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LicensesSheet(onClose: () -> Unit) = ModalBottomSheet(onClose) {
    val assets = LocalContext.current.assets
    // One item for each paragraph, because the texts are long
    val paragraphs by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            listOf("third_party.txt", "gpl-3.0.txt").flatMap { name ->
                assets.open("licenses/$name").bufferedReader().use { it.readText() }.split(Regex("\\n\\s*\\n"))
            }
        }
    }
    LazyColumn(contentPadding = PaddingValues(24.dp, 0.dp, 24.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(paragraphs) { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Collects the rows of a group, because the shape of each one depends on how many there are. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal class GroupRows {
    val rows = mutableListOf<@Composable (ListItemShapes) -> Unit>()

    fun row(content: @Composable (ListItemShapes) -> Unit) {
        rows += content
    }

    fun toggle(
        @DrawableRes icon: Int, @StringRes label: Int, setting: KMutableProperty0<Boolean>, @StringRes details: Int? = null,
    ) = row { shapes -> Toggle(shapes, icon, label, setting.get(), details, setting::set) }

    fun toggle(
        @DrawableRes icon: Int, @StringRes label: Int, isOn: Boolean, @StringRes details: Int?, onChange: (Boolean) -> Unit,
    ) = row { shapes -> Toggle(shapes, icon, label, isOn, details, onChange) }

    @Composable
    private fun Toggle(
        shapes: ListItemShapes, icon: Int, label: Int, isOn: Boolean, details: Int?, onChange: (Boolean) -> Unit,
    ) {
        SegmentedListItem(
            checked = isOn,
            onCheckedChange = onChange,
            shapes = shapes,
            // The switch already says if it's on
            colors = ListItemDefaults.segmentedColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                selectedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                selectedContentColor = MaterialTheme.colorScheme.onSurface,
                selectedLeadingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                selectedSupportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            leadingContent = { Icon(painterResource(icon), contentDescription = null) },
            trailingContent = { Switch(isOn, onCheckedChange = null) },
            supportingContent = details?.let { { Text(stringResource(it)) } },
        ) { Text(stringResource(label)) }
    }

    fun <T> choice(
        @DrawableRes icon: Int,
        @StringRes label: Int,
        options: List<T>,
        setting: KMutableProperty0<T>,
        @StringRes details: Int? = null,
        name: @Composable (T) -> String,
    ) = row { shapes ->
        ChoiceRow(shapes, icon, stringResource(label), details?.let { stringResource(it) }) {
            Choice(options, setting.get(), setting::set) { Text(name(it)) }
        }
    }

    fun action(@DrawableRes icon: Int, @StringRes label: Int, @StringRes details: Int, onClick: () -> Unit) = row { shapes ->
        Action(shapes, icon, label, stringResource(details), onClick)
    }

    fun action(@DrawableRes icon: Int, @StringRes label: Int, details: String?, onClick: () -> Unit) = row { shapes ->
        Action(shapes, icon, label, details, onClick)
    }

    @Composable
    private fun Action(shapes: ListItemShapes, icon: Int, label: Int, details: String?, onClick: () -> Unit) =
        SegmentedListItem(
            onClick = onClick,
            shapes = shapes,
            colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            leadingContent = { Icon(painterResource(icon), contentDescription = null) },
            supportingContent = details?.let { { Text(it) } },
        ) { Text(stringResource(label)) }

    /** Something to know, with nothing to tap. */
    fun note(@DrawableRes icon: Int, @StringRes label: Int) = row { shapes ->
        SegmentedListItem(
            shapes = shapes,
            colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        ) { Text(stringResource(label)) }
    }

    fun link(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) = row { shapes ->
        SegmentedListItem(
            onClick = onClick,
            shapes = shapes,
            colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            leadingContent = { Icon(painterResource(icon), contentDescription = null) },
            trailingContent = { Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null) },
        ) { Text(stringResource(label)) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Row(
    shapes: ListItemShapes, @DrawableRes icon: Int, label: String, details: String? = null, content: @Composable () -> Unit = {},
) = SegmentedListItem(
    shapes = shapes,
    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    leadingContent = { Icon(painterResource(icon), contentDescription = null) },
    supportingContent = {
        Column {
            if (details != null) Text(details)
            content()
        }
    },
) { Text(label) }

/** What there is to choose from is below the icon too, so that it fits on a phone. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChoiceRow(
    shapes: ListItemShapes, @DrawableRes icon: Int, label: String, details: String? = null, choices: @Composable () -> Unit,
) = SegmentedListItem(
    shapes = shapes,
    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val color = MaterialTheme.colorScheme.onSurfaceVariant
            Icon(painterResource(icon), contentDescription = null, tint = color)
            Column {
                Text(label)
                if (details != null) Text(details, color = color, style = MaterialTheme.typography.bodyMedium)
            }
        }
        choices()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Group(@StringRes title: Int? = null, collect: GroupRows.() -> Unit) {
    val rows = GroupRows().apply(collect).rows
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        if (title != null) {
            Text(
                stringResource(title),
                Modifier.padding(16.dp, 8.dp),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall,
            )
        }
        rows.forEachIndexed { index, row -> row(ListItemDefaults.segmentedShapes(index, rows.size)) }
    }
}

@Composable
private fun Accents(settings: Settings) {
    var isPicking by remember { mutableStateOf(false) }
    val chosen = settings.accentColor
    val others = listOf(chosen).filter { it != 0 && it !in ACCENTS }
    FlowRow {
        val device = stringResource(R.string.device_colors)
        Accent(0, device, chosen == 0) { settings.accentColor = 0 }
        (ACCENTS + others).forEachIndexed { index, color ->
            Accent(color, stringResource(R.string.color, index + 1), color == chosen) { settings.accentColor = color }
        }
        ActionButton(R.drawable.ic_add, R.string.more_colors) { isPicking = true }
    }
    if (isPicking) {
        ColorPicker(if (chosen == 0) ACCENTS.first() else chosen, onDismiss = { isPicking = false }) {
            isPicking = false
            settings.accentColor = it
        }
    }
}

/** 0 is for the colors of the device. */
@Composable
private fun Accent(color: Int, label: String, isSelected: Boolean, onClick: () -> Unit) {
    val ring = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = label
                selected = isSelected
            }
            .border(3.dp, ring, CircleShape)
            .padding(8.dp)
            .background(if (color == 0) MaterialTheme.colorScheme.surfaceContainerHighest else Color(color), CircleShape),
        Alignment.Center,
    ) {
        if (color == 0) Icon(painterResource(R.drawable.ic_brightness_auto), contentDescription = null, Modifier.size(20.dp))
    }
}

private val ThemeChoice.label
    get() = when (this) {
        ThemeChoice.System -> R.string.theme_system
        ThemeChoice.Light -> R.string.theme_light
        ThemeChoice.Dark -> R.string.theme_dark
    }

private val ScreenChoice.label
    get() = when (this) {
        ScreenChoice.Automatic -> R.string.theme_system
        ScreenChoice.Eink -> R.string.screen_eink
        ScreenChoice.Normal -> R.string.screen_normal
    }

