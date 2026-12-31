package com.cpsauldev.sapere

import android.app.Application
import android.content.Context
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.android.core.SentryAndroid
import io.sentry.android.core.SentryAndroidOptions
import java.io.File

class SapereApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Before Sentry, which calls what was there before it
        Diagnostics(this).watch()
        CrashReports.start(this)
    }
}

/**
 * Tells the developer, through Sentry, when the app closes unexpectedly or
 * stops responding. Only if the person turns it on, and never with anything
 * from the notes.
 */
object CrashReports {
    /** Without the address of the project, which comes from `SENTRY_DSN` when building, there is nothing to turn on. */
    val isAvailable = BuildConfig.SENTRY_DSN.isNotEmpty()

    fun start(context: Context) {
        if (isAvailable && Settings.of(context).sendsCrashes) {
            SentryAndroid.init(context) { configure(it, BuildConfig.SENTRY_DSN) }
        }
    }

    fun turn(context: Context, isOn: Boolean) {
        Settings.of(context).sendsCrashes = isOn
        Settings.of(context).hasDecidedCrashes = true
        if (isOn) {
            start(context)
        } else {
            Sentry.close()
            // What was waiting for a connection
            File(context.cacheDir, "sentry").deleteRecursively()
        }
    }

    // What replaces isSendDefaultPii is for version 9
    @Suppress("DEPRECATION")
    internal fun configure(options: SentryAndroidOptions, dsn: String) = with(options) {
        this.dsn = dsn
        release = "${BuildConfig.APPLICATION_ID}@${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}"
        environment = BuildConfig.BUILD_TYPE
        // To show the names of the code, with the file that is sent to Sentry
        proguardUuid = BuildConfig.SENTRY_MAPPING
        // The core in Rust can also close the app. Android only tells since version 12.
        isTombstoneEnabled = true

        // Everything else is off: only what failed, not who uses the app nor what for
        isSendDefaultPii = false
        isAttachServerName = false
        isAttachScreenshot = false
        isAttachViewHierarchy = false
        sessionReplay.sessionSampleRate = null
        sessionReplay.onErrorSampleRate = null
        logs.isEnabled = false
        tracesSampleRate = null
        isEnableAutoSessionTracking = false
        isEnableAutoActivityLifecycleTracing = false
        isEnableUserInteractionTracing = false
        isEnableFramesTracking = false
        isSendClientReports = false
        isSendModules = false
        isCollectAdditionalContext = false
        isCollectExternalStorageContext = false
        isEnableRootCheck = false
        maxBreadcrumbs = 0
        isEnableActivityLifecycleBreadcrumbs = false
        isEnableAppLifecycleBreadcrumbs = false
        isEnableAppComponentBreadcrumbs = false
        isEnableSystemEventBreadcrumbs = false
        isEnableNetworkEventBreadcrumbs = false
        isEnableUserInteractionBreadcrumbs = false
        setBeforeBreadcrumb { _, _ -> null }
        setBeforeSend { event, _ -> clean(event) }
    }

    /** The last check before an event leaves the device. */
    internal fun clean(event: SentryEvent) = event.apply {
        user = null
        request = null
        serverName = null
        breadcrumbs = null
        extras = null
        message = null
        exceptions?.forEach {
            if (!Diagnostics.isMessageSafe(it.type) && it.mechanism?.type != "tombstone") it.value = null
            // They can have a part of what was in memory
            it.stacktrace?.registers = null
        }
        threads?.forEach { it.stacktrace?.registers = null }
        contexts.device?.apply {
            id = null
            name = null
            bootTime = null
            timezone = null
        }
        contexts.app?.apply {
            deviceAppHash = null
            permissions = null
            viewNames = null
        }
    }
}
