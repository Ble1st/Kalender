package de.ble1st.kalender.reminder

import de.ble1st.kalender.data.EventDates
import de.ble1st.kalender.data.EventOccurrence
import java.time.ZoneId

data class ReminderTrigger(val triggerMillis: Long, val occurrence: EventOccurrence, val minutesBefore: Int) {
    val notificationId: Int
        get() = listOf(occurrence.calendarObjectId, occurrence.instanceMillis ?: occurrence.startUtcMillis, minutesBefore).hashCode()
}

data class ReminderPlan(val due: List<ReminderTrigger>, val nextTriggerMillis: Long?)

object ReminderMath {

    fun triggers(occurrences: List<EventOccurrence>, zone: ZoneId): List<ReminderTrigger> = occurrences.flatMap { occ ->
        val start = EventDates.startInstantMillis(occ.startUtcMillis, occ.allDay, zone)
        occ.reminderMinutes.distinct().map { minutes -> ReminderTrigger(start - minutes * 60_000L, occ, minutes) }
    }

    /**
     * Fällig ist, was seit der letzten Prüfung ausgelöst hätte – höchstens [maxLateMillis] zurück, damit
     * nach einem langen Ausschalten keine Flut alter Erinnerungen kommt. Beim allerersten Lauf
     * ([lastCheckMillis] == null) und nach einer Zeitumstellung zurück ist nichts fällig.
     */
    fun plan(triggers: List<ReminderTrigger>, lastCheckMillis: Long?, nowMillis: Long, maxLateMillis: Long): ReminderPlan {
        val from = if (lastCheckMillis == null) nowMillis else maxOf(lastCheckMillis, nowMillis - maxLateMillis)
        val due = triggers
            .filter { it.triggerMillis > from && it.triggerMillis <= nowMillis }
            .distinctBy { it.notificationId }
            .sortedBy { it.triggerMillis }
        val next = triggers.filter { it.triggerMillis > nowMillis }.minOfOrNull { it.triggerMillis }
        return ReminderPlan(due, next)
    }
}
