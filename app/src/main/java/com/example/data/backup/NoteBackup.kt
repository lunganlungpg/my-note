package com.example.data.backup

import android.content.Context
import android.net.Uri
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.data.local.InkCodec
import com.example.data.local.NoteDao
import com.example.data.local.NoteEntity
import com.example.data.local.NoteRepository
import com.example.data.local.PageEntity
import com.example.data.local.PageJsonSerializer
import com.example.model.NotePageData
import com.example.model.PageSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class RestoreSummary(val added: Int, val updated: Int, val alreadyUpToDate: Int, val fonts: Int) {
    fun describe(): String = buildList {
        if (added > 0) add("$added added")
        if (updated > 0) add("$updated updated")
        if (alreadyUpToDate > 0) add("$alreadyUpToDate already up to date")
        if (fonts > 0) add(if (fonts == 1) "1 font" else "$fonts fonts")
    }.joinToString(", ").ifEmpty { "The backup has no notes" }
}

class BackupFormatException(message: String) : Exception(message)

/**
 * All notebooks in one file the user keeps wherever they like, so notes survive an uninstall or a new phone. It is a
 * zip archive:
 *
 *     backup.json          format, note list, page order, typed text and answers
 *     ink/<page id>.ink    handwriting, in InkCodec format
 *     fonts/index.json     handwriting fonts drawn in the app, plus imported font files
 *
 * API keys are never included.
 *
 * Its name doesn't say that it is an archive. The file dialog of Android 7 opens every .zip like a folder, so nobody
 * could choose the backup there to restore it.
 */
