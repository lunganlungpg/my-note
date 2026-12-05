package com.example.ui.canvas

import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as ComposeStroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.model.DrawingTool
import com.example.model.MathRegion
import com.example.model.PaperStyle
import com.example.model.Point
import com.example.model.SolveState
import com.example.model.Stroke
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.StudioGridAccent
import com.example.ui.theme.StudioGridLine
import com.example.ui.theme.StudioPaper
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private const val STYLUS_PRIORITY_WINDOW_MS = 900L

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MathCanvasView(
    strokes: List<Stroke>,
    mathRegions: List<MathRegion>,
    paperStyle: PaperStyle,
    activeTool: DrawingTool,
    penColorArgb: Int,
    penWidthPx: Float,
    highlighterColorArgb: Int,
    highlighterWidthPx: Float,
    eraserSizeDp: Float,
    selectedStrokeIds: Set<String>,
    selectedRegionIds: Set<String>,
    zoom: Float,
    panOffset: Offset,
    onViewportChange: (Float, Offset) -> Unit,
    onStrokeStarted: () -> Unit,
    onStrokeCompleted: (List<Point>, Float) -> Unit,
    onEraserStarted: () -> Unit,
    onEraseAt: (Float, Float, Float) -> Unit,
    onEraserEnded: () -> Unit,
    onAcceptRegion: (String) -> Unit,
    onRetryRegion: (String) -> Unit,
    onCompleteLasso: (List<PointF>) -> Unit,
    onClearLasso: () -> Unit,
    onStartLassoDrag: () -> Unit,
    onDragLasso: (Float, Float) -> Unit,
    onEndLassoDrag: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density

    val handwrittenTypeface = remember(context) {
        runCatching { ResourcesCompat.getFont(context, R.font.caveat) }.getOrNull() ?: Typeface.SERIF
    }

    val pulseTransition = rememberInfiniteTransition(label = "solving_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_alpha",
    )

    // Active live stroke / lasso / eraser UI states
    val livePoints = remember { mutableStateListOf<Point>() }
    val lassoPolygon = remember { mutableStateListOf<PointF>() }
    var eraserCursorCanvas by remember { mutableStateOf<Offset?>(null) }

    // Pointer gesture tracking (stylus priority, palm rejection, pinch-zoom & pan, tap hit test)
    var lastStylusEventMs by remember { mutableLongStateOf(0L) }
    var isMultiTouchGesture by remember { mutableStateOf(false) }
    var isDraggingLassoSelection by remember { mutableStateOf(false) }
    var lastLassoDragCanvas by remember { mutableStateOf(Offset.Zero) }
    var prevPinchSpan by remember { mutableFloatStateOf(0f) }
    var prevPinchFocus by remember { mutableStateOf(Offset.Zero) }
    var downScreenPos by remember { mutableStateOf(Offset.Zero) }
    var downTimeMs by remember { mutableLongStateOf(0L) }
    var movedBeyondTapSlop by remember { mutableStateOf(false) }
    var ignoreCurrentPointer by remember { mutableStateOf(false) }

    val selectionBounds = remember(strokes, mathRegions, selectedStrokeIds, selectedRegionIds) {
        computeSelectionBounds(strokes, mathRegions, selectedStrokeIds, selectedRegionIds)
    }

    fun screenToCanvas(sx: Float, sy: Float): Offset {
        return Offset(
            x = (sx - panOffset.x) / zoom,
            y = (sy - panOffset.y) / zoom,
        )
    }

    fun tryHandleRegionTap(canvasPt: Offset): Boolean {
        val badgeHitRadius = (28f * density / zoom).coerceAtLeast(24f)
        // 1. Check '?' badges first so tapping '?' beside a preview never accidentally accepts it
        for (region in mathRegions.asReversed()) {
            if (region.state == SolveState.PREVIEW || region.state == SolveState.ERROR) {
                val badgeCenter = region.retryBadgeCenter()
                if (hypot(canvasPt.x - badgeCenter.x, canvasPt.y - badgeCenter.y) <= badgeHitRadius) {
                    onRetryRegion(region.id)
                    return true
                }
            }
        }
        // 2. Check PREVIEW answer hitboxes to accept into permanent dark ink
        val tapPad = 14f * density / zoom
        for (region in mathRegions.asReversed()) {
            if (region.state == SolveState.PREVIEW) {
                val box = region.estimatedAnswerBounds()
                val expanded = RectF(
                    box.left - tapPad,
                    box.top - tapPad,
                    box.right + tapPad,
                    box.bottom + tapPad,
                )
                if (expanded.contains(canvasPt.x, canvasPt.y)) {
                    onAcceptRegion(region.id)
                    return true
                }
            }
        }
        return false
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioPaper)
            .testTag("math_ink_canvas")
            .pointerInteropFilter { event ->
                val now = System.currentTimeMillis()
                val action = event.actionMasked
                val pointerCount = event.pointerCount
                val primaryToolType = event.getToolType(0)

                if (primaryToolType == MotionEvent.TOOL_TYPE_STYLUS ||
                    primaryToolType == MotionEvent.TOOL_TYPE_ERASER
                ) {
                    lastStylusEventMs = now
                }

                // Multi-touch pinch-to-zoom & two-finger pan
                if (pointerCount >= 2) {
                    if (!isMultiTouchGesture) {
                        isMultiTouchGesture = true
                        livePoints.clear()
                        lassoPolygon.clear()
                        eraserCursorCanvas = null
                        if (isDraggingLassoSelection) {
                            isDraggingLassoSelection = false
                            onEndLassoDrag()
                        }
                        val x0 = event.getX(0)
                        val y0 = event.getY(0)
                        val x1 = event.getX(1)
                        val y1 = event.getY(1)
                        prevPinchSpan = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
                        prevPinchFocus = Offset((x0 + x1) / 2f, (y0 + y1) / 2f)
                    } else if (action == MotionEvent.ACTION_MOVE) {
                        val x0 = event.getX(0)
                        val y0 = event.getY(0)
                        val x1 = event.getX(1)
                        val y1 = event.getY(1)
                        val currentSpan = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
                        val currentFocus = Offset((x0 + x1) / 2f, (y0 + y1) / 2f)

                        val zoomFactor = currentSpan / prevPinchSpan
                        val newZoom = (zoom * zoomFactor).coerceIn(0.5f, 3.0f)
                        val actualFactor = newZoom / zoom
                        val panDelta = currentFocus - prevPinchFocus

                        val newPanX = currentFocus.x - (currentFocus.x - panOffset.x) * actualFactor + panDelta.x
                        val newPanY = currentFocus.y - (currentFocus.y - panOffset.y) * actualFactor + panDelta.y
                        onViewportChange(newZoom, Offset(newPanX, newPanY))

                        prevPinchSpan = currentSpan
                        prevPinchFocus = currentFocus
                    }
                    return@pointerInteropFilter true
                }

                if (isMultiTouchGesture) {
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        isMultiTouchGesture = false
                    }
                    return@pointerInteropFilter true
                }

                // Stylus priority & Palm rejection for single-pointer events
                val isFinger = primaryToolType == MotionEvent.TOOL_TYPE_FINGER
                val stylusRecentlyActive = (now - lastStylusEventMs) < STYLUS_PRIORITY_WINDOW_MS
                val touchMajor = event.getTouchMajor(0)
                val isLargePalm = isFinger && (touchMajor > 62f * density || event.getSize(0) > 0.28f)

                val effectiveTool = if (primaryToolType == MotionEvent.TOOL_TYPE_ERASER) {
                    DrawingTool.ERASER
                } else {
                    activeTool
                }

                val sx = event.x
                val sy = event.y
                val canvasPt = screenToCanvas(sx, sy)

                when (action) {
                    MotionEvent.ACTION_DOWN -> {
                        ignoreCurrentPointer = isLargePalm || (isFinger && stylusRecentlyActive)
                        if (ignoreCurrentPointer) return@pointerInteropFilter true

                        downScreenPos = Offset(sx, sy)
                        downTimeMs = now
                        movedBeyondTapSlop = false

                        when (effectiveTool) {
                            DrawingTool.PEN, DrawingTool.HIGHLIGHTER -> {
                                onStrokeStarted()
                                livePoints.clear()
                                livePoints.add(Point(canvasPt.x, canvasPt.y, now))
                            }
                            DrawingTool.ERASER -> {
                                onEraserStarted()
                                eraserCursorCanvas = canvasPt
                                onEraseAt(canvasPt.x, canvasPt.y, eraserSizeDp * density / zoom)
                            }
                            DrawingTool.LASSO -> {
                                val pad = 16f * density / zoom
                                val hitExistingSelection = selectionBounds != null && RectF(
                                    selectionBounds.left - pad,
                                    selectionBounds.top - pad,
                                    selectionBounds.right + pad,
                                    selectionBounds.bottom + pad,
                                ).contains(canvasPt.x, canvasPt.y)

                                if (hitExistingSelection) {
                                    isDraggingLassoSelection = true
                                    lastLassoDragCanvas = canvasPt
                                    onStartLassoDrag()
                                } else {
                                    isDraggingLassoSelection = false
                                    onClearLasso()
                                    lassoPolygon.clear()
                                    lassoPolygon.add(PointF(canvasPt.x, canvasPt.y))
                                }
                            }
                        }
                    }

                    MotionEvent.ACTION_MOVE -> {
                        if (ignoreCurrentPointer) return@pointerInteropFilter true
                        if (!movedBeyondTapSlop &&
                            hypot(sx - downScreenPos.x, sy - downScreenPos.y) > 9f * density
                        ) {
                            movedBeyondTapSlop = true
                        }

                        when (effectiveTool) {
                            DrawingTool.PEN, DrawingTool.HIGHLIGHTER -> {
                                // Process historical points for ultra-smooth handwriting curves
                                for (h in 0 until event.historySize) {
                                    val hPt = screenToCanvas(event.getHistoricalX(0, h), event.getHistoricalY(0, h))
                                    val prev = livePoints.lastOrNull()
                                    if (prev == null || hypot(hPt.x - prev.x, hPt.y - prev.y) >= 1.5f) {
                                        livePoints.add(Point(hPt.x, hPt.y, event.getHistoricalEventTime(h)))
                                    }
                                }
                                val prev = livePoints.lastOrNull()
                                if (prev == null || hypot(canvasPt.x - prev.x, canvasPt.y - prev.y) >= 1.5f) {
                                    livePoints.add(Point(canvasPt.x, canvasPt.y, now))
                                }
                            }
                            DrawingTool.ERASER -> {
                                eraserCursorCanvas = canvasPt
                                onEraseAt(canvasPt.x, canvasPt.y, eraserSizeDp * density / zoom)
                            }
                            DrawingTool.LASSO -> {
                                if (isDraggingLassoSelection) {
                                    val dx = canvasPt.x - lastLassoDragCanvas.x
                                    val dy = canvasPt.y - lastLassoDragCanvas.y
                                    lastLassoDragCanvas = canvasPt
                                    onDragLasso(dx, dy)
                                } else {
                                    val prev = lassoPolygon.lastOrNull()
                                    if (prev == null || hypot(canvasPt.x - prev.x, canvasPt.y - prev.y) >= 4f) {
                                        lassoPolygon.add(PointF(canvasPt.x, canvasPt.y))
                                    }
                                }
                            }
                        }
                    }

                    MotionEvent.ACTION_UP -> {
                        if (ignoreCurrentPointer) {
                            ignoreCurrentPointer = false
                            return@pointerInteropFilter true
                        }

                        val isQuickTap = !movedBeyondTapSlop && (now - downTimeMs) < 320L

                        when (effectiveTool) {
                            DrawingTool.PEN, DrawingTool.HIGHLIGHTER -> {
                                val captured = livePoints.toList()
                                livePoints.clear()
                                if (isQuickTap && tryHandleRegionTap(canvasPt)) {
                                    return@pointerInteropFilter true
                                }
                                if (captured.isNotEmpty()) {
                                    onStrokeCompleted(captured, density)
                                }
                            }
                            DrawingTool.ERASER -> {
                                eraserCursorCanvas = null
                                onEraserEnded()
                            }
                            DrawingTool.LASSO -> {
                                if (isDraggingLassoSelection) {
                                    isDraggingLassoSelection = false
                                    onEndLassoDrag()
                                } else {
                                    val poly = lassoPolygon.toList()
                                    lassoPolygon.clear()
                                    if (isQuickTap && tryHandleRegionTap(canvasPt)) {
                                        return@pointerInteropFilter true
                                    }
                                    if (poly.size >= 3) {
                                        onCompleteLasso(poly)
                                    }
                                }
                            }
                        }
                    }

                    MotionEvent.ACTION_CANCEL -> {
                        ignoreCurrentPointer = false
                        livePoints.clear()
                        lassoPolygon.clear()
                        eraserCursorCanvas = null
                        if (isDraggingLassoSelection) {
                            isDraggingLassoSelection = false
                            onEndLassoDrag()
                        }
                    }
                }
                true
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // 1. Crisp Studio Paper pattern (Grid / Ruled / Blank)
            drawPaperPattern(
                paperStyle = paperStyle,
                density = density,
                zoom = zoom,
                panOffset = panOffset,
            )

            withTransform({
                translate(left = panOffset.x, top = panOffset.y)
                scale(scaleX = zoom, scaleY = zoom, pivot = Offset.Zero)
            }) {
                // 2. Render Highlighter strokes first so translucent highlights sit beneath crisp ink
                for (stroke in strokes) {
                    if (!stroke.isHighlighter) continue
                    drawBezierStrokeCompose(
                        stroke = stroke,
                        isSelected = stroke.id in selectedStrokeIds,
                    )
                }

                // 3. Render Pen strokes
                for (stroke in strokes) {
                    if (stroke.isHighlighter) continue
                    drawBezierStrokeCompose(
                        stroke = stroke,
                        isSelected = stroke.id in selectedStrokeIds,
                    )
                }

                // 4. Render Live active stroke
                if (livePoints.isNotEmpty()) {
                    val isHL = activeTool == DrawingTool.HIGHLIGHTER
                    val liveColor = Color(if (isHL) highlighterColorArgb else penColorArgb)
                    val liveWidth = if (isHL) highlighterWidthPx else penWidthPx
                    drawBezierPointsCompose(
                        points = livePoints,
                        color = liveColor,
                        strokeWidth = liveWidth,
                    )
                }

                // 5. Render Inline Math Regions (SOLVING, PREVIEW, ACCEPTED, ERROR)
                for (region in mathRegions) {
                    drawMathRegionInline(
                        region = region,
                        handwrittenTypeface = handwrittenTypeface,
                        pulseAlpha = pulseAlpha,
                        density = density,
                        isSelected = region.id in selectedRegionIds,
                    )
                }

                // 6. Render active Lasso selection bounding frame
                if (selectionBounds != null) {
                    val pad = 12f
                    drawRect(
                        color = CobaltPrimary.copy(alpha = 0.06f),
                        topLeft = Offset(selectionBounds.left - pad, selectionBounds.top - pad),
                        size = androidx.compose.ui.geometry.Size(
                            selectionBounds.width() + pad * 2f,
                            selectionBounds.height() + pad * 2f,
                        ),
                    )
                    drawRect(
                        color = CobaltPrimary,
                        topLeft = Offset(selectionBounds.left - pad, selectionBounds.top - pad),
                        size = androidx.compose.ui.geometry.Size(
                            selectionBounds.width() + pad * 2f,
                            selectionBounds.height() + pad * 2f,
                        ),
                        style = ComposeStroke(
                            width = 2f / zoom,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f / zoom, 8f / zoom)),
                        ),
                    )
                }

                // 7. Render live Lasso freeform loop
                if (lassoPolygon.size >= 2) {
                    val path = Path().apply {
                        moveTo(lassoPolygon[0].x, lassoPolygon[0].y)
                        for (i in 1 until lassoPolygon.size) {
                            lineTo(lassoPolygon[i].x, lassoPolygon[i].y)
                        }
                    }
                    drawPath(
                        path = path,
                        color = CobaltPrimary,
                        style = ComposeStroke(
                            width = 2.5f / zoom,
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f / zoom, 10f / zoom)),
                        ),
                    )
                }

                // 8. Render Eraser cursor indicator
                eraserCursorCanvas?.let { cursor ->
                    val r = eraserSizeDp * density / zoom
                    drawCircle(
                        color = CobaltPrimary.copy(alpha = 0.12f),
                        radius = r,
                        center = cursor,
                    )
                    drawCircle(
                        color = CobaltPrimary.copy(alpha = 0.65f),
                        radius = r,
                        center = cursor,
                        style = ComposeStroke(width = 1.8f / zoom),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawPaperPattern(
    paperStyle: PaperStyle,
    density: Float,
    zoom: Float,
    panOffset: Offset,
) {
    if (paperStyle == PaperStyle.BLANK) return

    when (paperStyle) {
        PaperStyle.GRID -> {
            val spacing = 24f * density * zoom
            if (spacing < 8f) return
            val majorEvery = 5
            val startCol = floor(-panOffset.x / spacing).toInt()
            val endCol = ceil((size.width - panOffset.x) / spacing).toInt()
            for (c in startCol..endCol) {
                val x = panOffset.x + c * spacing
                val isMajor = c % majorEvery == 0
                drawLine(
                    color = if (isMajor) StudioGridAccent else StudioGridLine,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = if (isMajor) 1.15f else 0.8f,
                )
            }

            val startRow = floor(-panOffset.y / spacing).toInt()
            val endRow = ceil((size.height - panOffset.y) / spacing).toInt()
            for (r in startRow..endRow) {
                val y = panOffset.y + r * spacing
                val isMajor = r % majorEvery == 0
                drawLine(
                    color = if (isMajor) StudioGridAccent else StudioGridLine,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = if (isMajor) 1.15f else 0.8f,
                )
            }
        }

        PaperStyle.RULED -> {
            val spacing = 32f * density * zoom
            if (spacing < 10f) return
            val startRow = floor(-panOffset.y / spacing).toInt()
            val endRow = ceil((size.height - panOffset.y) / spacing).toInt()
            for (r in startRow..endRow) {
                val y = panOffset.y + r * spacing
                drawLine(
                    color = StudioGridLine,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f,
                )
            }
            // Subtle vertical drafting margin line
            val marginX = panOffset.x + 56f * density * zoom
            if (marginX in 0f..size.width) {
                drawLine(
                    color = Color(0xFFFCA5A5).copy(alpha = 0.45f),
                    start = Offset(marginX, 0f),
                    end = Offset(marginX, size.height),
                    strokeWidth = 1.2f,
                )
            }
        }

        PaperStyle.BLANK -> Unit
    }
}

fun DrawScope.drawBezierStrokeCompose(
    stroke: Stroke,
    isSelected: Boolean = false,
) {
    if (isSelected) {
        drawBezierPointsCompose(
            points = stroke.points,
            color = CobaltPrimary.copy(alpha = 0.25f),
            strokeWidth = stroke.width + 10f,
        )
    }
    drawBezierPointsCompose(
        points = stroke.points,
        color = Color(stroke.color),
        strokeWidth = stroke.width,
    )
}

fun DrawScope.drawBezierPointsCompose(
    points: List<Point>,
    color: Color,
    strokeWidth: Float,
) {
    if (points.isEmpty()) return
    if (points.size == 1) {
        drawCircle(
            color = color,
            radius = max(strokeWidth / 2f, 1.5f),
            center = Offset(points[0].x, points[0].y),
        )
        return
    }
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) {
            val prev = points[i - 1]
            val curr = points[i]
            val midX = (prev.x + curr.x) / 2f
            val midY = (prev.y + curr.y) / 2f
            quadraticTo(prev.x, prev.y, midX, midY)
        }
        val last = points.last()
        lineTo(last.x, last.y)
    }
    drawPath(
        path = path,
        color = color,
        style = ComposeStroke(
            width = strokeWidth,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
    )
}

fun DrawScope.drawMathRegionInline(
    region: MathRegion,
    handwrittenTypeface: Typeface,
    pulseAlpha: Float,
    density: Float,
    isSelected: Boolean = false,
) {
    val nativeCanvas = drawContext.canvas.nativeCanvas
    val safeLine = region.lineHeight.coerceIn(32f, 115f)

    when (region.state) {
        SolveState.IDLE, SolveState.DETECTED, SolveState.DEBOUNCING -> Unit

        SolveState.SOLVING -> {
            val badgeCenter = region.retryBadgeCenter()
            drawQuestionBadge(
                nativeCanvas = nativeCanvas,
                cx = badgeCenter.x,
                cy = badgeCenter.y,
                radius = (safeLine * 0.28f).coerceIn(13f * density * 0.55f, 22f * density * 0.65f),
                bgArgb = 0xFFE2E8F0.toInt(),
                fgArgb = 0xFF2563EB.toInt(),
                alpha = (pulseAlpha * 255).toInt().coerceIn(80, 255),
            )
        }

        SolveState.ERROR -> {
            val badgeCenter = region.retryBadgeCenter()
            drawQuestionBadge(
                nativeCanvas = nativeCanvas,
                cx = badgeCenter.x,
                cy = badgeCenter.y,
                radius = (safeLine * 0.3f).coerceIn(15f, 24f),
                bgArgb = 0xFFFEE2E2.toInt(),
                fgArgb = 0xFFE53935.toInt(),
                alpha = 255,
            )
        }

        SolveState.PREVIEW, SolveState.ACCEPTED -> {
            val isPreview = region.state == SolveState.PREVIEW
            val inkColor = if (isPreview) 0xFF888888.toInt() else 0xFF1A1A1A.toInt()

            if (isSelected) {
                val box = region.estimatedAnswerBounds()
                drawRect(
                    color = CobaltPrimary.copy(alpha = 0.14f),
                    topLeft = Offset(box.left - 6f, box.top - 6f),
                    size = androidx.compose.ui.geometry.Size(box.width() + 12f, box.height() + 12f),
                )
            }

            if (isPreview) {
                // Subtle underline hint inviting tap-to-accept
                val box = region.estimatedAnswerBounds()
                drawLine(
                    color = CobaltPrimary.copy(alpha = 0.25f),
                    start = Offset(box.left, box.bottom + 2f),
                    end = Offset(box.right, box.bottom + 2f),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                )
            }

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inkColor
                typeface = handwrittenTypeface
                style = Paint.Style.FILL
            }

            if (region.isMatrix && region.matrixRows.isNotEmpty()) {
                drawMatrixAnswer(
                    nativeCanvas = nativeCanvas,
                    region = region,
                    safeLine = safeLine,
                    inkColor = inkColor,
                    textPaint = textPaint,
                )
            } else {
                val displayText = region.formattedAnswerText()
                if (displayText.isNotBlank()) {
                    textPaint.textSize = safeLine * 0.88f
                    textPaint.textAlign = Paint.Align.LEFT
                    val fm = textPaint.fontMetrics
                    val baselineY = region.anchorPoint.y - (fm.ascent + fm.descent) / 2f
                    nativeCanvas.drawText(displayText, region.anchorPoint.x, baselineY, textPaint)
                }
            }

            if (isPreview) {
                val badgeCenter = region.retryBadgeCenter()
                drawQuestionBadge(
                    nativeCanvas = nativeCanvas,
                    cx = badgeCenter.x,
                    cy = badgeCenter.y,
                    radius = (safeLine * 0.26f).coerceIn(13f, 20f),
                    bgArgb = 0xFFF1F5F9.toInt(),
                    fgArgb = 0xFF64748B.toInt(),
                    alpha = 235,
                )
            }
        }
    }
}

