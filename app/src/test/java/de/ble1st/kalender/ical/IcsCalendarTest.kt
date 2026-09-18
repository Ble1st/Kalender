package de.ble1st.kalender.ical

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class IcsCalendarTest {

    private fun icsWith(vararg lines: String): String = buildString {
        append("BEGIN:VCALENDAR\r\n")
        append("VERSION:2.0\r\n")
        append("PRODID:-//test//test//DE\r\n")
        lines.forEach { append(it).append("\r\n") }
        append("END:VCALENDAR\r\n")
    }

    private fun vevent(vararg extra: String): String = buildString {
        append("BEGIN:VEVENT\r\n")
        append("UID:test-uid-1\r\n")
        append("DTSTAMP:20260101T000000Z\r\n")
        extra.forEach { append(it).append("\r\n") }
        append("END:VEVENT") // kein abschließendes \r\n – icsWith() fügt das selbst an, sonst entsteht eine Leerzeile
    }

    private fun millisAt(iso: String): Long = ZonedDateTime.parse(iso).withZoneSameInstant(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun draft(
        title: String = "Termin",
        location: String? = null,
        description: String? = null,
        startUtcMillis: Long,
        endUtcMillis: Long,
        allDay: Boolean = false,
        repeat: RepeatRule = RepeatRule.NONE,
        repeatUntilUtcMillis: Long? = null,
        reminderMinutes: Int? = null,
        recurrenceChanged: Boolean = true,
        reminderChanged: Boolean = true,
    ) = EventDraft(
        title = title,
        location = location,
        description = description,
        startUtcMillis = startUtcMillis,
        endUtcMillis = endUtcMillis,
        allDay = allDay,
        repeat = repeat,
        repeatUntilUtcMillis = repeatUntilUtcMillis,
        reminderMinutes = reminderMinutes,
        recurrenceChanged = recurrenceChanged,
        reminderChanged = reminderChanged,
    )

    @Test
    fun `daily recurrence produces one occurrence per day in range`() {
        val ics = icsWith(
            vevent(
                "DTSTART:20260601T090000Z",
                "DTEND:20260601T100000Z",
                "SUMMARY:Daily Standup",
                "RRULE:FREQ=DAILY;COUNT=5",
            ),
        )
        val occurrences = IcsCalendar.expandOccurrences(
            ics,
            millisAt("2026-06-01T00:00:00Z"),
            millisAt("2026-06-10T00:00:00Z"),
        )
        assertEquals(5, occurrences.size)
        assertEquals("Daily Standup", occurrences.first().title)
        assertTrue(occurrences.all { !it.allDay })
    }

    @Test
    fun `weekly BYDAY recurrence only produces occurrences on the selected weekdays`() {
        val ics = icsWith(
            vevent(
                "DTSTART:20260601T080000Z", // Montag
                "DTEND:20260601T083000Z",
                "SUMMARY:Sport",
                "RRULE:FREQ=WEEKLY;BYDAY=MO,WE,FR;COUNT=6",
            ),
        )
        val occurrences = IcsCalendar.expandOccurrences(
            ics,
            millisAt("2026-06-01T00:00:00Z"),
            millisAt("2026-06-30T00:00:00Z"),
        )
        assertEquals(6, occurrences.size)
        occurrences.forEach { occ ->
            val dayOfWeek = java.time.Instant.ofEpochMilli(occ.startUtcMillis).atZone(ZoneOffset.UTC).dayOfWeek
            assertTrue(dayOfWeek in setOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.WEDNESDAY, java.time.DayOfWeek.FRIDAY))
        }
    }

    @Test
    fun `monthly recurrence advances by month`() {
        val ics = icsWith(
            vevent(
                "DTSTART:20260115T120000Z",
                "DTEND:20260115T130000Z",
                "SUMMARY:Miete",
                "RRULE:FREQ=MONTHLY;COUNT=3",
            ),
        )
        val occurrences = IcsCalendar.expandOccurrences(
            ics,
            millisAt("2026-01-01T00:00:00Z"),
            millisAt("2026-12-31T00:00:00Z"),
        )
        assertEquals(3, occurrences.size)
        val months = occurrences.map { java.time.Instant.ofEpochMilli(it.startUtcMillis).atZone(ZoneOffset.UTC).monthValue }.sorted()
        assertEquals(listOf(1, 2, 3), months)
    }

    @Test
    fun `EXDATE removes a single occurrence from a daily recurrence`() {
        val ics = icsWith(
            vevent(
                "DTSTART:20260601T090000Z",
                "DTEND:20260601T100000Z",
                "SUMMARY:Daily",
                "RRULE:FREQ=DAILY;COUNT=5",
                "EXDATE:20260603T090000Z",
            ),
        )
        val occurrences = IcsCalendar.expandOccurrences(
            ics,
            millisAt("2026-06-01T00:00:00Z"),
            millisAt("2026-06-10T00:00:00Z"),
        )
        assertEquals(4, occurrences.size)
        val excludedDay = millisAt("2026-06-03T09:00:00Z")
        assertTrue(occurrences.none { it.startUtcMillis == excludedDay })
    }

    @Test
    fun `override VEVENT with RECURRENCE-ID replaces the matching occurrence`() {
        val ics = icsWith(
            vevent(
                "DTSTART:20260601T090000Z",
                "DTEND:20260601T100000Z",
                "SUMMARY:Daily",
                "RRULE:FREQ=DAILY;COUNT=3",
            ),
            "BEGIN:VEVENT\r\nUID:test-uid-1\r\nDTSTAMP:20260101T000000Z\r\n" +
                "RECURRENCE-ID:20260602T090000Z\r\nDTSTART:20260602T113000Z\r\nDTEND:20260602T123000Z\r\n" +
                "SUMMARY:Daily (verschoben)\r\nEND:VEVENT",
        )
        val occurrences = IcsCalendar.expandOccurrences(
            ics,
            millisAt("2026-06-01T00:00:00Z"),
            millisAt("2026-06-10T00:00:00Z"),
        )
        assertEquals(3, occurrences.size)
        val moved = occurrences.first { it.startUtcMillis == millisAt("2026-06-02T11:30:00Z") }
        assertEquals("Daily (verschoben)", moved.title)
    }

    @Test
    fun `buildNewEventIcs and expandOccurrences round trip a single non-recurring event`() {
        val start = millisAt("2026-07-01T14:00:00Z")
        val end = millisAt("2026-07-01T15:00:00Z")
        val ics = IcsCalendar.buildNewEventIcs(
            draft(
                title = "Zahnarzt",
                location = "Praxis Mustermann",
                description = "Kontrolle",
                startUtcMillis = start,
                endUtcMillis = end,
            ),
            zone = ZoneOffset.UTC,
        )
        val occurrences = IcsCalendar.expandOccurrences(ics, millisAt("2026-06-30T00:00:00Z"), millisAt("2026-07-02T00:00:00Z"), ZoneOffset.UTC)
        assertEquals(1, occurrences.size)
        assertEquals("Zahnarzt", occurrences.first().title)
        assertEquals("Praxis Mustermann", occurrences.first().location)
        assertEquals(start, occurrences.first().startUtcMillis)
        assertEquals(end, occurrences.first().endUtcMillis)

        val index = IcsCalendar.indexFields(ics)
        assertEquals(start, index.dtStartUtcMillis)
        assertTrue(!index.isRecurring)
    }

    @Test
    fun `buildNewEventIcs with weekly repeat and until produces a bounded RRULE`() {
        val start = millisAt("2026-07-06T09:00:00Z")
        val end = millisAt("2026-07-06T10:00:00Z")
        val until = millisAt("2026-07-27T23:59:59Z")
        val ics = IcsCalendar.buildNewEventIcs(
            draft(
                title = "Wöchentliches Meeting",
                startUtcMillis = start,
                endUtcMillis = end,
                repeat = RepeatRule.WEEKLY,
                repeatUntilUtcMillis = until,
            ),
            zone = ZoneOffset.UTC,
        )
        assertTrue(IcsCalendar.indexFields(ics, ZoneOffset.UTC).isRecurring)
        val occurrences = IcsCalendar.expandOccurrences(ics, start, millisAt("2026-08-15T00:00:00Z"), ZoneOffset.UTC)
        assertTrue(occurrences.size in 3..4)
    }

    @Test
    fun `masterInfo reflects title location description and simple frequency`() {
        val ics = icsWith(
            vevent(
                "DTSTART:20260601T090000Z",
                "DTEND:20260601T100000Z",
                "SUMMARY:Team-Meeting",
                "LOCATION:Raum 3",
                "DESCRIPTION:Wochenrückblick",
                "RRULE:FREQ=MONTHLY;COUNT=2",
            ),
        )
        val info = IcsCalendar.masterInfo(ics)
        assertEquals("Team-Meeting", info?.title)
        assertEquals("Raum 3", info?.location)
        assertEquals("Wochenrückblick", info?.description)
        assertEquals(RepeatRule.MONTHLY, info?.repeat)
    }

    @Test
    fun `masterInfo reads UNTIL from RRULE so editing a bounded recurrence keeps its end date`() {
        val ics = icsWith(
            vevent(
                "DTSTART:20260601T090000Z",
                "DTEND:20260601T100000Z",
                "SUMMARY:Sport",
                "RRULE:FREQ=WEEKLY;UNTIL=20260801T000000Z",
            ),
        )
        val info = IcsCalendar.masterInfo(ics)
        assertEquals(RepeatRule.WEEKLY, info?.repeat)
        assertEquals(millisAt("2026-08-01T00:00:00Z"), info?.repeatUntilUtcMillis)
    }

    @Test
    fun `masterInfo returns null UNTIL when the RRULE has none`() {
        val ics = icsWith(
            vevent(
                "DTSTART:20260601T090000Z",
                "DTEND:20260601T100000Z",
                "SUMMARY:Sport",
                "RRULE:FREQ=WEEKLY;COUNT=6",
            ),
        )
        val info = IcsCalendar.masterInfo(ics)
        assertEquals(null, info?.repeatUntilUtcMillis)
    }

    @Test
    fun `buildNewEventIcs with until round trips through masterInfo`() {
        val start = millisAt("2026-07-06T09:00:00Z")
        val end = millisAt("2026-07-06T10:00:00Z")
        val until = millisAt("2026-07-27T23:59:59Z")
        val ics = IcsCalendar.buildNewEventIcs(
            draft(
                title = "Wöchentliches Meeting",
                startUtcMillis = start,
                endUtcMillis = end,
                repeat = RepeatRule.WEEKLY,
                repeatUntilUtcMillis = until,
            ),
            zone = ZoneOffset.UTC,
        )
        val info = IcsCalendar.masterInfo(ics, ZoneOffset.UTC)
        assertEquals(until, info?.repeatUntilUtcMillis)
    }

    @Test
    fun `all-day event round trips as a LocalDate without time component`() {
        val start = millisAt("2026-09-01T00:00:00Z")
        val end = millisAt("2026-09-02T00:00:00Z")
        val ics = IcsCalendar.buildNewEventIcs(
            draft(title = "Feiertag", startUtcMillis = start, endUtcMillis = end, allDay = true),
            zone = ZoneOffset.UTC,
        )
        val occurrences = IcsCalendar.expandOccurrences(ics, start, end, ZoneOffset.UTC)
        assertEquals(1, occurrences.size)
        assertTrue(occurrences.first().allDay)
        assertEquals(start, occurrences.first().startUtcMillis)
    }

    @Test
    fun `weekly series across a DST transition keeps 9am wall time in Europe Berlin`() {
        val zone = java.time.ZoneId.of("Europe/Berlin")
        val start = ZonedDateTime.of(2026, 3, 16, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val end = ZonedDateTime.of(2026, 3, 16, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val ics = IcsCalendar.buildNewEventIcs(draft(title = "Sport", startUtcMillis = start, endUtcMillis = end, repeat = RepeatRule.WEEKLY), zone = zone)

        val rangeStart = ZonedDateTime.of(2026, 3, 1, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        val rangeEnd = ZonedDateTime.of(2026, 4, 15, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        val occurrences = IcsCalendar.expandOccurrences(ics, rangeStart, rangeEnd, zone)
        assertTrue(occurrences.size >= 4)
        occurrences.forEach { occ ->
            val wall = java.time.Instant.ofEpochMilli(occ.startUtcMillis).atZone(zone)
            assertEquals(9, wall.hour)
            assertEquals(0, wall.minute)
        }

        // Europe/Berlin wechselt 2026 am letzten Sonntag im März (29.) von UTC+1 auf UTC+2 – die
        // UTC-Millis der Vorkommen davor/danach müssen sich deshalb um eine Stunde unterscheiden.
        val dstBoundary = ZonedDateTime.of(2026, 3, 29, 3, 0, 0, 0, zone).toInstant().toEpochMilli()
        val beforeDst = occurrences.first { it.startUtcMillis < dstBoundary }
        val afterDst = occurrences.first { it.startUtcMillis >= dstBoundary }
        val beforeOffset = java.time.Instant.ofEpochMilli(beforeDst.startUtcMillis).atZone(zone).offset
        val afterOffset = java.time.Instant.ofEpochMilli(afterDst.startUtcMillis).atZone(zone).offset
        assertTrue(beforeOffset != afterOffset)
    }

    @Test
    fun `withUpdatedMaster keeps BYDAY and EXDATE when the recurrence itself is unchanged`() {
        val ics = icsWith(
            vevent(
                "DTSTART:20260601T080000Z",
                "DTEND:20260601T083000Z",
                "SUMMARY:Sport",
                "RRULE:FREQ=WEEKLY;BYDAY=MO,WE,FR;COUNT=10",
                "EXDATE:20260603T080000Z",
            ),
        )
        val existing = IcsCalendar.masterInfo(ics, ZoneOffset.UTC)!!
        val updated = IcsCalendar.withUpdatedMaster(
            ics,
            draft(
                title = "Sport (neu)",
                startUtcMillis = existing.startUtcMillis,
                endUtcMillis = existing.endUtcMillis,
                repeat = existing.repeat,
                recurrenceChanged = false,
            ),
            ZoneOffset.UTC,
        )
        assertTrue(updated.contains("BYDAY=MO,WE,FR"))
        assertTrue(updated.contains("EXDATE"))
        assertEquals("Sport (neu)", IcsCalendar.masterInfo(updated, ZoneOffset.UTC)?.title)
    }

    @Test
    fun `withOccurrenceRemoved excludes exactly one instance via EXDATE`() {
        val ics = icsWith(vevent("DTSTART:20260601T090000Z", "DTEND:20260601T100000Z", "SUMMARY:Daily", "RRULE:FREQ=DAILY;COUNT=5"))
        val instance = millisAt("2026-06-03T09:00:00Z")
        val updated = IcsCalendar.withOccurrenceRemoved(ics, instance, ZoneOffset.UTC)
        val occurrences = IcsCalendar.expandOccurrences(updated, millisAt("2026-06-01T00:00:00Z"), millisAt("2026-06-10T00:00:00Z"), ZoneOffset.UTC)
        assertEquals(4, occurrences.size)
        assertTrue(occurrences.none { it.startUtcMillis == instance })
    }

    @Test
    fun `withOccurrenceOverride changes only the targeted instance`() {
        val ics = icsWith(vevent("DTSTART:20260601T090000Z", "DTEND:20260601T100000Z", "SUMMARY:Daily", "RRULE:FREQ=DAILY;COUNT=5"))
        val instance = millisAt("2026-06-03T09:00:00Z")
        val newStart = millisAt("2026-06-03T14:00:00Z")
        val newEnd = millisAt("2026-06-03T15:00:00Z")
        val updated = IcsCalendar.withOccurrenceOverride(
            ics,
            instance,
            draft(title = "Daily (verschoben)", startUtcMillis = newStart, endUtcMillis = newEnd),
            ZoneOffset.UTC,
        )
        val occurrences = IcsCalendar.expandOccurrences(updated, millisAt("2026-06-01T00:00:00Z"), millisAt("2026-06-10T00:00:00Z"), ZoneOffset.UTC)
        assertEquals(5, occurrences.size)
        val moved = occurrences.first { it.title == "Daily (verschoben)" }
        assertEquals(newStart, moved.startUtcMillis)
        assertEquals(4, occurrences.count { it.title != "Daily (verschoben)" })
    }

    @Test
    fun `a cancelled override hides just that one occurrence`() {
        val ics = icsWith(
            vevent("DTSTART:20260601T090000Z", "DTEND:20260601T100000Z", "SUMMARY:Daily", "RRULE:FREQ=DAILY;COUNT=3"),
            "BEGIN:VEVENT\r\nUID:test-uid-1\r\nDTSTAMP:20260101T000000Z\r\n" +
                "RECURRENCE-ID:20260602T090000Z\r\nDTSTART:20260602T090000Z\r\nDTEND:20260602T100000Z\r\n" +
                "SUMMARY:Daily\r\nSTATUS:CANCELLED\r\nEND:VEVENT",
        )
        val occurrences = IcsCalendar.expandOccurrences(ics, millisAt("2026-06-01T00:00:00Z"), millisAt("2026-06-10T00:00:00Z"), ZoneOffset.UTC)
        assertEquals(2, occurrences.size)
    }
}
