package de.ble1st.kalender.data

import de.ble1st.kalender.data.db.AppDatabase
import de.ble1st.kalender.data.db.CalendarEntity
import de.ble1st.kalender.data.db.CalendarObjectEntity
import de.ble1st.kalender.ical.EventDraft
import de.ble1st.kalender.ical.IcsCalendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.ZoneId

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
    /** Ursprünglicher Beginn des Vorkommens einer Serie; null bei Einzelterminen. */
    val instanceMillis: Long? = null,
    val reminderMinutes: List<Int> = emptyList(),
)

data class ImportResult(val imported: Int, val updated: Int, val skipped: Int)

/**
 * Bündelt Kalender-/Termin-CRUD und die Umwandlung der roh gespeicherten iCalendar-Ressourcen in
 * anzeigbare Vorkommen (via [IcsCalendar]). Kennt weder CalDAV noch WorkManager – Sync ist Sache
 * von `sync/CalDavSyncEngine.kt`.
 */
class CalendarRepository(private val database: AppDatabase) {

    private val parsedCache = ParsedIcsCache()

    fun observeCalendars(): Flow<List<CalendarEntity>> = database.calendarDao().observeCalendars()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeOccurrences(
        rangeStartMillis: Long,
        rangeEndMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<EventOccurrence>> =
        database.calendarDao().observeCalendars().flatMapLatest { calendars ->
            if (calendars.isEmpty()) {
                flowOf(emptyList())
            } else {
                val colorByCalendarId = calendars.associate { it.id to it.colorArgb }
                database.calendarObjectDao()
                    .observeInRange(calendars.map { it.id }, rangeStartMillis - PREFILTER_MARGIN_MILLIS, rangeEndMillis + PREFILTER_MARGIN_MILLIS)
                    .map { objects -> objects.toOccurrences(rangeStartMillis, rangeEndMillis, zone, colorByCalendarId) }
            }
        }.flowOn(Dispatchers.Default)

    suspend fun occurrencesBetween(rangeStartMillis: Long, rangeEndMillis: Long, zone: ZoneId): List<EventOccurrence> {
        val calendars = database.calendarDao().all()
        if (calendars.isEmpty()) return emptyList()
        val colorByCalendarId = calendars.associate { it.id to it.colorArgb }
        val objects = database.calendarObjectDao()
            .inRange(calendars.map { it.id }, rangeStartMillis - PREFILTER_MARGIN_MILLIS, rangeEndMillis + PREFILTER_MARGIN_MILLIS)
        return withContext(Dispatchers.Default) { objects.toOccurrences(rangeStartMillis, rangeEndMillis, zone, colorByCalendarId) }
    }

    private fun List<CalendarObjectEntity>.toOccurrences(
        rangeStartMillis: Long,
        rangeEndMillis: Long,
        zone: ZoneId,
        colorByCalendarId: Map<Long, Int>,
    ): List<EventOccurrence> = flatMap { obj ->
        val calendar = parsedCache.get(obj) ?: return@flatMap emptyList()
        // Eine kaputte Ressource darf nicht die ganze Ansicht leeren; die Expansion liest das
        // geparste Objekt, das sich mehrere Ansichten teilen, daher serialisiert.
        val occurrences = synchronized(calendar) {
            runCatching { IcsCalendar.expandOccurrences(calendar, rangeStartMillis, rangeEndMillis, zone) }.getOrDefault(emptyList())
        }
        occurrences.map { occ ->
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
                instanceMillis = occ.instanceMillis,
                reminderMinutes = occ.reminderMinutes,
            )
        }
    }.sortedBy { it.startUtcMillis }

    suspend fun ensureDefaultLocalCalendar(defaultName: String, defaultColorArgb: Int): CalendarEntity {
        val existing = database.calendarDao().localCalendars()
        if (existing.isNotEmpty()) return existing.first()
        val id = database.calendarDao().upsert(
            CalendarEntity(accountId = null, displayName = defaultName, colorArgb = defaultColorArgb),
        )
        return checkNotNull(database.calendarDao().getById(id)) { "Soeben angelegter lokaler Kalender $id nicht lesbar" }
    }

