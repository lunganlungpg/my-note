package com.example.ui.canvas

import android.content.Context
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.model.CalligraphyItem
import com.example.model.CustomHandwritingFont
import com.example.model.MathRegion
import com.example.model.SolveState
import kotlin.math.max

data class CalligraphyRenderLayout(
    val anchorX: Float,
    val anchorY: Float,
    val maxWidthPx: Float?,
    val autoShrinkMinScale: Float,
    val bounds: RectF,
)

data class MatrixRenderMetrics(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cellW: Float,
    val cellH: Float,
    val innerPadX: Float,
    val innerPadY: Float,
    val hook: Float,
    val textSizePx: Float,
    val strokeWidthPx: Float,
)

data class MathRegionRenderLayout(
    val anchorX: Float,
    val anchorY: Float,
    val fontSizePx: Float,
    val maxWidthPx: Float?,
    val autoShrinkMinScale: Float,
    val answerBounds: RectF,
    val badgeCenter: PointF,
    val badgeRadius: Float,
    val matrixMetrics: MatrixRenderMetrics? = null,
)

/**
 * Computes fixed-100%-page safe layout rectangles for Gemini math results (text & matrices),
 * retry '?' badges, and real-time calligraphy blocks so nothing ever extends past the visible screen.
 */
object PageViewportLayout {

    fun safePageRect(pageWidthPx: Float, pageHeightPx: Float, density: Float): RectF? {
        if (pageWidthPx <= 64f || pageHeightPx <= 64f) return null
        val left = 14f * density
        val right = (pageWidthPx - 16f * density).coerceAtLeast(left + 140f)
        val top = 16f * density
        val bottom = (pageHeightPx - 86f * density).coerceAtLeast(top + 140f)
        return RectF(left, top, right, bottom)
    }

    /**
     * Keeps math answers and calligraphy inside readable page-sized columns without pulling
     * strokes written while zoomed out or panned past the initial viewport back to tile (0, 0).
     */
    fun safePageRectForAnchor(
        anchorX: Float,
        anchorY: Float,
        pageWidthPx: Float,
        pageHeightPx: Float,
        density: Float,
    ): RectF? {
        val base = safePageRect(pageWidthPx, pageHeightPx, density) ?: return null
        val tileCol = kotlin.math.floor(anchorX / pageWidthPx)
        val tileRow = when {
            anchorY < 0f -> kotlin.math.floor(anchorY / pageHeightPx)
            anchorY > pageHeightPx -> kotlin.math.floor(anchorY / pageHeightPx)
            else -> 0f
        }
        if (tileCol == 0f && tileRow == 0f) return base
        val offsetX = tileCol * pageWidthPx
        val offsetY = tileRow * pageHeightPx
        return RectF(
            base.left + offsetX,
            base.top + offsetY,
            base.right + offsetX,
            base.bottom + offsetY,
        )
    }

    fun computeCalligraphyLayout(
        context: Context,
        item: CalligraphyItem,
        customFonts: List<CustomHandwritingFont>,
        pageWidthPx: Float,
        pageHeightPx: Float,
        density: Float,
    ): CalligraphyRenderLayout {
        val pageRect = safePageRectForAnchor(
            anchorX = item.anchorPoint.x,
            anchorY = item.anchorPoint.y,
            pageWidthPx = pageWidthPx,
            pageHeightPx = pageHeightPx,
            density = density,
        )
        if (pageRect == null) {
            val measured = CalligraphyFontRenderer.measureStyledTextBounds(
                context = context,
                text = item.text,
                anchorX = item.anchorPoint.x,
                anchorY = item.anchorPoint.y,
                fontSizePx = item.fontSizePx,
                fontId = item.fontId,
                customFonts = customFonts,
            )
            return CalligraphyRenderLayout(
                anchorX = item.anchorPoint.x,
                anchorY = item.anchorPoint.y,
                maxWidthPx = null,
                autoShrinkMinScale = 1.0f,
                bounds = measured,
            )
        }

        val minColW = (item.fontSizePx * 2.4f).coerceIn(110f, pageRect.width() * 0.45f)
        val drawX = item.anchorPoint.x.coerceIn(pageRect.left, (pageRect.right - minColW).coerceAtLeast(pageRect.left))
        val maxW = (pageRect.right - drawX).coerceAtLeast(minColW)
        val autoShrink = 0.78f

        val measured = CalligraphyFontRenderer.measureStyledTextBounds(
            context = context,
            text = item.text,
            anchorX = drawX,
            anchorY = item.anchorPoint.y,
            fontSizePx = item.fontSizePx,
            fontId = item.fontId,
            customFonts = customFonts,
            maxWidthPx = maxW,
            autoShrinkMinScale = autoShrink,
        )

        var dy = 0f
        if (measured.bottom > pageRect.bottom) {
            dy = pageRect.bottom - measured.bottom
        }
        if (measured.top + dy < pageRect.top) {
            dy = pageRect.top - measured.top
        }

        val clampedBounds = RectF(
            measured.left,
            measured.top + dy,
            measured.right,
            measured.bottom + dy,
        )
        return CalligraphyRenderLayout(
            anchorX = drawX,
            anchorY = item.anchorPoint.y + dy,
            maxWidthPx = maxW,
            autoShrinkMinScale = autoShrink,
            bounds = clampedBounds,
        )
    }

