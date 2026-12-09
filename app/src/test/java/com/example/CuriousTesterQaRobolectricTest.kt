package com.example

import android.content.Context
import android.graphics.PointF
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.room.Room
import com.example.ai.AiProviderDetector
import com.example.ai.AutoPairResult
import com.example.ai.HandwritingOcrResult
import com.example.ai.MathSolveResult
import com.example.ai.MathSolverContract
import com.example.ai.MathSolverEngine
import com.example.ai.ModelScanResult
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.data.local.AppDatabase
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.export.NotePdfExporter
import com.example.export.PdfExportOptions
import com.example.math.ContextBitmapRenderer
import com.example.math.EqualsSignDetector
import com.example.math.StrokeClusterer
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CalligraphyItem
import com.example.model.DrawingTool
import com.example.model.EraserMode
import com.example.model.GeminiModelOption
import com.example.model.MathRegion
import com.example.model.NoteDocument
import com.example.model.NotePageData
import com.example.model.PaperStyle
import com.example.model.Point
import com.example.model.SolveState
import com.example.model.Stroke
import com.example.model.computeBounds
import com.example.ui.canvas.CanvasBottomBar
import com.example.ui.canvas.CanvasScreen
import com.example.ui.canvas.PageViewportLayout
import com.example.ui.canvas.ViewportTransformMath
import com.example.ui.theme.LiveMathsNoteTheme
import com.example.ui.viewmodel.CanvasViewModel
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
import org.robolectric.annotation.Config
import java.io.File

