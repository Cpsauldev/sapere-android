package com.cpsauldev.sapere

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.ai.AiUses
import com.cpsauldev.sapere.ai.ConnectRows
import com.cpsauldev.sapere.ai.ReadingAssistant
import com.cpsauldev.sapere.library.ConnectSync
import com.cpsauldev.sapere.library.Group
import com.cpsauldev.sapere.sync.Syncer
import kotlinx.coroutines.launch

enum class WelcomeStep { Hello, Pages, Writing, Ai, Backup, Crashes }

/** What the person hasn't seen yet. Whoever already had the app doesn't need the basics. */
fun welcomeSteps(
    settings: Settings,
    isUpdate: Boolean,
    isAiReady: () -> Boolean,
    canSendCrashes: Boolean = CrashReports.isAvailable,
) = buildList {
    val isNew = !settings.hasSeenWelcome && !isUpdate
    if (isNew) addAll(listOf(WelcomeStep.Hello, WelcomeStep.Pages, WelcomeStep.Writing))
    if (!settings.hasSeenAi && !isAiReady()) add(WelcomeStep.Ai)
    if (isNew) add(WelcomeStep.Backup)
    if (!settings.hasDecidedCrashes && canSendCrashes) add(WelcomeStep.Crashes)
}

/** Whether this version was installed over another one. */
fun Context.isUpdated() = packageManager.getPackageInfo(packageName, 0).run { firstInstallTime != lastUpdateTime }

/** Shows the app to whoever opens it for the first time. The last step can be a question, so none can be skipped by accident. */
@Composable
fun Welcome(steps: List<WelcomeStep>, onDone: () -> Unit) {
    val context = LocalContext.current
    val settings = Settings.of(context)
    val pager = rememberPagerState { steps.size }
    val scope = rememberCoroutineScope()
    fun go(page: Int) {
        // Each frame of an animation leaves a trace on electronic ink
        scope.launch { if (settings.isEink) pager.scrollToPage(page) else pager.animateScrollToPage(page) }
    }

    fun finish() {
        settings.hasSeenWelcome = true
        settings.hasSeenAi = true
        onDone()
    }

    fun decide(sends: Boolean) {
        CrashReports.turn(context, sends)
        finish()
    }

    BackHandler(pager.currentPage > 0) { go(pager.currentPage - 1) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalPager(pager, Modifier.weight(1f), userScrollEnabled = !settings.isEink) { Step(steps[it], settings) }
            if (steps[pager.currentPage] == WelcomeStep.Hello) Terms()
            if (steps.size > 1) Dots(steps.size, pager.currentPage)
            Row(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(24.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                val big = Modifier.weight(1f).heightIn(min = 56.dp)
                val page = pager.currentPage
                when {
                    // Both are equal, because it's the person's choice
                    steps[page] == WelcomeStep.Crashes -> {
                        FilledTonalButton({ decide(false) }, big) { Text(stringResource(R.string.dont_send), textAlign = TextAlign.Center) }
                        FilledTonalButton({ decide(true) }, big) { Text(stringResource(R.string.send), textAlign = TextAlign.Center) }
                    }
                    else -> {
                        if (page > 0) TextButton({ go(page - 1) }, big) { Text(stringResource(R.string.back)) }
                        val isLast = page == steps.lastIndex
                        Button({ if (isLast) finish() else go(page + 1) }, big) {
                            Text(stringResource(if (isLast) R.string.start else R.string.next))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Step(step: WelcomeStep, settings: Settings) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).widthIn(max = 560.dp).fillMaxWidth().padding(24.dp),
        Arrangement.spacedBy(24.dp),
        Alignment.CenterHorizontally,
    ) {
        when (step) {
            WelcomeStep.Hello -> {
                Picture(R.drawable.ic_launcher_foreground, colorResource(R.color.ic_launcher_background), Color.Unspecified, 200, 200)
                Title(R.string.welcome)
                Details(R.string.welcome_details)
            }
            WelcomeStep.Pages -> {
                Picture(R.drawable.ic_auto_stories)
                Title(R.string.welcome_pages)
                Group {
                    toggle(R.drawable.ic_swipe, R.string.swipe_turns_pages, settings::swipeTurnsPages)
                    toggle(R.drawable.ic_auto_stories, R.string.tap_turns_pages, settings::tapTurnsPages)
                    toggle(R.drawable.ic_touch_app, R.string.double_tap_hides_bars, settings::doubleTapHidesBars)
                }
                Details(R.string.change_later)
            }
            WelcomeStep.Writing -> {
                Picture(R.drawable.ic_stylus)
                Title(R.string.welcome_writing)
                Group {
                    toggle(R.drawable.ic_draw, R.string.write_with_finger, settings.writesWithFinger, null, settings::chooseFinger)
                    toggle(R.drawable.ic_stylus, R.string.detect_pen, settings.detectsPen, R.string.detect_pen_details, settings::choosePenDetection)
                }
                Details(R.string.change_later)
            }
            WelcomeStep.Ai -> {
                Picture(R.drawable.ic_star_shine)
                Title(R.string.welcome_ai)
                AiUses()
                ConnectRows(ReadingAssistant.of(LocalContext.current))
                Details(R.string.ai_optional)
            }
            WelcomeStep.Backup -> {
                val context = LocalContext.current
                Picture(R.drawable.ic_cloud)
                Title(R.string.welcome_backup)
                Group {
                    note(R.drawable.ic_sync, R.string.backup_on_all_devices)
                    note(R.drawable.ic_lock, R.string.backup_is_encrypted)
                }
                ConnectSync(Syncer.of(context))
                Details(R.string.sync_optional)
                TextButton({ WebPage.Privacy.open(context) }) { Text(stringResource(WebPage.Privacy.title)) }
            }
            WelcomeStep.Crashes -> {
                Picture(R.drawable.ic_bug_report)
                Title(R.string.crashes_question)
                Details(R.string.send_crashes_details)
                Details(R.string.change_later)
            }
        }
    }
}

/** Going on is enough to accept them, without a box to check. */
@Composable
private fun Terms() {
    val context = LocalContext.current
    val style = SpanStyle(MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
    val text = AnnotatedString.fromHtml(stringResource(R.string.welcome_terms), TextLinkStyles(style)) { link ->
        (if ((link as LinkAnnotation.Url).url == "legal") WebPage.Legal else WebPage.Privacy).open(context)
    }
    Text(
        text,
        Modifier.widthIn(max = 560.dp).padding(24.dp, 0.dp, 24.dp, 20.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Picture(
    @DrawableRes icon: Int,
    color: Color = MaterialTheme.colorScheme.primaryContainer,
    tint: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    size: Int = 128,
    iconSize: Int = 56,
) = Box(Modifier.inGrays().size(size.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(color), Alignment.Center) {
    Icon(painterResource(icon), contentDescription = null, Modifier.size(iconSize.dp), tint)
}

@Composable
private fun Title(@StringRes text: Int) = Text(
    stringResource(text),
    Modifier.semantics { heading() },
    textAlign = TextAlign.Center,
    style = MaterialTheme.typography.headlineMedium,
)

@Composable
private fun Details(@StringRes text: Int) = Text(
    stringResource(text),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    style = MaterialTheme.typography.bodyLarge,
)

@Composable
private fun Dots(count: Int, selected: Int) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    repeat(count) {
        val color = if (it == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        Box(Modifier.size(if (it == selected) 24.dp else 8.dp, 8.dp).background(color, CircleShape))
    }
}
