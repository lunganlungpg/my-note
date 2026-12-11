package com.example.ui.viewmodel

import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AutoPairResult
import com.example.ai.GraphEquationsOcrResult
import com.example.ai.HandwritingOcrResult
import com.example.ai.MathSolveResult
import com.example.ai.MathSolverEngine
import com.example.calendar.CalendarDateUtil
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.converter.CurrencyRatesRepository
import com.example.converter.UnitCategory
import com.example.converter.UnitConversionEngine
import com.example.converter.UnitConverterUiState
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.graphing.GraphCurvePalette
import com.example.graphing.GraphPreset
import com.example.graphing.GraphViewport
import com.example.graphing.GraphViewportMath
import com.example.graphing.GraphingInputTab
import com.example.graphing.GraphingUiState
import com.example.graphing.MathExpressionEvaluator
import com.example.graphing.PlottedEquationEntry
import com.example.math.ContextBitmapRenderer
import com.example.math.EqualsSignDetector
import com.example.math.StrokeClusterer
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CalligraphyItem
import com.example.model.ConnectionMode
import com.example.model.CustomHandwritingFont
import com.example.model.DrawingTool
import com.example.model.EraserMode
import com.example.model.GeminiModelOption
import com.example.model.NO_PAIRED_PROVIDER_ID
import com.example.model.MathRegion
import com.example.model.NoteDocument
import com.example.model.NotePageData
import com.example.model.PairedAiProvider
import com.example.model.PaperStyle
import com.example.model.Point
import com.example.model.SolveState
import com.example.model.Stroke
import com.example.model.computeBounds
import com.example.ui.canvas.PageViewportLayout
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
    val dailyDateKey: String? = null,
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
    val scanningProviderId: String? = null,
    val isToolbarCollapsed: Boolean = false,
    val graphing: GraphingUiState = GraphingUiState(),
    val unitConverter: UnitConverterUiState = UnitConverterUiState(),
) {
    val currentPage: NotePageData?
        get() = pages.getOrNull(currentPageIndex)

    val isAnySolving: Boolean
        get() = currentPage?.mathRegions?.any {
            it.state == SolveState.SOLVING
        } == true

    val previewCount: Int
        get() = currentPage?.mathRegions?.count { it.state == SolveState.PREVIEW } ?: 0

    val hasInkStrokes: Boolean
        get() = currentPage?.strokes?.any { !it.isHighlighter && !it.isSolvedInk } == true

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
    private val solvedHashCache = object : LinkedHashMap<String, MathSolveResult.Success>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MathSolveResult.Success>?): Boolean {
            return size > 120
        }
    }

    private val debounceJobs = mutableMapOf<String, Job>()
    private var calligraphyDebounceJob: Job? = null
    private val pendingCalligraphyStrokeIds = mutableListOf<String>()
    private val activeSolveJobs = mutableMapOf<String, Job>()
    private val pendingSaveJobs = mutableMapOf<String, Job>()
    private var graphRecognizeJob: Job? = null
    private var eraserSnapshotPushed = false
    private var lassoMoveSnapshotPushed = false
    private var lastDensity: Float = 2f
    private var lastZoom: Float = 1f
    private var canvasWidthPx: Float = 0f
    private var canvasHeightPx: Float = 0f
    private var lastErrorToastMs: Long = 0L

    private val currencyRatesRepository = CurrencyRatesRepository(appContext)
    private var currencyFetchJob: Job? = null
    private var hasAttemptedLiveFetch = false

    init {
        val snapshot = currencyRatesRepository.loadCachedOrDefault()
        _uiState.update {
            it.copy(
                unitConverter = it.unitConverter.copy(
                    usdRates = snapshot.usdRates,
                    ratesAreLive = snapshot.isLive,
                    ratesStatusLabel = snapshot.sourceLabel,
                    ratesUpdatedAtMs = snapshot.updatedAtMillis,
                ),
            )
        }
        loadOrCreateLatestNote()
    }

    fun updateCanvasViewportSize(widthPx: Float, heightPx: Float, density: Float) {
        if (widthPx > 0f && heightPx > 0f) {
            canvasWidthPx = widthPx
            canvasHeightPx = heightPx
        }
        if (density > 0f) {
            lastDensity = density
        }
    }

    /**
     * Called when the activity returns to the foreground (including after hours/days in Doze).
     * Evicts stale HTTP/2 connections and clears any orphaned in-flight region states.
     */
    fun onAppResumed() {
        mathSolver.resetNetworkConnections()
        val page = _uiState.value.currentPage ?: return
        val hasOrphaned = page.mathRegions.any { reg ->
            (reg.state == SolveState.DEBOUNCING && debounceJobs[reg.id]?.isActive != true) ||
                (reg.state == SolveState.SOLVING && activeSolveJobs[reg.id]?.isActive != true)
        }
        if (hasOrphaned) {
            val cleaned = page.mathRegions.map { reg ->
                val stuckDebouncing = reg.state == SolveState.DEBOUNCING && debounceJobs[reg.id]?.isActive != true
                val stuckSolving = reg.state == SolveState.SOLVING && activeSolveJobs[reg.id]?.isActive != true
                if (stuckDebouncing || stuckSolving) {
                    reg.copy(state = SolveState.ERROR, errorMessage = "Interrupted — tap ? to solve")
                } else {
                    reg
                }
            }
            updateCurrentPage(page.copy(mathRegions = cleaned), persist = false)
        }
    }

    fun loadOrCreateLatestNote() {
        viewModelScope.launch {
            try {
                val doc = noteRepository.getOrCreateLatestNote(settings.value.defaultPaperStyle)
                applyDocument(doc)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed loading latest note", e)
                showToast("Could not load notes storage — creating fresh sheet")
            }
        }
    }

    fun loadNote(noteId: String) {
        viewModelScope.launch {
            try {
                cancelPendingMathJobs()
                val doc = noteRepository.loadNoteDocument(noteId)
                    ?: noteRepository.getOrCreateLatestNote(settings.value.defaultPaperStyle)
                applyDocument(doc)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed loading note $noteId", e)
                showToast("Could not open note")
            }
        }
    }

    fun createAndOpenNewNote() {
        viewModelScope.launch {
            try {
                cancelPendingMathJobs()
                val doc = noteRepository.createNewNote(settings.value.defaultPaperStyle)
                applyDocument(doc)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed creating new note", e)
                showToast("Could not create new note")
            }
        }
    }

    fun openDailyNote(dateKey: String = CalendarDateUtil.todayKey()) {
        viewModelScope.launch {
            try {
                cancelPendingMathJobs()
                val doc = noteRepository.openOrCreateDailyNote(
                    dateKey = dateKey,
                    paperStyle = settings.value.defaultPaperStyle,
                )
                applyDocument(doc)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed opening daily note for $dateKey", e)
                showToast("Could not open daily note")
            }
        }
    }

    fun createAndOpenNoteForDate(dateKey: String) {
        viewModelScope.launch {
            try {
                cancelPendingMathJobs()
                val doc = noteRepository.createNoteForDate(
                    dateKey = dateKey,
                    paperStyle = settings.value.defaultPaperStyle,
                )
                applyDocument(doc)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed creating note for $dateKey", e)
                showToast("Could not create note")
            }
        }
    }

    fun createAndOpenLinkedNote(
        title: String,
        dateKey: String,
        onCreated: (String) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                cancelPendingMathJobs()
                val doc = noteRepository.createNoteForDate(
                    dateKey = dateKey,
                    paperStyle = settings.value.defaultPaperStyle,
                    customTitle = title,
                )
                applyDocument(doc)
                onCreated(doc.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed creating linked note for $dateKey", e)
                showToast("Could not create linked note")
            }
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
                dailyDateKey = doc.dailyDateKey,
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
        val isCustomHandwriting = fontId.startsWith("drawn:") || fontId.startsWith("ttf:")
        settingsRepository.updateSettings { current ->
            current.copy(
                activeCalligraphyFontId = fontId,
                useCalligraphyFontForMath = if (isCustomHandwriting) true else current.useCalligraphyFontForMath,
            )
        }
    }

    fun setAutoCalligraphyEnabled(enabled: Boolean) {
        settingsRepository.updateSettings { it.copy(autoCalligraphyEnabled = enabled) }
    }

    fun setUseCalligraphyFontForMath(enabled: Boolean) {
        settingsRepository.updateSettings { it.copy(useCalligraphyFontForMath = enabled) }
    }

    fun setStylusOnlyMode(enabled: Boolean) {
        settingsRepository.updateSettings { it.copy(stylusOnlyMode = enabled) }
        showToast(if (enabled) "Stylus-only mode on · finger pans page" else "Finger & stylus drawing enabled")
    }

    fun setHoldToSnapShapes(enabled: Boolean) {
        settingsRepository.updateSettings { it.copy(holdToSnapShapes = enabled) }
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

    fun onStrokeStarted(canvasPt: Offset) {
        val state = _uiState.value
        if (state.activeTool == DrawingTool.CALLIGRAPHY) {
            calligraphyDebounceJob?.cancel()
            calligraphyDebounceJob = null
            return
        }
        // Only delay a pending '=' solve if the user started drawing near THAT same equation
        // (e.g., continuing the RHS). Writing elsewhere on the page lets previous '=' solve freely!
        val page = state.currentPage ?: return
        val debouncingNearTouch = page.mathRegions.filter { region ->
            region.state == SolveState.DEBOUNCING &&
                StrokeClusterer.isPointNearEquationLine(
                    x = canvasPt.x,
                    y = canvasPt.y,
                    region = region,
                    allStrokes = page.strokes,
                    density = lastDensity,
                )
        }
        for (region in debouncingNearTouch) {
            debounceJobs.remove(region.id)?.cancel()
        }
    }

    fun onStrokeCompleted(points: List<Point>, density: Float, zoom: Float = 1f) {
        if (points.isEmpty()) return
        lastDensity = density
        lastZoom = zoom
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
            runEqualsDetectionOrEquationUpdate(updatedPage, stroke, density, zoom)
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
                    val fontSizePx = (clusterBounds.height() * 1.08f).coerceIn(40f, 132f)
                    val draftItem = CalligraphyItem(
                        id = UUID.randomUUID().toString(),
                        text = result.text,
                        anchorPoint = PointF(clusterBounds.left, clusterBounds.centerY()),
                        fontSizePx = fontSizePx,
                        colorArgb = inkColor,
                        fontId = fontId,
                        bounds = RectF(clusterBounds),
                    )
                    val fittedLayout = PageViewportLayout.computeCalligraphyLayout(
                        context = appContext,
                        item = draftItem,
                        customFonts = customFonts.value,
                        pageWidthPx = canvasWidthPx,
                        pageHeightPx = canvasHeightPx,
                        density = lastDensity,
                    )
                    val calligraphyItem = draftItem.copy(
                        anchorPoint = PointF(fittedLayout.anchorX, fittedLayout.anchorY),
                        bounds = fittedLayout.bounds,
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
        val safeSize = newFontSizePx.coerceIn(32f, 160f)
        val draftUpdated = existing.copy(
            text = cleanText,
            fontId = newFontId,
            colorArgb = newColorArgb,
            fontSizePx = safeSize,
        )
        val fitted = PageViewportLayout.computeCalligraphyLayout(
            context = appContext,
            item = draftUpdated,
            customFonts = customFonts.value,
            pageWidthPx = canvasWidthPx,
            pageHeightPx = canvasHeightPx,
            density = lastDensity,
        )
        pushUndoSnapshot(page)
        val updatedList = page.calligraphyItems.map {
            if (it.id == itemId) {
                draftUpdated.copy(
                    anchorPoint = PointF(fitted.anchorX, fitted.anchorY),
                    bounds = fitted.bounds,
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
        zoom: Float,
    ) {
        val existingStrokeIds = page.strokes.mapTo(HashSet(page.strokes.size)) { it.id }
        val usedEqualsStrokeIds = page.mathRegions
            .filter { reg ->
                reg.equalsStrokeIds.first in existingStrokeIds &&
                    reg.equalsStrokeIds.second in existingStrokeIds
            }
            .flatMapTo(HashSet()) { listOf(it.equalsStrokeIds.first, it.equalsStrokeIds.second) }

        val detected = EqualsSignDetector.detect(
            allStrokes = page.strokes,
            density = density,
            zoom = zoom,
            usedEqualsStrokeIds = usedEqualsStrokeIds,
        )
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

        // Only extend an actively editable region (DEBOUNCING, SOLVING, PREVIEW, ERROR) — never let
        // ancient IDLE variable definitions from earlier lines/days hijack new strokes.
        val activeRegion = page.mathRegions
            .asReversed()
            .firstOrNull { region ->
                region.state != SolveState.ACCEPTED &&
                    region.state != SolveState.IDLE &&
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
            debounceJobs.remove(regionId)?.cancel()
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
            (baseDebounce * 0.72f).toLong().coerceAtLeast(200L)
        } else {
            baseDebounce
        }

        debounceJobs.remove(regionId)?.cancel()
        debounceJobs[regionId] = viewModelScope.launch {
            delay(adaptiveDebounce)
            debounceJobs.remove(regionId)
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
                        // A bare expression ending at '=' (no RHS) is never a variable definition like 'a = 5'.
                        // If a fast model misclassified it, auto-retry once at high accuracy with full page context.
                        if (!currentRegion.hasRightHandSide && !isRetry) {
                            executeSolveForRegion(
                                pageId = pageId,
                                region = currentRegion,
                                clusterBounds = clusterBounds,
                                model = GeminiModelOption.HYDROGEN,
                                fullPageContext = true,
                                isRetry = true,
                            )
                            return@launch
                        }
                        if (!currentRegion.hasRightHandSide) {
                            upsertRegionOnPage(
                                pageId = pageId,
                                region = currentRegion.copy(
                                    state = SolveState.ERROR,
                                    errorMessage = "Could not evaluate expression — tap ? to retry",
                                ),
                                persist = false,
                            )
                        } else {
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
                    }
                    is MathSolveResult.Error -> {
                        val isFatalConfigOrNetwork = result.message.contains("Pair an AI", ignoreCase = true) ||
                            result.message.contains("Invalid or unauthorized", ignoreCase = true) ||
                            result.message.contains("No internet", ignoreCase = true) ||
                            result.message.contains("rate limit", ignoreCase = true) ||
                            result.message.contains("429") ||
                            result.message.contains("401") ||
                            result.message.contains("403")
                        // Auto-heal vision/context failures once with full page context + high-accuracy model
                        if (!isRetry && !fullPageContext && !isFatalConfigOrNetwork) {
                            executeSolveForRegion(
                                pageId = pageId,
                                region = currentRegion,
                                clusterBounds = clusterBounds,
                                model = GeminiModelOption.HYDROGEN,
                                fullPageContext = true,
                                isRetry = true,
                            )
                            return@launch
                        }
                        upsertRegionOnPage(
                            pageId = pageId,
                            region = currentRegion.copy(
                                state = SolveState.ERROR,
                                errorMessage = result.message,
                            ),
                            persist = false,
                        )
                        val nowElapsed = SystemClock.elapsedRealtime()
                        if (nowElapsed - lastErrorToastMs > 4000L) {
                            lastErrorToastMs = nowElapsed
                            showToast(result.message)
                        }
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

    fun acceptAllPreviewRegions() {
        val page = _uiState.value.currentPage ?: return
        val count = page.mathRegions.count { it.state == SolveState.PREVIEW }
        if (count == 0) return

        pushUndoSnapshot(page)
        val updatedRegions = page.mathRegions.map {
            if (it.state == SolveState.PREVIEW) it.copy(state = SolveState.ACCEPTED) else it
        }
        updateCurrentPage(page.copy(mathRegions = updatedRegions), persist = true)
        showToast(if (count == 1) "Accepted 1 answer" else "Accepted $count answers")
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

    /**
     * Scans the entire current page for any missed/unsolved or errored '=' signs and solves them
     * cleanly with full-page context (staggered slightly to avoid provider burst rate limits).
     */
    fun solveAllEqualsOnPage(density: Float, zoom: Float = 1f) {
        lastDensity = density
        lastZoom = zoom
        val page = _uiState.value.currentPage ?: return
        if (settings.value.activePairedProvider() == null) {
            showToast("Pair an AI API key in Settings first to solve equations")
            return
        }

        val existingStrokeIds = page.strokes.mapTo(HashSet(page.strokes.size)) { it.id }

        // Keep already-solved (ACCEPTED / PREVIEW / active SOLVING) regions intact
        val settledRegions = page.mathRegions.filter { reg ->
            (reg.state == SolveState.ACCEPTED || reg.state == SolveState.PREVIEW || reg.state == SolveState.SOLVING) &&
                reg.equalsStrokeIds.first in existingStrokeIds &&
                reg.equalsStrokeIds.second in existingStrokeIds
        }
        val settledStrokeIds = settledRegions.flatMapTo(HashSet()) {
            listOf(it.equalsStrokeIds.first, it.equalsStrokeIds.second)
        }

        // Collect previously failed / stuck regions to retry
        val retryRegions = page.mathRegions.filter { reg ->
            (reg.state == SolveState.ERROR || reg.state == SolveState.DEBOUNCING) &&
                reg.equalsStrokeIds.first in existingStrokeIds &&
                reg.equalsStrokeIds.second in existingStrokeIds
        }
        val retryStrokeIds = retryRegions.flatMapTo(HashSet()) {
            listOf(it.equalsStrokeIds.first, it.equalsStrokeIds.second)
        }

        // Discover any missed '=' signs across the entire page
        val excludedIds = HashSet<String>(settledStrokeIds.size + retryStrokeIds.size).apply {
            addAll(settledStrokeIds)
            addAll(retryStrokeIds)
        }
        // Also exclude IDLE variable definitions (like 'A = [2 3; 4 5]') that have RHS already
        val idleDefs = page.mathRegions.filter { reg ->
            reg.state == SolveState.IDLE &&
                reg.hasRightHandSide &&
                reg.equalsStrokeIds.first in existingStrokeIds &&
                reg.equalsStrokeIds.second in existingStrokeIds
        }
        idleDefs.forEach {
            excludedIds.add(it.equalsStrokeIds.first)
            excludedIds.add(it.equalsStrokeIds.second)
        }

        val newlyFound = EqualsSignDetector.findAllEquals(
            allStrokes = page.strokes,
            density = density,
            zoom = zoom,
            usedEqualsStrokeIds = excludedIds,
        )

        // Build provisional regions for all targets so StrokeClusterer knows every sibling '=' barrier on the same row
        val pendingTargets = mutableListOf<MathRegion>()
        for (reg in retryRegions) {
            pendingTargets.add(reg)
        }
        for (found in newlyFound) {
            pendingTargets.add(
                MathRegion(
                    id = UUID.randomUUID().toString(),
                    equalsStrokeIds = found.equalsStrokeIds,
                    anchorPoint = found.anchorPoint,
                    lineHeight = found.estimatedLineHeight,
                    state = SolveState.DEBOUNCING,
                ),
            )
        }

        if (pendingTargets.isEmpty()) {
            showToast("No unsolved '=' equations found on this page")
            return
        }

        val allKnownRegions = settledRegions + idleDefs + pendingTargets
        val jobsToLaunch = mutableListOf<Pair<MathRegion, RectF>>()

        for (target in pendingTargets) {
            val cluster = StrokeClusterer.clusterEquation(
                equalsStrokeIds = target.equalsStrokeIds,
                lineHeight = target.lineHeight,
                allStrokes = page.strokes,
                acceptedRegions = allKnownRegions,
                density = density,
            )
            if (cluster.clusteredStrokeIds.size <= 2) continue
            solvedHashCache.remove(cluster.strokeHash)
            val readyRegion = target.copy(
                anchorPoint = cluster.anchorPoint,
                strokeHash = cluster.strokeHash,
                clusteredStrokeIds = cluster.clusteredStrokeIds,
                hasRightHandSide = cluster.hasRightHandSide,
                state = SolveState.SOLVING,
                errorMessage = null,
            )
            upsertRegionOnPage(page.id, readyRegion, persist = false)
            jobsToLaunch.add(readyRegion to cluster.clusterBounds)
        }

        if (jobsToLaunch.isEmpty()) {
            showToast("No unsolved '=' equations found on this page")
            return
        }

        val count = jobsToLaunch.size
        showToast(if (count == 1) "Solving 1 equation…" else "Solving $count equations…")

        viewModelScope.launch {
            jobsToLaunch.forEachIndexed { idx, (region, bounds) ->
                if (idx > 0) delay(160L)
                executeSolveForRegion(
                    pageId = page.id,
                    region = region,
                    clusterBounds = bounds,
                    model = settings.value.defaultModel,
                    fullPageContext = true,
                    isRetry = false,
                )
            }
        }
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

        val mathFontId = if (settings.value.useCalligraphyFontForMath) {
            settings.value.activeCalligraphyFontId
        } else {
            BuiltinCalligraphyFont.CAVEAT.id
        }

        val hitAcceptedRegionIds = page.mathRegions
            .filter { region ->
                if (region.state != SolveState.ACCEPTED && region.state != SolveState.PREVIEW) return@filter false
                val b = PageViewportLayout.computeMathRegionLayout(
                    context = appContext,
                    region = region,
                    mathFontId = mathFontId,
                    customFonts = customFonts.value,
                    pageWidthPx = canvasWidthPx,
                    pageHeightPx = canvasHeightPx,
                    density = lastDensity,
                ).answerBounds
                RectF(b.left - tolerancePx * 0.35f, b.top - tolerancePx * 0.35f, b.right + tolerancePx * 0.35f, b.bottom + tolerancePx * 0.35f)
                    .contains(x, y)
            }
            .map { it.id }
            .toSet()

        val hitCalligraphyIds = page.calligraphyItems
            .filter { item ->
                val b = PageViewportLayout.computeCalligraphyLayout(
                    context = appContext,
                    item = item,
                    customFonts = customFonts.value,
                    pageWidthPx = canvasWidthPx,
                    pageHeightPx = canvasHeightPx,
                    density = lastDensity,
                ).bounds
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
            debounceJobs.remove(reg.id)?.cancel()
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

    fun reSolveLassoSelection(density: Float, zoom: Float = lastZoom) {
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
        val detected = EqualsSignDetector.findEqualsInSubset(selectedStrokes, page.strokes, density, zoom)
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
        val cleanKey = com.example.ai.AiProviderDetector.sanitizeApiKey(apiKey)
        _uiState.update { it.copy(connectionTestState = ConnectionTestUiState.Testing) }
        viewModelScope.launch {
            when (val result = mathSolver.autoDetectAndPairKey(cleanKey, preferredProvider)) {
                is AutoPairResult.Success -> {
                    // Deduplicate by exact API key so users can pair MULTIPLE keys for the same provider!
                    val existing = settings.value.pairedProviders.firstOrNull {
                        it.apiKey == cleanKey
                    }
                    val discoveredModels = result.availableModels.ifEmpty {
                        listOf(result.fastModelId, result.accuracyModelId).distinct()
                    }
                    val paired = PairedAiProvider(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        provider = result.provider,
                        apiKey = cleanKey,
                        label = existing?.label.orEmpty(),
                        fastModelId = result.fastModelId,
                        accuracyModelId = result.accuracyModelId,
                        availableModels = discoveredModels,
                        selectedModelId = existing?.selectedModelId.orEmpty(),
                        lastLatencyMs = result.latencyMs,
                        isVerified = true,
                        pairedAt = System.currentTimeMillis(),
                    )
                    var updatedList: List<PairedAiProvider> = emptyList()
                    settingsRepository.updateSettings { current ->
                        val nextList = if (existing != null) {
                            current.pairedProviders.map { if (it.id == paired.id) paired else it }
                        } else {
                            current.pairedProviders + paired
                        }
                        updatedList = nextList
                        current.copy(
                            connectionMode = ConnectionMode.CUSTOM_API_KEY,
                            activeProviderId = paired.id,
                            pairedProviders = nextList,
                        )
                    }
                    val modelCountLabel = if (discoveredModels.size == 1) {
                        "1 responsive model"
                    } else {
                        "${discoveredModels.size} responsive models"
                    }
                    val keyBadge = paired.shortBadge(updatedList)
                    _uiState.update {
                        it.copy(
                            connectionTestState = ConnectionTestUiState.Success(
                                message = "Paired $keyBadge · $modelCountLabel (${result.fastModelId}) · ${result.latencyMs} ms",
                                pairedProvider = paired,
                            ),
                            lastSolveLatencyMs = result.latencyMs,
                            lastSolveProvider = keyBadge,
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

    fun selectModelForProvider(providerId: String, modelId: String) {
        val cleanModel = modelId.trim()
        settingsRepository.updateSettings { current ->
            val updated = current.pairedProviders.map { prov ->
                if (prov.id == providerId) {
                    if (cleanModel.isEmpty()) {
                        // Reset to Auto (All responsive models)
                        prov.copy(
                            selectedModelId = "",
                            selectedModels = emptyList(),
                            fastModelId = prov.availableModels.firstOrNull() ?: prov.fastModelId,
                        )
                    } else {
                        val existing = prov.effectiveSelectedModels().toMutableList()
                        if (cleanModel in existing) {
                            existing.remove(cleanModel)
                        } else {
                            existing.add(cleanModel)
                        }
                        val nextPrimary = existing.firstOrNull().orEmpty()
                        prov.copy(
                            selectedModelId = nextPrimary,
                            selectedModels = existing,
                            fastModelId = nextPrimary.ifBlank { prov.availableModels.firstOrNull() ?: prov.fastModelId },
                        )
                    }
                } else {
                    prov
                }
            }
            current.copy(pairedProviders = updated)
        }
    }

    fun selectAllFreeModelsForProvider(providerId: String) {
        settingsRepository.updateSettings { current ->
            val updated = current.pairedProviders.map { prov ->
                if (prov.id == providerId) {
                    val freeModels = prov.effectiveAllModels()
                        .filter { com.example.model.FreeModelCatalog.isFreeModel(prov.provider, it) }
                        .distinct()
                    if (freeModels.isNotEmpty()) {
                        prov.copy(
                            selectedModelId = freeModels.first(),
                            selectedModels = freeModels,
                            fastModelId = freeModels.first(),
                        )
                    } else {
                        prov
                    }
                } else {
                    prov
                }
            }
            current.copy(pairedProviders = updated)
        }
    }

    fun scanModelsForProvider(providerId: String) {
        val target = settings.value.pairedProviders.firstOrNull { it.id == providerId } ?: return
        if (_uiState.value.scanningProviderId != null) return
        _uiState.update { it.copy(scanningProviderId = providerId) }
        viewModelScope.launch {
            try {
                when (val scan = mathSolver.discoverResponsiveModels(target.provider, target.apiKey)) {
                    is com.example.ai.ModelScanResult.Success -> {
                        settingsRepository.updateSettings { current ->
                            val updated = current.pairedProviders.map { prov ->
                                if (prov.id == providerId) {
                                    val keptSelected = prov.effectiveSelectedModels()
                                        .filter { it in scan.responsiveModels }
                                    prov.copy(
                                        fastModelId = scan.fastModelId,
                                        accuracyModelId = scan.accuracyModelId,
                                        availableModels = scan.responsiveModels,
                                        selectedModelId = keptSelected.firstOrNull().orEmpty(),
                                        selectedModels = keptSelected,
                                        lastLatencyMs = scan.fastestLatencyMs,
                                    )
                                } else {
                                    prov
                                }
                            }
                            current.copy(pairedProviders = updated)
                        }
                        val count = scan.responsiveModels.size
                        showToast(
                            if (count == 1) {
                                "Found 1 responsive model (${scan.fastModelId})"
                            } else {
                                "Found $count responsive models · fastest: ${scan.fastModelId}"
                            },
                        )
                    }
                    is com.example.ai.ModelScanResult.Error -> {
                        showToast(scan.message)
                    }
                }
            } finally {
                _uiState.update { it.copy(scanningProviderId = null) }
            }
        }
    }

    fun selectActiveProvider(providerId: String) {
        settingsRepository.updateSettings { current ->
            current.copy(
                activeProviderId = providerId,
                connectionMode = ConnectionMode.CUSTOM_API_KEY,
            )
        }
    }

    fun removePairedProvider(providerId: String) {
        settingsRepository.updateSettings { current ->
            val remaining = current.pairedProviders.filterNot { it.id == providerId }
            val nextActive = if (current.activeProviderId == providerId) {
                remaining.firstOrNull()?.id ?: NO_PAIRED_PROVIDER_ID
            } else {
                current.activeProviderId
            }
            current.copy(
                pairedProviders = remaining,
                activeProviderId = nextActive,
                connectionMode = ConnectionMode.CUSTOM_API_KEY,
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
            settingsRepository.updateSettings {
                it.copy(
                    activeCalligraphyFontId = saved.fontId,
                    useCalligraphyFontForMath = true,
                )
            }
            showToast("Saved '${saved.name}' — active for Calligraphy & Math")
        }
    }

    fun importHandwritingFontFile(uri: Uri) {
        viewModelScope.launch {
            val res = customFontRepository.importFontFile(uri)
            res.onSuccess { font ->
                settingsRepository.updateSettings {
                    it.copy(
                        activeCalligraphyFontId = font.fontId,
                        useCalligraphyFontForMath = true,
                    )
                }
                showToast("Imported '${font.name}' — active for Calligraphy & Math")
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

    // --- Interactive 2D Function Graphing Calculator Overlay ---

    fun openGraphOverlay(initialTab: GraphingInputTab? = null) {
        _uiState.update { state ->
            state.copy(
                graphing = state.graphing.copy(
                    isOpen = true,
                    activeTab = initialTab ?: state.graphing.activeTab,
                    statusMessage = null,
                ),
            )
        }
    }

    fun closeGraphOverlay() {
        graphRecognizeJob?.cancel()
        _uiState.update { state ->
            state.copy(
                graphing = state.graphing.copy(
                    isOpen = false,
                    isRecognizingHandwriting = false,
                ),
            )
        }
    }

    fun toggleGraphExpanded() {
        _uiState.update { state ->
            state.copy(graphing = state.graphing.copy(isExpanded = !state.graphing.isExpanded))
        }
    }

    fun selectGraphTab(tab: GraphingInputTab) {
        _uiState.update { state ->
            state.copy(graphing = state.graphing.copy(activeTab = tab))
        }
    }

    fun updateGraphViewport(viewport: GraphViewport) {
        _uiState.update { state ->
            state.copy(graphing = state.graphing.copy(viewport = viewport))
        }
    }

    fun resetGraphViewport() {
        _uiState.update { state ->
            state.copy(graphing = state.graphing.copy(viewport = GraphViewport()))
        }
    }

    fun stepGraphZoom(factor: Double, plotWidthPx: Float, plotHeightPx: Float) {
        _uiState.update { state ->
            val currentVp = state.graphing.viewport
            val nextVp = GraphViewportMath.zoomViewportAroundScreenPoint(
                viewport = currentVp,
                zoomFactor = factor,
                pivotScreenX = if (plotWidthPx > 0f) plotWidthPx * 0.5f else 0f,
                pivotScreenY = if (plotHeightPx > 0f) plotHeightPx * 0.5f else 0f,
                canvasWidthPx = if (plotWidthPx > 0f) plotWidthPx else 600f,
                canvasHeightPx = if (plotHeightPx > 0f) plotHeightPx else 400f,
            )
            state.copy(graphing = state.graphing.copy(viewport = nextVp))
        }
    }

    fun toggleGraphTrace() {
        _uiState.update { state ->
            state.copy(graphing = state.graphing.copy(traceEnabled = !state.graphing.traceEnabled))
        }
    }

    fun toggleGraphKeyPoints() {
        _uiState.update { state ->
            state.copy(graphing = state.graphing.copy(showKeyPoints = !state.graphing.showKeyPoints))
        }
    }

    fun selectGraphEquation(equationId: String) {
        _uiState.update { state ->
            state.copy(graphing = state.graphing.copy(selectedEquationId = equationId))
        }
    }

    fun addGraphEquation(initialText: String = "", fromHandwriting: Boolean = false) {
        _uiState.update { state ->
            val g = state.graphing
            val colorIdx = g.equations.size % GraphCurvePalette.size
            val argb = android.graphics.Color.argb(
                255,
                (GraphCurvePalette[colorIdx].red * 255).toInt(),
                (GraphCurvePalette[colorIdx].green * 255).toInt(),
                (GraphCurvePalette[colorIdx].blue * 255).toInt(),
            )
            val newEntry = PlottedEquationEntry(
                expressionText = initialText,
                colorArgb = argb,
                visible = true,
                fromHandwriting = fromHandwriting,
            )
            val updatedList = g.equations + newEntry
            state.copy(
                graphing = syncGraphParameters(
                    g.copy(
                        equations = updatedList,
                        selectedEquationId = newEntry.id,
                    ),
                ),
            )
        }
    }

    fun updateGraphEquationText(equationId: String, newText: String) {
        _uiState.update { state ->
            val g = state.graphing
            val updated = g.equations.map {
                if (it.id == equationId) it.copy(expressionText = newText) else it
            }
            state.copy(
                graphing = syncGraphParameters(
                    g.copy(
                        equations = updated,
                        selectedEquationId = equationId,
                        statusMessage = null,
                    ),
                ),
            )
        }
    }

    fun toggleGraphEquationVisibility(equationId: String) {
        _uiState.update { state ->
            val g = state.graphing
            val updated = g.equations.map {
                if (it.id == equationId) it.copy(visible = !it.visible) else it
            }
            state.copy(graphing = g.copy(equations = updated))
        }
    }

    fun cycleGraphEquationColor(equationId: String) {
        _uiState.update { state ->
            val g = state.graphing
            val updated = g.equations.map { eq ->
                if (eq.id != equationId) {
                    eq
                } else {
                    val paletteArgb = GraphCurvePalette.map { c ->
                        android.graphics.Color.argb(
                            255,
                            (c.red * 255).toInt(),
                            (c.green * 255).toInt(),
                            (c.blue * 255).toInt(),
                        )
                    }
                    val curIdx = paletteArgb.indexOf(eq.colorArgb)
                    val nextColor = paletteArgb[(curIdx + 1) % paletteArgb.size]
                    eq.copy(colorArgb = nextColor)
                }
            }
            state.copy(graphing = g.copy(equations = updated))
        }
    }

    fun removeGraphEquation(equationId: String) {
        _uiState.update { state ->
            val g = state.graphing
            val remaining = g.equations.filterNot { it.id == equationId }
            val nextSelected = if (g.selectedEquationId == equationId) {
                remaining.lastOrNull()?.id
            } else {
                g.selectedEquationId
            }
            state.copy(
                graphing = syncGraphParameters(
                    g.copy(
                        equations = remaining,
                        selectedEquationId = nextSelected,
                    ),
                ),
            )
        }
    }

    fun setGraphParameter(paramName: String, value: Float) {
        _uiState.update { state ->
            val nextParams = state.graphing.parameters.toMutableMap().apply {
                put(paramName, value.coerceIn(-10f, 10f))
            }
            state.copy(graphing = state.graphing.copy(parameters = nextParams))
        }
    }

    fun applyGraphPreset(preset: GraphPreset) {
        _uiState.update { state ->
            val g = state.graphing
            val selectedId = g.selectedEquationId
            val targetBlank = g.equations.firstOrNull { it.expressionText.isBlank() }
            val updated = when {
                targetBlank != null -> g.equations.map {
                    if (it.id == targetBlank.id) it.copy(expressionText = preset.equation, visible = true) else it
                }
                g.equations.size == 1 && g.equations.first().id == "default_parabola" -> {
                    listOf(g.equations.first().copy(expressionText = preset.equation, visible = true))
                }
                selectedId != null && g.equations.any { it.id == selectedId && it.expressionText == preset.equation } -> g.equations
                else -> {
                    val c = GraphCurvePalette[g.equations.size % GraphCurvePalette.size]
                    val argb = android.graphics.Color.argb(
                        255,
                        (c.red * 255).toInt(),
                        (c.green * 255).toInt(),
                        (c.blue * 255).toInt(),
                    )
                    g.equations + PlottedEquationEntry(
                        expressionText = preset.equation,
                        colorArgb = argb,
                        visible = true,
                    )
                }
            }
            val nextSelected = updated.lastOrNull()?.id ?: selectedId
            state.copy(
                graphing = syncGraphParameters(
                    g.copy(
                        equations = updated,
                        selectedEquationId = nextSelected,
                        statusMessage = null,
                    ),
                ),
            )
        }
    }

    fun scheduleHandwrittenGraphRecognition(strokes: List<Stroke>, debounceMs: Long = 520L) {
        graphRecognizeJob?.cancel()
        if (strokes.isEmpty()) return
        graphRecognizeJob = viewModelScope.launch {
            delay(debounceMs.coerceIn(250L, 1200L))
            recognizeHandwrittenStrokesInternal(strokes, replaceBlankOrDefault = true)
        }
    }

    fun recognizeHandwrittenGraphNow(strokes: List<Stroke>) {
        graphRecognizeJob?.cancel()
        if (strokes.isEmpty()) {
            _uiState.update {
                it.copy(graphing = it.graphing.copy(statusMessage = "Write an equation in the pad first (e.g. y = x²)"))
            }
            return
        }
        graphRecognizeJob = viewModelScope.launch {
            recognizeHandwrittenStrokesInternal(strokes, replaceBlankOrDefault = true)
        }
    }

    fun plotFromCanvasPage(lassoOnly: Boolean = false) {
        val state = _uiState.value
        val page = state.currentPage ?: return
        val strokesToPlot = if (lassoOnly && state.selectedStrokeIds.isNotEmpty()) {
            clearLassoSelection()
            page.strokes.filter { it.id in state.selectedStrokeIds && !it.isHighlighter }
        } else {
            page.strokes.filter { !it.isHighlighter }
        }
        openGraphOverlay(initialTab = GraphingInputTab.EQUATIONS)
        if (strokesToPlot.isEmpty()) {
            _uiState.update {
                it.copy(
                    graphing = it.graphing.copy(
                        statusMessage = "No handwritten strokes on this page yet — write in the Ink Pad or type below",
                    ),
                )
            }
            return
        }
        graphRecognizeJob?.cancel()
        graphRecognizeJob = viewModelScope.launch {
            recognizeHandwrittenStrokesInternal(strokesToPlot, replaceBlankOrDefault = true)
        }
    }

    private suspend fun recognizeHandwrittenStrokesInternal(
        strokes: List<Stroke>,
        replaceBlankOrDefault: Boolean,
    ) {
        if (strokes.isEmpty()) return
        _uiState.update {
            it.copy(
                graphing = it.graphing.copy(
                    isRecognizingHandwriting = true,
                    statusMessage = "Reading handwritten equation…",
                ),
            )
        }
        try {
            val bitmap = withContext(Dispatchers.Default) {
                ContextBitmapRenderer.renderStrokesForHandwriting(
                    strokes = strokes,
                    maxWidthPx = 960,
                    maxHeightPx = 960,
                )
            }
            if (bitmap == null) {
                _uiState.update {
                    it.copy(
                        graphing = it.graphing.copy(
                            isRecognizingHandwriting = false,
                            statusMessage = "Draw clearer strokes to plot",
                        ),
                    )
                }
                return
            }

            val result = try {
                mathSolver.extractGraphEquations(bitmap, settings.value)
            } finally {
                bitmap.recycle()
            }

            when (result) {
                is GraphEquationsOcrResult.Success -> {
                    mergeRecognizedEquationsIntoGraph(
                        recognized = result.equations,
                        providerName = result.providerName,
                        latencyMs = result.latencyMs,
                        replaceBlankOrDefault = replaceBlankOrDefault,
                    )
                }
                is GraphEquationsOcrResult.Error -> {
                    _uiState.update {
                        it.copy(
                            graphing = it.graphing.copy(
                                isRecognizingHandwriting = false,
                                statusMessage = result.message,
                            ),
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Graph handwriting recognition failed", e)
            _uiState.update {
                it.copy(
                    graphing = it.graphing.copy(
                        isRecognizingHandwriting = false,
                        statusMessage = "Could not recognize equation — edit manually below",
                    ),
                )
            }
        }
    }

    private fun mergeRecognizedEquationsIntoGraph(
        recognized: List<String>,
        providerName: String,
        latencyMs: Long,
        replaceBlankOrDefault: Boolean,
    ) {
        _uiState.update { state ->
            val g = state.graphing
            var working = if (replaceBlankOrDefault) {
                g.equations.filterNot {
                    it.id == "default_parabola" || it.expressionText.isBlank()
                }.toMutableList()
            } else {
                g.equations.toMutableList()
            }

            var lastAddedId: String? = g.selectedEquationId
            for (rawEq in recognized) {
                val clean = rawEq.trim()
                if (clean.isEmpty()) continue
                val existingIdx = working.indexOfFirst {
                    MathExpressionEvaluator.normalizeInput(it.expressionText) ==
                        MathExpressionEvaluator.normalizeInput(clean)
                }
                if (existingIdx >= 0) {
                    val existing = working[existingIdx]
                    working[existingIdx] = existing.copy(visible = true, fromHandwriting = true)
                    lastAddedId = existing.id
                } else {
                    val color = GraphCurvePalette[working.size % GraphCurvePalette.size]
                    val argb = android.graphics.Color.argb(
                        255,
                        (color.red * 255).toInt(),
                        (color.green * 255).toInt(),
                        (color.blue * 255).toInt(),
                    )
                    val entry = PlottedEquationEntry(
                        expressionText = clean,
                        colorArgb = argb,
                        visible = true,
                        fromHandwriting = true,
                    )
                    working.add(entry)
                    lastAddedId = entry.id
                }
            }

            val finalList = working.ifEmpty { g.equations }
            val countLabel = if (recognized.size == 1) recognized.first() else "${recognized.size} equations plotted"
            state.copy(
                lastSolveLatencyMs = latencyMs,
                lastSolveProvider = providerName,
                graphing = syncGraphParameters(
                    g.copy(
                        equations = finalList,
                        selectedEquationId = lastAddedId,
                        isRecognizingHandwriting = false,
                        lastRecognitionProvider = providerName,
                        lastRecognitionLatencyMs = latencyMs,
                        statusMessage = "Plotted: $countLabel",
                    ),
                ),
            )
        }
    }

    private fun syncGraphParameters(graphing: GraphingUiState): GraphingUiState {
        val neededParams = linkedSetOf<String>()
        for (eq in graphing.equations) {
            val parsed = eq.parsedEquation ?: continue
            neededParams.addAll(parsed.parameters)
        }
        val nextParams = LinkedHashMap<String, Float>()
        for (p in neededParams) {
            nextParams[p] = graphing.parameters[p] ?: 1.0f
        }
        return graphing.copy(parameters = nextParams)
    }

    // -------------------------------------------------------------------------
    // Compact Bubble Toolbar & Quick-Access Unit Converter
    // -------------------------------------------------------------------------

    fun toggleToolbarCollapsed() {
        _uiState.update { it.copy(isToolbarCollapsed = !it.isToolbarCollapsed) }
    }

    fun setToolbarCollapsed(collapsed: Boolean) {
        _uiState.update { it.copy(isToolbarCollapsed = collapsed) }
    }

    fun openUnitConverter(initialCategory: UnitCategory? = null) {
        var shouldFetchLive = false
        _uiState.update { state ->
            val current = state.unitConverter
            val targetCategory = initialCategory ?: current.category
            val categoryChanged = targetCategory != current.category
            val (defaultFrom, defaultTo) = UnitConversionEngine.defaultUnitPair(targetCategory)
            val nextConverter = current.copy(
                isOpen = true,
                category = targetCategory,
                fromUnitId = if (categoryChanged) defaultFrom else current.fromUnitId,
                toUnitId = if (categoryChanged) defaultTo else current.toUnitId,
            )
            shouldFetchLive = targetCategory == UnitCategory.CURRENCY && !nextConverter.ratesAreLive && !hasAttemptedLiveFetch
            state.copy(unitConverter = nextConverter)
        }
        if (shouldFetchLive) {
            refreshCurrencyRates(silent = true)
        }
    }

    fun closeUnitConverter() {
        _uiState.update { it.copy(unitConverter = it.unitConverter.copy(isOpen = false)) }
    }

    fun selectUnitCategory(category: UnitCategory) {
        var shouldFetchLive = false
        _uiState.update { state ->
            val current = state.unitConverter
            if (current.category == category) return@update state
            val (defaultFrom, defaultTo) = UnitConversionEngine.defaultUnitPair(category)
            val next = current.copy(
                category = category,
                fromUnitId = defaultFrom,
                toUnitId = defaultTo,
            )
            shouldFetchLive = category == UnitCategory.CURRENCY && !next.ratesAreLive && !hasAttemptedLiveFetch
            state.copy(unitConverter = next)
        }
        if (shouldFetchLive) {
            refreshCurrencyRates(silent = true)
        }
    }

    fun updateUnitInput(rawText: String) {
        val cleaned = buildString {
            var hasDot = false
            rawText.forEachIndexed { index, ch ->
                when {
                    ch in '0'..'9' -> append(ch)
                    ch == '.' && !hasDot -> {
                        hasDot = true
                        append(ch)
                    }
                    ch == '-' && index == 0 -> append(ch)
                }
            }
        }.take(18)
        _uiState.update { it.copy(unitConverter = it.unitConverter.copy(inputText = cleaned)) }
    }

    fun negateUnitInput() {
        _uiState.update { state ->
            val current = state.unitConverter.inputText
            val next = when {
                current.startsWith("-") -> current.removePrefix("-")
                current == "0" || current == "0." -> current
                current.isBlank() -> "-"
                else -> "-$current"
            }
            state.copy(unitConverter = state.unitConverter.copy(inputText = next))
        }
    }

    fun selectFromUnit(unitId: String) {
        _uiState.update { state ->
            val uc = state.unitConverter
            val validUnit = UnitConversionEngine.findUnit(uc.category, unitId).id
            val nextTo = if (validUnit == uc.toUnitId && uc.fromUnitId != validUnit) uc.fromUnitId else uc.toUnitId
            state.copy(
                unitConverter = uc.copy(
                    fromUnitId = validUnit,
                    toUnitId = nextTo,
                ),
            )
        }
    }

    fun selectToUnit(unitId: String) {
        _uiState.update { state ->
            val uc = state.unitConverter
            val validUnit = UnitConversionEngine.findUnit(uc.category, unitId).id
            val nextFrom = if (validUnit == uc.fromUnitId && uc.toUnitId != validUnit) uc.toUnitId else uc.fromUnitId
            state.copy(
                unitConverter = uc.copy(
                    fromUnitId = nextFrom,
                    toUnitId = validUnit,
                ),
            )
        }
    }

    fun swapUnits() {
        _uiState.update { state ->
            val uc = state.unitConverter
            state.copy(
                unitConverter = uc.copy(
                    fromUnitId = uc.toUnitId,
                    toUnitId = uc.fromUnitId,
                ),
            )
        }
    }

    fun refreshCurrencyRates(silent: Boolean = false) {
        hasAttemptedLiveFetch = true
        currencyFetchJob?.cancel()
        _uiState.update {
            it.copy(
                unitConverter = it.unitConverter.copy(
                    isRefreshingRates = true,
                    ratesStatusLabel = "Updating exchange rates…",
                ),
            )
        }
        currencyFetchJob = viewModelScope.launch {
            val result = currencyRatesRepository.fetchLiveRates()
            result.onSuccess { snapshot ->
                _uiState.update { state ->
                    state.copy(
                        unitConverter = state.unitConverter.copy(
                            usdRates = snapshot.usdRates,
                            isRefreshingRates = false,
                            ratesAreLive = snapshot.isLive,
                            ratesStatusLabel = snapshot.sourceLabel,
                            ratesUpdatedAtMs = snapshot.updatedAtMillis,
                        ),
                    )
                }
                if (!silent) {
                    showToast("Updated live exchange rates")
                }
            }.onFailure {
                _uiState.update { state ->
                    val uc = state.unitConverter
                    state.copy(
                        unitConverter = uc.copy(
                            isRefreshingRates = false,
                            ratesStatusLabel = if (uc.ratesAreLive) {
                                "Cached exchange rates"
                            } else {
                                "Offline reference rates"
                            },
                        ),
                    )
                }
                if (!silent) {
                    showToast("Offline — using reference exchange rates")
                }
            }
        }
    }

    fun insertUnitConversionToCanvas() {
        val state = _uiState.value
        val page = state.currentPage ?: return
        val equation = state.unitConverter.summaryEquation() ?: return
        val w = if (canvasWidthPx > 0f) canvasWidthPx else 1080f
        val h = if (canvasHeightPx > 0f) canvasHeightPx else 1920f
        val scaleFactor = (lastDensity / 2f).coerceAtLeast(1f)
        val anchorX = w * 0.12f
        val anchorY = (h * 0.26f) + (page.calligraphyItems.size % 6) * (64f * scaleFactor)
        val fontSizePx = (24f * lastDensity).coerceIn(42f, 84f)
        val draft = CalligraphyItem(
            id = UUID.randomUUID().toString(),
            text = equation,
            anchorPoint = PointF(anchorX, anchorY),
            fontSizePx = fontSizePx,
            colorArgb = state.penColorArgb,
            fontId = settings.value.activeCalligraphyFontId,
            bounds = RectF(anchorX, anchorY - fontSizePx, w * 0.88f, anchorY + fontSizePx * 0.35f),
        )
        val fitted = PageViewportLayout.computeCalligraphyLayout(
            context = appContext,
            item = draft,
            customFonts = customFonts.value,
            pageWidthPx = canvasWidthPx,
            pageHeightPx = canvasHeightPx,
            density = lastDensity,
        )
        val finalItem = draft.copy(
            anchorPoint = PointF(fitted.anchorX, fitted.anchorY),
            bounds = fitted.bounds,
        )
        pushUndoSnapshot(page)
        updateCurrentPage(
            page.copy(calligraphyItems = page.calligraphyItems + finalItem),
            persist = true,
        )
        _uiState.update {
            it.copy(
                unitConverter = it.unitConverter.copy(isOpen = false),
            )
        }
        showToast("Added conversion to note")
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
        pendingSaveJobs[page.id]?.cancel()
        pendingSaveJobs[page.id] = viewModelScope.launch {
            delay(150L)
            val latestSnapshot = _uiState.value.pages.firstOrNull { it.id == page.id } ?: page
            noteRepository.savePage(latestSnapshot)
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
        debounceJobs.values.forEach { it.cancel() }
        debounceJobs.clear()
        calligraphyDebounceJob?.cancel()
        calligraphyDebounceJob = null
        pendingCalligraphyStrokeIds.clear()
        activeSolveJobs.values.forEach { it.cancel() }
        activeSolveJobs.clear()
    }
}
