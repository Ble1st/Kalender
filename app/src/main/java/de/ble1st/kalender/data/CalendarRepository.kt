package de.ble1st.kalender.data

import de.ble1st.kalender.data.db.AppDatabase
import de.ble1st.kalender.data.db.CalendarEntity
import de.ble1st.kalender.data.db.CalendarObjectEntity
import de.ble1st.kalender.ical.IcsCalendar
import de.ble1st.kalender.ical.RepeatRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

data class EventOccurrence(
    val calendarObjectId: Long,
    val calendarId: Long,
    val calendarColorArgb: Int,
    val uid: String,
    val title: String,
    val location: String?,
    val description: String?,
    val startUtcMillis: Long,
    val endUtcMillis: Long,
    val allDay: Boolean,
)

/**
 * Bündelt Kalender-/Termin-CRUD und die Umwandlung der roh gespeicherten iCalendar-Ressourcen in
 * anzeigbare Vorkommen (via [IcsCalendar]). Kennt weder CalDAV noch WorkManager – Sync ist Sache
 * von `sync/CalDavSyncEngine.kt`.
 */
class CalendarRepository(private val database: AppDatabase) {

    fun observeCalendars(): Flow<List<CalendarEntity>> = database.calendarDao().observeCalendars()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeOccurrences(rangeStartMillis: Long, rangeEndMillis: Long): Flow<List<EventOccurrence>> =
        database.calendarDao().observeCalendars().flatMapLatest { calendars ->
            if (calendars.isEmpty()) {
                flowOf(emptyList())
            } else {
                val colorByCalendarId = calendars.associate { it.id to it.colorArgb }
                database.calendarObjectDao()
                    .observeInRange(calendars.map { it.id }, rangeStartMillis, rangeEndMillis)
                    .map { objects -> objects.toOccurrences(rangeStartMillis, rangeEndMillis, colorByCalendarId) }
            }
        }

    private fun List<CalendarObjectEntity>.toOccurrences(
        rangeStartMillis: Long,
        rangeEndMillis: Long,
        colorByCalendarId: Map<Long, Int>,
    ): List<EventOccurrence> = flatMap { obj ->
        IcsCalendar.expandOccurrences(obj.rawIcs, rangeStartMillis, rangeEndMillis).map { occ ->
            EventOccurrence(
                calendarObjectId = obj.id,
                calendarId = obj.calendarId,
                calendarColorArgb = colorByCalendarId[obj.calendarId] ?: DEFAULT_COLOR_ARGB,
                uid = occ.uid,
                title = occ.title,
                location = occ.location,
                description = occ.description,
                startUtcMillis = occ.startUtcMillis,
                endUtcMillis = occ.endUtcMillis,
                allDay = occ.allDay,
            )
        }
    }.sortedBy { it.startUtcMillis }

    suspend fun ensureDefaultLocalCalendar(defaultName: String, defaultColorArgb: Int): CalendarEntity {
        val existing = database.calendarDao().localCalendars()
        if (existing.isNotEmpty()) return existing.first()
        val id = database.calendarDao().upsert(
            CalendarEntity(accountId = null, displayName = defaultName, colorArgb = defaultColorArgb),
        )
        return database.calendarDao().getById(id)!!
    }

    suspend fun createLocalCalendar(displayName: String, colorArgb: Int): Long =
        database.calendarDao().upsert(CalendarEntity(accountId = null, displayName = displayName, colorArgb = colorArgb))

    suspend fun getEvent(objectId: Long): CalendarObjectEntity? = database.calendarObjectDao().getById(objectId)

    suspend fun createEvent(
        calendarId: Long,
        title: String,
        location: String?,
        description: String?,
        startUtcMillis: Long,
        endUtcMillis: Long,
        allDay: Boolean,
        repeat: RepeatRule,
        repeatUntilUtcMillis: Long?,
    ) {
        val ics = IcsCalendar.buildNewEventIcs(
            title = title,
            location = location,
            description = description,
            startUtcMillis = startUtcMillis,
            endUtcMillis = endUtcMillis,
            allDay = allDay,
            repeat = repeat,
            repeatUntilUtcMillis = repeatUntilUtcMillis,
        )
        val index = IcsCalendar.indexFields(ics)
        val uid = IcsCalendar.uidOf(ics) ?: return
        database.calendarObjectDao().upsert(
            CalendarObjectEntity(
                calendarId = calendarId,
                uid = uid,
                rawIcs = ics,
                dtStartUtcMillis = index.dtStartUtcMillis,
                dtEndUtcMillis = index.dtEndUtcMillis,
                isRecurring = index.isRecurring,
                dirty = true,
            ),
        )
    }

    suspend fun updateEvent(
        objectId: Long,
        title: String,
        location: String?,
        description: String?,
        startUtcMillis: Long,
        endUtcMillis: Long,
        allDay: Boolean,
        repeat: RepeatRule,
        repeatUntilUtcMillis: Long?,
    ) {
        val existing = database.calendarObjectDao().getById(objectId) ?: return
        val ics = IcsCalendar.withUpdatedMaster(
            rawIcs = existing.rawIcs,
            title = title,
            location = location,
            description = description,
            startUtcMillis = startUtcMillis,
            endUtcMillis = endUtcMillis,
            allDay = allDay,
            repeat = repeat,
            repeatUntilUtcMillis = repeatUntilUtcMillis,
        )
        val index = IcsCalendar.indexFields(ics)
        database.calendarObjectDao().update(
            existing.copy(
                rawIcs = ics,
                dtStartUtcMillis = index.dtStartUtcMillis,
                dtEndUtcMillis = index.dtEndUtcMillis,
                isRecurring = index.isRecurring,
                // Jede inhaltliche Änderung muss hochgeladen werden – unabhängig davon, ob der
                // Termin bereits eine href hat. Vorher wurde bei href==null (neuer, noch nicht
                // hochgeladener Termin) dirty fälschlich auf false gesetzt, sodass die Bearbeitung
                // nie synchronisiert wurde.
                dirty = true,
                updatedAtLocal = System.currentTimeMillis(),
            ),
        )
    }

    /** Lokale, nie synchronisierte Termine werden sofort entfernt; CalDAV-Termine werden nur zum
     * Löschen markiert, damit die Sync-Engine sie auch auf dem Server entfernen kann. */
    suspend fun deleteEvent(objectId: Long) {
        val existing = database.calendarObjectDao().getById(objectId) ?: return
        if (existing.href == null) {
            database.calendarObjectDao().delete(existing)
        } else {
            database.calendarObjectDao().update(existing.copy(deletedPendingSync = true, dirty = false))
        }
    }

    private companion object {
        const val DEFAULT_COLOR_ARGB = 0xFF757575.toInt()
    }
}
