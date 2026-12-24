package com.example.graphing

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.render.InkPalette
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalIsDark
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioGridLine
import com.example.ui.theme.StudioPaper
import com.example.ui.theme.StudioSurface
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

private data class TraceReadout(
    val equationLabel: String,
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

    val minorLine = StudioGridLine.copy(alpha = 0.6f)
    val majorLine = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    val axisColor = SlateInkMuted
    val paperColor = StudioPaper
    val palette = if (LocalIsDark.current) InkPalette.DARK else InkPalette.LIGHT

    val labelPaint = remember(density, axisColor) {
        val mono = runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }
            .getOrNull() ?: Typeface.MONOSPACE
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = axisColor.toArgb()
            textSize = 10.5f * density
            typeface = mono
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
            equationLabel = preferred.expressionText,
            x = worldX,
            y = worldY,
            slope = slope,
            color = Color(palette.ink(preferred.colorArgb)),
        )
    }

    Box(
        modifier = modifier
            .background(StudioPaper)
            .onSizeChanged { canvasSize = it },
    ) {
        val interactiveModifier = if (traceEnabled) {
            Modifier
                .fillMaxSize()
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
                        strokeWidth = 1f,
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
                        strokeWidth = 1f,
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
                        strokeWidth = 1.4f,
                    )
                    if (abs(wx) > majorStep * 1e-3 && sx in 22f..w - 22f) {
                        val label = GraphViewportMath.formatTickNumber(wx, majorStep)
                        labelPaint.textAlign = Paint.Align.CENTER
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            sx,
                            (xAxisY + 13f * density).coerceAtMost(h - 6f * density),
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
                        strokeWidth = 1.4f,
                    )
                    if (abs(wy) > majorStep * 1e-3 && sy in 16f..h - 16f) {
                        val label = GraphViewportMath.formatTickNumber(wy, majorStep)
                        labelPaint.textAlign = if (originScreen.x > w * 0.82f) Paint.Align.RIGHT else Paint.Align.LEFT
                        val lx = if (originScreen.x > w * 0.82f) yAxisX - 6f * density else yAxisX + 6f * density
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            lx,
                            sy + 3.5f * density,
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
                    strokeWidth = 2.0f * density.coerceAtMost(2.5f) / 1.5f,
                )
            }
            if (originScreen.x in -4f..w + 4f) {
                drawLine(
                    color = axisColor,
                    start = Offset(originScreen.x, 0f),
                    end = Offset(originScreen.x, h),
                    strokeWidth = 2.0f * density.coerceAtMost(2.5f) / 1.5f,
                )
            }
            if (originScreen.x in 10f..w - 14f && originScreen.y in 10f..h - 14f) {
                labelPaint.textAlign = Paint.Align.RIGHT
                drawContext.canvas.nativeCanvas.drawText(
                    "0",
                    originScreen.x - 5f * density,
                    originScreen.y + 12f * density,
                    labelPaint,
                )
            }

            // 4. Plot every visible equation cleanly
            val sampleCount = (w / (1.8f * density).coerceAtLeast(1.5f)).toInt().coerceIn(180, 460)
            val curveStrokeWidth = (2.8f * density).coerceIn(3.5f, 8f)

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
                                val kpScreen = GraphViewportMath.worldToScreen(kp.x, kp.y, bounds, w, h)
                                if (kpScreen.x in 4f..w - 4f && kpScreen.y in 4f..h - 4f) {
                                    drawCircle(
                                        color = paperColor,
                                        radius = 5.2f * density / 2f,
                                        center = kpScreen,
                                    )
                                    drawCircle(
                                        color = curveColor,
                                        radius = 3.6f * density / 2f,
                                        center = kpScreen,
                                    )
                                }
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

            // 5. Trace crosshair overlay when active
            if (traceReadout != null) {
                val dot = GraphViewportMath.worldToScreen(traceReadout.x, traceReadout.y, bounds, w, h)
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                if (dot.x in 0f..w) {
                    drawLine(
                        color = traceReadout.color.copy(alpha = 0.55f),
                        start = Offset(dot.x, 0f),
                        end = Offset(dot.x, h),
                        strokeWidth = 1.6f,
                        pathEffect = dashEffect,
                    )
                }
                if (dot.y in 0f..h) {
                    drawLine(
                        color = traceReadout.color.copy(alpha = 0.55f),
                        start = Offset(0f, dot.y),
                        end = Offset(w, dot.y),
                        strokeWidth = 1.6f,
                        pathEffect = dashEffect,
                    )
                }
                if (dot.x in -12f..w + 12f && dot.y in -12f..h + 12f) {
                    drawCircle(
                        color = traceReadout.color.copy(alpha = 0.25f),
                        radius = 12f * density / 2f,
                        center = dot,
                    )
                    drawCircle(
                        color = paperColor,
                        radius = 7f * density / 2f,
                        center = dot,
                    )
                    drawCircle(
                        color = traceReadout.color,
                        radius = 5f * density / 2f,
                        center = dot,
                    )
                }
            }
        }

        // Top-Left Coordinate Readout Badge (when tracing, or subtle hint)
        if (traceReadout != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(clear)
                    .padding(10.dp)
                    .testTag("graph_trace_readout"),
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "(${GraphViewportMath.formatCoord(traceReadout.x)}, ${GraphViewportMath.formatCoord(traceReadout.y)})",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                        )
                        if (traceReadout.slope != null) {
                            Text(
                                text = "m=${GraphViewportMath.formatCoord(traceReadout.slope)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = MaterialTheme.colorScheme.inversePrimary,
                            )
                        }
                    }
                    Text(
                        text = traceReadout.equationLabel,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }

        // Floating Viewport Controls (Top-Right: Trace, Key Points, Zoom +, Zoom -, Reset Origin)
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = StudioSurface.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, StudioBorder),
            shadowElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(clear)
                .padding(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
            ) {
                IconButton(
                    onClick = onToggleTrace,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("graph_trace_toggle_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Timeline,
                        contentDescription = "Trace curve coordinates",
                        tint = if (traceEnabled) CobaltPrimary else SlateInkMuted,
                        modifier = Modifier.size(21.dp),
                    )
                }
                IconButton(
                    onClick = onToggleKeyPoints,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("graph_keypoints_toggle_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.CenterFocusStrong,
                        contentDescription = "Toggle roots and extrema markers",
                        tint = if (showKeyPoints) CobaltPrimary else SlateInkMuted,
                        modifier = Modifier.size(21.dp),
                    )
                }
                IconButton(
                    onClick = {
                        onStepZoom(0.65, canvasSize.width.toFloat(), canvasSize.height.toFloat())
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("graph_zoom_out_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Remove,
                        contentDescription = "Zoom out graph",
                        tint = SlateInk,
                        modifier = Modifier.size(21.dp),
                    )
                }
                IconButton(
                    onClick = {
                        onStepZoom(1.5, canvasSize.width.toFloat(), canvasSize.height.toFloat())
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("graph_zoom_in_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Zoom in graph",
                        tint = SlateInk,
                        modifier = Modifier.size(21.dp),
                    )
                }
                IconButton(
                    onClick = onResetView,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("graph_reset_view_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.MyLocation,
                        contentDescription = "Reset graph origin",
                        tint = SlateInk,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
        }

        // Bottom-left compact domain scale indicator
        val domainText = if (canvasSize.width > 0 && canvasSize.height > 0) {
            val b = GraphViewportMath.computeVisibleBounds(
                viewport,
                canvasSize.width.toFloat(),
                canvasSize.height.toFloat(),
            )
            "x:[${GraphViewportMath.formatCoord(b.xMin)}, ${GraphViewportMath.formatCoord(b.xMax)}]"
        } else {
            "x:[-8, 8]"
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = StudioSurface.copy(alpha = 0.88f),
            border = BorderStroke(1.dp, StudioBorder),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(clear)
                .padding(8.dp),
        ) {
            Text(
                text = if (traceEnabled) "$domainText · drag to trace" else "$domainText · pinch/drag",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = SlateInkMuted,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}
