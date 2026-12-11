package com.example.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.local.AppDatabase
import com.example.data.local.CalendarRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val itemId = intent.getStringExtra(ReminderNotificationHelper.EXTRA_ITEM_ID) ?: return
        val action = intent.action ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appContext = context.applicationContext
                val db = AppDatabase.getInstance(appContext)
                val repo = CalendarRepository(db.calendarItemDao())
                when (action) {
                    ACTION_MARK_DONE -> {
                        repo.markCompleted(itemId)
                        ReminderScheduler.cancel(appContext, itemId)
                        ReminderNotificationHelper.cancelNotification(appContext, itemId)
                    }
                    ACTION_SNOOZE_15M -> {
                        val updated = repo.snoozeReminder(itemId, delayMinutes = 15)
                        ReminderNotificationHelper.cancelNotification(appContext, itemId)
                        if (updated != null) {
                            ReminderScheduler.schedule(appContext, updated)
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_MARK_DONE = "com.example.reminder.ACTION_MARK_DONE"
        const val ACTION_SNOOZE_15M = "com.example.reminder.ACTION_SNOOZE_15M"
    }
}

