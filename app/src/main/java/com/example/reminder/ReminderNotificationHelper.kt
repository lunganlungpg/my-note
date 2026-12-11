package com.example.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.calendar.CalendarDateUtil
import com.example.calendar.CalendarItem

object ReminderNotificationHelper {
    const val CHANNEL_ID = "calendar_reminders"
    const val EXTRA_ITEM_ID = "extra_calendar_item_id"
    const val EXTRA_DATE_KEY = "extra_calendar_date_key"
    const val EXTRA_OPEN_CALENDAR_DATE = "extra_open_calendar_date"

    fun notificationIdFor(itemId: String): Int = itemId.hashCode()

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_reminders_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notification_channel_reminders_desc)
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun showReminderNotification(
        context: Context,
        item: CalendarItem,
    ): Boolean {
        ensureChannel(context)
        if (!hasNotificationPermission(context)) return false

        val notifId = notificationIdFor(item.id)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_CALENDAR_DATE, item.dateKey)
            putExtra(EXTRA_ITEM_ID, item.id)
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val doneIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            action = ReminderActionReceiver.ACTION_MARK_DONE
            putExtra(EXTRA_ITEM_ID, item.id)
        }
        val donePendingIntent = PendingIntent.getBroadcast(
            context,
            notifId xor 0x101,
            doneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snoozeIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            action = ReminderActionReceiver.ACTION_SNOOZE_15M
            putExtra(EXTRA_ITEM_ID, item.id)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            notifId xor 0x202,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val timeText = CalendarDateUtil.formatTimeRange(item.timeMinutes, item.endTimeMinutes)
        val dueLabel = CalendarDateUtil.formatDueBadge(item.dateKey)
        val metaLine = buildString {
            append("$dueLabel · $timeText · ${item.priority.label} priority")
            if (item.description.isNotBlank()) {
                append("\n")
                append(item.description)
            }
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_reminder_bell)
            .setContentTitle("${item.kind.label}: ${item.title}")
            .setContentText("$dueLabel · $timeText")
            .setStyle(NotificationCompat.BigTextStyle().bigText(metaLine))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(0, context.getString(R.string.action_mark_done), donePendingIntent)
            .addAction(0, context.getString(R.string.action_snooze_15m), snoozePendingIntent)
            .build()

        return runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
            true
        }.getOrDefault(false)
    }

    fun cancelNotification(context: Context, itemId: String) {
        NotificationManagerCompat.from(context).cancel(notificationIdFor(itemId))
    }
}

