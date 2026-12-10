package com.example.math

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.Base64
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.model.MathRegion
import com.example.model.SolveState
import com.example.model.Stroke
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Algorithm C (Part 2): Readability-Guaranteed Adaptive Context Bitmap Renderer + Fast OCR Cropper.
 *
 * Guarantees that the target equation with the red '=' sign ALWAYS renders at high legibility
 * (never shrunk down to unreadable pixels as a note grows over days or spans wide tablet columns),
 * while still pulling in nearby variable/matrix/function definitions written above it.
 */
object ContextBitmapRenderer {

    private const val FAST_MAX_WIDTH_PX = 1024
    private const val FAST_MAX_HEIGHT_PX = 1024
    private const val FULL_MAX_WIDTH_PX = 1280
    private const val FULL_MAX_HEIGHT_PX = 1440
    private const val OCR_MAX_WIDTH_PX = 640
    private const val OCR_MAX_HEIGHT_PX = 400
    private const val PADDING_PX = 24f
    private const val TARGET_RED_COLOR = 0xFFE53935.toInt()

    fun renderContextBitmap(
        context: Context,
        allStrokes: List<Stroke>,
        acceptedRegions: List<MathRegion>,
        equalsStrokeIds: Pair<String, String>,
        clusterBounds: RectF,
        lineHeight: Float,
        fullPageContext: Boolean = false,
        fastMode: Boolean = true,
    ): Bitmap? {
        val inkStrokes = allStrokes.filter { !it.isHighlighter }
        if (inkStrokes.isEmpty()) return null

        val safeLine = lineHeight.coerceIn(32f, 220f)
        val maxW = if (fastMode && !fullPageContext) FAST_MAX_WIDTH_PX else FULL_MAX_WIDTH_PX
        val maxH = if (fastMode && !fullPageContext) FAST_MAX_HEIGHT_PX else FULL_MAX_HEIGHT_PX
        val availableW = maxW - 2f * PADDING_PX
        val availableH = maxH - 2f * PADDING_PX

        // Minimum scale so the target equation stays crisp while wide tablet rows (e.g. A=[...], |A|=) fit
        val minReadableLinePx = if (fullPageContext) 18f else 24f
        val minAllowedScale = (minReadableLinePx / safeLine).coerceIn(0.16f, 0.80f)

        val targetSet = setOf(equalsStrokeIds.first, equalsStrokeIds.second)
        val paddedCluster = RectF(
            clusterBounds.left - safeLine * 0.6f,
            clusterBounds.top - safeLine * 0.6f,
            clusterBounds.right + safeLine * 0.6f,
            clusterBounds.bottom + safeLine * 0.6f,
        )

        // 1. Mandatory target strokes: the '=' bars plus everything intersecting the equation cluster
        val selectedStrokes = mutableListOf<Stroke>()
        val selectedIds = HashSet<String>()
        val contentBounds = RectF(clusterBounds)

        for (stroke in inkStrokes) {
            if (stroke.id in targetSet || RectF.intersects(stroke.bounds, paddedCluster)) {
                selectedStrokes.add(stroke)
                selectedIds.add(stroke.id)
                contentBounds.union(stroke.bounds)
            }
        }
        if (selectedStrokes.isEmpty()) return null

        // 2. Add nearby context above AND to the left on the same row (closest first!)
        //    so definitions like "A = [2 3; 4 5]" on the left of "A' =", "A^-1 =", "|A| =" are always visible.
        val cutBottom = if (fullPageContext) {
            clusterBounds.bottom + safeLine * 6f
        } else {
            clusterBounds.bottom + safeLine * 2.2f
        }
        val maxContextReachAbove = if (fullPageContext) safeLine * 26f else safeLine * 14f
        val maxContextReachLeft = if (fullPageContext) safeLine * 38f else safeLine * 28f
        val maxContextReachRight = if (fullPageContext) safeLine * 24f else safeLine * 12f

        val candidateContext = inkStrokes
            .filter { stroke ->
                stroke.id !in selectedIds &&
                    stroke.bounds.top <= cutBottom &&
                    stroke.bounds.bottom >= clusterBounds.top - maxContextReachAbove &&
                    stroke.bounds.right >= clusterBounds.left - maxContextReachLeft &&
                    stroke.bounds.left <= clusterBounds.right + maxContextReachRight
            }
            .sortedBy { stroke ->
                val isLeftOnSameRow = stroke.bounds.right <= clusterBounds.left &&
                    stroke.bounds.bottom >= clusterBounds.top - safeLine * 1.5f &&
                    stroke.bounds.top <= clusterBounds.bottom + safeLine * 1.8f
                val dy = max(0f, clusterBounds.top - stroke.bounds.bottom) +
                    max(0f, stroke.bounds.top - clusterBounds.bottom) * 2.2f
                val dx = abs(stroke.bounds.centerX() - clusterBounds.centerX()) *
                    if (isLeftOnSameRow) 0.20f else 0.38f
                dy + dx
            }

        val probeBounds = RectF()
        for (stroke in candidateContext) {
            probeBounds.set(contentBounds)
            probeBounds.union(stroke.bounds)
            val probeScale = min(
                1f,
                min(
                    availableW / max(probeBounds.width(), 40f),
                    availableH / max(probeBounds.height(), 40f),
                ),
            )
            // Keep adding nearby context only while the target equation remains razor-sharp
            if (probeScale >= minAllowedScale) {
                selectedStrokes.add(stroke)
                selectedIds.add(stroke.id)
                contentBounds.set(probeBounds)
            }
        }

        val relevantAccepted = acceptedRegions.filter { reg ->
            reg.state == SolveState.ACCEPTED &&
                reg.equalsStrokeIds != equalsStrokeIds &&
                RectF.intersects(reg.estimatedAnswerBounds(), contentBounds)
        }
        for (region in relevantAccepted) {
            contentBounds.union(region.estimatedAnswerBounds())
        }

        val contentW = max(contentBounds.width(), 40f)
        val contentH = max(contentBounds.height(), 40f)
        val scale = min(1f, min(availableW / contentW, availableH / contentH))

        val bmpW = (contentW * scale + 2f * PADDING_PX).toInt().coerceIn(96, maxW)
        val bmpH = (contentH * scale + 2f * PADDING_PX).toInt().coerceIn(96, maxH)

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        canvas.save()
        canvas.translate(PADDING_PX - contentBounds.left * scale, PADDING_PX - contentBounds.top * scale)
        canvas.scale(scale, scale)

        val normalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val redEqualsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TARGET_RED_COLOR
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val minNormalStroke = (3.4f / scale).coerceIn(3.5f, 11f)
        val minRedStroke = (4.8f / scale).coerceIn(5.0f, 13f)
        for (stroke in selectedStrokes) {
            if (stroke.id in targetSet) continue
            normalPaint.strokeWidth = max(stroke.width, minNormalStroke)
            drawBezierStroke(canvas, stroke, normalPaint)
        }

        for (stroke in selectedStrokes) {
            if (stroke.id !in targetSet) continue
            redEqualsPaint.strokeWidth = max(stroke.width * 1.25f, minRedStroke)
            drawBezierStroke(canvas, stroke, redEqualsPaint)
        }

        if (relevantAccepted.isNotEmpty()) {
            val typeface = runCatching {
                ResourcesCompat.getFont(context, R.font.caveat)
            }.getOrNull()

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                style = Paint.Style.FILL
                this.typeface = typeface
            }
            val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                style = Paint.Style.STROKE
                strokeWidth = 3f
                strokeCap = Paint.Cap.ROUND
            }

