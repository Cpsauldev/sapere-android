package com.cpsauldev.sapere.books

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.RectF
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.cpsauldev.sapere.LocalXiaomiPen
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.SapereTheme
import com.cpsauldev.sapere.XiaomiPen
import com.cpsauldev.sapere.core.BookLink
import com.cpsauldev.sapere.isDarkTheme
import com.cpsauldev.sapere.sync.SyncWorker
import com.cpsauldev.sapere.sync.Syncer
import kotlinx.coroutines.launch

private const val BOOK = "book"

// Where a link goes
private const val PLACE = "place"
private const val AREA = "area"

/** An open book. It's apart from the main activity because Readium shows EPUBs in a fragment. */
class ReaderActivity : FragmentActivity() {
    private val reader: ReaderViewModel by viewModels {
        val visit = intent.getStringExtra(PLACE)?.let { place ->
            Visit(place, intent.getFloatArrayExtra(AREA)?.let { RectF(it[0], it[1], it[2], it[3]) })
        }
        ReaderViewModel.Factory(application, intent.getStringExtra(BOOK).orEmpty(), visit)
    }

    private val pen by lazy { XiaomiPen(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        // The fragment can't be restored without the book, and the place in the book is always saved
        super.onCreate(null)
        setContent {
            val isDark = isDarkTheme()
            LaunchedEffect(isDark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark }
                enableEdgeToEdge(style, style)
            }
            SapereTheme {
                CompositionLocalProvider(LocalXiaomiPen provides pen) {
                    ReaderScreen(reader, onClose = {
                        reader.leave()
                        finish()
                    })
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        NoteStore.of(this).vault.appShown()
        // The person may have read on another device
        Syncer.of(this).request(0)
    }

    override fun onStop() {
        super.onStop()
        NoteStore.of(this).vault.appHidden()
        reader.savePlace()
        if (Syncer.of(this).isBusy) SyncWorker.finish(this)
    }

    /** For the pen, and for the buttons of many electronic ink readers. Lint mistakes it for a method of AndroidX. */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (pen.use(event)) return true
        val isForward = when (event.keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN -> true
            KeyEvent.KEYCODE_PAGE_UP -> false
            else -> return super.dispatchKeyEvent(event)
        }
        if (!reader.canTurn) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) lifecycleScope.launch { reader.turn(isForward) }
        return true
    }

    companion object {
        fun intent(context: Context, book: Book): Intent = Intent(context, ReaderActivity::class.java).putExtra(BOOK, book.id)

        fun open(context: Context, book: Book) = context.startActivity(intent(context, book))

        /** Opens a book where the link of a note says, over that note. */
        fun visit(context: Context, book: Book, link: BookLink) = context.startActivity(
            intent(context, book).putExtra(PLACE, link.place)
                .putExtra(AREA, link.area?.run { floatArrayOf(left, top, right, bottom) }),
        )
    }
}
