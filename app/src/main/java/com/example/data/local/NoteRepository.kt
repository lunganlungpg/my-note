package com.example.data.local

import com.example.calendar.CalendarDateUtil
import com.example.model.NoteDocument
import com.example.model.NoteLibraryCardData
import com.example.model.NotePageData
import com.example.model.PaperStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class NoteRepository(
    private val noteDao: NoteDao,
    private val serializer: PageJsonSerializer = PageJsonSerializer(),
) {
    fun observeLibraryCards(): Flow<List<NoteLibraryCardData>> {
        return combine(noteDao.observeAllNotes(), noteDao.observeAllPages()) { notes, pages ->
            val pagesByNote = pages.groupBy { it.noteId }
            notes.map { note ->
                val notePages = pagesByNote[note.id].orEmpty().sortedBy { it.pageIndex }
                val firstPage = notePages.firstOrNull()
                NoteLibraryCardData(
                    id = note.id,
                    title = note.title,
                    createdAt = note.createdAt,
                    updatedAt = note.updatedAt,
                    paperStyle = parsePaperStyle(note.paperStyle),
                    pageCount = notePages.size.coerceAtLeast(1),
                    previewStrokes = firstPage?.let { serializer.decodeStrokes(it.strokesJson) }.orEmpty(),
                    previewRegions = firstPage?.let { serializer.decodeRegions(it.mathRegionsJson) }.orEmpty(),
                    previewCalligraphy = firstPage?.let { serializer.decodeCalligraphy(it.calligraphyJson) }.orEmpty(),
                    dailyDateKey = note.dailyDateKey,
                )
            }
        }.flowOn(Dispatchers.Default)
    }

    suspend fun getOrCreateLatestNote(defaultPaperStyle: PaperStyle): NoteDocument {
        val latest = noteDao.getLatestNote()
        return if (latest != null) {
            loadNoteDocument(latest.id) ?: createNewNote(defaultPaperStyle)
        } else {
            createNewNote(defaultPaperStyle)
        }
    }

    suspend fun loadNoteDocument(noteId: String): NoteDocument? {
        val note = noteDao.getNoteById(noteId) ?: return null
        val pageEntities = noteDao.getPagesForNote(noteId)
        val pages = if (pageEntities.isEmpty()) {
            val firstPage = NotePageData(
                id = UUID.randomUUID().toString(),
                noteId = note.id,
                pageIndex = 0,
            )
            savePage(firstPage)
            listOf(firstPage)
        } else {
            withContext(Dispatchers.Default) {
                pageEntities.map { entity ->
                    NotePageData(
                        id = entity.id,
                        noteId = entity.noteId,
                        pageIndex = entity.pageIndex,
                        strokes = serializer.decodeStrokes(entity.strokesJson),
                        mathRegions = serializer.decodeRegions(entity.mathRegionsJson),
                        calligraphyItems = serializer.decodeCalligraphy(entity.calligraphyJson),
                    )
                }
            }
        }
        return NoteDocument(
            id = note.id,
            title = note.title,
            createdAt = note.createdAt,
            updatedAt = note.updatedAt,
            paperStyle = parsePaperStyle(note.paperStyle),
            pages = pages,
            dailyDateKey = note.dailyDateKey,
        )
    }

    suspend fun openOrCreateDailyNote(
        dateKey: String = CalendarDateUtil.todayKey(),
        paperStyle: PaperStyle = PaperStyle.GRID,
    ): NoteDocument {
        val existing = noteDao.getDailyNoteByDateKey(dateKey)
        if (existing != null) {
            loadNoteDocument(existing.id)?.let { return it }
        }
        val createdTs = CalendarDateUtil.dateKeyToTimestamp(dateKey)
        val now = System.currentTimeMillis()
        val noteId = UUID.randomUUID().toString()
        val title = CalendarDateUtil.formatDailyNoteTitle(dateKey)
        val noteEntity = NoteEntity(
            id = noteId,
            title = title,
            createdAt = createdTs,
            updatedAt = now,
            paperStyle = paperStyle.name,
            dailyDateKey = dateKey,
        )
        val firstPage = NotePageData(
            id = UUID.randomUUID().toString(),
            noteId = noteId,
            pageIndex = 0,
        )
        val stored = noteDao.getOrInsertDailyNote(dateKey, noteEntity, toPageEntity(firstPage))
        if (stored.id != noteId) {
            // Another caller created this day's note first; open that one instead of a duplicate.
            loadNoteDocument(stored.id)?.let { return it }
        }

        return NoteDocument(
            id = noteId,
            title = title,
            createdAt = createdTs,
            updatedAt = now,
            paperStyle = paperStyle,
            pages = listOf(firstPage),
            dailyDateKey = dateKey,
        )
    }

    suspend fun createNoteForDate(
        dateKey: String,
        paperStyle: PaperStyle = PaperStyle.GRID,
    ): NoteDocument {
        val createdTs = CalendarDateUtil.dateKeyToTimestamp(dateKey)
        val now = System.currentTimeMillis()
        val noteId = UUID.randomUUID().toString()
        val title = formatDefaultNoteTitle(createdTs)
        val noteEntity = NoteEntity(
            id = noteId,
            title = title,
            createdAt = createdTs,
            updatedAt = now,
            paperStyle = paperStyle.name,
            dailyDateKey = null,
        )
        val firstPage = NotePageData(
            id = UUID.randomUUID().toString(),
            noteId = noteId,
            pageIndex = 0,
        )
        noteDao.insertNoteWithFirstPage(noteEntity, toPageEntity(firstPage))

        return NoteDocument(
            id = noteId,
            title = title,
            createdAt = createdTs,
            updatedAt = now,
            paperStyle = paperStyle,
            pages = listOf(firstPage),
            dailyDateKey = null,
        )
    }

    suspend fun createNewNote(paperStyle: PaperStyle = PaperStyle.GRID): NoteDocument {
        val now = System.currentTimeMillis()
        val noteId = UUID.randomUUID().toString()
        val title = formatDefaultNoteTitle(now)
        val noteEntity = NoteEntity(
            id = noteId,
            title = title,
            createdAt = now,
            updatedAt = now,
            paperStyle = paperStyle.name,
            dailyDateKey = null,
        )
        val firstPage = NotePageData(
            id = UUID.randomUUID().toString(),
            noteId = noteId,
            pageIndex = 0,
        )
        noteDao.insertNoteWithFirstPage(noteEntity, toPageEntity(firstPage))

        return NoteDocument(
            id = noteId,
            title = title,
            createdAt = now,
            updatedAt = now,
            paperStyle = paperStyle,
            pages = listOf(firstPage),
            dailyDateKey = null,
        )
    }

    suspend fun addPage(noteId: String, nextPageIndex: Int): NotePageData {
        val page = NotePageData(
            id = UUID.randomUUID().toString(),
            noteId = noteId,
            pageIndex = nextPageIndex,
        )
        savePage(page)
        noteDao.touchNote(noteId, System.currentTimeMillis())
        return page
    }

    private suspend fun toPageEntity(page: NotePageData): PageEntity = withContext(Dispatchers.Default) {
        PageEntity(
            id = page.id,
            noteId = page.noteId,
            pageIndex = page.pageIndex,
            strokesJson = serializer.encodeStrokes(page.strokes),
            mathRegionsJson = serializer.encodeRegions(page.mathRegions),
            calligraphyJson = serializer.encodeCalligraphy(page.calligraphyItems),
        )
    }

    suspend fun savePage(page: NotePageData) {
        val entity = toPageEntity(page)
        noteDao.upsertPage(entity)
        noteDao.touchNote(page.noteId, System.currentTimeMillis())
    }

    suspend fun renameNote(noteId: String, newTitle: String) {
        val clean = newTitle.trim().ifEmpty { formatDefaultNoteTitle(System.currentTimeMillis()) }
        noteDao.updateNoteTitle(noteId, clean, System.currentTimeMillis())
    }

    suspend fun updatePaperStyle(noteId: String, paperStyle: PaperStyle) {
        noteDao.updateNotePaperStyle(noteId, paperStyle.name, System.currentTimeMillis())
    }

    suspend fun deleteNote(noteId: String) {
        noteDao.deleteNoteById(noteId)
    }

    private fun parsePaperStyle(raw: String): PaperStyle {
        return runCatching { PaperStyle.valueOf(raw) }.getOrDefault(PaperStyle.GRID)
    }

    companion object {
        fun formatDefaultNoteTitle(timestampMs: Long): String {
            val formatter = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
            return "Notes ${formatter.format(Date(timestampMs))}"
        }

        fun formatShortDate(timestampMs: Long): String {
            val formatter = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
            return formatter.format(Date(timestampMs))
        }
    }
}
