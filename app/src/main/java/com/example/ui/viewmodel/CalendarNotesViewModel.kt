package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.calendar.CalendarDateUtil
import com.example.calendar.CalendarGridCell
import com.example.data.local.NoteRepository
import com.example.model.NoteLibraryCardData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class CalendarNotesUiState(
    val displayedYear: Int = CalendarDateUtil.today().year,
    val displayedMonth: Int = CalendarDateUtil.today().month,
    val selectedDateKey: String = CalendarDateUtil.todayKey(),
    val todayKey: String = CalendarDateUtil.todayKey(),
    val monthCells: List<CalendarGridCell> = CalendarDateUtil.buildMonthGrid(
        CalendarDateUtil.today().year,
        CalendarDateUtil.today().month,
        CalendarDateUtil.todayKey(),
    ),
    val dailyNoteByDate: Map<String, NoteLibraryCardData> = emptyMap(),
    val regularNotesByDate: Map<String, List<NoteLibraryCardData>> = emptyMap(),
    val dailyStreakDays: Int = 0,
    val totalDailyNotes: Int = 0,
) {
    val monthTitle: String
        get() = CalendarDateUtil.formatMonthYear(displayedYear, displayedMonth)

    val selectedDateFullLabel: String
        get() = CalendarDateUtil.formatFullDate(selectedDateKey)

    val isSelectedToday: Boolean
        get() = selectedDateKey == todayKey

    val isViewingCurrentMonth: Boolean
        get() {
            val t = CalendarDateUtil.parseDateKey(todayKey) ?: CalendarDateUtil.today()
            return displayedYear == t.year && displayedMonth == t.month
        }

    val selectedDailyNote: NoteLibraryCardData?
        get() = dailyNoteByDate[selectedDateKey]

    val selectedDayRegularNotes: List<NoteLibraryCardData>
        get() = regularNotesByDate[selectedDateKey].orEmpty()

    val todayDailyNote: NoteLibraryCardData?
        get() = dailyNoteByDate[todayKey]
}

class CalendarNotesViewModel(
    noteRepository: NoteRepository,
) : ViewModel() {

    private val initialToday = CalendarDateUtil.today()
    private val displayedYearMonth = MutableStateFlow(initialToday.year to initialToday.month)
    private val selectedDateKey = MutableStateFlow(initialToday.dateKey)

    val uiState: StateFlow<CalendarNotesUiState> = combine(
        noteRepository.observeLibraryCards(),
        displayedYearMonth,
        selectedDateKey,
    ) { allNotes, (year, month), selectedKey ->
        val todayKey = CalendarDateUtil.todayKey()
        val dailyMap = LinkedHashMap<String, NoteLibraryCardData>()
        val regularMap = LinkedHashMap<String, MutableList<NoteLibraryCardData>>()

        for (card in allNotes) {
            val dailyKey = card.dailyDateKey
            if (!dailyKey.isNullOrBlank()) {
                val existing = dailyMap[dailyKey]
                if (existing == null || card.updatedAt > existing.updatedAt) {
                    dailyMap[dailyKey] = card
                }
            } else {
                val dateKey = CalendarDateUtil.timestampToDateKey(card.createdAt)
                regularMap.getOrPut(dateKey) { mutableListOf() }.add(card)
            }
        }

        CalendarNotesUiState(
            displayedYear = year,
            displayedMonth = month,
            selectedDateKey = selectedKey,
            todayKey = todayKey,
            monthCells = CalendarDateUtil.buildMonthGrid(year, month, todayKey),
            dailyNoteByDate = dailyMap,
            regularNotesByDate = regularMap,
            dailyStreakDays = CalendarDateUtil.computeDailyStreak(dailyMap.keys, todayKey),
            totalDailyNotes = dailyMap.size,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CalendarNotesUiState(),
    )

    fun selectDate(dateKey: String) {
        val parsed = CalendarDateUtil.parseDateKey(dateKey) ?: return
        selectedDateKey.value = parsed.dateKey
        if (displayedYearMonth.value != (parsed.year to parsed.month)) {
            displayedYearMonth.value = parsed.year to parsed.month
        }
    }

    fun previousMonth() {
        val (y, m) = displayedYearMonth.value
        displayedYearMonth.value = CalendarDateUtil.shiftMonth(y, m, -1)
    }

    fun nextMonth() {
        val (y, m) = displayedYearMonth.value
        displayedYearMonth.value = CalendarDateUtil.shiftMonth(y, m, +1)
    }

    fun jumpToToday() {
        val t = CalendarDateUtil.today()
        displayedYearMonth.value = t.year to t.month
        selectedDateKey.value = t.dateKey
    }
}
