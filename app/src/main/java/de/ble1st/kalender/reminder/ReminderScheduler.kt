package de.ble1st.kalender.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import de.ble1st.kalender.data.CalendarRepository
import de.ble1st.kalender.settings.KalenderPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

/**
 * Plant immer nur den nächsten Erinnerungszeitpunkt über AlarmManager. Beim Auslösen (und nach
 * Neustart, Zeit-/Zeitzonenänderung, Sync und jeder lokalen Änderung) wird neu berechnet: fällige
 * Erinnerungen werden angezeigt, dann der nächste Termin geplant. So braucht es keine eigene
 * Alarm-Tabelle, die mit den Terminen auseinanderlaufen könnte.
 */
class ReminderScheduler(
    private val context: Context,
    private val repository: CalendarRepository,
    private val preferences: KalenderPreferences,
    private val scope: CoroutineScope,
) {
    private val mutex = Mutex()
    private val notifier = ReminderNotifier(context)

    fun rescheduleAsync() {
        scope.launch { runCatching { reschedule() } }
    }

    suspend fun reschedule() = mutex.withLock {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val occurrences = repository.occurrencesBetween(now - MAX_LATE_MILLIS, now + LOOKAHEAD_MILLIS + MAX_REMINDER_MILLIS, zone)
        val plan = ReminderMath.plan(ReminderMath.triggers(occurrences, zone), preferences.lastReminderCheckMillis(), now, MAX_LATE_MILLIS)
        plan.due.forEach { notifier.show(it, zone) }

        val next = plan.nextTriggerMillis
        if (next != null && next <= now + LOOKAHEAD_MILLIS) {
            setAlarm(next, exact = true)
        } else {
            // Nichts in Reichweite: später erneut prüfen, ungenau reicht dafür.
            setAlarm(now + LOOKAHEAD_MILLIS, exact = false)
        }
        preferences.setLastReminderCheckMillis(now)
    }

    private fun setAlarm(atMillis: Long, exact: Boolean) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, ReminderAlarmReceiver::class.java).setAction(ReminderAlarmReceiver.ACTION_REMINDER_ALARM)
        val pendingIntent = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (exact && canScheduleExact(context)) {
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pendingIntent)
                return
            } catch (_: SecurityException) {
                // Freigabe wurde zwischen Prüfung und Aufruf entzogen – ungenau weiter.
            }
        }
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pendingIntent)
    }

    companion object {
        private const val MINUTE = 60_000L
        const val MAX_LATE_MILLIS = 60 * MINUTE
        const val LOOKAHEAD_MILLIS = 24 * 60 * MINUTE
        const val MAX_REMINDER_MILLIS = 7 * 24 * 60 * MINUTE

        fun canScheduleExact(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            return context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
        }
    }
}
