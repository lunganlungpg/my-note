package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AutoPairResult
import com.example.ai.HandwritingOcrResult
import com.example.ai.MathSolveResult
import com.example.ai.MathSolverEngine
import com.example.ai.ModelScanResult
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.converter.ConverterController
import com.example.converter.CurrencyRatesRepository
import com.example.data.PageSaveQueue
import com.example.data.local.AppDatabase
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.ThemeMode
import com.example.render.InkPalette
import com.example.ui.canvas.CanvasScreen
import com.example.ui.library.NotesLibraryScreen
import com.example.ui.maths.MathsPanel
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.LiveMathsNoteTheme
import com.example.ui.viewmodel.CanvasViewModel
import com.example.ui.viewmodel.NotesLibraryViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var notes: NoteRepository
    private lateinit var settings: EncryptedSettingsRepository

    private object NoAi : MathSolverEngine {
        override suspend fun solve(bitmap: Bitmap, settings: AppSettings, highAccuracy: Boolean) = MathSolveResult.Error("off")
        override suspend fun transcribeHandwriting(bitmap: Bitmap, settings: AppSettings) = HandwritingOcrResult.Error("off")
        override suspend fun autoDetectAndPairKey(apiKey: String, preferredProvider: AiProviderType?) = AutoPairResult.Error("This key was refused")
        override suspend fun discoverResponsiveModels(provider: AiProviderType, apiKey: String) = ModelScanResult.Error("off")
    }

    @Before
    fun prepare() {
        context.getSharedPreferences("livemaths_secure_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        notes = NoteRepository(db.noteDao())
        settings = EncryptedSettingsRepository(context)
    }

    @After
    fun finish() = db.close()

    private fun canvasViewModel() = CanvasViewModel(
        context, notes, settings, CustomHandwritingFontRepository(context), NoAi, PageSaveQueue(notes::savePage, CoroutineScope(Dispatchers.Default)),
    )

    private fun showCanvas(vm: CanvasViewModel) {
        compose.setContent {
            LiveMathsNoteTheme { CanvasScreen(vm, {}, {}, {}, {}, {}) }
        }
        compose.runOnUiThread { vm.openLatestNote() }
        compose.waitUntil(15_000) {
            // The database answers through the main thread
            shadowOf(Looper.getMainLooper()).idle()
            vm.uiState.value.isLoaded
        }
        compose.waitForIdle()
    }

    private fun SemanticsNodeInteraction.assertInside(name: String) {
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        val box = getUnclippedBoundsInRoot()
        assertTrue("$name at $box is outside $screen", box.left >= screen.left && box.top >= screen.top && box.right <= screen.right && box.bottom <= screen.bottom)
        assertTrue("$name is too small to tap: $box", (box.right - box.left).value >= 38f && (box.bottom - box.top).value >= 33f)
    }

    private val tools = listOf(
        "tool_pen", "tool_highlighter", "tool_eraser", "tool_lasso", "tool_text", "maths_button", "solve_page_button",
        "undo_button", "redo_button", "pages_button", "more_button", "open_library_button",
    )

    private fun everyToolFits(qualifiers: String) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        showCanvas(canvasViewModel())
        for (tag in tools) compose.onNodeWithTag(tag).assertInside(tag)
    }

    @Test fun `every tool fits on a common phone`() = everyToolFits("w411dp-h891dp-port")
    @Test fun `every tool fits on a small phone`() = everyToolFits("w360dp-h592dp-port")
    @Test fun `every tool fits on a very small phone`() = everyToolFits("w320dp-h533dp-port")
    @Test fun `every tool fits on a phone on its side`() = everyToolFits("w800dp-h360dp-land")
    @Test fun `every tool fits on a foldable`() = everyToolFits("w673dp-h841dp-port")
    @Test fun `every tool fits on a tablet`() = everyToolFits("w800dp-h1280dp-port")
    @Test fun `every tool fits on a tablet on its side`() = everyToolFits("w1280dp-h800dp-land")

    @Test
    fun `the page keeps nearly the whole screen`() {
        RuntimeEnvironment.setQualifiers("w800dp-h360dp-land")
        showCanvas(canvasViewModel())
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        val page = compose.onNodeWithTag("math_ink_canvas").getUnclippedBoundsInRoot()
        assertEquals("the page lies under the tools, edge to edge", screen, page)
    }

    @Test
    fun `panels open, close and don't trap the user`() {
        RuntimeEnvironment.setQualifiers("w360dp-h640dp-port")
        val vm = canvasViewModel()
        showCanvas(vm)
        compose.onNodeWithTag("first_steps").assertIsDisplayed()
        compose.onNodeWithTag("tool_pen").performClick()
        compose.onNodeWithTag("tool_options").assertIsDisplayed()
        compose.onNodeWithTag("pen_type_calligraphy").performClick()
        compose.onNodeWithTag("panel_close").performClick()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("tool_options").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("more_button").performClick()
        compose.onNodeWithTag("hide_tools_button").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("tool_pen").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("show_tools_button").performClick()
        compose.onNodeWithTag("tool_pen").assertIsDisplayed()
        compose.onNodeWithTag("add_page_button").performClick()
        assertEquals(2, vm.uiState.value.pages.size)
        compose.onNodeWithTag("pages_button").performClick()
        compose.onNodeWithTag("page_thumbnail_1").assertIsDisplayed()
    }

    // --- Maths tools ---

    private val inserted = mutableListOf<String>()

    private fun showMaths(degrees: Boolean = false) {
        val converter = ConverterController(CoroutineScope(Dispatchers.Main), CurrencyRatesRepository(context)) {}
        compose.setContent {
            LiveMathsNoteTheme(ThemeMode.DARK) { Column { MathsPanel(converter, degrees, {}, { inserted += it }, {}, {}) } }
        }
    }

    @Test
    fun `the calculator gives exact results and puts them on the page`() {
        RuntimeEnvironment.setQualifiers("w411dp-h891dp-port")
        showMaths()
        for (key in listOf("1", "÷", "2", "+", "1", "÷", "3")) compose.onNodeWithTag("key_$key").performClick()
        compose.onNodeWithTag("calculator_result").assertTextContains("= 5/6")
        compose.onNodeWithTag("insert_result").performClick()
        assertEquals(listOf("1÷2+1÷3 = 5/6"), inserted)
        compose.onNodeWithTag("key_=").performScrollTo().performClick()
        compose.onNodeWithTag("key_+").performClick()
        compose.onNodeWithTag("key_1").performClick()
        compose.onNodeWithTag("calculator_result").assertTextContains("= 11/6")
    }

    @Test
    fun `the whole calculator is visible on a phone on its side`() {
        RuntimeEnvironment.setQualifiers("w800dp-h360dp-land")
        val vm = canvasViewModel()
        showCanvas(vm)
        compose.onNodeWithTag("maths_button").performClick()
        for (key in listOf("7", "delete", "0", "=", "tan")) compose.onNodeWithTag("key_$key").assertInside("key $key")
        for (key in listOf("7", "×", "8", "=")) compose.onNodeWithTag("key_$key").performClick()
        compose.onNodeWithTag("insert_result").performClick()
        assertEquals("7×8 = 56", vm.uiState.value.currentPage!!.calligraphyItems.single().text)
    }

    @Test
    fun `equations are solved with their working`() {
        RuntimeEnvironment.setQualifiers("w411dp-h891dp-port")
        showMaths()
        compose.onNodeWithTag("maths_tab_solve").performClick()
        compose.onNodeWithTag("equation_input").performTextInput("x^2 - x - 1 = 0")
        compose.onNodeWithTag("equation_solve").performClick()
        compose.onNodeWithText("x = (1 ± √5)/2").assertIsDisplayed()
        compose.onNodeWithTag("equation_input").performTextInput(" +")
        compose.onNodeWithTag("equation_solve").performClick()
        assertTrue("a mistake is explained", compose.onAllNodesWithTag("maths_result").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `matrices, statistics and units work`() {
        RuntimeEnvironment.setQualifiers("w411dp-h891dp-port")
        showMaths()
        compose.onNodeWithTag("maths_tab_matrix").performScrollTo().performClick()
        for ((cell, value) in listOf("cell_A_0_0" to "2", "cell_A_0_1" to "3", "cell_A_1_0" to "4", "cell_A_1_1" to "5")) compose.onNodeWithTag(cell).performTextInput(value)
        compose.onNodeWithText("det A = -2").assertIsDisplayed()
        compose.onNodeWithTag("maths_tab_statistics").performScrollTo().performClick()
        compose.onNodeWithTag("stat_first").performTextInput("2 4 4 4 5 5 7 9")
        compose.onNodeWithTag("maths_result").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("maths_tab_units").performScrollTo().performClick()
        assertTrue(compose.onAllNodesWithTag("unit_converter_input").fetchSemanticsNodes().isNotEmpty())
    }

    // --- Settings and library ---

    @Test
    fun `settings explain how to get a key and refuse a bad one kindly`() {
        RuntimeEnvironment.setQualifiers("w360dp-h640dp-port")
        val vm = canvasViewModel()
        compose.setContent { LiveMathsNoteTheme { SettingsScreen(vm, {}, {}, {}, {}) } }
        compose.onNodeWithTag("get_google_key").assertIsDisplayed()
        compose.onNodeWithTag("api_key_field").performScrollTo().performTextInput("AIzaSyWrong")
        compose.onNodeWithTag("connect_key").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("key_error", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("This key was refused").assertExists()
        compose.onNodeWithTag("theme_dark").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(ThemeMode.DARK, settings.settings.value.themeMode)
        compose.onNodeWithTag("save_backup").performScrollTo().assertIsEnabled()
    }

    @Test
    fun `the library lists, finds, deletes and restores notes`() {
        RuntimeEnvironment.setQualifiers("w411dp-h891dp-port")
        val first = runBlocking { notes.createNewNote().also { notes.renameNote(it.id, "Algebra") } }
        runBlocking { notes.createNewNote().also { notes.renameNote(it.id, "Geometry") } }
        val library = NotesLibraryViewModel(notes)
        var opened: String? = null
        val canvas = canvasViewModel()
        compose.setContent {
            LiveMathsNoteTheme { NotesLibraryScreen(library, canvas.pageFonts(), InkPalette.LIGHT, { opened = it }, {}, {}, {}, {}, {}, {}, {}) }
        }
        fun cards() = compose.onAllNodesWithTag("note_card").fetchSemanticsNodes().size
        compose.waitUntil(10_000) { cards() == 2 }
        compose.onNodeWithTag("library_search").performTextInput("alg")
        compose.waitUntil(10_000) { cards() == 1 }
        compose.onNode(hasText("Algebra") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(first.id, opened)
        compose.onNodeWithTag("note_card_menu", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("note_delete").performClick()
        compose.waitUntil(10_000) { cards() == 0 }
        compose.onNodeWithTag("message_action").performClick()
        compose.waitUntil(10_000) { cards() == 1 }
    }
}
