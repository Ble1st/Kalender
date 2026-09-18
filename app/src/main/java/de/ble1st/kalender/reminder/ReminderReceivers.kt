package de.ble1st.kalender.reminder

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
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

class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (notificationId != -1) {
            manager?.cancel(notificationId)
        }

        if (intent.action == ACTION_SNOOZE) {
            val snoozeIntent = Intent(context, ReminderSnoozeReceiver::class.java).apply {
                putExtras(intent)
            }
            val pending = PendingIntent.getBroadcast(
                context, 
                notificationId, 
                snoozeIntent, 
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val alarmManager = context.getSystemService(AlarmManager::class.java)
            val snoozeTime = System.currentTimeMillis() + 10 * 60 * 1000L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarmManager?.canScheduleExactAlarms() == true) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, snoozeTime, pending)
            } else {
                alarmManager?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, snoozeTime, pending)
            }
        }
    }

    companion object {
        const val ACTION_DISMISS = "de.ble1st.kalender.action.DISMISS"
        const val ACTION_SNOOZE = "de.ble1st.kalender.action.SNOOZE"
        const val EXTRA_NOTIFICATION_ID = "notificationId"
        const val EXTRA_TITLE = "title"
        const val EXTRA_START_MILLIS = "startMillis"
        const val EXTRA_END_MILLIS = "endMillis"
        const val EXTRA_ALL_DAY = "allDay"
    }
}

class ReminderSnoozeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReminderNotifier(context).showSnoozed(intent)
    }
}
