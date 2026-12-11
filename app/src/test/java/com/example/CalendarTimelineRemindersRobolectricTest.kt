package com.example

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.calendar.CalendarDateUtil
import com.example.calendar.CalendarItem
import com.example.calendar.CalendarItemDraft
import com.example.calendar.CalendarItemKind
import com.example.calendar.ItemPriority
import com.example.calendar.WorkProblemStatus
import com.example.data.local.AppDatabase
import com.example.data.local.CalendarRepository
import com.example.data.local.NoteRepository
import com.example.model.PaperStyle
import com.example.reminder.ReminderNotificationHelper
import com.example.reminder.ReminderScheduler
import com.example.ui.calendar.CalendarNotesScreen
import com.example.ui.theme.LiveMathsNoteTheme
import com.example.ui.viewmodel.CalendarNotesViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class CalendarTimelineRemindersRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun awaitCondition(timeoutMs: Long = 5000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20L)
        }
        assertTrue("Condition timed out", predicate())
    }

    @Test
    fun `calendar date util builds weekly strip formats time and calculates reminder timestamps`() {
        // Week spanning year boundary: Dec 30, 2026 (Wednesday) -> Sun Dec 27 .. Sat Jan 2, 2027
        val week = CalendarDateUtil.buildWeekDays("2026-12-30", todayKey = "2026-12-30")
        assertEquals(7, week.size)
        assertEquals("2026-12-27", week.first().day.dateKey)
        assertEquals("2027-01-02", week.last().day.dateKey)
        assertTrue(week.any { it.day.dateKey == "2026-12-30" && it.isToday })

        assertEquals("2027-01-06", CalendarDateUtil.shiftWeek("2026-12-30", +1))
        assertEquals("2026-12-23", CalendarDateUtil.shiftWeek("2026-12-30", -1))

        val rangeLabel = CalendarDateUtil.formatWeekRange(week)
        assertTrue(rangeLabel.contains("2026") && rangeLabel.contains("2027"))

        val tsAtNine = CalendarDateUtil.computeReminderTimestamp("2026-12-15", timeMinutes = 9 * 60, minutesBefore = 0)
        val tsTenBefore = CalendarDateUtil.computeReminderTimestamp("2026-12-15", timeMinutes = 9 * 60, minutesBefore = 10)
        assertNotNull(tsAtNine)
        assertNotNull(tsTenBefore)
        assertEquals(10 * 60_000L, tsAtNine!! - tsTenBefore!!)

        assertEquals("All day", CalendarDateUtil.formatTimeRange(null, null))
        assertTrue(CalendarDateUtil.isOverdueDate("2026-12-09", todayKey = "2026-12-10"))
        assertFalse(CalendarDateUtil.isOverdueDate("2026-12-10", todayKey = "2026-12-10"))
        assertEquals("Today", CalendarDateUtil.formatDueBadge("2026-12-10", todayKey = "2026-12-10"))
        assertEquals("Tomorrow", CalendarDateUtil.formatDueBadge("2026-12-11", todayKey = "2026-12-10"))
    }

    @Test
    fun `v4 to v5 migration preserves notes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = java.io.File(System.getProperty("java.io.tmpdir"), "lm_v4_v5_${System.nanoTime()}.db")
        val dbPath = dbFile.absolutePath
        dbFile.delete()

        // Create a real v4 SQLite database manually
        val callback = object : SupportSQLiteOpenHelper.Callback(4) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notes` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `paperStyle` TEXT NOT NULL,
                        `dailyDateKey` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `note_pages` (
                        `id` TEXT NOT NULL,
                        `noteId` TEXT NOT NULL,
                        `pageIndex` INTEGER NOT NULL,
                        `strokesJson` TEXT NOT NULL,
                        `mathRegionsJson` TEXT NOT NULL,
                        `calligraphyJson` TEXT NOT NULL DEFAULT '[]',
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`noteId`) REFERENCES `notes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_note_pages_noteId_pageIndex` ON `note_pages` (`noteId`, `pageIndex`)",
                )
                db.execSQL(
                    "INSERT INTO `notes` (`id`, `title`, `createdAt`, `updatedAt`, `paperStyle`, `dailyDateKey`) VALUES ('n1', 'Legacy Note', 1000, 1000, 'GRID', NULL)",
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbPath)
                .callback(callback)
                .build(),
        )
        helper.writableDatabase.close()

        // Re-open via Room v5 and verify schema validation + migrated data + calendar CRUD
        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbPath)
            .addMigrations(AppDatabase.MIGRATION_4_5)
            .allowMainThreadQueries()
            .build()

        runBlocking {
            try {
                val legacyNote = migratedDb.noteDao().getNoteById("n1")
                assertNotNull(legacyNote)
                assertEquals("Legacy Note", legacyNote!!.title)

                val repo = CalendarRepository(migratedDb.calendarItemDao())
                val item = repo.saveItem(
                    CalendarItemDraft(
                        title = "Verify schema migration",
                        dateKey = "2026-12-12",
                        kind = CalendarItemKind.WORK_PROBLEM,
                        priority = ItemPriority.HIGH,
                    ),
                )
                assertNotNull(repo.getItemById(item.id))
            } finally {
                migratedDb.close()
                dbFile.delete()
                java.io.File("$dbPath-wal").delete()
                java.io.File("$dbPath-shm").delete()
            }
        }
    }

    @Test
    fun `calendar repository manages timeline work status snooze and note linking`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val calRepo = CalendarRepository(db.calendarItemDao())

        try {
            val timeline = calRepo.saveItem(
                CalendarItemDraft(
                    title = "Architecture review",
                    description = "Finalize DB schema",
                    dateKey = "2026-12-15",
                    timeMinutes = 14 * 60 + 30,
                    endTimeMinutes = 15 * 60 + 30,
                    kind = CalendarItemKind.TIMELINE,
                    category = "Milestone",
                    priority = ItemPriority.HIGH,
                    reminderEnabled = true,
                    reminderMinutesBefore = 15,
                ),
            )
            assertEquals(14 * 60 + 30, timeline.timeMinutes)
            assertEquals(15 * 60 + 30, timeline.endTimeMinutes)
            assertNotNull(timeline.reminderAtMillis)

            val problem = calRepo.saveItem(
                CalendarItemDraft(
                    title = "Investigate OOM on PDF export",
                    description = "Bitmap recycle on large notebooks",
                    dateKey = "2026-12-15",
                    timeMinutes = null,
                    kind = CalendarItemKind.WORK_PROBLEM,
                    category = "Bug / Issue",
                    priority = ItemPriority.URGENT,
                    status = WorkProblemStatus.OPEN,
                    reminderEnabled = true,
                ),
            )
            assertFalse(problem.isSolvedOrDone)

            val updatedStatus = calRepo.updateWorkStatus(problem.id, WorkProblemStatus.SOLVED)
            assertNotNull(updatedStatus)
            assertTrue(updatedStatus!!.isSolvedOrDone)
            assertEquals(WorkProblemStatus.SOLVED, updatedStatus.status)

            val snoozed = calRepo.snoozeReminder(timeline.id, delayMinutes = 15)
            assertNotNull(snoozed?.reminderAtMillis)
            assertTrue(snoozed!!.reminderAtMillis!! > System.currentTimeMillis())

            val linked = calRepo.linkNoteToItem(problem.id, "note-abc")
            assertEquals("note-abc", linked?.linkedNoteId)

            calRepo.deleteItem(timeline.id)
            assertNull(calRepo.getItemById(timeline.id))
        } finally {
            db.close()
        }
    }

    @Test
    fun `reminder scheduler schedules cancels and displays notification with actions`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarmManager = Shadows.shadowOf(alarmManager)
        val notifManager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNotifManager = Shadows.shadowOf(notifManager)

        val futureTrigger = System.currentTimeMillis() + 30 * 60_000L
        val item = CalendarItem(
            id = "rem-1",
            title = "Fix Gradle release task",
            description = "Check signing config before tag push",
            dateKey = CalendarDateUtil.todayKey(),
            timeMinutes = 16 * 60,
            kind = CalendarItemKind.WORK_PROBLEM,
            category = "Work",
            priority = ItemPriority.URGENT,
            status = WorkProblemStatus.IN_PROGRESS,
            reminderEnabled = true,
            reminderMinutesBefore = 10,
            reminderAtMillis = futureTrigger,
        )

        val scheduled = ReminderScheduler.schedule(app, item)
        assertTrue(scheduled)
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)

        val posted = ReminderNotificationHelper.showReminderNotification(app, item)
        assertTrue(posted)
        assertEquals(1, shadowNotifManager.allNotifications.size)
        val notification = shadowNotifManager.allNotifications.first()
        assertEquals(2, notification.actions.size)
        assertEquals("Mark Done", notification.actions[0].title.toString())
        assertEquals("Snooze 15m", notification.actions[1].title.toString())

        ReminderScheduler.cancel(app, item.id)
        assertEquals(0, shadowAlarmManager.scheduledAlarms.size)
        ReminderNotificationHelper.cancelNotification(app, item.id)
        assertEquals(0, shadowNotifManager.allNotifications.size)
    }

    @Test
    fun `calendar screen switches month week work tabs adds items and links work problem note`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val noteRepo = NoteRepository(db.noteDao())
        val calRepo = CalendarRepository(db.calendarItemDao())
        val vm = CalendarNotesViewModel(noteRepo, calRepo)

        var linkedItemId: String? = null
        var linkedTitle: String? = null
        var linkedDate: String? = null

        try {
            composeTestRule.setContent {
                LiveMathsNoteTheme {
                    Box(modifier = androidx.compose.ui.Modifier.size(width = 411.dp, height = 891.dp)) {
                        CalendarNotesScreen(
                            viewModel = vm,
                            onBack = {},
                            onOpenDailyNote = {},
                            onOpenNote = {},
                            onCreateNoteForDate = {},
                            onCreateAndLinkNoteForItem = { itemId, title, dateKey ->
                                linkedItemId = itemId
                                linkedTitle = title
                                linkedDate = dateKey
                                runBlocking {
                                    val doc = noteRepo.createNoteForDate(dateKey, PaperStyle.GRID, title)
                                    calRepo.linkNoteToItem(itemId, doc.id)
                                }
                            },
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            // 1. Add a Work Problem via quick add pill
            composeTestRule.onNodeWithTag("calendar_quick_add_work_problem").performScrollTo().performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("calendar_item_editor_dialog").assertIsDisplayed()
            composeTestRule.onNodeWithTag("editor_title_input").performTextInput("Resolve SQL migration lock")
            composeTestRule.onNodeWithTag("editor_description_input").performTextInput("Occurs on background sync")
            composeTestRule.onNodeWithTag("editor_priority_URGENT").performScrollTo().performClick()
            composeTestRule.onNodeWithTag("editor_save_button").performClick()
            composeTestRule.waitForIdle()

            awaitCondition { vm.uiState.value.allWorkProblems.size == 1 }
            val createdProblem = vm.uiState.value.allWorkProblems.first()
            assertEquals("Resolve SQL migration lock", createdProblem.title)
            assertEquals(ItemPriority.URGENT, createdProblem.priority)

            // 2. Switch to Work Board tab and verify card + Solve in Note action
            composeTestRule.onNodeWithTag("calendar_tab_WORK").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("calendar_work_board").assertIsDisplayed()
            composeTestRule.onNodeWithText("Resolve SQL migration lock").assertIsDisplayed()
            composeTestRule.onNodeWithTag("work_solve_note_button_${createdProblem.id}").performClick()
            composeTestRule.waitForIdle()

            awaitCondition { linkedItemId == createdProblem.id }
            assertTrue(linkedTitle!!.contains("Resolve SQL migration lock"))
            assertEquals(CalendarDateUtil.todayKey(), linkedDate)

            // 3. Switch to Week tab and verify weekly card & overview
            composeTestRule.onNodeWithTag("calendar_tab_WEEK").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("calendar_week_card").assertIsDisplayed()
            composeTestRule.onNodeWithTag("calendar_weekly_overview").performScrollTo().assertIsDisplayed()
        } finally {
            db.close()
        }
    }
}

