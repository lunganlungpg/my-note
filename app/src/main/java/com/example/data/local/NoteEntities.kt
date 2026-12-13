package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "notes",
    // One daily note per calendar date. SQLite treats NULLs as distinct, so regular
    // (non-daily) notes with a null dailyDateKey are unaffected.
    indices = [Index(value = ["dailyDateKey"], unique = true)],
)
data class NoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val paperStyle: String,
    val dailyDateKey: String? = null,
)

@Entity(
    tableName = "note_pages",
    foreignKeys = [
        ForeignKey(
            entity = NoteEntity::class,
            parentColumns = ["id"],
            childColumns = ["noteId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["noteId", "pageIndex"], unique = true)],
)
data class PageEntity(
    @PrimaryKey val id: String,
    val noteId: String,
    val pageIndex: Int,
    val strokesJson: String,
    val mathRegionsJson: String,
    val calligraphyJson: String = "[]",
)
