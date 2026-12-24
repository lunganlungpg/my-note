package com.example.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.model.AppSettings
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CalligraphyItem
import com.example.model.CustomHandwritingFont
import com.example.model.MathRegion
import com.example.model.NotePageData
import com.example.model.SolveState
import com.example.model.Stroke
import com.example.model.include
import java.util.IdentityHashMap

/** One thing on a page with the area it covers. Lower layers are drawn first. */
sealed class PageElement(val id: String, val bounds: RectF, val layer: Int)

class InkElement(val stroke: Stroke) : PageElement(
    stroke.id,
    RectF(stroke.bounds).apply { InkGeometry.reach(stroke.width).let { inset(-it, -it) } },
    if (stroke.isHighlighter) 0 else 1,
) {
    val shape: InkGeometry.Shape by lazy(LazyThreadSafetyMode.NONE) { InkGeometry.shape(stroke) }
}

class TextElement(val item: CalligraphyItem, bounds: RectF) : PageElement(item.id, bounds, 2)

class AnswerElement(val region: MathRegion, val placed: PlacedAnswer, bounds: RectF) : PageElement(region.id, bounds, 3)

/** One line of an explanation. Separate lines let a PDF turn the page between them. */
class NoteLineElement(val region: MathRegion, val line: PlacedNote.Line, val fontSize: Float, bounds: RectF) : PageElement(region.id, bounds, 3)

/** Fonts used on the page. */
data class PageFonts(val mathFontId: String, val custom: List<CustomHandwritingFont>) {
    companion object {
        fun of(settings: AppSettings, custom: List<CustomHandwritingFont>) = PageFonts(
            mathFontId = if (settings.useCalligraphyFontForMath) settings.activeCalligraphyFontId else BuiltinCalligraphyFont.CAVEAT.id,
            custom = custom,
        )
    }
}

/**
 * Turns a page into drawable elements. Unchanged parts keep the same element object between calls,
 * which lets [InkTileCache] redraw only what is different.
 */
class PageScene(private val context: Context, val fonts: PageFonts) {
    private var strokes = IdentityHashMap<Stroke, InkElement>()
    private var texts = HashMap<CalligraphyItem, TextElement>()
    private var answers = HashMap<MathRegion, List<PageElement>>()

    fun elements(page: NotePageData): List<PageElement> {
        val nextStrokes = IdentityHashMap<Stroke, InkElement>(page.strokes.size)
        val nextTexts = HashMap<CalligraphyItem, TextElement>()
        val nextAnswers = HashMap<MathRegion, List<PageElement>>()
        val out = ArrayList<PageElement>(page.strokes.size + page.calligraphyItems.size + page.mathRegions.size)
        for (stroke in page.strokes) {
            if (stroke.points.isEmpty()) continue
            val element = strokes[stroke] ?: InkElement(stroke)
            nextStrokes[stroke] = element
            if (stroke.isHighlighter) out += element
        }
        for (stroke in page.strokes) if (!stroke.isHighlighter) nextStrokes[stroke]?.let { out += it }
        for (item in page.calligraphyItems) {
            val element = texts[item] ?: TextElement(item, AnswerLayout.placeText(context, item, fonts.custom).grown(item.fontSizePx * 0.2f))
            nextTexts[item] = element
            out += element
        }
        for (region in page.mathRegions) {
            if (!AnswerLayout.hasAnswer(region)) continue
            val parts = answers[region] ?: region.note?.let { noteLines(region, NoteLayout.place(context, it, fonts.mathFontId, fonts.custom)) } ?: run {
                val placed = AnswerLayout.place(context, region, fonts.mathFontId, fonts.custom)
                listOf(AnswerElement(region, placed, coveredArea(region, placed)))
            }
            nextAnswers[region] = parts
            out += parts
        }
        strokes = nextStrokes
        texts = nextTexts
        answers = nextAnswers
        return out
    }

    private fun noteLines(region: MathRegion, note: PlacedNote): List<PageElement> = note.lines.map { line ->
        val above = note.fontSize * 0.98f
        val below = note.fontSize * 0.42f
        val side = note.fontSize * 0.3f
        NoteLineElement(region, line, note.fontSize, RectF(line.x - side, line.baseline - above, line.x + line.width + side, line.baseline + below))
    }

    private fun coveredArea(region: MathRegion, placed: PlacedAnswer): RectF {
        val area = placed.bounds.grown(placed.fontSize * 0.2f + 6f)
        if (region.state == SolveState.PREVIEW) {
            area.right = maxOf(area.right, placed.badge.x + placed.badgeRadius + 4f)
        }
        return area
    }

    private fun RectF.grown(by: Float) = RectF(left - by, top - by, right + by, bottom + by)

    companion object {
        /** Smallest rectangle around everything that would be printed, or null for a blank page. */
        fun contentBounds(elements: List<PageElement>): RectF? {
            val first = elements.firstOrNull() ?: return null
            return RectF(first.bounds).apply { elements.forEach { include(it.bounds) } }
        }
    }
}

