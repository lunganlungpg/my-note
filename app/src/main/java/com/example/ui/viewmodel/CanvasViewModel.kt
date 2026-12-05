package com.example.ui.viewmodel

import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ConnectionTestResult
import com.example.ai.MathSolveResult
import com.example.ai.MathSolverEngine
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.math.ContextBitmapRenderer
import com.example.math.EqualsSignDetector
import com.example.math.StrokeClusterer
import com.example.model.AppSettings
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
private const val MAX_HISTORY_DEPTH = 40

private data class PageSnapshot(
    val strokes: List<Stroke>,
    val mathRegions: List<MathRegion>,
)

sealed interface ConnectionTestUiState {
    data object Idle : ConnectionTestUiState
    data object Testing : ConnectionTestUiState
    data class Success(val message: String) : ConnectionTestUiState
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
    val highlighterColorArgb: Int = 0x66FDE047,
    val highlighterWidthPx: Float = 26f,
    val eraserMode: EraserMode = EraserMode.STROKE,
    val eraserSizeDp: Float = 22f,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val selectedStrokeIds: Set<String> = emptySet(),
    val selectedRegionIds: Set<String> = emptySet(),
    val isRetryingHighAccuracy: Boolean = false,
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
        get() = selectedStrokeIds.isNotEmpty() || selectedRegionIds.isNotEmpty()
}

