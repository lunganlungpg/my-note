package com.example.graphing

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

data class GraphSegment(
    val start: Offset,
    val end: Offset,
)

data class GraphBounds(
    val xMin: Double,
    val xMax: Double,
    val yMin: Double,
    val yMax: Double,
) {
    val width: Double get() = xMax - xMin
    val height: Double get() = yMax - yMin
}

/**
 * Deterministic coordinate transforms, adaptive "nice" 1-2-5 grid step calculation,
 * zoom/pan clamping, and marching-squares implicit contour extraction for the 2D grapher.
 */
object GraphViewportMath {

    const val MIN_SPAN_X = 0.05
    const val MAX_SPAN_X = 20_000.0
    const val DEFAULT_SPAN_X = 16.0

    fun computeVisibleBounds(
        viewport: GraphViewport,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
    ): GraphBounds {
        val safeW = max(canvasWidthPx, 1f).toDouble()
        val safeH = max(canvasHeightPx, 1f).toDouble()
        val safeSpanX = viewport.spanX.coerceIn(MIN_SPAN_X, MAX_SPAN_X)
        val halfW = safeSpanX * 0.5
        val halfH = halfW * (safeH / safeW)
        return GraphBounds(
            xMin = viewport.centerX - halfW,
            xMax = viewport.centerX + halfW,
            yMin = viewport.centerY - halfH,
            yMax = viewport.centerY + halfH,
        )
    }

    fun worldToScreen(
        worldX: Double,
        worldY: Double,
        bounds: GraphBounds,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
    ): Offset {
        val sx = ((worldX - bounds.xMin) / bounds.width) * canvasWidthPx
        val sy = ((bounds.yMax - worldY) / bounds.height) * canvasHeightPx
        return Offset(sx.toFloat(), sy.toFloat())
    }

    fun screenToWorld(
        screenX: Float,
        screenY: Float,
        bounds: GraphBounds,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
    ): Pair<Double, Double> {
        val safeW = max(canvasWidthPx, 1f).toDouble()
        val safeH = max(canvasHeightPx, 1f).toDouble()
        val wx = bounds.xMin + (screenX / safeW) * bounds.width
        val wy = bounds.yMax - (screenY / safeH) * bounds.height
        return wx to wy
    }

    fun panViewportByScreenDelta(
        viewport: GraphViewport,
        dxPx: Float,
        dyPx: Float,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
    ): GraphViewport {
        val bounds = computeVisibleBounds(viewport, canvasWidthPx, canvasHeightPx)
        val safeW = max(canvasWidthPx, 1f).toDouble()
        val safeH = max(canvasHeightPx, 1f).toDouble()
        val worldDx = -(dxPx / safeW) * bounds.width
        val worldDy = (dyPx / safeH) * bounds.height
        return viewport.copy(
            centerX = (viewport.centerX + worldDx).coerceIn(-100_000.0, 100_000.0),
            centerY = (viewport.centerY + worldDy).coerceIn(-100_000.0, 100_000.0),
        )
    }

    fun zoomViewportAroundScreenPoint(
        viewport: GraphViewport,
        zoomFactor: Double,
        pivotScreenX: Float,
        pivotScreenY: Float,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
    ): GraphViewport {
        if (!zoomFactor.isFinite() || zoomFactor <= 0.0) return viewport
        val oldBounds = computeVisibleBounds(viewport, canvasWidthPx, canvasHeightPx)
        val (worldFocusX, worldFocusY) = screenToWorld(
            pivotScreenX,
            pivotScreenY,
            oldBounds,
            canvasWidthPx,
            canvasHeightPx,
        )
        val nextSpanX = (viewport.spanX / zoomFactor).coerceIn(MIN_SPAN_X, MAX_SPAN_X)
        val ratio = nextSpanX / viewport.spanX
        val nextCenterX = worldFocusX + (viewport.centerX - worldFocusX) * ratio
        val nextCenterY = worldFocusY + (viewport.centerY - worldFocusY) * ratio
        return viewport.copy(
            centerX = nextCenterX.coerceIn(-100_000.0, 100_000.0),
            centerY = nextCenterY.coerceIn(-100_000.0, 100_000.0),
            spanX = nextSpanX,
        )
    }

    /**
     * Picks clean 1, 2, 5 * 10^n major grid spacing targeting ~75-110px per major division.
     */
    fun computeNiceGridStep(worldSpan: Double, pixelSpan: Float, targetSpacingPx: Float = 88f): Double {
        if (worldSpan <= 0.0 || pixelSpan <= 0f) return 1.0
        val approxCount = max(pixelSpan / targetSpacingPx, 2f).toDouble()
        val rawStep = worldSpan / approxCount
        val mag = 10.0.pow(floor(log10(rawStep)))
        val norm = rawStep / mag
        val niceNorm = when {
            norm < 1.5 -> 1.0
            norm < 3.5 -> 2.0
            norm < 7.5 -> 5.0
            else -> 10.0
        }
        return niceNorm * mag
    }

