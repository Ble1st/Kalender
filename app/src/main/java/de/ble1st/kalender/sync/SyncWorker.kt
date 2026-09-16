package de.ble1st.kalender.sync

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
import de.ble1st.kalender.KalenderApp
import java.util.concurrent.TimeUnit

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as KalenderApp
        return when (app.syncEngine.sync()) {
            is CalDavSyncEngine.SyncResult.Success, CalDavSyncEngine.SyncResult.NoAccount -> Result.success()
            is CalDavSyncEngine.SyncResult.Failure -> Result.retry()
        }
    }
}

/** Zentrale Stelle für periodischen Hintergrund-Sync (WorkManager, Standard-Auto-Init reicht,
 * kein eigener Configuration.Provider nötig) plus manuellen "Jetzt synchronisieren"-Trigger. */
object SyncScheduler {
    private const val PERIODIC_WORK_NAME = "caldav_sync_periodic"
    private const val ONE_TIME_WORK_NAME = "caldav_sync_now"

    fun schedulePeriodic(context: Context, intervalMinutes: Int) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(intervalMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun triggerImmediateSync(context: Context) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            ONE_TIME_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }
}
