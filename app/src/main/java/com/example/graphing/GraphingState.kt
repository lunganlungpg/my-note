package com.example.graphing

import androidx.compose.ui.graphics.Color
import java.util.UUID

/** The pen colours, starting with the blue of the answers. */
val GraphCurvePalette: List<Color> = listOf(0xFF2356D8, 0xFFC8323A, 0xFF23805A, 0xFF6B4BB8, 0xFFC4691F, 0xFF20242F).map { Color(it) }

data class GraphPreset(
    val label: String,
    val equation: String,
)

val GraphQuickPresets: List<GraphPreset> = listOf(
    GraphPreset("Parabola", "y = x² − 3x + 2"),
    GraphPreset("Sine", "y = 2sin(x)"),
    GraphPreset("Circle", "x² + y² = 16"),
    GraphPreset("Cubic", "y = x³ − 3x"),
    GraphPreset("Tangent", "y = tan(x)"),
    GraphPreset("Wave with sliders", "y = a·sin(k·x) + b"),
    GraphPreset("Absolute", "y = |x − 2| − 1"),
    GraphPreset("Heart", "(x² + y² − 4)³ − x²·y³ = 0"),
)

/** Calculator syntax the way people write it: x^2 - 3*x becomes x² − 3x. */
fun neatEquation(text: String): String = text
    .replace(Regex("\\^2(?![\\d.])"), "²").replace(Regex("\\^3(?![\\d.])"), "³")
    .replace(Regex("(?<=\\d)\\s*\\*\\s*(?=[a-z(])"), "").replace(Regex("\\s*\\*\\s*"), "·")
    .replace("sqrt(", "√(").replace(Regex("\\bpi\\b"), "π").replace("-", "−").trim()

data class GraphViewport(
    val centerX: Double = 0.0,
    val centerY: Double = 0.0,
    val spanX: Double = 16.0,
    val spanY: Double = 12.0,
) {
    fun xRangeForAspect(widthPx: Float, heightPx: Float): Pair<Double, Double> {
        val safeW = widthPx.coerceAtLeast(1f).toDouble()
        val halfW = spanX * 0.5
        if (safeW <= 0.0) return -8.0 to 8.0
        return (centerX - halfW) to (centerX + halfW)
    }
}

data class PlottedEquationEntry(
    val id: String = UUID.randomUUID().toString(),
    val expressionText: String,
    val colorArgb: Int,
    val visible: Boolean = true,
    val fromHandwriting: Boolean = false,
) {
    val parseResult: EquationParseResult by lazy {
        MathExpressionEvaluator.parseEquation(expressionText)
    }

    val parsedEquation: ParsedPlotEquation?
        get() = (parseResult as? EquationParseResult.Success)?.equation

    val errorMessage: String?
        get() = (parseResult as? EquationParseResult.Error)?.message
}

data class GraphingUiState(
    val isOpen: Boolean = false,
    val equations: List<PlottedEquationEntry> = listOf(
        PlottedEquationEntry(
            id = "default_parabola",
            expressionText = "y = x² − 2",
            colorArgb = 0xFF2356D8.toInt(),
            visible = true,
        ),
    ),
    val selectedEquationId: String? = "default_parabola",
    val parameters: Map<String, Float> = emptyMap(),
    val viewport: GraphViewport = GraphViewport(),
    val traceEnabled: Boolean = false,
    val showKeyPoints: Boolean = true,
    val isRecognizingHandwriting: Boolean = false,
    val statusMessage: String? = null,
)