/**
 * Curious & Adversarial QA Test Suite: probes zoom/pan edge cases, vertical math writing,
 * false-positive rejection, partial eraser splitting, lasso multi-entity drags, API key
 * sanitization, noisy LLM JSON parsing, vector PDF export, and narrow phone Compose layouts.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CuriousTesterQaRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `viewport zoom and pan clamps bounds, locks pinch focus, and round-trips coordinates`() {
        // 1. Extreme zoom & NaN guards
        assertEquals(ViewportTransformMath.MIN_ZOOM, ViewportTransformMath.clampZoom(0.05f), 0.001f)
        assertEquals(ViewportTransformMath.MAX_ZOOM, ViewportTransformMath.clampZoom(99f), 0.001f)
        assertEquals(ViewportTransformMath.DEFAULT_ZOOM, ViewportTransformMath.clampZoom(Float.NaN), 0.001f)
        assertEquals(ViewportTransformMath.DEFAULT_ZOOM, ViewportTransformMath.clampZoom(Float.POSITIVE_INFINITY), 0.001f)

        val safePan = ViewportTransformMath.clampPan(Offset(50000f, -50000f))
        assertEquals(ViewportTransformMath.MAX_PAN_EXTENT_PX, safePan.x, 0.01f)
        assertEquals(-ViewportTransformMath.MAX_PAN_EXTENT_PX, safePan.y, 0.01f)

        // 2. Round-trip invariant across zoom + pan combinations
        val testScales = listOf(0.45f, 0.8f, 1.0f, 1.75f, 4.0f)
        val testPans = listOf(Offset.Zero, Offset(-240f, 510f), Offset(820f, -110f))
        for (z in testScales) {
            for (p in testPans) {
                val screenPt = Offset(317.5f, 642.25f)
                val canvasPt = ViewportTransformMath.screenToCanvas(screenPt.x, screenPt.y, z, p)
                val backToScreen = ViewportTransformMath.canvasToScreen(canvasPt.x, canvasPt.y, z, p)
                assertEquals(screenPt.x, backToScreen.x, 0.05f)
                assertEquals(screenPt.y, backToScreen.y, 0.05f)
            }
        }

        // 3. Pinch focus lock: zooming in 1.5x AND shifting fingers preserves world point under focus
        val prevFocus = Offset(200f, 350f)
        val worldAtPrevFocus = ViewportTransformMath.screenToCanvas(prevFocus.x, prevFocus.y, 1.0f, Offset.Zero)
        val currFocus = Offset(240f, 320f)
        val (pinchZoom, pinchPan) = ViewportTransformMath.applyPinchGesture(
            currentZoom = 1.0f,
            currentPan = Offset.Zero,
            prevFocus = prevFocus,
            currentFocus = currFocus,
            prevSpan = 120f,
            currentSpan = 180f,
        )
        assertEquals(1.5f, pinchZoom, 0.01f)
        val worldAfterPinch = ViewportTransformMath.screenToCanvas(currFocus.x, currFocus.y, pinchZoom, pinchPan)
        assertEquals(worldAtPrevFocus.x, worldAfterPinch.x, 0.1f)
        assertEquals(worldAtPrevFocus.y, worldAfterPinch.y, 0.1f)

        // 4. Zero / sub-pixel prevSpan pinch must not divide by zero or produce NaN
        val (zeroSpanZoom, zeroSpanPan) = ViewportTransformMath.applyPinchGesture(
            currentZoom = 1.5f,
            currentPan = Offset(20f, -15f),
            prevFocus = Offset(100f, 100f),
            currentFocus = Offset(115f, 105f),
            prevSpan = 0f,
            currentSpan = 80f,
        )
        assertFalse(zeroSpanZoom.isNaN())
        assertFalse(zeroSpanPan.x.isNaN())

        // 5. Center-pivoted step zoom in -> step zoom out snaps back to 1.00 cleanly
        val pivot = Offset(540f, 1100f)
        val (zoomedIn, panIn) = ViewportTransformMath.stepZoomAroundPoint(1.0f, Offset.Zero, 1.25f, pivot)
        assertEquals(1.25f, zoomedIn, 0.001f)
        val (zoomedBack, panBack) = ViewportTransformMath.stepZoomAroundPoint(zoomedIn, panIn, 0.8f, pivot)
        assertEquals(1.0f, zoomedBack, 0.001f)
        assertEquals(0f, panBack.x, 0.5f)
        assertEquals(0f, panBack.y, 0.5f)
    }

    @Test
    fun `page viewport layout wraps primary screen edges and respects zoomed-out extended tiles`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val phoneW = 1080f
        val phoneH = 2100f
        val density = 2.75f

        // Edge case 1: Answer near right phone edge wraps below equation instead of clipping offscreen
        val nearRightEdge = MathRegion(
            id = "r_edge",
            equalsStrokeIds = "e1" to "e2",
            anchorPoint = PointF(990f, 400f),
            lineHeight = 70f,
            state = SolveState.PREVIEW,
            answerText = "123456.789",
        )
        val edgeLayout = PageViewportLayout.computeMathRegionLayout(
            context = context,
            region = nearRightEdge,
            mathFontId = BuiltinCalligraphyFont.CAVEAT.id,
            customFonts = emptyList(),
            pageWidthPx = phoneW,
            pageHeightPx = phoneH,
            density = density,
        )
        assertTrue(edgeLayout.answerBounds.right <= phoneW)
        assertTrue(edgeLayout.anchorY > 400f)

        // Edge case 2: Panned / zoomed-out region far right stays anchored right next to '=' in tile (1, 1)
        val pannedRegion = MathRegion(
            id = "r_pan",
            equalsStrokeIds = "e3" to "e4",
            anchorPoint = PointF(1450f, 2500f),
            lineHeight = 68f,
            state = SolveState.PREVIEW,
            answerText = "42",
        )
        val pannedLayout = PageViewportLayout.computeMathRegionLayout(
            context = context,
            region = pannedRegion,
            mathFontId = BuiltinCalligraphyFont.CAVEAT.id,
            customFonts = emptyList(),
            pageWidthPx = phoneW,
            pageHeightPx = phoneH,
            density = density,
        )
        assertTrue(pannedLayout.anchorX >= 1440f)
        assertTrue(pannedLayout.anchorY >= 2450f)
    }

    @Test
    fun `vertical stacked column math above horizontal equals is detected, clustered, and rendered cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val density = 2f

        // Multi-row vertical column addition (4 rows + horizontal '====' below)
        val r1 = makeStroke("r1_12", listOf(140f to 100f, 190f to 145f))
        val r2 = makeStroke("r2_34", listOf(140f to 170f, 190f to 215f))
        val r3 = makeStroke("r3_56", listOf(140f to 240f, 190f to 285f))
        val plus = makeStroke("r4_plus", listOf(105f to 310f, 130f to 340f))
        val r4 = makeStroke("r4_78", listOf(140f to 310f, 190f to 355f))
        val bar1 = makeStroke("eq_top", listOf(95f to 380f, 210f to 382f))
        val bar2 = makeStroke("eq_bot", listOf(95f to 402f, 210f to 404f))
        val strokes = listOf(r1, r2, r3, plus, r4, bar1, bar2)

        val detected = EqualsSignDetector.detect(strokes, density)
        assertNotNull(detected)
        assertFalse(detected!!.isVerticalOrientation)
        assertEquals("eq_top" to "eq_bot", detected.equalsStrokeIds)

        val cluster = StrokeClusterer.clusterEquation(
            equalsStrokeIds = detected.equalsStrokeIds,
            lineHeight = detected.estimatedLineHeight,
            allStrokes = strokes,
            density = density,
        )
        // Must capture all 4 stacked rows + '+' + both '=' bars, and anchor answer below '===='
        assertTrue(cluster.clusteredStrokeIds.containsAll(strokes.map { it.id }))
        assertTrue(cluster.anchorPoint.y > bar2.bounds.bottom)

        val bmp = ContextBitmapRenderer.renderContextBitmap(
            context = context,
            allStrokes = strokes,
            acceptedRegions = emptyList(),
            equalsStrokeIds = detected.equalsStrokeIds,
            clusterBounds = cluster.clusterBounds,
            lineHeight = detected.estimatedLineHeight,
        )
        assertNotNull(bmp)
        assertTrue(bmp!!.width >= 96 && bmp.height >= 96)
        bmp.recycle()
    }

    @Test
    fun `90-degree top-to-bottom vertical expression ending with vertical bars triggers while rejecting digit 11`() {
        val density = 2f

        // Real 90-degree vertical expression top-to-bottom: '2' above '+' above '3' above '||' (vertical bars)
        val n2 = makeStroke("v_2", listOf(190f to 80f, 230f to 85f, 190f to 135f, 235f to 135f))
        val plus = makeStroke("v_plus", listOf(212f to 160f, 212f to 205f))
        val n3 = makeStroke("v_3", listOf(192f to 230f, 232f to 255f, 192f to 285f))
        // Deliberately give opposing slight near-vertical angles (+88.5 deg and -88.5 deg) to test wraparound!
        val vBarLeft = makeStroke("v_eq1", listOf(198f to 315f, 200f to 365f))
        val vBarRight = makeStroke("v_eq2", listOf(224f to 315f, 222f to 365f))
        val verticalEqStrokes = listOf(n2, plus, n3, vBarLeft, vBarRight)

        val detectedVertical = EqualsSignDetector.detect(verticalEqStrokes, density)
        assertNotNull("Expected 90-degree vertical '||' equals to be detected", detectedVertical)
        assertTrue(detectedVertical!!.isVerticalOrientation)
        assertEquals("v_eq1" to "v_eq2", detectedVertical.equalsStrokeIds)

        val verticalCluster = StrokeClusterer.clusterEquation(
            equalsStrokeIds = detectedVertical.equalsStrokeIds,
            lineHeight = detectedVertical.estimatedLineHeight,
            allStrokes = verticalEqStrokes,
            density = density,
        )
        assertTrue(verticalCluster.clusteredStrokeIds.containsAll(verticalEqStrokes.map { it.id }))
        assertTrue(verticalCluster.anchorPoint.y > vBarRight.bounds.bottom)

        // Sibling unrelated column 450px to the right must not contaminate the left column cluster
        val farSibling = makeStroke("far_sib", listOf(680f to 100f, 720f to 140f))
        val isolatedCluster = StrokeClusterer.clusterEquation(
            equalsStrokeIds = detectedVertical.equalsStrokeIds,
            lineHeight = detectedVertical.estimatedLineHeight,
            allStrokes = verticalEqStrokes + farSibling,
            density = density,
        )
        assertFalse("Unrelated side column must not bleed into vertical stack", "far_sib" in isolatedCluster.clusteredStrokeIds)

        // Adversarial Case A: Horizontal '11 + 5' must NEVER detect '11' as a vertical '='
        val one1 = makeStroke("d1_a", listOf(100f to 100f, 101f to 155f))
        val one2 = makeStroke("d1_b", listOf(124f to 100f, 125f to 155f))
        val hPlus = makeStroke("h_plus", listOf(155f to 125f, 195f to 125f))
        val five = makeStroke("h_5", listOf(215f to 100f, 245f to 150f))
        assertNull(
            "Horizontal '11 + 5' must not trigger vertical '=' false positive",
            EqualsSignDetector.detect(listOf(one1, one2, hPlus, five), density),
        )

        // Adversarial Case B: Writing '11' directly beneath an unrelated wide horizontal equation row '2 + 3 ='
        val h2 = makeStroke("row1_2", listOf(40f to 80f, 80f to 130f))
        val hAdd = makeStroke("row1_add", listOf(100f to 105f, 140f to 105f))
        val h3 = makeStroke("row1_3", listOf(160f to 80f, 195f to 130f))
        val row1Eq1 = makeStroke("row1_eq1", listOf(225f to 96f, 270f to 97f))
        val row1Eq2 = makeStroke("row1_eq2", listOf(225f to 116f, 270f to 117f))
        val below1a = makeStroke("below_1a", listOf(120f to 180f, 121f to 235f))
        val below1b = makeStroke("below_1b", listOf(142f to 180f, 143f to 235f))
        val detectedOn11 = EqualsSignDetector.detect(
            allStrokes = listOf(h2, hAdd, h3, row1Eq1, row1Eq2, below1a, below1b),
            density = density,
            usedEqualsStrokeIds = setOf("row1_eq1", "row1_eq2"),
        )
        assertNull("Writing '11' under an existing horizontal row must not false-trigger '='", detectedOn11)
    }

    @Test
    fun `partial eraser splits stroke cleanly and lasso moves strokes, regions, and calligraphy together`() {
        // Multi-point stroke from x=0 to x=200
        val pts = (0..10).map { i -> Point(i * 20f, 100f, i * 10L) }
        val longStroke = Stroke(
            id = "long_stroke",
            points = pts,
            color = 0xFF000000.toInt(),
            width = 6f,
            bounds = computeBounds(pts),
        )

        // Missing completely returns null (no mutation)
        assertNull(StrokeClusterer.eraseStrokePartially(100f, 400f, longStroke, radiusPx = 20f))

        // Erasing middle at x=100, y=100 splits into left & right fragments
        val split = StrokeClusterer.eraseStrokePartially(100f, 100f, longStroke, radiusPx = 22f)
        assertNotNull(split)
        assertEquals(2, split!!.size)
        assertTrue(split[0].bounds.right < 95f)
        assertTrue(split[1].bounds.left > 105f)

        // Lasso polygon selects stroke, math region, and calligraphy item
        val reg = MathRegion(
            id = "reg1",
            equalsStrokeIds = "e1" to "e2",
            anchorPoint = PointF(150f, 180f),
            lineHeight = 60f,
            state = SolveState.ACCEPTED,
            answerText = "42",
        )
        val cal = CalligraphyItem(
            id = "cal1",
            text = "Hello",
            anchorPoint = PointF(140f, 240f),
            fontSizePx = 56f,
            colorArgb = 0xFF000000.toInt(),
            fontId = BuiltinCalligraphyFont.CAVEAT.id,
            bounds = android.graphics.RectF(140f, 210f, 250f, 270f),
        )
        val poly = listOf(
            PointF(0f, 50f),
            PointF(300f, 50f),
            PointF(300f, 300f),
            PointF(0f, 300f),
        )
        assertEquals(setOf("long_stroke"), StrokeClusterer.selectStrokesInPolygon(poly, listOf(longStroke)))
        assertEquals(setOf("reg1"), StrokeClusterer.selectRegionsInPolygon(poly, listOf(reg)))
        assertEquals(setOf("cal1"), StrokeClusterer.selectCalligraphyInPolygon(poly, listOf(cal)))

        val movedReg = reg.translated(30f, -15f)
        assertEquals(180f, movedReg.anchorPoint.x, 0.01f)
        assertEquals(165f, movedReg.anchorPoint.y, 0.01f)
    }

    @Test
    fun `api key sanitizer and math contract parser handle adversarial copy-paste and noisy responses`() {
        assertEquals(
            "AIzaSyCleanedKey998877",
            AiProviderDetector.sanitizeApiKey("  GEMINI_API_KEY=\"Bearer AIzaSyCleanedKey998877\"\n "),
        )
        assertEquals(
            AiProviderType.GOOGLE_GEMINI,
            AiProviderDetector.detectFromPrefix("export MY_KEY='AIzaSy123456789'"),
        )
        assertEquals(AiProviderType.ANTHROPIC, AiProviderDetector.detectFromPrefix("Bearer sk-ant-api03-abcdefg"))
        assertEquals(AiProviderType.OPENROUTER, AiProviderDetector.detectFromPrefix("sk-or-v1-123456789"))
        assertEquals(AiProviderType.GROQ, AiProviderDetector.detectFromPrefix("gsk_test12345678"))
        assertEquals(AiProviderType.XAI, AiProviderDetector.detectFromPrefix("xai-test12345678"))
        assertEquals(AiProviderType.OPENAI, AiProviderDetector.detectFromPrefix("sk-proj-12345678"))
        assertNull(AiProviderDetector.detectFromPrefix("short"))

        // Leaked thinking braces before final JSON must still parse the final JSON object cleanly
        val noisyThoughtResponse = """
            <think>Let me test {intermediate: bad_json} first.</think>
            ```json
            {"solved": true, "is_definition": false, "answer_text": "√2/2", "is_matrix": false, "matrix_rows": [], "error": null}
            ```
        """.trimIndent()
        val parsed = MathSolverContract.parseSolutionJson(noisyThoughtResponse)
        assertTrue(parsed is MathSolveResult.Success)
        assertEquals("√2/2", (parsed as MathSolveResult.Success).answerText)

        // Definition response
        val defResult = MathSolverContract.parseSolutionJson("""{"is_definition": true, "solved": false}""")
        assertTrue(defResult is MathSolveResult.Definition)

        // OCR empty / scribble rejection vs fallback plain text
        val badOcr = MathSolverContract.parseOcrJson("""{"readable": false, "text": ""}""")
        assertTrue(badOcr is HandwritingOcrResult.Error)
        val plainOcr = MathSolverContract.parseOcrJson("Fourier Transform")
        assertTrue(plainOcr is HandwritingOcrResult.Success)
        assertEquals("Fourier Transform", (plainOcr as HandwritingOcrResult.Success).text)
    }

    @Test
    fun `vector pdf exporter writes valid multi-page pdf with blank page, math, matrices, and calligraphy`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val page1 = NotePageData(
            id = "p1",
            noteId = "qa_doc",
            pageIndex = 0,
            strokes = listOf(makeStroke("p1s1", listOf(50f to 100f, 150f to 140f))),
            mathRegions = listOf(
                MathRegion(
                    id = "m1",
                    equalsStrokeIds = "e1" to "e2",
                    anchorPoint = PointF(200f, 120f),
                    lineHeight = 64f,
                    state = SolveState.ACCEPTED,
                    answerText = "42",
                ),
                MathRegion(
                    id = "m2",
                    equalsStrokeIds = "e3" to "e4",
                    anchorPoint = PointF(200f, 300f),
                    lineHeight = 64f,
                    state = SolveState.PREVIEW,
                    isMatrix = true,
                    matrixRows = listOf(listOf("1", "0"), listOf("0", "1")),
                ),
            ),
            calligraphyItems = listOf(
                CalligraphyItem(
                    id = "c1",
                    text = "Euler Identity",
                    anchorPoint = PointF(60f, 520f),
                    fontSizePx = 64f,
                    colorArgb = 0xFF1D4ED8.toInt(),
                    fontId = BuiltinCalligraphyFont.CAVEAT.id,
                    bounds = android.graphics.RectF(60f, 480f, 400f, 560f),
                ),
            ),
        )
        val emptyPage2 = NotePageData(id = "p2", noteId = "qa_doc", pageIndex = 1)
        val doc = NoteDocument(
            id = "qa_doc",
            title = "QA Test / Note: 2026!",
            createdAt = 1000L,
            updatedAt = 2000L,
            paperStyle = PaperStyle.RULED,
            pages = listOf(page1, emptyPage2),
        )

        val suggested = NotePdfExporter.buildSuggestedFileName(doc.title, currentPageOnly = true, currentPageIndex = 0, totalPages = 2)
        assertTrue(suggested.endsWith("_Page1.pdf"))
        assertFalse(suggested.contains("/"))

        // Verify FileProvider & PageViewportLayout path/matrix rendering directly
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val dummyShareFile = File(exportDir, suggested).apply { writeText("test") }
        val providerUri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            dummyShareFile,
        )
        assertTrue(providerUri.toString().contains("fileprovider"))
        dummyShareFile.delete()

        val matrixLayout = PageViewportLayout.computeMathRegionLayout(
            context = context,
            region = page1.mathRegions[1],
            mathFontId = BuiltinCalligraphyFont.CAVEAT.id,
            customFonts = emptyList(),
            pageWidthPx = 1080f,
            pageHeightPx = 1920f,
            density = 2.5f,
        )
        assertNotNull(matrixLayout.matrixMetrics)
        assertTrue(matrixLayout.answerBounds.width() > 0f && matrixLayout.answerBounds.height() > 0f)

        val shareResult = runBlocking {
            NotePdfExporter.exportToShareUri(
                context = context,
                document = doc,
                options = PdfExportOptions(
                    currentPageOnly = false,
                    includePaperPattern = true,
                    includePendingPreviews = true,
                    viewportWidthPx = 1080f,
                    viewportHeightPx = 1920f,
                    viewportDensity = 2.5f,
                ),
            )
        }
        val ex = shareResult.exceptionOrNull()
        val isHeadlessPdfUnsupported = ex is IllegalStateException && ex.message?.contains("document is closed") == true
        if (shareResult.isSuccess) {
            val (_, exportedPages) = shareResult.getOrThrow()
            assertEquals(2, exportedPages)
            val generatedPdf = exportDir.listFiles()?.firstOrNull { it.name.endsWith(".pdf") }
            assertNotNull(generatedPdf)
            assertTrue(generatedPdf!!.length() > 100L)
            val header = generatedPdf.inputStream().use { stream ->
                ByteArray(5).also { stream.read(it) }.decodeToString()
            }
            assertEquals("%PDF-", header)
            generatedPdf.delete()
        } else {
            assertTrue(
                "Unexpected PDF export failure: ${ex?.stackTraceToString()}",
                isHeadlessPdfUnsupported,
            )
        }
    }

    @Test
    fun `canvas viewmodel preserves undo redo history boundaries and multi-page navigation`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val noteRepo = NoteRepository(db.noteDao())
        val settingsRepo = EncryptedSettingsRepository(context)
        val fontRepo = CustomHandwritingFontRepository(context)
        val fakeSolver = object : MathSolverEngine {
            override suspend fun solve(bitmap: android.graphics.Bitmap, model: GeminiModelOption, settings: AppSettings, highAccuracy: Boolean) =
                MathSolveResult.Error("Not needed")
            override suspend fun transcribeHandwriting(bitmap: android.graphics.Bitmap, settings: AppSettings) =
                HandwritingOcrResult.Error("Not needed")
            override suspend fun autoDetectAndPairKey(apiKey: String, preferredProvider: AiProviderType?) =
                AutoPairResult.Error("Not needed")
            override suspend fun discoverResponsiveModels(provider: AiProviderType, apiKey: String) =
                ModelScanResult.Error("Not needed")
        }

        try {
            val vm = CanvasViewModel(context, noteRepo, settingsRepo, fontRepo, fakeSolver)
            val deadline = System.currentTimeMillis() + 5000L
            while (!vm.uiState.value.isLoaded && System.currentTimeMillis() < deadline) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                Thread.sleep(25L)
            }
            assertTrue("CanvasViewModel failed to finish loading note", vm.uiState.value.isLoaded)

            // Empty undo/redo must be safe no-ops
            vm.undo()
            vm.redo()
            assertFalse(vm.uiState.value.canUndo)
            assertFalse(vm.uiState.value.canRedo)

            // Add two strokes, undo 1, draw a new stroke -> redo stack clears
            vm.onStrokeCompleted(listOf(Point(20f, 20f, 1L), Point(80f, 20f, 2L)), density = 2f, zoom = 1.25f)
            vm.onStrokeCompleted(listOf(Point(20f, 60f, 3L), Point(80f, 60f, 4L)), density = 2f, zoom = 1.25f)
            assertEquals(2, vm.uiState.value.currentPage?.strokes?.size)
            assertTrue(vm.uiState.value.canUndo)

            vm.undo()
            assertEquals(1, vm.uiState.value.currentPage?.strokes?.size)
            assertTrue(vm.uiState.value.canRedo)

            vm.onStrokeCompleted(listOf(Point(30f, 90f, 5L), Point(90f, 90f, 6L)), density = 2f, zoom = 1.25f)
            assertEquals(2, vm.uiState.value.currentPage?.strokes?.size)
            assertFalse("Drawing after undo must clear redo stack", vm.uiState.value.canRedo)

            // Multi-page add, navigate, and clamp boundaries
            vm.addNewPage()
            val pageDeadline = System.currentTimeMillis() + 5000L
            while (vm.uiState.value.pages.size < 2 && System.currentTimeMillis() < pageDeadline) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                Thread.sleep(20L)
            }
            assertEquals(2, vm.uiState.value.pages.size)
            assertEquals(1, vm.uiState.value.currentPageIndex)
            vm.goToNextPage() // clamp at last page
            assertEquals(1, vm.uiState.value.currentPageIndex)
            vm.goToPreviousPage()
            assertEquals(0, vm.uiState.value.currentPageIndex)
            vm.goToPreviousPage() // clamp at page 0
            assertEquals(0, vm.uiState.value.currentPageIndex)

            // Tool switching & eraser mode
            vm.selectTool(DrawingTool.ERASER)
            vm.setEraserMode(EraserMode.PARTIAL)
            assertEquals(DrawingTool.ERASER, vm.uiState.value.activeTool)
            assertEquals(EraserMode.PARTIAL, vm.uiState.value.eraserMode)
        } finally {
            db.close()
        }
    }

    @Test
    fun `phone portrait bottom bar displays zoom controls cleanly and updates zoom percentage`() {
        var latestZoom = 1.0f

        composeTestRule.setContent {
            val zoomState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(1.0f) }
            LiveMathsNoteTheme {
                // Constrain to compact Android phone portrait width (360dp) to verify no crowding/overflow
                Box(modifier = androidx.compose.ui.Modifier.width(360.dp)) {
                    CanvasBottomBar(
                        currentPageIndex = 0,
                        totalPages = 2,
                        zoom = zoomState.floatValue,
                        activeTool = DrawingTool.PEN,
                        isSolving = false,
                        isRetryingHighAccuracy = false,
                        isConvertingCalligraphy = false,
                        autoSolveEnabled = true,
                        hasPairedAi = true,
                        activeProviderLabel = "Gemini",
                        lastSolveLatencyMs = 180L,
                        hasLassoSelection = false,
                        previewCount = 2,
                        hasInkStrokes = true,
                        stylusOnlyMode = false,
                        onOpenSettings = {},
                        onPreviousPage = {},
                        onNextPage = {},
                        onAddPage = {},
                        onResetZoom = {
                            zoomState.floatValue = 1.0f
                            latestZoom = 1.0f
                        },
                        onStepZoom = { factor ->
                            val next = ViewportTransformMath.stepZoomAroundPoint(
                                currentZoom = zoomState.floatValue,
                                currentPan = Offset.Zero,
                                factor = factor,
                                pivotScreen = Offset(180f, 360f),
                            ).first
                            zoomState.floatValue = next
                            latestZoom = next
                        },
                        onAcceptAllPreviews = {},
                        onSolveAllEquals = {},
                        onReSolveLasso = {},
                        onConvertLassoToCalligraphy = {},
                        onDeleteLasso = {},
                        onClearLasso = {},
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("zoom_controls_pill").assertIsDisplayed()
        composeTestRule.onNodeWithTag("accept_all_previews_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("live_maths_status_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("page_switcher_pill").assertIsDisplayed()
        composeTestRule.onNodeWithTag("zoom_reset_button").assertTextEquals("100%")

        // Step zoom in -> 125%
        composeTestRule.onNodeWithTag("zoom_in_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1.25f, latestZoom, 0.01f)
        composeTestRule.onNodeWithTag("zoom_reset_button").assertTextEquals("125%")

        // Step zoom out twice -> back to 100%, then 80%
        composeTestRule.onNodeWithTag("zoom_out_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1.0f, latestZoom, 0.01f)
        composeTestRule.onNodeWithTag("zoom_reset_button").assertTextEquals("100%")

        composeTestRule.onNodeWithTag("zoom_out_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0.8f, latestZoom, 0.01f)
        composeTestRule.onNodeWithTag("zoom_reset_button").assertTextEquals("80%")

        // Reset button restores 100%
        composeTestRule.onNodeWithTag("zoom_reset_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1.0f, latestZoom, 0.01f)
        composeTestRule.onNodeWithTag("zoom_reset_button").assertTextEquals("100%")
    }

    @Test
    fun `canvas screen interactive zoom buttons and reset pill update state end to end`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val noteRepo = NoteRepository(db.noteDao())
        val settingsRepo = EncryptedSettingsRepository(context)
        val fontRepo = CustomHandwritingFontRepository(context)
        val fakeSolver = object : MathSolverEngine {
            override suspend fun solve(bitmap: android.graphics.Bitmap, model: GeminiModelOption, settings: AppSettings, highAccuracy: Boolean) =
                MathSolveResult.Error("Offline")
            override suspend fun transcribeHandwriting(bitmap: android.graphics.Bitmap, settings: AppSettings) =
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
                    Box(modifier = androidx.compose.ui.Modifier.width(380.dp)) {
                        CanvasScreen(
                            viewModel = vm,
                            onOpenLibrary = {},
                            onOpenAiStudio = {},
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            // Tap zoom in -> label updates 100% -> 125% -> 156% -> reset 100%
            composeTestRule.onNodeWithTag("zoom_reset_button").assertTextEquals("100%")
            composeTestRule.onNodeWithTag("zoom_in_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("zoom_reset_button").assertTextEquals("125%")

            composeTestRule.onNodeWithTag("zoom_in_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("zoom_reset_button").assertTextEquals("156%")

            // Reset button returns cleanly to 100%
            composeTestRule.onNodeWithTag("zoom_reset_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("zoom_reset_button").assertTextEquals("100%")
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
