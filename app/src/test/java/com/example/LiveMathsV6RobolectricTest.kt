package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.example.ai.StudioImageEngine
import com.example.ai.StudioResearchEngine
import com.example.ai.VectorDiagramRenderer
import com.example.data.local.EncryptedSettingsRepository
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.FreeModelCatalog
import com.example.model.PairedAiProvider
import com.example.model.PaperStyle
import com.example.ui.aistudio.AiStudioScreen
import com.example.ui.settings.SettingsDialog
import com.example.ui.theme.LiveMathsNoteTheme
import com.example.ui.viewmodel.AiStudioTab
import com.example.ui.viewmodel.AiStudioViewModel
import com.example.ui.viewmodel.ConnectionTestUiState
import com.example.ui.viewmodel.StudioModelPoolMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveMathsV6RobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `aesthetic launcher icon and brand resources resolve cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("LiveMaths Note", context.getString(R.string.app_name))
        assertEquals("Multi-AI Studio", context.getString(R.string.title_ai_studio))

        assertNotNull(ContextCompat.getDrawable(context, R.drawable.ic_livemaths_logo_v6_1796740900823))
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground))
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.ic_launcher_background))
        assertNotNull(ContextCompat.getDrawable(context, R.mipmap.ic_launcher))
        assertNotNull(ContextCompat.getDrawable(context, R.mipmap.ic_launcher_round))
    }

    @Test
    fun `free model catalog classifies free and paid models accurately`() {
        assertTrue(FreeModelCatalog.isFreeModel(AiProviderType.GOOGLE_GEMINI, "gemini-3.5-flash-lite"))
        assertTrue(FreeModelCatalog.isFreeModel(AiProviderType.GOOGLE_GEMINI, "gemini-4-hydrogen"))
        assertFalse(FreeModelCatalog.isFreeModel(AiProviderType.GOOGLE_GEMINI, "deep-research-preview-04-2026"))
        assertFalse(FreeModelCatalog.isFreeModel(AiProviderType.GOOGLE_GEMINI, "gemini-nano-banana-2.1"))
        assertFalse(FreeModelCatalog.isFreeModel(AiProviderType.GOOGLE_GEMINI, "imagen-3.0-generate-002"))

        assertTrue(FreeModelCatalog.isFreeModel(AiProviderType.GROQ, "meta-llama/llama-4-scout-17b-16e-instruct"))
        assertTrue(FreeModelCatalog.isFreeModel(AiProviderType.OPENROUTER, "deepseek/deepseek-r1:free"))
        assertFalse(FreeModelCatalog.isFreeModel(AiProviderType.OPENROUTER, "openai/gpt-4o"))
        assertFalse(FreeModelCatalog.isFreeModel(AiProviderType.OPENAI, "gpt-4o-mini"))
        assertFalse(FreeModelCatalog.isFreeModel(AiProviderType.ANTHROPIC, "claude-3-5-haiku-latest"))
        assertFalse(FreeModelCatalog.isFreeModel(AiProviderType.XAI, "grok-2-vision-1212"))
    }

    @Test
    fun `encrypted settings repository persists multiple keys and custom multi-model pools`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = EncryptedSettingsRepository(context)

        val gemini1 = PairedAiProvider(
            id = "gem-1",
            provider = AiProviderType.GOOGLE_GEMINI,
            apiKey = "AIzaSyTestKeyPrimary1234567890",
            availableModels = listOf("gemini-3.5-flash-lite", "gemini-4-hydrogen"),
            selectedModels = listOf("gemini-3.5-flash-lite", "gemini-4-hydrogen"),
        )
        val gemini2 = PairedAiProvider(
            id = "gem-2",
            provider = AiProviderType.GOOGLE_GEMINI,
            apiKey = "AIzaSyTestKeyBackup0987654321",
            availableModels = listOf("gemini-3.5-flash"),
            selectedModels = emptyList(),
        )
        val groq = PairedAiProvider(
            id = "groq-1",
            provider = AiProviderType.GROQ,
            apiKey = "gsk_test_groq_key_1234567890",
            availableModels = listOf("llama-3.3-70b-versatile"),
            selectedModels = listOf("llama-3.3-70b-versatile"),
        )

        repo1.updateSettings {
            it.copy(
                activeProviderId = gemini1.id,
                pairedProviders = listOf(gemini1, gemini2, groq),
                autoFailoverEnabled = true,
            )
        }

        // Fresh repository instance reads back encrypted/persisted values
        val repo2 = EncryptedSettingsRepository(context)
        val loaded = repo2.settings.value
        assertEquals(3, loaded.pairedProviders.size)
        assertEquals("gem-1", loaded.activeProviderId)

        val reloadedGem1 = loaded.pairedProviders.first { it.id == "gem-1" }
        assertEquals(listOf("gemini-3.5-flash-lite", "gemini-4-hydrogen"), reloadedGem1.effectiveSelectedModels())
        assertEquals("Gemini #1", reloadedGem1.shortBadge(loaded.pairedProviders))

        val reloadedGem2 = loaded.pairedProviders.first { it.id == "gem-2" }
        assertEquals("Gemini #2", reloadedGem2.shortBadge(loaded.pairedProviders))
        assertTrue(reloadedGem2.effectiveSelectedModels().isEmpty())
    }

    @Test
    fun `ai studio viewmodel builds multi-provider target pool and handles custom multi-select`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = EncryptedSettingsRepository(context)
        val gemini = PairedAiProvider(
            id = "gem-a",
            provider = AiProviderType.GOOGLE_GEMINI,
            apiKey = "AIzaSyMockGeminiKey123456789",
            availableModels = listOf("gemini-3.5-flash-lite", "gemini-4-hydrogen"),
        )
        val openAi = PairedAiProvider(
            id = "oai-a",
            provider = AiProviderType.OPENAI,
            apiKey = "sk-proj-MockOpenAiKey123456789",
            availableModels = listOf("gpt-4o-mini", "gpt-4o"),
        )
        val openRouter = PairedAiProvider(
            id = "or-a",
            provider = AiProviderType.OPENROUTER,
            apiKey = "sk-or-v1-MockOpenRouterKey123456",
            availableModels = listOf("deepseek/deepseek-r1:free", "openai/gpt-4o"),
        )
        repo.updateSettings {
            it.copy(
                activeProviderId = gemini.id,
                pairedProviders = listOf(gemini, openAi, openRouter),
                autoFailoverEnabled = false,
            )
        }

        val vm = AiStudioViewModel(context, repo)
        val allTargets = vm.buildAllAvailableTargets(repo.settings.value)
        assertTrue(allTargets.any { it.provider == AiProviderType.GOOGLE_GEMINI && it.isFreeTier })
        assertTrue(allTargets.any { it.provider == AiProviderType.OPENAI && !it.isFreeTier })
        assertTrue(allTargets.any { it.provider == AiProviderType.OPENROUTER && it.isFreeTier })

        // ALL_FREE filters strictly to free-tier models when failover is off
        vm.selectAllFreeModels()
        val freeQueue = vm.resolveActiveExecutionQueue(repo.settings.value, vm.uiState.value)
        assertTrue(freeQueue.isNotEmpty())
        assertTrue(freeQueue.all { it.isFreeTier })

        // Toggle custom multi-model pool across Gemini + OpenAI
        vm.selectAutoAllModels()
        assertEquals(StudioModelPoolMode.AUTO_ALL, vm.uiState.value.modelPoolMode)

        val gemTarget = allTargets.first { it.provider == AiProviderType.GOOGLE_GEMINI }
        val oaiTarget = allTargets.first { it.provider == AiProviderType.OPENAI }
        vm.toggleStudioModelTarget(gemTarget.uniqueId)
        vm.toggleStudioModelTarget(oaiTarget.uniqueId)

        assertEquals(StudioModelPoolMode.CUSTOM_MULTI, vm.uiState.value.modelPoolMode)
        val customQueue = vm.resolveActiveExecutionQueue(repo.settings.value, vm.uiState.value)
        assertEquals(listOf(gemTarget.uniqueId, oaiTarget.uniqueId), customQueue.map { it.uniqueId })

        // Unselecting all custom targets returns to AUTO_ALL cleanly
        vm.toggleStudioModelTarget(gemTarget.uniqueId)
        vm.toggleStudioModelTarget(oaiTarget.uniqueId)
        assertEquals(StudioModelPoolMode.AUTO_ALL, vm.uiState.value.modelPoolMode)
    }

    @Test
    fun `vector diagram renderer renders rich multi-shape diagram and rejects malformed input`() {
        val sampleJson = """
            ```json
            {
              "title": "Unit Circle Trigonometry",
              "subtitle": "sin²(θ) + cos²(θ) = 1",
              "caption": "Annotated unit circle with right triangle and angle arc.",
              "bg_top": "#F8FAFC",
              "bg_bottom": "#EEF2FF",
              "show_grid": true,
              "shapes": [
                {"type": "rounded_rect", "x": 80, "y": 150, "w": 240, "h": 90, "fill": "#DBEAFE", "stroke": "#2563EB", "label": "Radius = 1"},
                {"type": "circle", "cx": 600, "cy": 480, "r": 200, "fill": "#EFF6FF", "stroke": "#1D4ED8", "stroke_width": 4},
                {"type": "ellipse", "cx": 600, "cy": 480, "rx": 240, "ry": 70, "fill": "none", "stroke": "#6366F1", "dashed": true},
                {"type": "line", "x1": 340, "y1": 480, "x2": 860, "y2": 480, "stroke": "#334155"},
                {"type": "arrow", "x1": 600, "y1": 480, "x2": 740, "y2": 340, "stroke": "#0F766E", "stroke_width": 4},
                {"type": "polygon", "points": [[600,480],[740,480],[740,340]], "fill": "#FEF3C7", "stroke": "#D97706"},
                {"type": "curve", "points": [[120,760],[300,660],[500,740],[700,640]], "stroke": "#DC2626", "stroke_width": 4},
                {"type": "arc", "cx": 600, "cy": 480, "r": 55, "start_angle": -45, "sweep_angle": 45, "stroke": "#7C3AED"},
                {"type": "text", "x": 775, "y": 335, "text": "(cos θ, sin θ)", "size": 24, "color": "#0F172A", "bold": true}
              ]
            }
            ```
        """.trimIndent()

        val output = VectorDiagramRenderer.renderFromAiText(sampleJson, "Unit Circle")
        assertNotNull(output)
        assertEquals(1200, output!!.bitmap.width)
        assertEquals(900, output.bitmap.height)
        assertEquals("Annotated unit circle with right triangle and angle arc.", output.caption)
        output.bitmap.recycle()

        // Malformed or empty shapes JSON returns null cleanly
        assertNull(VectorDiagramRenderer.renderFromAiText("Not JSON at all", "Fallback"))
        assertNull(VectorDiagramRenderer.renderFromAiText("""{"title":"Empty","shapes":[]}""", "Fallback"))
    }

    @Test
    fun `ai studio screen UI switches tabs, model pools, and free engines cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = EncryptedSettingsRepository(context)
        repo.updateSettings {
            it.copy(
                activeProviderId = "gem-ui",
                pairedProviders = listOf(
                    PairedAiProvider(
                        id = "gem-ui",
                        provider = AiProviderType.GOOGLE_GEMINI,
                        apiKey = "AIzaSyUiTestKey1234567890123",
                        availableModels = listOf("gemini-3.5-flash-lite", "gemini-4-hydrogen"),
                    ),
                    PairedAiProvider(
                        id = "groq-ui",
                        provider = AiProviderType.GROQ,
                        apiKey = "gsk_ui_test_key_1234567890",
                        availableModels = listOf("llama-3.3-70b-versatile"),
                    ),
                ),
            )
        }
        val vm = AiStudioViewModel(context, repo)

        composeTestRule.setContent {
            LiveMathsNoteTheme {
                AiStudioScreen(
                    viewModel = vm,
                    currentNotePage = null,
                    customFonts = emptyList(),
                    onBack = {},
                    onOpenSettings = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        // Multi-Model Pool Bar and Free Preset chips visible
        composeTestRule.onNodeWithTag("studio_multi_model_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_preset_all_free").assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_preset_auto_all").assertIsDisplayed()

        composeTestRule.onNodeWithTag("studio_preset_auto_all").performClick()
        composeTestRule.waitForIdle()
        assertEquals(StudioModelPoolMode.AUTO_ALL, vm.uiState.value.modelPoolMode)

        composeTestRule.onNodeWithTag("studio_preset_all_free").performClick()
        composeTestRule.waitForIdle()
        assertEquals(StudioModelPoolMode.ALL_FREE, vm.uiState.value.modelPoolMode)

        // Switch to Image Studio tab and select Free AI Vector Studio
        composeTestRule.onNodeWithTag("ai_studio_tab_image").performClick()
        composeTestRule.waitForIdle()
        assertEquals(AiStudioTab.IMAGE, vm.uiState.value.activeTab)
        composeTestRule.onNodeWithTag("image_engine_free_vector_diagram").performClick()
        composeTestRule.waitForIdle()
        assertEquals(StudioImageEngine.FREE_VECTOR_DIAGRAM, vm.uiState.value.selectedImageEngine)

        // Switch to Deep Research tab and select Free Web-Grounded Research
        composeTestRule.onNodeWithTag("ai_studio_tab_research").performClick()
        composeTestRule.waitForIdle()
        assertEquals(AiStudioTab.RESEARCH, vm.uiState.value.activeTab)
        composeTestRule.onNodeWithTag("research_engine_free_google_search").performClick()
        composeTestRule.waitForIdle()
        assertEquals(StudioResearchEngine.FREE_GOOGLE_SEARCH, vm.uiState.value.selectedResearchEngine)
    }

    @Test
    fun `settings dialog renders multi-model chips and handles all-free selection`() {
        val paired = PairedAiProvider(
            id = "gem-settings",
            provider = AiProviderType.GOOGLE_GEMINI,
            apiKey = "AIzaSySettingsDialogTestKey999",
            availableModels = listOf("gemini-3.5-flash-lite", "gemini-4-hydrogen"),
        )
        var allFreeProviderClicked: String? = null

        composeTestRule.setContent {
            LiveMathsNoteTheme {
                SettingsDialog(
                    settings = AppSettings(
                        activeProviderId = paired.id,
                        pairedProviders = listOf(paired),
                    ),
                    currentPaperStyle = PaperStyle.GRID,
                    connectionTestState = ConnectionTestUiState.Idle,
                    onDismiss = {},
                    onSaveSettings = {},
                    onSelectPaperStyle = {},
                    onAutoPairKey = { _, _ -> },
                    onSelectActiveProvider = {},
                    onSelectModelForProvider = { _, _ -> },
                    onSelectAllFreeForProvider = { allFreeProviderClicked = it },
                    onScanModelsForProvider = {},
                    onRemovePairedProvider = {},
                    onResetConnectionTest = {},
                    onOpenFontStudio = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("api_key_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("provider_card_gem-settings").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("model_chip_auto_gem-settings").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("model_chip_all_free_gem-settings").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals("gem-settings", allFreeProviderClicked)
    }
}
