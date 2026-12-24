package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AutoPairResult
import com.example.ai.HandwritingOcrResult
import com.example.ai.MathSolveResult
import com.example.ai.MathSolverEngine
import com.example.ai.ModelScanResult
import com.example.ai.NoteLength
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.data.PageSaveQueue
import com.example.data.local.AppDatabase
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.DrawingTool
import com.example.model.EraserMode
import com.example.model.PairedAiProvider
import com.example.model.Point
import com.example.model.SolveState
import com.example.ui.viewmodel.CanvasViewModel
import com.example.ui.viewmodel.MessageAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Writing, solving, undoing and saving, with everything real except the AI. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CanvasViewModelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var notes: NoteRepository
    private lateinit var settings: EncryptedSettingsRepository
    private lateinit var vm: CanvasViewModel
    private val solver = FakeSolver()

    private class FakeSolver : MathSolverEngine {
        val replies = ArrayDeque<MathSolveResult>()
        var asked = 0
        override suspend fun solve(bitmap: Bitmap, settings: AppSettings, highAccuracy: Boolean): MathSolveResult {
            asked++
            return replies.removeFirstOrNull() ?: MathSolveResult.Success("16", false, emptyList(), expression = "8+8", checkedOnDevice = true)
        }
        val rewrites = mutableListOf<Triple<String, NoteLength, String?>>()
        override suspend fun explain(question: String, settings: AppSettings, length: NoteLength, current: String?): MathSolveResult {
            rewrites += Triple(question, length, current)
            return if (length == NoteLength.LONG) MathSolveResult.Error("Busy") else MathSolveResult.Explanation(question, "a² + b² = c²")
        }
        override suspend fun transcribeHandwriting(bitmap: Bitmap, settings: AppSettings) = HandwritingOcrResult.Success("Hello")
        override suspend fun autoDetectAndPairKey(apiKey: String, preferredProvider: AiProviderType?) = AutoPairResult.Error("not used")
        override suspend fun discoverResponsiveModels(provider: AiProviderType, apiKey: String) = ModelScanResult.Error("not used")
    }

    @Before
    fun start() {
        context.getSharedPreferences("livemaths_secure_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        notes = NoteRepository(db.noteDao())
        settings = EncryptedSettingsRepository(context)
        settings.updateSettings {
            it.copy(pairedProviders = listOf(PairedAiProvider("k", AiProviderType.GOOGLE_GEMINI, "AIzaTest", modelsCheckedAt = System.currentTimeMillis())), activeProviderId = "k")
        }
        vm = newViewModel()
        vm.openLatestNote()
        waitFor("the note to open") { vm.uiState.value.isLoaded }
    }

    private fun newViewModel() = CanvasViewModel(
        context, notes, settings, CustomHandwritingFontRepository(context), solver, PageSaveQueue(notes::savePage, CoroutineScope(Dispatchers.Default)),
    )

    @After
    fun stop() {
        idle()
        db.close()
    }

    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun waitFor(what: String, seconds: Int = 15, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!condition()) {
            assertTrue("Waited too long for $what. State: ${vm.uiState.value.currentPage?.mathRegions?.map { it.state to it.answerText }}", System.currentTimeMillis() < end)
            idle(50)
            Thread.sleep(5)
        }
    }

    private val page get() = vm.uiState.value.currentPage!!
    private val answers get() = page.mathRegions.mapNotNull { it.answerText }

    private var clock = 0L
    private fun line(vararg at: Pair<Float, Float>) {
        clock += 300
        vm.onStrokeStarted(at[0].first, at[0].second)
        vm.onStrokeCompleted(at.flatMapIndexed { i, (x, y) -> if (i == 0) listOf(Point(x, y, clock)) else listOf(Point((at[i - 1].first + x) / 2, (at[i - 1].second + y) / 2, clock + i * 16L - 8), Point(x, y, clock + i * 16L)) })
        vm.onWritingPaused()
    }

    /** "8 + 8 =" */
    private fun sum(y: Float, x: Float = 60f) {
        fun digit(left: Float) = line(left to y, left + 32 to y + 18, left to y + 36, left + 32 to y + 60)
        digit(x)
        line(x + 60 to y + 30, x + 95 to y + 30)
        line(x + 78 to y + 12, x + 78 to y + 48)
        digit(x + 125)
        line(x + 185 to y + 19, x + 235 to y + 20)
        line(x + 185 to y + 41, x + 235 to y + 42)
    }

    @Test
    fun `an answer appears, is kept, and survives a restart`() {
        sum(100f)
        waitFor("an answer") { answers == listOf("16") }
        assertEquals(SolveState.PREVIEW, page.mathRegions.single().state)
        vm.onAnswerTapped(page.mathRegions.single().id)
        assertEquals(SolveState.ACCEPTED, page.mathRegions.single().state)
        assertTrue(runBlocking { vm.saveNow() })

        val again = newViewModel()
        again.openLatestNote()
        waitFor("the note to open again") { again.uiState.value.isLoaded }
        val region = again.uiState.value.currentPage!!.mathRegions.single()
        assertEquals(listOf("16", SolveState.ACCEPTED, true, "8+8"), listOf(region.answerText, region.state, region.checkedOnDevice, region.expression))
        assertEquals(6, again.uiState.value.currentPage!!.strokes.size)
    }

    @Test
    fun `a theorem gets its statement and proof on the page`() {
        val proof = "Statement:\nIn a right-angled triangle a² + b² = c².\nProof:\nThe altitude makes two similar triangles. ∎"
        solver.replies += MathSolveResult.Explanation("Pythagoras theorem", proof)
        sum(100f)
        waitFor("the explanation") { page.mathRegions.singleOrNull()?.note != null }
        val region = page.mathRegions.single()
        assertEquals("nothing to confirm", SolveState.ACCEPTED, region.state)
        assertEquals(proof, region.note!!.text)
        assertTrue("it stands below the writing", region.note.top >= page.strokes.maxOf { it.bounds.bottom })
        assertNotNull("and is scrolled into view", vm.uiState.value.reveal)

        // A tap offers what can be done with it
        vm.onAnswerTapped(region.id)
        assertEquals(region.id, vm.uiState.value.openAnswer?.id)
        vm.rewriteExplanation(region.id, NoteLength.SHORT)
        waitFor("the short version") { page.mathRegions.single().note?.text == "a² + b² = c²" }
        assertEquals(Triple("Pythagoras theorem", NoteLength.SHORT, proof), solver.rewrites.single())
        vm.undo()
        assertEquals("undo brings the long one back", proof, page.mathRegions.single().note?.text)

        vm.rewriteExplanation(region.id, NoteLength.LONG)
        waitFor("the problem") { vm.uiState.value.message?.text == "Busy" }
        assertEquals("a failed try takes nothing away", proof, page.mathRegions.single().note?.text)
        assertEquals(SolveState.ACCEPTED, page.mathRegions.single().state)

        assertTrue(runBlocking { vm.saveNow() })
        val stored = runBlocking { notes.loadNoteDocument(vm.uiState.value.noteId)!!.pages[0].mathRegions.single() }
        assertEquals(proof, stored.note?.text)

        vm.deleteAnswer(region.id)
        assertNull(page.mathRegions.single().note)
        assertEquals("the writing stays", 6, page.strokes.size)
        idle(3000)
        assertEquals("and isn't answered again by itself", 1, solver.asked)
    }

    @Test
    fun `the same equals sign is not solved over and over`() {
        sum(100f)
        waitFor("an answer") { answers.isNotEmpty() }
        line(500f to 900f, 560f to 960f)
        idle(3000)
        assertEquals(1, solver.asked)
    }

    @Test
    fun `erasing one line leaves the other answer alone`() {
        sum(100f)
        waitFor("the first answer") { answers.size == 1 }
        sum(260f)
        waitFor("the second answer") { answers.size == 2 }
        vm.setEraserMode(EraserMode.STROKE)
        vm.onEraserStarted()
        vm.eraseAlong(40f, 290f, 320f, 290f, 12f)
        vm.onEraserEnded()
        assertEquals("only the second line's answer goes", 1, answers.size)
        assertTrue(page.strokes.size in 6..8)
        vm.undo()
        assertEquals(2, answers.size)
        assertEquals(12, page.strokes.size)
        vm.redo()
        assertEquals(1, answers.size)
    }

    @Test
    fun `problems are shown at the sum and can be retried`() {
        // Something it can't read is tried once more, with more of the page around it
        solver.replies += MathSolveResult.Error("Too blurry")
        solver.replies += MathSolveResult.Error("Too blurry")
        sum(100f)
        waitFor("the error") { page.mathRegions.singleOrNull()?.state == SolveState.ERROR }
        val id = page.mathRegions.single().id
        vm.onAnswerTapped(id)
        assertEquals("Too blurry", vm.uiState.value.openAnswer?.errorMessage)
        vm.retryAnswer(id)
        waitFor("the answer") { answers == listOf("16") }
        assertNull(vm.uiState.value.openAnswerId)
    }

    @Test
    fun `without a key the app explains what to do`() {
        settings.updateSettings { it.copy(pairedProviders = emptyList()) }
        vm.solvePage()
        assertEquals(MessageAction.ADD_KEY, vm.uiState.value.message?.action)
        assertEquals(0, solver.asked)
    }

    @Test
    fun `undo and redo are exact`() {
        for (i in 0..4) line(50f to 100f + i * 60, 300f to 110f + i * 60)
        val full = page.strokes
        repeat(5) { vm.undo() }
        assertTrue(page.strokes.isEmpty())
        assertFalse(vm.uiState.value.canUndo)
        repeat(5) { vm.redo() }
        assertEquals(full, page.strokes)
        vm.undo()
        line(50f to 700f, 300f to 700f)
        assertFalse("a new stroke ends the redo list", vm.uiState.value.canRedo)
    }

    @Test
    fun `a selection can be moved, resized, copied and deleted`() {
        line(100f to 100f, 200f to 100f)
        line(100f to 700f, 200f to 700f)
        vm.selectTool(DrawingTool.LASSO)
        vm.selectInside(listOf(PointF(50f, 50f), PointF(260f, 50f), PointF(260f, 160f), PointF(50f, 160f)))
        assertEquals(setOf(page.strokes[0].id), vm.uiState.value.selectedIds)
        vm.moveSelection(40f, 25f)
        assertEquals(140f, page.strokes.first { it.id in vm.uiState.value.selectedIds }.bounds.left, 0.5f)
        vm.scaleSelection(2f, 140f, 125f)
        assertEquals(200f, page.strokes.first { it.id in vm.uiState.value.selectedIds }.bounds.width(), 1f)
        val original = page.strokes.first { it.id in vm.uiState.value.selectedIds }.bounds
        vm.duplicateSelection()
        assertEquals(3, page.strokes.size)
        val copy = page.strokes.first { it.id in vm.uiState.value.selectedIds }.bounds
        assertTrue("the copy lies below the original", copy.top > original.bottom && copy.left == original.left)
        vm.deleteSelection()
        assertEquals(2, page.strokes.size)
        repeat(4) { vm.undo() }
        assertEquals(100f, page.strokes.minOf { it.bounds.left }, 0.5f)
    }

    @Test
    fun `a tap selects a word, the next one a single stroke`() {
        fun digit(x: Float) = line(x to 100f, x + 32 to 118f, x to 136f, x + 32 to 160f)
        listOf(60f, 104f, 148f, 330f).forEach(::digit)
        val ids = page.strokes.map { it.id }
        vm.selectTool(DrawingTool.LASSO)
        vm.selectAt(ids[1])
        assertEquals(ids.take(3).toSet(), vm.uiState.value.selectedIds)
        vm.selectAt(ids[1])
        assertEquals(setOf(ids[1]), vm.uiState.value.selectedIds)
        vm.selectAt(ids[3])
        assertEquals(setOf(ids[3]), vm.uiState.value.selectedIds)
        vm.selectAll()
        vm.selectAt(ids[0])
        assertEquals("everything stays selected", ids.toSet(), vm.uiState.value.selectedIds)
        vm.selectAt(null)
        assertTrue(vm.uiState.value.selectedIds.isEmpty())
    }

    @Test
    fun `typed text is placed, changed and removed`() {
        vm.startText(120f, 300f)
        vm.saveText(vm.uiState.value.textDraft!!.copy(text = "Pythagoras"))
        val item = page.calligraphyItems.single()
        assertEquals("Pythagoras", item.text)
        assertNull(vm.uiState.value.textDraft)
        vm.editText(item.id)
        vm.saveText(vm.uiState.value.textDraft!!.copy(text = "Euclid"))
        assertEquals(listOf("Euclid"), page.calligraphyItems.map { it.text })
        vm.editText(item.id)
        vm.saveText(vm.uiState.value.textDraft!!.copy(text = "  "))
        assertTrue(page.calligraphyItems.isEmpty())
        vm.undo()
        assertEquals("Euclid", page.calligraphyItems.single().text)
        vm.insertText("7 × 8 = 56")
        assertNotNull(vm.uiState.value.reveal)
    }

    @Test
    fun `pages can be added, moved, copied, deleted and brought back`() {
        line(50f to 100f, 300f to 100f)
        val first = page.id
        vm.addNewPage()
        assertEquals(1, vm.uiState.value.currentPageIndex)
        line(50f to 100f, 300f to 100f)
        line(50f to 200f, 300f to 200f)
        vm.duplicatePage(1)
        assertEquals(listOf(1, 2, 2), vm.uiState.value.pages.map { it.strokes.size })
        vm.movePage(0, 2)
        assertEquals(first, vm.uiState.value.pages[2].id)
        vm.deletePage(2)
        assertEquals(2, vm.uiState.value.pages.size)
        vm.onMessageAction(MessageAction.RESTORE_PAGE)
        assertEquals(listOf(2, 2, 1), vm.uiState.value.pages.map { it.strokes.size })
        assertEquals(listOf(0, 1, 2), vm.uiState.value.pages.map { it.pageIndex })

        assertTrue(runBlocking { vm.saveNow() })
        val stored = runBlocking { notes.loadNoteDocument(vm.uiState.value.noteId)!!.pages }
        assertEquals(vm.uiState.value.pages.map { it.id }, stored.map { it.id })
        assertEquals(listOf(2, 2, 1), stored.map { it.strokes.size })
    }

    @Test
    fun `a page put in the middle leaves the others alone`() {
        line(50f to 100f, 300f to 100f)
        repeat(3) { n ->
            vm.addNewPage()
            repeat(n + 2) { line(50f to 100f + it * 80, 300f to 100f + it * 80) }
        }
        assertEquals(listOf(1, 2, 3, 4), vm.uiState.value.pages.map { it.strokes.size })
        vm.duplicatePage(0)
        vm.selectPage(2)
        vm.addNewPage()
        vm.movePage(5, 0)
        assertEquals(listOf(4, 1, 1, 2, 0, 3), vm.uiState.value.pages.map { it.strokes.size })
        assertTrue(runBlocking { vm.saveNow() })
        assertEquals(listOf(4, 1, 1, 2, 0, 3), runBlocking { notes.loadNoteDocument(vm.uiState.value.noteId)!!.pages.map { it.strokes.size } })
    }

    @Test
    fun `switching notes quickly never mixes them up`() {
        line(50f to 100f, 300f to 100f)
        val first = vm.uiState.value.noteId
        vm.createAndOpenNewNote()
        waitFor("the new note") { vm.uiState.value.noteId != first }
        val second = vm.uiState.value.noteId
        line(50f to 100f, 300f to 100f)
        line(50f to 200f, 300f to 200f)
        vm.loadNote(first)
        vm.loadNote(second)
        vm.loadNote(first)
        waitFor("the first note") { vm.uiState.value.noteId == first }
        idle(500)
        assertEquals(1, page.strokes.size)
        assertEquals(2, runBlocking { notes.loadNoteDocument(second)!!.pages[0].strokes.size })
    }
}
