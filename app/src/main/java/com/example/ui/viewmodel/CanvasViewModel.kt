package com.example.ui.viewmodel

import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AutoPairResult
import com.example.ai.HandwritingOcrResult
import com.example.ai.MathSolveResult
import com.example.ai.MathSolverEngine
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.math.ContextBitmapRenderer
import com.example.math.EqualsSignDetector
import com.example.math.StrokeClusterer
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.BUILTIN_GEMINI_PROVIDER_ID
import com.example.model.CalligraphyItem
import com.example.model.ConnectionMode
import com.example.model.CustomHandwritingFont
import com.example.model.DrawingTool
import com.example.model.EraserMode
import com.example.model.GeminiModelOption
import com.example.model.MathRegion
import com.example.model.NoteDocument
import com.example.model.NotePageData
import com.example.model.PairedAiProvider
import com.example.model.PaperStyle
import com.example.model.Point
import com.example.model.SolveState
import com.example.model.Stroke
import com.example.model.computeBounds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private const val TAG = "CanvasViewModel"
private const val MAX_HISTORY_DEPTH = 45

private data class PageSnapshot(
    val strokes: List<Stroke>,
    val mathRegions: List<MathRegion>,
    val calligraphyItems: List<CalligraphyItem>,
)

sealed interface ConnectionTestUiState {
    data object Idle : ConnectionTestUiState
    data object Testing : ConnectionTestUiState
    data class Success(val message: String, val pairedProvider: PairedAiProvider? = null) : ConnectionTestUiState
    data class Error(val message: String) : ConnectionTestUiState
}

data class CanvasUiState(
    val isLoaded: Boolean = false,
    val noteId: String = "",
    val title: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val paperStyle: PaperStyle = PaperStyle.GRID,
    val pages: List<NotePageData> = emptyList(),
    val currentPageIndex: Int = 0,
    val activeTool: DrawingTool = DrawingTool.PEN,
    val penColorArgb: Int = 0xFF1A1D23.toInt(),
    val penWidthPx: Float = 6f,
    val calligraphyColorArgb: Int = 0xFF1A1D23.toInt(),
    val calligraphyWidthPx: Float = 8f,
    val highlighterColorArgb: Int = 0x66FDE047,
    val highlighterWidthPx: Float = 26f,
    val eraserMode: EraserMode = EraserMode.STROKE,
    val eraserSizeDp: Float = 22f,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val selectedStrokeIds: Set<String> = emptySet(),
    val selectedRegionIds: Set<String> = emptySet(),
    val selectedCalligraphyIds: Set<String> = emptySet(),
    val isRetryingHighAccuracy: Boolean = false,
    val isConvertingCalligraphy: Boolean = false,
    val lastSolveLatencyMs: Long? = null,
    val lastSolveProvider: String? = null,
    val editingCalligraphyItemId: String? = null,
    val toastMessage: String? = null,
    val connectionTestState: ConnectionTestUiState = ConnectionTestUiState.Idle,
) {
    val currentPage: NotePageData?
        get() = pages.getOrNull(currentPageIndex)

    val isAnySolving: Boolean
        get() = currentPage?.mathRegions?.any {
            it.state == SolveState.SOLVING
        } == true

    val hasLassoSelection: Boolean
        get() = selectedStrokeIds.isNotEmpty() || selectedRegionIds.isNotEmpty() || selectedCalligraphyIds.isNotEmpty()

    val editingCalligraphyItem: CalligraphyItem?
        get() = editingCalligraphyItemId?.let { id ->
            currentPage?.calligraphyItems?.firstOrNull { it.id == id }
        }
}

