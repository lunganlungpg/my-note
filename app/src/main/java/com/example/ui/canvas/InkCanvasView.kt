package com.example.ui.canvas

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.OverScroller
import androidx.compose.ui.geometry.Offset
import com.example.math.ShapeSnapper
import com.example.model.DrawingTool
import com.example.model.MathRegion
import com.example.model.NotePageData
import com.example.model.PageSpace
import com.example.model.PaperStyle
import com.example.model.Point
import com.example.model.SolveState
import com.example.model.include
import com.example.render.AnswerElement
import com.example.render.AnswerLayout
import com.example.render.ElementPainter
import com.example.render.InkGeometry
import com.example.render.InkPalette
import com.example.render.InkTileCache
import com.example.render.NoteLineElement
import com.example.render.PageElement
import com.example.render.PageFonts
import com.example.render.PageScene
import com.example.render.PaperPattern
import com.example.render.TextElement
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** What the canvas should show and how the pen behaves. All sizes are in page units unless they end in Dp. */
data class CanvasModel(
    val page: NotePageData,
    val paperStyle: PaperStyle = PaperStyle.GRID,
    val palette: InkPalette = InkPalette.LIGHT,
    val fonts: PageFonts,
    val tool: DrawingTool = DrawingTool.PEN,
    val inkColor: Int = 0xFF20242F.toInt(),
    val inkWidth: Float = 6f,
    val eraserRadiusDp: Float = 14f,
    val selectedIds: Set<String> = emptySet(),
    val fingerScrolls: Boolean = false,
    val snapShapes: Boolean = true,
    val usePressure: Boolean = true,
)

/** Part of the page on screen: zoom, and the page position at the top left of the free area. */
data class Viewport(val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f)

interface CanvasListener {
    /** A pen, finger or eraser touched or left the page; the toolbars step aside in between. */
    fun onWritingChanged(isWriting: Boolean) {}
    fun onStrokeStarted(x: Float, y: Float) {}
    fun onStrokeFinished(points: List<Point>, zoom: Float) {}
    fun onEraserStarted() {}
    fun onErase(fromX: Float, fromY: Float, toX: Float, toY: Float, radius: Float) {}
    fun onEraserFinished() {}
    fun onLasso(polygon: List<PointF>) {}
    fun onSelectAt(elementId: String?) {}
    fun onSelectionMoved(dx: Float, dy: Float) {}
    fun onSelectionScaled(factor: Float, pivotX: Float, pivotY: Float) {}
    fun onAnswerTapped(regionId: String) {}
    fun onRetryTapped(regionId: String) {}
    fun onTextTapped(itemId: String) {}
    /** An empty spot was tapped with the text tool. */
    fun onPlaceText(x: Float, y: Float) {}
    /** The pen or eraser is at this point of the screen, in pixels. */
    fun onPenAt(x: Float, y: Float) {}
    fun onUndoGesture() {}
    fun onRedoGesture() {}
    fun onViewportChanged(viewport: Viewport, visible: RectF) {}
    fun onStylusDetected() {}
    /** Where this page was last looked at, so rotating the phone or flipping pages keeps your place. */
    fun rememberedViewport(pageId: String): Viewport? = null
}

/**
 * The writing surface. Finished ink lives in [InkTileCache]; only the stroke being drawn, the selection and
 * small animated marks are drawn live, so pen input stays quick however full the page is.
 */
@SuppressLint("ViewConstructor")
class InkCanvasView(context: Context) : View(context) {

    var listener: CanvasListener = object : CanvasListener {}

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private val density = resources.displayMetrics.density
    private val baseScale = PageSpace.baseScale(density)
    private val painter = ElementPainter(context)
    private val cache = InkTileCache(painter)
    private val pattern = PaperPattern()
    private var scene: PageScene? = null
    private var model: CanvasModel? = null
    private var elements: List<PageElement> = emptyList()
    private var selected: List<PageElement> = emptyList()
    private var content = RectF()

    private var zoom = 1f
    private var pan = Offset.Zero
    private var viewportPlaced = false
    private var insets = Rect()

    private val scale: Float get() = zoom * baseScale

    // --- What the app tells the view ---

    fun show(next: CanvasModel) {
        val old = model
        model = next
        if (old?.palette != next.palette) {
            painter.palette = next.palette
            pattern.palette = next.palette
            cache.clear()
        }
        if (scene == null || old?.fonts != next.fonts) {
            scene = PageScene(context, next.fonts)
            cache.clear()
        }
        val pageChanged = old == null || old.page.id != next.page.id
        if (pageChanged) {
            cache.clear()
            cancelGesture()
            setWriting(false)
        }
        if (old == null || pageChanged || old.page !== next.page || old.selectedIds != next.selectedIds ||
            old.palette != next.palette || old.fonts != next.fonts
        ) {
            val all = scene!!.elements(next.page)
            elements = all
            selected = if (next.selectedIds.isEmpty()) emptyList() else all.filter { it.id in next.selectedIds }
            if (old == null || pageChanged) arriving.clear() else noticeAnswers(old.page, next.page)
            updateCache(next)
            content = PageScene.contentBounds(all) ?: RectF()
            settling = null
            if (drag == Drag.NONE) resetSelectionTransform()
            if (pageChanged) placeViewport(listener.rememberedViewport(next.page.id))
        }
        if (old?.tool != next.tool && gesture == Gesture.NONE) lasso.clear()
        invalidate()
    }

