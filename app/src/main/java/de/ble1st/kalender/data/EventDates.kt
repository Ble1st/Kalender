package de.ble1st.kalender.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Kalendertage eines Termins nach der App-Konvention (siehe [de.ble1st.kalender.ical.IcsOccurrence]):
 * getimte Termine in der Gerätezeitzone, ganztägige über ihr UTC-Datum mit exklusivem Ende.
 */
object EventDates {

    fun utcMidnightMillis(date: LocalDate): Long = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    fun utcDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

    fun firstDate(startMillis: Long, allDay: Boolean, zone: ZoneId): LocalDate =
        if (allDay) utcDate(startMillis) else Instant.ofEpochMilli(startMillis).atZone(zone).toLocalDate()

    /** Letzter berührter Tag (inklusiv). Ein getimter Termin, der genau um Mitternacht endet, zählt
     * den Folgetag nicht mit. */
    fun lastDate(startMillis: Long, endMillis: Long, allDay: Boolean, zone: ZoneId): LocalDate {
        val first = firstDate(startMillis, allDay, zone)
        val last = if (allDay) {
            utcDate(endMillis).minusDays(1)
        } else {
            val end = Instant.ofEpochMilli(endMillis).atZone(zone)
            if (endMillis > startMillis && end.toLocalTime() == LocalTime.MIDNIGHT) end.toLocalDate().minusDays(1) else end.toLocalDate()
        }
        return if (last.isBefore(first)) first else last
    }

    fun covers(occurrence: EventOccurrence, date: LocalDate, zone: ZoneId): Boolean {
        val first = firstDate(occurrence.startUtcMillis, occurrence.allDay, zone)
        val last = lastDate(occurrence.startUtcMillis, occurrence.endUtcMillis, occurrence.allDay, zone)
        return !date.isBefore(first) && !date.isAfter(last)
    }

    /** Alle Tage des Termins innerhalb von [from]..[to] (inklusiv). */
    fun datesWithin(occurrence: EventOccurrence, from: LocalDate, to: LocalDate, zone: ZoneId): List<LocalDate> {
        val first = maxOf(firstDate(occurrence.startUtcMillis, occurrence.allDay, zone), from)
        val last = minOf(lastDate(occurrence.startUtcMillis, occurrence.endUtcMillis, occurrence.allDay, zone), to)
        if (first.isAfter(last)) return emptyList()
        return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
    }

    /** Beginn als Zeitpunkt – ganztägige Termine beginnen um Mitternacht in [zone]. */
    fun startInstantMillis(startMillis: Long, allDay: Boolean, zone: ZoneId): Long =
        if (allDay) utcDate(startMillis).atStartOfDay(zone).toInstant().toEpochMilli() else startMillis
}
