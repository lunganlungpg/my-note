package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.PageSaveQueue
import com.example.data.backup.BackupFormatException
import com.example.data.backup.NoteBackup
import com.example.data.local.NoteRepository
import com.example.model.NoteDocument
import com.example.model.NoteLibraryCardData
import com.example.model.NotePageData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class LibrarySortOrder(val label: String) {
    RECENT("Last changed"),
    CREATED("Date created"),
    TITLE("Name"),
}

enum class LibraryFilter(val label: String) {
    ALL("All"),
    PINNED("Pinned"),
    DAILY("Daily notes"),
}

/** @param restorable note that the message's Undo button brings back. */
data class LibraryMessage(val text: String, val restorable: String? = null, val id: String = UUID.randomUUID().toString())

data class NotesLibraryUiState(
    val isLoaded: Boolean = false,
    val query: String = "",
    val filter: LibraryFilter = LibraryFilter.ALL,
    val sort: LibrarySortOrder = LibrarySortOrder.RECENT,
    val totalCount: Int = 0,
    val notes: List<NoteLibraryCardData> = emptyList(),
    val trash: List<NoteLibraryCardData> = emptyList(),
)

private data class Search(val query: String = "", val filter: LibraryFilter = LibraryFilter.ALL, val sort: LibrarySortOrder = LibrarySortOrder.RECENT)

class NotesLibraryViewModel(
    private val notes: NoteRepository,
    private val saveQueue: PageSaveQueue? = null,
    private val backup: NoteBackup? = null,
) : ViewModel() {

    private val search = MutableStateFlow(Search())
    private val query = MutableStateFlow("")
    private val _message = MutableStateFlow<LibraryMessage?>(null)
    val message: StateFlow<LibraryMessage?> = _message
    private val _busy = MutableStateFlow(false)

    private val _restores = MutableStateFlow(0)

    /** Counts finished restores, so an open note can be read again. */
    val restores: StateFlow<Int> = _restores

    /** True while a backup is being written or read. */
    val busy: StateFlow<Boolean> = _busy

    @OptIn(ExperimentalCoroutinesApi::class)
    private val withMatchingText = query.flatMapLatest { if (it.isBlank()) flowOf(emptySet()) else notes.observeNotesContaining(it) }

    val uiState: StateFlow<NotesLibraryUiState> = combine(notes.observeLibraryCards(), notes.observeTrash(), withMatchingText, search) { all, trash, matching, s ->
        val wanted = s.query.trim()
        val shown = all.filter { card ->
            (wanted.isEmpty() || card.title.contains(wanted, ignoreCase = true) || card.id in matching) && when (s.filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.PINNED -> card.isPinned
                LibraryFilter.DAILY -> !card.dailyDateKey.isNullOrBlank()
            }
        }
        val sorted = when (s.sort) {
            LibrarySortOrder.RECENT -> shown.sortedByDescending { it.updatedAt }
            LibrarySortOrder.CREATED -> shown.sortedByDescending { it.createdAt }
            LibrarySortOrder.TITLE -> shown.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        }
        NotesLibraryUiState(true, s.query, s.filter, s.sort, all.size, sorted.sortedByDescending { it.isPinned }, trash)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotesLibraryUiState())

    fun setQuery(text: String) {
        search.update { it.copy(query = text) }
        query.value = text.trim()
    }

    fun setFilter(filter: LibraryFilter) = search.update { it.copy(filter = filter) }
    fun setSort(sort: LibrarySortOrder) = search.update { it.copy(sort = sort) }

    fun say(text: String) { _message.value = LibraryMessage(text) }
    fun dismissMessage(id: String) = _message.update { if (it?.id == id) null else it }

    private val previews = LruCache<String, NotePageData>(24)

    /** First page of a note for its thumbnail. */
    suspend fun preview(card: NoteLibraryCardData): NotePageData? {
        val key = "${card.id}@${card.updatedAt}"
        previews.get(key)?.let { return it }
        return try {
            notes.loadPreviewPage(card.id)?.also { previews.put(key, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    fun rename(noteId: String, title: String) = act("rename the note") { notes.renameNote(noteId, title) }
    fun setPinned(noteId: String, pinned: Boolean) = act("pin the note") { notes.setPinned(noteId, pinned) }

    fun delete(card: NoteLibraryCardData) = act("delete the note") {
        saveQueue?.flush()
        notes.moveToTrash(card.id)
        _message.value = LibraryMessage("“${card.title}” moved to Recently deleted", restorable = card.id)
    }

    fun restore(noteId: String) = act("restore the note") { notes.restoreFromTrash(noteId) }
    fun deleteForever(noteId: String) = act("delete the note") { notes.deleteNote(noteId) }
    fun emptyTrash() = act("empty the list") { notes.emptyTrash() }

    suspend fun documentForExport(noteId: String): NoteDocument? {
        saveQueue?.flush()
        return runCatching { notes.loadNoteDocument(noteId) }.getOrNull()
    }

    fun saveBackup(context: Context, uri: Uri) = withBackup {
        saveQueue?.flush()
        it.exportTo(context, uri).fold(
            { count -> if (count == 1) "Backup saved with 1 note" else "Backup saved with $count notes" },
            { "Couldn't save the backup there. Try another folder." },
        )
    }

    fun restoreBackup(context: Context, uri: Uri) = withBackup {
        saveQueue?.flush()
        it.restoreFrom(context, uri).fold(
            { summary -> _restores.update { n -> n + 1 }; "Backup restored: ${summary.describe()}" },
            { error -> if (error is BackupFormatException) error.message.orEmpty() else "That file couldn't be read as a backup. Your notes are unchanged." },
        )
    }

    private fun withBackup(work: suspend (NoteBackup) -> String) {
        val tool = backup ?: return
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            try {
                say(work(tool))
            } finally {
                _busy.value = false
            }
        }
    }

    private fun act(what: String, work: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say("Couldn't $what. Check that your device has free space.")
            }
        }
    }
}