    /** Answers that came a moment ago, with the time they came. They are written out instead of just appearing. */
    private val arriving = HashMap<String, Long>()

    private fun noticeAnswers(before: NotePageData, now: NotePageData) {
        if (before.mathRegions === now.mathRegions) return
        val open = before.mathRegions.filterNot(AnswerLayout::hasAnswer).mapTo(HashSet()) { it.id }
        val rewritten = before.mathRegions.filter { it.note != null }.associate { it.id to it.note?.text }
        for (region in now.mathRegions) {
            val isNew = region.id in open || (region.id in rewritten && rewritten[region.id] != region.note?.text)
            if (isNew && AnswerLayout.hasAnswer(region) && animates()) arriving[region.id] = SystemClock.uptimeMillis()
        }
        arriving.keys.retainAll(now.mathRegions.mapTo(HashSet()) { it.id })
    }

    /** False when the phone's owner turned animations off. */
    private fun animates(): Boolean = isAttachedToWindow && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())

    private fun updateCache(model: CanvasModel) {
        val live = model.selectedIds + arriving.keys
        cache.update(if (live.isEmpty()) elements else elements.filterNot { it.id in live }, model.fonts)
    }

    /** Space covered by toolbars. A new page starts just below and beside them. */
    fun setContentInsets(left: Int, top: Int, right: Int, bottom: Int) {
        val next = Rect(left, top, right, bottom)
        if (next == insets) return
        val atStart = viewportPlaced && zoom == 1f && pan == Offset(insets.left.toFloat(), insets.top.toFloat())
        insets = next
        if (atStart) moveTo(1f, Offset(left.toFloat(), top.toFloat()), finished = true) else reportViewport()
    }

    /** @param viewport where the page was last looked at, or null to choose a sensible start. */
    fun placeViewport(viewport: Viewport?) {
        scroller.forceFinished(true)
        if (width == 0 || height == 0) {
            pendingViewport = viewport
            viewportPlaced = false
            return
        }
        viewportPlaced = true
        if (viewport != null) {
            val s = ViewportTransformMath.clampZoom(viewport.zoom) * baseScale
            moveTo(viewport.zoom, Offset(insets.left - viewport.x * s, insets.top - viewport.y * s), finished = true)
        } else {
            // A page written on a wider screen is shown whole
            val room = (width - insets.left - insets.right).toFloat().coerceAtLeast(1f)
            val needed = (max(content.right, 0f) - min(content.left, 0f) + 12f * PageSpace.REFERENCE_DENSITY) * baseScale
            val fit = if (needed > room * 1.02f) (room / needed).coerceIn(0.45f, 1f) else 1f
            val start = min(0f, content.left) * fit * baseScale
            moveTo(fit, Offset(insets.left - start, insets.top.toFloat()), finished = true)
        }
    }

    private var pendingViewport: Viewport? = null

    fun zoomBy(factor: Float) {
        val pivot = Offset(width / 2f, height / 2f)
        val (nextZoom, nextPan) = ViewportTransformMath.stepZoomAroundPoint(zoom, pan, factor, pivot)
        glideTo(nextZoom, nextPan)
    }

    fun resetZoom() {
        val pivot = Offset(insets.left.toFloat(), height / 2f)
        val (nextZoom, nextPan) = ViewportTransformMath.stepZoomAroundPoint(zoom, pan, 1f / zoom, pivot)
        glideTo(nextZoom, Offset(homeX(nextZoom * baseScale), nextPan.y))
    }

    private var glide: ValueAnimator? = null
    private var glideZooms = false

    /** Moves the page smoothly. A finger on it takes over at any time. */
    private fun glideTo(nextZoom: Float, nextPan: Offset) {
        glide?.cancel()
        if (!animates()) return moveTo(nextZoom, nextPan, finished = true)
        val fromZoom = zoom
        val fromPan = pan
        glideZooms = abs(nextZoom / zoom - 1f) > 0.001f
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener {
                val t = it.animatedValue as Float
                moveTo(fromZoom + (nextZoom - fromZoom) * t, fromPan + (nextPan - fromPan) * t, finished = false)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    glide = null
                    glideZooms = false
                    reportViewport()
                    invalidate()
                }
            })
            start()
        }
    }

    /** Where the left edge of the page belongs. */
    private fun homeX(at: Float = scale): Float = insets.left - min(0f, content.left) * at

    /** Everything written fits across the screen, so there is no reason to be scrolled sideways. */
    private fun fitsAcross(): Boolean = (max(content.right, 0f) - min(content.left, 0f)) * scale <= width - insets.left - insets.right

    private var sideways = false

    /** Scrolling up and down stays exactly that, unless the finger clearly goes sideways. */
    private fun straightened(step: Offset, total: Offset): Offset {
        if (abs(total.x) > 40f * density && abs(total.x) > abs(total.y)) sideways = true
        return if (!sideways && fitsAcross() && abs(pan.x - homeX()) < 1.5f) Offset(0f, step.y) else step
    }

    /** Where a height on the page currently is on screen, in pixels from the top. */
    fun screenY(pageY: Float): Float = pageY * scale + pan.y

    /** Scrolls so that [area] (page units) is on screen, if it isn't already. */
    fun reveal(area: RectF) {
        // Never pull the page away from under the pen
        if (gesture != Gesture.NONE) return
        val box = RectF(area.left * scale + pan.x, area.top * scale + pan.y, area.right * scale + pan.x, area.bottom * scale + pan.y)
        val margin = 16f * density
        var dx = 0f
        var dy = 0f
        if (box.right > width - insets.right - margin) dx = width - insets.right - margin - box.right
        if (box.left + dx < insets.left + margin) dx = insets.left + margin - box.left
        if (box.bottom > height - insets.bottom - margin) dy = height - insets.bottom - margin - box.bottom
        if (box.top + dy < insets.top + margin) dy = insets.top + margin - box.top
        if (dx != 0f || dy != 0f) glideTo(zoom, pan + Offset(dx, dy))
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        super.onSizeChanged(w, h, oldW, oldH)
        if (w == 0 || h == 0) return
        if (!viewportPlaced) {
            placeViewport(pendingViewport)
            pendingViewport = null
        } else {
            moveTo(zoom, pan, finished = true)
        }
    }

    fun release() {
        cancelGesture()
        cache.release()
    }

    // --- Viewport ---

    private fun toPage(x: Float, y: Float) = Offset((x - pan.x) / scale, (y - pan.y) / scale)

    private fun moveTo(nextZoom: Float, nextPan: Offset, finished: Boolean) {
        zoom = ViewportTransformMath.clampZoom(nextZoom)
        val limited = ViewportTransformMath.limitPan(
            ViewportTransformMath.clampPan(nextPan), scale, width.toFloat(), height.toFloat(),
            content.left, content.top, content.right, content.bottom,
        )
        // Whole pixels at rest keep cached ink sharp
        pan = Offset(Math.round(limited.x).toFloat(), Math.round(limited.y).toFloat())
        if (finished) reportViewport()
        invalidate()
    }

    private fun reportViewport() {
        if (width == 0 || !viewportPlaced) return
        val topLeft = toPage(insets.left.toFloat(), insets.top.toFloat())
        val bottomRight = toPage((width - insets.right).toFloat(), (height - insets.bottom).toFloat())
        listener.onViewportChanged(Viewport(zoom, topLeft.x, topLeft.y), RectF(topLeft.x, topLeft.y, bottomRight.x, bottomRight.y))
    }

    private val scroller = OverScroller(context)
    private var velocity: VelocityTracker? = null

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            moveTo(zoom, Offset(scroller.currX.toFloat(), scroller.currY.toFloat()), finished = scroller.isFinished)
            postInvalidateOnAnimation()
        }
    }

    private fun fling() {
        val tracker = velocity ?: return
        tracker.computeCurrentVelocity(1000, 9000f * density)
        val vx = if (!sideways && fitsAcross() && abs(pan.x - homeX()) < 1.5f) 0f else tracker.xVelocity
        val vy = tracker.yVelocity
        if (hypot(vx, vy) < 160f * density) return
        scroller.fling(
            pan.x.toInt(), pan.y.toInt(), vx.toInt(), vy.toInt(),
            Int.MIN_VALUE / 2, Int.MAX_VALUE / 2, Int.MIN_VALUE / 2, Int.MAX_VALUE / 2,
        )
        postInvalidateOnAnimation()
    }

    // --- Drawing ---

    private val livePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private class Settling(val shape: InkGeometry.Shape, val color: Int, val width: Float, val until: Long)

    /** The stroke just lifted, shown until the page that contains it arrives. */
    private var settling: Settling? = null

    override fun onDraw(canvas: Canvas) {
        val model = model ?: return
        canvas.drawColor(model.palette.paper)
        pattern.draw(canvas, model.paperStyle, width.toFloat(), height.toFloat(), scale, pan.x, pan.y, density)

        if (glideZooms || (gesture == Gesture.PINCH && zoomChanging)) {
            cache.drawStretched(canvas, width, height, scale, pan.x, pan.y)
        } else {
            val budget = if (gesture == Gesture.INK) 2_000_000L else 9_000_000L
            if (cache.draw(canvas, width, height, scale, pan.x, pan.y, budget)) postInvalidateOnAnimation()
        }

        canvas.save()
        canvas.translate(pan.x, pan.y)
        canvas.scale(scale, scale)
        drawSelection(canvas, model)
        drawArriving(canvas, model)
        drawMarks(canvas, model)
        settling?.let {
            if (SystemClock.uptimeMillis() > it.until) settling = null else painter.ink.draw(canvas, it.shape, it.color, it.width)
        }
        if (livePoints.isNotEmpty()) {
            val shape = InkGeometry.shape(livePoints, model.inkWidth, model.tool == DrawingTool.CALLIGRAPHY)
            painter.ink.draw(canvas, shape, model.palette.ink(model.inkColor), model.inkWidth)
        }
        drawLasso(canvas, model)
        drawEraser(canvas, model)
        canvas.restore()
    }

    /** Writes new answers from left to right, an explanation line by line. */
    private fun drawArriving(canvas: Canvas, model: CanvasModel) {
        if (arriving.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        val written = mutableListOf<String>()
        for ((id, since) in arriving) {
            val parts = elements.filter { it.id == id }
            val length = parts.sumOf { it.bounds.width().toDouble() }.toFloat()
            // Quick enough not to keep anyone waiting: under half a second for a number, two for a proof
            val duration = (length / (PageSpace.REFERENCE_DENSITY * 3.2f)).coerceIn(320f, 1900f)
            val progress = (now - since) / duration
            if (progress >= 1f) written += id
            var left = length * progress
            for (part in parts) {
                if (left <= 0f) break
                val area = part.bounds
                canvas.save()
                if (left < area.width()) canvas.clipRect(area.left, area.top, area.left + left, area.bottom)
                painter.draw(canvas, part, model.fonts)
                canvas.restore()
                left -= area.width()
            }
        }
        if (written.isNotEmpty()) {
            arriving.keys.removeAll(written.toSet())
            updateCache(model)
        }
        postInvalidateOnAnimation()
    }

    private fun drawSelection(canvas: Canvas, model: CanvasModel) {
        if (selected.isEmpty()) return
        canvas.save()
        canvas.translate(moveX, moveY)
        val box = selectionBox() ?: return canvas.restore()
        canvas.scale(resize, resize, box.left, box.top)
        val glow = (model.palette.accent and 0x00FFFFFF) or 0x38000000
        for (element in selected) {
            if (element is com.example.render.InkElement) {
                painter.ink.draw(canvas, element.shape, glow, element.stroke.width, extraWidth = 5f * PageSpace.REFERENCE_DENSITY)
            }
        }
        for (element in selected) painter.draw(canvas, element, model.fonts)
        val unit = density / (scale * resize)
        framePaint.color = model.palette.accent
        framePaint.strokeWidth = 1.5f * unit
        framePaint.pathEffect = DashPathEffect(floatArrayOf(7f * unit, 5f * unit), 0f)
        canvas.drawRoundRect(box, 6f * unit, 6f * unit, framePaint)
        framePaint.pathEffect = null
        livePaint.style = Paint.Style.FILL
        livePaint.color = model.palette.accent
        canvas.drawCircle(box.right, box.bottom, 8f * unit, livePaint)
        livePaint.color = model.palette.paper
        canvas.drawCircle(box.right, box.bottom, 4.5f * unit, livePaint)
        canvas.restore()
    }

    private fun selectionBox(): RectF? {
        val first = selected.firstOrNull() ?: return null
        val pad = 6f * PageSpace.REFERENCE_DENSITY
        return RectF(first.bounds).apply {
            selected.forEach { include(it.bounds) }
            inset(-pad, -pad)
        }
    }

    /** Progress dots while the AI is working, and a marker where something went wrong. */
    private fun drawMarks(canvas: Canvas, model: CanvasModel) {
        var animate = false
        for (region in model.page.mathRegions) {
            when (region.state) {
                SolveState.DEBOUNCING, SolveState.SOLVING -> {
                    val r = (region.lineHeight * 0.09f).coerceIn(2f * PageSpace.REFERENCE_DENSITY, 4f * PageSpace.REFERENCE_DENSITY)
                    val time = SystemClock.uptimeMillis() / 260.0
                    val dots = if (region.state == SolveState.SOLVING) 3 else 1
                    livePaint.style = Paint.Style.FILL
                    livePaint.color = model.palette.accent
                    for (i in 0 until dots) {
                        livePaint.alpha = (150 + 105 * sin(time - i * 0.9)).toInt().coerceIn(40, 255)
                        canvas.drawCircle(region.anchorPoint.x + r + i * r * 3.2f, region.anchorPoint.y, r, livePaint)
                    }
                    livePaint.alpha = 255
                    animate = true
                }
                SolveState.ERROR -> {
                    val placed = AnswerLayout.place(context, region, model.fonts.mathFontId, model.fonts.custom)
                    livePaint.style = Paint.Style.FILL
                    livePaint.color = model.palette.error
                    canvas.drawCircle(placed.badge.x, placed.badge.y, placed.badgeRadius, livePaint)
                    livePaint.color = if (model.palette.isDark) 0xFF1B1B1F.toInt() else 0xFFFFFFFF.toInt()
                    livePaint.textAlign = Paint.Align.CENTER
                    livePaint.isFakeBoldText = true
                    livePaint.textSize = placed.badgeRadius * 1.5f
                    canvas.drawText("!", placed.badge.x, placed.badge.y - (livePaint.ascent() + livePaint.descent()) / 2f, livePaint)
                }
                else -> Unit
            }
        }
        if (animate) postInvalidateDelayed(32)
    }

    private val lasso = ArrayList<PointF>()

    private fun drawLasso(canvas: Canvas, model: CanvasModel) {
        if (lasso.size < 2) return
        val path = Path().apply {
            moveTo(lasso[0].x, lasso[0].y)
            for (i in 1 until lasso.size) lineTo(lasso[i].x, lasso[i].y)
        }
        val unit = density / scale
        livePaint.style = Paint.Style.FILL
        livePaint.color = (model.palette.accent and 0x00FFFFFF) or 0x16000000
        canvas.drawPath(path, livePaint)
        framePaint.color = model.palette.accent
        framePaint.strokeWidth = 1.8f * unit
        framePaint.pathEffect = DashPathEffect(floatArrayOf(8f * unit, 6f * unit), 0f)
        canvas.drawPath(path, framePaint)
        framePaint.pathEffect = null
    }

    private var eraserAt: Offset? = null

    private fun drawEraser(canvas: Canvas, model: CanvasModel) {
        val at = eraserAt ?: return
        val radius = model.eraserRadiusDp * density / scale
        livePaint.style = Paint.Style.FILL
        livePaint.color = (model.palette.muted and 0x00FFFFFF) or 0x24000000
        canvas.drawCircle(at.x, at.y, radius, livePaint)
        framePaint.color = model.palette.muted
        framePaint.strokeWidth = 1.2f * density / scale
        canvas.drawCircle(at.x, at.y, radius, framePaint)
    }

    // --- Touch ---

    private enum class Gesture { NONE, INK, ERASE, LASSO, SELECTION, SCROLL, PINCH, IGNORED }
    private enum class Drag { NONE, MOVE, RESIZE }

    private var gesture = Gesture.NONE
    private var drag = Drag.NONE
    private val livePoints = ArrayList<Point>(256)
    private var trackedPointer = MotionEvent.INVALID_POINTER_ID
    private var downAt = Offset.Zero
    private var downTime = 0L
    private var lastAt = Offset.Zero
    private var movedPastSlop = false
    private var snapped = false
    private var snapAnchor = Offset.Zero
    private var lastStylusTime = -10_000L
    private var stylusAnnounced = false
    private var moveX = 0f
    private var moveY = 0f
    private var resize = 1f
    private val snapCheck = Runnable { trySnap() }

    // Two or more fingers
    private var pinchStart = 0L
    private var pinchFingers = 0
    private var pinchMoved = false
    private var pinchStartSpan = 0f
    private var pinchStartFocus = Offset.Zero
    private var pinchSpan = 0f
    private var pinchFocus = Offset.Zero
    private var zoomChanging = false

    override fun onHoverEvent(event: MotionEvent): Boolean {
        // A hovering pen arms palm rejection before the hand lands
        if (PalmRejection.hasStylusPointer(event)) lastStylusTime = event.eventTime
        return super.onHoverEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_SCROLL) return super.onGenericMotionEvent(event)
        scroller.forceFinished(true)
        val step = 64f * density
        val vertical = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        val horizontal = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
        if (event.metaState and android.view.KeyEvent.META_CTRL_ON != 0) {
            val (nextZoom, nextPan) = ViewportTransformMath.stepZoomAroundPoint(zoom, pan, if (vertical > 0) 1.12f else 1 / 1.12f, Offset(event.x, event.y))
            moveTo(nextZoom, nextPan, finished = true)
        } else {
            moveTo(zoom, pan + Offset(-horizontal * step, vertical * step), finished = true)
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility") // Drawing can't be done with a click; the page's content is read out as its description
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val model = model ?: return false
        val now = event.eventTime
        val action = PalmRejection.normalisedAction(event)
        if (action == MotionEvent.ACTION_DOWN) {
            scroller.forceFinished(true)
            glide?.cancel()
            requestUnbufferedDispatch(event)
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        if (PalmRejection.hasStylusPointer(event)) {
            lastStylusTime = now
            if (!stylusAnnounced) {
                stylusAnnounced = true
                listener.onStylusDetected()
            }
        }
        val penRecently = now - lastStylusTime < PalmRejection.STYLUS_PRIORITY_WINDOW_MS

        // A second contact while ink is flowing is the writing hand, not a pinch
        val isInking = (gesture == Gesture.INK || gesture == Gesture.ERASE) && movedPastSlop
        if (event.pointerCount >= 2 &&
            (gesture == Gesture.PINCH || (!isInking && PalmRejection.shouldStartMultiTouch(event, penRecently, density)))
        ) {
            pinch(event, action, now)
            return true
        }
        if (gesture == Gesture.PINCH) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) finishPinch(action, now)
            return true
        }

        val routed = PalmRejection.route(event, trackedPointer, gesture == Gesture.IGNORED, penRecently, density)
        if (routed == null) {
            if (action == MotionEvent.ACTION_UP) finishContact()
            return true
        }
        if (routed.takeover) cancelGesture()
        val index = routed.pointerIndex
        when (routed.action) {
            MotionEvent.ACTION_DOWN -> begin(event, index, model, penRecently, now)
            MotionEvent.ACTION_MOVE -> move(event, index, model, now)
            MotionEvent.ACTION_UP -> end(event, index, model, now)
            else -> {
                cancelGesture()
                finishContact()
            }
        }
        return true
    }

    private fun begin(event: MotionEvent, index: Int, model: CanvasModel, penRecently: Boolean, now: Long) {
        trackedPointer = event.getPointerId(index)
        downAt = Offset(event.getX(index), event.getY(index))
        lastAt = downAt
        downTime = now
        movedPastSlop = false
        sideways = false
        snapped = false
        settling = null
        val toolType = event.getToolType(index)
        val isPen = PalmRejection.isStylusTool(toolType) || toolType == MotionEvent.TOOL_TYPE_MOUSE
        if (!isPen && (penRecently || PalmRejection.isPalm(event, index, density))) {
            gesture = Gesture.IGNORED
            return
        }
        val tool = if (toolType == MotionEvent.TOOL_TYPE_ERASER || PalmRejection.isSideButtonDown(event)) DrawingTool.ERASER else model.tool
        if (tool == DrawingTool.TEXT || (!isPen && model.fingerScrolls)) {
            gesture = Gesture.SCROLL
            velocity = VelocityTracker.obtain().also { track(it, event) }
            return
        }
        setWriting(true)
        listener.onPenAt(downAt.x, downAt.y)
        val at = toPage(downAt.x, downAt.y)
        when (tool) {
            DrawingTool.PEN, DrawingTool.CALLIGRAPHY, DrawingTool.HIGHLIGHTER -> {
                gesture = Gesture.INK
                listener.onStrokeStarted(at.x, at.y)
                livePoints.clear()
                flow = START_FLOW
                livePoints += Point(at.x, at.y, now, pressure(event, index, -1, model))
                snapAnchor = downAt
            }
            DrawingTool.ERASER -> {
                gesture = Gesture.ERASE
                eraserAt = at
                listener.onEraserStarted()
                erase(at, at, model)
            }
            DrawingTool.LASSO -> {
                val box = selectionBox()
                val reach = 26f * density / scale
                gesture = Gesture.SELECTION
                drag = when {
                    box != null && hypot(at.x - box.right, at.y - box.bottom) < reach -> Drag.RESIZE
                    box != null && box.contains(at.x, at.y) -> Drag.MOVE
                    else -> Drag.NONE
                }
                if (drag == Drag.NONE) {
                    gesture = Gesture.LASSO
                    lasso.clear()
                    lasso += PointF(at.x, at.y)
                }
            }
            DrawingTool.TEXT -> Unit
        }
        invalidate()
    }

    private fun move(event: MotionEvent, index: Int, model: CanvasModel, now: Long) {
        val here = Offset(event.getX(index), event.getY(index))
        if (!movedPastSlop && (here - downAt).getDistance() > 7f * density) movedPastSlop = true
        // A fingertip that swells right after landing was a palm all along
        if (gesture != Gesture.IGNORED && now - downTime < PalmRejection.PALM_GROWTH_WINDOW_MS && PalmRejection.isPalm(event, index, density)) {
            cancelGesture()
            gesture = Gesture.IGNORED
            return
        }
        when (gesture) {
            Gesture.INK -> {
                if (!snapped) {
                    for (h in 0 until event.historySize) {
                        addPoint(event.getHistoricalX(index, h), event.getHistoricalY(index, h), event.getHistoricalEventTime(h), pressure(event, index, h, model))
                    }
                    addPoint(here.x, here.y, now, pressure(event, index, -1, model))
                    if ((here - snapAnchor).getDistance() > 4f * density) {
                        snapAnchor = here
                        removeCallbacks(snapCheck)
                        if (model.snapShapes && model.tool != DrawingTool.CALLIGRAPHY) postDelayed(snapCheck, HOLD_TO_SNAP_MS)
                    }
                }
            }
            Gesture.ERASE -> {
                var from = toPage(lastAt.x, lastAt.y)
                for (h in 0 until event.historySize) {
                    val to = toPage(event.getHistoricalX(index, h), event.getHistoricalY(index, h))
                    if ((to - from).getDistance() * scale > 3f * density) { erase(from, to, model); from = to }
                }
                val to = toPage(here.x, here.y)
                erase(from, to, model)
                eraserAt = to
            }
            Gesture.LASSO -> {
                val at = toPage(here.x, here.y)
                val last = lasso.last()
                if (hypot(at.x - last.x, at.y - last.y) * scale > 3f * density) lasso += PointF(at.x, at.y)
            }
            Gesture.SELECTION -> if (movedPastSlop) {
                val at = toPage(here.x, here.y)
                val start = toPage(downAt.x, downAt.y)
                if (drag == Drag.MOVE) {
                    moveX = at.x - start.x
                    moveY = at.y - start.y
                } else {
                    selectionBox()?.let { box ->
                        val before = hypot(box.width(), box.height()).coerceAtLeast(1f)
                        val after = max(at.x - box.left, 0f) * box.width() / before + max(at.y - box.top, 0f) * box.height() / before
                        resize = (after / before).coerceIn(0.2f, 6f)
                    }
                }
            }
            Gesture.SCROLL -> {
                velocity?.let { track(it, event) }
                if (movedPastSlop) moveTo(zoom, pan + straightened(here - lastAt, here - downAt), finished = false)
            }
            else -> Unit
        }
        lastAt = here
        if (writing) listener.onPenAt(here.x, here.y)
        invalidate()
    }

    private fun end(event: MotionEvent, index: Int, model: CanvasModel, now: Long) {
        val here = Offset(event.getX(index), event.getY(index))
        val isTap = !movedPastSlop && now - downTime < TAP_MS
        val at = toPage(here.x, here.y)
        when (gesture) {
            Gesture.INK -> {
                if (!snapped) addPoint(here.x, here.y, now, livePoints.lastOrNull()?.pressure ?: 1f)
                if (!(isTap && tap(at, model)) && livePoints.isNotEmpty()) {
                    val points = livePoints.toList()
                    settling = Settling(
                        InkGeometry.shape(points, model.inkWidth, model.tool == DrawingTool.CALLIGRAPHY),
                        model.palette.ink(model.inkColor), model.inkWidth, SystemClock.uptimeMillis() + 300,
                    )
                    listener.onStrokeFinished(points, zoom)
                }
                protectEdges(here.y)
            }
            Gesture.ERASE -> listener.onEraserFinished()
            Gesture.LASSO -> {
                if (isTap || lasso.size < 4) listener.onSelectAt(elementAt(at)?.id) else listener.onLasso(lasso.toList())
            }
            Gesture.SELECTION -> {
                when {
                    !movedPastSlop -> if (drag == Drag.MOVE && isTap) {
                        val hit = elementAt(at)
                        if (hit is TextElement) listener.onTextTapped(hit.id) else if (hit != null) listener.onSelectAt(hit.id)
                    }
                    drag == Drag.MOVE -> listener.onSelectionMoved(moveX, moveY)
                    drag == Drag.RESIZE -> selectionBox()?.let { listener.onSelectionScaled(resize, it.left, it.top) }
                }
            }
            Gesture.SCROLL -> if (isTap) {
                if (!tap(at, model) && model.tool == DrawingTool.TEXT) listener.onPlaceText(at.x, at.y)
            } else {
                reportViewport()
                fling()
            }
            else -> Unit
        }
        finishContact()
    }

    private fun addPoint(x: Float, y: Float, time: Long, pressure: Float) {
        val at = toPage(x, y)
        val last = livePoints.lastOrNull()
        val moved = if (last == null) 0f else hypot(at.x - last.x, at.y - last.y) * scale
        if (last != null && moved < 0.7f * min(density, 2f)) return
        livePoints += Point(at.x, at.y, time, if (pressure == FROM_SPEED) speedPressure(moved / density, time - (last?.timestamp ?: time)) else pressure)
    }

    private var flow = START_FLOW

    /** Ink flows like it does from a real pen: a slow line gets a little thicker, a quick one thinner. */
    private fun speedPressure(movedDp: Float, elapsedMs: Long): Float {
        val speed = movedDp / elapsedMs.coerceIn(1L, 60L)
        val wanted = 0.22f + 0.55f / (1f + speed * speed * 0.9f)
        // Changes over a few millimetres, never from one point to the next
        flow += (wanted - flow) * (1f - exp(-movedDp / 14f))
        return flow
    }

    /** 1 means an even line; pens report 0..1, which is kept just below 1. Fingers have no pressure, so their speed counts. */
    private fun pressure(event: MotionEvent, index: Int, history: Int, model: CanvasModel): Float {
        if (!model.usePressure || model.tool == DrawingTool.HIGHLIGHTER) return 1f
        if (event.getToolType(index) != MotionEvent.TOOL_TYPE_STYLUS) return if (livePoints.isEmpty()) START_FLOW else FROM_SPEED
        val raw = if (history >= 0) event.getHistoricalPressure(index, history) else event.getPressure(index)
        return raw.coerceIn(0.02f, 0.99f)
    }

    private fun erase(from: Offset, to: Offset, model: CanvasModel) {
        listener.onErase(from.x, from.y, to.x, to.y, model.eraserRadiusDp * density / scale)
    }

    private fun trySnap() {
        val model = model ?: return
        if (gesture != Gesture.INK || snapped) return
        val shape = ShapeSnapper.trySnap(livePoints.toList(), PageSpace.REFERENCE_DENSITY, zoom) ?: return
        livePoints.clear()
        livePoints.addAll(shape.snappedPoints)
        snapped = true
        if (model.snapShapes) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    /** Taps on answers and typed text act on them instead of leaving a dot. */
    private fun tap(at: Offset, model: CanvasModel): Boolean {
        val reach = 24f * density / scale
        for (region in model.page.mathRegions.asReversed()) {
            if (region.state != SolveState.PREVIEW && region.state != SolveState.ERROR) continue
            val placed = placed(region, model)
            // The button reaches wide, for fingers, but never over the answer: tapping that keeps it
            val from = if (region.state == SolveState.PREVIEW) (placed.bounds.right + placed.badge.x - placed.badgeRadius) / 2f else Float.NEGATIVE_INFINITY
            if (at.x > from && hypot(at.x - placed.badge.x, at.y - placed.badge.y) < reach) {
                if (region.state == SolveState.PREVIEW) listener.onRetryTapped(region.id) else listener.onAnswerTapped(region.id)
                return true
            }
        }
        val pad = 6f * density / scale
        return when (val hit = elementAt(at, pad)) {
            is AnswerElement, is NoteLineElement -> { listener.onAnswerTapped(hit.id); true }
            is TextElement -> { listener.onTextTapped(hit.id); true }
            else -> false
        }
    }

    private fun placed(region: MathRegion, model: CanvasModel) =
        elements.firstOrNull { it is AnswerElement && it.region === region }?.let { (it as AnswerElement).placed }
            ?: AnswerLayout.place(context, region, model.fonts.mathFontId, model.fonts.custom)

    private fun elementAt(at: Offset, pad: Float = 10f * density / scale): PageElement? =
        elements.lastOrNull { element ->
            when (element) {
                is AnswerElement -> element.placed.bounds.contains(at.x, at.y, pad)
                is NoteLineElement -> element.bounds.contains(at.x, at.y, 0f)
                is TextElement -> element.bounds.contains(at.x, at.y, pad)
                is com.example.render.InkElement -> com.example.math.StrokeClusterer.hitTestStroke(at.x, at.y, element.stroke, pad)
            }
        }

    private fun RectF.contains(x: Float, y: Float, pad: Float) =
        x >= left - pad && x <= right + pad && y >= top - pad && y <= bottom + pad

    private fun pinch(event: MotionEvent, action: Int, now: Long) {
        val span = hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0)).coerceAtLeast(1f)
        val focus = Offset((event.getX(0) + event.getX(1)) / 2f, (event.getY(0) + event.getY(1)) / 2f)
        if (gesture != Gesture.PINCH) {
            cancelGesture()
            gesture = Gesture.PINCH
            trackedPointer = MotionEvent.INVALID_POINTER_ID
            pinchStart = now
            pinchFingers = event.pointerCount
            pinchMoved = false
            zoomChanging = false
            sideways = false
            pinchStartSpan = span
            pinchStartFocus = focus
            pinchSpan = span
            pinchFocus = focus
            velocity?.recycle()
            velocity = VelocityTracker.obtain()
            return
        }
        pinchFingers = max(pinchFingers, event.pointerCount)
        velocity?.let { track(it, event) }
        if (action == MotionEvent.ACTION_MOVE) {
            if (!pinchMoved && ((focus - pinchStartFocus).getDistance() > 9f * density || abs(span - pinchStartSpan) > 9f * density)) {
                pinchMoved = true
                pinchSpan = span
                pinchFocus = focus
            }
            if (pinchMoved) {
                // Scrolling with two fingers shouldn't drift the zoom
                if (!zoomChanging && abs(span / pinchStartSpan - 1f) > 0.09f) { zoomChanging = true; pinchSpan = span }
                if (zoomChanging) {
                    val (nextZoom, nextPan) = ViewportTransformMath.applyPinchGesture(zoom, pan, pinchFocus, focus, pinchSpan, span)
                    moveTo(nextZoom, nextPan, finished = false)
                } else {
                    moveTo(zoom, pan + straightened(focus - pinchFocus, focus - pinchStartFocus), finished = false)
                }
            }
        }
        pinchSpan = span
        pinchFocus = focus
        if (action == MotionEvent.ACTION_POINTER_UP && event.pointerCount == 2 && pinchMoved) {
            // Judge the speed before the first finger leaves
            if (!zoomChanging) fling()
        }
    }

    private fun finishPinch(action: Int, now: Long) {
        if (action == MotionEvent.ACTION_UP && !pinchMoved && now - pinchStart < 300L) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            if (pinchFingers >= 3) listener.onRedoGesture() else listener.onUndoGesture()
        }
        if (abs(zoom - 1f) < 0.04f && zoomChanging) {
            val (nextZoom, nextPan) = ViewportTransformMath.stepZoomAroundPoint(zoom, pan, 1f / zoom, pinchFocus)
            moveTo(nextZoom, nextPan, finished = false)
            if (fitsAcross() && abs(pan.x - homeX()) < width * 0.3f) moveTo(zoom, Offset(homeX(), pan.y), finished = false)
        }
        zoomChanging = false
        reportViewport()
        finishContact()
    }

    private fun track(tracker: VelocityTracker, event: MotionEvent) = tracker.addMovement(event)

    /** Drops whatever the current contact started, without keeping it. */
    private fun cancelGesture() {
        removeCallbacks(snapCheck)
        livePoints.clear()
        lasso.clear()
        if (gesture == Gesture.ERASE) listener.onEraserFinished()
        eraserAt = null
        resetSelectionTransform()
        gesture = Gesture.NONE
        invalidate()
    }

    private fun finishContact() {
        removeCallbacks(snapCheck)
        livePoints.clear()
        lasso.clear()
        eraserAt = null
        gesture = Gesture.NONE
        // The moved selection stays where it was dropped until the updated page arrives
        drag = Drag.NONE
        trackedPointer = MotionEvent.INVALID_POINTER_ID
        velocity?.recycle()
        velocity = null
        setWriting(false)
        invalidate()
    }

    private var writing = false

    private fun setWriting(value: Boolean) {
        if (writing == value) return
        writing = value
        listener.onWritingChanged(value)
    }

    private fun resetSelectionTransform() {
        moveX = 0f
        moveY = 0f
        resize = 1f
        drag = Drag.NONE
    }

    /** Asks the system not to treat pen strokes near the screen edge as the back gesture. */
    private fun protectEdges(y: Float) {
        if (Build.VERSION.SDK_INT < 29 || width == 0) return
        val half = (99f * density).toInt()
        val edge = (32f * density).toInt()
        val top = (y.toInt() - half).coerceIn(0, max(0, height - 2 * half))
        systemGestureExclusionRects = listOf(Rect(0, top, edge, top + 2 * half), Rect(width - edge, top, width, top + 2 * half))
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelGesture()
        setWriting(false)
    }

    companion object {
        private const val HOLD_TO_SNAP_MS = 480L
        private const val TAP_MS = 260L

        /** How freely the ink flows when a finger touches down. */
        private const val START_FLOW = 0.56f

        /** Stands for "work it out from the speed". Real values are between 0 and 1. */
        private const val FROM_SPEED = -1f
    }
}
