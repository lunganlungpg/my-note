package com.example.render

import android.content.Context
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.model.CalligraphyItem
import com.example.model.CustomHandwritingFont
import com.example.model.MathRegion
import com.example.model.PageSpace
import com.example.model.SolveState
import kotlin.math.max
import kotlin.math.min

data class MatrixMetrics(
    val box: RectF,
    val cellWidth: Float,
    val cellHeight: Float,
    val padX: Float,
    val padY: Float,
    val hook: Float,
    val textSize: Float,
    val lineWidth: Float,
)

/** Where an answer is drawn, in page units. */
data class PlacedAnswer(
    val x: Float,
    val centerY: Float,
    val fontSize: Float,
    val maxWidth: Float?,
    val minScale: Float,
    val bounds: RectF,
    /** Round button beside the answer: "try again", or "something went wrong". */
    val badge: PointF,
    val badgeRadius: Float,
    val matrix: MatrixMetrics? = null,
)

/**
 * Places answers beside their equals sign, or below when there is no room. The space they may use was fixed
 * when they were solved, so an answer stays put after rotating, zooming, or opening the note on another device.
 */
object AnswerLayout {
    private const val DP = PageSpace.REFERENCE_DENSITY

    /** Answers are written a touch smaller than the figures around them. */
    private const val HEIGHT = 0.8f

    /** Fonts differ a lot in how tall their figures are; people see the figures, not the font size. */
    private fun fontSize(context: Context, line: Float, fontId: String, custom: List<CustomHandwritingFont>): Float =
        line * HEIGHT / CalligraphyFontRenderer.figureHeight(context, fontId, custom)

    /** An explanation stays visible while a new version of it is being written. */
    fun hasAnswer(region: MathRegion) =
        region.state == SolveState.PREVIEW || region.state == SolveState.ACCEPTED || (region.state == SolveState.SOLVING && region.note != null)

    fun place(
        context: Context,
        region: MathRegion,
        mathFontId: String,
        customFonts: List<CustomHandwritingFont>,
    ): PlacedAnswer {
        val line = region.lineHeight.coerceIn(14f, 160f)
        val anchor = region.anchorPoint
        val left = region.frameLeft ?: min(0f, anchor.x)
        val right = max(region.frameRight ?: max(PageSpace.PHONE_PAGE_WIDTH, anchor.x + 6f * line), left + 60f * DP)
        region.note?.let { note ->
            val area = NoteLayout.place(context, note, mathFontId, customFonts).bounds
            return PlacedAnswer(
                x = area.left, centerY = area.centerY(), fontSize = note.lineStep, maxWidth = note.width, minScale = 1f,
                bounds = area, badge = PointF(area.right, area.top), badgeRadius = 0f,
            )
        }
        val badgeRadius = (line * 0.27f).coerceIn(6f * DP, 11f * DP)
        val gap = (line * 0.3f).coerceIn(4f * DP, 9f * DP)

        if (!hasAnswer(region)) {
            val badge = PointF(min(anchor.x + badgeRadius, right - badgeRadius), anchor.y)
            return PlacedAnswer(
                x = anchor.x, centerY = anchor.y, fontSize = line * 0.88f, maxWidth = null, minScale = 1f,
                bounds = RectF(badge.x - badgeRadius, badge.y - badgeRadius, badge.x + badgeRadius, badge.y + badgeRadius),
                badge = badge, badgeRadius = badgeRadius,
            )
        }

        val reserve = if (region.state == SolveState.PREVIEW) gap + badgeRadius * 2f else 0f
        val limit = right - reserve
        return if (region.isMatrix && region.matrixRows.isNotEmpty()) {
            placeMatrix(context, region, mathFontId, customFonts, line, left, limit, gap, badgeRadius)
        } else {
            placeText(context, region, mathFontId, customFonts, line, left, limit, gap, badgeRadius)
        }
    }

