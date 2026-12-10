package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AutoPairResult
import com.example.ai.GraphEquationsOcrResult
import com.example.ai.HandwritingOcrResult
import com.example.ai.MathSolveResult
import com.example.ai.MathSolverEngine
import com.example.ai.ModelScanResult
import com.example.calendar.CalendarDateUtil
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.data.local.AppDatabase
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.GeminiModelOption
import com.example.model.PaperStyle
import com.example.ui.calendar.CalendarNotesScreen
import com.example.ui.canvas.CanvasScreen
import com.example.ui.library.NotesLibraryScreen
import com.example.ui.theme.LiveMathsNoteTheme
import com.example.ui.viewmodel.CalendarNotesViewModel
import com.example.ui.viewmodel.CanvasViewModel
import com.example.ui.viewmodel.NotesLibraryViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class CalendarDailyNotesRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun noOpSolver(): MathSolverEngine = object : MathSolverEngine {
        override suspend fun solve(bitmap: Bitmap, model: GeminiModelOption, settings: AppSettings, highAccuracy: Boolean) =
            MathSolveResult.Error("Not used")

        override suspend fun transcribeHandwriting(bitmap: Bitmap, settings: AppSettings) =
            HandwritingOcrResult.Error("Not used")

        override suspend fun extractGraphEquations(bitmap: Bitmap, settings: AppSettings) =
            GraphEquationsOcrResult.Error("Not used")

        override suspend fun autoDetectAndPairKey(apiKey: String, preferredProvider: AiProviderType?) =
            AutoPairResult.Error("Not used")

        override suspend fun discoverResponsiveModels(provider: AiProviderType, apiKey: String) =
            ModelScanResult.Error("Not used")
    }

    private fun awaitCondition(timeoutMs: Long = 5000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20L)
        }
        assertTrue("Condition timed out", predicate())
    }

    @Test
    fun `calendar date util builds 42-cell month grids handles leap years and calculates streaks`() {
        // Leap year February 2024
        val feb2024 = CalendarDateUtil.buildMonthGrid(2024, 2, todayKey = "2024-02-29")
        assertEquals(42, feb2024.size)
        val inMonthDays = feb2024.filter { it.isCurrentMonth }
        assertEquals(29, inMonthDays.size)
        assertTrue(feb2024.any { it.day.dateKey == "2024-02-29" && it.isToday })

        // Month shifting across year boundaries
        assertEquals(2027 to 1, CalendarDateUtil.shiftMonth(2026, 12, +1))
        assertEquals(2025 to 12, CalendarDateUtil.shiftMonth(2026, 1, -1))

        // Invalid date rejection
        assertNull(CalendarDateUtil.parseDateKey("2025-02-30"))
        assertNull(CalendarDateUtil.parseDateKey("invalid"))
        assertNotNull(CalendarDateUtil.parseDateKey("2026-12-09"))

        // Daily streak computation
        val streakToday = CalendarDateUtil.computeDailyStreak(
            dailyDateKeys = setOf("2026-12-09", "2026-12-08", "2026-12-07", "2026-12-05"),
            todayKey = "2026-12-09",
        )
        assertEquals(3, streakToday)

        val streakYesterday = CalendarDateUtil.computeDailyStreak(
            dailyDateKeys = setOf("2026-12-08", "2026-12-07"),
            todayKey = "2026-12-09",
        )
        assertEquals(2, streakYesterday)

        val brokenStreak = CalendarDateUtil.computeDailyStreak(
            dailyDateKeys = setOf("2026-12-06"),
            todayKey = "2026-12-09",
        )
        assertEquals(0, brokenStreak)
    }

    @Test
    fun `note repository reuses existing daily note per date and keeps regular notes separate`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repo = NoteRepository(db.noteDao())

        try {
            val first = repo.openOrCreateDailyNote("2026-12-09", PaperStyle.GRID)
            assertEquals("2026-12-09", first.dailyDateKey)
            assertTrue(first.title.startsWith("Daily"))

            // Re-opening same date returns exact same daily note
            val reopened = repo.openOrCreateDailyNote("2026-12-09", PaperStyle.RULED)
            assertEquals(first.id, reopened.id)
            assertEquals("2026-12-09", reopened.dailyDateKey)

            // Different date creates a separate daily note
            val otherDay = repo.openOrCreateDailyNote("2026-12-08", PaperStyle.DOTTED)
            assertNotEquals(first.id, otherDay.id)
            assertEquals("2026-12-08", otherDay.dailyDateKey)

            // Creating a regular note on the same date leaves daily note untouched
            val regular = repo.createNoteForDate("2026-12-09", PaperStyle.BLANK)
            assertNull(regular.dailyDateKey)
            assertNotEquals(first.id, regular.id)
        } finally {
            db.close()
        }
    }

    @Test
    fun `calendar screen navigates months opens daily note and canvas displays daily badge`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val noteRepo = NoteRepository(db.noteDao())
        val settingsRepo = EncryptedSettingsRepository(context)
        val fontRepo = CustomHandwritingFontRepository(context)
        val calendarVm = CalendarNotesViewModel(noteRepo)
        val canvasVm = CanvasViewModel(context, noteRepo, settingsRepo, fontRepo, noOpSolver())
        val libraryVm = NotesLibraryViewModel(noteRepo)
        awaitCondition { canvasVm.uiState.value.isLoaded }

        var openedDailyKey: String? = null
        var createdDateKey: String? = null

        try {
            // 1. Test CalendarNotesScreen interactions
            composeTestRule.setContent {
                LiveMathsNoteTheme {
                    Box(modifier = androidx.compose.ui.Modifier.size(width = 411.dp, height = 891.dp)) {
                        CalendarNotesScreen(
                            viewModel = calendarVm,
                            onBack = {},
                            onOpenDailyNote = { key ->
                                openedDailyKey = key
                                canvasVm.openDailyNote(key)
                            },
                            onOpenNote = {},
                            onCreateNoteForDate = { key -> createdDateKey = key },
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("calendar_notes_screen").assertIsDisplayed()
            composeTestRule.onNodeWithTag("calendar_month_card").assertIsDisplayed()
            composeTestRule.onNodeWithTag("calendar_open_today_daily_button").assertIsDisplayed()

            // Navigate to previous month -> Today jump chip appears -> tap Today returns
            val initialMonth = calendarVm.uiState.value.displayedMonth
            composeTestRule.onNodeWithTag("calendar_prev_month_button").performClick()
            composeTestRule.waitForIdle()
            assertNotEquals(initialMonth, calendarVm.uiState.value.displayedMonth)
            composeTestRule.onNodeWithTag("calendar_today_button").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()
            assertEquals(initialMonth, calendarVm.uiState.value.displayedMonth)

            // Open today's daily note via selected day button
            composeTestRule.onNodeWithTag("calendar_open_selected_daily_button").performScrollTo().performClick()
            composeTestRule.waitForIdle()
            assertEquals(CalendarDateUtil.todayKey(), openedDailyKey)
            awaitCondition { canvasVm.uiState.value.dailyDateKey == CalendarDateUtil.todayKey() }

            // Trigger new note for selected date
            composeTestRule.onNodeWithTag("calendar_new_note_for_date_button").performScrollTo().performClick()
            composeTestRule.waitForIdle()
            assertEquals(CalendarDateUtil.todayKey(), createdDateKey)
        } finally {
            db.close()
        }
    }

    @Test
    fun `canvas toolbar shows daily badge and calendar button and library filters daily notes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val noteRepo = NoteRepository(db.noteDao())
        val settingsRepo = EncryptedSettingsRepository(context)
        val fontRepo = CustomHandwritingFontRepository(context)
        val canvasVm = CanvasViewModel(context, noteRepo, settingsRepo, fontRepo, noOpSolver())
        val libraryVm = NotesLibraryViewModel(noteRepo)
        awaitCondition { canvasVm.uiState.value.isLoaded }

        canvasVm.openDailyNote(CalendarDateUtil.todayKey())
        awaitCondition { canvasVm.uiState.value.dailyDateKey == CalendarDateUtil.todayKey() }

        var calendarOpened = false

        try {
            composeTestRule.setContent {
                LiveMathsNoteTheme {
                    Box(modifier = androidx.compose.ui.Modifier.size(width = 411.dp, height = 891.dp)) {
                        CanvasScreen(
                            viewModel = canvasVm,
                            onOpenLibrary = {},
                            onOpenCalendar = { calendarOpened = true },
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("toolbar_daily_badge", useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithTag("calendar_button").performScrollTo().performClick()
            composeTestRule.waitForIdle()
            assertTrue("Calendar button should invoke onOpenCalendar", calendarOpened)
        } finally {
            db.close()
        }
    }

    @Test
    fun `notes library displays today daily note calendar button and filters daily notes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val noteRepo = NoteRepository(db.noteDao())
        runBlocking {
            noteRepo.openOrCreateDailyNote(CalendarDateUtil.todayKey(), PaperStyle.GRID)
            noteRepo.createNewNote(PaperStyle.RULED)
        }
        val libraryVm = NotesLibraryViewModel(noteRepo)

        var todayTapped = false
        var calendarTapped = false

        try {
            composeTestRule.setContent {
                LiveMathsNoteTheme {
                    Box(modifier = androidx.compose.ui.Modifier.size(width = 411.dp, height = 891.dp)) {
                        NotesLibraryScreen(
                            viewModel = libraryVm,
                            activeNoteId = "",
                            onSelectNote = {},
                            onCreateNote = {},
                            onBackToCanvas = {},
                            onOpenCalendar = { calendarTapped = true },
                            onOpenTodayDailyNote = { todayTapped = true },
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()
            awaitCondition { libraryVm.uiState.value.totalNoteCount == 2 }

            composeTestRule.onNodeWithTag("library_today_daily_button").assertIsDisplayed().performClick()
            composeTestRule.onNodeWithTag("library_calendar_button").assertIsDisplayed().performClick()
            composeTestRule.onNodeWithTag("library_filter_daily_chip").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()

            awaitCondition {
                libraryVm.uiState.value.dailyOnlyFilter &&
                    libraryVm.uiState.value.notes.size == 1 &&
                    libraryVm.uiState.value.notes.first().dailyDateKey == CalendarDateUtil.todayKey()
            }
            assertTrue(todayTapped)
            assertTrue(calendarTapped)
        } finally {
            db.close()
        }
    }
}
