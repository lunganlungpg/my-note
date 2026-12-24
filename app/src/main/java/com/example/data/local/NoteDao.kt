package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

private const val SUMMARY_COLUMNS =
    "n.id, n.title, n.createdAt, n.updatedAt, n.paperStyle, n.dailyDateKey, n.isPinned, n.deletedAt, " +
        "(SELECT COUNT(*) FROM note_pages p WHERE p.noteId = n.id) AS pageCount"

private const val HEADER_COLUMNS =
    "id, noteId, pageIndex, mathRegionsJson, calligraphyJson, coordSpace, " +
        "COALESCE(length(ink), 0) AS inkBytes, length(strokesJson) AS legacyChars"

/**
 * No query here returns a whole page of ink in one row. Android limits a row to about 2 MB,
 * so ink is read in pieces through [readInkPiece] and [readLegacyInkPiece].
 */
@Dao
interface NoteDao {
    @Query("SELECT $SUMMARY_COLUMNS FROM notes n WHERE n.deletedAt IS NULL ORDER BY n.updatedAt DESC")
    fun observeSummaries(): Flow<List<NoteSummaryRow>>

    @Query("SELECT $SUMMARY_COLUMNS FROM notes n WHERE n.deletedAt IS NOT NULL ORDER BY n.deletedAt DESC")
    fun observeTrash(): Flow<List<NoteSummaryRow>>

    /** Ids of notes with a page whose typed text or answers contain [pattern] (a LIKE pattern). */
    @Query("SELECT DISTINCT noteId FROM note_pages WHERE searchText LIKE :pattern ESCAPE '\\'")
    fun observeNoteIdsMatching(pattern: String): Flow<List<String>>

    @Query("SELECT * FROM notes WHERE id = :noteId AND deletedAt IS NULL LIMIT 1")
    suspend fun getNoteById(noteId: String): NoteEntity?

    @Query("SELECT * FROM notes WHERE id = :noteId LIMIT 1")
    suspend fun getNoteIncludingTrash(noteId: String): NoteEntity?