/** Draws page elements onto any canvas: screen, PDF, thumbnail or a picture for the AI. */
class ElementPainter(private val context: Context, palette: InkPalette = InkPalette.LIGHT) {
    val ink = InkPainter(palette)
    var palette: InkPalette
        get() = ink.palette
        set(value) { ink.palette = value }

    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** @param forPrint leaves out buttons and other screen-only marks. */
    fun draw(canvas: Canvas, element: PageElement, fonts: PageFonts, forPrint: Boolean = false) {
        when (element) {
            is InkElement -> ink.draw(canvas, element.shape, palette.ink(element.stroke.color), element.stroke.width)
            is TextElement -> with(element.item) {
                CalligraphyFontRenderer.drawStyledText(
                    canvas, context, text, anchorPoint.x, anchorPoint.y, fontSizePx, palette.ink(colorArgb), fontId, fonts.custom,
                    maxWidthPx = wrapWidth,
                )
            }
            is AnswerElement -> drawAnswer(canvas, element, fonts, forPrint)
            is NoteLineElement -> drawNoteLine(canvas, element, fonts)
        }
    }

    private fun drawNoteLine(canvas: Canvas, element: NoteLineElement, fonts: PageFonts) {
        val at = element.line
        CalligraphyFontRenderer.drawStyledText(canvas, context, at.text, at.x, at.middle, element.fontSize, palette.accent, fonts.mathFontId, fonts.custom)
        if (!at.isHeading) return
        // Underlined by hand: not quite straight
        line.color = palette.accent
        line.strokeWidth = element.fontSize * 0.065f
        val y = at.baseline + element.fontSize * 0.2f
        val dip = element.fontSize * 0.045f
        underline.rewind()
        underline.moveTo(at.x, y)
        underline.cubicTo(at.x + at.width * 0.3f, y - dip, at.x + at.width * 0.65f, y + dip, at.x + at.width * 1.02f, y - dip)
        canvas.drawPath(underline, line)
    }

    private val underline = Path()

    private fun drawAnswer(canvas: Canvas, element: AnswerElement, fonts: PageFonts, forPrint: Boolean) {
        val region = element.region
        val placed = element.placed
        val isSuggestion = region.state == SolveState.PREVIEW && !forPrint
        // The app writes in blue, like a teacher would, so your own writing and its answers are easy to tell apart
        val color = palette.accent
        if (region.isMatrix && placed.matrix != null) {
            drawMatrix(canvas, region, placed.matrix, color, fonts)
        } else {
            CalligraphyFontRenderer.drawStyledText(
                canvas, context, region.formattedAnswerText(), placed.x, placed.centerY, placed.fontSize, color,
                fonts.mathFontId, fonts.custom, maxWidthPx = placed.maxWidth, autoShrinkMinScale = placed.minScale,
            )
        }
        if (isSuggestion) drawRetry(canvas, placed)
    }

    private fun drawMatrix(canvas: Canvas, region: MathRegion, m: MatrixMetrics, color: Int, fonts: PageFonts) {
        line.color = color
        line.strokeWidth = m.lineWidth
        val b = m.box
        for ((edge, inward) in listOf(b.left to m.hook, b.right to -m.hook)) {
            canvas.drawLine(edge + inward, b.top, edge, b.top, line)
            canvas.drawLine(edge, b.top, edge, b.bottom, line)
            canvas.drawLine(edge, b.bottom, edge + inward, b.bottom, line)
        }
        text.color = color
        text.typeface = CalligraphyFontRenderer.resolveTypeface(context, fonts.mathFontId, fonts.custom)
        text.textSize = m.textSize
        text.textAlign = Paint.Align.CENTER
        val lift = -(text.ascent() + text.descent()) / 2f
        region.matrixRows.forEachIndexed { r, row ->
            row.forEachIndexed { c, cell ->
                canvas.drawText(cell, b.left + m.padX + (c + 0.5f) * m.cellWidth, b.top + m.padY + (r + 0.5f) * m.cellHeight + lift, text)
            }
        }
    }

    /** A small circular arrow: tap to have the answer worked out again. */
    private fun drawRetry(canvas: Canvas, placed: PlacedAnswer) {
        val r = placed.badgeRadius
        line.color = palette.muted
        line.strokeWidth = r * 0.2f
        val ring = RectF(placed.badge.x - r * 0.62f, placed.badge.y - r * 0.62f, placed.badge.x + r * 0.62f, placed.badge.y + r * 0.62f)
        canvas.drawArc(ring, -40f, 290f, false, line)
        val tipX = placed.badge.x + r * 0.62f * 0.766f
        val tipY = placed.badge.y - r * 0.62f * 0.643f
        canvas.drawLine(tipX, tipY, tipX + r * 0.02f, tipY - r * 0.42f, line)
        canvas.drawLine(tipX, tipY, tipX - r * 0.42f, tipY - r * 0.02f, line)
    }
}
