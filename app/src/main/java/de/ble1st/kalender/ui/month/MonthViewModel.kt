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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.YearMonth

class MonthViewModel(application: Application) : AndroidViewModel(application) {
    private val app get() = getApplication<KalenderApp>()

    private val visibleMonth = MutableStateFlow(YearMonth.now())
    val month: StateFlow<YearMonth> = visibleMonth

    private val _selectedDate = MutableStateFlow(LocalDate.now())
    val selectedDate: StateFlow<LocalDate> = _selectedDate

    val calendars: StateFlow<List<CalendarEntity>> = app.repository.observeCalendars()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _hiddenCalendarIds = MutableStateFlow<Set<Long>>(emptySet())
    val hiddenCalendarIds: StateFlow<Set<Long>> = _hiddenCalendarIds

    val zone: ZoneId = ZoneId.systemDefault()

    @OptIn(ExperimentalCoroutinesApi::class)
    val occurrences: StateFlow<List<EventOccurrence>> = combine(visibleMonth, _hiddenCalendarIds) { m, hidden -> Pair(m, hidden) }
        .flatMapLatest { (month, hidden) ->
            val start = month.atDay(1).minusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
            val end = month.atEndOfMonth().plusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
            app.repository.observeOccurrences(start, end, zone).map { list ->
                list.filter { it.calendarId !in hidden }
            }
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
        _selectedDate.value = LocalDate.now()
    }

    fun setMonth(yearMonth: YearMonth) {
        visibleMonth.value = yearMonth
    }

    fun selectDate(date: LocalDate) {
        _selectedDate.value = date
        visibleMonth.value = YearMonth.from(date)
    }

    fun toggleCalendarVisibility(calendarId: Long, visible: Boolean) {
        val current = _hiddenCalendarIds.value.toMutableSet()
        if (visible) current.remove(calendarId) else current.add(calendarId)
        _hiddenCalendarIds.value = current
    }

    private companion object {
        val DEFAULT_LOCAL_COLOR = 0xFF3B4291.toInt()
    }
}
