package de.ble1st.kalender.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "caldav_accounts")
data class CalDavAccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serverUrl: String,
    val username: String,
    val principalUrl: String,
    val calendarHomeSetUrl: String,
    val displayName: String,
    /** Stillgelegt (Audit 2026-09-23, M6): Klartext-HTTP wird nicht mehr unterstützt und dieses Feld
     * nirgends mehr gelesen. Die Spalte bleibt nur, damit bestehende Datenbanken (Schema v2) ohne
     * weitere Migration unverändert öffnen; neue Konten schreiben immer false. */
    val cleartextConfirmed: Boolean = false,
)

@Entity(
    tableName = "calendars",
    foreignKeys = [
        ForeignKey(
            entity = CalDavAccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("accountId")],
)
data class CalendarEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** null = lokaler, nicht synchronisierter Kalender. */
    val accountId: Long? = null,
    val displayName: String,
    val colorArgb: Int,
    val url: String? = null,
    val ctag: String? = null,
)

/**
 * Speichert die komplette iCalendar-Ressource als Rohtext (Master-VEVENT plus eventuelle
 * RECURRENCE-ID-Override-VEVENTs mit gleicher UID) statt sie in ein eigenes Occurrence-Schema zu
 * zerlegen. Wiederholungen/Ausnahmen werden erst beim Anzeigen eines Zeitraums von ical4j
 * aufgelöst – kein selbst geschriebener RRULE-Code. [dtStartUtcMillis]/[dtEndUtcMillis]/
 * [isRecurring] sind reine SQL-Vorfilter-Spalten (aus [rawIcs] abgeleitet), keine eigenständige
 * Interpretation der Terminlogik.
 */
@Entity(
    tableName = "calendar_objects",
    foreignKeys = [
        ForeignKey(
            entity = CalendarEntity::class,
            parentColumns = ["id"],
            childColumns = ["calendarId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    // href unique (NULL ausgenommen, SQLite erlaubt mehrere NULLs in einem UNIQUE-Index): verhindert
    // doppelte Zeilen für dieselbe Server-Ressource, falls periodischer und manueller Sync doch
    // einmal überlappen sollten (siehe SyncScheduler/CalDavSyncEngine).
    indices = [Index("calendarId"), Index("uid"), Index("href", unique = true)],
)
data class CalendarObjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val calendarId: Long,
    /** null für lokale, nie synchronisierte Objekte. */
    val href: String? = null,
    val etag: String? = null,
    val uid: String,
    val rawIcs: String,
    val dtStartUtcMillis: Long,
    val dtEndUtcMillis: Long?,
    val isRecurring: Boolean,
    val dirty: Boolean = false,
    val deletedPendingSync: Boolean = false,
    val updatedAtLocal: Long = System.currentTimeMillis(),
)
