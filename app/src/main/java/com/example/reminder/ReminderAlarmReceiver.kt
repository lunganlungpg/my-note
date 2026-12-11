package com.example.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.local.AppDatabase
import com.example.data.local.CalendarRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val itemId = intent.getStringExtra(ReminderNotificationHelper.EXTRA_ITEM_ID) ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getInstance(context.applicationContext)
                val repo = CalendarRepository(db.calendarItemDao())
                val item = repo.getItemById(itemId)
                if (item != null && item.reminderEnabled && !item.isSolvedOrDone) {
                    ReminderNotificationHelper.showReminderNotification(context.applicationContext, item)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

