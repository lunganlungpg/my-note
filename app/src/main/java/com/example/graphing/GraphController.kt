package com.example.graphing

import android.util.Log
import androidx.compose.ui.graphics.toArgb
import com.example.ai.GraphEquationsOcrResult
import com.example.ai.MathSolverEngine
import com.example.math.ContextBitmapRenderer
import com.example.model.AppSettings
import com.example.model.Stroke
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** State and actions of the graphing calculator. */
class GraphController(
    private val scope: CoroutineScope,
    private val solver: MathSolverEngine,
    private val settings: () -> AppSettings,
) {
    private val _state = MutableStateFlow(GraphingUiState())
    val state: StateFlow<GraphingUiState> = _state.asStateFlow()

    private var readingJob: Job? = null

    fun open() = _state.update { it.copy(isOpen = true, statusMessage = null) }

    fun close() {
        readingJob?.cancel()
        _state.update { it.copy(isOpen = false, isRecognizingHandwriting = false) }
    }

    fun setViewport(viewport: GraphViewport) = _state.update { it.copy(viewport = viewport) }
    fun resetViewport() = _state.update { it.copy(viewport = GraphViewport()) }
    fun toggleTrace() = _state.update { it.copy(traceEnabled = !it.traceEnabled) }
    fun toggleKeyPoints() = _state.update { it.copy(showKeyPoints = !it.showKeyPoints) }
    fun select(equationId: String) = _state.update { it.copy(selectedEquationId = equationId) }

    fun stepZoom(factor: Double, plotWidth: Float, plotHeight: Float) = _state.update { s ->
        val w = if (plotWidth > 0f) plotWidth else 600f
        val h = if (plotHeight > 0f) plotHeight else 400f
        s.copy(viewport = GraphViewportMath.zoomViewportAroundScreenPoint(s.viewport, factor, w / 2f, h / 2f, w, h))
    }

    private fun nextColor(equations: List<PlottedEquationEntry>): Int {
        val used = equations.map { it.colorArgb }
        return GraphCurvePalette.map { it.toArgb() }.minBy { c -> used.count { it == c } }
    }

    /** Adds an equation, or selects it when it is there already. The sample curve makes way for the first real one. */
    fun add(text: String = "") = _state.update { s ->
        val same = s.equations.firstOrNull { text.isNotBlank() && MathExpressionEvaluator.normalizeInput(it.expressionText) == MathExpressionEvaluator.normalizeInput(text) }
        if (same != null) return@update s.copy(selectedEquationId = same.id)
        val kept = if (text.isBlank()) s.equations else s.equations.filterNot { it.id == DEFAULT_ID || it.expressionText.isBlank() }
        val entry = PlottedEquationEntry(expressionText = neatEquation(text), colorArgb = nextColor(kept))
        s.copy(equations = kept + entry, selectedEquationId = entry.id).withParameters()
    }

    fun setText(equationId: String, text: String) = _state.update { s ->
        s.copy(
            equations = s.equations.map { if (it.id == equationId) it.copy(expressionText = text) else it },
            selectedEquationId = equationId,
            statusMessage = null,
        ).withParameters()
    }

    fun toggleVisible(equationId: String) = _state.update { s ->
        s.copy(equations = s.equations.map { if (it.id == equationId) it.copy(visible = !it.visible) else it })
    }

    fun cycleColor(equationId: String) = _state.update { s ->
        val palette = GraphCurvePalette.map { it.toArgb() }
        s.copy(equations = s.equations.map { if (it.id == equationId) it.copy(colorArgb = palette[(palette.indexOf(it.colorArgb) + 1) % palette.size]) else it })
    }

    fun remove(equationId: String) = _state.update { s ->
        val rest = s.equations.filterNot { it.id == equationId }
        s.copy(equations = rest, selectedEquationId = if (s.selectedEquationId == equationId) rest.lastOrNull()?.id else s.selectedEquationId).withParameters()
    }

    fun setParameter(name: String, value: Float) =
        _state.update { it.copy(parameters = it.parameters + (name to value.coerceIn(-10f, 10f))) }

    fun applyPreset(preset: GraphPreset) = _state.update { s ->
        val untouched = s.equations.size == 1 && s.equations[0].id == DEFAULT_ID
        val blank = s.equations.firstOrNull { it.expressionText.isBlank() }
        val existing = s.equations.firstOrNull { it.expressionText == preset.equation }
        val equations = when {
            existing != null -> s.equations
            untouched -> listOf(s.equations[0].copy(expressionText = preset.equation, visible = true))
            blank != null -> s.equations.map { if (it.id == blank.id) it.copy(expressionText = preset.equation, visible = true) else it }
            else -> s.equations + PlottedEquationEntry(expressionText = preset.equation, colorArgb = nextColor(s.equations))
        }
        s.copy(equations = equations, selectedEquationId = existing?.id ?: blank?.id ?: equations.last().id, statusMessage = null).withParameters()
    }

    /** Letters other than x and y become sliders. */
    private fun GraphingUiState.withParameters(): GraphingUiState {
        val needed = equations.flatMap { it.parsedEquation?.parameters.orEmpty() }.distinct()
        return copy(parameters = needed.associateWith { parameters[it] ?: 1f })
    }

    // --- Reading handwriting ---

    fun readSoon(strokes: List<Stroke>, waitMs: Long = 700L) {
        readingJob?.cancel()
        if (strokes.isEmpty()) return
        readingJob = scope.launch {
            delay(waitMs)
            read(strokes)
        }
    }

    fun readNow(strokes: List<Stroke>) {
        readingJob?.cancel()
        if (strokes.isEmpty()) {
            _state.update { it.copy(statusMessage = "Write an equation first, for example y = x²") }
            return
        }
        readingJob = scope.launch { read(strokes) }
    }

    private suspend fun read(strokes: List<Stroke>) {
        _state.update { it.copy(isRecognizingHandwriting = true, statusMessage = "Reading your equation…") }
        val message = try {
            val picture = withContext(Dispatchers.Default) { ContextBitmapRenderer.renderStrokesForHandwriting(strokes, 1100, 1100) }
            if (picture == null) {
                "There is nothing to read yet"
            } else {
                val result = try {
                    solver.extractGraphEquations(picture, settings())
                } finally {
                    picture.recycle()
                }
                when (result) {
                    is GraphEquationsOcrResult.Success -> plot(result.equations)
                    is GraphEquationsOcrResult.Error -> result.message
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("GraphController", "Reading an equation failed", e)
            "Couldn't read that. You can type it instead."
        }
        _state.update { it.copy(isRecognizingHandwriting = false, statusMessage = message) }
    }

    private fun plot(read: List<String>): String {
        _state.update { s ->
            val kept = s.equations.filterNot { it.id == DEFAULT_ID || it.expressionText.isBlank() }.toMutableList()
            var last: String? = null
            for (text in read) {
                val same = kept.indexOfFirst {
                    MathExpressionEvaluator.normalizeInput(it.expressionText) == MathExpressionEvaluator.normalizeInput(text)
                }
                if (same >= 0) {
                    kept[same] = kept[same].copy(visible = true)
                    last = kept[same].id
                } else {
                    val entry = PlottedEquationEntry(expressionText = neatEquation(text), colorArgb = nextColor(kept), fromHandwriting = true)
                    kept += entry
                    last = entry.id
                }
            }
            s.copy(equations = kept.ifEmpty { s.equations }, selectedEquationId = last ?: s.selectedEquationId).withParameters()
        }
        return if (read.size == 1) "Plotted ${neatEquation(read[0])}" else "Plotted ${read.size} equations"
    }

    private companion object {
        const val DEFAULT_ID = "default_parabola"
    }
}
