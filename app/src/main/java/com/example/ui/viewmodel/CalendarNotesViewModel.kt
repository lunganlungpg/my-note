package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.calendar.CalendarDateUtil
import com.example.calendar.CalendarGridCell
import com.example.calendar.CalendarItem
import com.example.calendar.CalendarItemDraft
import com.example.calendar.CalendarItemKind
import com.example.calendar.CalendarViewMode
import com.example.calendar.ItemPriority
import com.example.calendar.WorkProblemStatus
import com.example.data.local.CalendarRepository
import com.example.data.local.NoteRepository
import com.example.model.NoteLibraryCardData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CalendarNotesUiState(
    val viewMode: CalendarViewMode = CalendarViewMode.MONTH,
    val displayedYear: Int = CalendarDateUtil.today().year,
    val displayedMonth: Int = CalendarDateUtil.today().month,
    val selectedDateKey: String = CalendarDateUtil.todayKey(),
    val todayKey: String = CalendarDateUtil.todayKey(),
    val monthCells: List<CalendarGridCell> = CalendarDateUtil.buildMonthGrid(
        CalendarDateUtil.today().year,
        CalendarDateUtil.today().month,
        CalendarDateUtil.todayKey(),
    ),
    val weekDays: List<CalendarGridCell> = CalendarDateUtil.buildWeekDays(
        CalendarDateUtil.todayKey(),
        CalendarDateUtil.todayKey(),
    ),
    val dailyNoteByDate: Map<String, NoteLibraryCardData> = emptyMap(),
    val regularNotesByDate: Map<String, List<NoteLibraryCardData>> = emptyMap(),
    val allNotes: List<NoteLibraryCardData> = emptyList(),
    val notesById: Map<String, NoteLibraryCardData> = emptyMap(),
    val allCalendarItems: List<CalendarItem> = emptyList(),
    val itemsByDate: Map<String, List<CalendarItem>> = emptyMap(),
    val workStatusFilter: WorkProblemStatus? = null,
    val workPriorityFilter: ItemPriority? = null,
    val dailyStreakDays: Int = 0,
    val totalDailyNotes: Int = 0,
) {
    val monthTitle: String
        get() = CalendarDateUtil.formatMonthYear(displayedYear, displayedMonth)

    val weekRangeLabel: String
        get() = CalendarDateUtil.formatWeekRange(weekDays)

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

    val selectedDayItems: List<CalendarItem>
        get() = sortChronologically(itemsByDate[selectedDateKey].orEmpty())

    val selectedDayTimelineItems: List<CalendarItem>
        get() = sortChronologically(
            selectedDayItems.filter { item ->
                item.kind != CalendarItemKind.WORK_PROBLEM || item.timeMinutes != null
            },
        )

    val selectedDayWorkProblems: List<CalendarItem>
        get() = sortWorkProblems(
            selectedDayItems.filter { it.kind == CalendarItemKind.WORK_PROBLEM },
        )

    val allWorkProblems: List<CalendarItem>
        get() = sortWorkProblems(
            allCalendarItems.filter { it.kind == CalendarItemKind.WORK_PROBLEM },
        )

    val filteredWorkProblems: List<CalendarItem>
        get() = allWorkProblems.filter { item ->
            (workStatusFilter == null || item.status == workStatusFilter) &&
                (workPriorityFilter == null || item.priority == workPriorityFilter)
        }

    val overdueWorkProblems: List<CalendarItem>
        get() = sortWorkProblems(
            allCalendarItems.filter { item ->
                item.kind == CalendarItemKind.WORK_PROBLEM &&
                    !item.isSolvedOrDone &&
                    CalendarDateUtil.isOverdueDate(item.dateKey, todayKey)
            },
        )

    val openWorkProblemsCount: Int
        get() = allCalendarItems.count { it.kind == CalendarItemKind.WORK_PROBLEM && !it.isSolvedOrDone }

    val activeRemindersCount: Int
        get() = allCalendarItems.count { it.reminderEnabled && !it.isSolvedOrDone && it.reminderAtMillis != null }

    val pendingAlertsCount: Int
        get() = allCalendarItems.count { !it.isSolvedOrDone && it.dateKey <= todayKey }

    val weekItemsByDate: Map<String, List<CalendarItem>>
        get() = weekDays.associate { cell ->
            cell.day.dateKey to sortChronologically(itemsByDate[cell.day.dateKey].orEmpty())
        }

    companion object {
        fun sortChronologically(items: List<CalendarItem>): List<CalendarItem> {
            return items.sortedWith(
                compareBy<CalendarItem>(
                    { it.isSolvedOrDone },
                    { it.timeMinutes == null },
                    { it.timeMinutes ?: Int.MAX_VALUE },
                    { it.priority.sortWeight },
                    { -it.updatedAt },
                ),
            )
        }

        fun sortWorkProblems(items: List<CalendarItem>): List<CalendarItem> {
            return items.sortedWith(
                compareBy<CalendarItem>(
                    { it.isSolvedOrDone },
                    { it.priority.sortWeight },
                    { it.dateKey },
                    { it.timeMinutes ?: Int.MAX_VALUE },
                    { -it.updatedAt },
                ),
            )
        }
    }
}

