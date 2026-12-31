package com.cpsauldev.sapere

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.time.LocalDate

const val TIP_PAGE = "https://ko-fi.com/cpsauldev"
const val STAR_PAGE = "https://github.com/Cpsauldev/sapere-android"

/** Days with a note or a book open before asking for a tip. */
private const val DAYS_OF_USE = 7
private const val MOST_ASKS = 2
private const val DAYS_BETWEEN_ASKS = 90

/**
 * Asks for a tip a couple of times, when the person has just finished something. A tip doesn't unlock anything.
 * The version for Google Play never asks, and R8 leaves the page out of it.
 */
object Tips {
    /** It isn't saved, so that it never appears when the app starts. */
    var isAsking by mutableStateOf(false)
        private set

    /** The page is shown as a QR code, to open it with a phone. */
    var showsCode by mutableStateOf(false)
        private set

    /** A note or a book was opened. */
    fun used(settings: Settings, today: Int = today()) {
        if (BuildConfig.PLAY || settings.lastUseDay == today) return
        settings.lastUseDay = today
        settings.useDays++
    }

    /** A note was closed, or a book was finished. */
    fun finished(settings: Settings, today: Int = today()) {
        if (BuildConfig.PLAY) return
        if (settings.hasOpenedTips || settings.useDays < DAYS_OF_USE || settings.tipAsks >= MOST_ASKS) return
        if (settings.tipAsks > 0 && today - settings.tipAskDay < DAYS_BETWEEN_ASKS) return
        settings.tipAsks++
        settings.tipAskDay = today
        isAsking = true
    }

    fun close() {
        isAsking = false
        showsCode = false
    }

    fun open(context: Context) {
        val settings = Settings.of(context)
        settings.hasOpenedTips = true
        // Electronic ink readers often don't have a browser, or paying in it is slow
        if (settings.isEink) {
            showsCode = true
            return
        }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, TIP_PAGE.toUri()))
        } catch (_: ActivityNotFoundException) {
            showsCode = true
        }
    }

    fun star(context: Context) {
        // Whoever has already helped isn't asked again
        Settings.of(context).hasOpenedTips = true
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, STAR_PAGE.toUri()))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, STAR_PAGE, Toast.LENGTH_LONG).show()
        }
    }

    /** Opens the page of the app in Google Play, where it can be rated. */
    fun rate(context: Context) {
        val page = "https://play.google.com/store/apps/details?id=${context.packageName}"
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, page.toUri()))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, page, Toast.LENGTH_LONG).show()
        }
    }

    private fun today() = LocalDate.now().toEpochDay().toInt()
}

@Composable
fun TipDialog() {
    if (BuildConfig.PLAY) return
    if (Tips.showsCode) TipWindow(R.string.tip) { Code() }
    if (!Tips.isAsking) return
    val context = LocalContext.current
    val height = LocalWindowInfo.current.containerDpSize.height
    if (Settings.of(context).isEink) {
        // With the code instead of the buttons, because another window would only be one more change of the screen
        TipWindow(R.string.tip_title, pictureHeight = if (height >= 720.dp) 116.dp else 0.dp) {
            Details()
            Code()
        }
        return
    }
    // A phone that is lying down
    val isLow = height < 480.dp
    TipWindow(R.string.tip_title, pictureHeight = if (isLow) 88.dp else 116.dp) {
        Details(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))
        val star = @Composable { modifier: Modifier ->
            FilledTonalButton(
                {
                    Tips.close()
                    Tips.star(context)
                },
                modifier,
            ) { Label(R.drawable.ic_star, R.string.star) }
        }
        val invite = @Composable { modifier: Modifier ->
            Button(
                {
                    Tips.close()
                    Tips.open(context)
                },
                modifier,
            ) { Label(R.drawable.ic_local_cafe, R.string.tip) }
        }
        if (isLow) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                star(Modifier.weight(1f).heightIn(min = 56.dp))
                invite(Modifier.weight(1f).heightIn(min = 56.dp))
            }
        } else {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                invite(Modifier.fillMaxWidth().heightIn(min = 56.dp))
                star(Modifier.fillMaxWidth().heightIn(min = 56.dp))
            }
        }
    }
}

/** What there is in [content], with a cross to close it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TipWindow(@StringRes title: Int, pictureHeight: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) =
    BasicAlertDialog(onDismissRequest = Tips::close) {
        Surface(shape = AlertDialogDefaults.shape, color = AlertDialogDefaults.containerColor) {
            Box {
                Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                    if (pictureHeight > 0.dp) {
                        Image(painterResource(R.drawable.cuadernito), contentDescription = null, Modifier.inGrays().height(pictureHeight))
                    }
                    // Without going under the cross
                    val space = if (pictureHeight > 0.dp) 0.dp else 32.dp
                    Text(
                        stringResource(title),
                        Modifier.padding(horizontal = space).semantics { heading() },
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    content()
                }
                IconButton(Tips::close, Modifier.align(Alignment.TopEnd).padding(8.dp).size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close))
                }
            }
        }
    }

@Composable
private fun Details(modifier: Modifier = Modifier) = Text(
    stringResource(R.string.tip_details),
    modifier.fillMaxWidth(),
    color = AlertDialogDefaults.textContentColor,
    // Without a last line of only one word
    style = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center, lineBreak = LineBreak.Heading),
)

@Composable
private fun RowScope.Label(@DrawableRes icon: Int, @StringRes text: Int) {
    Icon(painterResource(icon), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    Text(stringResource(text), Modifier.weight(1f, fill = false), textAlign = TextAlign.Center)
}

@Composable
private fun ColumnScope.Code() {
    // Black on white also in the dark theme, because not every camera reads it the other way around
    Image(painterResource(R.drawable.qr_tips), contentDescription = null, Modifier.weight(1f, fill = false))
    val style = MaterialTheme.typography.bodyMedium
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.scan_tip), textAlign = TextAlign.Center, style = style)
        Text(TIP_PAGE.removePrefix("https://"), textAlign = TextAlign.Center, style = style)
    }
}
