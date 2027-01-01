package com.cpsauldev.sapere.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.assetsOf
import com.cpsauldev.sapere.core.NoteFonts
import com.cpsauldev.sapere.core.PAPER
import com.cpsauldev.sapere.core.PagePainter
import com.cpsauldev.sapere.invertsPages
import com.cpsauldev.sapere.isGray
import com.cpsauldev.sapere.noteFonts
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Enough for the width of a phone. */
private const val PICTURE_WIDTH = 1080

/** The whiteboard between the other sections. A finger can't draw on it, because there it goes to the next section. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhiteboardScreen(library: LibraryViewModel, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fonts = noteFonts()
    val invert = invertsPages()
    val isGray = isGray()
    val board = library.store.whiteboard
    // It may also change when the notes do, for example if it arrives from another device
    val version = remember(library.contents) { board.lastModified() }
    val key = "${board.path} $version $invert $isGray"
    val picture by produceState(library.thumbnails[key]?.image, key) {
        value = library.thumbnails[key]?.image ?: withContext(Dispatchers.Default) {
            picture(library.store, fonts, invert, isGray)?.also { library.thumbnails.put(key, Thumbnail(it, cover = null)) }
        }
    }
    Scaffold(topBar = { TopAppBar({ LocalSections.current() }, actions = { NoActions() }) }) { padding ->
        Box(
            Modifier
                .padding(padding)
                .padding(16.dp, 8.dp, 16.dp, 16.dp)
                .fillMaxSize()
                .clip(MaterialTheme.shapes.small)
                .border(1.dp, colors.outlineVariant, MaterialTheme.shapes.small)
                .clickable(role = Role.Button, onClick = onOpen)
                .background(Color(PagePainter.inverted(PAPER, invert))),
        ) {
            picture?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter) }
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
                    // The drawing may also be there
                    .background(colors.surfaceContainerHigh, CircleShape)
                    .padding(16.dp, 10.dp),
                Arrangement.spacedBy(8.dp),
                Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_draw), contentDescription = null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                Text(stringResource(R.string.tap_to_draw), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Null if there isn't one yet, or if it can't be read. */
private fun picture(store: NoteStore, fonts: NoteFonts, invert: Boolean, isGray: Boolean): ImageBitmap? = try {
    val board = store.whiteboard
    if (!board.exists()) null else store.open(board).use { note ->
        store.assetsOf(note) { board }.use { assets ->
            PagePainter(assets, fonts, invert, isGray = isGray).picture(note.page(0), PICTURE_WIDTH, 3 * PICTURE_WIDTH).asImageBitmap()
        }
    }
} catch (_: IOException) {
    null
}
