package com.example.calendar

enum class CalendarViewMode(val label: String) {
    MONTH("Month"),
    WEEK("Week"),
    WORK("Work Board"),
}

enum class CalendarItemKind(val label: String) {
    TIMELINE("Timeline"),
    WORK_PROBLEM("Work Problem"),
    REMINDER("Reminder"),
}

enum class WorkProblemStatus(val label: String) {
    OPEN("Open"),
    IN_PROGRESS("In Progress"),
    BLOCKED("Blocked"),
    SOLVED("Solved"),
    ;

    fun nextStatus(): WorkProblemStatus = when (this) {
        OPEN -> IN_PROGRESS
        IN_PROGRESS -> SOLVED
        BLOCKED -> IN_PROGRESS
        SOLVED -> OPEN
    }
}

enum class ItemPriority(val label: String, val sortWeight: Int) {
    URGENT("Urgent", 0),
    HIGH("High", 1),
    MEDIUM("Medium", 2),
    LOW("Low", 3),
}

object CalendarItemCategories {
    val timelineDefaults: List<String> = listOf(
        "Milestone",
        "Deadline",
        "Meeting",
        "Focus Block",
        "Study",
    )

    val workProblemDefaults: List<String> = listOf(
        "Work",
        "Bug / Issue",
        "Blocker",
        "Design / Spec",
        "Calculation",
        "Follow-Up",
    )

    val reminderDefaults: List<String> = listOf(
        "General",
        "Deadline",
        "Work",
        "Review",
        "Follow-Up",
    )

    fun defaultsFor(kind: CalendarItemKind): List<String> = when (kind) {
        CalendarItemKind.TIMELINE -> timelineDefaults
        CalendarItemKind.WORK_PROBLEM -> workProblemDefaults
        CalendarItemKind.REMINDER -> reminderDefaults
    }
}

data class CalendarItem(
    val id: String,
    val title: String,
    val description: String = "",
    val dateKey: String,
    val timeMinutes: Int? = null,
    val endTimeMinutes: Int? = null,
    val kind: CalendarItemKind,
    val category: String = "General",
    val priority: ItemPriority = ItemPriority.MEDIUM,
    val status: WorkProblemStatus = WorkProblemStatus.OPEN,
    val reminderEnabled: Boolean = false,
    val reminderMinutesBefore: Int = 0,
    val reminderAtMillis: Long? = null,
    val linkedNoteId: String? = null,
    val isCompleted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val isSolvedOrDone: Boolean
        get() = isCompleted || (kind == CalendarItemKind.WORK_PROBLEM && status == WorkProblemStatus.SOLVED)
}

data class CalendarItemDraft(
    val existingId: String? = null,
    val title: String = "",
    val description: String = "",
    val dateKey: String,
    val timeMinutes: Int? = 9 * 60,
    val endTimeMinutes: Int? = null,
    val kind: CalendarItemKind = CalendarItemKind.TIMELINE,
    val category: String = CalendarItemCategories.timelineDefaults.first(),
    val priority: ItemPriority = ItemPriority.MEDIUM,
    val status: WorkProblemStatus = WorkProblemStatus.OPEN,
    val reminderEnabled: Boolean = true,
    val reminderMinutesBefore: Int = 10,
    val linkedNoteId: String? = null,
    val isCompleted: Boolean = false,
)