    fun computeMathRegionLayout(
        context: Context,
        region: MathRegion,
        mathFontId: String,
        customFonts: List<CustomHandwritingFont>,
        pageWidthPx: Float,
        pageHeightPx: Float,
        density: Float,
    ): MathRegionRenderLayout {
        val safeLine = region.lineHeight.coerceIn(32f, 140f)
        val pageRect = safePageRectForAnchor(
            anchorX = region.anchorPoint.x,
            anchorY = region.anchorPoint.y,
            pageWidthPx = pageWidthPx,
            pageHeightPx = pageHeightPx,
            density = density,
        )
        val isPreview = region.state == SolveState.PREVIEW

        val badgeRadius = when (region.state) {
            SolveState.SOLVING -> (safeLine * 0.28f).coerceIn(13f * density * 0.55f, 22f * density * 0.65f)
            SolveState.ERROR -> (safeLine * 0.30f).coerceIn(15f, 24f)
            else -> (safeLine * 0.26f).coerceIn(13f, 20f)
        }
        val badgeGap = (safeLine * 0.34f).coerceIn(12f, 24f)

        // States without answer text (DEBOUNCING, SOLVING, ERROR, IDLE, DETECTED)
        if (region.state != SolveState.PREVIEW && region.state != SolveState.ACCEPTED) {
            val rawBadge = region.retryBadgeCenter()
            val clampedBadge = clampPointInside(rawBadge.x, rawBadge.y, pageRect, badgeRadius + 4f)
            val anchor = clampPointInside(region.anchorPoint.x, region.anchorPoint.y, pageRect, 10f)
            val fallbackBounds = RectF(
                clampedBadge.x - badgeRadius,
                clampedBadge.y - badgeRadius,
                clampedBadge.x + badgeRadius,
                clampedBadge.y + badgeRadius,
            )
            return MathRegionRenderLayout(
                anchorX = anchor.x,
                anchorY = anchor.y,
                fontSizePx = safeLine * 0.88f,
                maxWidthPx = null,
                autoShrinkMinScale = 1.0f,
                answerBounds = fallbackBounds,
                badgeCenter = clampedBadge,
                badgeRadius = badgeRadius,
            )
        }

        val badgeReserve = if (isPreview) badgeGap + badgeRadius * 2f + 6f else 0f

        // Matrix layout fitted inside 100% page bounds
        if (region.isMatrix && region.matrixRows.isNotEmpty()) {
            return computeMatrixLayout(
                context = context,
                region = region,
                mathFontId = mathFontId,
                customFonts = customFonts,
                safeLine = safeLine,
                pageRect = pageRect,
                density = density,
                badgeRadius = badgeRadius,
                badgeGap = badgeGap,
                badgeReserve = badgeReserve,
            )
        }

        // Standard text math result layout fitted inside 100% page bounds
        val displayText = region.formattedAnswerText()
        val baseFontSize = safeLine * 0.88f

        if (pageRect == null) {
            val bounds = CalligraphyFontRenderer.measureStyledTextBounds(
                context = context,
                text = displayText,
                anchorX = region.anchorPoint.x,
                anchorY = region.anchorPoint.y,
                fontSizePx = baseFontSize,
                fontId = mathFontId,
                customFonts = customFonts,
            )
            val badgeCenter = PointF(bounds.right + badgeGap + badgeRadius * 0.4f, region.anchorPoint.y)
            return MathRegionRenderLayout(
                anchorX = region.anchorPoint.x,
                anchorY = region.anchorPoint.y,
                fontSizePx = baseFontSize,
                maxWidthPx = null,
                autoShrinkMinScale = 1.0f,
                answerBounds = bounds,
                badgeCenter = badgeCenter,
                badgeRadius = badgeRadius,
            )
        }

        val singleLineBounds = CalligraphyFontRenderer.measureStyledTextBounds(
            context = context,
            text = displayText,
            anchorX = region.anchorPoint.x,
            anchorY = region.anchorPoint.y,
            fontSizePx = baseFontSize,
            fontId = mathFontId,
            customFonts = customFonts,
        )
        val naturalW = singleLineBounds.width()
        val contentRightLimit = (pageRect.right - badgeReserve).coerceAtLeast(pageRect.left + 110f)
        val availRight = contentRightLimit - region.anchorPoint.x
        val minInlineWrapW = max(safeLine * 2.6f, pageRect.width() * 0.32f)

        val chosenX: Float
        val chosenY: Float
        val chosenMaxW: Float
        val shrinkScale: Float

        if (region.anchorPoint.x >= pageRect.left && naturalW <= availRight) {
            // Fits comfortably on 1 line right beside '='
            chosenX = region.anchorPoint.x
            chosenY = region.anchorPoint.y
            chosenMaxW = availRight.coerceAtLeast(naturalW + 4f)
            shrinkScale = 1.0f
        } else if (region.anchorPoint.x >= pageRect.left && availRight >= minInlineWrapW) {
            // Plenty of room beside '=' — shrink slightly or wrap cleanly inside remaining width
            chosenX = region.anchorPoint.x
            chosenY = region.anchorPoint.y
            chosenMaxW = availRight
            shrinkScale = 0.76f
        } else {
            // '=' is near (or past) the right edge — place answer cleanly below the equation line
            chosenX = (pageRect.left + 12f * density).coerceAtMost((contentRightLimit - 120f).coerceAtLeast(pageRect.left))
            chosenY = region.anchorPoint.y + safeLine * 1.08f
            chosenMaxW = (contentRightLimit - chosenX).coerceAtLeast(120f)
            shrinkScale = 0.80f
        }

        val measured = CalligraphyFontRenderer.measureStyledTextBounds(
            context = context,
            text = displayText,
            anchorX = chosenX,
            anchorY = chosenY,
            fontSizePx = baseFontSize,
            fontId = mathFontId,
            customFonts = customFonts,
            maxWidthPx = chosenMaxW,
            autoShrinkMinScale = shrinkScale,
        )

        var dy = 0f
        if (measured.bottom > pageRect.bottom) {
            dy = pageRect.bottom - measured.bottom
        }
        if (measured.top + dy < pageRect.top) {
            dy = pageRect.top - measured.top
        }

        val finalBounds = RectF(
            measured.left,
            measured.top + dy,
            measured.right,
            measured.bottom + dy,
        )
        val finalAnchorY = chosenY + dy
        val rawBadgeX = finalBounds.right + badgeGap + badgeRadius * 0.35f
        val clampedBadge = clampPointInside(rawBadgeX, finalAnchorY, pageRect, badgeRadius + 2f)

        return MathRegionRenderLayout(
            anchorX = chosenX,
            anchorY = finalAnchorY,
            fontSizePx = baseFontSize,
            maxWidthPx = chosenMaxW,
            autoShrinkMinScale = shrinkScale,
            answerBounds = finalBounds,
            badgeCenter = clampedBadge,
            badgeRadius = badgeRadius,
        )
    }

