package com.example.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.calendar.CalendarItem
import com.example.data.local.CalendarRepository

object ReminderScheduler {

    private const val PAST_GRACE_MS = 60_000L

    fun schedule(
        context: Context,
        item: CalendarItem,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        val triggerAt = item.reminderAtMillis
        if (!item.reminderEnabled || item.isSolvedOrDone || triggerAt == null) {
            cancel(context, item.id)
            return false
        }
        if (triggerAt < nowMillis - PAST_GRACE_MS) {
            cancel(context, item.id)
            return false
        }
        val effectiveTrigger = maxOf(triggerAt, nowMillis + 1_000L)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val pendingIntent = buildAlarmPendingIntent(
            context = context,
            itemId = item.id,
            dateKey = item.dateKey,
            flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return false

        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }

        return runCatching {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    effectiveTrigger,
                    pendingIntent,
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    effectiveTrigger,
                    pendingIntent,
                )
            }
            true
        }.getOrDefault(false)
    }

    fun cancel(context: Context, itemId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val existing = buildAlarmPendingIntent(
            context = context,
            itemId = itemId,
            dateKey = "",
            flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(existing)
        existing.cancel()
    }

    suspend fun rescheduleAllPending(
        context: Context,
        repository: CalendarRepository,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val items = repository.getPendingReminders(nowMillis - PAST_GRACE_MS)
        for (item in items) {
            schedule(context, item, nowMillis)
        }
    }

    private fun buildAlarmPendingIntent(
        context: Context,
        itemId: String,
        dateKey: String,
        flags: Int,
    ): PendingIntent? {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            putExtra(ReminderNotificationHelper.EXTRA_ITEM_ID, itemId)
            putExtra(ReminderNotificationHelper.EXTRA_DATE_KEY, dateKey)
        }
        return PendingIntent.getBroadcast(
            context,
            itemId.hashCode(),
            intent,
            flags,
        )
    }
}

