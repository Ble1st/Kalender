package de.ble1st.kalender.ui.month

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.ble1st.kalender.KalenderApp
import de.ble1st.kalender.R
import de.ble1st.kalender.data.EventOccurrence
import de.ble1st.kalender.data.db.CalendarEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.YearMonth

class MonthViewModel(application: Application) : AndroidViewModel(application) {
    private val app get() = getApplication<KalenderApp>()

    private val visibleMonth = MutableStateFlow(YearMonth.now())
    val month: StateFlow<YearMonth> = visibleMonth

    val calendars: StateFlow<List<CalendarEntity>> = app.repository.observeCalendars()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val zone: ZoneId = ZoneId.systemDefault()

    @OptIn(ExperimentalCoroutinesApi::class)
    val occurrences: StateFlow<List<EventOccurrence>> = visibleMonth
        .flatMapLatest { month ->
            // Gerätezeitzone statt UTC: sonst rutschen Termine nahe der Monatsgrenze in den falschen
            // Monat, sobald der UTC-Versatz über Mitternacht hinausreicht.
            val start = month.atDay(1).minusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
            val end = month.atEndOfMonth().plusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
            app.repository.observeOccurrences(start, end, zone)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            app.repository.ensureDefaultLocalCalendar(
                app.getString(R.string.calendar_local_default_name),
                DEFAULT_LOCAL_COLOR,
            )
        }
    }

    fun nextMonth() {
        visibleMonth.value = visibleMonth.value.plusMonths(1)
    }

    fun previousMonth() {
        visibleMonth.value = visibleMonth.value.minusMonths(1)
    }

    fun goToToday() {
        visibleMonth.value = YearMonth.now()
    }

    private companion object {
        val DEFAULT_LOCAL_COLOR = 0xFF3B4291.toInt()
    }
}
