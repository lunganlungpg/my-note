package com.example.calendar

import java.text.DateFormatSymbols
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

    /** Short weekday names in the phone's language, starting with [firstDayOfWeek] (Calendar.SUNDAY = 1). */
    fun weekdayLabels(firstDayOfWeek: Int = Calendar.getInstance().firstDayOfWeek): List<String> {
        val names = DateFormatSymbols.getInstance(Locale.getDefault()).shortWeekdays
        return List(7) { names[(firstDayOfWeek - 1 + it) % 7 + 1] }
    }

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

    /** A month as 6 rows of 7 days, starting on the first day of the week that is usual in the user's country. */
    fun buildMonthGrid(
        year: Int,
        month: Int,
        todayKey: String = todayKey(),
        firstDayOfWeek: Int = Calendar.getInstance().firstDayOfWeek,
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
        val leadingDays = (firstOfMonth.get(Calendar.DAY_OF_WEEK) - firstDayOfWeek + 7) % 7

        val cursor = (firstOfMonth.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, -leadingDays)
        }

        val weeks = (leadingDays + firstOfMonth.getActualMaximum(Calendar.DAY_OF_MONTH) + 6) / 7
        val cells = ArrayList<CalendarGridCell>(weeks * 7)
        repeat(weeks * 7) {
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
}
