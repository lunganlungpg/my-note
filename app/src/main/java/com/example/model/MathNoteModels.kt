package com.example.model

import android.graphics.PointF
import android.graphics.RectF

data class Point(
    val x: Float,
    val y: Float,
    val timestamp: Long,
)

data class Stroke(
    val id: String,
    val points: List<Point>,
    val color: Int,
    val width: Float,
    val bounds: RectF,
    val isSolvedInk: Boolean = false,
    val isHighlighter: Boolean = false,
) {
    fun translated(dx: Float, dy: Float): Stroke {
        val movedPoints = points.map { Point(it.x + dx, it.y + dy, it.timestamp) }
        val movedBounds = RectF(
            bounds.left + dx,
            bounds.top + dy,
            bounds.right + dx,
            bounds.bottom + dy,
        )
        return copy(points = movedPoints, bounds = movedBounds)
    }
}

enum class SolveState {
    IDLE,
    DETECTED,
    DEBOUNCING,
    SOLVING,
    PREVIEW,
    ACCEPTED,
    ERROR,
}

data class MathRegion(
    val id: String,
    val equalsStrokeIds: Pair<String, String>,
    val anchorPoint: PointF,
    val lineHeight: Float,
    val state: SolveState,
    val answerText: String? = null,
    val isMatrix: Boolean = false,
    val matrixRows: List<List<String>> = emptyList(),
    val strokeHash: String = "",
    val clusteredStrokeIds: Set<String> = emptySet(),
    val errorMessage: String? = null,
    val hasRightHandSide: Boolean = false,
) {
    fun translated(dx: Float, dy: Float): MathRegion = copy(
        anchorPoint = PointF(anchorPoint.x + dx, anchorPoint.y + dy),
    )

    fun formattedAnswerText(): String {
        val raw = answerText.orEmpty().trim()
        if (raw.isEmpty()) return ""
        return if (hasRightHandSide && !raw.startsWith("⇒") && !raw.startsWith("→")) {
            "⇒ $raw"
        } else {
            raw
        }
    }

    fun estimatedAnswerBounds(): RectF {
        val safeLine = lineHeight.coerceIn(32f, 120f)
        return if (isMatrix && matrixRows.isNotEmpty()) {
            val cols = matrixRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
            val rows = matrixRows.size.coerceAtLeast(1)
            val maxChars = matrixRows.flatten().maxOfOrNull { it.length }?.coerceAtLeast(1) ?: 1
            val cellW = (safeLine * 0.55f * maxChars.coerceAtMost(6)).coerceAtLeast(safeLine * 0.7f)
            val cellH = safeLine * 0.72f
            val totalW = cols * cellW + safeLine * 0.9f
            val totalH = rows * cellH + safeLine * 0.35f
            RectF(
                anchorPoint.x,
                anchorPoint.y - totalH / 2f,
                anchorPoint.x + totalW,
                anchorPoint.y + totalH / 2f,
            )
        } else {
            val display = formattedAnswerText()
            val textLen = display.length.coerceAtLeast(2)
            val width = (textLen * safeLine * 0.48f + safeLine * 0.45f).coerceAtLeast(safeLine * 1.2f)
            val halfH = safeLine * 0.58f
            RectF(
                anchorPoint.x,
                anchorPoint.y - halfH,
                anchorPoint.x + width,
                anchorPoint.y + halfH,
            )
        }
    }

    fun retryBadgeCenter(): PointF {
        val box = estimatedAnswerBounds()
        val badgeOffset = (lineHeight * 0.42f).coerceIn(20f, 36f)
        return when (state) {
            SolveState.SOLVING, SolveState.ERROR -> PointF(anchorPoint.x + badgeOffset, anchorPoint.y)
            else -> PointF(box.right + badgeOffset, anchorPoint.y)
        }
    }
}

enum class PaperStyle(val label: String) {
    GRID("Grid"),
    RULED("Ruled"),
    BLANK("Blank"),
}

enum class DrawingTool {
    PEN,
    HIGHLIGHTER,
    ERASER,
    LASSO,
}

enum class EraserMode(val label: String) {
    STROKE("Whole Stroke"),
    PARTIAL("Precision"),
}

enum class ConnectionMode {
    BUILTIN_GEMINI,
    CUSTOM_API_KEY,
}

enum class GeminiModelOption(val modelId: String, val displayName: String) {
    FLASH_LITE("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite"),
    HYDROGEN("gemini-4-hydrogen", "Gemini 4 Hydrogen"),
}

data class AppSettings(
    val connectionMode: ConnectionMode = ConnectionMode.BUILTIN_GEMINI,
    val customApiKey: String = "",
    val defaultModel: GeminiModelOption = GeminiModelOption.FLASH_LITE,
    val autoSolveEnabled: Boolean = true,
    val debounceMs: Long = 750L,
    val defaultPaperStyle: PaperStyle = PaperStyle.GRID,
)

data class NotePageData(
    val id: String,
    val noteId: String,
    val pageIndex: Int,
    val strokes: List<Stroke> = emptyList(),
    val mathRegions: List<MathRegion> = emptyList(),
)

data class NoteDocument(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val paperStyle: PaperStyle,
    val pages: List<NotePageData>,
)

data class NoteLibraryCardData(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val paperStyle: PaperStyle,
    val pageCount: Int,
    val previewStrokes: List<Stroke>,
    val previewRegions: List<MathRegion>,
)

fun computeBounds(points: List<Point>): RectF {
    if (points.isEmpty()) return RectF(0f, 0f, 0f, 0f)
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    for (p in points) {
        if (p.x < minX) minX = p.x
        if (p.y < minY) minY = p.y
        if (p.x > maxX) maxX = p.x
        if (p.y > maxY) maxY = p.y
    }
    return RectF(minX, minY, maxX, maxY)
}
