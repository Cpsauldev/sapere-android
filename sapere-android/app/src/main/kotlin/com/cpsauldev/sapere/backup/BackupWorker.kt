package com.cpsauldev.sapere.backup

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

private const val ONCE = "backup"
private const val REGULARLY = "regular-backup"
private const val MAX_TRIES = 3

/** Backs up the notes while the app isn't on screen. */
class BackupWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = when {
        Backups.of(applicationContext).backUp() -> Result.success()
        runAttemptCount < MAX_TRIES -> Result.retry()
        else -> Result.failure()
    }

    companion object {
        /** Finishes a backup that was being made when the person closed the app. */
        fun finish(context: Context) {
            val request = OneTimeWorkRequestBuilder<BackupWorker>()
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, request)
        }

        /** Backs up once a day if something changed, or stops doing it. */
        fun setRegular(context: Context, isOn: Boolean) {
            val manager = WorkManager.getInstance(context)
            if (!isOn) {
                manager.cancelUniqueWork(REGULARLY)
                return
            }
            val constraints = Constraints(requiredNetworkType = NetworkType.UNMETERED, requiresBatteryNotLow = true)
            val request = PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS).setConstraints(constraints).build()
            manager.enqueueUniquePeriodicWork(REGULARLY, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