class CanvasViewModel(
    private val appContext: Context,
    private val noteRepository: NoteRepository,
    private val settingsRepository: EncryptedSettingsRepository,
    private val mathSolver: MathSolverEngine,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settings

    private val _uiState = MutableStateFlow(CanvasUiState())
    val uiState: StateFlow<CanvasUiState> = _uiState.asStateFlow()

    private val undoStacks = mutableMapOf<String, ArrayDeque<PageSnapshot>>()
    private val redoStacks = mutableMapOf<String, ArrayDeque<PageSnapshot>>()
    private val solvedHashCache = mutableMapOf<String, MathSolveResult.Success>()

    private var debounceJob: Job? = null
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
            )
        }
    }

    fun selectTool(tool: DrawingTool) {
        _uiState.update { state ->
            state.copy(
                activeTool = tool,
                selectedStrokeIds = if (tool == DrawingTool.LASSO) state.selectedStrokeIds else emptySet(),
                selectedRegionIds = if (tool == DrawingTool.LASSO) state.selectedRegionIds else emptySet(),
            )
        }
    }

    fun setPenColor(argb: Int) {
        _uiState.update { it.copy(penColorArgb = argb, activeTool = DrawingTool.PEN) }
    }

    fun setPenWidth(widthPx: Float) {
        _uiState.update { it.copy(penWidthPx = widthPx.coerceIn(2f, 22f)) }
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
        // Algorithm B: Cancel any running debounce timer immediately when user resumes drawing.
        debounceJob?.cancel()
        debounceJob = null
    }

    fun onStrokeCompleted(points: List<Point>, density: Float) {
        if (points.isEmpty()) return
        lastDensity = density
        val state = _uiState.value
        val page = state.currentPage ?: return

        val isHighlighter = state.activeTool == DrawingTool.HIGHLIGHTER
        val stroke = Stroke(
            id = UUID.randomUUID().toString(),
            points = points,
            color = if (isHighlighter) state.highlighterColorArgb else state.penColorArgb,
            width = if (isHighlighter) state.highlighterWidthPx else state.penWidthPx,
            bounds = computeBounds(points),
            isSolvedInk = false,
            isHighlighter = isHighlighter,
        )

        pushUndoSnapshot(page)
        val updatedStrokes = page.strokes + stroke
        val updatedPage = page.copy(strokes = updatedStrokes)
        updateCurrentPage(updatedPage, persist = true)

        if (!isHighlighter && settings.value.autoSolveEnabled) {
            runEqualsDetectionOrEquationUpdate(updatedPage, stroke, density)
        }
    }

    private fun runEqualsDetectionOrEquationUpdate(
        page: NotePageData,
        latestStroke: Stroke,
        density: Float,
    ) {
        // 1. Check if the last two strokes just formed a new '=' sign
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

        // 2. Otherwise check if the user just wrote the RHS (e.g. '= 0', '= 7', '= 2x + 1')
        // or edited the LHS of an existing non-ACCEPTED equation on the same horizontal line!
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

        // Require at least one stroke besides the '=' sign itself
        if (cluster.clusteredStrokeIds.size <= 2) return

        // Algorithm B: Deduplication check via strokeHash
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

        val debounceDelayMs = settings.value.debounceMs
        debounceJob?.cancel()
        debounceJob = viewModelScope.launch {
            delay(debounceDelayMs)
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
                val bitmap = withContext(Dispatchers.Default) {
                    ContextBitmapRenderer.renderContextBitmap(
                        context = appContext,
                        allStrokes = latestPage.strokes,
                        acceptedRegions = latestPage.mathRegions,
                        equalsStrokeIds = currentRegion.equalsStrokeIds,
                        clusterBounds = clusterBounds,
                        lineHeight = currentRegion.lineHeight,
                        fullPageContext = fullPageContext,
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
                    mathSolver.solve(bitmap, model, settings.value)
                } finally {
                    bitmap.recycle()
                }

                // Ensure the region wasn't erased while solving
                val pageAfterSolve = _uiState.value.pages.firstOrNull { it.id == pageId } ?: return@launch
                val stillExists = pageAfterSolve.mathRegions.any { it.id == currentRegion.id }
                if (!stillExists) return@launch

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
                            ),
                            persist = true,
                        )
                    }
                    is MathSolveResult.Definition -> {
                        // Pure assignment (e.g. a = 5 or A = [[1,2],[3,4]]): keep quietly without an error badge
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
        // Always retry with high-accuracy gemini-4-hydrogen & full-page context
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

        if (affectedStrokeIds.isEmpty() && hitAcceptedRegionIds.isEmpty()) return

        if (!eraserSnapshotPushed) {
            pushUndoSnapshot(page)
            eraserSnapshotPushed = true
        }

        // Erase / Edit Invalidation: remove any MathRegion whose '=' or clustered strokes were erased/trimmed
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

        updateCurrentPage(
            page.copy(strokes = remainingStrokes, mathRegions = remainingRegions),
            persist = true,
        )
    }

    fun onEraserEnded() {
        eraserSnapshotPushed = false
    }

    // --- Freeform Lasso Selection: Select, Move, Delete, Re-solve ---

    fun completeLassoPolygon(polygon: List<PointF>) {
        val page = _uiState.value.currentPage ?: return
        val selectedStrokes = StrokeClusterer.selectStrokesInPolygon(polygon, page.strokes)
        val selectedRegions = StrokeClusterer.selectRegionsInPolygon(polygon, page.mathRegions)
        _uiState.update {
            it.copy(
                selectedStrokeIds = selectedStrokes,
                selectedRegionIds = selectedRegions,
            )
        }
    }

    fun clearLassoSelection() {
        _uiState.update {
            it.copy(selectedStrokeIds = emptySet(), selectedRegionIds = emptySet())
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

        val updatedStrokes = page.strokes.map { stroke ->
            if (stroke.id in movedStrokeIds) stroke.translated(dx, dy) else stroke
        }
        val updatedRegions = page.mathRegions.map { region ->
            val equalsMoved = region.equalsStrokeIds.first in movedStrokeIds ||
                region.equalsStrokeIds.second in movedStrokeIds
            if (region.id in movedRegionIds || equalsMoved) {
                region.translated(dx, dy)
            } else {
                region
            }
        }
        updateCurrentPage(
            page.copy(strokes = updatedStrokes, mathRegions = updatedRegions),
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

        val remainingStrokes = page.strokes.filterNot { it.id in delStrokes }
        val remainingRegions = page.mathRegions.filterNot { region ->
            region.id in delRegions ||
                region.equalsStrokeIds.first in delStrokes ||
                region.equalsStrokeIds.second in delStrokes ||
                region.clusteredStrokeIds.any { it in delStrokes }
        }
        updateCurrentPage(
            page.copy(strokes = remainingStrokes, mathRegions = remainingRegions),
            persist = true,
        )
        clearLassoSelection()
    }

    fun reSolveLassoSelection(density: Float) {
        val state = _uiState.value
        val page = state.currentPage ?: return
        if (!state.hasLassoSelection) return

        // 1. Check if an existing MathRegion is selected or overlaps selected strokes
        val targetRegion = page.mathRegions.firstOrNull { reg ->
            reg.id in state.selectedRegionIds ||
                reg.equalsStrokeIds.first in state.selectedStrokeIds ||
                reg.equalsStrokeIds.second in state.selectedStrokeIds ||
                reg.clusteredStrokeIds.any { it in state.selectedStrokeIds }
        }

        if (targetRegion != null) {
            clearLassoSelection()
            // Unlock if accepted so user can re-solve cleanly
            val unlocked = targetRegion.copy(state = SolveState.SOLVING)
            upsertRegionOnPage(page.id, unlocked, persist = false)
            retryMathRegion(targetRegion.id)
            return
        }

        // 2. Otherwise scan selected strokes for a geometric '=' sign pair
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
        if (page.strokes.isEmpty() && page.mathRegions.isEmpty()) return
        cancelPendingMathJobs()
        pushUndoSnapshot(page)
        solvedHashCache.clear()
        updateCurrentPage(
            page.copy(strokes = emptyList(), mathRegions = emptyList()),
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
        redoStack.addLast(PageSnapshot(page.strokes, page.mathRegions))

        val previous = undoStack.removeLast()
        updateCurrentPage(
            page.copy(strokes = previous.strokes, mathRegions = previous.mathRegions),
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
        undoStack.addLast(PageSnapshot(page.strokes, page.mathRegions))

        val next = redoStack.removeLast()
        updateCurrentPage(
            page.copy(strokes = next.strokes, mathRegions = next.mathRegions),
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
            )
        }
        refreshUndoRedoFlags()
    }

    // --- Settings & Test Connection ---

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settingsRepository.updateSettings(transform)
    }

    fun testCustomApiKeyConnection(apiKey: String, model: GeminiModelOption) {
        _uiState.update { it.copy(connectionTestState = ConnectionTestUiState.Testing) }
        viewModelScope.launch {
            when (val result = mathSolver.testCustomApiKey(apiKey, model)) {
                is ConnectionTestResult.Success -> {
                    _uiState.update {
                        it.copy(
                            connectionTestState = ConnectionTestUiState.Success(
                                "Connected to ${result.modelId} (${result.latencyMs} ms)",
                            ),
                        )
                    }
                }
                is ConnectionTestResult.Error -> {
                    _uiState.update {
                        it.copy(connectionTestState = ConnectionTestUiState.Error(result.message))
                    }
                }
            }
        }
    }

    fun resetConnectionTestState() {
        _uiState.update { it.copy(connectionTestState = ConnectionTestUiState.Idle) }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private fun pushUndoSnapshot(page: NotePageData) {
        val stack = undoStacks.getOrPut(page.id) { ArrayDeque() }
        stack.addLast(PageSnapshot(page.strokes, page.mathRegions))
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
        activeSolveJobs.values.forEach { it.cancel() }
        activeSolveJobs.clear()
    }
}
