package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.NoteRepository
import com.example.model.NoteDocument
import com.example.model.NoteLibraryCardData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class NotesLibraryUiState(
    val searchQuery: String = "",
    val notes: List<NoteLibraryCardData> = emptyList(),
)

class NotesLibraryViewModel(
    private val noteRepository: NoteRepository,
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")

    val uiState: StateFlow<NotesLibraryUiState> = combine(
        noteRepository.observeLibraryCards(),
        searchQuery,
    ) { allNotes, query ->
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            allNotes
        } else {
            allNotes.filter { it.title.contains(trimmed, ignoreCase = true) }
        }
        NotesLibraryUiState(
            searchQuery = query,
            notes = filtered,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = NotesLibraryUiState(),
    )

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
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