            for (region in relevantAccepted) {
                drawAcceptedRegion(canvas, region, textPaint, bracketPaint)
            }
        }

        canvas.restore()
        return bitmap
    }

    /**
     * Compact high-contrast crop of handwritten doodle strokes for real-time Calligraphy OCR.
     */
    fun renderStrokesForHandwriting(
        strokes: List<Stroke>,
        maxWidthPx: Int = OCR_MAX_WIDTH_PX,
        maxHeightPx: Int = OCR_MAX_HEIGHT_PX,
    ): Bitmap? {
        if (strokes.isEmpty()) return null
        val contentBounds = RectF(strokes.first().bounds)
        for (stroke in strokes) {
            contentBounds.union(stroke.bounds)
        }
        val contentW = max(contentBounds.width(), 32f)
        val contentH = max(contentBounds.height(), 32f)

        val safeMaxW = maxWidthPx.coerceAtLeast(160)
        val safeMaxH = maxHeightPx.coerceAtLeast(120)
        val availableW = safeMaxW - 2f * PADDING_PX
        val availableH = safeMaxH - 2f * PADDING_PX
        val scale = min(1f, min(availableW / contentW, availableH / contentH))

        val bmpW = (contentW * scale + 2f * PADDING_PX).toInt().coerceIn(80, safeMaxW)
        val bmpH = (contentH * scale + 2f * PADDING_PX).toInt().coerceIn(64, safeMaxH)

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        canvas.save()
        canvas.translate(PADDING_PX - contentBounds.left * scale, PADDING_PX - contentBounds.top * scale)
        canvas.scale(scale, scale)

        val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val minWidth = (3.4f / scale).coerceIn(3.5f, 9f)
        for (stroke in strokes) {
            inkPaint.strokeWidth = max(stroke.width, minWidth)
            drawBezierStroke(canvas, stroke, inkPaint)
        }
        canvas.restore()
        return bitmap
    }

    fun bitmapToBase64Jpeg(bitmap: Bitmap, quality: Int = 84): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(50, 95), out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    fun bitmapToBase64Png(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun drawBezierStroke(canvas: Canvas, stroke: Stroke, paint: Paint) {
        val pts = stroke.points
        if (pts.isEmpty()) return
        if (pts.size == 1) {
            canvas.drawPoint(pts[0].x, pts[0].y, paint)
            return
        }
        val path = Path()
        path.moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) {
            val prev = pts[i - 1]
            val curr = pts[i]
            val midX = (prev.x + curr.x) / 2f
            val midY = (prev.y + curr.y) / 2f
            path.quadTo(prev.x, prev.y, midX, midY)
        }
        val last = pts.last()
        path.lineTo(last.x, last.y)
        canvas.drawPath(path, paint)
    }

    private fun drawAcceptedRegion(
        canvas: Canvas,
        region: MathRegion,
        textPaint: Paint,
        bracketPaint: Paint,
    ) {
        val safeLine = region.lineHeight.coerceIn(32f, 120f)
        if (region.isMatrix && region.matrixRows.isNotEmpty()) {
            textPaint.textSize = safeLine * 0.62f
            textPaint.textAlign = Paint.Align.CENTER
            val cols = region.matrixRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
            val rows = region.matrixRows.size
            val maxCellTextW = region.matrixRows.flatten().maxOfOrNull { textPaint.measureText(it) } ?: safeLine
            val cellW = max(maxCellTextW + safeLine * 0.35f, safeLine * 0.7f)
            val cellH = safeLine * 0.72f
            val totalW = cols * cellW + safeLine * 0.5f
            val totalH = rows * cellH + safeLine * 0.2f
            val left = region.anchorPoint.x
            val top = region.anchorPoint.y - totalH / 2f
            val right = left + totalW
            val bottom = top + totalH
            val hook = safeLine * 0.2f

            canvas.drawLine(left + hook, top, left, top, bracketPaint)
            canvas.drawLine(left, top, left, bottom, bracketPaint)
            canvas.drawLine(left, bottom, left + hook, bottom, bracketPaint)
            canvas.drawLine(right - hook, top, right, top, bracketPaint)
            canvas.drawLine(right, top, right, bottom, bracketPaint)
            canvas.drawLine(right, bottom, right - hook, bottom, bracketPaint)

            val fm = textPaint.fontMetrics
            val verticalAdjust = -(fm.ascent + fm.descent) / 2f
            for (r in 0 until rows) {
                val row = region.matrixRows[r]
                val cy = top + safeLine * 0.1f + (r + 0.5f) * cellH
                for (c in row.indices) {
                    val cx = left + safeLine * 0.25f + (c + 0.5f) * cellW
                    canvas.drawText(row[c], cx, cy + verticalAdjust, textPaint)
                }
            }
        } else {
            val display = region.formattedAnswerText()
            if (display.isNotBlank()) {
                textPaint.textSize = safeLine * 0.85f
                textPaint.textAlign = Paint.Align.LEFT
                val fm = textPaint.fontMetrics
                val baselineY = region.anchorPoint.y - (fm.ascent + fm.descent) / 2f
                canvas.drawText(display, region.anchorPoint.x, baselineY, textPaint)
            }
        }
    }
}
