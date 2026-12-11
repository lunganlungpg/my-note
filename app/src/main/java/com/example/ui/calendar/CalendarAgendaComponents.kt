package com.example.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.calendar.CalendarDateUtil
import com.example.calendar.CalendarGridCell
import com.example.calendar.CalendarItem
import com.example.calendar.CalendarItemKind
import com.example.calendar.ItemPriority
import com.example.calendar.WorkProblemStatus
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberOnContainer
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
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.TargetRed
import com.example.ui.theme.VioletAccent
import com.example.ui.theme.VioletContainer
import com.example.ui.theme.VioletOnContainer
import com.example.ui.viewmodel.CalendarNotesUiState

@Composable
fun NotificationPermissionBanner(
    onRequestPermission: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = AmberContainer,
        border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("calendar_notification_permission_banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.NotificationsActive,
                contentDescription = null,
                tint = AmberWarning,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.calendar_notifications_permission_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = AmberOnContainer,
                )
                Text(
                    text = stringResource(R.string.calendar_notifications_permission_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = AmberOnContainer.copy(alpha = 0.9f),
                )
            }
            Button(
                onClick = onRequestPermission,
                colors = ButtonDefaults.buttonColors(containerColor = AmberWarning),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(stringResource(R.string.action_enable))
            }
        }
    }
}

@Composable
fun QuickAddActionRow(
    onAddTimeline: () -> Unit,
    onAddWorkProblem: () -> Unit,
    onAddReminder: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        QuickAddPill(
            icon = Icons.Filled.Schedule,
            label = "+ ${stringResource(R.string.calendar_add_timeline)}",
            containerColor = CobaltContainer,
            contentColor = CobaltOnContainer,
            testTag = "calendar_quick_add_timeline",
            onClick = onAddTimeline,
        )
        QuickAddPill(
            icon = Icons.Filled.BugReport,
            label = "+ ${stringResource(R.string.calendar_add_work_problem)}",
            containerColor = ErrorContainerLight,
            contentColor = ErrorOnContainer,
            testTag = "calendar_quick_add_work_problem",
            onClick = onAddWorkProblem,
        )
        QuickAddPill(
            icon = Icons.Filled.NotificationsActive,
            label = "+ ${stringResource(R.string.calendar_add_reminder)}",
            containerColor = AmberContainer,
            contentColor = AmberOnContainer,
            testTag = "calendar_quick_add_reminder",
            onClick = onAddReminder,
        )
    }
}

@Composable
private fun QuickAddPill(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, contentColor.copy(alpha = 0.25f)),
        modifier = Modifier.testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
            )
        }
    }
}