    private fun placeText(
        context: Context, region: MathRegion, mathFontId: String, customFonts: List<CustomHandwritingFont>,
        line: Float, left: Float, limit: Float, gap: Float, badgeRadius: Float,
    ): PlacedAnswer {
        val text = region.formattedAnswerText()
        val fontSize = fontSize(context, line, mathFontId, customFonts)
        val anchor = region.anchorPoint
        fun measure(x: Float, y: Float, maxWidth: Float?, minScale: Float) = CalligraphyFontRenderer.measureStyledTextBounds(
            context, text, x, y, fontSize, mathFontId, customFonts, maxWidth, minScale,
        )

        val natural = measure(anchor.x, anchor.y, null, 1f).width()
        val beside = limit - anchor.x
        val x: Float
        val y: Float
        val maxWidth: Float
        val minScale: Float
        when {
            natural <= beside -> { x = anchor.x; y = anchor.y; maxWidth = beside; minScale = 1f }
            beside >= max(line * 2.6f, (limit - left) * 0.32f) -> { x = anchor.x; y = anchor.y; maxWidth = beside; minScale = 0.76f }
            else -> {
                x = left + 6f * DP
                y = anchor.y + line * 1.45f
                maxWidth = (limit - x).coerceAtLeast(50f * DP)
                minScale = 0.8f
            }
        }
        val bounds = measure(x, y, maxWidth, minScale)
        return PlacedAnswer(
            x = x, centerY = y, fontSize = fontSize, maxWidth = maxWidth, minScale = minScale, bounds = bounds,
            badge = PointF(bounds.right + gap + badgeRadius, y), badgeRadius = badgeRadius,
        )
    }

    private fun placeMatrix(
        context: Context, region: MathRegion, mathFontId: String, customFonts: List<CustomHandwritingFont>,
        line: Float, left: Float, limit: Float, gap: Float, badgeRadius: Float,
    ): PlacedAnswer {
        val textSize = fontSize(context, line, mathFontId, customFonts) * 0.72f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = CalligraphyFontRenderer.resolveTypeface(context, mathFontId, customFonts)
            this.textSize = textSize
        }
        val rows = region.matrixRows.size
        val columns = region.matrixRows.maxOf { it.size }.coerceAtLeast(1)
        val widest = region.matrixRows.flatten().maxOfOrNull { paint.measureText(it) } ?: line
        val cellWidth = max(widest + line * 0.38f, line * 0.72f)
        val cellHeight = line * 0.74f
        val padX = line * 0.26f
        val padY = line * 0.14f
        val fullWidth = columns * cellWidth + padX * 2f
        val anchor = region.anchorPoint
        val beside = limit - anchor.x
        val whole = (limit - left).coerceAtLeast(50f * DP)

        val isBeside = fullWidth <= beside || (beside >= fullWidth * 0.62f && beside >= whole * 0.34f)
        val scale = if (isBeside) min(1f, beside / fullWidth) else min(1f, whole / fullWidth).coerceAtLeast(0.4f)
        val width = fullWidth * scale
        val height = (rows * cellHeight + padY * 2f) * scale
        val x = if (isBeside) anchor.x else left + min(6f * DP, max(0f, whole - width))
        val centerY = if (isBeside) anchor.y else anchor.y + line * 0.75f + height / 2f
        val box = RectF(x, centerY - height / 2f, x + width, centerY + height / 2f)
        return PlacedAnswer(
            x = x, centerY = centerY, fontSize = textSize * scale, maxWidth = width, minScale = scale, bounds = RectF(box),
            badge = PointF(box.right + gap + badgeRadius, centerY), badgeRadius = badgeRadius,
            matrix = MatrixMetrics(
                box = box, cellWidth = cellWidth * scale, cellHeight = cellHeight * scale, padX = padX * scale, padY = padY * scale,
                hook = line * 0.2f * scale, textSize = textSize * scale, lineWidth = (line * 0.055f * scale).coerceIn(1.6f, 5f),
            ),
        )
    }

    fun placeText(context: Context, item: CalligraphyItem, customFonts: List<CustomHandwritingFont>): RectF =
        CalligraphyFontRenderer.measureStyledTextBounds(
            context, item.text, item.anchorPoint.x, item.anchorPoint.y, item.fontSizePx, item.fontId, customFonts, item.wrapWidth, 1f,
        )
}
