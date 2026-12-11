package com.example.ui.calendar

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.calendar.CalendarDateUtil
import com.example.calendar.CalendarGridCell
import com.example.calendar.CalendarItem
import com.example.calendar.CalendarItemCategories
import com.example.calendar.CalendarItemDraft
import com.example.calendar.CalendarItemKind
import com.example.calendar.CalendarViewMode
import com.example.calendar.WorkProblemStatus
import com.example.model.NoteLibraryCardData
import com.example.reminder.ReminderNotificationHelper
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.ErrorContainerLight
import com.example.ui.theme.ErrorOnContainer
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioPaper
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.TargetRed
import com.example.ui.viewmodel.CalendarNotesUiState
import com.example.ui.viewmodel.CalendarNotesViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarNotesScreen(
    viewModel: CalendarNotesViewModel,
    onBack: () -> Unit,
    onOpenDailyNote: (dateKey: String) -> Unit,
    onOpenNote: (noteId: String) -> Unit,
    onCreateNoteForDate: (dateKey: String) -> Unit,
    onCreateAndLinkNoteForItem: (itemId: String, title: String, dateKey: String) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var activeEditorDraft by remember { mutableStateOf<CalendarItemDraft?>(null) }
    var hasNotificationPermission by remember {
        mutableStateOf(ReminderNotificationHelper.hasNotificationPermission(context))
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotificationPermission = granted || ReminderNotificationHelper.hasNotificationPermission(context)
    }

    fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun openNewItemEditor(kind: CalendarItemKind) {
        activeEditorDraft = CalendarItemDraft(
            dateKey = uiState.selectedDateKey,
            timeMinutes = if (kind == CalendarItemKind.WORK_PROBLEM) null else 9 * 60,
            kind = kind,
            category = CalendarItemCategories.defaultsFor(kind).first(),
            reminderEnabled = kind == CalendarItemKind.REMINDER || kind == CalendarItemKind.TIMELINE,
            reminderMinutesBefore = if (kind == CalendarItemKind.REMINDER) 0 else 10,
        )
    }

    fun openEditItemEditor(item: CalendarItem) {
        activeEditorDraft = CalendarItemDraft(
            existingId = item.id,
            title = item.title,
            description = item.description,
            dateKey = item.dateKey,
            timeMinutes = item.timeMinutes,
            endTimeMinutes = item.endTimeMinutes,
            kind = item.kind,
            category = item.category,
            priority = item.priority,
            status = item.status,
            reminderEnabled = item.reminderEnabled,
            reminderMinutesBefore = item.reminderMinutesBefore,
            linkedNoteId = item.linkedNoteId,
            isCompleted = item.isCompleted,
        )
    }

    fun openOrCreateLinkedNoteForItem(item: CalendarItem) {
        val linkedId = item.linkedNoteId
        if (!linkedId.isNullOrBlank() && uiState.notesById.containsKey(linkedId)) {
            onOpenNote(linkedId)
        } else {
            onCreateAndLinkNoteForItem(item.id, "${item.kind.label}: ${item.title}", item.dateKey)
        }
    }

    BackHandler(onBack = onBack)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("calendar_notes_screen"),
        containerColor = StudioPaper,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.title_calendar_notes),
                            style = MaterialTheme.typography.titleLarge,
                            color = SlateInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sub = buildString {
                            append(
                                when (uiState.totalDailyNotes) {
                                    0 -> "Tap a date for daily notes"
                                    1 -> "1 daily note"
                                    else -> "${uiState.totalDailyNotes} daily notes"
                                },
                            )
                            if (uiState.openWorkProblemsCount > 0) {
                                append(" · ${uiState.openWorkProblemsCount} work open")
                            }
                            if (uiState.activeRemindersCount > 0) {
                                append(" · ${uiState.activeRemindersCount} reminders")
                            }
                        }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateInkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("calendar_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back_to_canvas),
                            tint = SlateInk,
                        )
                    }
                },
                actions = {
                    if (uiState.dailyStreakDays > 0) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = EmeraldContainer,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .testTag("calendar_streak_badge"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LocalFireDepartment,
                                    contentDescription = null,
                                    tint = EmeraldSuccess,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "${uiState.dailyStreakDays}d",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = EmeraldSuccess,
                                )
                            }
                        }
                    }

                    if (!uiState.isSelectedToday || !uiState.isViewingCurrentMonth) {
                        Surface(
                            onClick = viewModel::jumpToToday,
                            shape = RoundedCornerShape(16.dp),
                            color = CobaltContainer,
                            border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .testTag("calendar_today_button"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Today,
                                    contentDescription = null,
                                    tint = CobaltPrimary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = stringResource(R.string.action_today),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CobaltOnContainer,
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = {
                            openNewItemEditor(
                                if (uiState.viewMode == CalendarViewMode.WORK) {
                                    CalendarItemKind.WORK_PROBLEM
                                } else {
                                    CalendarItemKind.TIMELINE
                                },
                            )
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = CobaltPrimary,
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .testTag("calendar_add_item_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Add",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = StudioPaper),
            )
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(StudioPaper, Color(0xFFF2F6FD)),
                    ),
                )
                .padding(innerPadding)
                .navigationBarsPadding(),
        ) {
            val isExpanded = maxWidth >= 720.dp

            Column(modifier = Modifier.fillMaxSize()) {
                CalendarViewModeBar(
                    selectedMode = uiState.viewMode,
                    openWorkCount = uiState.openWorkProblemsCount,
                    onSelectMode = viewModel::setViewMode,
                    modifier = Modifier.padding(
                        horizontal = if (isExpanded) 20.dp else 16.dp,
                        vertical = 6.dp,
                    ),
                )

                if (uiState.activeRemindersCount > 0 && !hasNotificationPermission) {
                    Box(
                        modifier = Modifier.padding(
                            horizontal = if (isExpanded) 20.dp else 16.dp,
                            vertical = 4.dp,
                        ),
                    ) {
                        NotificationPermissionBanner(
                            onRequestPermission = { requestNotificationsIfNeeded() },
                        )
                    }
                }

                when (uiState.viewMode) {
                    CalendarViewMode.WORK -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(
                                    horizontal = if (isExpanded) 24.dp else 16.dp,
                                    vertical = 10.dp,
                                ),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            WorkProblemsBoardSection(
                                uiState = uiState,
                                onSelectStatusFilter = viewModel::setWorkStatusFilter,
                                onSelectPriorityFilter = viewModel::setWorkPriorityFilter,
                                onAddWorkProblem = { openNewItemEditor(CalendarItemKind.WORK_PROBLEM) },
                                onSetStatus = viewModel::updateWorkStatus,
                                onSnooze = { id -> viewModel.snoozeItemReminder(id, 15) },
                                onEditItem = { openEditItemEditor(it) },
                                onOpenOrCreateNote = { openOrCreateLinkedNoteForItem(it) },
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                    CalendarViewMode.MONTH, CalendarViewMode.WEEK -> {
                        if (isExpanded) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(20.dp),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1.05f)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    TodayDailyNoteHeroCard(
                                        uiState = uiState,
                                        onOpenTodayDaily = { onOpenDailyNote(uiState.todayKey) },
                                    )
                                    if (uiState.viewMode == CalendarViewMode.MONTH) {
                                        MonthCalendarCard(
                                            uiState = uiState,
                                            onPreviousMonth = viewModel::previousMonth,
                                            onNextMonth = viewModel::nextMonth,
                                            onSelectDate = viewModel::selectDate,
                                        )
                                    } else {
                                        WeekCalendarCard(
                                            uiState = uiState,
                                            onPreviousWeek = viewModel::previousWeek,
                                            onNextWeek = viewModel::nextWeek,
                                            onSelectDate = viewModel::selectDate,
                                        )
                                        WeeklyScheduleOverview(
                                            uiState = uiState,
                                            onSelectDate = viewModel::selectDate,
                                            onToggleComplete = viewModel::toggleItemCompleted,
                                            onEditItem = { openEditItemEditor(it) },
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(0.95f)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    SelectedDayAgendaSection(
                                        uiState = uiState,
                                        onOpenDailyNote = onOpenDailyNote,
                                        onOpenNote = onOpenNote,
                                        onCreateNoteForDate = onCreateNoteForDate,
                                        onQuickAddItem = { openNewItemEditor(it) },
                                        onToggleItemCompleted = viewModel::toggleItemCompleted,
                                        onSetWorkStatus = viewModel::updateWorkStatus,
                                        onSnoozeItem = { id -> viewModel.snoozeItemReminder(id, 15) },
                                        onEditItem = { openEditItemEditor(it) },
                                        onOpenOrCreateLinkedNote = { openOrCreateLinkedNoteForItem(it) },
                                    )
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                if (uiState.viewMode == CalendarViewMode.MONTH) {
                                    TodayDailyNoteHeroCard(
                                        uiState = uiState,
                                        onOpenTodayDaily = { onOpenDailyNote(uiState.todayKey) },
                                    )
                                    MonthCalendarCard(
                                        uiState = uiState,
                                        onPreviousMonth = viewModel::previousMonth,
                                        onNextMonth = viewModel::nextMonth,
                                        onSelectDate = viewModel::selectDate,
                                    )
                                    SelectedDayAgendaSection(
                                        uiState = uiState,
                                        onOpenDailyNote = onOpenDailyNote,
                                        onOpenNote = onOpenNote,
                                        onCreateNoteForDate = onCreateNoteForDate,
                                        onQuickAddItem = { openNewItemEditor(it) },
                                        onToggleItemCompleted = viewModel::toggleItemCompleted,
                                        onSetWorkStatus = viewModel::updateWorkStatus,
                                        onSnoozeItem = { id -> viewModel.snoozeItemReminder(id, 15) },
                                        onEditItem = { openEditItemEditor(it) },
                                        onOpenOrCreateLinkedNote = { openOrCreateLinkedNoteForItem(it) },
                                    )
                                } else {
                                    WeekCalendarCard(
                                        uiState = uiState,
                                        onPreviousWeek = viewModel::previousWeek,
                                        onNextWeek = viewModel::nextWeek,
                                        onSelectDate = viewModel::selectDate,
                                    )
                                    WeeklyScheduleOverview(
                                        uiState = uiState,
                                        onSelectDate = viewModel::selectDate,
                                        onToggleComplete = viewModel::toggleItemCompleted,
                                        onEditItem = { openEditItemEditor(it) },
                                    )
                                    SelectedDayAgendaSection(
                                        uiState = uiState,
                                        onOpenDailyNote = onOpenDailyNote,
                                        onOpenNote = onOpenNote,
                                        onCreateNoteForDate = onCreateNoteForDate,
                                        onQuickAddItem = { openNewItemEditor(it) },
                                        onToggleItemCompleted = viewModel::toggleItemCompleted,
                                        onSetWorkStatus = viewModel::updateWorkStatus,
                                        onSnoozeItem = { id -> viewModel.snoozeItemReminder(id, 15) },
                                        onEditItem = { openEditItemEditor(it) },
                                        onOpenOrCreateLinkedNote = { openOrCreateLinkedNoteForItem(it) },
                                    )
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    activeEditorDraft?.let { draft ->
        CalendarItemEditorDialog(
            initialDraft = draft,
            availableNotes = uiState.allNotes,
            onDismiss = { activeEditorDraft = null },
            onSave = { updatedDraft ->
                if (updatedDraft.reminderEnabled) {
                    requestNotificationsIfNeeded()
                }
                viewModel.saveCalendarItem(updatedDraft)
                activeEditorDraft = null
            },
            onDelete = draft.existingId?.let { existingId ->
                {
                    viewModel.deleteCalendarItem(existingId)
                    activeEditorDraft = null
                }
            },
        )
    }
}

@Composable
private fun CalendarViewModeBar(
    selectedMode: CalendarViewMode,
    openWorkCount: Int,
    onSelectMode: (CalendarViewMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = StudioSurfaceVariant,
        border = BorderStroke(1.dp, StudioBorder),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CalendarViewMode.entries.forEach { mode ->
                val isSelected = selectedMode == mode
                val label = if (mode == CalendarViewMode.WORK && openWorkCount > 0) {
                    "${mode.label} ($openWorkCount)"
                } else {
                    mode.label
                }
                Surface(
                    onClick = { onSelectMode(mode) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) StudioSurface else Color.Transparent,
                    shadowElevation = if (isSelected) 1.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calendar_tab_${mode.name}"),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (isSelected) CobaltPrimary else SlateInkMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TodayDailyNoteHeroCard(
    uiState: CalendarNotesUiState,
    onOpenTodayDaily: () -> Unit,
) {
    val todayNote = uiState.todayDailyNote
    val todayFormatted = CalendarDateUtil.formatShortDisplayDate(uiState.todayKey)
    val todayPendingCount = uiState.itemsByDate[uiState.todayKey].orEmpty().count { !it.isSolvedOrDone }

    Surface(
        onClick = onOpenTodayDaily,
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(CobaltPrimary, Color(0xFF4338CA)),
                ),
            )
            .testTag("calendar_open_today_daily_button"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.White.copy(alpha = 0.18f),
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.EditNote,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.action_todays_daily_note),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = buildString {
                    append(todayFormatted)
                    if (todayNote != null) {
                        val pages = if (todayNote.pageCount == 1) "1 page" else "${todayNote.pageCount} pages"
                        append(" · $pages")
                    } else {
                        append(" · Tap to start writing")
                    }
                    if (todayPendingCount > 0) {
                        append(" · $todayPendingCount due today")
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.White,
            ) {
                Text(
                    text = if (todayNote != null) "Resume" else "Start",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = CobaltPrimary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun MonthCalendarCard(
    uiState: CalendarNotesUiState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectDate: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, StudioBorder),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("calendar_month_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Month navigation header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = onPreviousMonth,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("calendar_prev_month_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.cd_prev_month),
                        tint = SlateInk,
                    )
                }

                Text(
                    text = uiState.monthTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = SlateInk,
                    modifier = Modifier.testTag("calendar_month_title"),
                )

                IconButton(
                    onClick = onNextMonth,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("calendar_next_month_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.cd_next_month),
                        tint = SlateInk,
                    )
                }
            }

            // Weekday headers
            Row(modifier = Modifier.fillMaxWidth()) {
                CalendarDateUtil.WEEKDAY_LABELS.forEach { dayLabel ->
                    Text(
                        text = dayLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = SlateInkMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 6-row calendar day grid
            val weeks = uiState.monthCells.chunked(7)
            weeks.forEach { week ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    week.forEach { cell ->
                        val dateKey = cell.day.dateKey
                        val hasDaily = uiState.dailyNoteByDate.containsKey(dateKey)
                        val hasRegular = !uiState.regularNotesByDate[dateKey].isNullOrEmpty()
                        val dayItems = uiState.itemsByDate[dateKey].orEmpty()
                        val hasTimelineOrReminder = dayItems.any {
                            it.kind != CalendarItemKind.WORK_PROBLEM && !it.isSolvedOrDone
                        }
                        val hasOpenWork = dayItems.any {
                            it.kind == CalendarItemKind.WORK_PROBLEM && !it.isSolvedOrDone
                        }
                        CalendarDayCellItem(
                            cell = cell,
                            isSelected = dateKey == uiState.selectedDateKey,
                            hasDailyNote = hasDaily,
                            hasRegularNotes = hasRegular,
                            hasTimelineOrReminder = hasTimelineOrReminder,
                            hasOpenWork = hasOpenWork,
                            onClick = { onSelectDate(dateKey) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Legend row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, start = 6.dp, end = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LegendDotItem(color = CobaltPrimary, label = stringResource(R.string.action_daily_note))
                LegendDotItem(color = EmeraldSuccess, label = "Notebooks")
                LegendDotItem(color = AmberWarning, label = "Timeline")
                LegendDotItem(color = TargetRed, label = "Work")
            }
        }
    }
}

@Composable
private fun CalendarDayCellItem(
    cell: CalendarGridCell,
    isSelected: Boolean,
    hasDailyNote: Boolean,
    hasRegularNotes: Boolean,
    hasTimelineOrReminder: Boolean,
    hasOpenWork: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor = when {
        isSelected -> CobaltPrimary
        cell.isToday -> CobaltContainer.copy(alpha = 0.65f)
        else -> Color.Transparent
    }
    val borderStroke = when {
        !isSelected && cell.isToday -> BorderStroke(1.25.dp, CobaltPrimary)
        else -> null
    }
    val textColor = when {
        isSelected -> Color.White
        !cell.isCurrentMonth -> SlateInkMuted.copy(alpha = 0.38f)
        cell.isToday -> CobaltOnContainer
        else -> SlateInk
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = borderStroke,
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("calendar_day_${cell.day.dateKey}"),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = cell.day.day.toString(),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = JetBrainsMono,
                    fontWeight = if (isSelected || cell.isToday) FontWeight.Bold else FontWeight.Medium,
                ),
                color = textColor,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(6.dp),
            ) {
                if (hasDailyNote) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) Color.White else CobaltPrimary),
                    )
                }
                if (hasRegularNotes) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) Color.White.copy(alpha = 0.78f) else EmeraldSuccess),
                    )
                }
                if (hasTimelineOrReminder) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) Color(0xFFFDE68A) else AmberWarning),
                    )
                }
                if (hasOpenWork) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) Color(0xFFFCA5A5) else TargetRed),
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDotItem(
    color: Color,
    label: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SlateInkMuted,
        )
    }
}

