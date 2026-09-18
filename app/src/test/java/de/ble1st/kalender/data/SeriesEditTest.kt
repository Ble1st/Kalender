package de.ble1st.kalender.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class SeriesEditTest {
    private val zone = ZoneId.of("Europe/Berlin")

    private fun timedAt(hour: Int, minute: Int, date: LocalDate, durationMinutes: Long): EventTimes {
        val start = ZonedDateTime.of(date, LocalTime.of(hour, minute), zone).toInstant().toEpochMilli()
        return EventTimes(start, start + durationMinutes * 60_000L, false)
    }

    @Test
    fun `moving the start time on a displayed occurrence shifts the whole series by the same wall-time delta`() {
        val master = timedAt(9, 0, LocalDate.of(2026, 6, 1), 60)
        val displayed = timedAt(9, 0, LocalDate.of(2026, 6, 15), 60)
        val edited = timedAt(10, 30, LocalDate.of(2026, 6, 15), 60)

        val result = SeriesEdit.seriesTimes(master, displayed, edited, zone)
        val resultWall = Instant.ofEpochMilli(result.startUtcMillis).atZone(zone)

        assertEquals(10, resultWall.hour)
        assertEquals(30, resultWall.minute)
        assertEquals(LocalDate.of(2026, 6, 1), resultWall.toLocalDate())
    }

    @Test
    fun `changing only the duration keeps the series start untouched`() {
        val master = timedAt(9, 0, LocalDate.of(2026, 6, 1), 60)
        val displayed = timedAt(9, 0, LocalDate.of(2026, 6, 15), 60)
        val edited = timedAt(9, 0, LocalDate.of(2026, 6, 15), 90)

        val result = SeriesEdit.seriesTimes(master, displayed, edited, zone)

        assertEquals(master.startUtcMillis, result.startUtcMillis)
        assertEquals(90 * 60_000L, result.endUtcMillis - result.startUtcMillis)
    }

    @Test
    fun `no change returns the master unchanged`() {
        val master = timedAt(9, 0, LocalDate.of(2026, 6, 1), 60)
        val displayed = timedAt(9, 0, LocalDate.of(2026, 6, 15), 60)

        val result = SeriesEdit.seriesTimes(master, displayed, displayed, zone)

        assertEquals(master, result)
    }
}
