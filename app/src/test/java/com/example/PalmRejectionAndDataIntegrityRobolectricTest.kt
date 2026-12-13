package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.view.MotionEvent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.NoteRepository
import com.example.graphing.EquationParseResult
import com.example.graphing.MathExpressionEvaluator
import com.example.model.PaperStyle
import com.example.ui.canvas.PalmRejection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PalmRejectionAndDataIntegrityRobolectricTest {

    private val density = 2.75f

    // ---------- Palm rejection ----------

    private data class Contact(
        val id: Int,
        val tool: Int,
        val x: Float,
        val y: Float,
        val touchMajorDp: Float = 10f,
        val size: Float = 0.05f,
    )

    private fun finger(id: Int, x: Float = 100f, y: Float = 100f) =
        Contact(id, MotionEvent.TOOL_TYPE_FINGER, x, y)

    private fun palm(id: Int, x: Float = 400f, y: Float = 900f) =
        Contact(id, MotionEvent.TOOL_TYPE_FINGER, x, y, touchMajorDp = 120f, size = 0.45f)

    private fun stylus(id: Int, x: Float = 300f, y: Float = 300f) =
        Contact(id, MotionEvent.TOOL_TYPE_STYLUS, x, y, touchMajorDp = 1f, size = 0.01f)

    private fun event(action: Int, contacts: List<Contact>, actionIndex: Int = 0): MotionEvent {
        val props = contacts.map { c ->
            MotionEvent.PointerProperties().apply {
                id = c.id
                toolType = c.tool
            }
        }.toTypedArray()
        val coords = contacts.map { c ->
            MotionEvent.PointerCoords().apply {
                x = c.x
                y = c.y
                pressure = 1f
                size = c.size
                touchMajor = c.touchMajorDp * density
                touchMinor = c.touchMajorDp * density
            }
        }.toTypedArray()
        val packedAction = action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        return MotionEvent.obtain(
            0L, 10L, packedAction, contacts.size, props, coords,
            0, 0, 1f, 1f, 0, 0, 0, 0,
        )
    }

    @Test
    fun `palm next to the pen never starts a pinch or undo gesture`() {
        val penAndPalm = event(MotionEvent.ACTION_MOVE, listOf(stylus(0), palm(1)))
        assertFalse(PalmRejection.shouldStartMultiTouch(penAndPalm, stylusRecentlyActive = false, density = density))

        val fingerAndPalm = event(MotionEvent.ACTION_MOVE, listOf(finger(0), palm(1)))
        assertFalse(PalmRejection.shouldStartMultiTouch(fingerAndPalm, stylusRecentlyActive = false, density = density))

        val twoFingers = event(MotionEvent.ACTION_MOVE, listOf(finger(0), finger(1, 300f, 300f)))
        assertTrue(PalmRejection.shouldStartMultiTouch(twoFingers, stylusRecentlyActive = false, density = density))
        // Two fingers right after writing with the pen = resting hand, not a pinch.
        assertFalse(PalmRejection.shouldStartMultiTouch(twoFingers, stylusRecentlyActive = true, density = density))
    }

    @Test
    fun `stylus landing after a resting palm takes over drawing`() {
        val ev = event(MotionEvent.ACTION_POINTER_DOWN, listOf(palm(0), stylus(1)), actionIndex = 1)
        val routed = PalmRejection.route(ev, trackedPointerId = 0, trackedIsIgnored = true, stylusRecentlyActive = false, density = density)
        assertNotNull(routed)
        assertEquals(MotionEvent.ACTION_DOWN, routed!!.action)
        assertEquals(1, routed.pointerIndex)
        assertTrue(routed.takeover)
    }

    @Test
    fun `stylus landing while a finger draws discards the finger stroke`() {
        val ev = event(MotionEvent.ACTION_POINTER_DOWN, listOf(finger(0), stylus(1)), actionIndex = 1)
        val routed = PalmRejection.route(ev, trackedPointerId = 0, trackedIsIgnored = false, stylusRecentlyActive = false, density = density)
        assertEquals(MotionEvent.ACTION_DOWN, routed!!.action)
        assertTrue(routed.takeover)
    }

    @Test
    fun `palm landing while the pen draws is ignored and the stroke keeps following the pen`() {
        val down = event(MotionEvent.ACTION_POINTER_DOWN, listOf(stylus(0), palm(1)), actionIndex = 1)
        assertNull(PalmRejection.route(down, trackedPointerId = 0, trackedIsIgnored = false, stylusRecentlyActive = true, density = density))

        // Even a normal-sized finger cannot steal the pen's stroke.
        val fingerDown = event(MotionEvent.ACTION_POINTER_DOWN, listOf(stylus(0), finger(1)), actionIndex = 1)
        assertNull(PalmRejection.route(fingerDown, trackedPointerId = 0, trackedIsIgnored = false, stylusRecentlyActive = true, density = density))

        // Pen is pointer index 1 here; moves must use the pen's coordinates, not the palm's.
        val move = event(MotionEvent.ACTION_MOVE, listOf(palm(0), stylus(7, 321f, 654f)))
        val routedMove = PalmRejection.route(move, trackedPointerId = 7, trackedIsIgnored = false, stylusRecentlyActive = true, density = density)
        assertEquals(MotionEvent.ACTION_MOVE, routedMove!!.action)
        assertEquals(1, routedMove.pointerIndex)
        assertEquals(321f, move.getX(routedMove.pointerIndex), 0.01f)

        // Palm lifting does not end the pen stroke.
        val palmUp = event(MotionEvent.ACTION_POINTER_UP, listOf(palm(0), stylus(7)), actionIndex = 0)
        assertNull(PalmRejection.route(palmUp, trackedPointerId = 7, trackedIsIgnored = false, stylusRecentlyActive = true, density = density))

        // Pen lifting ends it, even while the palm stays down.
        val penUp = event(MotionEvent.ACTION_POINTER_UP, listOf(palm(0), stylus(7)), actionIndex = 1)
        assertEquals(MotionEvent.ACTION_UP, PalmRejection.route(penUp, 7, false, true, density)!!.action)

        // Remaining palm movement after the pen lifted draws nothing.
        val palmOnlyMove = event(MotionEvent.ACTION_MOVE, listOf(palm(0)))
        assertNull(PalmRejection.route(palmOnlyMove, MotionEvent.INVALID_POINTER_ID, false, true, density))
    }

    @Test
    fun `real finger after a resting palm can still draw when no pen is in use`() {
        val ev = event(MotionEvent.ACTION_POINTER_DOWN, listOf(palm(0), finger(1)), actionIndex = 1)
        val routed = PalmRejection.route(ev, trackedPointerId = 0, trackedIsIgnored = true, stylusRecentlyActive = false, density = density)
        assertEquals(MotionEvent.ACTION_DOWN, routed!!.action)
        assertEquals(1, routed.pointerIndex)

        // ...but not right after pen use, when it is almost certainly the writing hand.
        assertNull(PalmRejection.route(ev, trackedPointerId = 0, trackedIsIgnored = true, stylusRecentlyActive = true, density = density))
    }

    @Test
    fun `palm size classification`() {
        assertTrue(PalmRejection.isPalmSized(MotionEvent.TOOL_TYPE_FINGER, 120f * density, 0.1f, density))
        assertTrue(PalmRejection.isPalmSized(MotionEvent.TOOL_TYPE_FINGER, 10f * density, 0.5f, density))
        assertFalse(PalmRejection.isPalmSized(MotionEvent.TOOL_TYPE_FINGER, 12f * density, 0.05f, density))
        assertFalse(PalmRejection.isPalmSized(MotionEvent.TOOL_TYPE_STYLUS, 500f * density, 0.9f, density))
    }

    // ---------- Daily-note integrity ----------

    @Test
    fun `concurrent opens of the same day create exactly one daily note`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val repo = NoteRepository(db.noteDao())
        try {
            val ids = (1..12).map {
                async(Dispatchers.IO) { repo.openOrCreateDailyNote("2026-12-13", PaperStyle.GRID).id }
            }.awaitAll()
            assertEquals(1, ids.toSet().size)
            val stored = db.noteDao().getDailyNoteByDateKey("2026-12-13")
            assertEquals(ids.first(), stored!!.id)
            assertEquals(1, db.noteDao().getPagesForNote(stored.id).size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `new notes are created together with their first page`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val repo = NoteRepository(db.noteDao())
        try {
            val regular = repo.createNewNote(PaperStyle.RULED)
            val dated = repo.createNoteForDate("2026-12-01", PaperStyle.GRID)
            assertEquals(1, db.noteDao().getPagesForNote(regular.id).size)
            assertEquals(1, db.noteDao().getPagesForNote(dated.id).size)
            assertNull(dated.dailyDateKey)
        } finally {
            db.close()
        }
    }

    @Test
    fun `upgrading from v4 keeps every note and resolves duplicate daily notes`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration_v4_test.db"
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()

        SQLiteDatabase.openOrCreateDatabase(file, null).use { legacy ->
            legacy.execSQL(
                "CREATE TABLE IF NOT EXISTS `notes` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `paperStyle` TEXT NOT NULL, " +
                    "`dailyDateKey` TEXT, PRIMARY KEY(`id`))",
            )
            legacy.execSQL(
                "CREATE TABLE IF NOT EXISTS `note_pages` (`id` TEXT NOT NULL, `noteId` TEXT NOT NULL, " +
                    "`pageIndex` INTEGER NOT NULL, `strokesJson` TEXT NOT NULL, `mathRegionsJson` TEXT NOT NULL, " +
                    "`calligraphyJson` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`noteId`) REFERENCES " +
                    "`notes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            legacy.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_note_pages_noteId_pageIndex` ON `note_pages` (`noteId`, `pageIndex`)",
            )
            // Two daily notes for the same day (the old race) plus a regular note.
            legacy.execSQL("INSERT INTO notes VALUES ('old', 'Daily A', 1, 100, 'GRID', '2026-12-09')")
            legacy.execSQL("INSERT INTO notes VALUES ('new', 'Daily B', 1, 200, 'GRID', '2026-12-09')")
            legacy.execSQL("INSERT INTO notes VALUES ('reg', 'Regular', 1, 50, 'GRID', NULL)")
            for (id in listOf("old", "new", "reg")) {
                legacy.execSQL("INSERT INTO note_pages VALUES ('p_$id', '$id', 0, '[]', '[]', '[]')")
            }
            legacy.version = 4
        }

        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppDatabase.ALL_MIGRATIONS)
            .build()
        try {
            val dao = db.noteDao()
            assertEquals("new", dao.getDailyNoteByDateKey("2026-12-09")!!.id)
            // Nothing was deleted: the older duplicate became a regular note with its ink intact.
            val demoted = dao.getNoteById("old")
            assertNotNull(demoted)
            assertNull(demoted!!.dailyDateKey)
            assertEquals(1, dao.getPagesForNote("old").size)
            assertNotNull(dao.getNoteById("reg"))
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    // ---------- Graph parser hardening ----------

    @Test
    fun `pathologically nested graph input returns an error instead of crashing`() {
        val deep = "y=" + "(".repeat(300) + "x" + ")".repeat(300)
        assertTrue(MathExpressionEvaluator.parseEquation(deep) is EquationParseResult.Error)

        val huge = "y=" + "x+".repeat(2000) + "x"
        assertTrue(MathExpressionEvaluator.parseEquation(huge) is EquationParseResult.Error)

        val normal = MathExpressionEvaluator.parseEquation("y=((x+1)*(x-1))^2")
        assertTrue(normal is EquationParseResult.Success)
    }
}
