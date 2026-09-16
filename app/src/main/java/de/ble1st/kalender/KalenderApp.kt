package de.ble1st.kalender

import android.app.Application
import de.ble1st.kalender.data.CalendarRepository
import de.ble1st.kalender.data.crypto.CredentialStore
import de.ble1st.kalender.data.db.AppDatabase
import de.ble1st.kalender.settings.KalenderPreferences
import de.ble1st.kalender.sync.CalDavSyncEngine
import de.ble1st.kalender.sync.SyncScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.sqlcipher.database.SQLiteDatabase

class KalenderApp : Application() {
    val database by lazy { AppDatabase.create(this) }
    val credentialStore by lazy { CredentialStore(this) }
    val preferences by lazy { KalenderPreferences(this) }
    val repository by lazy { CalendarRepository(database) }
    val syncEngine by lazy { CalDavSyncEngine(database, credentialStore) }

    override fun onCreate() {
        super.onCreate()
        SQLiteDatabase.loadLibs(this)
        val intervalMinutes = runBlocking { preferences.syncIntervalMinutes.first() }
        SyncScheduler.schedulePeriodic(this, intervalMinutes)
    }
}