@Composable
private fun SelectedDayAgendaSection(
    uiState: CalendarNotesUiState,
    onOpenDailyNote: (dateKey: String) -> Unit,
    onOpenNote: (noteId: String) -> Unit,
    onCreateNoteForDate: (dateKey: String) -> Unit,
    onQuickAddItem: (CalendarItemKind) -> Unit,
    onToggleItemCompleted: (String) -> Unit,
    onSetWorkStatus: (String, WorkProblemStatus) -> Unit,
    onSnoozeItem: (String) -> Unit,
    onEditItem: (CalendarItem) -> Unit,
    onOpenOrCreateLinkedNote: (CalendarItem) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Selected Date Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Filled.CalendarMonth,
                    contentDescription = null,
                    tint = CobaltPrimary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = uiState.selectedDateFullLabel,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = SlateInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("calendar_selected_date_label"),
                )
            }
            if (uiState.isSelectedToday) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CobaltContainer,
                ) {
                    Text(
                        text = stringResource(R.string.action_today),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = CobaltOnContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }

        // Quick-add pills for Timeline, Work Problem, Reminder
        QuickAddActionRow(
            onAddTimeline = { onQuickAddItem(CalendarItemKind.TIMELINE) },
            onAddWorkProblem = { onQuickAddItem(CalendarItemKind.WORK_PROBLEM) },
            onAddReminder = { onQuickAddItem(CalendarItemKind.REMINDER) },
        )

        // Chronological Daily Timeline & Reminders
        Text(
            text = stringResource(R.string.calendar_section_timeline),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = SlateInkMuted,
            modifier = Modifier.testTag("calendar_timeline_section_header"),
        )
        val timelineItems = uiState.selectedDayTimelineItems
        if (timelineItems.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = StudioSurfaceVariant.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.calendar_empty_timeline),
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateInkMuted,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                )
            }
        } else {
            timelineItems.forEach { item ->
                val linkedTitle = item.linkedNoteId?.let { uiState.notesById[it]?.title }
                TimelineItemRow(
                    item = item,
                    linkedNoteTitle = linkedTitle,
                    onToggleComplete = { onToggleItemCompleted(item.id) },
                    onSnooze = { onSnoozeItem(item.id) },
                    onEdit = { onEditItem(item) },
                    onOpenLinkedNote = onOpenNote,
                )
            }
        }

        // Work-Related Problems for Selected Date
        Text(
            text = stringResource(R.string.calendar_section_work_problems),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = SlateInkMuted,
            modifier = Modifier.testTag("calendar_work_section_header"),
        )
        val dayWorkProblems = uiState.selectedDayWorkProblems
        if (dayWorkProblems.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = StudioSurfaceVariant.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.calendar_empty_work_problems),
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateInkMuted,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                )
            }
        } else {
            dayWorkProblems.forEach { item ->
                val linkedTitle = item.linkedNoteId?.let { uiState.notesById[it]?.title }
                WorkProblemCard(
                    item = item,
                    linkedNoteTitle = linkedTitle,
                    todayKey = uiState.todayKey,
                    showDueDate = false,
                    onSetStatus = { status -> onSetWorkStatus(item.id, status) },
                    onSnooze = { onSnoozeItem(item.id) },
                    onEdit = { onEditItem(item) },
                    onOpenOrCreateNote = { onOpenOrCreateLinkedNote(item) },
                )
            }
        }

        // Overdue work problems callout when viewing today
        if (uiState.isSelectedToday && uiState.overdueWorkProblems.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ErrorContainerLight.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, TargetRed.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Overdue Work Problems (${uiState.overdueWorkProblems.size})",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = ErrorOnContainer,
                    )
                    uiState.overdueWorkProblems.take(3).forEach { overdue ->
                        val linkedTitle = overdue.linkedNoteId?.let { uiState.notesById[it]?.title }
                        WorkProblemCard(
                            item = overdue,
                            linkedNoteTitle = linkedTitle,
                            todayKey = uiState.todayKey,
                            showDueDate = true,
                            onSetStatus = { status -> onSetWorkStatus(overdue.id, status) },
                            onSnooze = { onSnoozeItem(overdue.id) },
                            onEdit = { onEditItem(overdue) },
                            onOpenOrCreateNote = { onOpenOrCreateLinkedNote(overdue) },
                        )
                    }
                }
            }
        }

        // Dedicated Daily Note Card for Selected Date
        val selectedDaily = uiState.selectedDailyNote
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = StudioSurface,
            border = BorderStroke(
                1.dp,
                if (selectedDaily != null) CobaltPrimary.copy(alpha = 0.45f) else StudioBorder,
            ),
            shadowElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("calendar_selected_daily_card"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CobaltContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.badge_daily),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = CobaltOnContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        Text(
                            text = selectedDaily?.title ?: CalendarDateUtil.formatDailyNoteTitle(uiState.selectedDateKey),
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (selectedDaily != null) {
                    val pagesLabel = if (selectedDaily.pageCount == 1) "1 page" else "${selectedDaily.pageCount} pages"
                    val strokesLabel = when (val s = selectedDaily.previewStrokes.size) {
                        0 -> "Blank sheet ready"
                        1 -> "1 ink stroke"
                        else -> "$s ink strokes"
                    }
                    Text(
                        text = "${selectedDaily.paperStyle.label} paper · $pagesLabel · $strokesLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateInkMuted,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.calendar_daily_empty_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateInkMuted,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onOpenDailyNote(uiState.selectedDateKey) },
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("calendar_open_selected_daily_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.EditNote,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (selectedDaily != null) {
                                stringResource(R.string.action_open_daily_note)
                            } else {
                                stringResource(R.string.action_start_daily_note)
                            },
                        )
                    }

                    OutlinedButton(
                        onClick = { onCreateNoteForDate(uiState.selectedDateKey) },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.testTag("calendar_new_note_for_date_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            tint = SlateInk,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_new_note),
                            color = SlateInk,
                        )
                    }
                }
            }
        }

        // Extra Notebooks Created on Selected Day
        Text(
            text = stringResource(R.string.calendar_notes_on_day),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = SlateInkMuted,
            modifier = Modifier.padding(top = 4.dp),
        )

        val regularNotes = uiState.selectedDayRegularNotes
        if (regularNotes.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = StudioSurfaceVariant.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.calendar_no_notes_on_day),
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateInkMuted,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                )
            }
        } else {
            regularNotes.forEach { card ->
                CalendarNoteRowItem(
                    card = card,
                    onClick = { onOpenNote(card.id) },
                )
            }
        }
    }
}

@Composable
private fun CalendarNoteRowItem(
    card: NoteLibraryCardData,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, StudioBorder),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("calendar_note_item_${card.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = EmeraldContainer,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = null,
                        tint = EmeraldSuccess,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = SlateInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val pagesLabel = if (card.pageCount == 1) "1 page" else "${card.pageCount} pages"
                Text(
                    text = "${card.paperStyle.label} · $pagesLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateInkMuted,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = SlateInkMuted,
            )
        }
    }
}