    @Query("SELECT * FROM notes WHERE dailyDateKey = :dateKey ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getDailyNoteByDateKey(dateKey: String): NoteEntity?

    @Query("SELECT * FROM notes WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestNote(): NoteEntity?

    @Query("SELECT * FROM notes ORDER BY createdAt ASC")
    suspend fun getAllNotes(): List<NoteEntity>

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

    @Query("UPDATE notes SET isPinned = :pinned WHERE id = :noteId")
    suspend fun setPinned(noteId: String, pinned: Boolean)

    @Query("UPDATE notes SET lastPageIndex = :pageIndex WHERE id = :noteId")
    suspend fun setLastPageIndex(noteId: String, pageIndex: Int)

    @Query(
        "UPDATE notes SET deletedAt = :deletedAt, trashedDailyKey = dailyDateKey, dailyDateKey = NULL " +
            "WHERE id = :noteId AND deletedAt IS NULL",
    )
    suspend fun moveToTrash(noteId: String, deletedAt: Long)

    @Query("UPDATE notes SET deletedAt = NULL, dailyDateKey = :dailyDateKey, trashedDailyKey = NULL WHERE id = :noteId")
    suspend fun clearTrashed(noteId: String, dailyDateKey: String?)

    @Transaction
    suspend fun restoreFromTrash(noteId: String) {
        val note = getNoteIncludingTrash(noteId) ?: return
        // The day may have a new daily note by now; then this one comes back as a regular note.
        val key = note.trashedDailyKey?.takeIf { getDailyNoteByDateKey(it) == null }
        clearTrashed(noteId, key)
    }

    @Query("DELETE FROM notes WHERE deletedAt IS NOT NULL AND deletedAt < :olderThan")
    suspend fun purgeTrash(olderThan: Long): Int

    @Query("DELETE FROM notes WHERE id = :noteId")
    suspend fun deleteNoteById(noteId: String)

    @Query("SELECT $HEADER_COLUMNS FROM note_pages WHERE noteId = :noteId ORDER BY pageIndex ASC")
    suspend fun getPageHeaders(noteId: String): List<PageHeaderRow>

    @Query("SELECT $HEADER_COLUMNS FROM note_pages WHERE noteId = :noteId ORDER BY pageIndex ASC LIMIT 1")
    suspend fun getFirstPageHeader(noteId: String): PageHeaderRow?

    /** [start] is 1-based, as in SQL substr. */
    @Query("SELECT substr(ink, :start, :size) FROM note_pages WHERE id = :pageId")
    suspend fun readInkPiece(pageId: String, start: Int, size: Int): ByteArray?

    /** [start] is 1-based, as in SQL substr. */
    @Query("SELECT substr(strokesJson, :start, :size) FROM note_pages WHERE id = :pageId")
    suspend fun readLegacyInkPiece(pageId: String, start: Int, size: Int): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPage(page: PageEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPage(page: PageEntity)

    @Update
    suspend fun updatePage(page: PageEntity)

    @Query("SELECT pageIndex FROM note_pages WHERE id = :pageId")
    suspend fun placeOfPage(pageId: String): Int?

    @Query("SELECT id FROM note_pages WHERE noteId = :noteId ORDER BY pageIndex ASC")
    suspend fun pageIdsInOrder(noteId: String): List<String>

    @Query("SELECT MAX(pageIndex) FROM note_pages WHERE noteId = :noteId")
    suspend fun lastPlace(noteId: String): Int?

    /**
     * Saves a page only while its note still exists, so a late answer can't crash on a deleted note.
     *
     * Two pages can't have the same place, and replacing would silently delete the page that was there. So a stored
     * page keeps its place, and a new one goes to the end until [applyPageOrder] puts it where it belongs.
     */
    @Transaction
    suspend fun savePageOfExistingNote(page: PageEntity, updatedAt: Long): Boolean {
        if (getNoteIncludingTrash(page.noteId) == null) return false
        val place = placeOfPage(page.id)
        if (place != null) updatePage(page.copy(pageIndex = place))
        else insertPage(page.copy(pageIndex = (lastPlace(page.noteId) ?: -1) + 1))
        touchNote(page.noteId, updatedAt)
        return true
    }

    @Query("DELETE FROM note_pages WHERE id = :pageId")
    suspend fun deletePageById(pageId: String)

    @Query("UPDATE note_pages SET pageIndex = :pageIndex WHERE id = :pageId")
    suspend fun setPageIndex(pageId: String, pageIndex: Int)

    /**
     * Applies a new page order. Pages that aren't mentioned follow at the end, in the order they had.
     * Goes through negative numbers because (noteId, pageIndex) is unique.
     */
    @Transaction
    suspend fun applyPageOrder(noteId: String, pageIds: List<String>) {
        val stored = pageIdsInOrder(noteId)
        val order = pageIds.filter { it in stored } + stored.filterNot { it in pageIds }
        order.forEachIndexed { index, id -> setPageIndex(id, -1 - index) }
        order.forEachIndexed { index, id -> setPageIndex(id, index) }
    }

    /** Inserts a note together with its first page so a crash can never leave a page-less note. */
    @Transaction
    suspend fun insertNoteWithFirstPage(note: NoteEntity, firstPage: PageEntity) {
        insertNewNote(note)
        upsertPage(firstPage)
    }

    /** Inserts a note with all its pages, or nothing at all. */
    @Transaction
    suspend fun insertNoteWithPages(note: NoteEntity, pages: List<PageEntity>) {
        insertNewNote(note)
        pages.forEach { upsertPage(it) }
    }

    @Transaction
    suspend fun replaceNoteWithPages(note: NoteEntity, pages: List<PageEntity>) {
        deleteNoteById(note.id)
        insertNewNote(note)
        pages.forEach { upsertPage(it) }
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
