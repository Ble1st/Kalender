package de.ble1st.kalender.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "kalender_settings")

class KalenderPreferences(private val context: Context) {
    private val syncIntervalKey = intPreferencesKey("sync_interval_minutes")

    val syncIntervalMinutes: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[syncIntervalKey] ?: DEFAULT_SYNC_INTERVAL_MINUTES
    }

    suspend fun setSyncIntervalMinutes(minutes: Int) {
        context.dataStore.edit { it[syncIntervalKey] = minutes }
    }

    companion object {
        const val DEFAULT_SYNC_INTERVAL_MINUTES = 60
    }
}
