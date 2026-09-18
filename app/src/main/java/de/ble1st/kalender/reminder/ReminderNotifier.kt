package de.ble1st.kalender.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import de.ble1st.kalender.MainActivity
import de.ble1st.kalender.R
import de.ble1st.kalender.data.EventDates
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

class ReminderNotifier(private val context: Context) {

    fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.notification_channel_reminders), NotificationManager.IMPORTANCE_HIGH)
        manager.createNotificationChannel(channel)
    }

    fun show(trigger: ReminderTrigger, zone: ZoneId) {
        val occurrence = trigger.occurrence
        val title = occurrence.title.ifBlank { context.getString(R.string.notification_public_title) }
        val intent = Intent().apply {
            putExtra(ReminderActionReceiver.EXTRA_NOTIFICATION_ID, trigger.notificationId)
            putExtra(ReminderActionReceiver.EXTRA_TITLE, title)
            putExtra(ReminderActionReceiver.EXTRA_START_MILLIS, occurrence.startUtcMillis)
            putExtra(ReminderActionReceiver.EXTRA_END_MILLIS, occurrence.endUtcMillis)
            putExtra(ReminderActionReceiver.EXTRA_ALL_DAY, occurrence.allDay)
        }
        showInternal(trigger.notificationId, title, occurrence.startUtcMillis, occurrence.endUtcMillis, occurrence.allDay, zone, intent)
    }
    
    fun showSnoozed(intent: Intent) {
        val notificationId = intent.getIntExtra(ReminderActionReceiver.EXTRA_NOTIFICATION_ID, -1)
        val title = intent.getStringExtra(ReminderActionReceiver.EXTRA_TITLE) ?: return
        val startMillis = intent.getLongExtra(ReminderActionReceiver.EXTRA_START_MILLIS, 0)
        val endMillis = intent.getLongExtra(ReminderActionReceiver.EXTRA_END_MILLIS, 0)
        val allDay = intent.getBooleanExtra(ReminderActionReceiver.EXTRA_ALL_DAY, false)
        val zone = ZoneId.systemDefault()
        showInternal(notificationId, title, startMillis, endMillis, allDay, zone, intent)
    }

    private fun showInternal(
        notificationId: Int,
        title: String,
        startMillis: Long,
        endMillis: Long,
        allDay: Boolean,
        zone: ZoneId,
        baseIntent: Intent
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel()
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        
        val dismissIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            putExtras(baseIntent)
            action = ReminderActionReceiver.ACTION_DISMISS
        }
        val dismissPending = PendingIntent.getBroadcast(
            context,
            notificationId,
            dismissIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        
        val snoozeIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            putExtras(baseIntent)
            action = ReminderActionReceiver.ACTION_SNOOZE
        }
        val snoozePending = PendingIntent.getBroadcast(
            context,
            notificationId,
            snoozeIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_reminder)
            .setContentTitle(context.getString(R.string.notification_public_title))
            .build()
            
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_reminder)
            .setContentTitle(title)
            .setContentText(whenText(startMillis, endMillis, allDay, zone))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .addAction(0, "Snooze 10m", snoozePending)
            .addAction(0, "Dismiss", dismissPending)
            .build()
            
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.notify(notificationId, notification)
        }
    }

    private fun whenText(startMillis: Long, endMillis: Long, allDay: Boolean, zone: ZoneId): String {
        val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.GERMAN)
        if (allDay) return context.getString(R.string.day_agenda_all_day) + ", " + EventDates.utcDate(startMillis).format(dateFormat)
        val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.GERMAN)
        val start = Instant.ofEpochMilli(startMillis).atZone(zone)
        val end = Instant.ofEpochMilli(endMillis).atZone(zone)
        return "${start.format(dateFormat)}, ${start.format(timeFormat)} – ${end.format(timeFormat)}"
    }

    companion object {
        const val CHANNEL_ID = "reminders"
    }
}
