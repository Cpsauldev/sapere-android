package com.cpsauldev.sapere.ai

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.net.toUri
import com.cpsauldev.sapere.MainActivity
import com.cpsauldev.sapere.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

private const val CHANNEL = "sign_in"
private const val TITLE = "title"
private const val SERVICE = "service"

/** The one of the voice that reads books is 1. */
private const val NOTIFICATION = 2

enum class SignInStep { None, Browser, Finishing }

/** Signing in, which goes on although the screen that started it goes away or is created again. */
class ChatGptSignIn(private val auth: ChatGptAuth, private val scope: CoroutineScope = MainScope()) {
    var step by mutableStateOf(SignInStep.None)
        private set

    /** Why the last time didn't work. */
    var problem by mutableStateOf<ChatGptException?>(null)
        private set
    private var job: Job? = null
    private var screen: Class<out Activity> = MainActivity::class.java

    /** The [context] has to be the one of the screen, so that the browser opens over it. */
    fun start(context: Context, installation: String, useAnotherAccount: Boolean, askForPlan: Boolean) {
        cancel(context)
        problem = null
        step = SignInStep.Browser
        val app = context.applicationContext
        screen = context.activity()?.javaClass ?: MainActivity::class.java
        SignInService.start(app, R.string.chatgpt_title, CHATGPT)
        job = scope.launch {
            try {
                auth.signIn(
                    installation, useAnotherAccount, askForPlan,
                    onAnswer = {
                        step = SignInStep.Finishing
                        comeBack(app)
                    },
                ) { openPage(context, it) }
                end(app)
            } catch (error: CancellationException) {
                // Whoever cancelled it has already ended it, and there may be another one now
                throw error
            } catch (error: ChatGptException) {
                problem = error.takeIf { it.problem != ChatGptProblem.Cancelled }
                end(app)
            } catch (_: ActivityNotFoundException) {
                problem = ChatGptException(ChatGptProblem.SignInFailed, "No browser")
                end(app)
            }
        }
    }

    /** Shows the screen that started it again, instead of the browser. */
    fun comeBack(context: Context) {
        comeBackToApp(context, screen)
    }

    fun cancel(context: Context) {
        job?.cancel()
        end(context)
    }

    private fun end(context: Context) {
        step = SignInStep.None
        SignInService.stop(context)
    }
}

/** Shows the app again, instead of the browser. */
internal fun comeBackToApp(context: Context, screen: Class<out Activity> = MainActivity::class.java) {
    val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    context.startActivity(Intent(context, screen).addFlags(flags))
}

/** In a tab over the app if the browser can, because then the app can close it. */
internal fun openPage(context: Context, page: Uri) {
    val session = Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }
    context.startActivity(Intent(Intent.ACTION_VIEW, page).putExtras(session))
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** What the browser opens at the end, for when Android doesn't let the app come back by itself. */
class SignInReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.data?.host == DRIME) comeBackToApp(this) else ReadingAssistant.of(this).signIn.comeBack(this)
        finish()
    }
}

/**
 * Keeps the app awake behind the browser. Otherwise Android stops it after a
 * few seconds, and the browser waits forever for its answer.
 */
class SignInService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val name = getString(intent?.getIntExtra(TITLE, 0)?.takeIf { it != 0 } ?: R.string.chatgpt_title)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, name, NotificationManager.IMPORTANCE_LOW))
        val page = Intent(this, SignInReturnActivity::class.java)
            .setData(returnAddress(this, intent?.getStringExtra(SERVICE) ?: CHATGPT).toUri())
        val opening = PendingIntent.getActivity(this, 0, page, PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_auto_stories)
            .setContentTitle(getString(R.string.chatgpt_waiting))
            .setContentIntent(opening)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION, notification, type)
        } catch (_: IllegalStateException) {
            // The browser was faster, and now it's late to ask for it
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** After about three minutes. The person can still finish, but has to open the app by themselves. */
    override fun onTimeout(startId: Int) = stopSelf()

    companion object {
        /** The [title] says what the person signs in to, and [service] is the one of the [returnAddress]. */
        fun start(context: Context, title: Int, service: String) {
            context.startService(Intent(context, SignInService::class.java).putExtra(TITLE, title).putExtra(SERVICE, service))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SignInService::class.java))
        }
    }
}
