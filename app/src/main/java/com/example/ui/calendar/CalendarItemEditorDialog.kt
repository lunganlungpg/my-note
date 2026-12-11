package com.example.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.calendar.CalendarDateUtil
import com.example.calendar.CalendarItemCategories
import com.example.calendar.CalendarItemDraft
import com.example.calendar.CalendarItemKind
import com.example.calendar.ItemPriority
import com.example.calendar.WorkProblemStatus
import com.example.model.NoteLibraryCardData
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberOnContainer
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.ErrorContainerLight
import com.example.ui.theme.ErrorOnContainer
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceVariant
import java.util.Calendar
import java.util.TimeZone

private val QUICK_TIME_PRESETS: List<Pair<String, Int>> = listOf(
    "9:00 AM" to 9 * 60,
    "11:00 AM" to 11 * 60,
    "2:00 PM" to 14 * 60,
    "5:00 PM" to 17 * 60,
    "8:00 PM" to 20 * 60,
)

private val REMINDER_OFFSET_OPTIONS: List<Pair<String, Int>> = listOf(
    "At time" to 0,
    "10m before" to 10,
    "30m before" to 30,
    "1h before" to 60,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CalendarItemEditorDialog(
    initialDraft: CalendarItemDraft,
    availableNotes: List<NoteLibraryCardData>,
    onDismiss: () -> Unit,
    onSave: (CalendarItemDraft) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var title by remember(initialDraft) { mutableStateOf(initialDraft.title) }
    var description by remember(initialDraft) { mutableStateOf(initialDraft.description) }
    var dateKey by remember(initialDraft) { mutableStateOf(initialDraft.dateKey) }
    var timeMinutes by remember(initialDraft) { mutableStateOf(initialDraft.timeMinutes) }
    var endTimeMinutes by remember(initialDraft) { mutableStateOf(initialDraft.endTimeMinutes) }
    var kind by remember(initialDraft) { mutableStateOf(initialDraft.kind) }
    var category by remember(initialDraft) { mutableStateOf(initialDraft.category) }
    var priority by remember(initialDraft) { mutableStateOf(initialDraft.priority) }
    var status by remember(initialDraft) { mutableStateOf(initialDraft.status) }
    var reminderEnabled by remember(initialDraft) { mutableStateOf(initialDraft.reminderEnabled) }
    var reminderMinutesBefore by remember(initialDraft) { mutableIntStateOf(initialDraft.reminderMinutesBefore) }
    var linkedNoteId by remember(initialDraft) { mutableStateOf(initialDraft.linkedNoteId) }

    var showDatePicker by remember { mutableStateOf(false) }
    var showStartTimePicker by remember { mutableStateOf(false) }
    var showEndTimePicker by remember { mutableStateOf(false) }
    var showNotePicker by remember { mutableStateOf(false) }

    val todayKey = remember { CalendarDateUtil.todayKey() }
    val tomorrowKey = remember(todayKey) { CalendarDateUtil.shiftDays(todayKey, 1) }
    val nextWeekKey = remember(todayKey) { CalendarDateUtil.shiftDays(todayKey, 7) }
    val linkedNoteTitle = remember(linkedNoteId, availableNotes) {
        availableNotes.firstOrNull { it.id == linkedNoteId }?.title
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
            shadowElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .heightIn(max = 680.dp)
                .testTag("calendar_item_editor_dialog"),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (initialDraft.existingId == null) "Add to Schedule" else "Edit Item",
                        style = MaterialTheme.typography.titleLarge,
                        color = SlateInk,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_close_dialog),
                            tint = SlateInkMuted,
                        )
                    }
                }

                // Body
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Kind selector
                    Text(
                        text = "Entry Type",
                        style = MaterialTheme.typography.labelLarge,
                        color = SlateInkMuted,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CalendarItemKind.entries.forEach { option ->
                            val selected = kind == option
                            val icon = when (option) {
                                CalendarItemKind.TIMELINE -> Icons.Filled.Schedule
                                CalendarItemKind.WORK_PROBLEM -> Icons.Filled.BugReport
                                CalendarItemKind.REMINDER -> Icons.Filled.NotificationsActive
                            }
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    kind = option
                                    val newDefaults = CalendarItemCategories.defaultsFor(option)
                                    if (category !in newDefaults) {
                                        category = newDefaults.first()
                                    }
                                    if (option == CalendarItemKind.REMINDER) {
                                        reminderEnabled = true
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                label = { Text(option.label, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CobaltContainer,
                                    selectedLabelColor = CobaltOnContainer,
                                    selectedLeadingIconColor = CobaltPrimary,
                                ),
                                modifier = Modifier.testTag("editor_kind_${option.name}"),
                            )
                        }
                    }

                    // Title
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        label = {
                            Text(
                                when (kind) {
                                    CalendarItemKind.TIMELINE -> "Timeline title or milestone"
                                    CalendarItemKind.WORK_PROBLEM -> "Work problem summary"
                                    CalendarItemKind.REMINDER -> "Reminder title"
                                },
                            )
                        },
                        placeholder = {
                            Text(
                                when (kind) {
                                    CalendarItemKind.TIMELINE -> "e.g., Sprint review or Exam prep"
                                    CalendarItemKind.WORK_PROBLEM -> "e.g., Fix memory leak in sync worker"
                                    CalendarItemKind.REMINDER -> "e.g., Submit weekly report"
                                },
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_title_input"),
                    )

                    // Description / Problem context
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        minLines = 2,
                        maxLines = 4,
                        label = {
                            Text(
                                if (kind == CalendarItemKind.WORK_PROBLEM) {
                                    "Problem details, steps, or blockers"
                                } else {
                                    "Notes / details (optional)"
                                },
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_description_input"),
                    )

                    // Date selector
                    Text(
                        text = "Date",
                        style = MaterialTheme.typography.labelLarge,
                        color = SlateInkMuted,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { showDatePicker = true },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.45f)),
                            modifier = Modifier.testTag("editor_pick_date_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CalendarMonth,
                                contentDescription = null,
                                tint = CobaltPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(CalendarDateUtil.formatShortDisplayDate(dateKey), color = SlateInk)
                        }
                        FilterChip(
                            selected = dateKey == todayKey,
                            onClick = { dateKey = todayKey },
                            label = { Text("Today") },
                        )
                        FilterChip(
                            selected = dateKey == tomorrowKey,
                            onClick = { dateKey = tomorrowKey },
                            label = { Text("Tomorrow") },
                        )
                        FilterChip(
                            selected = dateKey == nextWeekKey,
                            onClick = { dateKey = nextWeekKey },
                            label = { Text("+7d") },
                        )
                    }

                    // Time & End Time
                    Text(
                        text = "Time Slot",
                        style = MaterialTheme.typography.labelLarge,
                        color = SlateInkMuted,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = timeMinutes == null,
                            onClick = {
                                timeMinutes = null
                                endTimeMinutes = null
                            },
                            label = { Text("All day") },
                            modifier = Modifier.testTag("editor_all_day_chip"),
                        )
                        OutlinedButton(
                            onClick = { showStartTimePicker = true },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier.testTag("editor_pick_time_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AccessTime,
                                contentDescription = null,
                                tint = CobaltPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = timeMinutes?.let { CalendarDateUtil.formatTimeMinutes(it) } ?: "Set time",
                                color = SlateInk,
                            )
                        }
                        if (timeMinutes != null && kind == CalendarItemKind.TIMELINE) {
                            OutlinedButton(
                                onClick = { showEndTimePicker = true },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, StudioBorder),
                            ) {
                                Text(
                                    text = endTimeMinutes?.let { "Ends ${CalendarDateUtil.formatTimeMinutes(it)}" }
                                        ?: "+ End time",
                                    color = SlateInkMuted,
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        QUICK_TIME_PRESETS.forEach { (label, mins) ->
                            FilterChip(
                                selected = timeMinutes == mins,
                                onClick = {
                                    timeMinutes = mins
                                    if (endTimeMinutes != null && endTimeMinutes!! <= mins) {
                                        endTimeMinutes = (mins + 60).coerceAtMost(1439)
                                    }
                                },
                                label = { Text(label) },
                            )
                        }
                    }

                    // Category
                    Text(
                        text = "Category",
                        style = MaterialTheme.typography.labelLarge,
                        color = SlateInkMuted,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CalendarItemCategories.defaultsFor(kind).forEach { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(cat) },
                            )
                        }
                    }

                    // Priority
                    Text(
                        text = "Priority",
                        style = MaterialTheme.typography.labelLarge,
                        color = SlateInkMuted,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ItemPriority.entries.forEach { p ->
                            val selected = priority == p
                            val containerColor = when (p) {
                                ItemPriority.URGENT -> ErrorContainerLight
                                ItemPriority.HIGH -> AmberContainer
                                ItemPriority.MEDIUM -> CobaltContainer
                                ItemPriority.LOW -> StudioSurfaceVariant
                            }
                            val labelColor = when (p) {
                                ItemPriority.URGENT -> ErrorOnContainer
                                ItemPriority.HIGH -> AmberOnContainer
                                ItemPriority.MEDIUM -> CobaltOnContainer
                                ItemPriority.LOW -> SlateInk
                            }
                            FilterChip(
                                selected = selected,
                                onClick = { priority = p },
                                label = { Text(p.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = containerColor,
                                    selectedLabelColor = labelColor,
                                ),
                                modifier = Modifier.testTag("editor_priority_${p.name}"),
                            )
                        }
                    }

                    // Work Status (for Work Problems)
                    if (kind == CalendarItemKind.WORK_PROBLEM) {
                        Text(
                            text = "Problem Status",
                            style = MaterialTheme.typography.labelLarge,
                            color = SlateInkMuted,
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            WorkProblemStatus.entries.forEach { st ->
                                FilterChip(
                                    selected = status == st,
                                    onClick = { status = st },
                                    label = { Text(st.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = if (st == WorkProblemStatus.SOLVED) {
                                            EmeraldContainer
                                        } else {
                                            CobaltContainer
                                        },
                                        selectedLabelColor = if (st == WorkProblemStatus.SOLVED) {
                                            EmeraldSuccess
                                        } else {
                                            CobaltOnContainer
                                        },
                                    ),
                                    modifier = Modifier.testTag("editor_status_${st.name}"),
                                )
                            }
                        }
                    }

                    // Reminder toggle & lead-time
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StudioSurfaceVariant.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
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
                                        imageVector = Icons.Filled.NotificationsActive,
                                        contentDescription = null,
                                        tint = if (reminderEnabled) CobaltPrimary else SlateInkMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column {
                                        Text(
                                            text = "Reminder Notification",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = SlateInk,
                                        )
                                        Text(
                                            text = if (timeMinutes == null) {
                                                "Alerts at 9:00 AM if all-day"
                                            } else {
                                                "Scheduled alarm with snooze & done"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SlateInkMuted,
                                        )
                                    }
                                }
                                Switch(
                                    checked = reminderEnabled,
                                    onCheckedChange = { reminderEnabled = it },
                                    modifier = Modifier.testTag("editor_reminder_switch"),
                                )
                            }

                            if (reminderEnabled) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    REMINDER_OFFSET_OPTIONS.forEach { (label, mins) ->
                                        FilterChip(
                                            selected = reminderMinutesBefore == mins,
                                            onClick = { reminderMinutesBefore = mins },
                                            label = { Text(label) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Linked handwritten notebook
                    Surface(
                        onClick = { showNotePicker = true },
                        shape = RoundedCornerShape(14.dp),
                        color = StudioSurfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_link_note_button"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Description,
                                contentDescription = null,
                                tint = CobaltPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Linked Handwritten Note",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SlateInkMuted,
                                )
                                Text(
                                    text = linkedNoteTitle ?: "None (tap to link an existing notebook)",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = SlateInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (linkedNoteId != null) {
                                TextButton(onClick = { linkedNoteId = null }) {
                                    Text("Unlink")
                                }
                            }
                        }
                    }
                }

                // Footer buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (onDelete != null) {
                        TextButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("editor_delete_button"),
                        ) {
                            Text(stringResource(R.string.action_delete), color = ErrorOnContainer)
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.action_cancel), color = SlateInkMuted)
                        }
                        Button(
                            onClick = {
                                onSave(
                                    initialDraft.copy(
                                        title = title,
                                        description = description,
                                        dateKey = dateKey,
                                        timeMinutes = timeMinutes,
                                        endTimeMinutes = endTimeMinutes,
                                        kind = kind,
                                        category = category,
                                        priority = priority,
                                        status = status,
                                        reminderEnabled = reminderEnabled,
                                        reminderMinutesBefore = reminderMinutesBefore,
                                        linkedNoteId = linkedNoteId,
                                        isCompleted = status == WorkProblemStatus.SOLVED || initialDraft.isCompleted,
                                    ),
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("editor_save_button"),
                        ) {
                            Text(stringResource(R.string.action_save))
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val parsed = CalendarDateUtil.parseDateKey(dateKey) ?: CalendarDateUtil.today()
        val utcInitialMillis = remember(dateKey) {
            Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(parsed.year, parsed.month - 1, parsed.day, 12, 0, 0)
            }.timeInMillis
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = utcInitialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                                timeInMillis = millis
                            }
                            dateKey = CalendarDateUtil.toDateKey(
                                year = utcCal.get(Calendar.YEAR),
                                month = utcCal.get(Calendar.MONTH) + 1,
                                day = utcCal.get(Calendar.DAY_OF_MONTH),
                            )
                        }
                        showDatePicker = false
                    },
                ) {
                    Text(stringResource(R.string.action_done))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showStartTimePicker) {
        val currentMins = timeMinutes ?: (9 * 60)
        val timePickerState = rememberTimePickerState(
            initialHour = currentMins / 60,
            initialMinute = currentMins % 60,
        )
        AlertDialog(
            onDismissRequest = { showStartTimePicker = false },
            title = { Text("Select Time") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val chosen = timePickerState.hour * 60 + timePickerState.minute
                        timeMinutes = chosen
                        if (endTimeMinutes != null && endTimeMinutes!! <= chosen) {
                            endTimeMinutes = (chosen + 60).coerceAtMost(1439)
                        }
                        showStartTimePicker = false
                    },
                ) {
                    Text(stringResource(R.string.action_done))
                }
            },
            dismissButton = {
                TextButton(onClick = { showStartTimePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showEndTimePicker) {
        val startMins = timeMinutes ?: (9 * 60)
        val initialEnd = endTimeMinutes ?: (startMins + 60).coerceAtMost(1439)
        val timePickerState = rememberTimePickerState(
            initialHour = initialEnd / 60,
            initialMinute = initialEnd % 60,
        )
        AlertDialog(
            onDismissRequest = { showEndTimePicker = false },
            title = { Text("Select End Time") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val chosen = timePickerState.hour * 60 + timePickerState.minute
                        endTimeMinutes = chosen.takeIf { it > startMins }
                        showEndTimePicker = false
                    },
                ) {
                    Text(stringResource(R.string.action_done))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        endTimeMinutes = null
                        showEndTimePicker = false
                    },
                ) {
                    Text(stringResource(R.string.action_clear))
                }
            },
        )
    }

    if (showNotePicker) {
        AlertDialog(
            onDismissRequest = { showNotePicker = false },
            title = { Text("Link Notebook") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (availableNotes.isEmpty()) {
                        Text(
                            text = "No saved notebooks yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateInkMuted,
                        )
                    } else {
                        availableNotes.forEach { note ->
                            val isSelected = note.id == linkedNoteId
                            Surface(
                                onClick = {
                                    linkedNoteId = note.id
                                    showNotePicker = false
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) CobaltContainer else StudioSurfaceVariant.copy(alpha = 0.5f),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) CobaltPrimary else StudioBorder,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Text(
                                        text = note.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (isSelected) CobaltOnContainer else SlateInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${note.paperStyle.label} · ${note.pageCount}p",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateInkMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showNotePicker = false }) {
                    Text(stringResource(R.string.cd_close_dialog))
                }
            },
        )
    }
}
