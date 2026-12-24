package com.example.ui.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.calendar.CalendarDateUtil
import com.example.calendar.CalendarGridCell
import com.example.model.NoteLibraryCardData
import com.example.ui.components.BottomInsetSpacer
import com.example.ui.components.ScreenScaffold
import com.example.ui.components.ToolButton
import com.example.ui.viewmodel.CalendarNotesUiState
import com.example.ui.viewmodel.CalendarNotesViewModel

/** One note per day, on a month calendar. */
@Composable
fun CalendarNotesScreen(
    viewModel: CalendarNotesViewModel,
    onBack: () -> Unit,
    onOpenDailyNote: (dateKey: String) -> Unit,
    onOpenNote: (noteId: String) -> Unit,
    onCreateNoteForDate: (dateKey: String) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    ScreenScaffold(
        "Daily notes", "calendar_screen", onBack, maxWidth = 1000.dp,
        actions = {
            if (!state.isSelectedToday || !state.isViewingCurrentMonth) TextButton(viewModel::jumpToToday, Modifier.testTag("calendar_today")) { Text("Today") }
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val beside = maxWidth >= 640.dp
            val month: @Composable (Modifier) -> Unit = { MonthGrid(state, viewModel, it) }
            val day: @Composable (Modifier) -> Unit = { DayNotes(state, onOpenDailyNote, onOpenNote, onCreateNoteForDate, it) }
            if (beside) {
                Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1.1f).verticalScroll(rememberScrollState())) { month(Modifier); BottomInsetSpacer() }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { day(Modifier); BottomInsetSpacer() }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                    month(Modifier)
                    day(Modifier.padding(top = 14.dp))
                    BottomInsetSpacer()
                }
            }
        }
    }
}

@Composable
private fun MonthGrid(state: CalendarNotesUiState, viewModel: CalendarNotesViewModel, modifier: Modifier) {
    val weekdays = remember { CalendarDateUtil.weekdayLabels() }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(state.monthTitle, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 6.dp).semantics { heading() })
            ToolButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month", viewModel::previousMonth, Modifier.testTag("previous_month"))
            ToolButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month", viewModel::nextMonth, Modifier.testTag("next_month"))
        }
        Row {
            for (name in weekdays) {
                Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
            }
        }
        for (week in state.monthCells.chunked(7)) {
            Row { for (cell in week) Day(cell, state, Modifier.weight(1f)) { viewModel.selectDate(cell.day.dateKey) } }
        }
    }
}

@Composable
private fun Day(cell: CalendarGridCell, state: CalendarNotesUiState, modifier: Modifier, onClick: () -> Unit) {
    val key = cell.day.dateKey
    val chosen = key == state.selectedDateKey
    val daily = key in state.dailyNoteByDate
    val others = state.regularNotesByDate[key]?.size ?: 0
    val colors = MaterialTheme.colorScheme
    val label = CalendarDateUtil.formatFullDate(key) + (if (daily) ", has a daily note" else "") + (if (others > 0) ", $others more" else "")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        modifier = modifier
            .heightIn(min = 50.dp)
            .padding(2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (chosen) colors.primaryContainer else Color.Transparent)
            .then(if (cell.isToday) Modifier.border(1.5.dp, colors.primary, RoundedCornerShape(14.dp)) else Modifier)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label; selected = chosen }
            .testTag("day_$key"),
    ) {
        Text(
            cell.day.day.toString(), style = MaterialTheme.typography.titleSmall,
            color = when {
                chosen -> colors.onPrimaryContainer
                cell.isCurrentMonth -> colors.onBackground
                else -> colors.onSurfaceVariant.copy(alpha = 0.5f)
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(top = 3.dp).heightIn(min = 6.dp)) {
            if (daily) Box(Modifier.size(6.dp).background(colors.primary, CircleShape))
            if (others > 0) Box(Modifier.size(6.dp).background(colors.outline, CircleShape))
        }
    }
}

@Composable
private fun DayNotes(
    state: CalendarNotesUiState, onOpenDailyNote: (String) -> Unit, onOpenNote: (String) -> Unit, onCreate: (String) -> Unit, modifier: Modifier,
) {
    val daily = state.selectedDailyNote
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(state.selectedDateFullLabel, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        if (state.dailyStreakDays > 1) {
            Text("${state.dailyStreakDays} days in a row", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
        }
        Button({ onOpenDailyNote(state.selectedDateKey) }, Modifier.testTag("open_daily_note")) { Text(if (daily == null) "Start the daily note" else "Open the daily note") }
        for (card in state.selectedDayRegularNotes) DayNoteRow(card) { onOpenNote(card.id) }
        TextButton({ onCreate(state.selectedDateKey) }, Modifier.testTag("create_note_for_day")) { Text("Another note for this day") }
    }
}

@Composable
private fun DayNoteRow(card: NoteLibraryCardData, onOpen: () -> Unit) {
    Surface(
        onClick = onOpen, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth().testTag("day_note"),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(card.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (card.pageCount == 1) "1 page" else "${card.pageCount} pages", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
