package com.example.graphing

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.render.InkPalette
import com.example.ui.components.AppIcons
import com.example.ui.components.Island
import com.example.ui.components.ToolButton
import com.example.ui.maths.withMinus
import com.example.ui.theme.LocalIsDark
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** More labels than this beside one curve would hide it. */
private const val MOST_LABELS = 6

private data class TraceReadout(
    val x: Double,
    val y: Double,
    val slope: Double?,
    val color: Color,
)

@Composable
fun GraphPlotCanvas(
    equations: List<PlottedEquationEntry>,
    selectedEquationId: String?,
    parameters: Map<String, Float>,
    viewport: GraphViewport,
    traceEnabled: Boolean,
    showKeyPoints: Boolean,
    onViewportChange: (GraphViewport) -> Unit,
    onStepZoom: (Double, Float, Float) -> Unit,
    onResetView: () -> Unit,
    onToggleTrace: () -> Unit,
    onToggleKeyPoints: () -> Unit,
    modifier: Modifier = Modifier,
    /** Kept free of buttons and text; the curves are drawn there too. */
    clear: PaddingValues = PaddingValues(0.dp),
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var traceScreenX by remember { mutableStateOf<Float?>(null) }

    val latestViewport by rememberUpdatedState(viewport)
    val latestCanvasSize by rememberUpdatedState(canvasSize)

    val paramDoubles = remember(parameters) {
        parameters.mapValues { it.value.toDouble() }
    }

    // Graph paper like the pages of a note, with the axes in ink
    val palette = if (LocalIsDark.current) InkPalette.DARK else InkPalette.LIGHT
    val minorLine = Color(palette.line).copy(alpha = 0.75f)
    val majorLine = Color(palette.strongLine)
    val axisColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
    val paperColor = Color(palette.paper)

    val labelPaint = remember(density, palette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.muted
            textSize = 11.5f * density
            typeface = runCatching { ResourcesCompat.getFont(context, R.font.nunito_semibold) }.getOrNull() ?: Typeface.SANS_SERIF
        }
    }
    val pointPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 13f * density
            typeface = runCatching { ResourcesCompat.getFont(context, R.font.nunito_bold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
            strokeJoin = Paint.Join.ROUND
        }
    }

    val visibleEquations = remember(equations) {
        equations.filter { it.visible && it.parsedEquation != null }
    }

    // Active traced curve & readout calculation
    val traceReadout: TraceReadout? = remember(
        traceEnabled,
        traceScreenX,
        visibleEquations,
        selectedEquationId,
        paramDoubles,
        viewport,
        canvasSize,
        palette,
    ) {
        if (!traceEnabled || canvasSize.width <= 0 || canvasSize.height <= 0) return@remember null
        val targetX = traceScreenX ?: (canvasSize.width * 0.5f)
        val bounds = GraphViewportMath.computeVisibleBounds(
            viewport,
            canvasSize.width.toFloat(),
            canvasSize.height.toFloat(),
        )
        val (worldX, _) = GraphViewportMath.screenToWorld(
            targetX,
            canvasSize.height * 0.5f,
            bounds,
            canvasSize.width.toFloat(),
            canvasSize.height.toFloat(),
        )
        val preferred = visibleEquations.firstOrNull {
            it.id == selectedEquationId && it.parsedEquation is ParsedPlotEquation.ExplicitY
        } ?: visibleEquations.firstOrNull { it.parsedEquation is ParsedPlotEquation.ExplicitY }
        val explicit = preferred?.parsedEquation as? ParsedPlotEquation.ExplicitY ?: return@remember null
        val worldY = MathExpressionEvaluator.evaluateExplicitY(explicit, worldX, paramDoubles)
            ?: return@remember null
        val slope = MathExpressionEvaluator.evaluateDerivativeAt(explicit, worldX, paramDoubles)
        TraceReadout(
            x = worldX,
            y = worldY,
            slope = slope,
            color = Color(palette.ink(preferred.colorArgb)),
        )
    }

    Box(
        modifier = modifier
            .background(paperColor)
            .onSizeChanged { canvasSize = it },
    ) {
        val interactiveModifier = if (traceEnabled) {
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { traceScreenX = it.x } }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset -> traceScreenX = offset.x },
                        onDrag = { change, _ ->
                            change.consume()
                            traceScreenX = change.position.x.coerceIn(0f, size.width.toFloat())
                        },
                    )
                }
        } else {
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val sz = latestCanvasSize
                        if (sz.width <= 0 || sz.height <= 0) return@detectTransformGestures
                        var next = latestViewport
                        if (abs(pan.x) > 0.01f || abs(pan.y) > 0.01f) {
                            next = GraphViewportMath.panViewportByScreenDelta(
                                viewport = next,
                                dxPx = pan.x,
                                dyPx = pan.y,
                                canvasWidthPx = sz.width.toFloat(),
                                canvasHeightPx = sz.height.toFloat(),
                            )
                        }
                        if (abs(zoom - 1f) > 0.001f) {
                            next = GraphViewportMath.zoomViewportAroundScreenPoint(
                                viewport = next,
                                zoomFactor = zoom.toDouble(),
                                pivotScreenX = centroid.x,
                                pivotScreenY = centroid.y,
                                canvasWidthPx = sz.width.toFloat(),
                                canvasHeightPx = sz.height.toFloat(),
                            )
                        }
                        onViewportChange(next)
                    }
                }
        }

        Canvas(
            modifier = interactiveModifier.clipToBounds().testTag("graph_plot_canvas"),
        ) {
            val w = size.width
            val h = size.height
            // With the keyboard open on a small screen there may be no room for a plot
            if (w < 64f * density || h < 48f * density) return@Canvas

            val bounds = GraphViewportMath.computeVisibleBounds(viewport, w, h)
            val majorStep = GraphViewportMath.computeNiceGridStep(bounds.width, w, targetSpacingPx = 86f * density / 2f)
            val minorStep = majorStep / 5.0

            // 1. Minor grid lines
            val startMinX = floor(bounds.xMin / minorStep).toInt()
            val endMinX = ceil(bounds.xMax / minorStep).toInt()
            for (ix in startMinX..endMinX) {
                val wx = ix * minorStep
                val sx = GraphViewportMath.worldToScreen(wx, 0.0, bounds, w, h).x
                if (sx in 0f..w) {
                    drawLine(
                        color = minorLine,
                        start = Offset(sx, 0f),
                        end = Offset(sx, h),
                        strokeWidth = 0.8f * density,
                    )
                }
            }
            val startMinY = floor(bounds.yMin / minorStep).toInt()
            val endMinY = ceil(bounds.yMax / minorStep).toInt()
            for (iy in startMinY..endMinY) {
                val wy = iy * minorStep
                val sy = GraphViewportMath.worldToScreen(0.0, wy, bounds, w, h).y
                if (sy in 0f..h) {
                    drawLine(
                        color = minorLine,
                        start = Offset(0f, sy),
                        end = Offset(w, sy),
                        strokeWidth = 0.8f * density,
                    )
                }
            }

            // 2. Major grid lines + numeric labels
            val originScreen = GraphViewportMath.worldToScreen(0.0, 0.0, bounds, w, h)
            val xAxisY = originScreen.y.coerceIn(18f * density, h - 18f * density)
            val yAxisX = originScreen.x.coerceIn(22f * density, w - 38f * density)

            val startMajX = floor(bounds.xMin / majorStep).toInt()
            val endMajX = ceil(bounds.xMax / majorStep).toInt()
            for (ix in startMajX..endMajX) {
                val wx = ix * majorStep
                val sx = GraphViewportMath.worldToScreen(wx, 0.0, bounds, w, h).x
                if (sx in 0f..w) {
                    drawLine(
                        color = majorLine,
                        start = Offset(sx, 0f),
                        end = Offset(sx, h),
                        strokeWidth = 1f * density,
                    )
                    if (abs(wx) > majorStep * 1e-3 && sx in 10f * density..w - 10f * density) {
                        val label = withMinus(GraphViewportMath.formatTickNumber(wx, majorStep))
                        labelPaint.textAlign = Paint.Align.CENTER
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            sx,
                            (xAxisY + 14f * density).coerceAtMost(h - 6f * density),
                            labelPaint,
                        )
                    }
                }
            }

            val startMajY = floor(bounds.yMin / majorStep).toInt()
            val endMajY = ceil(bounds.yMax / majorStep).toInt()
            for (iy in startMajY..endMajY) {
                val wy = iy * majorStep
                val sy = GraphViewportMath.worldToScreen(0.0, wy, bounds, w, h).y
                if (sy in 0f..h) {
                    drawLine(
                        color = majorLine,
                        start = Offset(0f, sy),
                        end = Offset(w, sy),
                        strokeWidth = 1f * density,
                    )
                    if (abs(wy) > majorStep * 1e-3 && sy in 8f * density..h - 8f * density) {
                        val label = withMinus(GraphViewportMath.formatTickNumber(wy, majorStep))
                        labelPaint.textAlign = if (originScreen.x > w * 0.82f) Paint.Align.RIGHT else Paint.Align.LEFT
                        val lx = if (originScreen.x > w * 0.82f) yAxisX - 6f * density else yAxisX + 6f * density
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            lx,
                            sy + 4f * density,
                            labelPaint,
                        )
                    }
                }
            }

            // 3. Principal X and Y Axes
            if (originScreen.y in -4f..h + 4f) {
                drawLine(
                    color = axisColor,
                    start = Offset(0f, originScreen.y),
                    end = Offset(w, originScreen.y),
                    strokeWidth = 1.4f * density,
                )
            }
            if (originScreen.x in -4f..w + 4f) {
                drawLine(
                    color = axisColor,
                    start = Offset(originScreen.x, 0f),
                    end = Offset(originScreen.x, h),
                    strokeWidth = 1.4f * density,
                )
            }
            if (originScreen.x in 10f..w - 14f && originScreen.y in 10f..h - 14f) {
                labelPaint.textAlign = Paint.Align.RIGHT
                drawContext.canvas.nativeCanvas.drawText(
                    "0",
                    originScreen.x - 5f * density,
                    originScreen.y + 14f * density,
                    labelPaint,
                )
            }

            // 4. Plot every visible equation cleanly
            val sampleCount = (w / (1.2f * density)).toInt().coerceIn(240, 900)
            val curveStrokeWidth = 2.5f * density

            val labels = mutableListOf<PointLabel>()

            for (entry in visibleEquations) {
                val parsed = entry.parsedEquation ?: continue
                val curveColor = Color(palette.ink(entry.colorArgb))
                val isSelected = entry.id == selectedEquationId
                val strokeW = if (isSelected) curveStrokeWidth * 1.15f else curveStrokeWidth

                when (parsed) {
                    is ParsedPlotEquation.ExplicitY -> {
                        val path = Path()
                        var hasActive = false
                        var prevWorldY: Double? = null
                        var prevScreenY: Float? = null

                        for (i in 0..sampleCount) {
                            val frac = i.toDouble() / sampleCount
                            val wx = bounds.xMin + frac * bounds.width
                            val wy = MathExpressionEvaluator.evaluateExplicitY(parsed, wx, paramDoubles)
                            if (wy == null) {
                                hasActive = false
                                prevWorldY = null
                                prevScreenY = null
                                continue
                            }

                            val pt = GraphViewportMath.worldToScreen(wx, wy, bounds, w, h)
                            val clampedSy = pt.y.coerceIn(-h * 2f, h * 3f)
                            val isDiscontinuity = prevWorldY != null && prevScreenY != null && (
                                (abs(clampedSy - prevScreenY) > h * 0.85f && wy * prevWorldY < 0.0) ||
                                    abs(wy - prevWorldY) > bounds.height * 3.5
                                )

                            if (!hasActive || isDiscontinuity) {
                                path.moveTo(pt.x, clampedSy)
                                hasActive = true
                            } else {
                                path.lineTo(pt.x, clampedSy)
                            }
                            prevWorldY = wy
                            prevScreenY = clampedSy
                        }

                        drawPath(
                            path = path,
                            color = curveColor,
                            style = Stroke(
                                width = strokeW,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )

                        // Key points (roots, y-intercept, local min/max)
                        if (showKeyPoints) {
                            val keyPoints = MathExpressionEvaluator.findKeyPointsInRange(
                                equation = parsed,
                                xMin = bounds.xMin,
                                xMax = bounds.xMax,
                                params = paramDoubles,
                            )
                            for (kp in keyPoints) {
                                val at = GraphViewportMath.worldToScreen(kp.x, kp.y, bounds, w, h)
                                if (at.x !in 4f..w - 4f || at.y !in 4f..h - 4f) continue
                                drawCircle(paperColor, 4.6f * density, at)
                                drawCircle(curveColor, 3.2f * density, at)
                                if (isSelected || visibleEquations.size == 1) labels += PointLabel(at, pair(kp.x, kp.y), curveColor)
                            }
                        }
                    }

                    is ParsedPlotEquation.VerticalX -> {
                        val vx = MathExpressionEvaluator.evaluateNode(parsed.expr, 0.0, 0.0, paramDoubles)
                        if (vx.isFinite()) {
                            val sx = GraphViewportMath.worldToScreen(vx, 0.0, bounds, w, h).x
                            if (sx in -4f..w + 4f) {
                                drawLine(
                                    color = curveColor,
                                    start = Offset(sx, 0f),
                                    end = Offset(sx, h),
                                    strokeWidth = strokeW,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                    }

                    is ParsedPlotEquation.ImplicitCurve -> {
                        val segments = GraphViewportMath.sampleImplicitSegments(
                            equation = parsed,
                            params = paramDoubles,
                            bounds = bounds,
                            canvasWidthPx = w,
                            canvasHeightPx = h,
                            cols = 64,
                            rows = 54,
                        )
                        for (seg in segments) {
                            drawLine(
                                color = curveColor,
                                start = seg.start,
                                end = seg.end,
                                strokeWidth = strokeW,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            }

            // The values at roots, turning points and where the curve meets the axis, as far as there is room
            if (labels.size <= MOST_LABELS && traceReadout == null) {
                val taken = mutableListOf<RectF>()
                for (label in labels) {
                    val width = pointPaint.measureText(label.text)
                    // To the right of its point, except at the edge and beside the y axis, where its numbers are
                    val besideAxis = label.at.x - originScreen.x in -8f * density..30f * density
                    val left = (label.at.x + 8f * density).let { if (besideAxis || it + width > w - 6f * density) label.at.x - 8f * density - width else it }
                    val base = (label.at.y - 8f * density).coerceAtLeast(16f * density)
                    val place = RectF(left - 2f * density, base - 13f * density, left + width + 2f * density, base + 4f * density)
                    if (left < 0f || taken.any { RectF.intersects(it, place) }) continue
                    taken += place
                    val canvas = drawContext.canvas.nativeCanvas
                    pointPaint.style = Paint.Style.STROKE
                    pointPaint.strokeWidth = 4f * density
                    pointPaint.color = palette.paper
                    canvas.drawText(label.text, left, base, pointPaint)
                    pointPaint.style = Paint.Style.FILL
                    pointPaint.color = label.color.toArgb()
                    canvas.drawText(label.text, left, base, pointPaint)
                }
            }

            // 5. Trace crosshair overlay when active
            if (traceReadout != null) {
                val dot = GraphViewportMath.worldToScreen(traceReadout.x, traceReadout.y, bounds, w, h)
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(4f * density, 3f * density), 0f)
                if (dot.x in 0f..w) {
                    drawLine(
                        color = traceReadout.color.copy(alpha = 0.55f),
                        start = Offset(dot.x, 0f),
                        end = Offset(dot.x, h),
                        strokeWidth = 1f * density,
                        pathEffect = dashEffect,
                    )
                }
                if (dot.y in 0f..h) {
                    drawLine(
                        color = traceReadout.color.copy(alpha = 0.55f),
                        start = Offset(0f, dot.y),
                        end = Offset(w, dot.y),
                        strokeWidth = 1f * density,
                        pathEffect = dashEffect,
                    )
                }
                if (dot.x in -12f..w + 12f && dot.y in -12f..h + 12f) {
                    drawCircle(
                        color = traceReadout.color.copy(alpha = 0.25f),
                        radius = 11f * density,
                        center = dot,
                    )
                    drawCircle(
                        color = paperColor,
                        radius = 6f * density,
                        center = dot,
                    )
                    drawCircle(
                        color = traceReadout.color,
                        radius = 4.4f * density,
                        center = dot,
                    )
                }
            }
        }

        if (traceReadout != null) {
            Island(Modifier.align(Alignment.TopStart).padding(clear).padding(10.dp).testTag("graph_trace_readout")) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 9.dp)) {
                    Text(
                        pair(traceReadout.x, traceReadout.y),
                        style = MaterialTheme.typography.titleMedium, color = traceReadout.color,
                    )
                    if (traceReadout.slope != null) {
                        Text("slope " + withMinus(GraphViewportMath.formatCoord(traceReadout.slope)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else if (traceEnabled) {
            Island(Modifier.align(Alignment.TopStart).padding(clear).padding(10.dp)) {
                Text("Nothing to follow here", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
        }

        Island(Modifier.align(Alignment.TopEnd).padding(clear).padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(0.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
                val middleX = canvasSize.width.toFloat()
                val middleY = canvasSize.height.toFloat()
                ToolButton(AppIcons.Trace, "Follow the curve", onToggleTrace, Modifier.testTag("graph_trace_toggle_button"), selected = traceEnabled, size = 45.dp, iconSize = 22.dp)
                ToolButton(AppIcons.Points, "Show roots and turning points", onToggleKeyPoints, Modifier.testTag("graph_keypoints_toggle_button"), selected = showKeyPoints, size = 45.dp, iconSize = 22.dp)
                ToolButton(AppIcons.Minus, "Zoom out", { onStepZoom(0.65, middleX, middleY) }, Modifier.testTag("graph_zoom_out_button"), size = 45.dp, iconSize = 22.dp)
                ToolButton(AppIcons.Plus, "Zoom in", { onStepZoom(1.5, middleX, middleY) }, Modifier.testTag("graph_zoom_in_button"), size = 45.dp, iconSize = 22.dp)
                ToolButton(AppIcons.Home, "Back to the start", onResetView, Modifier.testTag("graph_reset_view_button"), size = 45.dp, iconSize = 22.dp)
            }
        }
    }
}

private fun pair(x: Double, y: Double) = withMinus("(${GraphViewportMath.formatCoord(x)}, ${GraphViewportMath.formatCoord(y)})")

private class PointLabel(val at: Offset, val text: String, val color: Color)
