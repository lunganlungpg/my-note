package com.example.ui.viewmodel

import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiFailure
import com.example.ai.AiProviderDetector
import com.example.ai.AutoPairResult
import com.example.ai.HandwritingOcrResult
import com.example.ai.MathSolveResult
import com.example.ai.MathSolverEngine
import com.example.ai.ModelScanResult
import com.example.ai.NoteLength
import com.example.calendar.CalendarDateUtil
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.converter.ConverterController
import com.example.converter.CurrencyRatesRepository
import com.example.data.PageSaveQueue
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.graphing.GraphController
import com.example.math.ClusterResult
import com.example.math.ContextBitmapRenderer
import com.example.math.EqualsSignDetector
import com.example.math.StrokeClusterer
import com.example.math.StrokeEraser
import com.example.model.AiNote
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CalligraphyItem
import com.example.model.CustomHandwritingFont
import com.example.model.DrawingTool
import com.example.model.EraserMode
import com.example.model.FreeModelCatalog
import com.example.model.MathRegion
import com.example.model.NO_PAIRED_PROVIDER_ID
import com.example.model.NoteDocument
import com.example.model.NotePageData
import com.example.model.PageSpace
import com.example.model.PairedAiProvider
import com.example.model.PaperStyle
import com.example.model.PenPreferences
import com.example.model.Point
import com.example.model.SolveState
import com.example.model.Stroke
import com.example.model.computeBounds
import com.example.model.include
import com.example.model.scaledAbout
import com.example.render.AnswerLayout
import com.example.render.NoteLayout
import com.example.render.PageFonts
import com.example.ui.canvas.Viewport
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
import kotlin.math.min

private const val TAG = "CanvasViewModel"
private const val MAX_UNDO_STEPS = 100
private const val DENSITY = PageSpace.REFERENCE_DENSITY

sealed interface ConnectionTestUiState {
    data object Idle : ConnectionTestUiState
    data object Testing : ConnectionTestUiState
    data class Success(val message: String, val pairedProvider: PairedAiProvider? = null) : ConnectionTestUiState
    data class Error(val message: String) : ConnectionTestUiState
}

enum class MessageAction(val label: String) {
    ADD_KEY("Add a key"),
    RESTORE_PAGE("Undo"),
    WRITE_WITH_FINGER("Use finger"),
}

/** A short note at the bottom of the screen, optionally with one button. */
data class UiMessage(val text: String, val action: MessageAction? = null, val id: String = UUID.randomUUID().toString())

/** Text being typed. [itemId] is null for new text. */
data class TextDraft(
    val itemId: String?,
    val x: Float,
    val y: Float,
    val text: String,
    val fontId: String,
    val colorArgb: Int,
    val fontSize: Float,
)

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
    val pen: PenPreferences = PenPreferences(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val hasClipboard: Boolean = false,
    val openAnswerId: String? = null,
    val textDraft: TextDraft? = null,
    val isConvertingText: Boolean = false,
    val message: UiMessage? = null,
    val connectionTestState: ConnectionTestUiState = ConnectionTestUiState.Idle,
    val scanningProviderId: String? = null,
    /** Asks the canvas to scroll to something that was just added. */
    val reveal: RectF? = null,
) {
    val currentPage: NotePageData? get() = pages.getOrNull(currentPageIndex)
    val isAnySolving: Boolean get() = currentPage?.mathRegions?.any { it.state == SolveState.SOLVING } == true
    val suggestionCount: Int get() = currentPage?.mathRegions?.count { it.state == SolveState.PREVIEW } ?: 0
    val openAnswer: MathRegion? get() = openAnswerId?.let { id -> currentPage?.mathRegions?.firstOrNull { it.id == id } }

    val inkColor: Int
        get() = when (activeTool) {
            DrawingTool.HIGHLIGHTER -> pen.highlighterColor
            DrawingTool.CALLIGRAPHY -> pen.calligraphyColor
            else -> pen.penColor
        }
    val inkWidth: Float
        get() = when (activeTool) {
            DrawingTool.HIGHLIGHTER -> pen.highlighterWidth
            DrawingTool.CALLIGRAPHY -> pen.calligraphyWidth
            else -> pen.penWidth
        }
}

private class Snapshot(val strokes: List<Stroke>, val regions: List<MathRegion>, val texts: List<CalligraphyItem>)

private class History {
    val undo = ArrayDeque<Snapshot>()
    val redo = ArrayDeque<Snapshot>()
}

private class Clipboard(val strokes: List<Stroke>, val regions: List<MathRegion>, val texts: List<CalligraphyItem>)

