package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    fun observeAllNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :noteId LIMIT 1")
    suspend fun getNoteById(noteId: String): NoteEntity?

    @Query("SELECT * FROM notes WHERE dailyDateKey = :dateKey ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getDailyNoteByDateKey(dateKey: String): NoteEntity?

    @Query("SELECT * FROM notes ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestNote(): NoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(note: NoteEntity)

    /** Plain insert for brand-new notes: fails instead of REPLACE-ing (which would cascade-delete pages). */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertNewNote(note: NoteEntity)

    @Query("UPDATE notes SET title = :title, updatedAt = :updatedAt WHERE id = :noteId")
    suspend fun updateNoteTitle(noteId: String, title: String, updatedAt: Long)

    @Query("UPDATE notes SET paperStyle = :paperStyle, updatedAt = :updatedAt WHERE id = :noteId")
    suspend fun updateNotePaperStyle(noteId: String, paperStyle: String, updatedAt: Long)

    @Query("UPDATE notes SET updatedAt = :updatedAt WHERE id = :noteId")
    suspend fun touchNote(noteId: String, updatedAt: Long)

    @Query("DELETE FROM notes WHERE id = :noteId")
    suspend fun deleteNoteById(noteId: String)

    @Query("SELECT * FROM note_pages WHERE noteId = :noteId ORDER BY pageIndex ASC")
    suspend fun getPagesForNote(noteId: String): List<PageEntity>

    @Query("SELECT * FROM note_pages ORDER BY noteId, pageIndex ASC")
    fun observeAllPages(): Flow<List<PageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPage(page: PageEntity)

    @Query("DELETE FROM note_pages WHERE id = :pageId")
    suspend fun deletePageById(pageId: String)

    /** Inserts a note together with its first page so a crash can never leave a page-less note. */
    @Transaction
    suspend fun insertNoteWithFirstPage(note: NoteEntity, firstPage: PageEntity) {
        insertNewNote(note)
        upsertPage(firstPage)
    }

    /**
     * Returns the existing daily note for [dateKey], or inserts [note] + [firstPage] atomically.
     * Running check-and-insert in one transaction (backed by the unique index on dailyDateKey)
     * prevents duplicate daily notes when "Today" is opened from two places at once.
     */
    @Transaction
    suspend fun getOrInsertDailyNote(
        dateKey: String,
        note: NoteEntity,
        firstPage: PageEntity,
    ): NoteEntity {
        getDailyNoteByDateKey(dateKey)?.let { return it }
        insertNewNote(note)
        upsertPage(firstPage)
        return note
    }
}
