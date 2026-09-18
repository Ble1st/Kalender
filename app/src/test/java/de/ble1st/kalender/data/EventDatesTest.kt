package de.ble1st.kalender.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class EventDatesTest {
    private val zone = ZoneId.of("Europe/Berlin")

    @Test
    fun `firstDate and lastDate for a timed event within one day`() {
        val start = ZonedDateTime.of(2026, 6, 1, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val end = ZonedDateTime.of(2026, 6, 1, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(LocalDate.of(2026, 6, 1), EventDates.firstDate(start, false, zone))
        assertEquals(LocalDate.of(2026, 6, 1), EventDates.lastDate(start, end, false, zone))
    }

    @Test
    fun `event ending exactly at midnight does not spill into the next day`() {
        val start = ZonedDateTime.of(2026, 6, 1, 22, 0, 0, 0, zone).toInstant().toEpochMilli()
        val end = ZonedDateTime.of(2026, 6, 2, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(LocalDate.of(2026, 6, 1), EventDates.lastDate(start, end, false, zone))
    }

    @Test
    fun `all-day event uses an exclusive end date`() {
        val start = EventDates.utcMidnightMillis(LocalDate.of(2026, 6, 1))
        val end = EventDates.utcMidnightMillis(LocalDate.of(2026, 6, 4))
        assertEquals(LocalDate.of(2026, 6, 1), EventDates.firstDate(start, true, zone))
        assertEquals(LocalDate.of(2026, 6, 3), EventDates.lastDate(start, end, true, zone))
    }

    @Test
    fun `datesWithin clips a multi-day event to the requested range`() {
        val start = EventDates.utcMidnightMillis(LocalDate.of(2026, 6, 1))
        val end = EventDates.utcMidnightMillis(LocalDate.of(2026, 6, 5))
        val occurrence = EventOccurrence(
            calendarObjectId = 1,
            calendarId = 1,
            calendarColorArgb = 0,
            uid = "u",
            title = "t",
            location = null,
            description = null,
            startUtcMillis = start,
            endUtcMillis = end,
            allDay = true,
        )
        val dates = EventDates.datesWithin(occurrence, LocalDate.of(2026, 6, 2), LocalDate.of(2026, 6, 3), zone)
        assertEquals(listOf(LocalDate.of(2026, 6, 2), LocalDate.of(2026, 6, 3)), dates)
    }
}
