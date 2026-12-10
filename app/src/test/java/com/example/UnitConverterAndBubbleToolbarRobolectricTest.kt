package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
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
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.converter.CurrencyRatesRepository
import com.example.converter.UnitCategory
import com.example.converter.UnitConversionEngine
import com.example.data.local.AppDatabase
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.GeminiModelOption
import com.example.ui.canvas.CanvasScreen
import com.example.ui.theme.LiveMathsNoteTheme
import com.example.ui.viewmodel.CanvasViewModel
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
class UnitConverterAndBubbleToolbarRobolectricTest {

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

    private fun awaitLoaded(vm: CanvasViewModel) {
        val deadline = System.currentTimeMillis() + 5000L
        while (!vm.uiState.value.isLoaded && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20L)
        }
        assertTrue("CanvasViewModel should finish loading note", vm.uiState.value.isLoaded)
    }

    @Test
    fun `unit conversion engine computes length mass temperature and currency accurately`() {
        // Length
        assertEquals(1000.0, UnitConversionEngine.convert(1.0, "km", "m", UnitCategory.LENGTH)!!, 1e-6)
        assertEquals(1.609344, UnitConversionEngine.convert(1.0, "mi", "km", UnitCategory.LENGTH)!!, 1e-6)
        assertEquals(12.0, UnitConversionEngine.convert(1.0, "ft", "in", UnitCategory.LENGTH)!!, 1e-6)

        // Mass
        assertEquals(2.2046226, UnitConversionEngine.convert(1.0, "kg", "lb", UnitCategory.MASS)!!, 1e-4)
        assertEquals(16.0, UnitConversionEngine.convert(1.0, "lb", "oz", UnitCategory.MASS)!!, 1e-4)

        // Temperature (affine)
        assertEquals(32.0, UnitConversionEngine.convert(0.0, "c", "f", UnitCategory.TEMPERATURE)!!, 1e-6)
        assertEquals(212.0, UnitConversionEngine.convert(100.0, "c", "f", UnitCategory.TEMPERATURE)!!, 1e-6)
        assertEquals(-40.0, UnitConversionEngine.convert(-40.0, "c", "f", UnitCategory.TEMPERATURE)!!, 1e-6)
        assertEquals(273.15, UnitConversionEngine.convert(0.0, "c", "k", UnitCategory.TEMPERATURE)!!, 1e-6)

        // Currency cross-rates
        val rates = mapOf("USD" to 1.0, "EUR" to 0.90, "INR" to 81.0)
        assertEquals(90.0, UnitConversionEngine.convert(100.0, "USD", "EUR", UnitCategory.CURRENCY, rates)!!, 1e-6)
        assertEquals(900.0, UnitConversionEngine.convert(10.0, "EUR", "INR", UnitCategory.CURRENCY, rates)!!, 1e-6)
    }

    @Test
    fun `currency rates parsers extract frankfurter and open-er JSON payloads`() {
        val frankfurter = CurrencyRatesRepository.parseFrankfurterJson(
            """{"amount":1.0,"base":"USD","date":"2026-12-08","rates":{"EUR":0.94,"GBP":0.78,"JPY":151.2}}""",
        )
        assertNotNull(frankfurter)
        assertEquals(1.0, frankfurter!!["USD"]!!, 1e-9)
        assertEquals(0.94, frankfurter["EUR"]!!, 1e-9)
        assertEquals(151.2, frankfurter["JPY"]!!, 1e-9)

        val openEr = CurrencyRatesRepository.parseOpenErApiJson(
            """{"result":"success","base_code":"USD","rates":{"USD":1,"INR":84.5,"CAD":1.38}}""",
        )
        assertNotNull(openEr)
        assertEquals(84.5, openEr!!["INR"]!!, 1e-9)
        assertEquals(1.38, openEr["CAD"]!!, 1e-9)

        assertNull(CurrencyRatesRepository.parseOpenErApiJson("""{"result":"error"}"""))
        assertNull(CurrencyRatesRepository.parseFrankfurterJson("not-json"))
    }

    @Test
    fun `viewmodel unit converter state swaps converts inserts onto canvas and supports undo`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val noteRepo = NoteRepository(db.noteDao())
        val settingsRepo = EncryptedSettingsRepository(context)
        val fontRepo = CustomHandwritingFontRepository(context)

        try {
            val vm = CanvasViewModel(context, noteRepo, settingsRepo, fontRepo, noOpSolver())
            awaitLoaded(vm)

            // Toolbar bubble state toggles cleanly
            assertFalse(vm.uiState.value.isToolbarCollapsed)
            vm.toggleToolbarCollapsed()
            assertTrue(vm.uiState.value.isToolbarCollapsed)
            vm.toggleToolbarCollapsed()
            assertFalse(vm.uiState.value.isToolbarCollapsed)

            // Converter category & temperature negation
            vm.openUnitConverter(UnitCategory.TEMPERATURE)
            assertTrue(vm.uiState.value.unitConverter.isOpen)
            vm.updateUnitInput("40")
            vm.negateUnitInput()
            assertEquals("-40", vm.uiState.value.unitConverter.inputText)
            assertEquals("-40", vm.uiState.value.unitConverter.formattedResult)

            // Length km -> m and insert to canvas
            vm.selectUnitCategory(UnitCategory.LENGTH)
            vm.selectFromUnit("km")
            vm.selectToUnit("m")
            vm.updateUnitInput("2.5")
            assertEquals("2500", vm.uiState.value.unitConverter.formattedResult)

            vm.insertUnitConversionToCanvas()
            assertFalse(vm.uiState.value.unitConverter.isOpen)
            val itemsAfterInsert = vm.uiState.value.currentPage!!.calligraphyItems
            assertEquals(1, itemsAfterInsert.size)
            assertEquals("2.5 km = 2500 m", itemsAfterInsert.first().text)
            assertTrue(vm.uiState.value.canUndo)

            // Undo removes inserted conversion note cleanly
            vm.undo()
            assertEquals(0, vm.uiState.value.currentPage!!.calligraphyItems.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `canvas screen collapses toolbar into bubble button and converts units inside workspace`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val noteRepo = NoteRepository(db.noteDao())
        val settingsRepo = EncryptedSettingsRepository(context)
        val fontRepo = CustomHandwritingFontRepository(context)
        val vm = CanvasViewModel(context, noteRepo, settingsRepo, fontRepo, noOpSolver())
        awaitLoaded(vm)

        try {
            composeTestRule.setContent {
                LiveMathsNoteTheme {
                    Box(modifier = androidx.compose.ui.Modifier.size(width = 411.dp, height = 891.dp)) {
                        CanvasScreen(
                            viewModel = vm,
                            onOpenLibrary = {},
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            // 1. Full toolbar + compact Units quick button are visible initially
            composeTestRule.onNodeWithTag("canvas_top_toolbar").assertIsDisplayed()
            composeTestRule.onNodeWithTag("toolbar_collapse_bubble_button").assertIsDisplayed()
            composeTestRule.onNodeWithTag("quick_unit_converter_button").assertIsDisplayed()

            // 2. Tap collapse -> toolbar converges into compact floating bubble
            composeTestRule.onNodeWithTag("toolbar_collapse_bubble_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("canvas_toolbar_bubble").assertIsDisplayed()
            composeTestRule.onNodeWithTag("canvas_top_toolbar").assertDoesNotExist()

            // 3. Tap bubble -> full toolbar expands again
            composeTestRule.onNodeWithTag("canvas_toolbar_bubble").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("canvas_top_toolbar").assertIsDisplayed()
            composeTestRule.onNodeWithTag("canvas_toolbar_bubble").assertDoesNotExist()

            // 4. Open Unit Converter from bottom bar quick chip
            composeTestRule.onNodeWithTag("quick_unit_converter_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("unit_converter_panel").assertIsDisplayed()

            // 5. Switch to Temperature and test -40 preset -> -40 F
            composeTestRule.onNodeWithTag("unit_category_temperature").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("unit_preset_-40").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("unit_to_result").assertTextContains("-40", substring = true)

            // 6. Swap units and switch to Mass, then insert conversion onto canvas
            composeTestRule.onNodeWithTag("unit_swap_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("unit_category_mass").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("unit_preset_10").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("unit_insert_to_canvas_button").performScrollTo().performClick()
            composeTestRule.waitForIdle()

            assertFalse(vm.uiState.value.unitConverter.isOpen)
            assertEquals(1, vm.uiState.value.currentPage!!.calligraphyItems.size)

            // 7. Re-open from compact top tool dock button and close
            composeTestRule.onNodeWithTag("unit_converter_button").performScrollTo().performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("unit_converter_panel").assertIsDisplayed()
            composeTestRule.onNodeWithTag("unit_converter_close_button").performClick()
            composeTestRule.waitForIdle()
            assertFalse(vm.uiState.value.unitConverter.isOpen)
        } finally {
            db.close()
        }
    }
}
