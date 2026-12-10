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
import com.example.ai.MathSolverContract
import com.example.ai.MathSolverEngine
import com.example.ai.ModelScanResult
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.data.local.AppDatabase
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.graphing.EquationParseResult
import com.example.graphing.GraphViewport
import com.example.graphing.GraphViewportMath
import com.example.graphing.MathExpressionEvaluator
import com.example.graphing.ParsedPlotEquation
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.GeminiModelOption
import com.example.model.Point
import com.example.model.Stroke
import com.example.model.computeBounds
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
import kotlin.math.PI
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class GraphingOverlayRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `math expression evaluator handles explicit, vertical, implicit, unicode, latex, and asymptotes`() {
        // Explicit quadratic with implicit multiplication
        val quad = (MathExpressionEvaluator.parseEquation("y = 2x^2 - 3x + 1") as EquationParseResult.Success)
            .equation as ParsedPlotEquation.ExplicitY
        assertEquals(6.0, MathExpressionEvaluator.evaluateExplicitY(quad, -1.0)!!, 1e-6)
        assertEquals(1.0, MathExpressionEvaluator.evaluateExplicitY(quad, 0.0)!!, 1e-6)
        assertEquals(3.0, MathExpressionEvaluator.evaluateExplicitY(quad, 2.0)!!, 1e-6)

        // f(x) prefix + trig
        val sine = (MathExpressionEvaluator.parseEquation("f(x) = sin(x)") as EquationParseResult.Success)
            .equation as ParsedPlotEquation.ExplicitY
        assertEquals(1.0, MathExpressionEvaluator.evaluateExplicitY(sine, PI / 2.0)!!, 1e-6)

        // Unicode superscript, square root, abs bars, LaTeX fraction
        val unicodeSq = (MathExpressionEvaluator.parseEquation("y = x² + √(x) - |x - 2|") as EquationParseResult.Success)
            .equation as ParsedPlotEquation.ExplicitY
        assertEquals(16.0 + 2.0 - 2.0, MathExpressionEvaluator.evaluateExplicitY(unicodeSq, 4.0)!!, 1e-6)

        val latexFrac = (MathExpressionEvaluator.parseEquation("y = \\frac{1}{2}x + 3") as EquationParseResult.Success)
            .equation as ParsedPlotEquation.ExplicitY
        assertEquals(5.0, MathExpressionEvaluator.evaluateExplicitY(latexFrac, 4.0)!!, 1e-6)

        // Vertical line
        val vert = (MathExpressionEvaluator.parseEquation("x = 2.5") as EquationParseResult.Success)
            .equation as ParsedPlotEquation.VerticalX
        assertEquals(2.5, MathExpressionEvaluator.evaluateNode(vert.expr), 1e-6)

        // Implicit circle F(x, y) = x^2 + y^2 - 9
        val circle = (MathExpressionEvaluator.parseEquation("x^2 + y^2 = 9") as EquationParseResult.Success)
            .equation as ParsedPlotEquation.ImplicitCurve
        assertEquals(0.0, MathExpressionEvaluator.evaluateNode(circle.diffExpr, x = 3.0, y = 0.0), 1e-6)
        assertEquals(0.0, MathExpressionEvaluator.evaluateNode(circle.diffExpr, x = 0.0, y = -3.0), 1e-6)
        assertEquals(16.0, MathExpressionEvaluator.evaluateNode(circle.diffExpr, x = 5.0, y = 0.0), 1e-6)

        // Free parameter extraction & evaluation
        val paramWave = (MathExpressionEvaluator.parseEquation("y = a*sin(k*x) + b") as EquationParseResult.Success)
            .equation as ParsedPlotEquation.ExplicitY
        assertEquals(setOf("a", "k", "b"), paramWave.parameters)
        val evaluated = MathExpressionEvaluator.evaluateExplicitY(
            paramWave,
            x = PI / 2.0,
            params = mapOf("a" to 3.0, "k" to 1.0, "b" to -1.5),
        )!!
        assertEquals(1.5, evaluated, 1e-6)

        // Asymptote check: tan(pi / 2) is undefined (null)
        val tanEq = (MathExpressionEvaluator.parseEquation("y = tan(x)") as EquationParseResult.Success)
            .equation as ParsedPlotEquation.ExplicitY
        assertNull(MathExpressionEvaluator.evaluateExplicitY(tanEq, PI / 2.0))

        // Invalid expressions rejected cleanly
        assertTrue(MathExpressionEvaluator.parseEquation("") is EquationParseResult.Error)
        assertTrue(MathExpressionEvaluator.parseEquation("y = 2 + * 3") is EquationParseResult.Error)
    }

    @Test
    fun `key point finder locates roots, y-intercept, and local minimum`() {
        val eq = (MathExpressionEvaluator.parseEquation("y = x^2 - 4") as EquationParseResult.Success)
            .equation as ParsedPlotEquation.ExplicitY
        val keyPoints = MathExpressionEvaluator.findKeyPointsInRange(eq, -5.0, 5.0)
        assertTrue(keyPoints.any { it.label == "y-int" && abs(it.x) < 1e-4 && abs(it.y + 4.0) < 1e-4 })
        val roots = keyPoints.filter { it.label == "root" }.map { it.x }.sorted()
        assertEquals(2, roots.size)
        assertEquals(-2.0, roots[0], 0.02)
        assertEquals(2.0, roots[1], 0.02)
        assertTrue(keyPoints.any { it.label == "min" && abs(it.x) < 0.1 && abs(it.y + 4.0) < 0.05 })
    }

    @Test
    fun `graph viewport math preserves world-screen round-trip, pivot zoom, 1-2-5 ticks, and implicit circle contours`() {
        val vp = GraphViewport(centerX = 1.5, centerY = -2.0, spanX = 16.0)
        val width = 800f
        val height = 600f
        val bounds = GraphViewportMath.computeVisibleBounds(vp, width, height)

        val screen = GraphViewportMath.worldToScreen(2.25, -1.5, bounds, width, height)
        val (wx, wy) = GraphViewportMath.screenToWorld(screen.x, screen.y, bounds, width, height)
        assertEquals(2.25, wx, 1e-3)
        assertEquals(-1.5, wy, 1e-3)

        // Zooming around an off-center pivot preserves that exact world coordinate under the pivot
        val pivotX = 580f
        val pivotY = 190f
        val (worldBeforeX, worldBeforeY) = GraphViewportMath.screenToWorld(pivotX, pivotY, bounds, width, height)
        val zoomedVp = GraphViewportMath.zoomViewportAroundScreenPoint(vp, 2.0, pivotX, pivotY, width, height)
        assertEquals(8.0, zoomedVp.spanX, 1e-4)
        val zoomedBounds = GraphViewportMath.computeVisibleBounds(zoomedVp, width, height)
        val (worldAfterX, worldAfterY) = GraphViewportMath.screenToWorld(pivotX, pivotY, zoomedBounds, width, height)
        assertEquals(worldBeforeX, worldAfterX, 1e-3)
        assertEquals(worldBeforeY, worldAfterY, 1e-3)

        // Pan shifts viewport opposite screen drag delta
        val panned = GraphViewportMath.panViewportByScreenDelta(vp, dxPx = 80f, dyPx = 0f, width, height)
        assertTrue(panned.centerX < vp.centerX)

        // 1-2-5 grid step verification
        val step = GraphViewportMath.computeNiceGridStep(worldSpan = 16.0, pixelSpan = 800f)
        assertTrue(step in setOf(1.0, 2.0, 5.0))

        // Marching squares produces segments on x^2 + y^2 = 9
        val circle = (MathExpressionEvaluator.parseEquation("x^2 + y^2 = 9") as EquationParseResult.Success)
            .equation as ParsedPlotEquation.ImplicitCurve
        val defaultBounds = GraphViewportMath.computeVisibleBounds(GraphViewport(), width, height)
        val segments = GraphViewportMath.sampleImplicitSegments(
            equation = circle,
            params = emptyMap(),
            bounds = defaultBounds,
            canvasWidthPx = width,
            canvasHeightPx = height,
        )
        assertTrue("Expected non-empty marching squares segments for circle", segments.size > 40)
    }

    @Test
    fun `math solver contract parses multi-equation graph JSON with fences and latex cleanup`() {
        val raw = """
            ```json
            {
              "readable": true,
              "equations": ["y = a*sin(x)", "${'$'}x^2 + y^2 = 9${'$'}"]
            }
            ```
        """.trimIndent()
        val parsed = MathSolverContract.parseGraphEquationsJson(raw, latencyMs = 145L, providerName = "Gemini")
        assertTrue(parsed is GraphEquationsOcrResult.Success)
        val success = parsed as GraphEquationsOcrResult.Success
        assertEquals(listOf("y = a*sin(x)", "x^2 + y^2 = 9"), success.equations)
        assertEquals(145L, success.latencyMs)

        val unreadable = MathSolverContract.parseGraphEquationsJson("""{"readable": false, "equations": []}""")
        assertTrue(unreadable is GraphEquationsOcrResult.Error)
    }

    @Test
    fun `canvas viewmodel recognizes handwritten graph ink and lasso selection into plotted curves and sliders`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val noteRepo = NoteRepository(db.noteDao())
        val settingsRepo = EncryptedSettingsRepository(context)
        val fontRepo = CustomHandwritingFontRepository(context)

        val fakeSolver = object : MathSolverEngine {
            override suspend fun solve(bitmap: Bitmap, model: GeminiModelOption, settings: AppSettings, highAccuracy: Boolean) =
                MathSolveResult.Error("Not used")
            override suspend fun transcribeHandwriting(bitmap: Bitmap, settings: AppSettings) =
                HandwritingOcrResult.Error("Not used")
            override suspend fun extractGraphEquations(bitmap: Bitmap, settings: AppSettings): GraphEquationsOcrResult =
                GraphEquationsOcrResult.Success(
                    equations = listOf("y = a*sin(x)", "x^2 + y^2 = 4"),
                    latencyMs = 95L,
                    providerName = "Gemini",
                )
            override suspend fun autoDetectAndPairKey(apiKey: String, preferredProvider: AiProviderType?) =
                AutoPairResult.Error("Not used")
            override suspend fun discoverResponsiveModels(provider: AiProviderType, apiKey: String) =
                ModelScanResult.Error("Not used")
        }

        try {
            val vm = CanvasViewModel(context, noteRepo, settingsRepo, fontRepo, fakeSolver)
            val loadDeadline = System.currentTimeMillis() + 5000L
            while (!vm.uiState.value.isLoaded && System.currentTimeMillis() < loadDeadline) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                Thread.sleep(20L)
            }
            assertTrue(vm.uiState.value.isLoaded)

            // 1. Direct handwriting pad strokes -> recognizeHandwrittenGraphNow
            val padStrokes = listOf(makeStroke("p1", listOf(10f to 40f, 90f to 40f)))
            vm.openGraphOverlay()
            vm.recognizeHandwrittenGraphNow(padStrokes)

            val recognizeDeadline = System.currentTimeMillis() + 5000L
            while ((vm.uiState.value.graphing.isRecognizingHandwriting || vm.uiState.value.graphing.equations.none { it.fromHandwriting }) &&
                System.currentTimeMillis() < recognizeDeadline
            ) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                Thread.sleep(20L)
            }

            val graphState = vm.uiState.value.graphing
            assertFalse(graphState.isRecognizingHandwriting)
            assertTrue(graphState.equations.any { it.expressionText == "y = a*sin(x)" })
            assertTrue(graphState.equations.any { it.expressionText == "x^2 + y^2 = 4" })
            assertTrue("Parameter 'a' slider should auto-populate", "a" in graphState.parameters)

            // 2. Lasso plot from canvas page -> clears lasso selection and plots recognized curves
            vm.closeGraphOverlay()
            vm.onStrokeCompleted(listOf(Point(100f, 100f, 1L), Point(200f, 100f, 2L)), density = 2f, zoom = 1f)
            vm.completeLassoPolygon(
                listOf(
                    android.graphics.PointF(80f, 80f),
                    android.graphics.PointF(220f, 80f),
                    android.graphics.PointF(220f, 120f),
                    android.graphics.PointF(80f, 120f),
                ),
            )
            assertTrue(vm.uiState.value.hasLassoSelection)
            vm.plotFromCanvasPage(lassoOnly = true)
            assertFalse("Lasso selection should clear after plotting to graph", vm.uiState.value.hasLassoSelection)
            assertTrue(vm.uiState.value.graphing.isOpen)
        } finally {
            db.close()
        }
    }

    @Test
    fun `canvas screen opens 2d graphing overlay from toolbar, runs presets, toggles trace, and closes cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val noteRepo = NoteRepository(db.noteDao())
        val settingsRepo = EncryptedSettingsRepository(context)
        val fontRepo = CustomHandwritingFontRepository(context)
        val fakeSolver = object : MathSolverEngine {
            override suspend fun solve(bitmap: Bitmap, model: GeminiModelOption, settings: AppSettings, highAccuracy: Boolean) =
                MathSolveResult.Error("Offline")
            override suspend fun transcribeHandwriting(bitmap: Bitmap, settings: AppSettings) =
                HandwritingOcrResult.Error("Offline")
            override suspend fun autoDetectAndPairKey(apiKey: String, preferredProvider: AiProviderType?) =
                AutoPairResult.Error("Offline")
            override suspend fun discoverResponsiveModels(provider: AiProviderType, apiKey: String) =
                ModelScanResult.Error("Offline")
        }
        val vm = CanvasViewModel(context, noteRepo, settingsRepo, fontRepo, fakeSolver)

        try {
            composeTestRule.setContent {
                LiveMathsNoteTheme {
                    Box(modifier = androidx.compose.ui.Modifier.size(width = 380.dp, height = 760.dp)) {
                        CanvasScreen(
                            viewModel = vm,
                            onOpenLibrary = {},
                            onOpenAiStudio = {},
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            // Open graphing overlay via toolbar dock button
            composeTestRule.onNodeWithTag("graph_calculator_button").performScrollTo().performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("graphing_calculator_overlay").assertIsDisplayed()
            composeTestRule.onNodeWithTag("graph_plot_canvas").assertIsDisplayed()

            // Switch to Equations tab & apply presets
            composeTestRule.onNodeWithTag("graph_equations_tab").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("graph_preset_circle").performScrollTo().performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("graph_preset_wave_param").performScrollTo().performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("graph_param_slider_a").performScrollTo().assertIsDisplayed()

            // Toggle trace mode and verify readout badge appears
            composeTestRule.onNodeWithTag("graph_trace_toggle_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("graph_trace_readout").assertIsDisplayed()

            // Close overlay cleanly
            composeTestRule.onNodeWithTag("graph_close_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("graphing_calculator_overlay").assertDoesNotExist()
        } finally {
            db.close()
        }
    }

    private fun makeStroke(id: String, coords: List<Pair<Float, Float>>): Stroke {
        val pts = coords.mapIndexed { idx, (x, y) -> Point(x, y, idx * 16L) }
        return Stroke(
            id = id,
            points = pts,
            color = 0xFF1A1D23.toInt(),
            width = 6f,
            bounds = computeBounds(pts),
        )
    }
}
