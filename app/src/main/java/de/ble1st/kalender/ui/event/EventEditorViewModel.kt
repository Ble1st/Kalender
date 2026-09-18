package de.ble1st.kalender.ui.event

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.ble1st.kalender.KalenderApp
import de.ble1st.kalender.data.EventDates
import de.ble1st.kalender.data.EventTimes
import de.ble1st.kalender.data.SeriesEdit
import de.ble1st.kalender.data.db.CalendarEntity
import de.ble1st.kalender.ical.EventDraft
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
import java.time.ZonedDateTime

enum class EditScope { THIS_OCCURRENCE, WHOLE_SERIES }

class EventEditorViewModel(application: Application) : AndroidViewModel(application) {
    private val app get() = getApplication<KalenderApp>()

    var objectId: Long? = null
        private set
    private var instanceMillis: Long? = null
    private var initialized = false

    var title by mutableStateOf("")
    var location by mutableStateOf("")
    var description by mutableStateOf("")
    var allDay by mutableStateOf(false)
    var startDate by mutableStateOf(LocalDate.now())
    var startTime by mutableStateOf(LocalTime.of(9, 0))

    /** Bei ganztägigen Terminen der letzte Tag (inklusiv); gespeichert wird exklusiv (+1 Tag). */
    var endDate by mutableStateOf(LocalDate.now())
    var endTime by mutableStateOf(LocalTime.of(10, 0))
    var calendarId by mutableStateOf(0L)
    var repeat by mutableStateOf(RepeatRule.NONE)
    var repeatUntil by mutableStateOf<LocalDate?>(null)
    var reminderMinutes by mutableStateOf<Int?>(null)
    var isSaved by mutableStateOf(false)
    var isDeleted by mutableStateOf(false)
    var saveFailed by mutableStateOf(false)
    private var isRecurring by mutableStateOf(false)

    // Stand beim Laden – nur tatsächlich geänderte Felder werden in die ICS-Ressource geschrieben.
    private var loadedRepeat = RepeatRule.NONE
    private var loadedRepeatUntil: LocalDate? = null
    private var loadedReminder: Int? = null
    private var displayedTimes: EventTimes? = null
    private var masterTimes: EventTimes? = null

    val calendars: StateFlow<List<CalendarEntity>> = app.repository.observeCalendars()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Ein Vorkommen einer Serie ist geöffnet: Speichern/Löschen fragt nach dem Umfang. */
    val isRecurringInstance: Boolean
        get() = objectId != null && instanceMillis != null && isRecurring

    fun recurrenceChanged(): Boolean = objectId == null || repeat != loadedRepeat || repeatUntil != loadedRepeatUntil

    fun initialize(objectId: Long?, instanceMillis: Long?, defaultCalendarId: Long?, defaultDate: LocalDate) {
        if (initialized) return
        initialized = true
        this.objectId = objectId
        this.instanceMillis = instanceMillis
        startDate = defaultDate
        endDate = defaultDate
        if (defaultCalendarId != null) calendarId = defaultCalendarId

        if (objectId != null) {
            viewModelScope.launch {
                val existing = app.repository.getEvent(objectId) ?: return@launch
                calendarId = existing.calendarId
                val zone = ZoneId.systemDefault()
                val master = runCatching { IcsCalendar.masterInfo(existing.rawIcs, zone) }.getOrNull() ?: return@launch
                val info = instanceMillis
                    ?.let { runCatching { IcsCalendar.occurrenceInfo(existing.rawIcs, it, zone) }.getOrNull() }
                    ?: master
                isRecurring = master.isRecurring
                title = info.title
                location = info.location.orEmpty()
                description = info.description.orEmpty()
                allDay = info.allDay
                repeat = master.repeat
                repeatUntil = master.repeatUntilUtcMillis?.let { millis ->
                    if (master.allDay) EventDates.utcDate(millis) else Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
                }
                reminderMinutes = info.reminderMinutes
                if (info.allDay) {
                    startDate = EventDates.utcDate(info.startUtcMillis)
                    endDate = maxOf(EventDates.utcDate(info.endUtcMillis).minusDays(1), startDate)
                } else {
                    val startZoned = Instant.ofEpochMilli(info.startUtcMillis).atZone(zone)
                    val endZoned = Instant.ofEpochMilli(info.endUtcMillis).atZone(zone)
                    startDate = startZoned.toLocalDate()
                    startTime = startZoned.toLocalTime()
                    endDate = endZoned.toLocalDate()
                    endTime = endZoned.toLocalTime()
                }
                loadedRepeat = repeat
                loadedRepeatUntil = repeatUntil
                loadedReminder = reminderMinutes
                displayedTimes = formTimes(zone)
                masterTimes = EventTimes(master.startUtcMillis, master.endUtcMillis, master.allDay)
            }
        }
    }

