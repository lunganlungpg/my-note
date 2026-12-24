package com.example.render

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import com.example.ai.ExplanationContract
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.model.AiNote
import com.example.model.CustomHandwritingFont
import com.example.model.MathRegion
import com.example.model.PageSpace
import com.example.model.PaperStyle
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** An explanation as it is written on the page. */
class PlacedNote(val lines: List<Line>, val fontSize: Float, val bounds: RectF) {
    /** One written line. [middle] is halfway up the small letters, where the text renderer centres a line. */
    class Line(val text: String, val x: Float, val middle: Float, val baseline: Float, val width: Float, val isHeading: Boolean)
}

/**
 * Writes an explanation under the question: headings underlined, everything on the lines of the paper, inside the
 * width that was visible. It looks for the first free space, so nothing is ever written over.
 */
object NoteLayout {
    private const val DP = PageSpace.REFERENCE_DENSITY
    private const val WIDEST = 560f * DP
    private const val NARROWEST = 190f * DP

    /** Letters fill the line like neat handwriting does. */
    private const val LETTERS = 0.94f

    /** The distance between lines: the paper's own, or half of it for someone who writes very small. */
    private fun lineStep(paper: PaperStyle, writing: Float): Float {
        val step = if (paper == PaperStyle.RULED) PaperPattern.RULE_STEP else PaperPattern.GRID_STEP
        return if (writing < 15f * DP) step / 2f else step
    }

    /**
     * Finds the place for [text] below its question.
     *
     * @param question the area of the handwriting that asked.
     * @param taken everything else on the page.
     */
    fun write(
        context: Context, text: String, region: MathRegion, question: RectF, taken: List<RectF>, paper: PaperStyle,
        fontId: String, custom: List<CustomHandwritingFont>,
    ): AiNote {
        val step = lineStep(paper, region.lineHeight)
        val frameLeft = region.frameLeft ?: 0f
        val frameRight = region.frameRight ?: max(PageSpace.PHONE_PAGE_WIDTH - 8f * DP, frameLeft + NARROWEST)
        val scale = step / PaperPattern.GRID_STEP
        val left = question.left.coerceIn(frameLeft, max(frameLeft, frameLeft + (frameRight - frameLeft) * 0.16f))
        val width = (frameRight - left).coerceIn(NARROWEST * min(1f, scale), WIDEST * max(1f, scale))
        val draft = AiNote(text, left, 0f, width, 0f, step)
        val height = place(context, draft, fontId, custom).bounds.height()
        val top = freeSpace(question.bottom + step * 0.35f, height, RectF(left, 0f, left + width, 0f), taken, step)
        return draft.copy(top = top, height = height)
    }

    /** The first gap that is high enough, starting on a line of the paper. */
    private fun freeSpace(from: Float, height: Float, column: RectF, taken: List<RectF>, step: Float): Float {
        val inTheWay = taken.filter { it.right > column.left && it.left < column.right && it.bottom > from }.sortedBy { it.top }
        var top = ceil(from / step) * step
        for (area in inTheWay) {
            if (area.top >= top + height) break
            if (area.bottom > top) top = ceil((area.bottom + step * 0.4f) / step) * step
        }
        return top
    }

    fun place(context: Context, note: AiNote, fontId: String, custom: List<CustomHandwritingFont>): PlacedNote {
        val step = note.lineStep
        val size = step * LETTERS
        val measure = measurer(context, size, fontId, custom)
        val lines = mutableListOf<PlacedNote.Line>()
        // The first baseline sits on the second line of the paper, the way people leave a little room
        var baseline = note.top + step
        var widest = 0f
        var afterBlank = true
        val centre = baselineToCentre(context, size, fontId, custom)
        for (paragraph in note.text.lines()) {
            if (paragraph.isBlank()) {
                if (!afterBlank) baseline += step
                afterBlank = true
                continue
            }
            val heading = ExplanationContract.isHeading(paragraph)
            // Statement and proof are easier to tell apart with an empty line between them
            if (heading && !afterBlank) baseline += step
            afterBlank = false
            val bullet = paragraph.startsWith("• ")
            val indent = if (bullet) measure("• ") else 0f
            wrap(if (heading) paragraph.dropLast(1) else paragraph, note.width, indent, measure).forEachIndexed { i, words ->
                val x = note.left + if (i > 0) indent else 0f
                val width = measure(words)
                lines += PlacedNote.Line(words, x, baseline - centre, baseline, width, heading)
                widest = max(widest, x + width - note.left)
                baseline += step
            }
        }
        val bottom = (lines.lastOrNull()?.baseline ?: note.top) + step * 0.5f
        return PlacedNote(lines, size, RectF(note.left, note.top, note.left + max(widest, step), bottom))
    }

    private fun wrap(text: String, width: Float, indent: Float, measure: (String) -> Float): List<String> {
        if (measure(text) <= width) return listOf(text)
        val out = mutableListOf<String>()
        var line = ""
        for (word in text.split(' ').filter { it.isNotEmpty() }) {
            val room = if (out.isEmpty()) width else width - indent
            val longer = if (line.isEmpty()) word else "$line $word"
            if (measure(longer) <= room) {
                line = longer
                continue
            }
            if (line.isNotEmpty()) out += line
            line = word
            // A formula without spaces can be longer than the page is wide
            while (line.length > 1 && measure(line) > width - indent) {
                val fits = (line.length - 1 downTo 1).first { it == 1 || measure(line.take(it)) <= width - indent }
                out += line.take(fits)
                line = line.drop(fits)
            }
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    private fun measurer(context: Context, size: Float, fontId: String, custom: List<CustomHandwritingFont>): (String) -> Float {
        if (CalligraphyFontRenderer.resolveDrawnFont(fontId, custom)?.glyphs?.isNotEmpty() == true) {
            return { text -> CalligraphyFontRenderer.measureStyledTextBounds(context, text, 0f, 0f, size, fontId, custom).width() }
        }
        val paint = paint(context, size, fontId, custom)
        return paint::measureText
    }

    /** The text renderer centres a line on a point; this is how far that point lies above the baseline. */
    private fun baselineToCentre(context: Context, size: Float, fontId: String, custom: List<CustomHandwritingFont>): Float {
        if (CalligraphyFontRenderer.resolveDrawnFont(fontId, custom)?.glyphs?.isNotEmpty() == true) {
            return size * 0.92f * (CalligraphyFontRenderer.GLYPH_BASELINE - 0.5f)
        }
        val metrics = paint(context, size, fontId, custom).fontMetrics
        return -(metrics.ascent + metrics.descent) / 2f
    }

    private fun paint(context: Context, size: Float, fontId: String, custom: List<CustomHandwritingFont>) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = CalligraphyFontRenderer.resolveTypeface(context, fontId, custom)
        textSize = size
    }
}
