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
    val isPinned: Boolean = false,
    /** Page to show when the note is opened again. */
    val lastPageIndex: Int = 0,
    /** When the note was moved to the trash; null while it is in the library. */
    val deletedAt: Long? = null,
    /** Date a trashed daily note belonged to, so its slot is free but restoring can put it back. */
    val trashedDailyKey: String? = null,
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
    /** Ink written by app versions before 8. New saves leave this as an empty list and use [ink]. */
    val strokesJson: String,
    val mathRegionsJson: String,
    val calligraphyJson: String = "[]",
    /** Handwriting in [InkCodec] format. */
    val ink: ByteArray? = null,
    /** See [com.example.model.PageSpace]: 0 = raw pixels of the old app, 1 = page units. */
    val coordSpace: Int = 0,
    /** Typed text and answers on the page, for library search. */
    val searchText: String = "",
) {
    override fun equals(other: Any?): Boolean = this === other || (other is PageEntity && other.id == id)
    override fun hashCode(): Int = id.hashCode()
}

/** Everything the library shows about a note, without loading any ink. */
data class NoteSummaryRow(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val paperStyle: String,
    val dailyDateKey: String?,
    val isPinned: Boolean,
    val deletedAt: Long?,
    val pageCount: Int,
)

/** A page without its ink. The two sizes tell the reader which format to load, and in how many pieces. */
data class PageHeaderRow(
    val id: String,
    val noteId: String,
    val pageIndex: Int,
    val mathRegionsJson: String,
    val calligraphyJson: String,
    val coordSpace: Int,
    val inkBytes: Int,
    val legacyChars: Int,
)