class CanvasViewModel(
    private val appContext: Context,
    private val noteRepository: NoteRepository,
    private val settingsRepository: EncryptedSettingsRepository,
    private val customFontRepository: CustomHandwritingFontRepository,
    private val mathSolver: MathSolverEngine,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settings
    val customFonts: StateFlow<List<CustomHandwritingFont>> = customFontRepository.customFonts

    private val _uiState = MutableStateFlow(CanvasUiState())
    val uiState: StateFlow<CanvasUiState> = _uiState.asStateFlow()

    private val undoStacks = mutableMapOf<String, ArrayDeque<PageSnapshot>>()
    private val redoStacks = mutableMapOf<String, ArrayDeque<PageSnapshot>>()
    private val solvedHashCache = mutableMapOf<String, MathSolveResult.Success>()

    private var debounceJob: Job? = null
    private var calligraphyDebounceJob: Job? = null
    private val pendingCalligraphyStrokeIds = mutableListOf<String>()
    private val activeSolveJobs = mutableMapOf<String, Job>()
    private var eraserSnapshotPushed = false
    private var lassoMoveSnapshotPushed = false
    private var lastDensity: Float = 2f

    init {
        loadOrCreateLatestNote()
    }

    fun loadOrCreateLatestNote() {
        viewModelScope.launch {
            val doc = noteRepository.getOrCreateLatestNote(settings.value.defaultPaperStyle)
            applyDocument(doc)
        }
    }

    fun loadNote(noteId: String) {
        viewModelScope.launch {
            cancelPendingMathJobs()
            val doc = noteRepository.loadNoteDocument(noteId)
                ?: noteRepository.getOrCreateLatestNote(settings.value.defaultPaperStyle)
            applyDocument(doc)
        }
    }

    fun createAndOpenNewNote() {
        viewModelScope.launch {
            cancelPendingMathJobs()
            val doc = noteRepository.createNewNote(settings.value.defaultPaperStyle)
            applyDocument(doc)
        }
    }

    private fun applyDocument(doc: NoteDocument) {
        undoStacks.clear()
        redoStacks.clear()
        solvedHashCache.clear()
        pendingCalligraphyStrokeIds.clear()
        _uiState.update {
            it.copy(
                isLoaded = true,
                noteId = doc.id,
                title = doc.title,
                createdAt = doc.createdAt,
                paperStyle = doc.paperStyle,
                pages = doc.pages,
                currentPageIndex = 0,
                canUndo = false,
                canRedo = false,
                selectedStrokeIds = emptySet(),
                selectedRegionIds = emptySet(),
                selectedCalligraphyIds = emptySet(),
                editingCalligraphyItemId = null,
            )
        }
    }

    fun selectTool(tool: DrawingTool) {
        if (tool != DrawingTool.CALLIGRAPHY) {
            calligraphyDebounceJob?.cancel()
            pendingCalligraphyStrokeIds.clear()
        }
        _uiState.update { state ->
            state.copy(
                activeTool = tool,
                selectedStrokeIds = if (tool == DrawingTool.LASSO) state.selectedStrokeIds else emptySet(),
                selectedRegionIds = if (tool == DrawingTool.LASSO) state.selectedRegionIds else emptySet(),
                selectedCalligraphyIds = if (tool == DrawingTool.LASSO) state.selectedCalligraphyIds else emptySet(),
                editingCalligraphyItemId = null,
            )
        }
    }

    fun setPenColor(argb: Int) {
        _uiState.update { it.copy(penColorArgb = argb, activeTool = DrawingTool.PEN) }
    }

    fun setPenWidth(widthPx: Float) {
        _uiState.update { it.copy(penWidthPx = widthPx.coerceIn(2f, 22f)) }
    }

    fun setCalligraphyColor(argb: Int) {
        _uiState.update { it.copy(calligraphyColorArgb = argb, activeTool = DrawingTool.CALLIGRAPHY) }
    }

    fun setCalligraphyWidth(widthPx: Float) {
        _uiState.update { it.copy(calligraphyWidthPx = widthPx.coerceIn(3f, 22f)) }
    }

    fun setHighlighterColor(argb: Int) {
        _uiState.update { it.copy(highlighterColorArgb = argb, activeTool = DrawingTool.HIGHLIGHTER) }
    }

    fun setHighlighterWidth(widthPx: Float) {
        _uiState.update { it.copy(highlighterWidthPx = widthPx.coerceIn(14f, 48f)) }
    }

    fun setEraserMode(mode: EraserMode) {
        _uiState.update { it.copy(eraserMode = mode, activeTool = DrawingTool.ERASER) }
    }

    fun setEraserSize(sizeDp: Float) {
        _uiState.update { it.copy(eraserSizeDp = sizeDp.coerceIn(10f, 44f)) }
    }

    fun selectCalligraphyFont(fontId: String) {
        settingsRepository.updateSettings { it.copy(activeCalligraphyFontId = fontId) }
    }

    fun setAutoCalligraphyEnabled(enabled: Boolean) {
        settingsRepository.updateSettings { it.copy(autoCalligraphyEnabled = enabled) }
    }

    fun setUseCalligraphyFontForMath(enabled: Boolean) {
        settingsRepository.updateSettings { it.copy(useCalligraphyFontForMath = enabled) }
    }

    fun renameCurrentNote(newTitle: String) {
        val noteId = _uiState.value.noteId
        if (noteId.isEmpty()) return
        val clean = newTitle.trim().ifEmpty { NoteRepository.formatDefaultNoteTitle(System.currentTimeMillis()) }
        _uiState.update { it.copy(title = clean) }
        viewModelScope.launch {
            noteRepository.renameNote(noteId, clean)
        }
    }

    fun setPaperStyle(style: PaperStyle) {
        val noteId = _uiState.value.noteId
        _uiState.update { it.copy(paperStyle = style) }
        settingsRepository.updateSettings { it.copy(defaultPaperStyle = style) }
        if (noteId.isNotEmpty()) {
            viewModelScope.launch {
                noteRepository.updatePaperStyle(noteId, style)
            }
        }
    }

    fun onStrokeStarted() {
        debounceJob?.cancel()
        debounceJob = null
        calligraphyDebounceJob?.cancel()
        calligraphyDebounceJob = null
    }

    fun onStrokeCompleted(points: List<Point>, density: Float) {
        if (points.isEmpty()) return
        lastDensity = density
        val state = _uiState.value
        val page = state.currentPage ?: return

        val isHighlighter = state.activeTool == DrawingTool.HIGHLIGHTER
        val isCalligraphy = state.activeTool == DrawingTool.CALLIGRAPHY

        val stroke = Stroke(
            id = UUID.randomUUID().toString(),
            points = points,
            color = when {
                isHighlighter -> state.highlighterColorArgb
                isCalligraphy -> state.calligraphyColorArgb
                else -> state.penColorArgb
            },
            width = when {
                isHighlighter -> state.highlighterWidthPx
                isCalligraphy -> state.calligraphyWidthPx
                else -> state.penWidthPx
            },
            bounds = computeBounds(points),
            isSolvedInk = false,
            isHighlighter = isHighlighter,
            isCalligraphy = isCalligraphy,
        )

        pushUndoSnapshot(page)
        val updatedStrokes = page.strokes + stroke
        val updatedPage = page.copy(strokes = updatedStrokes)
        updateCurrentPage(updatedPage, persist = true)

        if (isCalligraphy) {
            if (settings.value.autoCalligraphyEnabled) {
                scheduleRealTimeCalligraphyConversion(updatedPage, stroke.id)
            }
            return
        }

        if (!isHighlighter && settings.value.autoSolveEnabled) {
            runEqualsDetectionOrEquationUpdate(updatedPage, stroke, density)
        }
    }

    // --- Real-Time Doodle-to-Calligraphy Conversion ---

    private fun scheduleRealTimeCalligraphyConversion(page: NotePageData, newStrokeId: String) {
        // Group nearby calligraphy strokes on the same writing line; flush older distant strokes if user moved far away
        val newStroke = page.strokes.firstOrNull { it.id == newStrokeId } ?: return
        if (pendingCalligraphyStrokeIds.isNotEmpty()) {
            val prevStrokes = page.strokes.filter { it.id in pendingCalligraphyStrokeIds }
            if (prevStrokes.isNotEmpty()) {
                val prevBounds = RectF(prevStrokes.first().bounds)
                prevStrokes.forEach { prevBounds.union(it.bounds) }
                val lineTol = (prevBounds.height().coerceIn(36f, 120f) * 1.6f)
                val horizGap = maxOf(
                    newStroke.bounds.left - prevBounds.right,
                    prevBounds.left - newStroke.bounds.right,
                )
                val vertDist = kotlin.math.abs(newStroke.bounds.centerY() - prevBounds.centerY())
                if (vertDist > lineTol || horizGap > lineTol * 2.4f) {
                    // User started a new line/word elsewhere; convert previous cluster immediately
                    val batchToConvert = pendingCalligraphyStrokeIds.toSet()
                    pendingCalligraphyStrokeIds.clear()
                    viewModelScope.launch {
                        convertStrokeIdsToCalligraphy(page.id, batchToConvert)
                    }
                }
            }
        }

        pendingCalligraphyStrokeIds.add(newStrokeId)
        val waitMs = (settings.value.debounceMs + 340L).coerceIn(550L, 1600L)
        calligraphyDebounceJob?.cancel()
        calligraphyDebounceJob = viewModelScope.launch {
            delay(waitMs)
            val batch = pendingCalligraphyStrokeIds.toSet()
            pendingCalligraphyStrokeIds.clear()
            if (batch.isNotEmpty()) {
                convertStrokeIdsToCalligraphy(page.id, batch)
            }
        }
    }

    fun convertLassoToCalligraphy() {
        val state = _uiState.value
        val page = state.currentPage ?: return
        val ids = state.selectedStrokeIds
        if (ids.isEmpty()) {
            showToast("Lasso handwritten words to convert to calligraphy")
            return
        }
        clearLassoSelection()
        viewModelScope.launch {
            convertStrokeIdsToCalligraphy(page.id, ids)
        }
    }

    private suspend fun convertStrokeIdsToCalligraphy(pageId: String, strokeIds: Set<String>) {
        val latestPage = _uiState.value.pages.firstOrNull { it.id == pageId } ?: return
        val targetStrokes = latestPage.strokes.filter { it.id in strokeIds && !it.isHighlighter }
        if (targetStrokes.isEmpty()) return

        _uiState.update { it.copy(isConvertingCalligraphy = true) }
        try {
            val bitmap = withContext(Dispatchers.Default) {
                ContextBitmapRenderer.renderStrokesForHandwriting(targetStrokes)
            } ?: return

            val result = try {
                mathSolver.transcribeHandwriting(bitmap, settings.value)
            } finally {
                bitmap.recycle()
            }

            when (result) {
                is HandwritingOcrResult.Success -> {
                    val pageNow = _uiState.value.pages.firstOrNull { it.id == pageId } ?: return
                    val survivingTargets = pageNow.strokes.filter { it.id in strokeIds }
                    if (survivingTargets.isEmpty()) return

                    val clusterBounds = RectF(survivingTargets.first().bounds)
                    survivingTargets.forEach { clusterBounds.union(it.bounds) }

                    val inkColor = survivingTargets.last().color
                    val fontId = settings.value.activeCalligraphyFontId
                    val fontSizePx = (clusterBounds.height() * 1.12f).coerceIn(44f, 150f)
                    val anchor = PointF(clusterBounds.left, clusterBounds.centerY())

                    val measuredBounds = CalligraphyFontRenderer.measureStyledTextBounds(
                        context = appContext,
                        text = result.text,
                        anchorX = anchor.x,
                        anchorY = anchor.y,
                        fontSizePx = fontSizePx,
                        fontId = fontId,
                        customFonts = customFonts.value,
                    )

                    val calligraphyItem = CalligraphyItem(
                        id = UUID.randomUUID().toString(),
                        text = result.text,
                        anchorPoint = anchor,
                        fontSizePx = fontSizePx,
                        colorArgb = inkColor,
                        fontId = fontId,
                        bounds = measuredBounds,
                    )

                    pushUndoSnapshot(pageNow)
                    val remainingStrokes = pageNow.strokes.filterNot { it.id in strokeIds }
                    val updatedItems = pageNow.calligraphyItems + calligraphyItem
                    updateCurrentPage(
                        pageNow.copy(strokes = remainingStrokes, calligraphyItems = updatedItems),
                        persist = true,
                    )
                    _uiState.update {
                        it.copy(
                            lastSolveLatencyMs = result.latencyMs,
                            lastSolveProvider = result.providerName,
                        )
                    }
                }
                is HandwritingOcrResult.Error -> {
                    showToast(result.message)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Calligraphy conversion error", e)
            showToast("Calligraphy conversion failed")
        } finally {
            _uiState.update { it.copy(isConvertingCalligraphy = false) }
        }
    }

    fun openCalligraphyEditor(itemId: String) {
        _uiState.update { it.copy(editingCalligraphyItemId = itemId) }
    }

    fun closeCalligraphyEditor() {
        _uiState.update { it.copy(editingCalligraphyItemId = null) }
    }

    fun updateCalligraphyItem(
        itemId: String,
        newText: String,
        newFontId: String,
        newColorArgb: Int,
        newFontSizePx: Float,
    ) {
        val page = _uiState.value.currentPage ?: return
        val existing = page.calligraphyItems.firstOrNull { it.id == itemId } ?: return
        val cleanText = newText.trim()
        if (cleanText.isEmpty()) {
            deleteCalligraphyItem(itemId)
            return
        }
        val safeSize = newFontSizePx.coerceIn(32f, 180f)
        val measured = CalligraphyFontRenderer.measureStyledTextBounds(
            context = appContext,
            text = cleanText,
            anchorX = existing.anchorPoint.x,
            anchorY = existing.anchorPoint.y,
            fontSizePx = safeSize,
            fontId = newFontId,
            customFonts = customFonts.value,
        )
        pushUndoSnapshot(page)
        val updatedList = page.calligraphyItems.map {
            if (it.id == itemId) {
                it.copy(
                    text = cleanText,
                    fontId = newFontId,
                    colorArgb = newColorArgb,
                    fontSizePx = safeSize,
                    bounds = measured,
                )
            } else {
                it
            }
        }
        updateCurrentPage(page.copy(calligraphyItems = updatedList), persist = true)
        settingsRepository.updateSettings { it.copy(activeCalligraphyFontId = newFontId) }
        closeCalligraphyEditor()
    }

    fun deleteCalligraphyItem(itemId: String) {
        val page = _uiState.value.currentPage ?: return
        if (page.calligraphyItems.none { it.id == itemId }) return
        pushUndoSnapshot(page)
        updateCurrentPage(
            page.copy(calligraphyItems = page.calligraphyItems.filterNot { it.id == itemId }),
            persist = true,
        )
        closeCalligraphyEditor()
    }

    // --- Real-Time Math Detection & Low-Latency Solving ---

    private fun runEqualsDetectionOrEquationUpdate(
        page: NotePageData,
        latestStroke: Stroke,
        density: Float,
    ) {
        val detected = EqualsSignDetector.detect(page.strokes, density)
        if (detected != null) {
            val existingForPair = page.mathRegions.firstOrNull { it.equalsStrokeIds == detected.equalsStrokeIds }
            if (existingForPair?.state == SolveState.ACCEPTED) return

            scheduleSolveForEqualsPair(
                page = page,
                regionId = existingForPair?.id ?: UUID.randomUUID().toString(),
                equalsStrokeIds = detected.equalsStrokeIds,
                lineHeight = detected.estimatedLineHeight,
                density = density,
            )
            return
        }

        val activeRegion = page.mathRegions
            .asReversed()
            .firstOrNull { region ->
                region.state != SolveState.ACCEPTED &&
                    StrokeClusterer.isStrokeOnSameEquationLine(
                        stroke = latestStroke,
                        region = region,
                        allStrokes = page.strokes,
                        density = density,
                    )
            } ?: return

        scheduleSolveForEqualsPair(
            page = page,
            regionId = activeRegion.id,
            equalsStrokeIds = activeRegion.equalsStrokeIds,
            lineHeight = activeRegion.lineHeight,
            density = density,
        )
    }

    private fun scheduleSolveForEqualsPair(
        page: NotePageData,
        regionId: String,
        equalsStrokeIds: Pair<String, String>,
        lineHeight: Float,
        density: Float,
    ) {
        val cluster = StrokeClusterer.clusterEquation(
            equalsStrokeIds = equalsStrokeIds,
            lineHeight = lineHeight,
            allStrokes = page.strokes,
            acceptedRegions = page.mathRegions,
            density = density,
        )

        if (cluster.clusteredStrokeIds.size <= 2) return

        // Instant zero-latency deduplication cache hit
        val cached = solvedHashCache[cluster.strokeHash]
        if (cached != null) {
            val cachedRegion = MathRegion(
                id = regionId,
                equalsStrokeIds = equalsStrokeIds,
                anchorPoint = cluster.anchorPoint,
                lineHeight = lineHeight,
                state = SolveState.PREVIEW,
                answerText = cached.answerText,
                isMatrix = cached.isMatrix,
                matrixRows = cached.matrixRows,
                strokeHash = cluster.strokeHash,
                clusteredStrokeIds = cluster.clusteredStrokeIds,
                hasRightHandSide = cluster.hasRightHandSide,
                solveLatencyMs = 0L,
                solvedByProvider = "Instant Cache",
            )
            upsertRegionOnPage(page.id, cachedRegion, persist = true)
            return
        }

        val pendingRegion = MathRegion(
            id = regionId,
            equalsStrokeIds = equalsStrokeIds,
            anchorPoint = cluster.anchorPoint,
            lineHeight = lineHeight,
            state = SolveState.DEBOUNCING,
            strokeHash = cluster.strokeHash,
            clusteredStrokeIds = cluster.clusteredStrokeIds,
            hasRightHandSide = cluster.hasRightHandSide,
        )
        upsertRegionOnPage(page.id, pendingRegion, persist = false)

        // Adaptive low-latency debounce: expressions ending cleanly at '=' fire even quicker in Turbo mode
        val baseDebounce = settings.value.debounceMs
        val adaptiveDebounce = if (settings.value.turboLatencyMode && !cluster.hasRightHandSide) {
            (baseDebounce * 0.78f).toLong().coerceAtLeast(220L)
        } else {
            baseDebounce
        }

        debounceJob?.cancel()
        debounceJob = viewModelScope.launch {
            delay(adaptiveDebounce)
            executeSolveForRegion(
                pageId = page.id,
                region = pendingRegion,
                clusterBounds = cluster.clusterBounds,
                model = settings.value.defaultModel,
                fullPageContext = false,
                isRetry = false,
            )
        }
    }

    private fun executeSolveForRegion(
        pageId: String,
        region: MathRegion,
        clusterBounds: RectF,
        model: GeminiModelOption,
        fullPageContext: Boolean,
        isRetry: Boolean,
    ) {
        activeSolveJobs[region.id]?.cancel()
        activeSolveJobs[region.id] = viewModelScope.launch {
            val latestPage = _uiState.value.pages.firstOrNull { it.id == pageId } ?: return@launch
            val currentRegion = latestPage.mathRegions.firstOrNull { it.id == region.id } ?: region
            if (currentRegion.state == SolveState.ACCEPTED) return@launch

            _uiState.update { it.copy(isRetryingHighAccuracy = isRetry) }
            upsertRegionOnPage(
                pageId = pageId,
                region = currentRegion.copy(state = SolveState.SOLVING, errorMessage = null),
                persist = false,
            )

            try {
                val fastMode = settings.value.turboLatencyMode && !isRetry
                val bitmap = withContext(Dispatchers.Default) {
                    ContextBitmapRenderer.renderContextBitmap(
                        context = appContext,
                        allStrokes = latestPage.strokes,
                        acceptedRegions = latestPage.mathRegions,
                        equalsStrokeIds = currentRegion.equalsStrokeIds,
                        clusterBounds = clusterBounds,
                        lineHeight = currentRegion.lineHeight,
                        fullPageContext = fullPageContext,
                        fastMode = fastMode,
                    )
                }

                if (bitmap == null) {
                    upsertRegionOnPage(
                        pageId = pageId,
                        region = currentRegion.copy(
                            state = SolveState.ERROR,
                            errorMessage = "Could not capture handwritten equation",
                        ),
                        persist = false,
                    )
                    return@launch
                }

                val result = try {
                    mathSolver.solve(
                        bitmap = bitmap,
                        model = model,
                        settings = settings.value,
                        highAccuracy = isRetry,
                    )
                } finally {
                    bitmap.recycle()
                }

                val pageAfterSolve = _uiState.value.pages.firstOrNull { it.id == pageId } ?: return@launch
                if (pageAfterSolve.mathRegions.none { it.id == currentRegion.id }) return@launch

                when (result) {
                    is MathSolveResult.Success -> {
                        if (currentRegion.strokeHash.isNotEmpty()) {
                            solvedHashCache[currentRegion.strokeHash] = result
                        }
                        upsertRegionOnPage(
                            pageId = pageId,
                            region = currentRegion.copy(
                                state = SolveState.PREVIEW,
                                answerText = result.answerText,
                                isMatrix = result.isMatrix,
                                matrixRows = result.matrixRows,
                                errorMessage = null,
                                solveLatencyMs = result.latencyMs,
                                solvedByProvider = result.providerName,
                            ),
                            persist = true,
                        )
                        _uiState.update {
                            it.copy(
                                lastSolveLatencyMs = result.latencyMs,
                                lastSolveProvider = result.providerName,
                            )
                        }
                    }
                    is MathSolveResult.Definition -> {
                        upsertRegionOnPage(
                            pageId = pageId,
                            region = currentRegion.copy(
                                state = SolveState.IDLE,
                                answerText = null,
                                isMatrix = false,
                                matrixRows = emptyList(),
                                errorMessage = null,
                            ),
                            persist = false,
                        )
                    }
                    is MathSolveResult.Error -> {
                        upsertRegionOnPage(
                            pageId = pageId,
                            region = currentRegion.copy(
                                state = SolveState.ERROR,
                                errorMessage = result.message,
                            ),
                            persist = false,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected error solving math region", e)
                upsertRegionOnPage(
                    pageId = pageId,
                    region = currentRegion.copy(
                        state = SolveState.ERROR,
                        errorMessage = e.localizedMessage ?: "Solving failed",
                    ),
                    persist = false,
                )
            } finally {
                _uiState.update { it.copy(isRetryingHighAccuracy = false) }
            }
        }
    }

    fun acceptMathRegion(regionId: String) {
        val page = _uiState.value.currentPage ?: return
        val region = page.mathRegions.firstOrNull { it.id == regionId } ?: return
        if (region.state != SolveState.PREVIEW) return

        pushUndoSnapshot(page)
        val updatedRegions = page.mathRegions.map {
            if (it.id == regionId) it.copy(state = SolveState.ACCEPTED) else it
        }
        updateCurrentPage(page.copy(mathRegions = updatedRegions), persist = true)
    }

    fun retryMathRegion(regionId: String) {
        val page = _uiState.value.currentPage ?: return
        val region = page.mathRegions.firstOrNull { it.id == regionId } ?: return

        if (region.state == SolveState.ERROR && !region.errorMessage.isNullOrBlank()) {
            showToast(region.errorMessage)
        }

        val cluster = StrokeClusterer.clusterEquation(
            equalsStrokeIds = region.equalsStrokeIds,
            lineHeight = region.lineHeight,
            allStrokes = page.strokes,
            acceptedRegions = page.mathRegions,
            density = lastDensity,
        )
        solvedHashCache.remove(cluster.strokeHash)
        executeSolveForRegion(
            pageId = page.id,
            region = region.copy(
                anchorPoint = cluster.anchorPoint,
                strokeHash = cluster.strokeHash,
                clusteredStrokeIds = cluster.clusteredStrokeIds,
                hasRightHandSide = cluster.hasRightHandSide,
            ),
            clusterBounds = cluster.clusterBounds,
            model = GeminiModelOption.HYDROGEN,
            fullPageContext = true,
            isRetry = true,
        )
    }

    // --- Eraser (Whole Stroke + Precision Partial + Math + Calligraphy) ---

    fun onEraserStarted() {
        eraserSnapshotPushed = false
    }

    fun eraseAt(x: Float, y: Float, tolerancePx: Float) {
        val state = _uiState.value
        val page = state.currentPage ?: return

        val affectedStrokeIds = mutableSetOf<String>()
        val remainingStrokes = when (state.eraserMode) {
            EraserMode.STROKE -> {
                val hitIds = page.strokes
                    .filter { StrokeClusterer.hitTestStroke(x, y, it, tolerancePx) }
                    .map { it.id }
                    .toSet()
                affectedStrokeIds.addAll(hitIds)
                page.strokes.filterNot { it.id in hitIds }
            }
            EraserMode.PARTIAL -> {
                val nextList = mutableListOf<Stroke>()
                for (stroke in page.strokes) {
                    val split = StrokeClusterer.eraseStrokePartially(x, y, stroke, tolerancePx)
                    if (split == null) {
                        nextList.add(stroke)
                    } else {
                        affectedStrokeIds.add(stroke.id)
                        nextList.addAll(split)
                    }
                }
                nextList
            }
        }

        val hitAcceptedRegionIds = page.mathRegions
            .filter { region ->
                (region.state == SolveState.ACCEPTED || region.state == SolveState.PREVIEW) &&
                    region.estimatedAnswerBounds().contains(x, y)
            }
            .map { it.id }
            .toSet()

        val hitCalligraphyIds = page.calligraphyItems
            .filter { item ->
                val b = item.estimatedBounds()
                RectF(b.left - tolerancePx * 0.4f, b.top - tolerancePx * 0.4f, b.right + tolerancePx * 0.4f, b.bottom + tolerancePx * 0.4f)
                    .contains(x, y)
            }
            .map { it.id }
            .toSet()

        if (affectedStrokeIds.isEmpty() && hitAcceptedRegionIds.isEmpty() && hitCalligraphyIds.isEmpty()) return

        if (!eraserSnapshotPushed) {
            pushUndoSnapshot(page)
            eraserSnapshotPushed = true
        }

        val invalidatedRegions = page.mathRegions.filter { region ->
            region.id in hitAcceptedRegionIds ||
                region.equalsStrokeIds.first in affectedStrokeIds ||
                region.equalsStrokeIds.second in affectedStrokeIds ||
                region.clusteredStrokeIds.any { it in affectedStrokeIds }
        }
        invalidatedRegions.forEach { reg ->
            activeSolveJobs.remove(reg.id)?.cancel()
            solvedHashCache.remove(reg.strokeHash)
        }
        val invalidatedIds = invalidatedRegions.map { it.id }.toSet()
        val remainingRegions = page.mathRegions.filterNot { it.id in invalidatedIds }
        val remainingCalligraphy = page.calligraphyItems.filterNot { it.id in hitCalligraphyIds }

        updateCurrentPage(
            page.copy(
                strokes = remainingStrokes,
                mathRegions = remainingRegions,
                calligraphyItems = remainingCalligraphy,
            ),
            persist = true,
        )
    }

    fun onEraserEnded() {
        eraserSnapshotPushed = false
    }

    // --- Freeform Lasso Selection: Select, Move, Delete, Re-solve, Convert to Calligraphy ---

    fun completeLassoPolygon(polygon: List<PointF>) {
        val page = _uiState.value.currentPage ?: return
        val selectedStrokes = StrokeClusterer.selectStrokesInPolygon(polygon, page.strokes)
        val selectedRegions = StrokeClusterer.selectRegionsInPolygon(polygon, page.mathRegions)
        val selectedCalligraphy = StrokeClusterer.selectCalligraphyInPolygon(polygon, page.calligraphyItems)
        _uiState.update {
            it.copy(
                selectedStrokeIds = selectedStrokes,
                selectedRegionIds = selectedRegions,
                selectedCalligraphyIds = selectedCalligraphy,
            )
        }
    }

    fun clearLassoSelection() {
        _uiState.update {
            it.copy(
                selectedStrokeIds = emptySet(),
                selectedRegionIds = emptySet(),
                selectedCalligraphyIds = emptySet(),
            )
        }
    }

    fun startLassoDrag() {
        lassoMoveSnapshotPushed = false
    }

    fun dragLassoSelection(dx: Float, dy: Float) {
        val state = _uiState.value
        val page = state.currentPage ?: return
        if (!state.hasLassoSelection) return

        if (!lassoMoveSnapshotPushed) {
            pushUndoSnapshot(page)
            lassoMoveSnapshotPushed = true
        }

        val movedStrokeIds = state.selectedStrokeIds
        val movedRegionIds = state.selectedRegionIds
        val movedCalligraphyIds = state.selectedCalligraphyIds

        val updatedStrokes = page.strokes.map { stroke ->
            if (stroke.id in movedStrokeIds) stroke.translated(dx, dy) else stroke
        }
        val updatedRegions = page.mathRegions.map { region ->
            val equalsMoved = region.equalsStrokeIds.first in movedStrokeIds ||
                region.equalsStrokeIds.second in movedStrokeIds
            if (region.id in movedRegionIds || equalsMoved) region.translated(dx, dy) else region
        }
        val updatedCalligraphy = page.calligraphyItems.map { item ->
            if (item.id in movedCalligraphyIds) item.translated(dx, dy) else item
        }
        updateCurrentPage(
            page.copy(
                strokes = updatedStrokes,
                mathRegions = updatedRegions,
                calligraphyItems = updatedCalligraphy,
            ),
            persist = false,
        )
    }

    fun endLassoDrag() {
        val page = _uiState.value.currentPage ?: return
        if (lassoMoveSnapshotPushed) {
            lassoMoveSnapshotPushed = false
            savePageAsync(page)
        }
    }

    fun deleteLassoSelection() {
        val state = _uiState.value
        val page = state.currentPage ?: return
        if (!state.hasLassoSelection) return

        pushUndoSnapshot(page)
        val delStrokes = state.selectedStrokeIds
        val delRegions = state.selectedRegionIds
        val delCalligraphy = state.selectedCalligraphyIds

        val remainingStrokes = page.strokes.filterNot { it.id in delStrokes }
        val remainingRegions = page.mathRegions.filterNot { region ->
            region.id in delRegions ||
                region.equalsStrokeIds.first in delStrokes ||
                region.equalsStrokeIds.second in delStrokes ||
                region.clusteredStrokeIds.any { it in delStrokes }
        }
        val remainingCalligraphy = page.calligraphyItems.filterNot { it.id in delCalligraphy }
        updateCurrentPage(
            page.copy(
                strokes = remainingStrokes,
                mathRegions = remainingRegions,
                calligraphyItems = remainingCalligraphy,
            ),
            persist = true,
        )
        clearLassoSelection()
    }

    fun reSolveLassoSelection(density: Float) {
        val state = _uiState.value
        val page = state.currentPage ?: return
        if (!state.hasLassoSelection) return

        val targetRegion = page.mathRegions.firstOrNull { reg ->
            reg.id in state.selectedRegionIds ||
                reg.equalsStrokeIds.first in state.selectedStrokeIds ||
                reg.equalsStrokeIds.second in state.selectedStrokeIds ||
                reg.clusteredStrokeIds.any { it in state.selectedStrokeIds }
        }

        if (targetRegion != null) {
            clearLassoSelection()
            val unlocked = targetRegion.copy(state = SolveState.SOLVING)
            upsertRegionOnPage(page.id, unlocked, persist = false)
            retryMathRegion(targetRegion.id)
            return
        }

        val selectedStrokes = page.strokes.filter { it.id in state.selectedStrokeIds }
        val detected = EqualsSignDetector.findEqualsInSubset(selectedStrokes, page.strokes, density)
        if (detected == null) {
            showToast("Include an '=' sign in your lasso selection to re-solve")
            return
        }

        val cluster = StrokeClusterer.clusterEquation(
            equalsStrokeIds = detected.equalsStrokeIds,
            lineHeight = detected.estimatedLineHeight,
            allStrokes = page.strokes,
            acceptedRegions = page.mathRegions,
            density = density,
        )
        solvedHashCache.remove(cluster.strokeHash)
        val region = MathRegion(
            id = UUID.randomUUID().toString(),
            equalsStrokeIds = detected.equalsStrokeIds,
            anchorPoint = cluster.anchorPoint,
            lineHeight = detected.estimatedLineHeight,
            state = SolveState.SOLVING,
            strokeHash = cluster.strokeHash,
            clusteredStrokeIds = cluster.clusteredStrokeIds,
            hasRightHandSide = cluster.hasRightHandSide,
        )
        clearLassoSelection()
        upsertRegionOnPage(page.id, region, persist = false)
        executeSolveForRegion(
            pageId = page.id,
            region = region,
            clusterBounds = cluster.clusterBounds,
            model = GeminiModelOption.HYDROGEN,
            fullPageContext = true,
            isRetry = true,
        )
    }

    fun clearCurrentPage() {
        val page = _uiState.value.currentPage ?: return
        if (page.strokes.isEmpty() && page.mathRegions.isEmpty() && page.calligraphyItems.isEmpty()) return
        cancelPendingMathJobs()
        pushUndoSnapshot(page)
        solvedHashCache.clear()
        updateCurrentPage(
            page.copy(strokes = emptyList(), mathRegions = emptyList(), calligraphyItems = emptyList()),
            persist = true,
        )
        clearLassoSelection()
    }

    fun undo() {
        val page = _uiState.value.currentPage ?: return
        val undoStack = undoStacks[page.id] ?: return
        if (undoStack.isEmpty()) return

        cancelPendingMathJobs()
        val redoStack = redoStacks.getOrPut(page.id) { ArrayDeque() }
        redoStack.addLast(PageSnapshot(page.strokes, page.mathRegions, page.calligraphyItems))

        val previous = undoStack.removeLast()
        updateCurrentPage(
            page.copy(
                strokes = previous.strokes,
                mathRegions = previous.mathRegions,
                calligraphyItems = previous.calligraphyItems,
            ),
            persist = true,
        )
        clearLassoSelection()
    }

    fun redo() {
        val page = _uiState.value.currentPage ?: return
        val redoStack = redoStacks[page.id] ?: return
        if (redoStack.isEmpty()) return

        cancelPendingMathJobs()
        val undoStack = undoStacks.getOrPut(page.id) { ArrayDeque() }
        undoStack.addLast(PageSnapshot(page.strokes, page.mathRegions, page.calligraphyItems))

        val next = redoStack.removeLast()
        updateCurrentPage(
            page.copy(
                strokes = next.strokes,
                mathRegions = next.mathRegions,
                calligraphyItems = next.calligraphyItems,
            ),
            persist = true,
        )
        clearLassoSelection()
    }

    // --- Multi-Page Controls ---

    fun addNewPage() {
        val state = _uiState.value
        if (state.noteId.isEmpty()) return
        cancelPendingMathJobs()
        viewModelScope.launch {
            val nextIdx = state.pages.size
            val newPage = noteRepository.addPage(state.noteId, nextIdx)
            val updatedPages = _uiState.value.pages + newPage
            _uiState.update {
                it.copy(
                    pages = updatedPages,
                    currentPageIndex = updatedPages.lastIndex,
                    selectedStrokeIds = emptySet(),
                    selectedRegionIds = emptySet(),
                    selectedCalligraphyIds = emptySet(),
                )
            }
            refreshUndoRedoFlags()
        }
    }

    fun goToPreviousPage() {
        val idx = _uiState.value.currentPageIndex
        if (idx > 0) selectPage(idx - 1)
    }

    fun goToNextPage() {
        val state = _uiState.value
        if (state.currentPageIndex < state.pages.lastIndex) selectPage(state.currentPageIndex + 1)
    }

    fun selectPage(index: Int) {
        val state = _uiState.value
        if (index !in state.pages.indices || index == state.currentPageIndex) return
        cancelPendingMathJobs()
        _uiState.update {
            it.copy(
                currentPageIndex = index,
                selectedStrokeIds = emptySet(),
                selectedRegionIds = emptySet(),
                selectedCalligraphyIds = emptySet(),
                editingCalligraphyItemId = null,
            )
        }
        refreshUndoRedoFlags()
    }

    // --- Multi-AI Auto-Detect & Pairing ---

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settingsRepository.updateSettings(transform)
    }

    fun autoPairApiKey(apiKey: String, preferredProvider: AiProviderType? = null) {
        _uiState.update { it.copy(connectionTestState = ConnectionTestUiState.Testing) }
        viewModelScope.launch {
            when (val result = mathSolver.autoDetectAndPairKey(apiKey, preferredProvider)) {
                is AutoPairResult.Success -> {
                    val trimmedKey = apiKey.trim()
                    val existing = settings.value.pairedProviders.firstOrNull {
                        it.provider == result.provider
                    }
                    val paired = PairedAiProvider(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        provider = result.provider,
                        apiKey = trimmedKey,
                        fastModelId = result.fastModelId,
                        accuracyModelId = result.accuracyModelId,
                        lastLatencyMs = result.latencyMs,
                        isVerified = true,
                        pairedAt = System.currentTimeMillis(),
                    )
                    settingsRepository.updateSettings { current ->
                        val nextList = current.pairedProviders.filterNot { it.id == paired.id } + paired
                        current.copy(
                            connectionMode = ConnectionMode.CUSTOM_API_KEY,
                            activeProviderId = paired.id,
                            pairedProviders = nextList,
                        )
                    }
                    _uiState.update {
                        it.copy(
                            connectionTestState = ConnectionTestUiState.Success(
                                message = "Paired ${result.provider.displayName} (${result.fastModelId}) · ${result.latencyMs} ms",
                                pairedProvider = paired,
                            ),
                            lastSolveLatencyMs = result.latencyMs,
                            lastSolveProvider = result.provider.badgeShort,
                        )
                    }
                }
                is AutoPairResult.Error -> {
                    _uiState.update {
                        it.copy(connectionTestState = ConnectionTestUiState.Error(result.message))
                    }
                }
            }
        }
    }

    fun selectActiveProvider(providerId: String) {
        settingsRepository.updateSettings { current ->
            val isBuiltin = providerId == BUILTIN_GEMINI_PROVIDER_ID
            current.copy(
                activeProviderId = providerId,
                connectionMode = if (isBuiltin) ConnectionMode.BUILTIN_GEMINI else ConnectionMode.CUSTOM_API_KEY,
            )
        }
    }

    fun removePairedProvider(providerId: String) {
        settingsRepository.updateSettings { current ->
            val remaining = current.pairedProviders.filterNot { it.id == providerId }
            val nextActive = if (current.activeProviderId == providerId) {
                remaining.firstOrNull()?.id ?: BUILTIN_GEMINI_PROVIDER_ID
            } else {
                current.activeProviderId
            }
            current.copy(
                pairedProviders = remaining,
                activeProviderId = nextActive,
                connectionMode = if (nextActive == BUILTIN_GEMINI_PROVIDER_ID) {
                    ConnectionMode.BUILTIN_GEMINI
                } else {
                    ConnectionMode.CUSTOM_API_KEY
                },
            )
        }
    }

    fun resetConnectionTestState() {
        _uiState.update { it.copy(connectionTestState = ConnectionTestUiState.Idle) }
    }

    // --- Custom Personal Handwriting Font Studio ---

    fun saveDrawnHandwritingFont(
        existingId: String?,
        name: String,
        glyphs: Map<String, List<List<PointF>>>,
        strokeWeightScale: Float,
    ) {
        viewModelScope.launch {
            val saved = customFontRepository.saveDrawnFont(existingId, name, glyphs, strokeWeightScale)
            settingsRepository.updateSettings { it.copy(activeCalligraphyFontId = saved.fontId) }
            showToast("Saved '${saved.name}' handwriting font")
        }
    }

    fun importHandwritingFontFile(uri: Uri) {
        viewModelScope.launch {
            val res = customFontRepository.importFontFile(uri)
            res.onSuccess { font ->
                settingsRepository.updateSettings { it.copy(activeCalligraphyFontId = font.fontId) }
                showToast("Imported '${font.name}' font")
            }.onFailure { err ->
                showToast(err.localizedMessage ?: "Failed to import font file")
            }
        }
    }

    fun deleteCustomHandwritingFont(fontId: String) {
        viewModelScope.launch {
            customFontRepository.deleteFont(fontId)
            if (settings.value.activeCalligraphyFontId == fontId) {
                settingsRepository.updateSettings {
                    it.copy(activeCalligraphyFontId = com.example.model.BuiltinCalligraphyFont.GREAT_VIBES.id)
                }
            }
            showToast("Removed custom font")
        }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private fun pushUndoSnapshot(page: NotePageData) {
        val stack = undoStacks.getOrPut(page.id) { ArrayDeque() }
        stack.addLast(PageSnapshot(page.strokes, page.mathRegions, page.calligraphyItems))
        while (stack.size > MAX_HISTORY_DEPTH) {
            stack.removeFirst()
        }
        redoStacks[page.id]?.clear()
    }

    private fun updateCurrentPage(updatedPage: NotePageData, persist: Boolean) {
        _uiState.update { state ->
            val newPages = state.pages.map { if (it.id == updatedPage.id) updatedPage else it }
            val pageUndo = undoStacks[updatedPage.id]?.isNotEmpty() == true
            val pageRedo = redoStacks[updatedPage.id]?.isNotEmpty() == true
            state.copy(
                pages = newPages,
                canUndo = pageUndo,
                canRedo = pageRedo,
            )
        }
        if (persist) {
            savePageAsync(updatedPage)
        }
    }

    private fun upsertRegionOnPage(pageId: String, region: MathRegion, persist: Boolean) {
        var pageToSave: NotePageData? = null
        _uiState.update { state ->
            val newPages = state.pages.map { page ->
                if (page.id != pageId) {
                    page
                } else {
                    val exists = page.mathRegions.any { it.id == region.id }
                    val updatedRegions = if (exists) {
                        page.mathRegions.map { if (it.id == region.id) region else it }
                    } else {
                        page.mathRegions + region
                    }
                    page.copy(mathRegions = updatedRegions).also { pageToSave = it }
                }
            }
            state.copy(pages = newPages)
        }
        if (persist) {
            pageToSave?.let { savePageAsync(it) }
        }
    }

    private fun savePageAsync(page: NotePageData) {
        viewModelScope.launch {
            noteRepository.savePage(page)
        }
    }

    private fun refreshUndoRedoFlags() {
        val pageId = _uiState.value.currentPage?.id ?: return
        _uiState.update {
            it.copy(
                canUndo = undoStacks[pageId]?.isNotEmpty() == true,
                canRedo = redoStacks[pageId]?.isNotEmpty() == true,
            )
        }
    }

    private fun cancelPendingMathJobs() {
        debounceJob?.cancel()
        debounceJob = null
        calligraphyDebounceJob?.cancel()
        calligraphyDebounceJob = null
        pendingCalligraphyStrokeIds.clear()
        activeSolveJobs.values.forEach { it.cancel() }
        activeSolveJobs.clear()
    }
}
