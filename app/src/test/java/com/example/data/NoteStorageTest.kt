package com.example.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.BackupFormatException
import com.example.data.backup.NoteBackup
import com.example.data.local.AppDatabase
import com.example.data.local.NoteRepository
import com.example.model.NotePageData
import com.example.model.PaperStyle
import com.example.model.Point
import com.example.model.Stroke
import com.example.model.computeBounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NoteStorageTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "storage_test.db"
    private lateinit var db: AppDatabase
    private lateinit var notes: NoteRepository

    @Before
    fun open() {
        context.deleteDatabase(name)
        reopen()
    }

    private fun reopen(legacyScale: Float = 1f) {
        db = Room.databaseBuilder(context, AppDatabase::class.java, name).addMigrations(*AppDatabase.ALL_MIGRATIONS).build()
        notes = NoteRepository(db.noteDao(), recoveryDir = File(context.filesDir, "recovery"), legacyScale = legacyScale)
    }

    @After
    fun close() {
        db.close()
        context.deleteDatabase(name)
    }

    private fun strokes(count: Int, points: Int = 40) = List(count) { s ->
        val at = List(points) { Point(20f + s % 40 * 25f + it, 30f + s / 40 * 60f + it % 7, 1000L * s + it * 8L) }
        Stroke("s$s", at, 0xFF1E293B.toInt(), 6f, computeBounds(at))
    }

    // --- Updating from older versions ---

    private fun legacyDatabase(version: Int, fill: (SQLiteDatabase) -> Unit) {
        db.close()
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            old.execSQL("CREATE TABLE `notes` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `paperStyle` TEXT NOT NULL, `dailyDateKey` TEXT, PRIMARY KEY(`id`))")
            old.execSQL(
                "CREATE TABLE `note_pages` (`id` TEXT NOT NULL, `noteId` TEXT NOT NULL, `pageIndex` INTEGER NOT NULL, `strokesJson` TEXT NOT NULL, `mathRegionsJson` TEXT NOT NULL, " +
                    "`calligraphyJson` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`noteId`) REFERENCES `notes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            old.execSQL("CREATE UNIQUE INDEX `index_note_pages_noteId_pageIndex` ON `note_pages` (`noteId`, `pageIndex`)")
            if (version >= 5) old.execSQL("CREATE UNIQUE INDEX `index_notes_dailyDateKey` ON `notes` (`dailyDateKey`)")
            fill(old)
            old.version = version
        }
    }

    private fun legacyInk(strokes: Int, points: Int): String = (0 until strokes).joinToString(",", "[", "]") { s ->
        val at = (0 until points).joinToString(",") { """{"x":${100.5f + it},"y":${200.25f + s},"t":${1700000000000L + it}}""" }
        """{"id":"s$s","points":[$at],"color":-14800325,"width":6.0,"minX":100.5,"minY":200.25,"maxX":${100.5f + points},"maxY":201.0,"isSolvedInk":false,"isHighlighter":false,"isCalligraphy":false}"""
    }

    @Test
    fun `a page from version 7 that was too big to open is readable again`() = runBlocking {
        val ink = legacyInk(1100, 60)
        assertTrue("the page must be over Android's 2 MB row limit", ink.length > 2_300_000)
        legacyDatabase(5) { old ->
            old.execSQL("INSERT INTO notes VALUES ('n', 'Dense', 1, 100, 'RULED', NULL)")
            old.execSQL("INSERT INTO note_pages VALUES ('p', 'n', 0, ?, '[]', '[]')", arrayOf(ink))
        }
        reopen(legacyScale = 0.5f)
        val page = notes.loadNoteDocument("n")!!.pages.single()
        assertEquals(1100, page.strokes.size)
        // Old pages used raw pixels; they are converted to page units once
        assertEquals(50.25f, page.strokes[0].points[0].x, 0.01f)
        assertEquals(1, notes.observeLibraryCards().first().size)

        assertTrue(notes.savePage(page))
        val again = notes.loadNoteDocument("n")!!.pages.single()
        assertEquals(1100, again.strokes.size)
        assertEquals("saving must not convert a second time", 50.25f, again.strokes[0].points[0].x, 0.05f)
    }

    @Test
    fun `updating from version 4 keeps every note`() = runBlocking {
        legacyDatabase(4) { old ->
            old.execSQL("INSERT INTO notes VALUES ('old', 'Daily A', 1, 100, 'GRID', '2026-12-09')")
            old.execSQL("INSERT INTO notes VALUES ('new', 'Daily B', 1, 200, 'GRID', '2026-12-09')")
            old.execSQL("INSERT INTO notes VALUES ('regular', 'Regular', 1, 50, 'GRID', NULL)")
            for (id in listOf("old", "new", "regular")) old.execSQL("INSERT INTO note_pages VALUES ('p_$id', '$id', 0, '${legacyInk(2, 5)}', '[]', '[]')")
        }
        reopen()
        assertEquals("new", db.noteDao().getDailyNoteByDateKey("2026-12-09")!!.id)
        for (id in listOf("old", "new", "regular")) assertEquals(2, notes.loadNoteDocument(id)!!.pages.single().strokes.size)
        assertNull("the older duplicate became an ordinary note", db.noteDao().getNoteById("old")!!.dailyDateKey)
    }

    @Test
    fun `an unreadable page is reported and its data is kept`() = runBlocking {
        legacyDatabase(5) { old ->
            old.execSQL("INSERT INTO notes VALUES ('n', 'Damaged', 1, 100, 'GRID', NULL)")
            old.execSQL("INSERT INTO note_pages VALUES ('broken', 'n', 0, '[{\"id\":\"s0\",\"poi', '[]', '[]')")
        }
        reopen()
        assertTrue(notes.loadNoteDocument("n")!!.pages.single().isUnreadable)
        assertTrue(File(context.filesDir, "recovery").listFiles().orEmpty().any { it.name.contains("broken") && it.length() > 0 })
    }

    // --- Everyday use ---

    @Test
    fun `saving stores a page and its searchable text`() = runBlocking {
        val note = notes.createNewNote(PaperStyle.GRID)
        val page = note.pages.single().copy(strokes = strokes(30))
        assertTrue(notes.savePage(page))
        assertEquals(30, notes.loadNoteDocument(note.id)!!.pages.single().strokes.size)
        assertEquals(30, notes.loadPreviewPage(note.id)!!.strokes.size)
    }

    @Test
    fun `a page never takes the place of another`() = runBlocking {
        val note = notes.createNewNote()
        val first = note.pages[0].copy(strokes = strokes(7))
        notes.savePage(first)
        notes.savePage(NotePageData(id = "new", noteId = note.id, pageIndex = 0, strokes = strokes(2)))
        assertEquals(listOf(7, 2), notes.loadNoteDocument(note.id)!!.pages.map { it.strokes.size })
        notes.applyPageOrder(note.id, listOf("new", first.id))
        assertEquals(listOf(2, 7), notes.loadNoteDocument(note.id)!!.pages.map { it.strokes.size })
        notes.savePage(first.copy(strokes = strokes(8)))
        assertEquals("saving keeps the order", listOf(2, 8), notes.loadNoteDocument(note.id)!!.pages.map { it.strokes.size })
        notes.applyPageOrder(note.id, listOf(first.id))
        assertEquals("an incomplete order loses nothing", listOf(8, 2), notes.loadNoteDocument(note.id)!!.pages.map { it.strokes.size })
    }

    @Test
    fun `opening the same day twice at once makes one daily note`() = runBlocking {
        val opened = (1..12).map { async(Dispatchers.IO) { notes.openOrCreateDailyNote("2026-12-24") } }.awaitAll()
        assertEquals(1, opened.map { it.id }.toSet().size)
        assertEquals(1, notes.observeLibraryCards().first().size)
    }

    @Test
    fun `deleted notes can be restored`() = runBlocking {
        val note = notes.openOrCreateDailyNote("2026-12-24")
        notes.moveToTrash(note.id)
        assertTrue(notes.observeLibraryCards().first().isEmpty())
        assertEquals(note.id, notes.observeTrash().first().single().id)
        assertNull("a deleted note is not opened by accident", notes.loadNoteDocument(note.id))

        // The day is free again, and restoring gives way to the newer note
        val second = notes.openOrCreateDailyNote("2026-12-24")
        assertFalse(second.id == note.id)
        notes.restoreFromTrash(note.id)
        val cards = notes.observeLibraryCards().first()
        assertEquals(2, cards.size)
        assertEquals(second.id, cards.single { it.dailyDateKey != null }.id)
    }

    @Test
    fun `the trash is emptied after thirty days`() = runBlocking {
        val note = notes.createNewNote()
        notes.moveToTrash(note.id)
        assertEquals(0, notes.purgeExpiredTrash())
        assertEquals(1, notes.purgeExpiredTrash(System.currentTimeMillis() + 31L * 24 * 60 * 60 * 1000))
        assertTrue(notes.observeTrash().first().isEmpty())
    }

    // --- Backups ---

    @Test
    fun `a backup brings everything back`() = runBlocking {
        val note = notes.createNewNote(PaperStyle.DOTTED)
        notes.renameNote(note.id, "Übungen – Kapitel 3")
        notes.savePage(note.pages[0].copy(strokes = strokes(25)))
        notes.savePage(NotePageData(id = "second", noteId = note.id, pageIndex = 1, strokes = strokes(3)))
        val file = ByteArrayOutputStream().also { assertEquals(1, NoteBackup(db.noteDao(), notes, null).write(it)) }.toByteArray()

        notes.deleteNote(note.id)
        assertTrue(notes.observeLibraryCards().first().isEmpty())
        val summary = NoteBackup(db.noteDao(), notes, null).read(ByteArrayInputStream(file))
        assertEquals(1, summary.added)
        val back = notes.loadNoteDocument(note.id)!!
        assertEquals("Übungen – Kapitel 3", back.title)
        assertEquals(listOf(25, 3), back.pages.map { it.strokes.size })
        assertEquals(PaperStyle.DOTTED, back.paperStyle)

        // Restoring again changes nothing, and never replaces newer work
        notes.savePage(back.pages[0].copy(strokes = strokes(26)))
        assertEquals(0, NoteBackup(db.noteDao(), notes, null).read(ByteArrayInputStream(file)).let { it.added + it.updated })
        assertEquals(26, notes.loadNoteDocument(note.id)!!.pages[0].strokes.size)
    }

    @Test
    fun `other files are refused without touching the notes`() {
        val backup = NoteBackup(db.noteDao(), notes, null)
        assertThrows(BackupFormatException::class.java) { runBlocking { backup.read(ByteArrayInputStream("not a zip".toByteArray())) } }
    }

    @Test
    fun `the backup isn't named like an archive, which the file dialog of Android 7 opens like a folder`() {
        assertEquals("LiveMathsNote-2026-12-24.backup", NoteBackup.suggestedFileName("2026-12-24"))
        assertEquals("application/octet-stream", NoteBackup.MIME_TYPE)
    }

    // --- The save queue ---

    @Test
    fun `the queue keeps the newest version and survives a full disk`() = runBlocking {
        val saved = mutableListOf<Int>()
        var full = true
        val queue = PageSaveQueue({ page -> if (full) throw IOException("disk full") else { saved += page.strokes.size; true } }, this, intervalMs = 20)
        var problems = 0
        queue.onError = { problems++ }
        for (n in 1..5) queue.submit(NotePageData(id = "p", noteId = "n", pageIndex = 0, strokes = strokes(n, 2)))
        assertFalse("nothing can be saved yet", queue.flush())
        assertTrue(problems > 0 && queue.hasUnsavedPages)
        full = false
        assertTrue(queue.flush())
        assertEquals("only the newest version is written", listOf(5), saved)

        queue.submit(NotePageData(id = "gone", noteId = "n", pageIndex = 0))
        queue.discard("gone")
        delay(60)
        assertEquals(1, saved.size)
    }

    @Test
    fun `saving a page of a deleted note doesn't bring it back`() = runBlocking {
        val note = notes.createNewNote()
        notes.deleteNote(note.id)
        assertFalse(notes.savePage(note.pages[0].copy(strokes = strokes(2))))
        assertNull(notes.loadNoteDocument(note.id))
        assertNotNull(notes.getOrCreateLatestNote(PaperStyle.GRID))
    }
}
