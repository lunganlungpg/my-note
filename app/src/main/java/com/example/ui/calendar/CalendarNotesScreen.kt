package com.example.ui.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.calendar.CalendarDateUtil
import com.example.calendar.CalendarGridCell
import com.example.model.NoteLibraryCardData
import com.example.ui.components.AppButton
import com.example.ui.components.AppIcons
import com.example.ui.components.BottomInsetSpacer
import com.example.ui.components.ButtonLook
import com.example.ui.components.Group
import com.example.ui.components.MenuRow
import com.example.ui.components.Motion
import com.example.ui.components.SCREEN_EDGE
import com.example.ui.components.ScreenScaffold
import com.example.ui.components.ToolButton
import com.example.ui.components.penUnderline
import com.example.ui.components.pressable
import com.example.ui.viewmodel.CalendarNotesUiState
import com.example.ui.viewmodel.CalendarNotesViewModel

/** One note per day, on a month calendar. @param onBack null when it was opened from the bar of places. */
@Composable
fun CalendarNotesScreen(
    viewModel: CalendarNotesViewModel,
    onBack: (() -> Unit)?,
    onOpenDailyNote: (dateKey: String) -> Unit,
    onOpenNote: (noteId: String) -> Unit,
    onCreateNoteForDate: (dateKey: String) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (onBack != null) BackHandler(onBack = onBack)
    ScreenScaffold(
        "Calendar", "calendar_screen", onBack, maxWidth = 1000.dp,
        actions = {
            if (!state.isSelectedToday || !state.isViewingCurrentMonth) AppButton("Today", viewModel::jumpToToday, Modifier.padding(end = 8.dp).testTag("calendar_today"), ButtonLook.PAPER, small = true)
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val beside = maxWidth >= 620.dp
            val month: @Composable () -> Unit = { Month(state, viewModel) }
            val day: @Composable () -> Unit = { DayNotes(state, onOpenDailyNote, onOpenNote, onCreateNoteForDate) }
            if (beside) {
                Row(Modifier.fillMaxSize().padding(horizontal = SCREEN_EDGE), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1.1f).verticalScroll(rememberScrollState())) { month(); End() }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { day(); End() }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = SCREEN_EDGE)) {
                    month()
                    Spacer(Modifier.height(20.dp))
                    day()
                    End()
                }
            }
        }
    }
}

@Composable
private fun End() {
    BottomInsetSpacer()
    Spacer(Modifier.height(20.dp))
}

/** A sheet with one month. Swiping turns to the next or the last one. */
@Composable
private fun Month(state: CalendarNotesUiState, viewModel: CalendarNotesViewModel) {
    val weekdays = remember { CalendarDateUtil.weekdayLabels() }
    val mirrored by rememberUpdatedState(LocalLayoutDirection.current == LayoutDirection.Rtl)
    Surface(
        shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).pointerInput(Unit) {
            var moved = 0f
            detectHorizontalDragGestures(
                onDragStart = { moved = 0f },
                onDragEnd = {
                    val way = if (mirrored) -moved else moved
                    if (way < -48.dp.toPx()) viewModel.nextMonth() else if (way > 48.dp.toPx()) viewModel.previousMonth()
                },
            ) { change, by -> change.consume(); moved += by }
        },
    ) {
        Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.monthTitle, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).padding(start = 8.dp).semantics { heading() })
                ToolButton(AppIcons.CaretLeft, "Previous month", viewModel::previousMonth, Modifier.testTag("previous_month"), iconSize = 20.dp)
                ToolButton(AppIcons.CaretRight, "Next month", viewModel::nextMonth, Modifier.testTag("next_month"), iconSize = 20.dp)
            }
            Row {
                for (name in weekdays) {
                    Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
                }
            }
            AnimatedContent(
                MonthShown(state.displayedYear * 12 + state.displayedMonth, state.monthCells),
                transitionSpec = {
                    val way = if (targetState.number > initialState.number) 1 else -1
                    (slideInHorizontally(Motion.soft()) { way * it / 5 } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(Motion.soft()) { -way * it / 5 } + fadeOut(tween(110)))
                },
                contentKey = { it.number }, label = "month",
            ) { month ->
                Column {
                    for (week in month.cells.chunked(7)) {
                        Row { for (cell in week) Day(cell, state, Modifier.weight(1f)) { viewModel.selectDate(cell.day.dateKey) } }
                    }
                }
            }
        }
    }
}

private class MonthShown(val number: Int, val cells: List<CalendarGridCell>)

/** The chosen day is underlined like everything that is chosen; today is blue; days with notes have a dot. */
@Composable
private fun Day(cell: CalendarGridCell, state: CalendarNotesUiState, modifier: Modifier, onClick: () -> Unit) {
    val key = cell.day.dateKey
    val chosen = key == state.selectedDateKey
    val daily = key in state.dailyNoteByDate
    val others = state.regularNotesByDate[key]?.size ?: 0
    val colors = MaterialTheme.colorScheme
    val label = CalendarDateUtil.formatFullDate(key) + (if (daily) ", has a daily note" else "") + (if (others > 0) ", $others more" else "")
    val source = remember { MutableInteractionSource() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        modifier = modifier
            .heightIn(min = 50.dp)
            .selectable(chosen, source, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .testTag("day_$key")
            .pressable(source, 0.9f),
    ) {
        Text(
            cell.day.day.toString(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
            fontWeight = if (chosen || cell.isToday) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = when {
                cell.isToday -> colors.primary
                cell.isCurrentMonth -> colors.onSurface
                else -> colors.outline.copy(alpha = 0.65f)
            },
            modifier = Modifier.penUnderline(chosen).padding(horizontal = 5.dp, vertical = 4.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.offset(y = 1.dp).height(6.dp)) {
            if (daily) Dot(colors.onSurface)
            if (others > 0) Dot(colors.outline)
        }
    }
}

@Composable
private fun Dot(color: Color) = Box(Modifier.size(5.dp).background(color, CircleShape))

@Composable
private fun DayNotes(state: CalendarNotesUiState, onOpenDailyNote: (String) -> Unit, onOpenNote: (String) -> Unit, onCreate: (String) -> Unit) {
    val daily = state.selectedDailyNote
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
        Column(Modifier.padding(start = 6.dp)) {
            Text(state.selectedDateFullLabel, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            if (state.dailyStreakDays > 1) {
                Text("${state.dailyStreakDays} days in a row", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Group {
            row {
                MenuRow(
                    if (daily == null) AppIcons.Edit else AppIcons.Calendar, if (daily == null) "Start this day's page" else "Open this day's page",
                    { onOpenDailyNote(state.selectedDateKey) }, Modifier.testTag("open_daily_note"), detail = daily?.let(::pages), leadsOn = true,
                )
            }
            for (card in state.selectedDayRegularNotes) row {
                MenuRow(AppIcons.Notes, card.title, { onOpenNote(card.id) }, Modifier.testTag("day_note"), detail = pages(card), leadsOn = true)
            }
            row { MenuRow(AppIcons.Plus, "New note for this day", { onCreate(state.selectedDateKey) }, Modifier.testTag("create_note_for_day")) }
        }
    }
}

private fun pages(card: NoteLibraryCardData): String = if (card.pageCount == 1) "1 page" else "${card.pageCount} pages"
