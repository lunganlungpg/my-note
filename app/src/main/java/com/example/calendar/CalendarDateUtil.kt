package com.example.calendar

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class CalendarDay(
    val year: Int,
    val month: Int, // 1..12
    val day: Int,   // 1..31
) {
    val dateKey: String
        get() = CalendarDateUtil.toDateKey(year, month, day)
}

data class CalendarGridCell(
    val day: CalendarDay,
    val isCurrentMonth: Boolean,
    val isToday: Boolean,
)

/**
 * Pure JVM / minSdk-24-compatible calendar math and ISO YYYY-MM-DD date key utilities
 * for Daily Notes and the interactive month grid.
 */
object CalendarDateUtil {

    val WEEKDAY_LABELS: List<String> = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

    fun today(): CalendarDay {
        val cal = Calendar.getInstance()
        return CalendarDay(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    fun todayKey(): String = today().dateKey

    fun toDateKey(year: Int, month: Int, day: Int): String {
        return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
    }

    fun parseDateKey(dateKey: String?): CalendarDay? {
        if (dateKey.isNullOrBlank()) return null
        val parts = dateKey.trim().split("-")
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        if (y !in 1970..2200 || m !in 1..12 || d !in 1..31) return null
        val cal = Calendar.getInstance().apply {
            isLenient = false
            set(Calendar.YEAR, y)
            set(Calendar.MONTH, m - 1)
            set(Calendar.DAY_OF_MONTH, d)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return runCatching {
            CalendarDay(
                year = cal.get(Calendar.YEAR),
                month = cal.get(Calendar.MONTH) + 1,
                day = cal.get(Calendar.DAY_OF_MONTH),
            )
        }.getOrNull()
    }

    fun timestampToDateKey(epochMillis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMillis }
        return toDateKey(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    /** Returns noon local timestamp for the given dateKey, or current time if it is today. */
    fun dateKeyToTimestamp(dateKey: String): Long {
        if (dateKey == todayKey()) return System.currentTimeMillis()
        val parsed = parseDateKey(dateKey) ?: return System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, parsed.year)
            set(Calendar.MONTH, parsed.month - 1)
            set(Calendar.DAY_OF_MONTH, parsed.day)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun shiftMonth(year: Int, month: Int, deltaMonths: Int): Pair<Int, Int> {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, deltaMonths)
        }
        return cal.get(Calendar.YEAR) to (cal.get(Calendar.MONTH) + 1)
    }

    fun shiftDays(dateKey: String, deltaDays: Int): String {
        val parsed = parseDateKey(dateKey) ?: today()
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, parsed.year)
            set(Calendar.MONTH, parsed.month - 1)
            set(Calendar.DAY_OF_MONTH, parsed.day)
            add(Calendar.DAY_OF_MONTH, deltaDays)
        }
        return toDateKey(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    /**
     * Builds a complete 6-row (42-cell) Sunday-first month calendar grid for consistent card height.
     */
    fun buildMonthGrid(
        year: Int,
        month: Int,
        todayKey: String = todayKey(),
    ): List<CalendarGridCell> {
        val firstOfMonth = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val firstDayOfWeek = firstOfMonth.get(Calendar.DAY_OF_WEEK) // Calendar.SUNDAY = 1
        val leadingDays = firstDayOfWeek - Calendar.SUNDAY

        val cursor = (firstOfMonth.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, -leadingDays)
        }

        val cells = ArrayList<CalendarGridCell>(42)
        repeat(42) {
            val y = cursor.get(Calendar.YEAR)
            val m = cursor.get(Calendar.MONTH) + 1
            val d = cursor.get(Calendar.DAY_OF_MONTH)
            val dayObj = CalendarDay(y, m, d)
            cells.add(
                CalendarGridCell(
                    day = dayObj,
                    isCurrentMonth = (y == year && m == month),
                    isToday = dayObj.dateKey == todayKey,
                ),
            )
            cursor.add(Calendar.DAY_OF_MONTH, 1)
        }
        return cells
    }

    fun formatMonthYear(year: Int, month: Int): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        return SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(cal.time)
    }

