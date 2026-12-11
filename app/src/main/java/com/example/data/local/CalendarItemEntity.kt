package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "calendar_items",
    indices = [
        Index(value = ["dateKey"]),
        Index(value = ["linkedNoteId"]),
    ],
)
data class CalendarItemEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val dateKey: String,
    val timeMinutes: Int?,
    val endTimeMinutes: Int?,
    val kind: String,
    val category: String,
    val priority: String,
    val status: String,
    val reminderEnabled: Boolean,
    val reminderMinutesBefore: Int,
    val reminderAtMillis: Long?,
    val linkedNoteId: String?,
    val isCompleted: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