private fun drawMatrixAnswer(
    nativeCanvas: android.graphics.Canvas,
    region: MathRegion,
    safeLine: Float,
    inkColor: Int,
    textPaint: Paint,
) {
    textPaint.textSize = safeLine * 0.65f
    textPaint.textAlign = Paint.Align.CENTER

    val rows = region.matrixRows.size
    val cols = region.matrixRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
    val maxCellTextW = region.matrixRows.flatten().maxOfOrNull { textPaint.measureText(it) } ?: safeLine
    val cellW = max(maxCellTextW + safeLine * 0.38f, safeLine * 0.72f)
    val cellH = safeLine * 0.72f
    val innerPadX = safeLine * 0.26f
    val innerPadY = safeLine * 0.14f
    val totalW = cols * cellW + innerPadX * 2f
    val totalH = rows * cellH + innerPadY * 2f

    val left = region.anchorPoint.x
    val top = region.anchorPoint.y - totalH / 2f
    val right = left + totalW
    val bottom = top + totalH
    val hook = safeLine * 0.22f

    val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkColor
        style = Paint.Style.STROKE
        strokeWidth = (safeLine * 0.055f).coerceIn(2.2f, 4.5f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // Left square bracket '['
    nativeCanvas.drawLine(left + hook, top, left, top, bracketPaint)
    nativeCanvas.drawLine(left, top, left, bottom, bracketPaint)
    nativeCanvas.drawLine(left, bottom, left + hook, bottom, bracketPaint)

    // Right square bracket ']'
    nativeCanvas.drawLine(right - hook, top, right, top, bracketPaint)
    nativeCanvas.drawLine(right, top, right, bottom, bracketPaint)
    nativeCanvas.drawLine(right, bottom, right - hook, bottom, bracketPaint)

    val fm = textPaint.fontMetrics
    val verticalCenterAdjust = -(fm.ascent + fm.descent) / 2f
    for (r in 0 until rows) {
        val row = region.matrixRows[r]
        val cy = top + innerPadY + (r + 0.5f) * cellH
        for (c in row.indices) {
            val cx = left + innerPadX + (c + 0.5f) * cellW
            nativeCanvas.drawText(row[c], cx, cy + verticalCenterAdjust, textPaint)
        }
    }
}

private fun drawQuestionBadge(
    nativeCanvas: android.graphics.Canvas,
    cx: Float,
    cy: Float,
    radius: Float,
    bgArgb: Int,
    fgArgb: Int,
    alpha: Int,
) {
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = bgArgb
        this.alpha = alpha
        style = Paint.Style.FILL
    }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fgArgb
        this.alpha = (alpha * 0.45f).toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
    }
    val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fgArgb
        this.alpha = alpha
        textSize = radius * 1.35f
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    nativeCanvas.drawCircle(cx, cy, radius, bgPaint)
    nativeCanvas.drawCircle(cx, cy, radius, borderPaint)
    val fm = glyphPaint.fontMetrics
    val baseline = cy - (fm.ascent + fm.descent) / 2f
    nativeCanvas.drawText("?", cx, baseline, glyphPaint)
}

private fun computeSelectionBounds(
    strokes: List<Stroke>,
    regions: List<MathRegion>,
    selectedStrokeIds: Set<String>,
    selectedRegionIds: Set<String>,
): RectF? {
    if (selectedStrokeIds.isEmpty() && selectedRegionIds.isEmpty()) return null
    var rect: RectF? = null
    for (s in strokes) {
        if (s.id in selectedStrokeIds) {
            if (rect == null) rect = RectF(s.bounds) else rect.union(s.bounds)
        }
    }
    for (r in regions) {
        if (r.id in selectedRegionIds) {
            val b = r.estimatedAnswerBounds()
            if (rect == null) rect = RectF(b) else rect.union(b)
        }
    }
    return rect
}
