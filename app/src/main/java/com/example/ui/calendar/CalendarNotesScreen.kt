package com.example.ui.calendar

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.model.NoteLibraryCardData
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioPaper
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceVariant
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
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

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
                        val sub = when (uiState.totalDailyNotes) {
                            0 -> "Tap any date to start a daily sheet"
                            1 -> "1 daily note saved"
                            else -> "${uiState.totalDailyNotes} daily notes saved"
                        }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateInkMuted,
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
                                .padding(end = 12.dp)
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

            if (isExpanded) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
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
                        MonthCalendarCard(
                            uiState = uiState,
                            onPreviousMonth = viewModel::previousMonth,
                            onNextMonth = viewModel::nextMonth,
                            onSelectDate = viewModel::selectDate,
                        )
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
                    )
                    Spacer(modifier = Modifier.height(16.dp))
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
                val subtitle = if (todayNote != null) {
                    val pages = if (todayNote.pageCount == 1) "1 page" else "${todayNote.pageCount} pages"
                    "$todayFormatted · $pages · Tap to resume"
                } else {
                    "$todayFormatted · Tap to start writing"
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
                        CalendarDayCellItem(
                            cell = cell,
                            isSelected = dateKey == uiState.selectedDateKey,
                            hasDailyNote = hasDaily,
                            hasRegularNotes = hasRegular,
                            onClick = { onSelectDate(dateKey) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Subtle legend row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, start = 6.dp, end = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LegendDotItem(color = CobaltPrimary, label = stringResource(R.string.action_daily_note))
                LegendDotItem(color = EmeraldSuccess, label = "Notebooks")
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
        horizontalArrangement = Arrangement.spacedBy(5.dp),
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