    suspend fun createLocalCalendar(displayName: String, colorArgb: Int): Long =
        database.calendarDao().upsert(CalendarEntity(accountId = null, displayName = displayName, colorArgb = colorArgb))

    suspend fun getEvent(objectId: Long): CalendarObjectEntity? = database.calendarObjectDao().getById(objectId)

    suspend fun createEvent(calendarId: Long, draft: EventDraft) {
        val ics = withContext(Dispatchers.Default) { IcsCalendar.buildNewEventIcs(draft) }
        insertResource(calendarId, IcsCalendar.uidOf(ics) ?: return, ics)
    }

    suspend fun updateEvent(objectId: Long, draft: EventDraft) {
        val existing = database.calendarObjectDao().getById(objectId) ?: return
        saveResource(existing, withContext(Dispatchers.Default) { IcsCalendar.withUpdatedMaster(existing.rawIcs, draft) })
    }

    suspend fun updateOccurrence(objectId: Long, instanceMillis: Long, draft: EventDraft) {
        val existing = database.calendarObjectDao().getById(objectId) ?: return
        saveResource(existing, withContext(Dispatchers.Default) { IcsCalendar.withOccurrenceOverride(existing.rawIcs, instanceMillis, draft) })
    }

    suspend fun deleteOccurrence(objectId: Long, instanceMillis: Long) {
        val existing = database.calendarObjectDao().getById(objectId) ?: return
        saveResource(existing, withContext(Dispatchers.Default) { IcsCalendar.withOccurrenceRemoved(existing.rawIcs, instanceMillis) })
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

    /** Termine mit bereits vorhandener UID im Zielkalender werden ersetzt statt verdoppelt. */
    suspend fun importIcs(calendarId: Long, icsText: String): ImportResult {
        val items = withContext(Dispatchers.Default) { IcsCalendar.splitForImport(icsText) }
        var imported = 0
        var updated = 0
        var skipped = 0
        for (item in items) {
            val valid = withContext(Dispatchers.Default) { runCatching { IcsCalendar.indexFields(item.rawIcs) }.isSuccess }
            if (!valid) {
                skipped++
                continue
            }
            val existing = database.calendarObjectDao().findByUid(calendarId, item.uid)
            if (existing != null) {
                saveResource(existing, item.rawIcs)
                updated++
            } else {
                insertResource(calendarId, item.uid, item.rawIcs)
                imported++
            }
        }
        return ImportResult(imported, updated, skipped)
    }

    suspend fun exportIcs(): Pair<String, Int> {
        val objects = database.calendarObjectDao().allActive()
        val text = withContext(Dispatchers.Default) { IcsCalendar.mergeForExport(objects.map { it.rawIcs }) }
        return text to objects.size
    }

    private suspend fun insertResource(calendarId: Long, uid: String, ics: String) {
        val index = withContext(Dispatchers.Default) { IcsCalendar.indexFields(ics) }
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

    private suspend fun saveResource(existing: CalendarObjectEntity, ics: String) {
        val index = withContext(Dispatchers.Default) { IcsCalendar.indexFields(ics) }
        database.calendarObjectDao().update(
            existing.copy(
                rawIcs = ics,
                dtStartUtcMillis = index.dtStartUtcMillis,
                dtEndUtcMillis = index.dtEndUtcMillis,
                isRecurring = index.isRecurring,
                // Jede inhaltliche Änderung muss hochgeladen werden – auch bei Terminen ohne href.
                dirty = true,
                updatedAtLocal = System.currentTimeMillis(),
            ),
        )
    }

    private companion object {
        const val DEFAULT_COLOR_ARGB = 0xFF757575.toInt()

        /** Ganztägige und zonenlose Termine stehen als UTC-Werte im Index, lokale Tagesgrenzen
         * weichen davon bis zu 14 Stunden ab – der SQL-Vorfilter wird deshalb um einen Tag geweitet. */
        const val PREFILTER_MARGIN_MILLIS = 86_400_000L
    }
}
