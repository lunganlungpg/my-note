package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.inspector.WindowInspector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.LiveMathsApp
import com.example.MainActivity
import com.example.data.local.AppDatabase
import com.example.model.AiProviderType
import com.example.model.PairedAiProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Opens the whole app on many kinds of screens and goes everywhere. Each place is also drawn into app/build/looks,
 * so its look can be checked without a phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = LiveMathsApp::class)
class WholeAppTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: LiveMathsApp = ApplicationProvider.getApplicationContext()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val folder = File("build/looks")
    private var name = ""

    @Before
    fun prepare() {
        // The database outlives a test, its files don't
        AppDatabase::class.java.declaredFields.filter { AppDatabase::class.java.isAssignableFrom(it.type) }.forEach { it.isAccessible = true; it.set(null, null) }
        app.getSharedPreferences("livemaths_secure_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        folder.mkdirs()
    }

    @After
    fun finish() {
        if (::scenario.isInitialized) scenario.close()
    }

    private fun start(name: String, qualifiers: String, textSize: Float = 1f, notes: Boolean = true, key: Boolean = true) {
        this.name = name
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(textSize)
        if (notes) runBlocking { app.container.backup.read(checkNotNull(javaClass.classLoader?.getResourceAsStream("samples.zip"))) }
        if (key) {
            val provider = PairedAiProvider("test", AiProviderType.GOOGLE_GEMINI, "AIzaSyTEST0123456789abcd", modelsCheckedAt = System.currentTimeMillis())
            app.container.settings.updateSettings { it.copy(pairedProviders = listOf(provider), activeProviderId = provider.id) }
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("math_ink_canvas")
    }

    private fun shows(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) {
        compose.waitUntil(15_000) {
            // The database answers through the main thread
            shadowOf(Looper.getMainLooper()).idle()
            shows(tag)
        }
        compose.waitForIdle()
    }

    private fun tap(tag: String, then: String? = null) {
        compose.onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().performClick()
        compose.waitForIdle()
        if (then != null) waitFor(then)
    }

    private fun back() {
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** Draws everything on the screen, menus and dialogs included. */
    private fun picture(what: String) {
        // Page previews are drawn in the background
        repeat(6) { Thread.sleep(40); shadowOf(Looper.getMainLooper()).idle(); compose.waitForIdle() }
        scenario.onActivity { activity ->
            val screen = activity.window.decorView
            val bitmap = Bitmap.createBitmap(screen.width, screen.height, Bitmap.Config.ARGB_8888)
            PixelCopy.request(activity.window, bitmap, { }, Handler(Looper.getMainLooper()))
            val canvas = Canvas(bitmap)
            for (view in WindowInspector.getGlobalWindowViews()) {
                if (view === screen || !view.isShown || view.width == 0) continue
                val at = IntArray(2).also(view::getLocationOnScreen)
                canvas.save()
                canvas.translate(at[0].toFloat(), at[1].toFloat())
                view.draw(canvas)
                canvas.restore()
            }
            File(folder, "${name}_$what.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun everywhere() {
        picture("01_page")
        tap("tool_pen", "tool_options")
        picture("02_pen")
        tap("panel_close")
        tap("maths_button", "maths_panel")
        for (key in listOf("1", "÷", "2", "+", "1", "÷", "3")) tap("key_$key")
        picture("03_calculator")
        tap("panel_close")
        tap("more_button", "more_menu")
        picture("04_more")
        back()
        tap("pages_button", "pages_panel")
        picture("05_pages")
        tap("panel_close")
        tap("open_library_button", "library_screen")
        waitFor("note_card")
        picture("06_notes")
        tap("library_calendar", "calendar_screen")
        picture("07_calendar")
        tap("library_ai", "ai_studio_screen")
        picture("08_assistant")
        tap("library_settings", "settings_screen")
        picture("09_settings")
        tap("library_notes", "library_screen")
        waitFor("note_card")
        tap("note_card", "math_ink_canvas")
        compose.onNodeWithTag("math_ink_canvas").assertIsDisplayed()
    }

    @Test
    fun `phone`() {
        start("phone", "w411dp-h891dp-port-420dpi")
        everywhere()
        tap("maths_button", "maths_panel")
        tap("maths_tab_solve")
        compose.onNodeWithTag("equation_input").performTextInput("x² − 5x + 6 = 0")
        tap("equation_solve", "maths_result")
        picture("10_equation")
        compose.onNodeWithTag("maths_tab_matrix").performScrollTo()
        tap("maths_tab_matrix")
        for ((cell, value) in listOf("cell_A_0_0" to "2", "cell_A_0_1" to "3", "cell_A_1_0" to "4", "cell_A_1_1" to "5")) compose.onNodeWithTag(cell).performTextInput(value)
        picture("11_matrix")
        compose.onNodeWithTag("maths_tab_statistics").performScrollTo()
        tap("maths_tab_statistics")
        compose.onNodeWithTag("stat_first").performTextInput("2 4 4 4 5 5 7 9")
        picture("12_statistics")
        compose.onNodeWithTag("maths_tab_units").performScrollTo()
        tap("maths_tab_units", "unit_converter_input")
        picture("13_units")
        compose.onNodeWithTag("maths_tab_graph").performScrollTo()
        tap("maths_tab_graph", "graph_plot_canvas")
        picture("14_graph")
        back()
        tap("panel_close")
        tap("open_library_button", "library_screen")
        waitFor("note_card_menu")
        tap("library_menu", "library_trash")
        picture("15_library_menu")
        tap("library_trash", "trash_screen")
        picture("16_deleted")
        back()
        tap("library_settings", "settings_screen")
        compose.onNodeWithTag("open_font_studio").performScrollTo()
        picture("17_settings_writing")
        compose.onNodeWithTag("restore_backup").performScrollTo()
        picture("18_settings_end")
        compose.onNodeWithTag("open_font_studio").performScrollTo()
        tap("open_font_studio", "font_studio_screen")
        picture("19_fonts")
        tap("draw_new_font", "letter_pad")
        picture("20_letters")
        back()
        back()
        tap("library_notes", "library_screen")
        waitFor("note_card_menu")
        tap("note_card_menu", "note_delete")
        picture("21_note_menu")
    }

    @Test
    fun `phone in the dark`() {
        start("dark", "w411dp-h891dp-port-night-420dpi")
        everywhere()
    }

    @Test
    fun `first start`() {
        start("first", "w411dp-h891dp-port-420dpi", notes = false, key = false)
        picture("01_page")
        tap("first_steps_add_key", "settings_screen")
        picture("02_settings")
        back()
        tap("open_library_button", "library_screen")
        picture("03_notes")
    }

    @Test
    fun `small phone`() {
        start("small", "w360dp-h640dp-port-320dpi")
        everywhere()
    }

    @Test
    fun `phone held sideways`() {
        start("sideways", "w891dp-h411dp-land-420dpi")
        everywhere()
    }

    @Test
    fun `tablet`() {
        start("tablet", "w800dp-h1280dp-port-hdpi")
        everywhere()
    }

    @Test
    fun `tablet held sideways`() {
        start("wide", "w1280dp-h800dp-land-hdpi")
        everywhere()
    }

    @Test
    fun `large text`() {
        start("large", "w411dp-h891dp-port-420dpi", textSize = 1.6f)
        everywhere()
    }

    @Test
    fun `an explanation on the page`() {
        start("theorem", "w411dp-h891dp-port-420dpi")
        tap("open_library_button", "library_screen")
        waitFor("note_card")
        compose.onAllNodesWithTag("note_card")[1].performClick()
        waitFor("math_ink_canvas")
        picture("01_page")
        // A tap on the explanation offers what can be done with it
        compose.onNodeWithTag("math_ink_canvas").performTouchInput { click(Offset(width * 0.4f, height * 0.42f)) }
        waitFor("note_shorter")
        picture("02_card")
        back()
        tap("tool_eraser")
        tap("tool_eraser", "tool_options")
        picture("03_eraser")
        tap("panel_close")
        tap("tool_pen")
        tap("tool_pen", "tool_options")
        tap("pen_type_calligraphy")
        picture("04_calligraphy")
        tap("panel_close")
        tap("tool_lasso")
        compose.onNodeWithTag("math_ink_canvas").performTouchInput { click(Offset(width * 0.3f, height * 0.17f)) }
        waitFor("selection_bar")
        picture("05_selection")
        tap("tool_text")
        compose.onNodeWithTag("math_ink_canvas").performTouchInput { click(Offset(width * 0.3f, height * 0.75f)) }
        waitFor("text_field")
        compose.onNodeWithTag("text_field").performTextInput("a² + b² = c²")
        picture("06_text")
    }
}
