package de.ble1st.kalender.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CalDavAccountDao {
    @Query("SELECT * FROM caldav_accounts LIMIT 1")
    fun observeAccount(): Flow<CalDavAccountEntity?>

    @Query("SELECT * FROM caldav_accounts LIMIT 1")
    suspend fun getAccount(): CalDavAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: CalDavAccountEntity): Long

    @Delete
    suspend fun delete(account: CalDavAccountEntity)
}

@Dao
interface CalendarDao {
    @Query("SELECT * FROM calendars ORDER BY displayName")
    fun observeCalendars(): Flow<List<CalendarEntity>>

    @Query("SELECT * FROM calendars ORDER BY displayName")
    suspend fun all(): List<CalendarEntity>

    @Query("SELECT * FROM calendars WHERE accountId = :accountId")
    suspend fun forAccount(accountId: Long): List<CalendarEntity>

    @Query("SELECT * FROM calendars WHERE accountId IS NULL")
    suspend fun localCalendars(): List<CalendarEntity>

    @Query("SELECT * FROM calendars WHERE id = :id")
    suspend fun getById(id: Long): CalendarEntity?

    @Query("SELECT * FROM calendars WHERE accountId = :accountId AND url = :url LIMIT 1")
    suspend fun findByUrl(accountId: Long, url: String): CalendarEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(calendar: CalendarEntity): Long

    @Update
    suspend fun update(calendar: CalendarEntity)

    @Delete
    suspend fun delete(calendar: CalendarEntity)
}

@Dao
interface CalendarObjectDao {
    @Query(
        "SELECT * FROM calendar_objects WHERE calendarId IN (:calendarIds) AND deletedPendingSync = 0 " +
            "AND (isRecurring = 1 OR (dtStartUtcMillis <= :rangeEndMillis AND (dtEndUtcMillis IS NULL OR dtEndUtcMillis >= :rangeStartMillis)))",
    )
    fun observeInRange(calendarIds: List<Long>, rangeStartMillis: Long, rangeEndMillis: Long): Flow<List<CalendarObjectEntity>>

    @Query(
        "SELECT * FROM calendar_objects WHERE calendarId IN (:calendarIds) AND deletedPendingSync = 0 " +
            "AND (isRecurring = 1 OR (dtStartUtcMillis <= :rangeEndMillis AND (dtEndUtcMillis IS NULL OR dtEndUtcMillis >= :rangeStartMillis)))",
    )
    suspend fun inRange(calendarIds: List<Long>, rangeStartMillis: Long, rangeEndMillis: Long): List<CalendarObjectEntity>

    @Query("SELECT * FROM calendar_objects WHERE deletedPendingSync = 0")
    suspend fun allActive(): List<CalendarObjectEntity>

    @Query("SELECT * FROM calendar_objects WHERE calendarId = :calendarId AND uid = :uid AND deletedPendingSync = 0 LIMIT 1")
    suspend fun findByUid(calendarId: Long, uid: String): CalendarObjectEntity?

    @Query("SELECT * FROM calendar_objects WHERE id = :id")
    suspend fun getById(id: Long): CalendarObjectEntity?

    @Query("SELECT * FROM calendar_objects WHERE calendarId = :calendarId")
    suspend fun forCalendar(calendarId: Long): List<CalendarObjectEntity>

    @Query("SELECT * FROM calendar_objects WHERE calendarId = :calendarId AND href = :href LIMIT 1")
    suspend fun findByHref(calendarId: Long, href: String): CalendarObjectEntity?

    @Query("SELECT * FROM calendar_objects WHERE calendarId = :calendarId AND dirty = 1 AND deletedPendingSync = 0")
    suspend fun dirtyObjects(calendarId: Long): List<CalendarObjectEntity>

    @Query("SELECT * FROM calendar_objects WHERE calendarId = :calendarId AND deletedPendingSync = 1")
    suspend fun pendingDeletions(calendarId: Long): List<CalendarObjectEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(obj: CalendarObjectEntity): Long

    @Update
    suspend fun update(obj: CalendarObjectEntity)

    @Delete
    suspend fun delete(obj: CalendarObjectEntity)
}