class CalendarNotesViewModel(
    noteRepository: NoteRepository,
    private val calendarRepository: CalendarRepository? = null,
    private val onScheduleReminder: (CalendarItem) -> Unit = {},
    private val onCancelReminder: (String) -> Unit = {},
) : ViewModel() {

    private val initialToday = CalendarDateUtil.today()
    private val viewModeFlow = MutableStateFlow(CalendarViewMode.MONTH)
    private val displayedYearMonth = MutableStateFlow(initialToday.year to initialToday.month)
    private val selectedDateKey = MutableStateFlow(initialToday.dateKey)
    private val workStatusFilterFlow = MutableStateFlow<WorkProblemStatus?>(null)
    private val workPriorityFilterFlow = MutableStateFlow<ItemPriority?>(null)

    private val calendarItemsFlow = calendarRepository?.observeAllItems() ?: flowOf(emptyList())

    private val filterAndDateFlow = combine(
        viewModeFlow,
        displayedYearMonth,
        selectedDateKey,
        workStatusFilterFlow,
        workPriorityFilterFlow,
    ) { mode, yearMonth, selectedKey, statusFilter, priorityFilter ->
        FilterAndDateTuple(mode, yearMonth, selectedKey, statusFilter, priorityFilter)
    }

    val uiState: StateFlow<CalendarNotesUiState> = combine(
        noteRepository.observeLibraryCards(),
        calendarItemsFlow,
        filterAndDateFlow,
    ) { allNotes, allItems, nav ->
        val todayKey = CalendarDateUtil.todayKey()
        val dailyMap = LinkedHashMap<String, NoteLibraryCardData>()
        val regularMap = LinkedHashMap<String, MutableList<NoteLibraryCardData>>()
        val byId = LinkedHashMap<String, NoteLibraryCardData>()

        for (card in allNotes) {
            byId[card.id] = card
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

        val itemsGrouped = allItems.groupBy { it.dateKey }
        val (year, month) = nav.yearMonth

        CalendarNotesUiState(
            viewMode = nav.viewMode,
            displayedYear = year,
            displayedMonth = month,
            selectedDateKey = nav.selectedDateKey,
            todayKey = todayKey,
            monthCells = CalendarDateUtil.buildMonthGrid(year, month, todayKey),
            weekDays = CalendarDateUtil.buildWeekDays(nav.selectedDateKey, todayKey),
            dailyNoteByDate = dailyMap,
            regularNotesByDate = regularMap,
            allNotes = allNotes,
            notesById = byId,
            allCalendarItems = allItems,
            itemsByDate = itemsGrouped,
            workStatusFilter = nav.statusFilter,
            workPriorityFilter = nav.priorityFilter,
            dailyStreakDays = CalendarDateUtil.computeDailyStreak(dailyMap.keys, todayKey),
            totalDailyNotes = dailyMap.size,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CalendarNotesUiState(),
    )

    fun setViewMode(mode: CalendarViewMode) {
        viewModeFlow.value = mode
    }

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

    fun previousWeek() {
        val shifted = CalendarDateUtil.shiftWeek(selectedDateKey.value, -1)
        selectDate(shifted)
    }

    fun nextWeek() {
        val shifted = CalendarDateUtil.shiftWeek(selectedDateKey.value, +1)
        selectDate(shifted)
    }

    fun jumpToToday() {
        val t = CalendarDateUtil.today()
        displayedYearMonth.value = t.year to t.month
        selectedDateKey.value = t.dateKey
    }

    fun setWorkStatusFilter(status: WorkProblemStatus?) {
        workStatusFilterFlow.value = status
    }

    fun setWorkPriorityFilter(priority: ItemPriority?) {
        workPriorityFilterFlow.value = priority
    }

    fun saveCalendarItem(draft: CalendarItemDraft) {
        val repo = calendarRepository ?: return
        viewModelScope.launch {
            val saved = repo.saveItem(draft)
            if (saved.reminderEnabled && !saved.isSolvedOrDone && saved.reminderAtMillis != null) {
                onScheduleReminder(saved)
            } else {
                onCancelReminder(saved.id)
            }
            selectDate(saved.dateKey)
        }
    }

    fun toggleItemCompleted(itemId: String) {
        val repo = calendarRepository ?: return
        viewModelScope.launch {
            val updated = repo.toggleCompleted(itemId) ?: return@launch
            if (updated.isSolvedOrDone || !updated.reminderEnabled || updated.reminderAtMillis == null) {
                onCancelReminder(updated.id)
            } else {
                onScheduleReminder(updated)
            }
        }
    }

    fun updateWorkStatus(itemId: String, status: WorkProblemStatus) {
        val repo = calendarRepository ?: return
        viewModelScope.launch {
            val updated = repo.updateWorkStatus(itemId, status) ?: return@launch
            if (updated.isSolvedOrDone || !updated.reminderEnabled || updated.reminderAtMillis == null) {
                onCancelReminder(updated.id)
            } else {
                onScheduleReminder(updated)
            }
        }
    }

    fun snoozeItemReminder(itemId: String, delayMinutes: Int = 15) {
        val repo = calendarRepository ?: return
        viewModelScope.launch {
            val updated = repo.snoozeReminder(itemId, delayMinutes) ?: return@launch
            onScheduleReminder(updated)
        }
    }

    fun linkNoteToItem(itemId: String, noteId: String?) {
        val repo = calendarRepository ?: return
        viewModelScope.launch {
            repo.linkNoteToItem(itemId, noteId)
        }
    }

    fun deleteCalendarItem(itemId: String) {
        val repo = calendarRepository ?: return
        viewModelScope.launch {
            onCancelReminder(itemId)
            repo.deleteItem(itemId)
        }
    }

    private data class FilterAndDateTuple(
        val viewMode: CalendarViewMode,
        val yearMonth: Pair<Int, Int>,
        val selectedDateKey: String,
        val statusFilter: WorkProblemStatus?,
        val priorityFilter: ItemPriority?,
    )
}
