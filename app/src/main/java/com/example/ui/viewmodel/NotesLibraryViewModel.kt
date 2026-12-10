package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.NoteRepository
import com.example.model.NoteDocument
import com.example.model.NoteLibraryCardData
import com.example.model.PaperStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibrarySortOrder(val label: String) {
    RECENT("Recent"),
    TITLE("A–Z"),
}

data class NotesLibraryUiState(
    val searchQuery: String = "",
    val paperFilter: PaperStyle? = null,
    val dailyOnlyFilter: Boolean = false,
    val sortOrder: LibrarySortOrder = LibrarySortOrder.RECENT,
    val totalNoteCount: Int = 0,
    val dailyNoteCount: Int = 0,
    val notes: List<NoteLibraryCardData> = emptyList(),
)

class NotesLibraryViewModel(
    private val noteRepository: NoteRepository,
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val paperFilter = MutableStateFlow<PaperStyle?>(null)
    private val dailyOnlyFilter = MutableStateFlow(false)
    private val sortOrder = MutableStateFlow(LibrarySortOrder.RECENT)

    val uiState: StateFlow<NotesLibraryUiState> = combine(
        noteRepository.observeLibraryCards(),
        searchQuery,
        paperFilter,
        dailyOnlyFilter,
        sortOrder,
    ) { allNotes, query, paper, dailyOnly, sort ->
        val trimmed = query.trim()
        val filtered = allNotes.filter { card ->
            val matchesQuery = trimmed.isEmpty() || card.title.contains(trimmed, ignoreCase = true)
            val matchesPaper = paper == null || card.paperStyle == paper
            val matchesDaily = !dailyOnly || !card.dailyDateKey.isNullOrBlank()
            matchesQuery && matchesPaper && matchesDaily
        }
        val sorted = when (sort) {
            LibrarySortOrder.RECENT -> filtered.sortedByDescending { it.updatedAt }
            LibrarySortOrder.TITLE -> filtered.sortedBy { it.title.lowercase() }
        }
        NotesLibraryUiState(
            searchQuery = query,
            paperFilter = paper,
            dailyOnlyFilter = dailyOnly,
            sortOrder = sort,
            totalNoteCount = allNotes.size,
            dailyNoteCount = allNotes.count { !it.dailyDateKey.isNullOrBlank() },
            notes = sorted,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = NotesLibraryUiState(),
    )

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setPaperFilter(style: PaperStyle?) {
        paperFilter.value = style
    }

    fun toggleDailyOnlyFilter() {
        dailyOnlyFilter.value = !dailyOnlyFilter.value
    }

    fun clearFilters() {
        paperFilter.value = null
        dailyOnlyFilter.value = false
    }

    fun toggleSortOrder() {
        sortOrder.value = if (sortOrder.value == LibrarySortOrder.RECENT) {
            LibrarySortOrder.TITLE
        } else {
            LibrarySortOrder.RECENT
        }
    }

    fun renameNote(noteId: String, newTitle: String) {
        viewModelScope.launch {
            noteRepository.renameNote(noteId, newTitle)
        }
    }

    fun deleteNote(noteId: String) {
        viewModelScope.launch {
            noteRepository.deleteNote(noteId)
        }
    }

    suspend fun loadNoteForExport(noteId: String): NoteDocument? {
        return noteRepository.loadNoteDocument(noteId)
    }
}