@Composable
fun WeekCalendarCard(
    uiState: CalendarNotesUiState,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onSelectDate: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, StudioBorder),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("calendar_week_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = onPreviousWeek,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("calendar_prev_week_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.cd_prev_week),
                        tint = SlateInk,
                    )
                }
                Text(
                    text = uiState.weekRangeLabel,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = SlateInk,
                    modifier = Modifier.testTag("calendar_week_title"),
                )
                IconButton(
                    onClick = onNextWeek,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("calendar_next_week_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.cd_next_week),
                        tint = SlateInk,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                uiState.weekDays.forEachIndexed { index, cell ->
                    val dateKey = cell.day.dateKey
                    val isSelected = dateKey == uiState.selectedDateKey
                    val dayItems = uiState.itemsByDate[dateKey].orEmpty()
                    val openCount = dayItems.count { !it.isSolvedOrDone }
                    val hasWork = dayItems.any { it.kind == CalendarItemKind.WORK_PROBLEM && !it.isSolvedOrDone }
                    val hasDaily = uiState.dailyNoteByDate.containsKey(dateKey)

                    val bg = when {
                        isSelected -> CobaltPrimary
                        cell.isToday -> CobaltContainer.copy(alpha = 0.7f)
                        else -> StudioSurfaceVariant.copy(alpha = 0.45f)
                    }
                    val txtColor = when {
                        isSelected -> Color.White
                        cell.isToday -> CobaltOnContainer
                        else -> SlateInk
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = bg,
                        border = if (!isSelected && cell.isToday) BorderStroke(1.dp, CobaltPrimary) else null,
                        modifier = Modifier
                            .weight(1f)
                            .height(72.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectDate(dateKey) }
                            .testTag("calendar_week_day_$dateKey"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = CalendarDateUtil.WEEKDAY_LABELS.getOrElse(index) { "" },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) Color.White.copy(alpha = 0.85f) else SlateInkMuted,
                            )
                            Text(
                                text = cell.day.day.toString(),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = txtColor,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.height(6.dp),
                            ) {
                                if (hasDaily) {
                                    Box(
                                        modifier = Modifier
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) Color.White else CobaltPrimary),
                                    )
                                }
                                if (openCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSelected) Color.White else if (hasWork) TargetRed else AmberWarning,
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WeeklyScheduleOverview(
    uiState: CalendarNotesUiState,
    onSelectDate: (String) -> Unit,
    onToggleComplete: (String) -> Unit,
    onEditItem: (CalendarItem) -> Unit,
) {
    val weekBuckets = uiState.weekDays.mapNotNull { cell ->
        val items = uiState.weekItemsByDate[cell.day.dateKey].orEmpty()
        if (items.isEmpty()) null else cell to items
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("calendar_weekly_overview"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.calendar_weekly_schedule),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = SlateInkMuted,
        )
        if (weekBuckets.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = StudioSurfaceVariant.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.calendar_empty_week),
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateInkMuted,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            weekBuckets.forEach { (cell, items) ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = StudioSurface,
                    border = BorderStroke(
                        1.dp,
                        if (cell.day.dateKey == uiState.selectedDateKey) CobaltPrimary.copy(alpha = 0.5f) else StudioBorder,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectDate(cell.day.dateKey) },
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = CalendarDateUtil.formatShortDisplayDate(cell.day.dateKey) +
                                    if (cell.isToday) " · Today" else "",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (cell.isToday) CobaltPrimary else SlateInk,
                            )
                            Text(
                                text = "${items.count { !it.isSolvedOrDone }} pending",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateInkMuted,
                            )
                        }
                        items.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onEditItem(item) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                IconButton(
                                    onClick = { onToggleComplete(item.id) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = if (item.isSolvedOrDone) {
                                            Icons.Filled.CheckCircle
                                        } else {
                                            Icons.Filled.RadioButtonUnchecked
                                        },
                                        contentDescription = null,
                                        tint = if (item.isSolvedOrDone) EmeraldSuccess else SlateInkMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Text(
                                    text = CalendarDateUtil.formatTimeRange(item.timeMinutes, null),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = SlateInkMuted,
                                    modifier = Modifier.width(66.dp),
                                )
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        textDecoration = if (item.isSolvedOrDone) TextDecoration.LineThrough else null,
                                    ),
                                    color = if (item.isSolvedOrDone) SlateInkMuted else SlateInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                KindChip(kind = item.kind)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TimelineItemRow(
    item: CalendarItem,
    linkedNoteTitle: String?,
    onToggleComplete: () -> Unit,
    onSnooze: () -> Unit,
    onEdit: () -> Unit,
    onOpenLinkedNote: (String) -> Unit,
) {
    val accent = when (item.kind) {
        CalendarItemKind.TIMELINE -> CobaltPrimary
        CalendarItemKind.REMINDER -> AmberWarning
        CalendarItemKind.WORK_PROBLEM -> TargetRed
    }

    Surface(
        onClick = onEdit,
        shape = RoundedCornerShape(18.dp),
        color = StudioSurface,
        border = BorderStroke(
            1.dp,
            if (item.isSolvedOrDone) StudioBorder else accent.copy(alpha = 0.35f),
        ),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("timeline_item_${item.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Time gutter + vertical timeline rail
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(56.dp)
                    .fillMaxHeight(),
            ) {
                Text(
                    text = item.timeMinutes?.let { CalendarDateUtil.formatTimeMinutes(it) } ?: "All day",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = if (item.isSolvedOrDone) SlateInkMuted else accent,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (item.isSolvedOrDone) EmeraldSuccess else accent),
                )
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .weight(1f)
                        .background(StudioBorder),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        KindChip(kind = item.kind)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = StudioSurfaceVariant,
                        ) {
                            Text(
                                text = item.category,
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateInkMuted,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        PriorityBadge(priority = item.priority)
                    }
                    IconButton(
                        onClick = onToggleComplete,
                        modifier = Modifier
                            .size(30.dp)
                            .testTag("timeline_toggle_${item.id}"),
                    ) {
                        Icon(
                            imageVector = if (item.isSolvedOrDone) {
                                Icons.Filled.CheckCircle
                            } else {
                                Icons.Filled.RadioButtonUnchecked
                            },
                            contentDescription = stringResource(R.string.action_mark_done),
                            tint = if (item.isSolvedOrDone) EmeraldSuccess else SlateInkMuted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (item.isSolvedOrDone) TextDecoration.LineThrough else null,
                    ),
                    color = if (item.isSolvedOrDone) SlateInkMuted else SlateInk,
                )

                if (item.endTimeMinutes != null && item.timeMinutes != null) {
                    Text(
                        text = CalendarDateUtil.formatTimeRange(item.timeMinutes, item.endTimeMinutes),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = SlateInkMuted,
                    )
                }

                if (item.description.isNotBlank()) {
                    Text(
                        text = item.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateInkMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (item.reminderEnabled && !item.isSolvedOrDone && item.reminderAtMillis != null) {
                        Surface(
                            onClick = onSnooze,
                            shape = RoundedCornerShape(8.dp),
                            color = AmberContainer.copy(alpha = 0.7f),
                            modifier = Modifier.testTag("timeline_snooze_${item.id}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Alarm,
                                    contentDescription = null,
                                    tint = AmberOnContainer,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = CalendarDateUtil.formatShortTimestamp(item.reminderAtMillis),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberOnContainer,
                                )
                                Icon(
                                    imageVector = Icons.Filled.Snooze,
                                    contentDescription = stringResource(R.string.action_snooze_15m),
                                    tint = AmberOnContainer,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                    }

                    if (!linkedNoteTitle.isNullOrBlank() && item.linkedNoteId != null) {
                        Surface(
                            onClick = { onOpenLinkedNote(item.linkedNoteId) },
                            shape = RoundedCornerShape(8.dp),
                            color = CobaltContainer.copy(alpha = 0.75f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Description,
                                    contentDescription = null,
                                    tint = CobaltPrimary,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = linkedNoteTitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CobaltOnContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WorkProblemCard(
    item: CalendarItem,
    linkedNoteTitle: String?,
    todayKey: String,
    showDueDate: Boolean,
    onSetStatus: (WorkProblemStatus) -> Unit,
    onSnooze: () -> Unit,
    onEdit: () -> Unit,
    onOpenOrCreateNote: () -> Unit,
) {
    var showStatusMenu by remember { mutableStateOf(false) }
    val isOverdue = !item.isSolvedOrDone && CalendarDateUtil.isOverdueDate(item.dateKey, todayKey)

    Surface(
        onClick = onEdit,
        shape = RoundedCornerShape(18.dp),
        color = StudioSurface,
        border = BorderStroke(
            1.dp,
            when {
                item.isSolvedOrDone -> StudioBorder
                isOverdue -> TargetRed.copy(alpha = 0.55f)
                else -> CobaltPrimary.copy(alpha = 0.3f)
            },
        ),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("work_problem_card_${item.id}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    PriorityBadge(priority = item.priority)
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = StudioSurfaceVariant,
                    ) {
                        Text(
                            text = item.category,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateInkMuted,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                    if (showDueDate || isOverdue) {
                        val dueLabel = CalendarDateUtil.formatDueBadge(item.dateKey, todayKey)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isOverdue) ErrorContainerLight else StudioSurfaceVariant,
                        ) {
                            Text(
                                text = if (isOverdue) "Overdue · $dueLabel" else dueLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isOverdue) ErrorOnContainer else SlateInkMuted,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                Box {
                    val (statusBg, statusFg) = when (item.status) {
                        WorkProblemStatus.OPEN -> ErrorContainerLight to ErrorOnContainer
                        WorkProblemStatus.IN_PROGRESS -> CobaltContainer to CobaltOnContainer
                        WorkProblemStatus.BLOCKED -> AmberContainer to AmberOnContainer
                        WorkProblemStatus.SOLVED -> EmeraldContainer to EmeraldSuccess
                    }
                    Surface(
                        onClick = { showStatusMenu = true },
                        shape = RoundedCornerShape(10.dp),
                        color = statusBg,
                        modifier = Modifier.testTag("work_status_chip_${item.id}"),
                    ) {
                        Text(
                            text = item.status.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = statusFg,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = showStatusMenu,
                        onDismissRequest = { showStatusMenu = false },
                    ) {
                        WorkProblemStatus.entries.forEach { st ->
                            DropdownMenuItem(
                                text = { Text(st.label) },
                                onClick = {
                                    showStatusMenu = false
                                    onSetStatus(st)
                                },
                            )
                        }
                    }
                }
            }

            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = if (item.isSolvedOrDone) TextDecoration.LineThrough else null,
                ),
                color = if (item.isSolvedOrDone) SlateInkMuted else SlateInk,
            )

            if (item.description.isNotBlank()) {
                Text(
                    text = item.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateInkMuted,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onOpenOrCreateNote,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.4f)),
                    modifier = Modifier.testTag("work_solve_note_button_${item.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.EditNote,
                        contentDescription = null,
                        tint = CobaltPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (!linkedNoteTitle.isNullOrBlank()) {
                            "${stringResource(R.string.action_open_linked_note)}: $linkedNoteTitle"
                        } else {
                            stringResource(R.string.action_solve_in_note)
                        },
                        color = CobaltPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (item.reminderEnabled && !item.isSolvedOrDone && item.reminderAtMillis != null) {
                    Surface(
                        onClick = onSnooze,
                        shape = RoundedCornerShape(10.dp),
                        color = AmberContainer.copy(alpha = 0.7f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Alarm,
                                contentDescription = null,
                                tint = AmberOnContainer,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = CalendarDateUtil.formatTimeMinutes(item.timeMinutes ?: (9 * 60)),
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberOnContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WorkProblemsBoardSection(
    uiState: CalendarNotesUiState,
    onSelectStatusFilter: (WorkProblemStatus?) -> Unit,
    onSelectPriorityFilter: (ItemPriority?) -> Unit,
    onAddWorkProblem: () -> Unit,
    onSetStatus: (String, WorkProblemStatus) -> Unit,
    onSnooze: (String) -> Unit,
    onEditItem: (CalendarItem) -> Unit,
    onOpenOrCreateNote: (CalendarItem) -> Unit,
) {
    val allWork = uiState.allWorkProblems
    val openCount = allWork.count { it.status == WorkProblemStatus.OPEN }
    val inProgressCount = allWork.count { it.status == WorkProblemStatus.IN_PROGRESS }
    val blockedCount = allWork.count { it.status == WorkProblemStatus.BLOCKED }
    val solvedCount = allWork.count { it.status == WorkProblemStatus.SOLVED }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("calendar_work_board"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // KPI Summary Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WorkKpiCard("Open", openCount, ErrorContainerLight, ErrorOnContainer, Modifier.weight(1f))
            WorkKpiCard("Active", inProgressCount, CobaltContainer, CobaltOnContainer, Modifier.weight(1f))
            WorkKpiCard("Blocked", blockedCount, AmberContainer, AmberOnContainer, Modifier.weight(1f))
            WorkKpiCard("Solved", solvedCount, EmeraldContainer, EmeraldSuccess, Modifier.weight(1f))
        }

        // Status filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = uiState.workStatusFilter == null,
                onClick = { onSelectStatusFilter(null) },
                label = { Text("All (${allWork.size})") },
            )
            WorkProblemStatus.entries.forEach { status ->
                FilterChip(
                    selected = uiState.workStatusFilter == status,
                    onClick = {
                        onSelectStatusFilter(if (uiState.workStatusFilter == status) null else status)
                    },
                    label = { Text(status.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CobaltContainer,
                        selectedLabelColor = CobaltOnContainer,
                    ),
                )
            }
        }

        // Priority filter chips + Add CTA
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ItemPriority.entries.forEach { priority ->
                FilterChip(
                    selected = uiState.workPriorityFilter == priority,
                    onClick = {
                        onSelectPriorityFilter(if (uiState.workPriorityFilter == priority) null else priority)
                    },
                    label = { Text(priority.label) },
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Button(
                onClick = onAddWorkProblem,
                colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("work_board_add_button"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Log Problem")
            }
        }

        val filtered = uiState.filteredWorkProblems
        if (filtered.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = StudioSurfaceVariant.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.calendar_work_board_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateInkMuted,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            filtered.forEach { item ->
                val linkedTitle = item.linkedNoteId?.let { uiState.notesById[it]?.title }
                WorkProblemCard(
                    item = item,
                    linkedNoteTitle = linkedTitle,
                    todayKey = uiState.todayKey,
                    showDueDate = true,
                    onSetStatus = { newStatus -> onSetStatus(item.id, newStatus) },
                    onSnooze = { onSnooze(item.id) },
                    onEdit = { onEditItem(item) },
                    onOpenOrCreateNote = { onOpenOrCreateNote(item) },
                )
            }
        }
    }
}

@Composable
private fun WorkKpiCard(
    label: String,
    count: Int,
    bgColor: Color,
    fgColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                ),
                color = fgColor,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fgColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun KindChip(kind: CalendarItemKind) {
    val (bg, fg) = when (kind) {
        CalendarItemKind.TIMELINE -> CobaltContainer to CobaltOnContainer
        CalendarItemKind.WORK_PROBLEM -> ErrorContainerLight to ErrorOnContainer
        CalendarItemKind.REMINDER -> VioletContainer to VioletOnContainer
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bg,
    ) {
        Text(
            text = kind.label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun PriorityBadge(priority: ItemPriority) {
    val (bg, fg) = when (priority) {
        ItemPriority.URGENT -> ErrorContainerLight to ErrorOnContainer
        ItemPriority.HIGH -> AmberContainer to AmberOnContainer
        ItemPriority.MEDIUM -> CobaltContainer.copy(alpha = 0.7f) to CobaltOnContainer
        ItemPriority.LOW -> StudioSurfaceVariant to SlateInkMuted
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bg,
    ) {
        Text(
            text = priority.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

