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
import kotlin.math.max
import kotlin.math.min

/**
 * Algorithm C (Part 2): Global Context Mode Offscreen Bitmap Renderer.
 * Renders the entire page above and including the target equation onto a white Bitmap
 * (maxWidth = 800px, 24px white padding), with normal strokes in pure black (#000000)
 * and the target '=' sign in bright red (#E53935).
 */
object ContextBitmapRenderer {

    private const val MAX_WIDTH_PX = 800
    private const val MAX_HEIGHT_PX = 1200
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
    ): Bitmap? {
        val inkStrokes = allStrokes.filter { !it.isHighlighter }
        if (inkStrokes.isEmpty()) return null

        val cutBottom = if (fullPageContext) {
            Float.POSITIVE_INFINITY
        } else {
            clusterBounds.bottom + 0.6f * lineHeight
        }

        val relevantStrokes = inkStrokes.filter { stroke ->
            stroke.id == equalsStrokeIds.first ||
                stroke.id == equalsStrokeIds.second ||
                stroke.bounds.top <= cutBottom
        }
        if (relevantStrokes.isEmpty()) return null

        val relevantAccepted = acceptedRegions.filter { reg ->
            reg.state == SolveState.ACCEPTED &&
                reg.equalsStrokeIds != equalsStrokeIds &&
                reg.anchorPoint.y <= cutBottom
        }

        // Compute overall content bounding box
        val contentBounds = RectF(relevantStrokes.first().bounds)
        for (stroke in relevantStrokes) {
            contentBounds.union(stroke.bounds)
        }
        for (region in relevantAccepted) {
            contentBounds.union(region.estimatedAnswerBounds())
        }

        val contentW = max(contentBounds.width(), 40f)
        val contentH = max(contentBounds.height(), 40f)

        val availableW = MAX_WIDTH_PX - 2f * PADDING_PX
        val availableH = MAX_HEIGHT_PX - 2f * PADDING_PX
        val scale = min(1f, min(availableW / contentW, availableH / contentH))

        val bmpW = (contentW * scale + 2f * PADDING_PX).toInt().coerceIn(96, MAX_WIDTH_PX)
        val bmpH = (contentH * scale + 2f * PADDING_PX).toInt().coerceIn(96, MAX_HEIGHT_PX)

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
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

        // Draw normal strokes in pure black first, then target '=' in bright red on top
        val minNormalStroke = (3.2f / scale).coerceIn(3.5f, 10f)
        val minRedStroke = (4.5f / scale).coerceIn(5.0f, 12f)
        val targetSet = setOf(equalsStrokeIds.first, equalsStrokeIds.second)
        for (stroke in relevantStrokes) {
            if (stroke.id in targetSet) continue
            normalPaint.strokeWidth = max(stroke.width, minNormalStroke)
            drawBezierStroke(canvas, stroke, normalPaint)
        }

        for (stroke in relevantStrokes) {
            if (stroke.id !in targetSet) continue
            redEqualsPaint.strokeWidth = max(stroke.width * 1.25f, minRedStroke)
            drawBezierStroke(canvas, stroke, redEqualsPaint)
        }

        // Render previously accepted inline math answers in pure black so subsequent lines can reference them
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

    fun bitmapToBase64Png(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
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
        val safeLine = region.lineHeight.coerceIn(32f, 110f)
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

            // Left bracket '['
            canvas.drawLine(left + hook, top, left, top, bracketPaint)
            canvas.drawLine(left, top, left, bottom, bracketPaint)
            canvas.drawLine(left, bottom, left + hook, bottom, bracketPaint)
            // Right bracket ']'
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
