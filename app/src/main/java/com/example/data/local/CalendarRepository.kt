package com.example.data.local

import com.example.calendar.CalendarDateUtil
import com.example.calendar.CalendarItem
import com.example.calendar.CalendarItemDraft
import com.example.calendar.CalendarItemKind
import com.example.calendar.ItemPriority
import com.example.calendar.WorkProblemStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class CalendarRepository(
    private val calendarItemDao: CalendarItemDao,
) {
    fun observeAllItems(): Flow<List<CalendarItem>> {
        return calendarItemDao.observeAllItems().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    suspend fun getItemById(itemId: String): CalendarItem? {
        return calendarItemDao.getItemById(itemId)?.toDomain()
    }

    suspend fun getPendingReminders(minTriggerMillis: Long = 0L): List<CalendarItem> {
        return calendarItemDao.getPendingReminderItems(minTriggerMillis).map { it.toDomain() }
    }

    suspend fun saveItem(draft: CalendarItemDraft): CalendarItem {
        val now = System.currentTimeMillis()
        val existing = draft.existingId?.let { calendarItemDao.getItemById(it) }
        val normalizedDate = CalendarDateUtil.parseDateKey(draft.dateKey)?.dateKey ?: CalendarDateUtil.todayKey()
        val normalizedTime = draft.timeMinutes?.coerceIn(0, 1439)
        val normalizedEnd = draft.endTimeMinutes?.coerceIn(0, 1439)?.takeIf {
            normalizedTime != null && it > normalizedTime
        }
        val effectiveStatus = when {
            draft.kind == CalendarItemKind.WORK_PROBLEM -> {
                if (draft.isCompleted) WorkProblemStatus.SOLVED else draft.status
            }
            draft.isCompleted -> WorkProblemStatus.SOLVED
            else -> WorkProblemStatus.OPEN
        }
        val effectiveCompleted = draft.isCompleted || effectiveStatus == WorkProblemStatus.SOLVED
        val reminderAt = if (draft.reminderEnabled && !effectiveCompleted) {
            CalendarDateUtil.computeReminderTimestamp(
                dateKey = normalizedDate,
                timeMinutes = normalizedTime,
                minutesBefore = draft.reminderMinutesBefore,
            )
        } else {
            null
        }

        val cleanTitle = draft.title.trim().ifEmpty {
            when (draft.kind) {
                CalendarItemKind.TIMELINE -> "Scheduled Block"
                CalendarItemKind.WORK_PROBLEM -> "Work Problem"
                CalendarItemKind.REMINDER -> "Reminder"
            }
        }
        val cleanCategory = draft.category.trim().ifEmpty { "General" }

        val entity = CalendarItemEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            title = cleanTitle,
            description = draft.description.trim(),
            dateKey = normalizedDate,
            timeMinutes = normalizedTime,
            endTimeMinutes = normalizedEnd,
            kind = draft.kind.name,
            category = cleanCategory,
            priority = draft.priority.name,
            status = effectiveStatus.name,
            reminderEnabled = draft.reminderEnabled,
            reminderMinutesBefore = draft.reminderMinutesBefore.coerceAtLeast(0),
            reminderAtMillis = reminderAt,
            linkedNoteId = draft.linkedNoteId?.takeIf { it.isNotBlank() },
            isCompleted = effectiveCompleted,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        calendarItemDao.upsertItem(entity)
        return entity.toDomain()
    }

    suspend fun toggleCompleted(itemId: String): CalendarItem? {
        val current = calendarItemDao.getItemById(itemId)?.toDomain() ?: return null
        val newCompleted = !current.isSolvedOrDone
        val newStatus = if (newCompleted) {
            WorkProblemStatus.SOLVED
        } else if (current.status == WorkProblemStatus.SOLVED) {
            WorkProblemStatus.OPEN
        } else {
            current.status
        }
        val now = System.currentTimeMillis()
        calendarItemDao.updateCompletion(
            itemId = itemId,
            isCompleted = newCompleted,
            status = newStatus.name,
            updatedAt = now,
        )
        return current.copy(
            isCompleted = newCompleted,
            status = newStatus,
            updatedAt = now,
        )
    }

    suspend fun markCompleted(itemId: String): CalendarItem? {
        val current = calendarItemDao.getItemById(itemId)?.toDomain() ?: return null
        val now = System.currentTimeMillis()
        calendarItemDao.updateCompletion(
            itemId = itemId,
            isCompleted = true,
            status = WorkProblemStatus.SOLVED.name,
            updatedAt = now,
        )
        return current.copy(
            isCompleted = true,
            status = WorkProblemStatus.SOLVED,
            updatedAt = now,
        )
    }

    suspend fun updateWorkStatus(itemId: String, status: WorkProblemStatus): CalendarItem? {
        val current = calendarItemDao.getItemById(itemId)?.toDomain() ?: return null
        val isCompleted = status == WorkProblemStatus.SOLVED
        val now = System.currentTimeMillis()
        calendarItemDao.updateCompletion(
            itemId = itemId,
            isCompleted = isCompleted,
            status = status.name,
            updatedAt = now,
        )
        return current.copy(
            isCompleted = isCompleted,
            status = status,
            updatedAt = now,
        )
    }

    suspend fun snoozeReminder(itemId: String, delayMinutes: Int = 15): CalendarItem? {
        val current = calendarItemDao.getItemById(itemId)?.toDomain() ?: return null
        val now = System.currentTimeMillis()
        val triggerAt = now + delayMinutes.coerceAtLeast(1) * 60_000L
        calendarItemDao.updateReminderTrigger(
            itemId = itemId,
            reminderAtMillis = triggerAt,
            reminderEnabled = true,
            updatedAt = now,
        )
        return current.copy(
            reminderEnabled = true,
            reminderAtMillis = triggerAt,
            updatedAt = now,
        )
    }

    suspend fun linkNoteToItem(itemId: String, noteId: String?): CalendarItem? {
        val current = calendarItemDao.getItemById(itemId)?.toDomain() ?: return null
        val now = System.currentTimeMillis()
        val cleanNoteId = noteId?.takeIf { it.isNotBlank() }
        calendarItemDao.updateLinkedNoteId(
            itemId = itemId,
            linkedNoteId = cleanNoteId,
            updatedAt = now,
        )
        return current.copy(
            linkedNoteId = cleanNoteId,
            updatedAt = now,
        )
    }

    suspend fun deleteItem(itemId: String) {
        calendarItemDao.deleteItemById(itemId)
    }

    private fun CalendarItemEntity.toDomain(): CalendarItem {
        return CalendarItem(
            id = id,
            title = title,
            description = description,
            dateKey = dateKey,
            timeMinutes = timeMinutes,
            endTimeMinutes = endTimeMinutes,
            kind = runCatching { CalendarItemKind.valueOf(kind) }.getOrDefault(CalendarItemKind.TIMELINE),
            category = category,
            priority = runCatching { ItemPriority.valueOf(priority) }.getOrDefault(ItemPriority.MEDIUM),
            status = runCatching { WorkProblemStatus.valueOf(status) }.getOrDefault(WorkProblemStatus.OPEN),
            reminderEnabled = reminderEnabled,
            reminderMinutesBefore = reminderMinutesBefore,
            reminderAtMillis = reminderAtMillis,
            linkedNoteId = linkedNoteId,
            isCompleted = isCompleted,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
    }
}

