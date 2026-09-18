package de.ble1st.kalender.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.ble1st.kalender.KalenderApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Nicht exportiert: nur der eigene AlarmManager-PendingIntent erreicht ihn. */
class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REMINDER_ALARM) return
        rescheduleAsync(context)
    }

    companion object {
        const val ACTION_REMINDER_ALARM = "de.ble1st.kalender.action.REMINDER_ALARM"
    }
}

/** Plant nach Neustart, App-Update, Zeit-/Zeitzonenänderung oder geänderter Exact-Alarm-Freigabe neu.
 * Exportiert, weil das System diese Broadcasts sendet; alle Aktionen sind geschützte
 * System-Broadcasts, die keine andere App auslösen kann – andere Aktionen werden ignoriert. */
class ReminderRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in HANDLED_ACTIONS) return
        rescheduleAsync(context)
    }

    private companion object {
        val HANDLED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
        )
    }
}

private fun BroadcastReceiver.rescheduleAsync(context: Context) {
    val app = context.applicationContext as KalenderApp
    val pending = goAsync()
    CoroutineScope(Dispatchers.Default).launch {
        try {
            runCatching { app.reminderScheduler.reschedule() }
        } finally {
            pending.finish()
        }
    }
}
