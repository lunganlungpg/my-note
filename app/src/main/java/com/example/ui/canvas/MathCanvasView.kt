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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as ComposeStroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.math.ShapeSnapper
import com.example.model.BuiltinCalligraphyFont
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.example.model.CalligraphyItem
import com.example.model.CustomHandwritingFont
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
import androidx.compose.runtime.rememberUpdatedState
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max


private data class CachedStrokePath(
    val signature: Long,
    val path: Path,
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MathCanvasView(
    strokes: List<Stroke>,
    mathRegions: List<MathRegion>,
    calligraphyItems: List<CalligraphyItem>,
    customFonts: List<CustomHandwritingFont>,
    activeCalligraphyFontId: String,
    useCalligraphyFontForMath: Boolean,
    paperStyle: PaperStyle,
    activeTool: DrawingTool,
    penColorArgb: Int,
    penWidthPx: Float,
    calligraphyColorArgb: Int,
    calligraphyWidthPx: Float,
    highlighterColorArgb: Int,
    highlighterWidthPx: Float,
    eraserSizeDp: Float,
    selectedStrokeIds: Set<String>,
    selectedRegionIds: Set<String>,
    selectedCalligraphyIds: Set<String>,
    zoom: Float,
    panOffset: Offset,
    onViewportChange: (Float, Offset) -> Unit,
    onCanvasTouchDown: () -> Unit,
    onStrokeStarted: (Offset) -> Unit,
    onStrokeCompleted: (List<Point>, Float, Float) -> Unit,
    onEraserStarted: () -> Unit,
    onEraseAt: (Float, Float, Float) -> Unit,
    onEraserEnded: () -> Unit,
    onAcceptRegion: (String) -> Unit,
    onRetryRegion: (String) -> Unit,
    onEditCalligraphyItem: (String) -> Unit,
    onCompleteLasso: (List<PointF>) -> Unit,
    onClearLasso: () -> Unit,
    onStartLassoDrag: () -> Unit,
    onDragLasso: (Float, Float) -> Unit,
    onEndLassoDrag: () -> Unit,
    stylusOnlyMode: Boolean = false,
    holdToSnapShapes: Boolean = true,
    onTwoFingerUndo: () -> Unit = {},
    onThreeFingerRedo: () -> Unit = {},
    onViewportSizeChanged: (Float, Float) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    val mathFontId = if (useCalligraphyFontForMath) {
        activeCalligraphyFontId
    } else {
        BuiltinCalligraphyFont.CAVEAT.id
    }

    val pulseTransition = rememberInfiniteTransition(label = "solving_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_alpha",
    )

    // Pre-cached stroke paths eliminate per-frame Path allocation for silky-smooth 120Hz rendering
    val strokePathCache = remember { HashMap<String, CachedStrokePath>(128) }
    val livePath = remember { Path() }
    val livePoints = remember { ArrayList<Point>(256) }
    var liveRenderTick by remember { mutableIntStateOf(0) }

    val lassoPolygon = remember { mutableStateListOf<PointF>() }
    var eraserCursorCanvas by remember { mutableStateOf<Offset?>(null) }

    var canvasWidthPx by remember { mutableFloatStateOf(0f) }
    var canvasHeightPx by remember { mutableFloatStateOf(0f) }

    var lastStylusEventMs by remember { mutableLongStateOf(0L) }
    var isMultiTouchGesture by remember { mutableStateOf(false) }
    var multiTouchStartMs by remember { mutableLongStateOf(0L) }
    var multiTouchMaxPointers by remember { mutableIntStateOf(0) }
    var multiTouchStartFocus by remember { mutableStateOf(Offset.Zero) }
    var multiTouchMoved by remember { mutableStateOf(false) }
    var isFingerPalmBlocked by remember { mutableStateOf(false) }
    var shapeSnapJob by remember { mutableStateOf<Job?>(null) }
    var lastSnapAnchorScreen by remember { mutableStateOf(Offset.Zero) }
    var isCurrentStrokeSnapped by remember { mutableStateOf(false) }
    var isDraggingLassoSelection by remember { mutableStateOf(false) }
    var lastLassoDragCanvas by remember { mutableStateOf(Offset.Zero) }
    var prevPinchSpan by remember { mutableFloatStateOf(0f) }
    var prevPinchFocus by remember { mutableStateOf(Offset.Zero) }
    var gestureZoom by remember { mutableFloatStateOf(1f) }
    var gesturePan by remember { mutableStateOf(Offset.Zero) }
    var lastFingerPanPos by remember { mutableStateOf(Offset.Zero) }
    var downScreenPos by remember { mutableStateOf(Offset.Zero) }
    var downTimeMs by remember { mutableLongStateOf(0L) }
    var movedBeyondTapSlop by remember { mutableStateOf(false) }
    var ignoreCurrentPointer by remember { mutableStateOf(false) }
    // The single pointer (by id) that currently draws / erases / lassos; extra contacts are filtered out.
    var trackedPointerId by remember { mutableIntStateOf(MotionEvent.INVALID_POINTER_ID) }

    val currentZoom by rememberUpdatedState(ViewportTransformMath.clampZoom(zoom))
    val currentPanOffset by rememberUpdatedState(ViewportTransformMath.clampPan(panOffset))
    val currentActiveTool by rememberUpdatedState(activeTool)
    val currentStylusOnly by rememberUpdatedState(stylusOnlyMode)
    val currentHoldToSnap by rememberUpdatedState(holdToSnapShapes)
    val currentEraserSizeDp by rememberUpdatedState(eraserSizeDp)
    val currentOnViewportChange by rememberUpdatedState(onViewportChange)
    val currentMathRegions by rememberUpdatedState(mathRegions)
    val currentCalligraphyItems by rememberUpdatedState(calligraphyItems)

    val selectionBounds = remember(
        strokes,
        mathRegions,
        calligraphyItems,
        selectedStrokeIds,
        selectedRegionIds,
        selectedCalligraphyIds,
        canvasWidthPx,
        canvasHeightPx,
        mathFontId,
        customFonts,
    ) {
        computeSelectionBounds(
            context = context,
            strokes = strokes,
            regions = mathRegions,
            calligraphyItems = calligraphyItems,
            selectedStrokeIds = selectedStrokeIds,
            selectedRegionIds = selectedRegionIds,
            selectedCalligraphyIds = selectedCalligraphyIds,
            mathFontId = mathFontId,
            customFonts = customFonts,
            pageWidthPx = canvasWidthPx,
            pageHeightPx = canvasHeightPx,
            density = density,
        )
    }
    val currentSelectionBounds by rememberUpdatedState(selectionBounds)

    fun screenToCanvas(sx: Float, sy: Float): Offset {
        return ViewportTransformMath.screenToCanvas(
            sx = sx,
            sy = sy,
            zoom = currentZoom,
            panOffset = currentPanOffset,
        )
    }

    fun appendLivePoint(pt: Point, force: Boolean = false) {
        val count = livePoints.size
        if (count == 0) {
            livePoints.add(pt)
            livePath.reset()
            livePath.moveTo(pt.x, pt.y)
        } else {
            val prev = livePoints[count - 1]
            val dist = hypot(pt.x - prev.x, pt.y - prev.y)
            val minStep = if (force) 0.25f else (1.0f / zoom.coerceAtLeast(0.45f)).coerceIn(0.35f, 1.4f)
            if (dist < minStep) return
            livePoints.add(pt)
            val midX = (prev.x + pt.x) * 0.5f
            val midY = (prev.y + pt.y) * 0.5f
            livePath.quadraticTo(prev.x, prev.y, midX, midY)
        }
    }

    fun rebuildLivePathFromPoints() {
        livePath.reset()
        if (livePoints.isEmpty()) return
        livePath.moveTo(livePoints[0].x, livePoints[0].y)
        for (i in 1 until livePoints.size) {
            val prev = livePoints[i - 1]
            val curr = livePoints[i]
            livePath.quadraticTo(prev.x, prev.y, (prev.x + curr.x) * 0.5f, (prev.y + curr.y) * 0.5f)
        }
        val last = livePoints.last()
        livePath.lineTo(last.x, last.y)
    }

    fun scheduleHoldToSnapCheck(tool: DrawingTool) {
        shapeSnapJob?.cancel()
        if (!currentHoldToSnap || isCurrentStrokeSnapped) return
        if (tool != DrawingTool.PEN && tool != DrawingTool.HIGHLIGHTER) return
        shapeSnapJob = coroutineScope.launch {
            delay(420L)
            if (livePoints.size < 6 || isCurrentStrokeSnapped) return@launch
            val snapped = ShapeSnapper.trySnap(livePoints.toList(), density, currentZoom) ?: return@launch
            livePoints.clear()
            livePoints.addAll(snapped.snappedPoints)
            rebuildLivePathFromPoints()
            isCurrentStrokeSnapped = true
            liveRenderTick++
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    /** Drops whatever the current contact started (ink, lasso, erase) without committing it. */
    fun discardLiveInteraction() {
        shapeSnapJob?.cancel()
        isCurrentStrokeSnapped = false
        livePoints.clear()
        livePath.reset()
        liveRenderTick++
        lassoPolygon.clear()
        if (eraserCursorCanvas != null) {
            eraserCursorCanvas = null
            onEraserEnded()
        }
        if (isDraggingLassoSelection) {
            isDraggingLassoSelection = false
            onEndLassoDrag()
        }
        isFingerPalmBlocked = false
    }

    fun tryHandleTapHit(canvasPt: Offset): Boolean {
        val safeZoom = currentZoom
        val badgeHitRadius = (28f * density / safeZoom).coerceIn(14f, 68f)
        // 1. Check '?' badges first using active viewport layout coordinates
        for (region in currentMathRegions.asReversed()) {
            if (region.state == SolveState.PREVIEW || region.state == SolveState.ERROR) {
                val layout = PageViewportLayout.computeMathRegionLayout(
                    context = context,
                    region = region,
                    mathFontId = mathFontId,
                    customFonts = customFonts,
                    pageWidthPx = canvasWidthPx,
                    pageHeightPx = canvasHeightPx,
                    density = density,
                )
                val badgeCenter = layout.badgeCenter
                if (hypot(canvasPt.x - badgeCenter.x, canvasPt.y - badgeCenter.y) <= badgeHitRadius) {
                    onRetryRegion(region.id)
                    return true
                }
            }
        }
        // 2. Check PREVIEW math answers to accept into dark ink
        val tapPad = (14f * density / safeZoom).coerceIn(6f, 38f)
        for (region in currentMathRegions.asReversed()) {
            if (region.state == SolveState.PREVIEW) {
                val layout = PageViewportLayout.computeMathRegionLayout(
                    context = context,
                    region = region,
                    mathFontId = mathFontId,
                    customFonts = customFonts,
                    pageWidthPx = canvasWidthPx,
                    pageHeightPx = canvasHeightPx,
                    density = density,
                )
                val box = layout.answerBounds
                if (RectF(box.left - tapPad, box.top - tapPad, box.right + tapPad, box.bottom + tapPad)
                        .contains(canvasPt.x, canvasPt.y)
                ) {
                    onAcceptRegion(region.id)
                    return true
                }
            }
        }
        // 3. Check converted Calligraphy items to open quick style/font editor
        for (item in currentCalligraphyItems.asReversed()) {
            val layout = PageViewportLayout.computeCalligraphyLayout(
                context = context,
                item = item,
                customFonts = customFonts,
                pageWidthPx = canvasWidthPx,
                pageHeightPx = canvasHeightPx,
                density = density,
            )
            val box = layout.bounds
            if (RectF(box.left - tapPad, box.top - tapPad, box.right + tapPad, box.bottom + tapPad)
                    .contains(canvasPt.x, canvasPt.y)
            ) {
                onEditCalligraphyItem(item.id)
                return true
            }
        }
        return false
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioPaper)
            .onSizeChanged { size ->
                val w = size.width.toFloat()
                val h = size.height.toFloat()
                if (w > 0f && h > 0f && (w != canvasWidthPx || h != canvasHeightPx)) {
                    canvasWidthPx = w
                    canvasHeightPx = h
                    onViewportSizeChanged(w, h)
                }
            }
            .testTag("math_ink_canvas")
            .pointerInteropFilter { event ->
                val now = System.currentTimeMillis()
                val action = event.actionMasked
                val pointerCount = event.pointerCount

                if (PalmRejection.hasStylusPointer(event)) {
                    lastStylusEventMs = now
                }
                // A hovering pen arms palm rejection before the nib touches, when the palm usually lands first.
                if (action == MotionEvent.ACTION_HOVER_ENTER ||
                    action == MotionEvent.ACTION_HOVER_MOVE ||
                    action == MotionEvent.ACTION_HOVER_EXIT
                ) {
                    return@pointerInteropFilter false
                }
                val stylusRecentlyActive = (now - lastStylusEventMs) < PalmRejection.STYLUS_PRIORITY_WINDOW_MS

                // Multi-touch: Smooth pinch-to-zoom + 2-finger pan, plus quick 2-finger Undo / 3-finger Redo taps.
                // Only genuine fingers count: a palm resting next to a pen or finger stroke must not
                // wipe the stroke, zoom the page or fire an accidental undo.
                // Once a stroke is actually being inked, a second contact is far more likely to be the
                // writing hand than a deliberate pinch, so it must not wipe the stroke in progress.
                val isActivelyInking = trackedPointerId != MotionEvent.INVALID_POINTER_ID &&
                    movedBeyondTapSlop && !ignoreCurrentPointer && !isFingerPalmBlocked
                if (pointerCount >= 2 &&
                    (isMultiTouchGesture ||
                        (!isActivelyInking && PalmRejection.shouldStartMultiTouch(event, stylusRecentlyActive, density)))
                ) {
                    if (!isMultiTouchGesture) {
                        if (currentActiveTool == DrawingTool.ERASER && trackedPointerId != MotionEvent.INVALID_POINTER_ID) {
                            onEraserEnded()
                        }
                        trackedPointerId = MotionEvent.INVALID_POINTER_ID
                        ignoreCurrentPointer = false
                        isMultiTouchGesture = true
                        shapeSnapJob?.cancel()
                        isCurrentStrokeSnapped = false
                        isFingerPalmBlocked = false
                        multiTouchStartMs = now
                        multiTouchMaxPointers = pointerCount
                        multiTouchMoved = false
                        livePoints.clear()
                        livePath.reset()
                        liveRenderTick++
                        lassoPolygon.clear()
                        eraserCursorCanvas = null
                        if (isDraggingLassoSelection) {
                            isDraggingLassoSelection = false
                            onEndLassoDrag()
                        }
                        gestureZoom = currentZoom
                        gesturePan = currentPanOffset
                        val x0 = event.getX(0)
                        val y0 = event.getY(0)
                        val x1 = event.getX(1)
                        val y1 = event.getY(1)
                        prevPinchSpan = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
                        val focus = Offset((x0 + x1) / 2f, (y0 + y1) / 2f)
                        multiTouchStartFocus = focus
                        prevPinchFocus = focus
                    } else {
                        if (pointerCount > multiTouchMaxPointers) {
                            multiTouchMaxPointers = pointerCount
                        }
                        if (action == MotionEvent.ACTION_MOVE) {
                            val x0 = event.getX(0)
                            val y0 = event.getY(0)
                            val x1 = event.getX(1)
                            val y1 = event.getY(1)
                            val currentSpan = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
                            val currentFocus = Offset((x0 + x1) / 2f, (y0 + y1) / 2f)

                            if (!multiTouchMoved &&
                                (hypot(currentFocus.x - multiTouchStartFocus.x, currentFocus.y - multiTouchStartFocus.y) > 10f * density ||
                                    kotlin.math.abs(currentSpan - prevPinchSpan) > 8f * density)
                            ) {
                                multiTouchMoved = true
                            }

                            if (multiTouchMoved) {
                                val (newZoom, newPan) = ViewportTransformMath.applyPinchGesture(
                                    currentZoom = gestureZoom,
                                    currentPan = gesturePan,
                                    prevFocus = prevPinchFocus,
                                    currentFocus = currentFocus,
                                    prevSpan = prevPinchSpan,
                                    currentSpan = currentSpan,
                                )
                                gestureZoom = newZoom
                                gesturePan = newPan
                                currentOnViewportChange(newZoom, newPan)
                            }
                            prevPinchSpan = currentSpan
                            prevPinchFocus = currentFocus
                        } else if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
                            val x0 = event.getX(0)
                            val y0 = event.getY(0)
                            val x1 = event.getX(1)
                            val y1 = event.getY(1)
                            prevPinchSpan = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
                            prevPinchFocus = Offset((x0 + x1) / 2f, (y0 + y1) / 2f)
                        }
                    }
                    return@pointerInteropFilter true
                }

                if (isMultiTouchGesture) {
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        val elapsed = now - multiTouchStartMs
                        if (action == MotionEvent.ACTION_UP && !multiTouchMoved && elapsed < 270L) {
                            if (multiTouchMaxPointers >= 3) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onThreeFingerRedo()
                            } else if (multiTouchMaxPointers == 2) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onTwoFingerUndo()
                            }
                        }
                        isMultiTouchGesture = false
                        multiTouchMaxPointers = 0
                    }
                    return@pointerInteropFilter true
                }

                val routed = PalmRejection.route(
                    event = event,
                    trackedPointerId = trackedPointerId,
                    trackedIsIgnored = ignoreCurrentPointer,
                    stylusRecentlyActive = stylusRecentlyActive,
                    density = density,
                )
                if (routed == null) {
                    if (action == MotionEvent.ACTION_UP) {
                        // Last contact lifted but it was never the drawing pointer: reset cleanly.
                        trackedPointerId = MotionEvent.INVALID_POINTER_ID
                        ignoreCurrentPointer = false
                    }
                    return@pointerInteropFilter true
                }
                val pIdx = routed.pointerIndex
                val touchAction = routed.action
                if (routed.takeover) {
                    // A pen (or a real finger after a resting palm) replaces the current contact:
                    // throw away whatever the previous contact started drawing.
                    discardLiveInteraction()
                }
                if (touchAction == MotionEvent.ACTION_DOWN) {
                    trackedPointerId = event.getPointerId(pIdx)
                }

                val pointerToolType = event.getToolType(pIdx)
                val isFinger = !PalmRejection.isStylusTool(pointerToolType)
                val isLargePalm = PalmRejection.isPalm(event, pIdx, density)

                // A finger contact that swells to palm size right after landing was a palm all along.
                if (touchAction == MotionEvent.ACTION_MOVE && isFinger && isLargePalm && !ignoreCurrentPointer &&
                    (now - downTimeMs) < PalmRejection.PALM_GROWTH_WINDOW_MS
                ) {
                    discardLiveInteraction()
                    ignoreCurrentPointer = true
                    return@pointerInteropFilter true
                }

                val effectiveTool = if (pointerToolType == MotionEvent.TOOL_TYPE_ERASER) {
                    DrawingTool.ERASER
                } else {
                    currentActiveTool
                }

                val sx = event.getX(pIdx)
                val sy = event.getY(pIdx)
                val canvasPt = screenToCanvas(sx, sy)

                when (touchAction) {
                    MotionEvent.ACTION_DOWN -> {
                        ignoreCurrentPointer = isLargePalm || (isFinger && stylusRecentlyActive)
                        if (ignoreCurrentPointer) return@pointerInteropFilter true

                        onCanvasTouchDown()
                        downScreenPos = Offset(sx, sy)
                        downTimeMs = now
                        movedBeyondTapSlop = false
                        isCurrentStrokeSnapped = false
                        shapeSnapJob?.cancel()

                        // Stylus-Only Mode: finger drags smoothly pan the page; quick taps still accept/retry answers
                        if (currentStylusOnly && isFinger) {
                            isFingerPalmBlocked = true
                            gestureZoom = currentZoom
                            gesturePan = currentPanOffset
                            lastFingerPanPos = Offset(sx, sy)
                            return@pointerInteropFilter true
                        }
                        isFingerPalmBlocked = false

                        when (effectiveTool) {
                            DrawingTool.PEN, DrawingTool.CALLIGRAPHY, DrawingTool.HIGHLIGHTER -> {
                                onStrokeStarted(canvasPt)
                                livePoints.clear()
                                livePath.reset()
                                appendLivePoint(Point(canvasPt.x, canvasPt.y, now), force = true)
                                lastSnapAnchorScreen = Offset(sx, sy)
                                liveRenderTick++
                            }
                            DrawingTool.ERASER -> {
                                onEraserStarted()
                                eraserCursorCanvas = canvasPt
                                onEraseAt(canvasPt.x, canvasPt.y, currentEraserSizeDp * density / currentZoom)
                            }
                            DrawingTool.LASSO -> {
                                val activeSelection = currentSelectionBounds
                                val pad = 16f * density / currentZoom
                                val hitExistingSelection = activeSelection != null && RectF(
                                    activeSelection.left - pad,
                                    activeSelection.top - pad,
                                    activeSelection.right + pad,
                                    activeSelection.bottom + pad,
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

                        if (isFingerPalmBlocked) {
                            if (movedBeyondTapSlop) {
                                val dx = sx - lastFingerPanPos.x
                                val dy = sy - lastFingerPanPos.y
                                lastFingerPanPos = Offset(sx, sy)
                                gesturePan = ViewportTransformMath.clampPan(gesturePan + Offset(dx, dy))
                                currentOnViewportChange(gestureZoom, gesturePan)
                            } else {
                                lastFingerPanPos = Offset(sx, sy)
                            }
                            return@pointerInteropFilter true
                        }

                        when (effectiveTool) {
                            DrawingTool.PEN, DrawingTool.CALLIGRAPHY, DrawingTool.HIGHLIGHTER -> {
                                if (!isCurrentStrokeSnapped) {
                                    for (h in 0 until event.historySize) {
                                        val hPt = screenToCanvas(event.getHistoricalX(pIdx, h), event.getHistoricalY(pIdx, h))
                                        appendLivePoint(Point(hPt.x, hPt.y, event.getHistoricalEventTime(h)))
                                    }
                                    appendLivePoint(Point(canvasPt.x, canvasPt.y, now))
                                    liveRenderTick++
                                    if (hypot(sx - lastSnapAnchorScreen.x, sy - lastSnapAnchorScreen.y) > 5f * density) {
                                        lastSnapAnchorScreen = Offset(sx, sy)
                                        scheduleHoldToSnapCheck(effectiveTool)
                                    }
                                }
                            }
                            DrawingTool.ERASER -> {
                                eraserCursorCanvas = canvasPt
                                onEraseAt(canvasPt.x, canvasPt.y, currentEraserSizeDp * density / currentZoom)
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
                        shapeSnapJob?.cancel()
                        trackedPointerId = MotionEvent.INVALID_POINTER_ID
                        if (ignoreCurrentPointer) {
                            ignoreCurrentPointer = false
                            return@pointerInteropFilter true
                        }

                        if (!movedBeyondTapSlop &&
                            hypot(sx - downScreenPos.x, sy - downScreenPos.y) > 9f * density
                        ) {
                            movedBeyondTapSlop = true
                        }
                        val isQuickTap = !movedBeyondTapSlop && (now - downTimeMs) < 320L

                        if (isFingerPalmBlocked) {
                            isFingerPalmBlocked = false
                            if (isQuickTap) {
                                tryHandleTapHit(canvasPt)
                            }
                            return@pointerInteropFilter true
                        }

                        when (effectiveTool) {
                            DrawingTool.PEN, DrawingTool.CALLIGRAPHY, DrawingTool.HIGHLIGHTER -> {
                                // Always record the final ACTION_UP endpoint so fast horizontal flicks of '=' keep full width
                                if (!isCurrentStrokeSnapped) {
                                    appendLivePoint(Point(canvasPt.x, canvasPt.y, now), force = true)
                                }
                                val captured = livePoints.toList()
                                livePoints.clear()
                                livePath.reset()
                                isCurrentStrokeSnapped = false
                                liveRenderTick++
                                if (isQuickTap && tryHandleTapHit(canvasPt)) {
                                    return@pointerInteropFilter true
                                }
                                if (captured.isNotEmpty()) {
                                    onStrokeCompleted(captured, density, currentZoom)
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
                                    if (isQuickTap && tryHandleTapHit(canvasPt)) {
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
                        shapeSnapJob?.cancel()
                        trackedPointerId = MotionEvent.INVALID_POINTER_ID
                        ignoreCurrentPointer = false
                        isFingerPalmBlocked = false
                        isCurrentStrokeSnapped = false
                        livePoints.clear()
                        livePath.reset()
                        liveRenderTick++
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
            // Read liveRenderTick so live stroke updates invalidate Canvas with zero extra recomposition
            @Suppress("UNUSED_VARIABLE")
            val tick = liveRenderTick
            val safeZoom = ViewportTransformMath.clampZoom(zoom)
            val safePan = ViewportTransformMath.clampPan(panOffset)

            // 1. Crisp Studio Paper pattern transformed seamlessly with live zoom & pan
            drawPaperPattern(
                paperStyle = paperStyle,
                density = density,
                zoom = safeZoom,
                panOffset = safePan,
            )

            withTransform({
                translate(left = safePan.x, top = safePan.y)
                scale(scaleX = safeZoom, scaleY = safeZoom, pivot = Offset.Zero)
            }) {
                // 2. Highlighter strokes beneath crisp ink
                for (stroke in strokes) {
                    if (!stroke.isHighlighter) continue
                    drawCachedStroke(
                        stroke = stroke,
                        cache = strokePathCache,
                        isSelected = stroke.id in selectedStrokeIds,
                    )
                }

                // 3. Pen & Calligraphy raw strokes (using pre-cached Bezier Paths)
                for (stroke in strokes) {
                    if (stroke.isHighlighter) continue
                    drawCachedStroke(
                        stroke = stroke,
                        cache = strokePathCache,
                        isSelected = stroke.id in selectedStrokeIds,
                    )
                }

                // 4. Incremental Live Stroke (zero per-frame rebuild!)
                if (livePoints.isNotEmpty()) {
                    val liveColor = Color(
                        when (activeTool) {
                            DrawingTool.HIGHLIGHTER -> highlighterColorArgb
                            DrawingTool.CALLIGRAPHY -> calligraphyColorArgb
                            else -> penColorArgb
                        },
                    )
                    val liveWidth = when (activeTool) {
                        DrawingTool.HIGHLIGHTER -> highlighterWidthPx
                        DrawingTool.CALLIGRAPHY -> calligraphyWidthPx
                        else -> penWidthPx
                    }
                    if (livePoints.size == 1) {
                        drawCircle(
                            color = liveColor,
                            radius = max(liveWidth / 2f, 1.5f),
                            center = Offset(livePoints[0].x, livePoints[0].y),
                        )
                    } else {
                        drawPath(
                            path = livePath,
                            color = liveColor,
                            style = ComposeStroke(
                                width = liveWidth,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                    }
                }

                // 5. Converted Real-Time Calligraphy & Personal Handwriting Items (clamped & wrapped inside 100% page)
                val nativeCanvas = drawContext.canvas.nativeCanvas
                val pageW = if (canvasWidthPx > 0f) canvasWidthPx else size.width
                val pageH = if (canvasHeightPx > 0f) canvasHeightPx else size.height
                for (item in calligraphyItems) {
                    val itemLayout = PageViewportLayout.computeCalligraphyLayout(
                        context = context,
                        item = item,
                        customFonts = customFonts,
                        pageWidthPx = pageW,
                        pageHeightPx = pageH,
                        density = density,
                    )
                    val isSelected = item.id in selectedCalligraphyIds
                    if (isSelected) {
                        val b = itemLayout.bounds
                        drawRect(
                            color = CobaltPrimary.copy(alpha = 0.14f),
                            topLeft = Offset(b.left - 8f, b.top - 6f),
                            size = Size(b.width() + 16f, b.height() + 12f),
                        )
                    }
                    CalligraphyFontRenderer.drawStyledText(
                        canvas = nativeCanvas,
                        context = context,
                        text = item.text,
                        anchorX = itemLayout.anchorX,
                        anchorY = itemLayout.anchorY,
                        fontSizePx = item.fontSizePx,
                        colorArgb = item.colorArgb,
                        fontId = item.fontId,
                        customFonts = customFonts,
                        maxWidthPx = itemLayout.maxWidthPx,
                        autoShrinkMinScale = itemLayout.autoShrinkMinScale,
                    )
                }

                // 6. Inline Math Regions (SOLVING, PREVIEW, ACCEPTED, ERROR — strictly bounded inside 100% page)
                for (region in mathRegions) {
                    drawMathRegionInline(
                        context = context,
                        region = region,
                        mathFontId = mathFontId,
                        customFonts = customFonts,
                        pulseAlpha = pulseAlpha,
                        density = density,
                        pageWidthPx = pageW,
                        pageHeightPx = pageH,
                        isSelected = region.id in selectedRegionIds,
                    )
                }

                // 7. Lasso selection bounding frame
                if (selectionBounds != null) {
                    val pad = 12f
                    drawRect(
                        color = CobaltPrimary.copy(alpha = 0.06f),
                        topLeft = Offset(selectionBounds.left - pad, selectionBounds.top - pad),
                        size = Size(selectionBounds.width() + pad * 2f, selectionBounds.height() + pad * 2f),
                    )
                    drawRect(
                        color = CobaltPrimary,
                        topLeft = Offset(selectionBounds.left - pad, selectionBounds.top - pad),
                        size = Size(selectionBounds.width() + pad * 2f, selectionBounds.height() + pad * 2f),
                        style = ComposeStroke(
                            width = 2f / safeZoom,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f / safeZoom, 8f / safeZoom)),
                        ),
                    )
                }

                // 8. Live Lasso loop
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
                            width = 2.5f / safeZoom,
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f / safeZoom, 10f / safeZoom)),
                        ),
                    )
                }

                // 9. Eraser live circular cursor
                eraserCursorCanvas?.let { cursor ->
                    val r = eraserSizeDp * density / safeZoom
                    drawCircle(
                        color = CobaltPrimary.copy(alpha = 0.12f),
                        radius = r,
                        center = cursor,
                    )
                    drawCircle(
                        color = CobaltPrimary.copy(alpha = 0.65f),
                        radius = r,
                        center = cursor,
                        style = ComposeStroke(width = 1.8f / safeZoom),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawCachedStroke(
    stroke: Stroke,
    cache: HashMap<String, CachedStrokePath>,
    isSelected: Boolean,
) {
    val pts = stroke.points
    if (pts.isEmpty()) return
    if (pts.size == 1) {
        if (isSelected) {
            drawCircle(
                color = CobaltPrimary.copy(alpha = 0.25f),
                radius = max((stroke.width + 10f) / 2f, 4f),
                center = Offset(pts[0].x, pts[0].y),
            )
        }
        drawCircle(
            color = Color(stroke.color),
            radius = max(stroke.width / 2f, 1.5f),
            center = Offset(pts[0].x, pts[0].y),
        )
        return
    }

    val sig = (pts.size.toLong() shl 32) xor
        (stroke.bounds.left.toBits().toLong() * 31L + stroke.bounds.top.toBits().toLong())
    val cached = cache[stroke.id]
    val path = if (cached != null && cached.signature == sig) {
        cached.path
    } else {
        val built = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                val prev = pts[i - 1]
                val curr = pts[i]
                quadraticTo(prev.x, prev.y, (prev.x + curr.x) * 0.5f, (prev.y + curr.y) * 0.5f)
            }
            val last = pts.last()
            lineTo(last.x, last.y)
        }
        if (cache.size > 600) cache.clear()
        cache[stroke.id] = CachedStrokePath(sig, built)
        built
    }

    if (isSelected) {
        drawPath(
            path = path,
            color = CobaltPrimary.copy(alpha = 0.25f),
            style = ComposeStroke(
                width = stroke.width + 10f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }

    drawPath(
        path = path,
        color = Color(stroke.color),
        style = ComposeStroke(
            width = stroke.width,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
    )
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

        PaperStyle.DOTTED -> {
            val spacing = 24f * density * zoom
            if (spacing < 10f) return
            val dotRadius = (1.35f * density * zoom.coerceIn(0.65f, 1.4f)).coerceIn(1.2f, 3.2f)
            val startCol = floor(-panOffset.x / spacing).toInt()
            val endCol = ceil((size.width - panOffset.x) / spacing).toInt()
            val startRow = floor(-panOffset.y / spacing).toInt()
            val endRow = ceil((size.height - panOffset.y) / spacing).toInt()
            for (r in startRow..endRow) {
                val y = panOffset.y + r * spacing
                for (c in startCol..endCol) {
                    val x = panOffset.x + c * spacing
                    drawCircle(
                        color = StudioGridAccent,
                        radius = dotRadius,
                        center = Offset(x, y),
                    )
                }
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
            quadraticTo(prev.x, prev.y, (prev.x + curr.x) / 2f, (prev.y + curr.y) / 2f)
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
    context: android.content.Context,
    region: MathRegion,
    mathFontId: String,
    customFonts: List<CustomHandwritingFont>,
    pulseAlpha: Float,
    density: Float,
    pageWidthPx: Float = 0f,
    pageHeightPx: Float = 0f,
    isSelected: Boolean = false,
) {
    val nativeCanvas = drawContext.canvas.nativeCanvas
    val safeLine = region.lineHeight.coerceIn(32f, 140f)
    val layout = PageViewportLayout.computeMathRegionLayout(
        context = context,
        region = region,
        mathFontId = mathFontId,
        customFonts = customFonts,
        pageWidthPx = pageWidthPx,
        pageHeightPx = pageHeightPx,
        density = density,
    )

    when (region.state) {
        SolveState.IDLE, SolveState.DETECTED -> Unit

        SolveState.DEBOUNCING -> {
            // Instant subtle tactile cue the moment '=' is recognized so it always feels alive
            val dotRadius = (safeLine * 0.10f).coerceIn(4.5f, 8.5f)
            val cx = layout.anchorX + dotRadius * 2.2f
            val cy = layout.anchorY
            drawCircle(
                color = CobaltPrimary.copy(alpha = (pulseAlpha * 0.75f).coerceIn(0.25f, 0.85f)),
                radius = dotRadius,
                center = Offset(cx, cy),
            )
        }

        SolveState.SOLVING -> {
            drawQuestionBadge(
                nativeCanvas = nativeCanvas,
                cx = layout.badgeCenter.x,
                cy = layout.badgeCenter.y,
                radius = layout.badgeRadius,
                bgArgb = 0xFFE2E8F0.toInt(),
                fgArgb = 0xFF2563EB.toInt(),
                alpha = (pulseAlpha * 255).toInt().coerceIn(80, 255),
            )
        }

        SolveState.ERROR -> {
            drawQuestionBadge(
                nativeCanvas = nativeCanvas,
                cx = layout.badgeCenter.x,
                cy = layout.badgeCenter.y,
                radius = layout.badgeRadius,
                bgArgb = 0xFFFEE2E2.toInt(),
                fgArgb = 0xFFE53935.toInt(),
                alpha = 255,
            )
        }

        SolveState.PREVIEW, SolveState.ACCEPTED -> {
            val isPreview = region.state == SolveState.PREVIEW
            val inkColor = if (isPreview) 0xFF888888.toInt() else 0xFF1A1A1A.toInt()
            val box = layout.answerBounds

            if (isSelected) {
                drawRect(
                    color = CobaltPrimary.copy(alpha = 0.14f),
                    topLeft = Offset(box.left - 6f, box.top - 6f),
                    size = Size(box.width() + 12f, box.height() + 12f),
                )
            }

            if (isPreview) {
                drawLine(
                    color = CobaltPrimary.copy(alpha = 0.25f),
                    start = Offset(box.left, box.bottom + 2f),
                    end = Offset(box.right, box.bottom + 2f),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                )
            }

            if (region.isMatrix && region.matrixRows.isNotEmpty() && layout.matrixMetrics != null) {
                val tf = CalligraphyFontRenderer.resolveTypeface(context, mathFontId, customFonts)
                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = inkColor
                    typeface = tf
                    style = Paint.Style.FILL
                }
                drawMatrixAnswer(
                    nativeCanvas = nativeCanvas,
                    region = region,
                    metrics = layout.matrixMetrics,
                    inkColor = inkColor,
                    textPaint = textPaint,
                )
            } else {
                val displayText = region.formattedAnswerText()
                if (displayText.isNotBlank()) {
                    CalligraphyFontRenderer.drawStyledText(
                        canvas = nativeCanvas,
                        context = context,
                        text = displayText,
                        anchorX = layout.anchorX,
                        anchorY = layout.anchorY,
                        fontSizePx = layout.fontSizePx,
                        colorArgb = inkColor,
                        fontId = mathFontId,
                        customFonts = customFonts,
                        maxWidthPx = layout.maxWidthPx,
                        autoShrinkMinScale = layout.autoShrinkMinScale,
                    )
                }
            }

            if (isPreview) {
                drawQuestionBadge(
                    nativeCanvas = nativeCanvas,
                    cx = layout.badgeCenter.x,
                    cy = layout.badgeCenter.y,
                    radius = layout.badgeRadius,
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
    metrics: MatrixRenderMetrics,
    inkColor: Int,
    textPaint: Paint,
) {
    textPaint.textSize = metrics.textSizePx
    textPaint.textAlign = Paint.Align.CENTER

    val rows = region.matrixRows.size
    val left = metrics.left
    val top = metrics.top
    val right = metrics.right
    val bottom = metrics.bottom
    val hook = metrics.hook

    val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkColor
        style = Paint.Style.STROKE
        strokeWidth = metrics.strokeWidthPx
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    nativeCanvas.drawLine(left + hook, top, left, top, bracketPaint)
    nativeCanvas.drawLine(left, top, left, bottom, bracketPaint)
    nativeCanvas.drawLine(left, bottom, left + hook, bottom, bracketPaint)
    nativeCanvas.drawLine(right - hook, top, right, top, bracketPaint)
    nativeCanvas.drawLine(right, top, right, bottom, bracketPaint)
    nativeCanvas.drawLine(right, bottom, right - hook, bottom, bracketPaint)

    val fm = textPaint.fontMetrics
    val verticalCenterAdjust = -(fm.ascent + fm.descent) / 2f
    for (r in 0 until rows) {
        val row = region.matrixRows[r]
        val cy = top + metrics.innerPadY + (r + 0.5f) * metrics.cellH
        for (c in row.indices) {
            val cx = left + metrics.innerPadX + (c + 0.5f) * metrics.cellW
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
    context: android.content.Context,
    strokes: List<Stroke>,
    regions: List<MathRegion>,
    calligraphyItems: List<CalligraphyItem>,
    selectedStrokeIds: Set<String>,
    selectedRegionIds: Set<String>,
    selectedCalligraphyIds: Set<String>,
    mathFontId: String,
    customFonts: List<CustomHandwritingFont>,
    pageWidthPx: Float,
    pageHeightPx: Float,
    density: Float,
): RectF? {
    if (selectedStrokeIds.isEmpty() && selectedRegionIds.isEmpty() && selectedCalligraphyIds.isEmpty()) return null
    var rect: RectF? = null
    for (s in strokes) {
        if (s.id in selectedStrokeIds) {
            if (rect == null) rect = RectF(s.bounds) else rect.union(s.bounds)
        }
    }
    for (r in regions) {
        if (r.id in selectedRegionIds) {
            val b = PageViewportLayout.computeMathRegionLayout(
                context = context,
                region = r,
                mathFontId = mathFontId,
                customFonts = customFonts,
                pageWidthPx = pageWidthPx,
                pageHeightPx = pageHeightPx,
                density = density,
            ).answerBounds
            if (rect == null) rect = RectF(b) else rect.union(b)
        }
    }
    for (c in calligraphyItems) {
        if (c.id in selectedCalligraphyIds) {
            val b = PageViewportLayout.computeCalligraphyLayout(
                context = context,
                item = c,
                customFonts = customFonts,
                pageWidthPx = pageWidthPx,
                pageHeightPx = pageHeightPx,
                density = density,
            ).bounds
            if (rect == null) rect = RectF(b) else rect.union(b)
        }
    }
    return rect
}
