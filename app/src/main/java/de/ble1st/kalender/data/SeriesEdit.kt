package de.ble1st.kalender.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

data class EventTimes(val startUtcMillis: Long, val endUtcMillis: Long, val allDay: Boolean)

/**
 * „Alle Termine der Serie“ bearbeiten, obwohl ein einzelnes Vorkommen geöffnet wurde: Die Änderung
 * gegenüber dem angezeigten Vorkommen wird in Wall-Zeit auf den Serienbeginn übertragen, damit die
 * Serie nicht auf das Datum des geöffneten Vorkommens springt.
 */
object SeriesEdit {

    fun seriesTimes(master: EventTimes, displayed: EventTimes, edited: EventTimes, zone: ZoneId): EventTimes {
        if (edited == displayed) return master

        val startDelta = Duration.between(wall(displayed.startUtcMillis, displayed.allDay, zone), wall(edited.startUtcMillis, edited.allDay, zone))
        val newStart = wall(master.startUtcMillis, master.allDay, zone).plus(startDelta)

        val editedDuration = wallDuration(edited, zone)
        val keepMasterDuration = edited.allDay == displayed.allDay && editedDuration == wallDuration(displayed, zone)
        val newEnd = newStart.plus(if (keepMasterDuration) wallDuration(master, zone) else editedDuration)

        return if (edited.allDay) {
            val startDate = newStart.toLocalDate()
            val endDate = maxOf(newEnd.toLocalDate(), startDate.plusDays(1))
            EventTimes(EventDates.utcMidnightMillis(startDate), EventDates.utcMidnightMillis(endDate), true)
        } else {
            EventTimes(newStart.atZone(zone).toInstant().toEpochMilli(), newEnd.atZone(zone).toInstant().toEpochMilli(), false)
        }
    }

    private fun wall(millis: Long, allDay: Boolean, zone: ZoneId): LocalDateTime =
        if (allDay) EventDates.utcDate(millis).atStartOfDay() else Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()

    private fun wallDuration(times: EventTimes, zone: ZoneId): Duration =
        Duration.between(wall(times.startUtcMillis, times.allDay, zone), wall(times.endUtcMillis, times.allDay, zone))
}
