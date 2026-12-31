package com.cpsauldev.sapere.books

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.cpsauldev.sapere.R

private const val CHANNEL = "speech"
private const val NOTIFICATION = 1
private const val PLAY = "play"
private const val PAUSE = "pause"
private const val NEXT = "next"
private const val PREVIOUS = "previous"
private const val STOP = "stop"

/** Lets a book be heard while the app isn't on the screen, with controls in the notification and in the headphones. */
class SpeechService : Service() {
    private lateinit var session: MediaSession
    private var cover: Pair<String, Bitmap?>? = null
    private val speaker by lazy { BookSpeaker.of(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        val channel = NotificationChannel(CHANNEL, getString(R.string.listen), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        session = MediaSession(this, "Sapere").apply {
            setCallback(
                object : MediaSession.Callback() {
                    override fun onPlay() = speaker.resume()
                    override fun onPause() = speaker.pause()
                    override fun onStop() = speaker.stop()
                    override fun onSkipToNext() = speaker.skip(isForward = true)
                    override fun onSkipToPrevious() = speaker.skip(isForward = false)
                },
            )
            isActive = true
        }
        speaker.onChange = ::update
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android asks for it each time that it's started
        show()
        when (intent?.action) {
            PLAY -> speaker.resume()
            PAUSE -> speaker.pause()
            NEXT -> speaker.skip(isForward = true)
            PREVIOUS -> speaker.skip(isForward = false)
            STOP -> speaker.stop()
        }
        if (speaker.bookId == null) end()
        return START_NOT_STICKY
    }

    private fun update() = if (speaker.bookId == null) end() else show()

    private fun end() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun show() {
        val book = speaker.book
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                )
                .setState(
                    if (speaker.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f,
                ).build(),
        )
        val title = speaker.chapter.ifEmpty { book?.title.orEmpty() }
        val details = if (speaker.chapter.isEmpty()) book?.author.orEmpty() else book?.title.orEmpty()
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, details)
                .putBitmap(MediaMetadata.METADATA_KEY_ART, book?.let(::coverOf)).build(),
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_headphones)
            .setContentTitle(title).setContentText(details).setLargeIcon(book?.let(::coverOf))
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(speaker.isPlaying)
            .setDeleteIntent(action(STOP))
            .addAction(button(R.drawable.ic_fast_rewind, R.string.previous_sentence, PREVIOUS))
            .addAction(
                if (speaker.isPlaying) button(R.drawable.ic_pause, R.string.pause, PAUSE)
                else button(R.drawable.ic_play_arrow, R.string.play, PLAY),
            )
            .addAction(button(R.drawable.ic_fast_forward, R.string.next_sentence, NEXT))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
        if (book != null) {
            val open = ReaderActivity.intent(this, book).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            notification.setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION, notification.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION, notification.build())
        }
    }

    private fun coverOf(book: Book): Bitmap? {
        cover?.let { (id, picture) -> if (id == book.id) return picture }
        // It's small
        val picture = BitmapFactory.decodeFile(BookStore.of(this).cover(book).path)
        cover = book.id to picture
        return picture
    }

    private fun action(name: String): PendingIntent =
        PendingIntent.getService(this, 0, Intent(this, SpeechService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)

    private fun button(icon: Int, label: Int, name: String) =
        Notification.Action.Builder(Icon.createWithResource(this, icon), getString(label), action(name)).build()

    /** The person has closed the app. It only goes on if it's being heard. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!speaker.isPlaying) speaker.stop()
    }

    override fun onDestroy() {
        isRunning = false
        speaker.onChange = {}
        if (speaker.bookId != null) speaker.stop()
        session.release()
        super.onDestroy()
    }

    companion object {
        private var isRunning = false

        /** While the app is on the screen, or from its notification. */
        fun start(context: Context) {
            if (isRunning) return
            try {
                context.startForegroundService(Intent(context, SpeechService::class.java))
            } catch (error: IllegalStateException) {
                // Android doesn't let it start now. The book is heard until the app closes.
                Log.w("SpeechService", "Couldn't start", error)
            }
        }
    }
}