    private fun computeMatrixLayout(
        context: Context,
        region: MathRegion,
        mathFontId: String,
        customFonts: List<CustomHandwritingFont>,
        safeLine: Float,
        pageRect: RectF?,
        density: Float,
        badgeRadius: Float,
        badgeGap: Float,
        badgeReserve: Float,
    ): MathRegionRenderLayout {
        val tf = CalligraphyFontRenderer.resolveTypeface(context, mathFontId, customFonts)
        val baseTextSize = safeLine * 0.65f
        val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf
            textSize = baseTextSize
        }

        val rows = region.matrixRows.size
        val cols = region.matrixRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        val maxCellTextW = region.matrixRows.flatten().maxOfOrNull { measurePaint.measureText(it) } ?: safeLine
        val baseCellW = max(maxCellTextW + safeLine * 0.38f, safeLine * 0.72f)
        val baseCellH = safeLine * 0.72f
        val baseInnerPadX = safeLine * 0.26f
        val baseInnerPadY = safeLine * 0.14f
        val naturalW = cols * baseCellW + baseInnerPadX * 2f
        val naturalH = rows * baseCellH + baseInnerPadY * 2f

        val scale: Float
        var left: Float
        var centerY: Float

        if (pageRect == null) {
            scale = 1.0f
            left = region.anchorPoint.x
            centerY = region.anchorPoint.y
        } else {
            val contentRightLimit = (pageRect.right - badgeReserve).coerceAtLeast(pageRect.left + 120f)
            val availRight = contentRightLimit - region.anchorPoint.x
            val fullAvailW = (contentRightLimit - pageRect.left).coerceAtLeast(120f)

            if (region.anchorPoint.x >= pageRect.left && naturalW <= availRight) {
                scale = 1.0f
                left = region.anchorPoint.x
                centerY = region.anchorPoint.y
            } else if (region.anchorPoint.x >= pageRect.left && availRight >= naturalW * 0.56f && availRight >= fullAvailW * 0.34f) {
                scale = (availRight / naturalW).coerceIn(0.56f, 1.0f)
                left = region.anchorPoint.x
                centerY = region.anchorPoint.y
            } else {
                // Drop matrix neatly below the equation line and fit inside the 100% page width
                scale = (fullAvailW / naturalW).coerceIn(0.46f, 1.0f)
                val scaledW = naturalW * scale
                val scaledH = naturalH * scale
                left = (pageRect.left + 12f * density).coerceAtMost((contentRightLimit - scaledW).coerceAtLeast(pageRect.left))
                centerY = region.anchorPoint.y + safeLine * 0.72f + scaledH / 2f
            }
        }