class CanvasViewModel(
    private val appContext: Context,
    private val noteRepository: NoteRepository,
    private val settingsRepository: EncryptedSettingsRepository,
    private val customFontRepository: CustomHandwritingFontRepository,
    private val mathSolver: MathSolverEngine,
    private val saveQueue: PageSaveQueue,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settings
    val customFonts: StateFlow<List<CustomHandwritingFont>> = customFontRepository.customFonts
    val graph = GraphController(viewModelScope, mathSolver) { settings.value }
    val converter = ConverterController(viewModelScope, CurrencyRatesRepository(appContext)) { showMessage(it) }

    private val _uiState = MutableStateFlow(CanvasUiState(pen = settings.value.pen))
    val uiState: StateFlow<CanvasUiState> = _uiState.asStateFlow()

    private val histories = HashMap<String, History>()
    private val viewports = HashMap<String, Viewport>()
    private var visibleArea: RectF? = null
    private var clipboard: Clipboard? = null
    private var deletedPage: Pair<NotePageData, Int>? = null

    /** Equations waiting for the pen to pause, and equations the AI is working on, by region id. */
    private val waiting = HashMap<String, Job>()
    private val solving = HashMap<String, Job>()
    private val answerCache = object : LinkedHashMap<String, MathSolveResult>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MathSolveResult>?) = size > 120
    }

    private var textTimer: Job? = null
    private val unconvertedStrokes = mutableListOf<String>()
    private var erasingRemembered = false
    private var keySuggested = false
    private var lastProblemAt = 0L

    init {
        this.saveQueue.onError = { error ->
            Log.e(TAG, "A page could not be saved", error)
            showMessage("Couldn't save your last changes. Check that your phone has free space.")
        }
        openLatestNote()
    }

    override fun onCleared() {
        super.onCleared()
        saveQueue.onError = null
    }

    // --- Messages ---

    fun showMessage(text: String, action: MessageAction? = null) =
        _uiState.update { it.copy(message = UiMessage(text, action)) }

    fun dismissMessage(id: String) = _uiState.update { if (it.message?.id == id) it.copy(message = null) else it }

    fun onMessageAction(action: MessageAction) {
        when (action) {
            MessageAction.RESTORE_PAGE -> restoreDeletedPage()
            MessageAction.WRITE_WITH_FINGER -> updateSettings { it.copy(stylusOnlyMode = false) }
            MessageAction.ADD_KEY -> Unit // handled by the screen, which opens Settings
        }
    }

    /** Problems with the connection tend to repeat; say it once, not for every equation. */
    private fun showProblem(text: String) {
        val now = System.currentTimeMillis()
        if (now - lastProblemAt < 6_000 && _uiState.value.message?.text == text) return
        lastProblemAt = now
        showMessage(text)
    }

    // --- Opening notes ---

    private var opening: Job? = null

    private fun open(what: String, load: suspend () -> NoteDocument?) {
        opening?.cancel()
        // The old page goes at once, so it is never seen under another note's name
        _uiState.update { it.copy(isLoaded = false) }
        opening = viewModelScope.launch {
            try {
                stopWorkingOnThisNote()
                saveQueue.flush()
                val document = load() ?: noteRepository.getOrCreateLatestNote(settings.value.defaultPaperStyle)
                show(document)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Could not open $what", e)
                _uiState.update { it.copy(isLoaded = it.pages.isNotEmpty()) }
                showMessage("Couldn't open $what.")
            }
        }
    }

    fun openLatestNote() = open("your notes") { noteRepository.getOrCreateLatestNote(settings.value.defaultPaperStyle) }
    fun loadNote(noteId: String) = open("that note") { noteRepository.loadNoteDocument(noteId) }
    fun createAndOpenNewNote() = open("a new note") { noteRepository.createNewNote(settings.value.defaultPaperStyle) }
    fun openDailyNote(dateKey: String = CalendarDateUtil.todayKey()) =
        open("the note for that day") { noteRepository.openOrCreateDailyNote(dateKey, settings.value.defaultPaperStyle) }
    fun createAndOpenNoteForDate(dateKey: String) =
        open("a new note") { noteRepository.createNoteForDate(dateKey, settings.value.defaultPaperStyle) }

    /** Called when coming back from another screen, where the open note may have been deleted or renamed. */
    fun refreshOpenNote() {
        if (opening?.isActive == true) return
        val id = _uiState.value.noteId
        if (id.isEmpty()) {
            openLatestNote()
        } else {
            viewModelScope.launch {
                if (!noteRepository.noteExists(id)) openLatestNote()
                else noteRepository.titleOf(id)?.let { title -> _uiState.update { if (it.noteId == id) it.copy(title = title) else it } }
            }
        }
    }

    /** Reads the open note again after a backup may have replaced it. */
    fun reloadOpenNote() {
        val id = _uiState.value.noteId
        if (id.isNotEmpty()) loadNote(id)
    }

    private fun show(document: NoteDocument) {
        histories.clear()
        answerCache.clear()
        _uiState.update {
            it.copy(
                isLoaded = true, noteId = document.id, title = document.title, createdAt = document.createdAt,
                dailyDateKey = document.dailyDateKey, paperStyle = document.paperStyle, pages = document.pages,
                currentPageIndex = document.lastPageIndex.coerceIn(0, document.pages.lastIndex),
                canUndo = false, canRedo = false, selectedIds = emptySet(), openAnswerId = null, textDraft = null, reveal = null,
            )
        }
        if (document.pages.any { it.isUnreadable }) {
            showMessage("One page was damaged and could not be read. A copy of its data was kept on this phone.")
        }
    }

    private fun stopWorkingOnThisNote() {
        (waiting.values + solving.values).forEach { it.cancel() }
        waiting.clear()
        solving.clear()
        textTimer?.cancel()
        unconvertedStrokes.clear()
    }

    /** The app is leaving the screen: store everything now. */
    suspend fun saveNow(): Boolean = saveQueue.flush()

    fun onAppResumed() {
        mathSolver.resetNetworkConnections()
        resumeWaitingEquations()
        refreshOldModelLists()
    }

    /** What the PDF exporter needs, with every recent stroke included. */
    fun currentDocument(): NoteDocument = _uiState.value.let { s ->
        NoteDocument(
            id = s.noteId, title = s.title, createdAt = s.createdAt, updatedAt = System.currentTimeMillis(),
            paperStyle = s.paperStyle, pages = s.pages, dailyDateKey = s.dailyDateKey, lastPageIndex = s.currentPageIndex,
        )
    }

    fun pageFonts(): PageFonts = PageFonts.of(settings.value, customFonts.value)

    fun renameCurrentNote(newTitle: String) {
        val id = _uiState.value.noteId.ifEmpty { return }
        val clean = newTitle.trim().ifEmpty { NoteRepository.formatDefaultNoteTitle(System.currentTimeMillis()) }
        _uiState.update { it.copy(title = clean) }
        viewModelScope.launch { noteRepository.renameNote(id, clean) }
    }

    fun setPaperStyle(style: PaperStyle) {
        val id = _uiState.value.noteId
        _uiState.update { it.copy(paperStyle = style) }
        updateSettings { it.copy(defaultPaperStyle = style) }
        if (id.isNotEmpty()) viewModelScope.launch { noteRepository.updatePaperStyle(id, style) }
    }

    // --- Tools ---

    fun selectTool(tool: DrawingTool) {
        if (tool != DrawingTool.CALLIGRAPHY) convertWaitingTextNow()
        _uiState.update {
            it.copy(activeTool = tool, selectedIds = if (tool == DrawingTool.LASSO) it.selectedIds else emptySet(), openAnswerId = null)
        }
    }

    private fun updatePen(transform: (PenPreferences) -> PenPreferences) {
        val next = transform(_uiState.value.pen)
        _uiState.update { it.copy(pen = next) }
        settingsRepository.updateSettings { it.copy(pen = next) }
    }

    /** Changes the colour of the selected tool, or of the selection when something is selected. */
    fun setInkColor(argb: Int) {
        val state = _uiState.value
        if (state.selectedIds.isNotEmpty()) return recolourSelection(argb)
        when (state.activeTool) {
            DrawingTool.HIGHLIGHTER -> updatePen { it.copy(highlighterColor = argb) }
            DrawingTool.CALLIGRAPHY -> updatePen { it.copy(calligraphyColor = argb) }
            else -> updatePen { it.copy(penColor = argb) }
        }
    }

    fun addCustomColor(argb: Int) {
        updatePen { it.copy(customColors = (listOf(argb) + it.customColors.filter { c -> c != argb }).take(6)) }
        setInkColor(if (_uiState.value.activeTool == DrawingTool.HIGHLIGHTER) (argb and 0x00FFFFFF) or 0x66000000 else argb)
    }

    fun setInkWidth(width: Float) = when (_uiState.value.activeTool) {
        DrawingTool.HIGHLIGHTER -> updatePen { it.copy(highlighterWidth = width.coerceIn(12f, 80f)) }
        DrawingTool.CALLIGRAPHY -> updatePen { it.copy(calligraphyWidth = width.coerceIn(4f, 40f)) }
        else -> updatePen { it.copy(penWidth = width.coerceIn(1.5f, 24f)) }
    }

    fun setEraserMode(mode: EraserMode) = updatePen { it.copy(eraserMode = mode) }
    fun setEraserSize(sizeDp: Float) = updatePen { it.copy(eraserSizeDp = sizeDp.coerceIn(4f, 48f)) }

    // --- Changing a page ---

    private fun page(id: String): NotePageData? = _uiState.value.pages.firstOrNull { it.id == id }

    private fun putPage(page: NotePageData, save: Boolean = true) {
        _uiState.update { s -> s.copy(pages = s.pages.map { if (it.id == page.id) page else it }) }
        if (save) saveQueue.submit(page)
        refreshHistoryFlags()
    }

    private fun NotePageData.snapshot() = Snapshot(
        strokes, mathRegions.mapNotNull { if (!it.state.isInFlight) it else if (it.note != null) it.copy(state = SolveState.ACCEPTED) else null }, calligraphyItems,
    )

    /** Call before a change that the user can undo. */
    private fun remember(page: NotePageData) {
        val history = histories.getOrPut(page.id) { History() }
        history.undo.addLast(page.snapshot())
        while (history.undo.size > MAX_UNDO_STEPS) history.undo.removeFirst()
        history.redo.clear()
    }

    private fun refreshHistoryFlags() {
        val history = _uiState.value.currentPage?.let { histories[it.id] }
        val undo = history?.undo?.isNotEmpty() == true
        val redo = history?.redo?.isNotEmpty() == true
        _uiState.update { if (it.canUndo == undo && it.canRedo == redo) it else it.copy(canUndo = undo, canRedo = redo) }
    }

    fun undo() = step { it.undo to it.redo }
    fun redo() = step { it.redo to it.undo }

    private fun step(stacks: (History) -> Pair<ArrayDeque<Snapshot>, ArrayDeque<Snapshot>>) {
        val page = _uiState.value.currentPage ?: return
        val (from, to) = stacks(histories[page.id] ?: return)
        val target = from.removeLastOrNull() ?: return
        to.addLast(page.snapshot())
        textTimer?.cancel()
        unconvertedStrokes.clear()
        // Equations being solved right now carry on if their equals sign is still there; the rest stop
        val ids = target.strokes.mapTo(HashSet()) { it.id }
        val known = target.regions.mapTo(HashSet()) { it.id }
        val (keep, stop) = page.mathRegions.filter { it.state.isInFlight && it.id !in known }
            .partition { it.equalsStrokeIds.first in ids && it.equalsStrokeIds.second in ids }
        (stop.map { it.id } + known).forEach(::stopSolving)
        putPage(page.copy(strokes = target.strokes, mathRegions = target.regions + keep, calligraphyItems = target.texts))
        _uiState.update { it.copy(selectedIds = emptySet(), openAnswerId = null) }
    }

    // --- Drawing ---

    fun onStrokeStarted(x: Float, y: Float) {
        val page = _uiState.value.currentPage ?: return
        if (_uiState.value.activeTool == DrawingTool.CALLIGRAPHY) textTimer?.cancel()
        // Still writing on this line? Then hold back until the pen pauses again.
        for (region in page.mathRegions) {
            if (region.state == SolveState.DEBOUNCING && StrokeClusterer.isPointNearEquationLine(x, y, region, page.strokes, DENSITY)) {
                waiting.remove(region.id)?.cancel()
            }
        }
    }

    /** The pen is off the page. Any equation that was held back gets its turn. */
    fun onWritingPaused() {
        resumeWaitingEquations()
        if (unconvertedStrokes.isNotEmpty() && textTimer?.isActive != true) startTextTimer()
    }

    private fun resumeWaitingEquations() {
        for (page in _uiState.value.pages) for (region in page.mathRegions) {
            when (region.state) {
                SolveState.DEBOUNCING -> if (waiting[region.id]?.isActive != true) startTimer(page.id, region.id)
                SolveState.SOLVING -> if (solving[region.id]?.isActive != true) {
                    val next = if (region.note != null) region.copy(state = SolveState.ACCEPTED) else region.copy(state = SolveState.ERROR, errorMessage = "This was interrupted.")
                    putRegion(page.id, next, save = false)
                }
                else -> Unit
            }
        }
    }

    fun onStrokeCompleted(points: List<Point>, zoom: Float = 1f) {
        if (points.isEmpty()) return
        val state = _uiState.value
        val page = state.currentPage ?: return
        val stroke = Stroke(
            id = UUID.randomUUID().toString(),
            points = points,
            color = state.inkColor,
            width = state.inkWidth,
            bounds = computeBounds(points),
            isHighlighter = state.activeTool == DrawingTool.HIGHLIGHTER,
            isCalligraphy = state.activeTool == DrawingTool.CALLIGRAPHY,
        )
        remember(page)
        val updated = page.copy(strokes = page.strokes + stroke)
        putPage(updated)
        when {
            stroke.isCalligraphy -> if (settings.value.autoCalligraphyEnabled) queueForText(updated, stroke)
            !stroke.isHighlighter && settings.value.autoSolveEnabled -> considerSolving(updated, stroke, zoom)
        }
    }

    // --- Solving ---

    private fun considerSolving(page: NotePageData, stroke: Stroke, zoom: Float) {
        val present = page.strokes.mapTo(HashSet(page.strokes.size)) { it.id }
        val used = page.mathRegions
            .filter { it.equalsStrokeIds.first in present && it.equalsStrokeIds.second in present }
            .flatMapTo(HashSet()) { listOf(it.equalsStrokeIds.first, it.equalsStrokeIds.second) }
        val found = EqualsSignDetector.detect(page.strokes, DENSITY, zoom, used)
        if (found != null) {
            schedule(page, UUID.randomUUID().toString(), found.equalsStrokeIds, found.estimatedLineHeight)
            return
        }
        val region = page.mathRegions.asReversed().firstOrNull { continues(stroke, it, page) } ?: return
        schedule(page, region.id, region.equalsStrokeIds, region.lineHeight)
    }

    /** Does this stroke add to or correct an equation that is not settled yet? */
    private fun continues(stroke: Stroke, region: MathRegion, page: NotePageData): Boolean {
        if (region.state == SolveState.ACCEPTED || region.state == SolveState.IDLE) return false
        if (region.state == SolveState.PREVIEW) {
            // Writing further along the line, past the answer, starts something new
            val answer = AnswerLayout.place(appContext, region, pageFonts().mathFontId, customFonts.value).bounds
            if (stroke.bounds.left > answer.right - region.lineHeight * 0.15f) return false
        }
        return StrokeClusterer.isStrokeOnSameEquationLine(stroke, region, page.strokes, DENSITY)
    }

    private fun schedule(page: NotePageData, regionId: String, equals: Pair<String, String>, lineHeight: Float) {
        val cluster = StrokeClusterer.clusterEquation(equals, lineHeight, page.strokes, page.mathRegions, DENSITY)
        if (cluster.clusteredStrokeIds.size <= 2) return
        stopSolving(regionId)
        val region = framed(
            MathRegion(id = regionId, equalsStrokeIds = equals, anchorPoint = cluster.anchorPoint, lineHeight = lineHeight, state = SolveState.DEBOUNCING),
        ).with(cluster)
        val known = answerCache[cluster.strokeHash]?.let { region.answeredBy(it, page) }
        if (known != null) {
            putRegion(page.id, known)
        } else {
            putRegion(page.id, region, save = false)
            startTimer(page.id, regionId)
        }
    }

    private fun MathRegion.with(cluster: ClusterResult) = copy(
        anchorPoint = cluster.anchorPoint,
        strokeHash = cluster.strokeHash,
        clusteredStrokeIds = cluster.clusteredStrokeIds,
        hasRightHandSide = cluster.hasRightHandSide,
    )

    /** Fixes the space the answer may use to what is visible now. */
    private fun framed(region: MathRegion): MathRegion {
        val area = visibleArea ?: return region
        if (region.anchorPoint.x < area.left - 40f || region.anchorPoint.x > area.right + 40f) return region
        val margin = 8f * DENSITY
        return region.copy(frameLeft = area.left + margin, frameRight = maxOf(area.right - margin, area.left + 120f * DENSITY))
    }

    private fun MathRegion.answeredBy(result: MathSolveResult, page: NotePageData): MathRegion? = when (result) {
        is MathSolveResult.Success -> copy(
            state = SolveState.PREVIEW,
            answerText = result.answerText,
            isMatrix = result.isMatrix,
            matrixRows = result.matrixRows,
            errorMessage = null,
            solveLatencyMs = result.latencyMs,
            solvedByProvider = result.providerName,
            expression = result.expression.ifBlank { null },
            checkedOnDevice = result.checkedOnDevice,
            note = null,
        )
        is MathSolveResult.Explanation -> cleared(SolveState.ACCEPTED).copy(
            solveLatencyMs = result.latencyMs,
            solvedByProvider = result.providerName,
            expression = result.question,
            note = writtenBelow(result.text, page),
        )
        else -> null
    }

    /** Gives an explanation its place: under the question, where nothing is written yet. */
    private fun MathRegion.writtenBelow(text: String, page: NotePageData): AiNote {
        val fonts = pageFonts()
        val own = clusteredStrokeIds + equalsStrokeIds.first + equalsStrokeIds.second
        val question = RectF(anchorPoint.x, anchorPoint.y, anchorPoint.x, anchorPoint.y)
        val taken = mutableListOf<RectF>()
        for (stroke in page.strokes) if (stroke.id in own) question.include(stroke.bounds) else if (!stroke.isHighlighter) taken += stroke.bounds
        page.calligraphyItems.mapTo(taken) { AnswerLayout.placeText(appContext, it, fonts.custom) }
        page.mathRegions.filter { it.id != id && AnswerLayout.hasAnswer(it) }
            .mapTo(taken) { AnswerLayout.place(appContext, it, fonts.mathFontId, fonts.custom).bounds }
        return NoteLayout.write(appContext, text, this, question, taken, _uiState.value.paperStyle, fonts.mathFontId, fonts.custom)
    }

    private fun startTimer(pageId: String, regionId: String) {
        waiting.remove(regionId)?.cancel()
        val hasRightSide = page(pageId)?.mathRegions?.firstOrNull { it.id == regionId }?.hasRightHandSide == true
        // An "=" at the end usually means "go"; with something after it there may be more to come
        val pause = settings.value.debounceMs.let { if (hasRightSide) it + 250 else it }
        waiting[regionId] = viewModelScope.launch {
            delay(pause)
            waiting.remove(regionId)
            solve(pageId, regionId, careful = false, wide = false)
        }
    }

    private fun stopSolving(regionId: String) {
        waiting.remove(regionId)?.cancel()
        solving.remove(regionId)?.cancel()
    }

    private fun solve(pageId: String, regionId: String, careful: Boolean, wide: Boolean) {
        solving.remove(regionId)?.cancel()
        solving[regionId] = viewModelScope.launch {
            val page = page(pageId) ?: return@launch
            val before = page.mathRegions.firstOrNull { it.id == regionId } ?: return@launch
            // Look again now that the pen has rested: two bars may have become an F, or a slash made it "not equal"
            if (!careful && !wide && !isStillEquals(before, page)) {
                removeRegion(pageId, regionId)
                return@launch
            }
            val cluster = StrokeClusterer.clusterEquation(before.equalsStrokeIds, before.lineHeight, page.strokes, page.mathRegions, DENSITY)
            if (cluster.clusteredStrokeIds.size <= 2) {
                removeRegion(pageId, regionId)
                return@launch
            }
            val working = before.with(cluster).copy(state = SolveState.SOLVING, errorMessage = null)
            putRegion(pageId, working, save = false)
            try {
                var result = askSolver(page, working, cluster, careful, wide)
                val unread = result is MathSolveResult.Error && result.failure == null
                // A bare "3 + 4 =" is never a definition, so that reply means the picture was misread
                val misread = result is MathSolveResult.Definition && !working.hasRightHandSide
                if ((unread || misread) && !careful) result = askSolver(page, working, cluster, careful = true, wide = true)
                settle(pageId, before, working, result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Solving failed", e)
                fail(pageId, before, working, "Something went wrong while answering this.")
            }
        }
    }

    private fun isStillEquals(region: MathRegion, page: NotePageData): Boolean {
        val zoom = viewports[page.id]?.zoom ?: 1f
        return listOf(zoom, 1f, 4f).any { EqualsSignDetector.isStillEquals(region.equalsStrokeIds, page.strokes, DENSITY, it) }
    }

    private suspend fun askSolver(
        page: NotePageData, region: MathRegion, cluster: ClusterResult, careful: Boolean, wide: Boolean,
    ): MathSolveResult {
        val picture = withContext(Dispatchers.Default) {
            ContextBitmapRenderer.renderContextBitmap(
                context = appContext, allStrokes = page.strokes, acceptedRegions = page.mathRegions,
                equalsStrokeIds = region.equalsStrokeIds, clusterBounds = cluster.clusterBounds, lineHeight = region.lineHeight,
                fullPageContext = wide, fastMode = !careful, equationStrokeIds = cluster.clusteredStrokeIds,
            )
        } ?: return MathSolveResult.Error("There is nothing to read here.")
        return try {
            mathSolver.solve(picture, settings.value, highAccuracy = careful)
        } finally {
            picture.recycle()
        }
    }

    private fun settle(pageId: String, before: MathRegion, working: MathRegion, result: MathSolveResult) {
        when (result) {
            is MathSolveResult.Success, is MathSolveResult.Explanation -> {
                if (working.strokeHash.isNotEmpty()) answerCache[working.strokeHash] = result
                val answered = working.answeredBy(result, page(pageId) ?: return) ?: return
                putRegion(pageId, answered)
                showExplanation(pageId, answered)
            }
            // The solver writes the explanation itself; getting only the question back means it couldn't
            is MathSolveResult.Question -> fail(pageId, before, working, "Couldn't find an answer to this. Try again in a moment.")
            is MathSolveResult.Definition ->
                if (working.hasRightHandSide) {
                    putRegion(pageId, working.copy(state = SolveState.IDLE, answerText = null, isMatrix = false, matrixRows = emptyList()))
                } else {
                    fail(pageId, before, working, "Couldn't work this out. Try writing it a little larger.")
                }
            is MathSolveResult.Error -> {
                if (result.failure == AiFailure.BAD_KEY && settings.value.activePairedProvider() == null) {
                    removeRegion(pageId, working.id)
                    suggestKey(result.message)
                } else {
                    fail(pageId, before, working, result.message, announce = result.failure != null)
                }
            }
        }
    }

    /** Scrolls to an explanation, beginning with its question. */
    private fun showExplanation(pageId: String, region: MathRegion) {
        val note = region.note ?: return
        if (_uiState.value.currentPage?.id != pageId) return
        val area = note.bounds.apply { if (region.anchorPoint.y > top - region.lineHeight * 4f) top = min(top, region.anchorPoint.y - region.lineHeight) }
        _uiState.update { it.copy(reveal = area) }
    }

    /** Keeps the previous answer if there was one; a failed second try shouldn't take it away. */
    private fun fail(pageId: String, before: MathRegion, working: MathRegion, message: String, announce: Boolean = false) {
        val hadAnswer = before.answerText != null || before.matrixRows.isNotEmpty() || before.note != null
        val next = if (hadAnswer) {
            before.copy(state = if (before.state == SolveState.ACCEPTED) SolveState.ACCEPTED else SolveState.PREVIEW)
        } else {
            working.copy(state = SolveState.ERROR, errorMessage = message)
        }
        putRegion(pageId, next, save = hadAnswer)
        if (announce || hadAnswer) showProblem(message)
    }

    private fun suggestKey(text: String) {
        if (keySuggested) return
        keySuggested = true
        showMessage(text, MessageAction.ADD_KEY)
    }

    private fun putRegion(pageId: String, region: MathRegion, save: Boolean = true) {
        val page = page(pageId) ?: return
        val exists = page.mathRegions.any { it.id == region.id }
        val present = page.strokes.any { it.id == region.equalsStrokeIds.first } && page.strokes.any { it.id == region.equalsStrokeIds.second }
        if (!exists && !present) return
        val regions = if (exists) page.mathRegions.map { if (it.id == region.id) region else it } else page.mathRegions + region
        putPage(page.copy(mathRegions = regions), save)
    }

    private fun removeRegion(pageId: String, regionId: String, save: Boolean = true) {
        val page = page(pageId) ?: return
        putPage(page.copy(mathRegions = page.mathRegions.filterNot { it.id == regionId }), save)
    }

    /** Solves every equation on the page that has no answer yet. */
    fun solvePage() {
        val page = _uiState.value.currentPage ?: return
        if (settings.value.activePairedProvider() == null) {
            keySuggested = false
            suggestKey("Add a free AI key in Settings to get answers to your handwriting.")
            return
        }
        val present = page.strokes.mapTo(HashSet()) { it.id }
        val valid = page.mathRegions.filter { it.equalsStrokeIds.first in present && it.equalsStrokeIds.second in present }
        val open = valid.filter { it.state == SolveState.ERROR || it.state == SolveState.DETECTED || it.state == SolveState.DEBOUNCING }
        val used = valid.flatMapTo(HashSet()) { listOf(it.equalsStrokeIds.first, it.equalsStrokeIds.second) }
        val zoom = viewports[page.id]?.zoom ?: 1f
        val found = EqualsSignDetector.findAllEquals(page.strokes, DENSITY, zoom, used).map {
            framed(MathRegion(UUID.randomUUID().toString(), it.equalsStrokeIds, it.anchorPoint, it.estimatedLineHeight, SolveState.DEBOUNCING))
        }
        val targets = open + found
        if (targets.isEmpty()) {
            showMessage(if (valid.isEmpty()) "Write a sum or a question and finish it with =" else "Everything on this page has an answer")
            return
        }
        putPage(page.copy(mathRegions = page.mathRegions.filterNot { r -> targets.any { it.id == r.id } } + targets.map { it.copy(state = SolveState.DEBOUNCING) }), save = false)
        viewModelScope.launch {
            targets.forEachIndexed { index, region ->
                waiting.remove(region.id)?.cancel()
                if (index > 0) delay(180) // spread out so free plans don't hit their per-second limit
                solve(page.id, region.id, careful = false, wide = true)
            }
        }
    }

    // --- Answers ---

    /** One tap keeps a suggested answer; tapping it again, or an error mark, shows the details. */
    fun onAnswerTapped(regionId: String) {
        val region = _uiState.value.currentPage?.mathRegions?.firstOrNull { it.id == regionId } ?: return
        if (region.state == SolveState.PREVIEW) acceptAnswer(regionId) else _uiState.update { it.copy(openAnswerId = regionId) }
    }

    fun closeAnswer() = _uiState.update { it.copy(openAnswerId = null) }

    fun acceptAnswer(regionId: String) = changeRegions { if (it.id == regionId && it.state == SolveState.PREVIEW) it.copy(state = SolveState.ACCEPTED) else it }

    fun acceptAllAnswers() = changeRegions { if (it.state == SolveState.PREVIEW) it.copy(state = SolveState.ACCEPTED) else it }

    fun editAnswer(regionId: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return deleteAnswer(regionId)
        val fonts = pageFonts()
        changeRegions {
            val note = it.note
            if (it.id != regionId) it else if (note != null) {
                val draft = note.copy(text = clean)
                it.copy(note = draft.copy(height = NoteLayout.place(appContext, draft, fonts.mathFontId, fonts.custom).bounds.height()), solvedByProvider = "You")
            } else it.copy(
                state = SolveState.ACCEPTED, answerText = clean, isMatrix = false, matrixRows = emptyList(),
                errorMessage = null, checkedOnDevice = false, solvedByProvider = "You",
            )
        }
    }

    private fun changeRegions(transform: (MathRegion) -> MathRegion) {
        val page = _uiState.value.currentPage ?: return
        val regions = page.mathRegions.map(transform)
        if (regions == page.mathRegions) return
        remember(page)
        putPage(page.copy(mathRegions = regions))
    }

    fun deleteAnswer(regionId: String) {
        val page = _uiState.value.currentPage ?: return
        stopSolving(regionId)
        remember(page)
        // Kept as a settled, silent entry so the same equals sign isn't solved again straight away
        putPage(page.copy(mathRegions = page.mathRegions.map { if (it.id == regionId) it.cleared(SolveState.IDLE) else it }))
        closeAnswer()
    }

    private fun MathRegion.cleared(state: SolveState) = copy(
        state = state, answerText = null, isMatrix = false, matrixRows = emptyList(), errorMessage = null, expression = null, checkedOnDevice = false,
        note = null,
    )

    /** Writes an explanation again, shorter or with more detail. The old one stays until the new one is there. */
    fun rewriteExplanation(regionId: String, length: NoteLength) {
        val page = _uiState.value.currentPage ?: return
        val before = page.mathRegions.firstOrNull { it.id == regionId } ?: return
        val note = before.note ?: return
        val question = before.expression ?: return
        closeAnswer()
        stopSolving(regionId)
        solving[regionId] = viewModelScope.launch {
            putRegion(page.id, before.copy(state = SolveState.SOLVING), save = false)
            when (val result = mathSolver.explain(question, settings.value, length, note.text)) {
                is MathSolveResult.Explanation -> {
                    val now = page(page.id) ?: return@launch
                    remember(now.copy(mathRegions = now.mathRegions.map { if (it.id == regionId) before else it }))
                    val answered = before.answeredBy(result, now) ?: return@launch
                    if (before.strokeHash.isNotEmpty()) answerCache[before.strokeHash] = result
                    putRegion(page.id, answered)
                    showExplanation(page.id, answered)
                }
                is MathSolveResult.Error -> fail(page.id, before, before, result.message, announce = true)
                else -> fail(page.id, before, before, "Couldn't write this again. Try once more in a moment.")
            }
        }
    }

    fun retryAnswer(regionId: String) {
        val page = _uiState.value.currentPage ?: return
        val region = page.mathRegions.firstOrNull { it.id == regionId } ?: return
        answerCache.remove(region.strokeHash)
        closeAnswer()
        waiting.remove(regionId)?.cancel()
        solve(page.id, regionId, careful = true, wide = true)
    }

    // --- Eraser ---

    fun onEraserStarted() { erasingRemembered = false }
    fun onEraserEnded() { erasingRemembered = false }

    fun eraseAlong(fromX: Float, fromY: Float, toX: Float, toY: Float, radius: Float) {
        val state = _uiState.value
        val page = state.currentPage ?: return
        val ink = StrokeEraser.erase(page.strokes, fromX, fromY, toX, toY, radius, state.pen.eraserMode)
        val touched = ink?.touched.orEmpty()

        fun hit(area: RectF): Boolean {
            val steps = 4
            val pad = radius * 0.4f
            return (0..steps).any { i ->
                val x = fromX + (toX - fromX) * i / steps
                val y = fromY + (toY - fromY) * i / steps
                x in area.left - pad..area.right + pad && y in area.top - pad..area.bottom + pad
            }
        }
        val fonts = pageFonts()
        val hitAnswers = page.mathRegions.filter { region ->
            val note = region.note
            when {
                !AnswerLayout.hasAnswer(region) -> false
                note == null -> hit(AnswerLayout.place(appContext, region, fonts.mathFontId, fonts.custom).bounds)
                // Only where something is written; the space beside a short line is still paper
                else -> note.bounds.let { it.top - radius < maxOf(fromY, toY) && it.bottom + radius > minOf(fromY, toY) } &&
                    NoteLayout.place(appContext, note, fonts.mathFontId, fonts.custom).run {
                        lines.any { hit(RectF(it.x, it.baseline - fontSize * 0.6f, it.x + it.width, it.baseline + fontSize * 0.1f)) }
                    }
            }
        }.mapTo(HashSet()) { it.id }
        val hitTexts = page.calligraphyItems.filter { hit(AnswerLayout.placeText(appContext, it, fonts.custom)) }.mapTo(HashSet()) { it.id }
        if (touched.isEmpty() && hitAnswers.isEmpty() && hitTexts.isEmpty()) return

        if (!erasingRemembered) {
            remember(page)
            erasingRemembered = true
        }
        val left = (ink?.strokes ?: page.strokes)
        val leftIds = left.mapTo(HashSet()) { it.id }
        val regions = page.mathRegions.mapNotNull { region ->
            val equalsGone = region.equalsStrokeIds.toList().any { it in touched || it !in leftIds }
            when {
                equalsGone -> null.also { stopSolving(region.id) }
                region.id in hitAnswers -> region.cleared(SolveState.IDLE).also { stopSolving(region.id) }
                // The working changed but "=" is still there: solve again once the correction is written
                region.clusteredStrokeIds.any { it in touched } -> region.cleared(SolveState.DETECTED).also { stopSolving(region.id) }
                else -> region
            }
        }
        putPage(page.copy(strokes = left, mathRegions = regions, calligraphyItems = page.calligraphyItems.filterNot { it.id in hitTexts }))
    }

    fun clearCurrentPage() {
        val page = _uiState.value.currentPage ?: return
        if (page.isBlank) return
        page.mathRegions.forEach { stopSolving(it.id) }
        remember(page)
        putPage(page.copy(strokes = emptyList(), mathRegions = emptyList(), calligraphyItems = emptyList()))
        _uiState.update { it.copy(selectedIds = emptySet()) }
        showMessage("Page cleared. Undo brings it back.")
    }

    // --- Selecting ---

    fun selectInside(polygon: List<PointF>) {
        val page = _uiState.value.currentPage ?: return
        val ids = StrokeClusterer.selectStrokesInPolygon(polygon, page.strokes) +
            StrokeClusterer.selectRegionsInPolygon(polygon, page.mathRegions.filter(AnswerLayout::hasAnswer)) +
            StrokeClusterer.selectCalligraphyInPolygon(polygon, page.calligraphyItems)
        select(ids)
    }

    /** A tap takes the whole word, a second tap on it only the stroke under the finger. */
    fun selectAt(elementId: String?) {
        val state = _uiState.value
        val strokes = state.currentPage?.strokes.orEmpty()
        val word = if (elementId == null || strokes.none { it.id == elementId }) setOfNotNull(elementId) else StrokeClusterer.wordAt(elementId, strokes)
        when {
            elementId !in state.selectedIds -> select(word)
            // What was chosen by drawing around it stays
            elementId != null && strokes.none { it.id in state.selectedIds && it.id !in word } -> select(setOf(elementId))
        }
    }

    fun selectAll() {
        val page = _uiState.value.currentPage ?: return
        _uiState.update { it.copy(activeTool = DrawingTool.LASSO) }
        select(page.strokes.map { it.id }.toSet() + page.mathRegions.filter(AnswerLayout::hasAnswer).map { it.id } + page.calligraphyItems.map { it.id })
    }

    fun clearSelection() = select(emptySet())

    /** An answer moves with its equation, so selecting the equals sign selects the answer too. */
    private fun select(ids: Set<String>) {
        val page = _uiState.value.currentPage ?: return
        val answers = page.mathRegions.filter { AnswerLayout.hasAnswer(it) && it.equalsStrokeIds.first in ids && it.equalsStrokeIds.second in ids }.map { it.id }
        _uiState.update { it.copy(selectedIds = ids + answers) }
    }

    private fun changeSelection(
        stroke: (Stroke) -> Stroke, region: (MathRegion) -> MathRegion = { it }, text: (CalligraphyItem) -> CalligraphyItem,
    ) {
        val state = _uiState.value
        val page = state.currentPage ?: return
        val ids = state.selectedIds.ifEmpty { return }
        remember(page)
        putPage(
            page.copy(
                strokes = page.strokes.map { if (it.id in ids) stroke(it) else it },
                mathRegions = page.mathRegions.map { r ->
                    if (r.id in ids || (r.equalsStrokeIds.first in ids && r.equalsStrokeIds.second in ids)) region(r) else r
                },
                calligraphyItems = page.calligraphyItems.map { if (it.id in ids) text(it) else it },
            ),
        )
    }

    fun moveSelection(dx: Float, dy: Float) =
        changeSelection({ it.translated(dx, dy) }, { it.translated(dx, dy) }, { it.translated(dx, dy) })

    fun scaleSelection(factor: Float, pivotX: Float, pivotY: Float) =
        changeSelection({ it.scaledAbout(factor, pivotX, pivotY) }, { it.scaledAbout(factor, pivotX, pivotY) }, { it.scaledAbout(factor, pivotX, pivotY) })

    private fun recolourSelection(argb: Int) = changeSelection(
        stroke = { it.copy(color = if (it.isHighlighter) (argb and 0x00FFFFFF) or 0x66000000 else argb or 0xFF000000.toInt()) },
        text = { it.copy(colorArgb = argb or 0xFF000000.toInt()) },
    )

    fun deleteSelection() {
        val state = _uiState.value
        val page = state.currentPage ?: return
        val ids = state.selectedIds.ifEmpty { return }
        remember(page)
        val regions = page.mathRegions.mapNotNull { r ->
            when {
                r.equalsStrokeIds.first in ids || r.equalsStrokeIds.second in ids -> null.also { stopSolving(r.id) }
                r.id in ids -> r.cleared(SolveState.IDLE).also { stopSolving(r.id) }
                r.clusteredStrokeIds.any { it in ids } -> r.cleared(SolveState.DETECTED).also { stopSolving(r.id) }
                else -> r
            }
        }
        putPage(page.copy(strokes = page.strokes.filterNot { it.id in ids }, mathRegions = regions, calligraphyItems = page.calligraphyItems.filterNot { it.id in ids }))
        clearSelection()
    }

    private fun selectionAsClipboard(): Clipboard? {
        val state = _uiState.value
        val page = state.currentPage ?: return null
        val ids = state.selectedIds.ifEmpty { return null }
        return Clipboard(
            strokes = page.strokes.filter { it.id in ids },
            regions = page.mathRegions.filter { AnswerLayout.hasAnswer(it) && it.equalsStrokeIds.first in ids && it.equalsStrokeIds.second in ids },
            texts = page.calligraphyItems.filter { it.id in ids },
        )
    }

    private fun insert(content: Clipboard, dx: Float, dy: Float) {
        val page = _uiState.value.currentPage ?: return
        val newIds = content.strokes.associate { it.id to UUID.randomUUID().toString() }
        val strokes = content.strokes.map { it.translated(dx, dy).copy(id = newIds.getValue(it.id)) }
        val regions = content.regions.map { r ->
            r.translated(dx, dy).copy(
                id = UUID.randomUUID().toString(), strokeHash = "",
                equalsStrokeIds = newIds.getValue(r.equalsStrokeIds.first) to newIds.getValue(r.equalsStrokeIds.second),
                clusteredStrokeIds = r.clusteredStrokeIds.mapNotNullTo(HashSet()) { newIds[it] },
            )
        }
        val texts = content.texts.map { it.translated(dx, dy).copy(id = UUID.randomUUID().toString()) }
        remember(page)
        putPage(page.copy(strokes = page.strokes + strokes, mathRegions = page.mathRegions + regions, calligraphyItems = page.calligraphyItems + texts))
        _uiState.update { it.copy(activeTool = DrawingTool.LASSO, selectedIds = (strokes.map { s -> s.id } + regions.map { r -> r.id } + texts.map { t -> t.id }).toSet()) }
    }

    private fun boxOf(content: Clipboard): RectF? {
        val fonts = pageFonts()
        val parts = content.strokes.map { it.bounds } + content.texts.map { it.estimatedBounds() } +
            content.regions.map { r -> r.note?.bounds ?: AnswerLayout.place(appContext, r, fonts.mathFontId, fonts.custom).bounds }
        return parts.firstOrNull()?.let { first -> parts.fold(RectF(first)) { all, part -> all.apply { include(part) } } }
    }

    /** The copy goes right below, where it can be read and changed. One that is too tall for that only moves aside a little. */
    fun duplicateSelection() {
        val content = selectionAsClipboard() ?: return
        val box = boxOf(content) ?: return
        val below = box.height() + 10f * DENSITY
        if (below > (visibleArea?.height() ?: 1600f) * 0.6f) return insert(content, 14f * DENSITY, 14f * DENSITY)
        insert(content, 0f, below)
        _uiState.update { it.copy(reveal = box.apply { offset(0f, below) }) }
    }

    fun copySelection() {
        clipboard = selectionAsClipboard() ?: return
        _uiState.update { it.copy(hasClipboard = true) }
        showMessage("Copied. Open any page and choose Paste.")
    }

    fun paste() {
        val content = clipboard ?: return
        val box = boxOf(content) ?: return
        val area = visibleArea ?: RectF(0f, 0f, PageSpace.PHONE_PAGE_WIDTH, 1600f)
        insert(content, area.centerX() - box.centerX(), area.centerY() - box.centerY())
    }

    fun solveSelection() {
        val state = _uiState.value
        val page = state.currentPage ?: return
        val ids = state.selectedIds
        val region = page.mathRegions.firstOrNull { r ->
            r.id in ids || r.equalsStrokeIds.first in ids || r.equalsStrokeIds.second in ids || r.clusteredStrokeIds.any { it in ids }
        }
        if (region != null) {
            clearSelection()
            return retryAnswer(region.id)
        }
        val zoom = viewports[page.id]?.zoom ?: 1f
        val found = EqualsSignDetector.findEqualsInSubset(page.strokes.filter { it.id in ids }, page.strokes, DENSITY, zoom)
        if (found == null) {
            showMessage("Select the equals sign too, so it is clear what you are asking")
            return
        }
        clearSelection()
        val target = framed(MathRegion(UUID.randomUUID().toString(), found.equalsStrokeIds, found.anchorPoint, found.estimatedLineHeight, SolveState.DEBOUNCING))
        putRegion(page.id, target, save = false)
        solve(page.id, target.id, careful = true, wide = true)
    }

    /** Plots the selected equations, or everything handwritten on the page when nothing is selected. */
    fun plotOnGraph() {
        val state = _uiState.value
        val page = state.currentPage ?: return
        val strokes = page.strokes.filter { !it.isHighlighter && (state.selectedIds.isEmpty() || it.id in state.selectedIds) }
        clearSelection()
        graph.open()
        if (strokes.isNotEmpty()) graph.readNow(strokes)
    }

    // --- Text ---

    private fun queueForText(page: NotePageData, stroke: Stroke) {
        val earlier = page.strokes.filter { it.id in unconvertedStrokes }
        if (earlier.isNotEmpty()) {
            val area = RectF(earlier[0].bounds).apply { earlier.forEach { include(it.bounds) } }
            val line = area.height().coerceIn(14f * DENSITY, 46f * DENSITY)
            val gap = maxOf(stroke.bounds.left - area.right, area.left - stroke.bounds.right)
            val farBelow = kotlin.math.abs(stroke.bounds.centerY() - area.centerY()) > line * 1.6f
            if (farBelow || gap > line * 2.4f) convertWaitingTextNow()
        }
        unconvertedStrokes += stroke.id
        startTextTimer()
    }

    private fun startTextTimer() {
        val pageId = _uiState.value.currentPage?.id ?: return
        textTimer?.cancel()
        textTimer = viewModelScope.launch {
            delay(settings.value.debounceMs + 500)
            takeUnconverted()?.let { convertToText(pageId, it) }
        }
    }

    private fun takeUnconverted(): Set<String>? = unconvertedStrokes.toSet().ifEmpty { null }.also { unconvertedStrokes.clear() }

    private fun convertWaitingTextNow() {
        textTimer?.cancel()
        val pageId = _uiState.value.currentPage?.id ?: return
        takeUnconverted()?.let { ids -> viewModelScope.launch { convertToText(pageId, ids) } }
    }

    fun convertSelectionToText() {
        val state = _uiState.value
        val page = state.currentPage ?: return
        val ids = page.strokes.filter { it.id in state.selectedIds && !it.isHighlighter }.mapTo(HashSet()) { it.id }
        if (ids.isEmpty()) return
        clearSelection()
        viewModelScope.launch { convertToText(page.id, ids) }
    }

    private suspend fun convertToText(pageId: String, strokeIds: Set<String>) {
        val strokes = page(pageId)?.strokes?.filter { it.id in strokeIds && !it.isHighlighter }.orEmpty().ifEmpty { return }
        _uiState.update { it.copy(isConvertingText = true) }
        try {
            val picture = withContext(Dispatchers.Default) { ContextBitmapRenderer.renderStrokesForHandwriting(strokes) } ?: return
            val result = try {
                mathSolver.transcribeHandwriting(picture, settings.value)
            } finally {
                picture.recycle()
            }
            when (result) {
                is HandwritingOcrResult.Error ->
                    if (settings.value.activePairedProvider() == null) suggestKey(result.message) else showProblem(result.message)
                is HandwritingOcrResult.Success -> {
                    val now = page(pageId) ?: return
                    val present = now.strokes.filter { it.id in strokeIds }.ifEmpty { return }
                    val box = RectF(present[0].bounds).apply { present.forEach { include(it.bounds) } }
                    val lines = result.text.lines().size.coerceAtLeast(1)
                    val size = (box.height() / (lines * 1.12f)).coerceIn(12f * DENSITY, 60f * DENSITY)
                    val item = measured(
                        CalligraphyItem(
                            id = UUID.randomUUID().toString(), text = result.text,
                            anchorPoint = PointF(box.left, if (lines == 1) box.centerY() else box.top + size * 0.6f),
                            fontSizePx = size, colorArgb = present.last().color, fontId = settings.value.activeCalligraphyFontId, bounds = box,
                        ),
                    )
                    remember(now)
                    putPage(now.copy(strokes = now.strokes.filterNot { it.id in strokeIds }, calligraphyItems = now.calligraphyItems + item))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Turning handwriting into text failed", e)
            showProblem("Couldn't turn that into text.")
        } finally {
            _uiState.update { it.copy(isConvertingText = false) }
        }
    }

    private fun measured(item: CalligraphyItem) = item.copy(bounds = AnswerLayout.placeText(appContext, item, customFonts.value))

    fun startText(x: Float, y: Float) = _uiState.update {
        it.copy(textDraft = TextDraft(null, x, y, "", settings.value.textFontId, it.pen.penColor, 22f * DENSITY))
    }

    fun editText(itemId: String) {
        val item = _uiState.value.currentPage?.calligraphyItems?.firstOrNull { it.id == itemId } ?: return
        _uiState.update {
            it.copy(textDraft = TextDraft(item.id, item.anchorPoint.x, item.anchorPoint.y, item.text, item.fontId, item.colorArgb, item.fontSizePx))
        }
    }

    fun cancelText() = _uiState.update { it.copy(textDraft = null) }

    fun saveText(draft: TextDraft) {
        val page = _uiState.value.currentPage ?: return
        cancelText()
        if (draft.text.isBlank()) {
            draft.itemId?.let(::deleteText)
            return
        }
        val existing = page.calligraphyItems.firstOrNull { it.id == draft.itemId }
        val area = visibleArea
        val item = measured(
            CalligraphyItem(
                id = existing?.id ?: UUID.randomUUID().toString(),
                text = draft.text.trim('\n', ' '),
                anchorPoint = PointF(draft.x, draft.y),
                fontSizePx = draft.fontSize.coerceIn(8f * DENSITY, 90f * DENSITY),
                colorArgb = draft.colorArgb,
                fontId = draft.fontId,
                bounds = RectF(draft.x, draft.y, draft.x, draft.y),
                wrapWidth = existing?.wrapWidth ?: area?.let { (it.right - draft.x - 8f * DENSITY).coerceAtLeast(90f * DENSITY) },
            ),
        )
        remember(page)
        putPage(page.copy(calligraphyItems = if (existing == null) page.calligraphyItems + item else page.calligraphyItems.map { if (it.id == item.id) item else it }))
        selectTextFont(draft.fontId)
        _uiState.update { it.copy(reveal = item.bounds) }
    }

    fun deleteText(itemId: String) {
        val page = _uiState.value.currentPage ?: return
        cancelText()
        if (page.calligraphyItems.none { it.id == itemId }) return
        remember(page)
        putPage(page.copy(calligraphyItems = page.calligraphyItems.filterNot { it.id == itemId }))
    }

    /** Puts a result from one of the tools on the page, below what is already visible. */
    fun insertText(text: String) {
        val page = _uiState.value.currentPage ?: return
        val area = visibleArea ?: RectF(0f, 0f, PageSpace.PHONE_PAGE_WIDTH, 1600f)
        val size = 20f * DENSITY
        val fonts = pageFonts()
        val inView = (
            page.strokes.map { it.bounds } + page.calligraphyItems.map { it.estimatedBounds() } +
                page.mathRegions.filter(AnswerLayout::hasAnswer).map { AnswerLayout.place(appContext, it, fonts.mathFontId, fonts.custom).bounds }
            ).filter { it.bottom > area.top && it.top < area.bottom && it.right > area.left && it.left < area.right }
        val x = (inView.minOfOrNull { it.left } ?: 0f).coerceIn(area.left + 14f * DENSITY, area.centerX())
        val y = (inView.maxOfOrNull { it.bottom } ?: (area.top + size * 0.6f)) + size * 1.1f
        val item = measured(
            CalligraphyItem(
                id = UUID.randomUUID().toString(), text = text, anchorPoint = PointF(x, y), fontSizePx = size,
                colorArgb = _uiState.value.pen.penColor, fontId = BuiltinCalligraphyFont.CAVEAT.id, bounds = RectF(x, y, x, y),
                wrapWidth = (area.right - x - 10f * DENSITY).coerceAtLeast(120f * DENSITY),
            ),
        )
        remember(page)
        putPage(page.copy(calligraphyItems = page.calligraphyItems + item))
        _uiState.update { it.copy(reveal = item.bounds) }
    }

    fun onRevealed() = _uiState.update { it.copy(reveal = null) }

    // --- Pages ---

    fun selectPage(index: Int) {
        val state = _uiState.value
        if (index !in state.pages.indices || index == state.currentPageIndex) return
        convertWaitingTextNow()
        _uiState.update { it.copy(currentPageIndex = index, selectedIds = emptySet(), openAnswerId = null, textDraft = null, reveal = null) }
        refreshHistoryFlags()
        viewModelScope.launch { noteRepository.setLastPageIndex(state.noteId, index) }
    }

    fun goToPreviousPage() = selectPage(_uiState.value.currentPageIndex - 1)
    fun goToNextPage() = selectPage(_uiState.value.currentPageIndex + 1)

    /** New pages go right after the one you are on. */
    fun addNewPage() = insertPage(_uiState.value.currentPageIndex + 1) { NotePageData(id = UUID.randomUUID().toString(), noteId = it, pageIndex = 0) }

    fun duplicatePage(index: Int) {
        val source = _uiState.value.pages.getOrNull(index) ?: return
        insertPage(index + 1) { source.copy(id = UUID.randomUUID().toString(), mathRegions = source.mathRegions.filterNot { r -> r.state.isInFlight }) }
    }

    private fun insertPage(at: Int, create: (noteId: String) -> NotePageData) {
        val noteId = _uiState.value.noteId.ifEmpty { return }
        changePages { pages -> pages.toMutableList().apply { add(at.coerceIn(0, size), create(noteId)) } }
        selectPage(at.coerceIn(0, _uiState.value.pages.lastIndex))
    }

    fun movePage(from: Int, to: Int) {
        val state = _uiState.value
        if (from !in state.pages.indices || to !in state.pages.indices || from == to) return
        val current = state.currentPage?.id
        changePages { pages -> pages.toMutableList().apply { add(to, removeAt(from)) } }
        _uiState.update { s -> s.copy(currentPageIndex = s.pages.indexOfFirst { it.id == current }.coerceAtLeast(0)) }
    }

    fun deletePage(index: Int) {
        val state = _uiState.value
        val page = state.pages.getOrNull(index) ?: return
        if (state.pages.size == 1) return clearCurrentPage()
        page.mathRegions.forEach { stopSolving(it.id) }
        saveQueue.discard(page.id)
        deletedPage = page to index
        val current = state.currentPageIndex.let { if (index < it || it == state.pages.lastIndex) it - 1 else it }.coerceAtLeast(0)
        _uiState.update {
            it.copy(pages = it.pages.filterNot { p -> p.id == page.id }.reindexed(), currentPageIndex = current, selectedIds = emptySet(), openAnswerId = null)
        }
        refreshHistoryFlags()
        saveQueue.thenRun {
            // It may have been brought back before this had its turn
            if (_uiState.value.pages.none { it.id == page.id }) noteRepository.deletePage(page.id)
        }
        storePageOrder()
        showMessage("Page deleted", MessageAction.RESTORE_PAGE)
    }

    private fun restoreDeletedPage() {
        val (page, index) = deletedPage ?: return
        deletedPage = null
        if (page.noteId != _uiState.value.noteId) return
        insertPage(index) { page }
    }

    private fun List<NotePageData>.reindexed() = mapIndexed { i, p -> if (p.pageIndex == i) p else p.copy(pageIndex = i) }

    private fun changePages(change: (List<NotePageData>) -> List<NotePageData>) {
        val before = _uiState.value.pages
        val after = change(before).reindexed()
        _uiState.update { it.copy(pages = after) }
        val known = before.mapTo(HashSet()) { it.id }
        after.filter { it.id !in known }.forEach(saveQueue::submit)
        storePageOrder()
    }

    private fun storePageOrder() {
        val noteId = _uiState.value.noteId
        val order = _uiState.value.pages.map { it.id }
        saveQueue.thenRun { noteRepository.applyPageOrder(noteId, order) }
    }

    // --- What the canvas reports ---

    fun onViewportChanged(viewport: Viewport, visible: RectF) {
        val id = _uiState.value.currentPage?.id ?: return
        viewports[id] = viewport
        visibleArea = visible
    }

    fun rememberedViewport(pageId: String): Viewport? = viewports[pageId]

    fun onStylusDetected() {
        if (settings.value.stylusSeen) return
        val switches = !settings.value.stylusOnlyMode
        updateSettings { it.copy(stylusSeen = true, stylusOnlyMode = true) }
        if (switches) showMessage("Pen found. Your finger now scrolls the page.", MessageAction.WRITE_WITH_FINGER)
    }

    // --- Settings and AI keys ---

    fun updateSettings(transform: (AppSettings) -> AppSettings) = settingsRepository.updateSettings(transform)

    fun autoPairApiKey(apiKey: String, preferredProvider: AiProviderType? = null) {
        val key = AiProviderDetector.sanitizeApiKey(apiKey)
        _uiState.update { it.copy(connectionTestState = ConnectionTestUiState.Testing) }
        viewModelScope.launch {
            val next = when (val result = mathSolver.autoDetectAndPairKey(key, preferredProvider)) {
                is AutoPairResult.Error -> ConnectionTestUiState.Error(result.message)
                is AutoPairResult.Success -> {
                    val existing = settings.value.pairedProviders.firstOrNull { it.apiKey == key }
                    val paired = PairedAiProvider(
                        id = existing?.id ?: UUID.randomUUID().toString(), provider = result.provider, apiKey = key, label = existing?.label.orEmpty(),
                        fastModelId = result.fastModelId, accuracyModelId = result.accuracyModelId,
                        availableModels = result.availableModels.ifEmpty { listOf(result.fastModelId, result.accuracyModelId).distinct() },
                        selectedModels = existing?.selectedModels.orEmpty(), lastLatencyMs = result.latencyMs,
                        modelsCheckedAt = System.currentTimeMillis(),
                    )
                    updateSettings { s ->
                        s.copy(
                            activeProviderId = paired.id,
                            pairedProviders = if (existing != null) s.pairedProviders.map { if (it.id == paired.id) paired else it } else s.pairedProviders + paired,
                        )
                    }
                    keySuggested = false
                    ConnectionTestUiState.Success("${result.provider.displayName} is ready, using ${FreeModelCatalog.friendlyModelName(result.fastModelId)}.", paired)
                }
            }
            _uiState.update { it.copy(connectionTestState = next) }
        }
    }

    fun resetConnectionTestState() = _uiState.update { it.copy(connectionTestState = ConnectionTestUiState.Idle) }

    private fun updateProvider(id: String, transform: (PairedAiProvider) -> PairedAiProvider) =
        updateSettings { s -> s.copy(pairedProviders = s.pairedProviders.map { if (it.id == id) transform(it) else it }) }

    fun selectActiveProvider(providerId: String) = updateSettings { it.copy(activeProviderId = providerId) }

    /** Turns one model on or off for a key. With none chosen, the app picks. */
    fun toggleModel(providerId: String, modelId: String) = updateProvider(providerId) { p ->
        val chosen = p.effectiveSelectedModels()
        p.copy(selectedModels = if (modelId in chosen) chosen - modelId else chosen + modelId)
    }

    fun chooseModelsAutomatically(providerId: String) = updateProvider(providerId) { it.copy(selectedModels = emptyList()) }

    fun removePairedProvider(providerId: String) = updateSettings { s ->
        val rest = s.pairedProviders.filterNot { it.id == providerId }
        s.copy(pairedProviders = rest, activeProviderId = if (s.activeProviderId == providerId) rest.firstOrNull()?.id ?: NO_PAIRED_PROVIDER_ID else s.activeProviderId)
    }

    fun scanModelsForProvider(providerId: String) {
        if (_uiState.value.scanningProviderId != null) return
        _uiState.update { it.copy(scanningProviderId = providerId) }
        viewModelScope.launch {
            try {
                val problem = refreshModels(providerId)
                showMessage(problem ?: "Model list updated")
            } finally {
                _uiState.update { it.copy(scanningProviderId = null) }
            }
        }
    }

    /** @return what went wrong, or null. */
    private suspend fun refreshModels(providerId: String): String? {
        val provider = settings.value.pairedProviders.firstOrNull { it.id == providerId } ?: return null
        return when (val scan = mathSolver.discoverResponsiveModels(provider.provider, provider.apiKey)) {
            is ModelScanResult.Error -> scan.message
            is ModelScanResult.Success -> {
                updateProvider(providerId) { p ->
                    p.copy(
                        fastModelId = scan.fastModelId, accuracyModelId = scan.accuracyModelId, availableModels = scan.responsiveModels,
                        selectedModels = p.selectedModels.filter { it in scan.responsiveModels }, lastLatencyMs = scan.fastestLatencyMs,
                        modelsCheckedAt = System.currentTimeMillis(),
                    )
                }
                null
            }
        }
    }

    /** Providers retire models every few months. Checking now and then keeps old keys working without the user noticing. */
    private fun refreshOldModelLists() {
        val old = settings.value.pairedProviders.filter { System.currentTimeMillis() - it.modelsCheckedAt > MODEL_LIST_AGE_MS }.ifEmpty { return }
        viewModelScope.launch { old.forEach { runCatching { refreshModels(it.id) } } }
    }

    // --- Handwriting fonts ---

    /** Letters being drawn. Kept here so turning the phone or leaving the screen doesn't lose them. */
    val fontDraft = FontDraft()

    fun selectFont(fontId: String) {
        val isPersonal = fontId.startsWith("drawn:") || fontId.startsWith("ttf:")
        updateSettings {
            it.copy(
                activeCalligraphyFontId = fontId,
                // Your own handwriting is meant for everything; a decorative font only for the calligraphy pen
                useCalligraphyFontForMath = isPersonal || it.useCalligraphyFontForMath,
                textFontId = if (isPersonal) fontId else it.textFontId,
            )
        }
    }

    fun selectTextFont(fontId: String) = updateSettings { it.copy(textFontId = fontId) }

    fun saveDrawnHandwritingFont(existingId: String?, name: String, glyphs: Map<String, List<List<PointF>>>, strokeWeightScale: Float) {
        viewModelScope.launch {
            runCatching { customFontRepository.saveDrawnFont(existingId, name, glyphs, strokeWeightScale) }
                .onSuccess { font ->
                    selectFont(font.fontId)
                    showMessage("“${font.name}” is ready and used for text and answers")
                }
                .onFailure { showMessage("Couldn't save the font. Check that your phone has free space.") }
        }
    }

    fun importHandwritingFontFile(uri: Uri) {
        viewModelScope.launch {
            customFontRepository.importFontFile(uri)
                .onSuccess { font ->
                    selectFont(font.fontId)
                    showMessage("“${font.name}” is ready and used for text and answers")
                }
                .onFailure { showMessage(it.localizedMessage ?: "That file is not a font this phone can read.") }
        }
    }

    fun deleteCustomHandwritingFont(fontId: String) {
        viewModelScope.launch {
            customFontRepository.deleteFont(fontId)
            CalligraphyFontRenderer.forget(fontId)
            val defaults = AppSettings()
            updateSettings {
                if (it.activeCalligraphyFontId == fontId) it.copy(activeCalligraphyFontId = defaults.activeCalligraphyFontId, useCalligraphyFontForMath = false) else it
            }
            if (settings.value.textFontId == fontId) selectTextFont(defaults.textFontId)
        }
    }

    private companion object {
        const val MODEL_LIST_AGE_MS = 7 * 24 * 60 * 60 * 1000L
    }
}
