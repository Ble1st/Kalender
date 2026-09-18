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
        val result = app.syncEngine.sync()
        // Heruntergeladene Änderungen können Erinnerungen hinzufügen, verschieben oder entfernen.
        runCatching { app.reminderScheduler.reschedule() }
        return when (result) {
            is CalDavSyncEngine.SyncResult.Success, CalDavSyncEngine.SyncResult.NoAccount -> Result.success()
            is CalDavSyncEngine.SyncResult.Failure -> Result.retry()
        }
    }
}

/** Zentrale Stelle für periodischen Hintergrund-Sync (WorkManager, Standard-Auto-Init reicht,
 * kein eigener Configuration.Provider nötig) plus manuellen "Jetzt synchronisieren"-Trigger.
 * Periodischer und manueller Sync laufen bewusst unter demselben Unique-Work-Namen: WorkManager
 * serialisiert Arbeit unter demselben Namen gegenseitig (die jeweils neue Anfrage ersetzt/wartet
 * auf die alte), statt sie parallel auf unterschiedlichen Threads auszuführen – das verhindert,
 * dass ein periodischer und ein manueller Sync gleichzeitig laufen und dabei doppelte
 * calendar_objects-Zeilen erzeugen. */
object SyncScheduler {
    private const val SYNC_WORK_NAME = "caldav_sync"

    fun schedulePeriodic(context: Context, intervalMinutes: Int) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(intervalMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            SYNC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun triggerImmediateSync(context: Context) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            SYNC_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }
}
