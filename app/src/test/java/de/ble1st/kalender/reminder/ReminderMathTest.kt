package de.ble1st.kalender.reminder

import de.ble1st.kalender.data.EventOccurrence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class ReminderMathTest {
    private val zone = ZoneOffset.UTC

    private fun occurrence(startMillis: Long, minutes: List<Int>) = EventOccurrence(
        calendarObjectId = 1,
        calendarId = 1,
        calendarColorArgb = 0,
        uid = "u",
        title = "t",
        location = null,
        description = null,
        startUtcMillis = startMillis,
        endUtcMillis = startMillis + 3_600_000L,
        allDay = false,
        reminderMinutes = minutes,
    )

    @Test
    fun `triggers fire the configured minutes before start`() {
        val start = 1_000_000_000_000L
        val triggers = ReminderMath.triggers(listOf(occurrence(start, listOf(15))), zone)
        assertEquals(1, triggers.size)
        assertEquals(start - 15 * 60_000L, triggers.first().triggerMillis)
    }

    @Test
    fun `plan finds triggers due since the last check and reports the next one`() {
        val now = 1_000_000_000_000L
        val due = ReminderTrigger(now - 30_000L, occurrence(now, emptyList()), 5)
        val upcoming = ReminderTrigger(now + 60_000L, occurrence(now, emptyList()), 5)

        val plan = ReminderMath.plan(listOf(due, upcoming), lastCheckMillis = now - 60_000L, nowMillis = now, maxLateMillis = 3_600_000L)

        assertEquals(listOf(due), plan.due)
        assertEquals(now + 60_000L, plan.nextTriggerMillis)
    }

    @Test
    fun `plan clamps how far back it looks so a long outage doesn't flood old reminders`() {
        val now = 1_000_000_000_000L
        val longAgo = now - 10 * 3_600_000L
        val twoHoursOld = ReminderTrigger(now - 2 * 3_600_000L, occurrence(now, emptyList()), 5)

        val plan = ReminderMath.plan(listOf(twoHoursOld), lastCheckMillis = longAgo, nowMillis = now, maxLateMillis = 3_600_000L)

        assertTrue(plan.due.isEmpty())
    }

    @Test
    fun `the very first run never fires reminders that are already in the past`() {
        val now = 1_000_000_000_000L
        val alreadyPast = ReminderTrigger(now - 1_000L, occurrence(now, emptyList()), 5)

        val plan = ReminderMath.plan(listOf(alreadyPast), lastCheckMillis = null, nowMillis = now, maxLateMillis = 3_600_000L)

        assertTrue(plan.due.isEmpty())
    }
}
