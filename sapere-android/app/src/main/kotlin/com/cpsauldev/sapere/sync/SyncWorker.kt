package com.cpsauldev.sapere.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

private const val ONCE = "sync"
private const val REGULARLY = "background-sync"
private const val MAX_TRIES = 3

/** Syncs while the app isn't on screen. */
class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = when {
        Syncer.of(applicationContext).sync() -> Result.success()
        runAttemptCount < MAX_TRIES -> Result.retry()
        else -> Result.failure()
    }

    companion object {
        /** Finishes what was left when the person closed the app. */
        fun finish(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, request)
        }

        /** Brings the notes from other devices a few times a day, or stops doing it. */
        fun setRegular(context: Context, isOn: Boolean) {
            val manager = WorkManager.getInstance(context)
            if (!isOn) {
                manager.cancelUniqueWork(REGULARLY)
                return
            }
            val constraints = Constraints(requiredNetworkType = NetworkType.UNMETERED, requiresBatteryNotLow = true)
            val request = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS).setConstraints(constraints).build()
            manager.enqueueUniquePeriodicWork(REGULARLY, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
