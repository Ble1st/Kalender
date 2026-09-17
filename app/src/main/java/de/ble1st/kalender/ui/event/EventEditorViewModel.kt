package de.ble1st.kalender.ui.event

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.ble1st.kalender.KalenderApp
import de.ble1st.kalender.data.db.CalendarEntity
import de.ble1st.kalender.ical.IcsCalendar
import de.ble1st.kalender.ical.RepeatRule
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class EventEditorViewModel(application: Application) : AndroidViewModel(application) {
    private val app get() = getApplication<KalenderApp>()

    var objectId: Long? = null
        private set
    private var initialized = false

    var title by mutableStateOf("")
    var location by mutableStateOf("")
    var description by mutableStateOf("")
    var allDay by mutableStateOf(false)
    var startDate by mutableStateOf(LocalDate.now())
    var startTime by mutableStateOf(LocalTime.of(9, 0))
    var endDate by mutableStateOf(LocalDate.now())
    var endTime by mutableStateOf(LocalTime.of(10, 0))
    var calendarId by mutableStateOf(0L)
    var repeat by mutableStateOf(RepeatRule.NONE)
    var repeatUntil by mutableStateOf<LocalDate?>(null)
    var isSaved by mutableStateOf(false)
    var isDeleted by mutableStateOf(false)

    val calendars: StateFlow<List<CalendarEntity>> = app.repository.observeCalendars()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun initialize(objectId: Long?, defaultCalendarId: Long?, defaultDate: LocalDate) {
        if (initialized) return
        initialized = true
        this.objectId = objectId
        startDate = defaultDate
        endDate = defaultDate
        if (defaultCalendarId != null) calendarId = defaultCalendarId

        if (objectId != null) {
            viewModelScope.launch {
                val existing = app.repository.getEvent(objectId) ?: return@launch
                calendarId = existing.calendarId
                val info = runCatching { IcsCalendar.masterInfo(existing.rawIcs) }.getOrNull() ?: return@launch
                title = info.title
                location = info.location.orEmpty()
                description = info.description.orEmpty()
                allDay = info.allDay
                repeat = info.repeat
                // Gleiche Zeitzonen-Logik wie beim Speichern (toUtcMillis mit LocalTime.MAX für
                // nicht-ganztägige Termine), sonst würde das Enddatum beim erneuten Bearbeiten um
                // einen Tag verrutschen.
                repeatUntil = info.repeatUntilUtcMillis?.let { millis ->
                    if (info.allDay) {
                        millis.toUtcLocalDate()
                    } else {
                        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
                    }
                }
                if (info.allDay) {
                    startDate = info.startUtcMillis.toUtcLocalDate()
                    endDate = info.endUtcMillis.toUtcLocalDate()
                } else {
                    val zone = ZoneId.systemDefault()
                    val startZoned = Instant.ofEpochMilli(info.startUtcMillis).atZone(zone)
                    val endZoned = Instant.ofEpochMilli(info.endUtcMillis).atZone(zone)
                    startDate = startZoned.toLocalDate()
                    startTime = startZoned.toLocalTime()
                    endDate = endZoned.toLocalDate()
                    endTime = endZoned.toLocalTime()
                }
            }
        }
    }

    fun save() {
        viewModelScope.launch {
            val startMillis = toUtcMillis(startDate, startTime, allDay)
            val endMillis = toUtcMillis(endDate, endTime, allDay)
            val untilMillis = repeatUntil?.let { toUtcMillis(it, LocalTime.MAX, allDay) }
            val id = objectId
            if (id == null) {
                app.repository.createEvent(
                    calendarId = calendarId,
                    title = title,
                    location = location.ifBlank { null },
                    description = description.ifBlank { null },
                    startUtcMillis = startMillis,
                    endUtcMillis = endMillis,
                    allDay = allDay,
                    repeat = repeat,
                    repeatUntilUtcMillis = untilMillis,
                )
            } else {
                app.repository.updateEvent(
                    objectId = id,
                    title = title,
                    location = location.ifBlank { null },
                    description = description.ifBlank { null },
                    startUtcMillis = startMillis,
                    endUtcMillis = endMillis,
                    allDay = allDay,
                    repeat = repeat,
                    repeatUntilUtcMillis = untilMillis,
                )
            }
            isSaved = true
        }
    }

    fun delete() {
        val id = objectId ?: return
        viewModelScope.launch {
            app.repository.deleteEvent(id)
            isDeleted = true
        }
    }

    private fun toUtcMillis(date: LocalDate, time: LocalTime, allDay: Boolean): Long =
        if (allDay) {
            date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } else {
            ZonedDateTime.of(date, time, ZoneId.systemDefault()).toInstant().toEpochMilli()
        }

    private fun Long.toUtcLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
}
