package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CalendarItemDao {
    @Query("SELECT * FROM calendar_items ORDER BY dateKey ASC, CASE WHEN timeMinutes IS NULL THEN 1 ELSE 0 END, timeMinutes ASC, updatedAt DESC")
    fun observeAllItems(): Flow<List<CalendarItemEntity>>

    @Query("SELECT * FROM calendar_items WHERE dateKey = :dateKey ORDER BY CASE WHEN timeMinutes IS NULL THEN 1 ELSE 0 END, timeMinutes ASC, updatedAt DESC")
    fun observeItemsForDate(dateKey: String): Flow<List<CalendarItemEntity>>

    @Query("SELECT * FROM calendar_items WHERE id = :itemId LIMIT 1")
    suspend fun getItemById(itemId: String): CalendarItemEntity?

    @Query("SELECT * FROM calendar_items WHERE reminderEnabled = 1 AND isCompleted = 0 AND reminderAtMillis IS NOT NULL AND reminderAtMillis >= :minTriggerMillis")
    suspend fun getPendingReminderItems(minTriggerMillis: Long): List<CalendarItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: CalendarItemEntity)

    @Query("DELETE FROM calendar_items WHERE id = :itemId")
    suspend fun deleteItemById(itemId: String)

    @Query("UPDATE calendar_items SET isCompleted = :isCompleted, status = :status, updatedAt = :updatedAt WHERE id = :itemId")
    suspend fun updateCompletion(
        itemId: String,
        isCompleted: Boolean,
        status: String,
        updatedAt: Long,
    )

    @Query("UPDATE calendar_items SET reminderAtMillis = :reminderAtMillis, reminderEnabled = :reminderEnabled, updatedAt = :updatedAt WHERE id = :itemId")
    suspend fun updateReminderTrigger(
        itemId: String,
        reminderAtMillis: Long?,
        reminderEnabled: Boolean,
        updatedAt: Long,
    )

    @Query("UPDATE calendar_items SET linkedNoteId = :linkedNoteId, updatedAt = :updatedAt WHERE id = :itemId")
    suspend fun updateLinkedNoteId(
        itemId: String,
        linkedNoteId: String?,
        updatedAt: Long,
    )
}