        val cellW = baseCellW * scale
        val cellH = baseCellH * scale
        val innerPadX = baseInnerPadX * scale
        val innerPadY = baseInnerPadY * scale
        val totalW = cols * cellW + innerPadX * 2f
        val totalH = rows * cellH + innerPadY * 2f

        var top = centerY - totalH / 2f
        var bottom = top + totalH
        if (pageRect != null) {
            if (bottom > pageRect.bottom) {
                val shift = pageRect.bottom - bottom
                top += shift
                bottom += shift
            }
            if (top < pageRect.top) {
                val shift = pageRect.top - top
                top += shift
                bottom += shift
            }
            if (left + totalW > pageRect.right - badgeReserve) {
                left = (pageRect.right - badgeReserve - totalW).coerceAtLeast(pageRect.left)
            }
        }

        val right = left + totalW
        val finalCenterY = (top + bottom) / 2f
        val metrics = MatrixRenderMetrics(
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            cellW = cellW,
            cellH = cellH,
            innerPadX = innerPadX,
            innerPadY = innerPadY,
            hook = safeLine * 0.22f * scale,
            textSizePx = (baseTextSize * scale).coerceAtLeast(18f),
            strokeWidthPx = (safeLine * 0.055f * scale).coerceIn(1.8f, 4.5f),
        )
        val bounds = RectF(left, top, right, bottom)
        val badgeCenter = clampPointInside(
            x = right + badgeGap + badgeRadius * 0.35f,
            y = finalCenterY,
            pageRect = pageRect,
            inset = badgeRadius + 2f,
        )

        return MathRegionRenderLayout(
            anchorX = left,
            anchorY = finalCenterY,
            fontSizePx = metrics.textSizePx,
            maxWidthPx = totalW,
            autoShrinkMinScale = scale,
            answerBounds = bounds,
            badgeCenter = badgeCenter,
            badgeRadius = badgeRadius,
            matrixMetrics = metrics,
        )
    }

    private fun clampPointInside(x: Float, y: Float, pageRect: RectF?, inset: Float): PointF {
        if (pageRect == null) return PointF(x, y)
        val minX = pageRect.left + inset
        val maxX = (pageRect.right - inset).coerceAtLeast(minX)
        val minY = pageRect.top + inset
        val maxY = (pageRect.bottom - inset).coerceAtLeast(minY)
        return PointF(x.coerceIn(minX, maxX), y.coerceIn(minY, maxY))
    }
}