    fun formatFullDate(dateKey: String): String {
        val parsed = parseDateKey(dateKey) ?: return dateKey
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, parsed.year)
            set(Calendar.MONTH, parsed.month - 1)
            set(Calendar.DAY_OF_MONTH, parsed.day)
        }
        return SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(cal.time)
    }

    fun formatShortDisplayDate(dateKey: String): String {
        val parsed = parseDateKey(dateKey) ?: return dateKey
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, parsed.year)
            set(Calendar.MONTH, parsed.month - 1)
            set(Calendar.DAY_OF_MONTH, parsed.day)
        }
        return SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(cal.time)
    }

    fun formatDailyNoteTitle(dateKey: String): String {
        val parsed = parseDateKey(dateKey) ?: return "Daily Note"
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, parsed.year)
            set(Calendar.MONTH, parsed.month - 1)
            set(Calendar.DAY_OF_MONTH, parsed.day)
        }
        val formatted = SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(cal.time)
        return "Daily · $formatted"
    }

    /**
     * Computes the current consecutive-day streak of daily notes ending today (or yesterday if
     * today's daily note hasn't been started yet).
     */
    fun computeDailyStreak(
        dailyDateKeys: Set<String>,
        todayKey: String = todayKey(),
    ): Int {
        if (dailyDateKeys.isEmpty()) return 0
        var cursor = if (todayKey in dailyDateKeys) {
            todayKey
        } else {
            val yesterday = shiftDays(todayKey, -1)
            if (yesterday in dailyDateKeys) yesterday else return 0
        }
        var streak = 0
        while (cursor in dailyDateKeys && streak < 3650) {
            streak++
            cursor = shiftDays(cursor, -1)
        }
        return streak
    }

    /**
     * Builds the 7-day Sunday-to-Saturday week containing [anchorDateKey].
     */
    fun buildWeekDays(
        anchorDateKey: String,
        todayKey: String = todayKey(),
    ): List<CalendarGridCell> {
        val anchor = parseDateKey(anchorDateKey) ?: today()
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, anchor.year)
            set(Calendar.MONTH, anchor.month - 1)
            set(Calendar.DAY_OF_MONTH, anchor.day)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val offsetFromSunday = cal.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
        cal.add(Calendar.DAY_OF_MONTH, -offsetFromSunday)

        val cells = ArrayList<CalendarGridCell>(7)
        repeat(7) {
            val y = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH) + 1
            val d = cal.get(Calendar.DAY_OF_MONTH)
            val dayObj = CalendarDay(y, m, d)
            cells.add(
                CalendarGridCell(
                    day = dayObj,
                    isCurrentMonth = (y == anchor.year && m == anchor.month),
                    isToday = dayObj.dateKey == todayKey,
                ),
            )
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        return cells
    }

    fun shiftWeek(dateKey: String, deltaWeeks: Int): String = shiftDays(dateKey, deltaWeeks * 7)

    fun formatWeekRange(weekDays: List<CalendarGridCell>): String {
        if (weekDays.isEmpty()) return ""
        val first = weekDays.first().day
        val last = weekDays.last().day
        val firstCal = Calendar.getInstance().apply {
            set(first.year, first.month - 1, first.day, 12, 0, 0)
        }
        val lastCal = Calendar.getInstance().apply {
            set(last.year, last.month - 1, last.day, 12, 0, 0)
        }
        return when {
            first.year == last.year && first.month == last.month -> {
                val startDay = first.day
                val endPart = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(lastCal.time)
                "$startDay – $endPart"
            }
            first.year == last.year -> {
                val startPart = SimpleDateFormat("d MMM", Locale.getDefault()).format(firstCal.time)
                val endPart = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(lastCal.time)
                "$startPart – $endPart"
            }
            else -> {
                val fmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
                "${fmt.format(firstCal.time)} – ${fmt.format(lastCal.time)}"
            }
        }
    }

    fun formatTimeMinutes(minutes: Int): String {
        val clamped = minutes.coerceIn(0, 1439)
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, clamped / 60)
            set(Calendar.MINUTE, clamped % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return SimpleDateFormat("h:mm a", Locale.getDefault()).format(cal.time)
    }

    fun formatTimeRange(startMinutes: Int?, endMinutes: Int?): String {
        if (startMinutes == null) return "All day"
        val start = formatTimeMinutes(startMinutes)
        return if (endMinutes != null && endMinutes > startMinutes) {
            "$start – ${formatTimeMinutes(endMinutes)}"
        } else {
            start
        }
    }

    /**
     * Computes local trigger timestamp in epoch millis for a calendar reminder.
     * All-day items default to 9:00 AM local time before applying [minutesBefore].
     */
    fun computeReminderTimestamp(
        dateKey: String,
        timeMinutes: Int?,
        minutesBefore: Int = 0,
    ): Long? {
        val parsed = parseDateKey(dateKey) ?: return null
        val targetMinutes = (timeMinutes ?: (9 * 60)).coerceIn(0, 1439)
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, parsed.year)
            set(Calendar.MONTH, parsed.month - 1)
            set(Calendar.DAY_OF_MONTH, parsed.day)
            set(Calendar.HOUR_OF_DAY, targetMinutes / 60)
            set(Calendar.MINUTE, targetMinutes % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis - minutesBefore.coerceAtLeast(0) * 60_000L
    }

    fun formatShortTimestamp(epochMillis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMillis }
        return SimpleDateFormat("EEE, d MMM · h:mm a", Locale.getDefault()).format(cal.time)
    }

    fun formatDueBadge(dateKey: String, todayKey: String = todayKey()): String {
        val tomorrowKey = shiftDays(todayKey, 1)
        val yesterdayKey = shiftDays(todayKey, -1)
        return when (dateKey) {
            todayKey -> "Today"
            tomorrowKey -> "Tomorrow"
            yesterdayKey -> "Yesterday"
            else -> formatShortDisplayDate(dateKey)
        }
    }

    fun isOverdueDate(dateKey: String, todayKey: String = todayKey()): Boolean {
        val parsedDate = parseDateKey(dateKey) ?: return false
        val parsedToday = parseDateKey(todayKey) ?: return false
        return parsedDate.dateKey < parsedToday.dateKey
    }
}
