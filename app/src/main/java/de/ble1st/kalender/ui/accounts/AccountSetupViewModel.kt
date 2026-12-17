package de.ble1st.kalender.ui.accounts

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.ble1st.kalender.KalenderApp
import de.ble1st.kalender.caldav.CalDavCalendarInfo
import de.ble1st.kalender.caldav.CalDavClient
import de.ble1st.kalender.caldav.CalDavCleartextBlockedException
import de.ble1st.kalender.caldav.CalDavConfig
import de.ble1st.kalender.caldav.CalDavDiscovery
import de.ble1st.kalender.data.db.CalDavAccountEntity
import de.ble1st.kalender.data.db.CalendarEntity
import de.ble1st.kalender.sync.SyncScheduler
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AccountSetupViewModel(application: Application) : AndroidViewModel(application) {
    private val app get() = getApplication<KalenderApp>()

    sealed interface TestState {
        data object Idle : TestState
        data object Testing : TestState
        data object Success : TestState
        /** http:// statt https:// – wird ohne Netzwerkversuch abgelehnt, siehe CalDavCleartextBlockedException. */
        data object HttpsRequired : TestState
        data class Error(val message: String) : TestState
    }

    var serverUrl by mutableStateOf("")
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var testState by mutableStateOf<TestState>(TestState.Idle)
    var discoveredCalendars by mutableStateOf<List<CalDavCalendarInfo>>(emptyList())
    var selectedCalendarUrls by mutableStateOf<Set<String>>(emptySet())
    var saved by mutableStateOf(false)
    private var discovery: CalDavDiscovery? = null

    val existingAccount: StateFlow<CalDavAccountEntity?> = app.database.accountDao().observeAccount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun testAndDiscover() {
        viewModelScope.launch {
            testState = TestState.Testing
            val client = try {
                CalDavClient(CalDavConfig(serverUrl.trim(), username, password))
            } catch (e: CalDavCleartextBlockedException) {
                testState = TestState.HttpsRequired
                return@launch
            } catch (e: IllegalArgumentException) {
                testState = TestState.Error(e.message ?: "Ungültige Server-Adresse")
                return@launch
            }
            client.discover()
                .onSuccess { result ->
                    discovery = result
                    discoveredCalendars = result.calendars
                    selectedCalendarUrls = result.calendars.map { it.url }.toSet()
                    testState = TestState.Success
                }
                .onFailure { error ->
                    testState = TestState.Error(error.message ?: "Verbindung fehlgeschlagen")
                }
        }
    }

    fun toggleCalendar(url: String) {
        selectedCalendarUrls = if (url in selectedCalendarUrls) selectedCalendarUrls - url else selectedCalendarUrls + url
    }

    fun save() {
        val disc = discovery ?: return
        viewModelScope.launch {
            val existingId = app.database.accountDao().getAccount()?.id ?: 0L
            val accountId = app.database.accountDao().upsert(
                CalDavAccountEntity(
                    id = existingId,
                    serverUrl = serverUrl.trim(),
                    username = username,
                    principalUrl = disc.principalUrl,
                    calendarHomeSetUrl = disc.calendarHomeSetUrl,
                    displayName = username,
                    cleartextConfirmed = false,
                ),
            )
            app.credentialStore.setAccountPassword(password)
            for (info in discoveredCalendars.filter { it.url in selectedCalendarUrls }) {
                if (app.database.calendarDao().findByUrl(accountId, info.url) == null) {
                    app.database.calendarDao().upsert(
                        CalendarEntity(
                            accountId = accountId,
                            displayName = info.displayName,
                            colorArgb = info.colorArgb ?: DEFAULT_COLOR_ARGB,
                            url = info.url,
                            ctag = info.ctag,
                        ),
                    )
                }
            }
            SyncScheduler.triggerImmediateSync(app)
            saved = true
        }
    }

    fun removeAccount() {
        viewModelScope.launch {
            existingAccount.value?.let { app.database.accountDao().delete(it) }
            app.credentialStore.clearAccountPassword()
            saved = true
        }
    }

    private companion object {
        val DEFAULT_COLOR_ARGB = 0xFF3B4291.toInt()
    }
}