    fun formatTickNumber(value: Double, step: Double): String {
        if (abs(value) < step * 1e-4) return "0"
        val rounded = (value * 1_000_000.0).roundToLong() / 1_000_000.0
        return when {
            abs(rounded) >= 10_000.0 || (abs(rounded) > 0.0 && abs(rounded) < 0.001) -> {
                String.format(java.util.Locale.US, "%.2g", rounded)
            }
            abs(rounded - rounded.toLong()) < 1e-6 -> rounded.toLong().toString()
            step >= 0.5 -> String.format(java.util.Locale.US, "%.1f", rounded).trimEnd('0').trimEnd('.')
            step >= 0.05 -> String.format(java.util.Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
            else -> String.format(java.util.Locale.US, "%.3f", rounded).trimEnd('0').trimEnd('.')
        }
    }

    fun formatCoord(value: Double): String {
        if (!value.isFinite()) return "—"
        val clean = if (abs(value) < 1e-6) 0.0 else value
        return when {
            abs(clean) >= 1000.0 -> String.format(java.util.Locale.US, "%.1f", clean)
            abs(clean - clean.toLong()) < 1e-3 && abs(clean) < 1e9 -> clean.toLong().toString()
            else -> String.format(java.util.Locale.US, "%.2f", clean).trimEnd('0').trimEnd('.').let { if (it == "-0") "0" else it }
        }
    }

    /**
     * Marching-squares contour generator for implicit curves F(x, y) = 0 (e.g. x^2 + y^2 = 9).
     * Returns screen-space line segments ready for fast Compose Canvas drawing.
     */
    fun sampleImplicitSegments(
        equation: ParsedPlotEquation.ImplicitCurve,
        params: Map<String, Double>,
        bounds: GraphBounds,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        cols: Int = 56,
        rows: Int = 56,
    ): List<GraphSegment> {
        if (canvasWidthPx <= 4f || canvasHeightPx <= 4f) return emptyList()
        val dx = bounds.width / cols
        val dy = bounds.height / rows
        val grid = Array(rows + 1) { DoubleArray(cols + 1) }

        for (r in 0..rows) {
            val wy = bounds.yMin + r * dy
            for (c in 0..cols) {
                val wx = bounds.xMin + c * dx
                grid[r][c] = MathExpressionEvaluator.evaluateNode(equation.diffExpr, wx, wy, params)
            }
        }

        val segments = ArrayList<GraphSegment>(cols * 3)
        val cellW = canvasWidthPx / cols
        val cellH = canvasHeightPx / rows

        fun interp(x1: Float, y1: Float, v1: Double, x2: Float, y2: Float, v2: Double): Offset? {
            if (!v1.isFinite() || !v2.isFinite()) return null
            val denom = v1 - v2
            val t = if (abs(denom) < 1e-12) 0.5f else (v1 / denom).toFloat().coerceIn(0f, 1f)
            return Offset(x1 + t * (x2 - x1), y1 + t * (y2 - y1))
        }

        for (r in 0 until rows) {
            val yBottom = canvasHeightPx - r * cellH
            val yTop = canvasHeightPx - (r + 1) * cellH
            for (c in 0 until cols) {
                val xLeft = c * cellW
                val xRight = (c + 1) * cellW

                // Corner values: bl (r, c), br (r, c+1), tr (r+1, c+1), tl (r+1, c)
                val vBl = grid[r][c]
                val vBr = grid[r][c + 1]
                val vTr = grid[r + 1][c + 1]
                val vTl = grid[r + 1][c]
                if (!vBl.isFinite() || !vBr.isFinite() || !vTr.isFinite() || !vTl.isFinite()) continue

                // Guard against poles/asymptotes producing fake bridges across huge sign jumps
                val maxAbs = max(max(abs(vBl), abs(vBr)), max(abs(vTr), abs(vTl)))
                val minAbs = min(min(abs(vBl), abs(vBr)), min(abs(vTr), abs(vTl)))
                if (minAbs > 50.0 && maxAbs > minAbs * 8.0) continue

                val mask = (if (vBl >= 0.0) 1 else 0) or
                    (if (vBr >= 0.0) 2 else 0) or
                    (if (vTr >= 0.0) 4 else 0) or
                    (if (vTl >= 0.0) 8 else 0)
                if (mask == 0 || mask == 15) continue

                val eBottom by lazy { interp(xLeft, yBottom, vBl, xRight, yBottom, vBr) }
                val eRight by lazy { interp(xRight, yBottom, vBr, xRight, yTop, vTr) }
                val eTop by lazy { interp(xLeft, yTop, vTl, xRight, yTop, vTr) }
                val eLeft by lazy { interp(xLeft, yBottom, vBl, xLeft, yTop, vTl) }

                fun emit(a: Offset?, b: Offset?) {
                    if (a != null && b != null) segments.add(GraphSegment(a, b))
                }

                when (mask) {
                    1, 14 -> emit(eBottom, eLeft)
                    2, 13 -> emit(eBottom, eRight)
                    3, 12 -> emit(eLeft, eRight)
                    4, 11 -> emit(eRight, eTop)
                    5 -> {
                        emit(eBottom, eRight)
                        emit(eLeft, eTop)
                    }
                    6, 9 -> emit(eBottom, eTop)
                    7, 8 -> emit(eLeft, eTop)
                    10 -> {
                        emit(eBottom, eLeft)
                        emit(eRight, eTop)
                    }
                }
            }
        }
        return segments
    }
}