class NoteBackup(
    private val noteDao: NoteDao,
    private val repository: NoteRepository,
    private val fonts: CustomHandwritingFontRepository?,
    private val serializer: PageJsonSerializer = PageJsonSerializer(),
) {
    suspend fun exportTo(context: Context, uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openOutputStream(uri, "wt")
                ?: error("Android could not open that location for writing")
            stream.use { write(it) }
        }
    }

    suspend fun restoreFrom(context: Context, uri: Uri): Result<RestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openInputStream(uri) ?: error("Android could not open that file")
            stream.use { read(it) }
        }
    }

    /** Returns the number of notes written. Notes in the trash are left out. */
    suspend fun write(output: OutputStream): Int {
        val notes = noteDao.getAllNotes().filter { it.deletedAt == null }
        ZipOutputStream(output.buffered()).use { zip ->
            val noteArray = JSONArray()
            for (note in notes) {
                val document = repository.loadNoteDocument(note.id) ?: continue
                val pageArray = JSONArray()
                for (page in document.pages) {
                    zip.putNextEntry(ZipEntry("ink/${page.id}.ink"))
                    zip.write(InkCodec.encode(page.strokes))
                    zip.closeEntry()
                    pageArray.put(
                        JSONObject()
                            .put("id", page.id)
                            .put("answers", serializer.encodeRegions(page.mathRegions))
                            .put("text", serializer.encodeCalligraphy(page.calligraphyItems)),
                    )
                }
                noteArray.put(
                    JSONObject()
                        .put("id", note.id)
                        .put("title", note.title)
                        .put("createdAt", note.createdAt)
                        .put("updatedAt", note.updatedAt)
                        .put("paper", note.paperStyle)
                        .put("daily", note.dailyDateKey ?: JSONObject.NULL)
                        .put("pinned", note.isPinned)
                        .put("lastPage", note.lastPageIndex)
                        .put("pages", pageArray),
                )
            }
            fonts?.writeTo(zip)
            zip.putNextEntry(ZipEntry(INDEX))
            zip.write(
                JSONObject()
                    .put("format", FORMAT)
                    .put("app", "LiveMaths Note")
                    .put("createdAt", System.currentTimeMillis())
                    .put("notes", noteArray)
                    .toString()
                    .toByteArray(),
            )
            zip.closeEntry()
        }
        return notes.size
    }

    /** Merges a backup into the library: new notes are added, and for notes on both sides the newer one wins. */
    suspend fun read(input: InputStream): RestoreSummary {
        val files = HashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val bytes = readCapped(zip, MAX_TOTAL_BYTES - total)
                total += bytes.size
                files[entry.name] = bytes
            }
        }
        val indexBytes = files[INDEX] ?: throw BackupFormatException("This is not a LiveMaths Note backup")
        val index = JSONObject(String(indexBytes))
        if (index.optInt("format") > FORMAT) {
            throw BackupFormatException("This backup was made by a newer version of the app. Update the app first.")
        }

        var added = 0
        var updated = 0
        var upToDate = 0
        val notes = index.getJSONArray("notes")
        for (i in 0 until notes.length()) {
            val json = notes.getJSONObject(i)
            val id = json.getString("id")
            val pages = readPages(id, json.getJSONArray("pages"), files)
            if (pages.isEmpty()) continue
            val existing = noteDao.getNoteIncludingTrash(id)
            if (existing != null && existing.deletedAt == null && existing.updatedAt >= json.getLong("updatedAt")) {
                upToDate++
                continue
            }
            val daily = if (json.isNull("daily")) null else json.optString("daily").ifBlank { null }
            val dayTaken = daily != null && noteDao.getDailyNoteByDateKey(daily).let { it != null && it.id != id }
            val note = NoteEntity(
                id = id,
                title = json.optString("title").ifBlank { "Restored note" },
                createdAt = json.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = json.getLong("updatedAt"),
                paperStyle = NoteRepository.parsePaperStyle(json.optString("paper")).name,
                dailyDateKey = if (dayTaken) null else daily,
                isPinned = json.optBoolean("pinned"),
                lastPageIndex = json.optInt("lastPage").coerceIn(0, pages.lastIndex),
            )
            if (existing == null) {
                noteDao.insertNoteWithPages(note, pages)
                added++
            } else {
                noteDao.replaceNoteWithPages(note, pages)
                updated++
            }
        }
        val restoredFonts = fonts?.readFrom(files) ?: 0
        return RestoreSummary(added, updated, upToDate, restoredFonts)
    }

    private fun readPages(noteId: String, pages: JSONArray, files: Map<String, ByteArray>): List<PageEntity> =
        (0 until pages.length()).mapNotNull { index ->
            val json = pages.getJSONObject(index)
            val pageId = json.getString("id")
            val ink = files["ink/$pageId.ink"] ?: return@mapNotNull null
            // Decoding first makes a damaged file fail here instead of replacing a good note.
            val strokes = InkCodec.decode(ink)
            val answers = json.optString("answers", "[]")
            val text = json.optString("text", "[]")
            PageEntity(
                id = pageId,
                noteId = noteId,
                pageIndex = index,
                strokesJson = "[]",
                mathRegionsJson = answers,
                calligraphyJson = text,
                ink = ink,
                coordSpace = PageSpace.COORDS_PAGE_UNITS,
                searchText = NoteRepository.searchTextOf(
                    NotePageData(
                        id = pageId,
                        noteId = noteId,
                        pageIndex = index,
                        strokes = strokes,
                        mathRegions = serializer.decodeRegions(answers),
                        calligraphyItems = serializer.decodeCalligraphy(text),
                    ),
                ),
            )
        }

    private fun readCapped(input: InputStream, limit: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return out.toByteArray()
            total += count
            if (total > limit) throw BackupFormatException("This file is too large to be a notes backup")
            out.write(buffer, 0, count)
        }
    }

    companion object {
        private const val INDEX = "backup.json"
        private const val FORMAT = 1
        private const val MAX_TOTAL_BYTES = 256L * 1024 * 1024

        const val MIME_TYPE = "application/octet-stream"

        fun suggestedFileName(dateKey: String): String = "LiveMathsNote-$dateKey.backup"
    }
}
