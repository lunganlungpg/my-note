package com.example.data.local

import android.util.Log
import com.example.calendar.CalendarDateUtil
import com.example.model.NoteDocument
import com.example.model.NoteLibraryCardData
import com.example.model.NotePageData
import com.example.model.PageSpace
import com.example.model.PaperStyle
import com.example.model.Stroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val TAG = "NoteRepository"

/** Read ink in pieces well under Android's 2 MB row limit. */
private const val INK_PIECE_BYTES = 512 * 1024
private const val LEGACY_PIECE_CHARS = 256 * 1024

const val TRASH_RETENTION_DAYS = 30

/**
 * @param recoveryDir where the original bytes of an unreadable page are kept, so nothing is ever lost.
 * @param legacyScale page units per pixel on this device, for notes saved by versions before 8.
 */
class NoteRepository(
    private val noteDao: NoteDao,
    private val serializer: PageJsonSerializer = PageJsonSerializer(),
    private val recoveryDir: File? = null,
    private val legacyScale: Float = 1f,
) {
    fun observeLibraryCards(): Flow<List<NoteLibraryCardData>> =
        noteDao.observeSummaries().map { rows -> rows.map(::toCard) }

    fun observeTrash(): Flow<List<NoteLibraryCardData>> =
        noteDao.observeTrash().map { rows -> rows.map(::toCard) }

    /** Notes whose typed text or maths answers contain [query]. */
    fun observeNotesContaining(query: String): Flow<Set<String>> {
        val escaped = query.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return noteDao.observeNoteIdsMatching("%$escaped%").map { it.toSet() }
    }

    private fun toCard(row: NoteSummaryRow) = NoteLibraryCardData(
        id = row.id,
        title = row.title,
        createdAt = row.createdAt,
        updatedAt = row.updatedAt,
        paperStyle = parsePaperStyle(row.paperStyle),
        pageCount = row.pageCount.coerceAtLeast(1),
        dailyDateKey = row.dailyDateKey,
        isPinned = row.isPinned,
        deletedAt = row.deletedAt,
    )

    suspend fun getOrCreateLatestNote(defaultPaperStyle: PaperStyle): NoteDocument {
        val latest = noteDao.getLatestNote()
        return latest?.let { loadNoteDocument(it.id) } ?: createNewNote(defaultPaperStyle)
    }

    suspend fun loadNoteDocument(noteId: String): NoteDocument? {
        val note = noteDao.getNoteById(noteId) ?: return null
        val headers = noteDao.getPageHeaders(noteId)
        val pages = if (headers.isEmpty()) {
            listOf(blankPage(note.id, 0).also { savePage(it) })
        } else {
            headers.map { loadPage(it) }
        }
        return NoteDocument(
            id = note.id,
            title = note.title,
            createdAt = note.createdAt,
            updatedAt = note.updatedAt,
            paperStyle = parsePaperStyle(note.paperStyle),
            pages = pages,
            dailyDateKey = note.dailyDateKey,
            lastPageIndex = note.lastPageIndex.coerceIn(0, pages.lastIndex),
        )
    }

    /** First page only, for a library thumbnail. */
    suspend fun loadPreviewPage(noteId: String): NotePageData? =
        noteDao.getFirstPageHeader(noteId)?.let { loadPage(it) }

    private suspend fun loadPage(header: PageHeaderRow): NotePageData = withContext(Dispatchers.Default) {
        var unreadable = false
        val strokes: List<Stroke> = try {
            when {
                header.inkBytes > 0 -> InkCodec.decode(readInk(header))
                header.legacyChars > 2 -> serializer.decodeStrokes(readLegacyInk(header))
                else -> emptyList()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Page ${header.id} could not be decoded; keeping a copy", e)
            keepRecoveryCopy(header)
            unreadable = true
            emptyList()
        }
        val page = NotePageData(
            id = header.id,
            noteId = header.noteId,
            pageIndex = header.pageIndex,
            strokes = strokes,
            mathRegions = serializer.decodeRegions(header.mathRegionsJson),
            calligraphyItems = serializer.decodeCalligraphy(header.calligraphyJson),
            isUnreadable = unreadable,
        )
        if (header.coordSpace == PageSpace.COORDS_LEGACY_PIXELS && legacyScale != 1f) {
            page.copy(
                strokes = page.strokes.map { it.scaled(legacyScale) },
                mathRegions = page.mathRegions.map { it.scaled(legacyScale) },
                calligraphyItems = page.calligraphyItems.map { it.scaled(legacyScale) },
            )
        } else {
            page
        }
    }

    private suspend fun readInk(header: PageHeaderRow): ByteArray {
        val out = ByteArrayOutputStream(header.inkBytes)
        var start = 1
        while (start <= header.inkBytes) {
            val piece = noteDao.readInkPiece(header.id, start, INK_PIECE_BYTES) ?: break
            if (piece.isEmpty()) break
            out.write(piece)
            start += piece.size
        }
        return out.toByteArray()
    }

    private suspend fun readLegacyInk(header: PageHeaderRow): String {
        val out = StringBuilder(header.legacyChars)
        var start = 1
        while (start <= header.legacyChars) {
            val piece = noteDao.readLegacyInkPiece(header.id, start, LEGACY_PIECE_CHARS) ?: break
            if (piece.isEmpty()) break
            out.append(piece)
            start += LEGACY_PIECE_CHARS
        }
        return out.toString()
    }

    private suspend fun keepRecoveryCopy(header: PageHeaderRow) {
        val dir = recoveryDir ?: return
        runCatching {
            dir.mkdirs()
            val isCompact = header.inkBytes > 0
            val file = File(dir, "page-${header.id}${if (isCompact) ".ink" else ".json"}")
            if (!file.exists()) {
                file.writeBytes(if (isCompact) readInk(header) else readLegacyInk(header).toByteArray())
            }
        }.onFailure { Log.e(TAG, "Could not write a recovery copy", it) }
    }

    suspend fun openOrCreateDailyNote(
        dateKey: String = CalendarDateUtil.todayKey(),
        paperStyle: PaperStyle = PaperStyle.GRID,
    ): NoteDocument {
        noteDao.getDailyNoteByDateKey(dateKey)?.let { existing ->
            loadNoteDocument(existing.id)?.let { return it }
        }
        val note = newNote(
            title = CalendarDateUtil.formatDailyNoteTitle(dateKey),
            createdAt = CalendarDateUtil.dateKeyToTimestamp(dateKey),
            paperStyle = paperStyle,
            dailyDateKey = dateKey,
        )
        val firstPage = blankPage(note.id, 0)
        val stored = noteDao.getOrInsertDailyNote(dateKey, note, toPageEntity(firstPage))
        if (stored.id != note.id) {
            // Another caller created this day's note first; open that one instead of a duplicate.
            loadNoteDocument(stored.id)?.let { return it }
        }
        return toDocument(note, firstPage, paperStyle)
    }

    suspend fun createNoteForDate(
        dateKey: String,
        paperStyle: PaperStyle = PaperStyle.GRID,
    ): NoteDocument = createNote(CalendarDateUtil.dateKeyToTimestamp(dateKey), paperStyle)

    suspend fun createNewNote(paperStyle: PaperStyle = PaperStyle.GRID): NoteDocument =
        createNote(System.currentTimeMillis(), paperStyle)

    private suspend fun createNote(createdAt: Long, paperStyle: PaperStyle): NoteDocument {
        val note = newNote(formatDefaultNoteTitle(createdAt), createdAt, paperStyle, dailyDateKey = null)
        val firstPage = blankPage(note.id, 0)
        noteDao.insertNoteWithFirstPage(note, toPageEntity(firstPage))
        return toDocument(note, firstPage, paperStyle)
    }

    private fun newNote(title: String, createdAt: Long, paperStyle: PaperStyle, dailyDateKey: String?) = NoteEntity(
        id = UUID.randomUUID().toString(),
        title = title,
        createdAt = createdAt,
        updatedAt = System.currentTimeMillis(),
        paperStyle = paperStyle.name,
        dailyDateKey = dailyDateKey,
    )

    private fun toDocument(note: NoteEntity, firstPage: NotePageData, paperStyle: PaperStyle) = NoteDocument(
        id = note.id,
        title = note.title,
        createdAt = note.createdAt,
        updatedAt = note.updatedAt,
        paperStyle = paperStyle,
        pages = listOf(firstPage),
        dailyDateKey = note.dailyDateKey,
    )

    private fun blankPage(noteId: String, pageIndex: Int) =
        NotePageData(id = UUID.randomUUID().toString(), noteId = noteId, pageIndex = pageIndex)

    suspend fun deletePage(pageId: String) = noteDao.deletePageById(pageId)

    suspend fun applyPageOrder(noteId: String, pageIds: List<String>) = noteDao.applyPageOrder(noteId, pageIds)

    suspend fun setLastPageIndex(noteId: String, pageIndex: Int) = noteDao.setLastPageIndex(noteId, pageIndex)

    suspend fun toPageEntity(page: NotePageData): PageEntity = withContext(Dispatchers.Default) {
        PageEntity(
            id = page.id,
            noteId = page.noteId,
            pageIndex = page.pageIndex,
            strokesJson = "[]",
            // Answers still being solved are not stored; a restart would leave them spinning forever.
            mathRegionsJson = serializer.encodeRegions(page.mathRegions.filterNot { it.state.isInFlight }),
            calligraphyJson = serializer.encodeCalligraphy(page.calligraphyItems),
            ink = InkCodec.encode(page.strokes),
            coordSpace = PageSpace.COORDS_PAGE_UNITS,
            searchText = searchTextOf(page),
        )
    }

    /** Returns false when the note was deleted in the meantime and there is nothing to save to. */
    suspend fun savePage(page: NotePageData): Boolean =
        noteDao.savePageOfExistingNote(toPageEntity(page), System.currentTimeMillis())

    suspend fun renameNote(noteId: String, newTitle: String) {
        val clean = newTitle.trim().ifEmpty { formatDefaultNoteTitle(System.currentTimeMillis()) }
        noteDao.updateNoteTitle(noteId, clean, System.currentTimeMillis())
    }

    suspend fun updatePaperStyle(noteId: String, paperStyle: PaperStyle) {
        noteDao.updateNotePaperStyle(noteId, paperStyle.name, System.currentTimeMillis())
    }

    suspend fun setPinned(noteId: String, pinned: Boolean) = noteDao.setPinned(noteId, pinned)

    suspend fun moveToTrash(noteId: String) = noteDao.moveToTrash(noteId, System.currentTimeMillis())

    suspend fun restoreFromTrash(noteId: String) = noteDao.restoreFromTrash(noteId)

    /** Removes a note and its pages for good. */
    suspend fun deleteNote(noteId: String) = noteDao.deleteNoteById(noteId)

    suspend fun emptyTrash() {
        noteDao.purgeTrash(Long.MAX_VALUE)
    }

    suspend fun purgeExpiredTrash(now: Long = System.currentTimeMillis()): Int =
        noteDao.purgeTrash(now - TRASH_RETENTION_DAYS * 24L * 60 * 60 * 1000)

    suspend fun noteExists(noteId: String): Boolean = noteDao.getNoteById(noteId) != null

    suspend fun titleOf(noteId: String): String? = noteDao.getNoteById(noteId)?.title

    companion object {
        fun parsePaperStyle(raw: String): PaperStyle =
            runCatching { PaperStyle.valueOf(raw) }.getOrDefault(PaperStyle.GRID)

        internal fun searchTextOf(page: NotePageData): String = buildString {
            page.calligraphyItems.forEach { append(it.text).append('\n') }
            page.mathRegions.forEach { region ->
                region.expression?.let { append(it).append('\n') }
                region.answerText?.let { append(it).append('\n') }
                region.note?.let { append(it.text).append('\n') }
            }
        }.trim()

        /** Short enough to be read in full at the top of a phone. The year is shown where it matters, below the note. */
        fun formatDefaultNoteTitle(timestampMs: Long): String = SimpleDateFormat("d MMMM", Locale.getDefault()).format(Date(timestampMs))

        fun formatShortDate(timestampMs: Long): String =
            SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(timestampMs))

        /** The way people say it: today, yesterday, 22 December, and the year only when it isn't this one. */
        fun formatSpokenDate(timestampMs: Long, now: Long = System.currentTimeMillis()): String {
            val day = Calendar.getInstance().apply { timeInMillis = timestampMs }
            val today = Calendar.getInstance().apply { timeInMillis = now }
            fun same(other: Calendar) = day.get(Calendar.YEAR) == other.get(Calendar.YEAR) && day.get(Calendar.DAY_OF_YEAR) == other.get(Calendar.DAY_OF_YEAR)
            return when {
                same(today) -> "Today"
                same((today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }) -> "Yesterday"
                day.get(Calendar.YEAR) == today.get(Calendar.YEAR) -> SimpleDateFormat("d MMMM", Locale.getDefault()).format(Date(timestampMs))
                else -> formatShortDate(timestampMs)
            }
        }
    }
}
