package com.example.graphing

import androidx.compose.ui.graphics.Color
import java.util.UUID

val GraphCurvePalette: List<Color> = listOf(
    Color(0xFF2563EB), // Studio Cobalt
    Color(0xFFDC2626), // Vermilion Red
    Color(0xFF059669), // Emerald
    Color(0xFF7C3AED), // Violet
    Color(0xFFD97706), // Warm Amber
    Color(0xFF0891B2), // Cyan Teal
)

data class GraphPreset(
    val label: String,
    val equation: String,
)

val GraphQuickPresets: List<GraphPreset> = listOf(
    GraphPreset("Parabola", "y = x^2 - 3*x + 2"),
    GraphPreset("Sine", "y = 2*sin(x)"),
    GraphPreset("Circle", "x^2 + y^2 = 16"),
    GraphPreset("Cubic", "y = x^3 - 3*x"),
    GraphPreset("Tangent", "y = tan(x)"),
    GraphPreset("Wave Param", "y = a*sin(k*x) + b"),
    GraphPreset("Absolute", "y = |x - 2| - 1"),
    GraphPreset("Heart", "(x^2 + y^2 - 4)^3 - x^2 * y^3 = 0"),
)

enum class GraphingInputTab {
    INK_PAD,
    EQUATIONS,
}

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
    val isExpanded: Boolean = false,
    val activeTab: GraphingInputTab = GraphingInputTab.INK_PAD,
    val equations: List<PlottedEquationEntry> = listOf(
        PlottedEquationEntry(
            id = "default_parabola",
            expressionText = "y = x^2 - 2",
            colorArgb = 0xFF2563EB.toInt(),
            visible = true,
        ),
    ),
    val selectedEquationId: String? = "default_parabola",
    val parameters: Map<String, Float> = emptyMap(),
    val viewport: GraphViewport = GraphViewport(),
    val traceEnabled: Boolean = false,
    val showKeyPoints: Boolean = true,
    val isRecognizingHandwriting: Boolean = false,
    val lastRecognitionProvider: String? = null,
    val lastRecognitionLatencyMs: Long? = null,
    val statusMessage: String? = null,
)