    fun save(scope: EditScope = EditScope.WHOLE_SERIES) {
        viewModelScope.launch {
            val zone = ZoneId.systemDefault()
            val edited = formTimes(zone)
            val untilMillis = repeatUntil?.let { date ->
                if (allDay) {
                    EventDates.utcMidnightMillis(date)
                } else {
                    ZonedDateTime.of(date, LocalTime.of(23, 59, 59), zone).toInstant().toEpochMilli()
                }
            }
            val draft = EventDraft(
                title = title,
                location = location.ifBlank { null },
                description = description.ifBlank { null },
                startUtcMillis = edited.startUtcMillis,
                endUtcMillis = edited.endUtcMillis,
                allDay = edited.allDay,
                repeat = repeat,
                repeatUntilUtcMillis = untilMillis,
                reminderMinutes = reminderMinutes,
                recurrenceChanged = recurrenceChanged(),
                reminderChanged = objectId == null || reminderMinutes != loadedReminder,
            )
            val id = objectId
            val instance = instanceMillis
            val result = runCatching {
                when {
                    id == null -> app.repository.createEvent(calendarId, draft)
                    isRecurringInstance && instance != null && scope == EditScope.THIS_OCCURRENCE ->
                        app.repository.updateOccurrence(id, instance, draft)
                    else -> {
                        val master = masterTimes
                        val displayed = displayedTimes
                        val times = if (isRecurringInstance && master != null && displayed != null) {
                            SeriesEdit.seriesTimes(master, displayed, edited, zone)
                        } else {
                            edited
                        }
                        app.repository.updateEvent(
                            id,
                            draft.copy(startUtcMillis = times.startUtcMillis, endUtcMillis = times.endUtcMillis, allDay = times.allDay),
                        )
                    }
                }
            }
            if (result.isFailure) {
                saveFailed = true
                return@launch
            }
            app.reminderScheduler.rescheduleAsync()
            isSaved = true
        }
    }

    fun delete(scope: EditScope = EditScope.WHOLE_SERIES) {
        val id = objectId ?: return
        val instance = instanceMillis
        viewModelScope.launch {
            val result = runCatching {
                if (isRecurringInstance && instance != null && scope == EditScope.THIS_OCCURRENCE) {
                    app.repository.deleteOccurrence(id, instance)
                } else {
                    app.repository.deleteEvent(id)
                }
            }
            if (result.isFailure) {
                saveFailed = true
                return@launch
            }
            app.reminderScheduler.rescheduleAsync()
            isDeleted = true
        }
    }

    private fun formTimes(zone: ZoneId): EventTimes =
        if (allDay) {
            val lastDay = maxOf(endDate, startDate)
            EventTimes(EventDates.utcMidnightMillis(startDate), EventDates.utcMidnightMillis(lastDay.plusDays(1)), true)
        } else {
            val start = ZonedDateTime.of(startDate, startTime, zone).toInstant().toEpochMilli()
            val end = ZonedDateTime.of(endDate, endTime, zone).toInstant().toEpochMilli()
            EventTimes(start, maxOf(end, start), false)
        }
}
