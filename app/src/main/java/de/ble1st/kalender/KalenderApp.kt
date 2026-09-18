package de.ble1st.kalender

import android.app.Application
import de.ble1st.kalender.data.CalendarRepository
import de.ble1st.kalender.data.crypto.CredentialStore
import de.ble1st.kalender.data.db.AppDatabase
import de.ble1st.kalender.reminder.ReminderNotifier
import de.ble1st.kalender.reminder.ReminderScheduler
import de.ble1st.kalender.settings.KalenderPreferences
import de.ble1st.kalender.sync.CalDavSyncEngine
import de.ble1st.kalender.sync.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.sqlcipher.database.SQLiteDatabase

class KalenderApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val database by lazy { AppDatabase.create(this) }
    val credentialStore by lazy { CredentialStore(this) }
    val preferences by lazy { KalenderPreferences(this) }
    val repository by lazy { CalendarRepository(database) }
    val syncEngine by lazy { CalDavSyncEngine(database, credentialStore) }
    val reminderScheduler by lazy { ReminderScheduler(this, repository, preferences, appScope) }

    override fun onCreate() {
        // Muss vor der ersten ical4j-Nutzung stehen: Der Standard-Zeitzonen-Cache setzt JCache voraus
        // (auf Android nicht vorhanden), und ical4j soll Zeitzonen nie aus dem Netz nachladen.
        System.setProperty("net.fortuna.ical4j.timezone.cache.impl", "net.fortuna.ical4j.util.MapTimeZoneCache")
        System.setProperty("net.fortuna.ical4j.timezone.update.enabled", "false")
        super.onCreate()
        SQLiteDatabase.loadLibs(this)
        val intervalMinutes = runBlocking { preferences.syncIntervalMinutes.first() }
        SyncScheduler.schedulePeriodic(this, intervalMinutes)
        ReminderNotifier(this).ensureChannel()
        reminderScheduler.rescheduleAsync()
    }
}
