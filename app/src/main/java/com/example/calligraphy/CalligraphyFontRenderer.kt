package com.example.calligraphy

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CustomHandwritingFont
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/**
 * Draws text in the bundled handwriting fonts, in imported font files, or in letters the user drew.
 * Letters missing from a drawn font fall back to a bundled one. Long text shrinks a little or wraps.
 */
object CalligraphyFontRenderer {

    private val typefaceCache = ConcurrentHashMap<String, Typeface>()

    fun fontResFor(style: BuiltinCalligraphyFont): Int = when (style) {
        BuiltinCalligraphyFont.GREAT_VIBES -> R.font.great_vibes
        BuiltinCalligraphyFont.DANCING_SCRIPT -> R.font.dancing_script
        BuiltinCalligraphyFont.ALEX_BRUSH -> R.font.alex_brush
        BuiltinCalligraphyFont.SACRAMENTO -> R.font.sacramento
        BuiltinCalligraphyFont.UNIFRAKTUR -> R.font.unifrakturmaguntia
        BuiltinCalligraphyFont.KALAM -> R.font.kalam
        BuiltinCalligraphyFont.CAVEAT -> R.font.caveat
    }

    fun resolveTypeface(
        context: Context,
        fontId: String,
        customFonts: List<CustomHandwritingFont>,
    ): Typeface {
        typefaceCache[fontId]?.let { return it }

        val builtin = BuiltinCalligraphyFont.fromId(fontId)
        if (builtin != null) {
            val tf = runCatching { ResourcesCompat.getFont(context, fontResFor(builtin)) }.getOrNull()
                ?: Typeface.SERIF
            typefaceCache[fontId] = tf
            return tf
        }

        val custom = customFonts.firstOrNull { it.fontId == fontId }
        if (custom != null && custom.isImportedTtf && !custom.ttfFilePath.isNullOrBlank()) {
            val file = File(custom.ttfFilePath)
            if (file.exists()) {
                val tf = runCatching { Typeface.createFromFile(file) }.getOrNull()
                if (tf != null) {
                    typefaceCache[fontId] = tf
                    return tf
                }
            }
        }

        // Default graceful fallback (Caveat handwriting)
        return typefaceCache.getOrPut(BuiltinCalligraphyFont.CAVEAT.id) {
            runCatching { ResourcesCompat.getFont(context, R.font.caveat) }.getOrNull() ?: Typeface.SERIF
        }
    }

    /** Call after a custom font was deleted or replaced, so a stale file is not drawn again. */
    fun forget(fontId: String) {
        typefaceCache.remove(fontId)
        figureHeights.remove(fontId)
    }

    private val figureHeights = ConcurrentHashMap<String, Float>()

    /** How tall the figures of a font are, as a share of its size. */
    fun figureHeight(context: Context, fontId: String, customFonts: List<CustomHandwritingFont>): Float {
        if (resolveDrawnFont(fontId, customFonts)?.glyphs?.isNotEmpty() == true) return DRAWN_FIGURE_HEIGHT
        return figureHeights.getOrPut(fontId) {
            val paint = Paint().apply { typeface = resolveTypeface(context, fontId, customFonts); textSize = 200f }
            val box = android.graphics.Rect()
            val heights = "4578".map { paint.getTextBounds(it.toString(), 0, 1, box); box.height() / 200f }
            heights.average().toFloat().coerceIn(0.4f, 0.95f)
        }
    }

    fun resolveDrawnFont(
        fontId: String,
        customFonts: List<CustomHandwritingFont>,
    ): CustomHandwritingFont? {
        if (!fontId.startsWith("drawn:")) return null
        return customFonts.firstOrNull { it.fontId == fontId && !it.isImportedTtf }
    }

    /**
     * Draws text horizontally with the first line centered vertically around [anchorY],
     * starting at [anchorX]. When [maxWidthPx] is provided, gently scales down to
     * [autoShrinkMinScale] to stay on one line if possible, and otherwise wraps cleanly
     * into multiple lines that stay strictly inside [maxWidthPx].
     */
    fun drawStyledText(
        canvas: Canvas,
        context: Context,
        text: String,
        anchorX: Float,
        anchorY: Float,
        fontSizePx: Float,
        colorArgb: Int,
        fontId: String,
        customFonts: List<CustomHandwritingFont>,
        alpha: Int = 255,
        maxWidthPx: Float? = null,
        autoShrinkMinScale: Float = 1.0f,
    ): RectF {
        if (text.isBlank()) return RectF(anchorX, anchorY, anchorX, anchorY)

        val drawnFont = resolveDrawnFont(fontId, customFonts)
        if (drawnFont != null && drawnFont.glyphs.isNotEmpty()) {
            return drawWithDrawnHandwriting(
                canvas = canvas,
                context = context,
                text = text,
                anchorX = anchorX,
                anchorY = anchorY,
                fontSizePx = fontSizePx,
                colorArgb = colorArgb,
                drawnFont = drawnFont,
                customFonts = customFonts,
                alpha = alpha,
                maxWidthPx = maxWidthPx,
                autoShrinkMinScale = autoShrinkMinScale,
            )
        }

        val tf = resolveTypeface(context, fontId, customFonts)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb
            this.alpha = alpha
            typeface = tf
            textSize = fontSizePx
            textAlign = Paint.Align.LEFT
            style = Paint.Style.FILL
        }

        val layout = layoutTypefaceLines(
            text = text,
            paint = paint,
            baseFontSizePx = fontSizePx,
            maxWidthPx = maxWidthPx,
            autoShrinkMinScale = autoShrinkMinScale,
        )
        paint.textSize = layout.effectiveFontSizePx

        val fm = paint.fontMetrics
        val firstBaselineY = anchorY - (fm.ascent + fm.descent) / 2f
        val lineStep = max((fm.descent - fm.ascent) * 1.12f, layout.effectiveFontSizePx * 1.18f)

        var maxLineW = layout.effectiveFontSizePx * 0.6f
        layout.lines.forEachIndexed { idx, line ->
            val baselineY = firstBaselineY + idx * lineStep
            canvas.drawText(line, anchorX, baselineY, paint)
            maxLineW = max(maxLineW, paint.measureText(line))
        }

        val lastBaselineY = firstBaselineY + (layout.lines.size - 1).coerceAtLeast(0) * lineStep
        return RectF(
            anchorX,
            firstBaselineY + fm.ascent,
            anchorX + maxLineW,
            lastBaselineY + fm.descent,
        )
    }

    fun measureStyledTextBounds(
        context: Context,
        text: String,
        anchorX: Float,
        anchorY: Float,
        fontSizePx: Float,
        fontId: String,
        customFonts: List<CustomHandwritingFont>,
        maxWidthPx: Float? = null,
        autoShrinkMinScale: Float = 1.0f,
    ): RectF {
        val safeText = text.ifBlank { "A" }
        val drawnFont = resolveDrawnFont(fontId, customFonts)
        if (drawnFont != null && drawnFont.glyphs.isNotEmpty()) {
            val fallbackTypeface = resolveTypeface(context, BuiltinCalligraphyFont.CAVEAT.id, customFonts)
            val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fallbackTypeface
                textSize = fontSizePx * 0.96f
            }
            val layout = layoutDrawnFontLines(
                text = safeText,
                drawnFont = drawnFont,
                fallbackPaint = fallbackPaint,
                baseFontSizePx = fontSizePx,
                maxWidthPx = maxWidthPx,
                autoShrinkMinScale = autoShrinkMinScale,
            )
            val effSize = layout.effectiveFontSizePx
            val boxH = effSize * 0.92f
            val lineStep = effSize * 1.18f
            val topY = anchorY - boxH / 2f
            val totalH = boxH + (layout.lines.size - 1).coerceAtLeast(0) * lineStep
            return RectF(
                anchorX,
                topY,
                anchorX + max(layout.maxLineWidthPx, effSize * 0.5f),
                topY + totalH,
            )
        }

        val tf = resolveTypeface(context, fontId, customFonts)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf
            textSize = fontSizePx
        }
        val layout = layoutTypefaceLines(
            text = safeText,
            paint = paint,
            baseFontSizePx = fontSizePx,
            maxWidthPx = maxWidthPx,
            autoShrinkMinScale = autoShrinkMinScale,
        )
        paint.textSize = layout.effectiveFontSizePx
        val fm = paint.fontMetrics
        val firstBaselineY = anchorY - (fm.ascent + fm.descent) / 2f
        val lineStep = max((fm.descent - fm.ascent) * 1.12f, layout.effectiveFontSizePx * 1.18f)
        val lastBaselineY = firstBaselineY + (layout.lines.size - 1).coerceAtLeast(0) * lineStep
        val w = layout.maxLineWidthPx.coerceAtLeast(layout.effectiveFontSizePx * 0.6f)
        return RectF(
            anchorX,
            firstBaselineY + fm.ascent,
            anchorX + w,
            lastBaselineY + fm.descent,
        )
    }

    private data class TextLineLayout(
        val lines: List<String>,
        val effectiveFontSizePx: Float,
        val maxLineWidthPx: Float,
    )

    private fun layoutTypefaceLines(
        text: String,
        paint: Paint,
        baseFontSizePx: Float,
        maxWidthPx: Float?,
        autoShrinkMinScale: Float,
    ): TextLineLayout {
        val rawParagraphs = text.replace("\r\n", "\n").split('\n')
        paint.textSize = baseFontSizePx

        if (maxWidthPx == null || maxWidthPx <= 0f) {
            val maxW = rawParagraphs.maxOfOrNull { paint.measureText(it) } ?: (baseFontSizePx * 0.6f)
            return TextLineLayout(rawParagraphs, baseFontSizePx, maxW)
        }

        val safeMaxW = maxWidthPx.coerceAtLeast(baseFontSizePx * 1.4f)

        // Try gentle shrink to keep a single paragraph cleanly on 1 line when possible
        if (rawParagraphs.size == 1) {
            val singleW = paint.measureText(rawParagraphs[0])
            if (singleW <= safeMaxW) {
                return TextLineLayout(rawParagraphs, baseFontSizePx, singleW)
            }
            val minScale = autoShrinkMinScale.coerceIn(0.55f, 1.0f)
            if (minScale < 0.99f && singleW * minScale <= safeMaxW) {
                val fittedSize = (baseFontSizePx * (safeMaxW / singleW)).coerceAtLeast(minOf(24f, baseFontSizePx))
                paint.textSize = fittedSize
                return TextLineLayout(rawParagraphs, fittedSize, paint.measureText(rawParagraphs[0]))
            }
        }

        // Otherwise gently adjust font size if very tight, then wrap words cleanly inside safeMaxW
        val wrapSize = if (autoShrinkMinScale < 0.99f) {
            baseFontSizePx * 0.92f
        } else {
            baseFontSizePx
        }
        paint.textSize = wrapSize

        val wrapped = wrapLines(rawParagraphs, safeMaxW) { segment -> paint.measureText(segment) }
        val maxW = wrapped.maxOfOrNull { paint.measureText(it) } ?: (wrapSize * 0.6f)
        return TextLineLayout(wrapped, wrapSize, maxW)
    }

    private fun layoutDrawnFontLines(
        text: String,
        drawnFont: CustomHandwritingFont,
        fallbackPaint: Paint,
        baseFontSizePx: Float,
        maxWidthPx: Float?,
        autoShrinkMinScale: Float,
    ): TextLineLayout {
        val rawParagraphs = text.replace("\r\n", "\n").split('\n')

        fun measureLineAt(line: String, sizePx: Float): Float {
            fallbackPaint.textSize = sizePx * 0.96f
            return piecesOf(line, drawnFont).fold(0f) { width, piece -> width + piece.width(sizePx, fallbackPaint) }
        }

        if (maxWidthPx == null || maxWidthPx <= 0f) {
            val maxW = rawParagraphs.maxOfOrNull { measureLineAt(it, baseFontSizePx) } ?: (baseFontSizePx * 0.6f)
            return TextLineLayout(rawParagraphs, baseFontSizePx, maxW)
        }

        val safeMaxW = maxWidthPx.coerceAtLeast(baseFontSizePx * 1.4f)
        if (rawParagraphs.size == 1) {
            val singleW = measureLineAt(rawParagraphs[0], baseFontSizePx)
            if (singleW <= safeMaxW) {
                return TextLineLayout(rawParagraphs, baseFontSizePx, singleW)
            }
            val minScale = autoShrinkMinScale.coerceIn(0.55f, 1.0f)
            if (minScale < 0.99f && singleW * minScale <= safeMaxW) {
                val fittedSize = (baseFontSizePx * (safeMaxW / singleW)).coerceAtLeast(minOf(24f, baseFontSizePx))
                return TextLineLayout(rawParagraphs, fittedSize, measureLineAt(rawParagraphs[0], fittedSize))
            }
        }

        val wrapSize = if (autoShrinkMinScale < 0.99f) {
            baseFontSizePx * 0.92f
        } else {
            baseFontSizePx
        }
        val wrapped = wrapLines(rawParagraphs, safeMaxW) { segment -> measureLineAt(segment, wrapSize) }
        val maxW = wrapped.maxOfOrNull { measureLineAt(it, wrapSize) } ?: (wrapSize * 0.6f)
        return TextLineLayout(wrapped, wrapSize, maxW)
    }

    /**
     * Wraps paragraphs by whitespace tokens, breaking long uninterrupted tokens
     * (such as long algebraic/numeric expressions) cleanly at character/operator boundaries.
     */
    private fun wrapLines(
        paragraphs: List<String>,
        maxWidthPx: Float,
        measure: (String) -> Float,
    ): List<String> {
        val result = ArrayList<String>(paragraphs.size + 2)
        for (paragraph in paragraphs) {
            val trimmed = paragraph.trim()
            if (trimmed.isEmpty()) {
                result.add("")
                continue
            }
            if (measure(trimmed) <= maxWidthPx) {
                result.add(trimmed)
                continue
            }

            val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
            var currentLine = StringBuilder()

            fun flushCurrent() {
                if (currentLine.isNotEmpty()) {
                    result.add(currentLine.toString())
                    currentLine = StringBuilder()
                }
            }

            for (word in words) {
                if (currentLine.isEmpty()) {
                    if (measure(word) <= maxWidthPx) {
                        currentLine.append(word)
                    } else {
                        // Break oversized token (e.g. long math expression without spaces)
                        val chunk = StringBuilder()
                        for (ch in word) {
                            val candidate = chunk.toString() + ch
                            if (chunk.isNotEmpty() && measure(candidate) > maxWidthPx) {
                                result.add(chunk.toString())
                                chunk.clear()
                                chunk.append(ch)
                            } else {
                                chunk.append(ch)
                            }
                        }
                        if (chunk.isNotEmpty()) {
                            currentLine.append(chunk)
                        }
                    }
                } else {
                    val candidate = "$currentLine $word"
                    if (measure(candidate) <= maxWidthPx) {
                        currentLine.append(' ').append(word)
                    } else {
                        flushCurrent()
                        if (measure(word) <= maxWidthPx) {
                            currentLine.append(word)
                        } else {
                            val chunk = StringBuilder()
                            for (ch in word) {
                                val next = chunk.toString() + ch
                                if (chunk.isNotEmpty() && measure(next) > maxWidthPx) {
                                    result.add(chunk.toString())
                                    chunk.clear()
                                    chunk.append(ch)
                                } else {
                                    chunk.append(ch)
                                }
                            }
                            if (chunk.isNotEmpty()) {
                                currentLine.append(chunk)
                            }
                        }
                    }
                }
            }
            flushCurrent()
        }
        return result.ifEmpty { listOf("") }
    }

    private fun drawWithDrawnHandwriting(
        canvas: Canvas,
        context: Context,
        text: String,
        anchorX: Float,
        anchorY: Float,
        fontSizePx: Float,
        colorArgb: Int,
        drawnFont: CustomHandwritingFont,
        customFonts: List<CustomHandwritingFont>,
        alpha: Int,
        maxWidthPx: Float?,
        autoShrinkMinScale: Float,
    ): RectF {
        val fallbackTypeface = resolveTypeface(context, BuiltinCalligraphyFont.CAVEAT.id, customFonts)
        val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb
            this.alpha = alpha
            typeface = fallbackTypeface
            textSize = fontSizePx * 0.96f
            textAlign = Paint.Align.LEFT
        }

        val layout = layoutDrawnFontLines(
            text = text,
            drawnFont = drawnFont,
            fallbackPaint = fallbackPaint,
            baseFontSizePx = fontSizePx,
            maxWidthPx = maxWidthPx,
            autoShrinkMinScale = autoShrinkMinScale,
        )
        val effSize = layout.effectiveFontSizePx
        fallbackPaint.textSize = effSize * 0.96f

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb
            this.alpha = alpha
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = (effSize * 0.068f * drawnFont.strokeWeightScale).coerceIn(2.2f, 12f)
        }

        val boxH = effSize * 0.92f
        val lineStep = effSize * 1.18f
        val firstTopY = anchorY - boxH / 2f
        var maxRight = anchorX + effSize * 0.5f
        val path = Path()

        layout.lines.forEachIndexed { lineIdx, lineText ->
            val lineCenterY = anchorY + lineIdx * lineStep
            val topY = lineCenterY - boxH / 2f
            val fallbackBaselineY = topY + boxH * GLYPH_BASELINE
            var cursorX = anchorX

            for (piece in piecesOf(lineText, drawnFont)) {
                val glyph = piece.glyph
                if (glyph != null) {
                    val unitX = effSize * GLYPH_EM_WIDTH * glyph.scale
                    val unitY = boxH * glyph.scale
                    val left = cursorX + effSize * GLYPH_GAP / 2f - glyph.left * unitX
                    // A capital standing in for a small letter keeps the same baseline
                    val top = topY + boxH * GLYPH_BASELINE * (1f - glyph.scale)
                    for (pts in glyph.strokes) {
                        if (pts.isEmpty()) continue
                        if (pts.size == 1) {
                            canvas.drawPoint(left + pts[0].x * unitX, top + pts[0].y * unitY, strokePaint)
                            continue
                        }
                        path.reset()
                        path.moveTo(left + pts[0].x * unitX, top + pts[0].y * unitY)
                        for (i in 1 until pts.size) {
                            val px = left + pts[i - 1].x * unitX
                            val py = top + pts[i - 1].y * unitY
                            path.quadTo(px, py, (px + left + pts[i].x * unitX) / 2f, (py + top + pts[i].y * unitY) / 2f)
                        }
                        path.lineTo(left + pts.last().x * unitX, top + pts.last().y * unitY)
                        canvas.drawPath(path, strokePaint)
                    }
                } else {
                    canvas.drawText(piece.text, cursorX, fallbackBaselineY, fallbackPaint)
                }
                cursorX += piece.width(effSize, fallbackPaint)
            }
            if (cursorX > maxRight) maxRight = cursorX
        }

        val totalH = boxH + (layout.lines.size - 1).coerceAtLeast(0) * lineStep
        return RectF(
            anchorX,
            firstTopY,
            maxRight,
            firstTopY + totalH,
        )
    }

    /** One drawn letter, or a stretch of text without any. That stays in one piece, because the letters of a font only fit together when they are set together. */
    private class Piece(val glyph: DrawnGlyph?, val text: String) {
        fun width(size: Float, paint: Paint): Float = when {
            glyph != null -> glyph.advance * size
            text.isBlank() -> text.length * size * 0.34f
            else -> paint.measureText(text)
        }
    }

    private fun piecesOf(line: String, font: CustomHandwritingFont): List<Piece> {
        val out = mutableListOf<Piece>()
        var start = 0
        for (i in line.indices) {
            val glyph = (if (line[i] == ' ') null else drawnGlyph(font, line[i])) ?: continue
            if (i > start) out += Piece(null, line.substring(start, i))
            out += Piece(glyph, "")
            start = i + 1
        }
        if (start < line.length) out += Piece(null, line.substring(start))
        return out
    }

    private class DrawnGlyph(val strokes: List<List<PointF>>, val scale: Float, val left: Float, width: Float) {
        /** Room the letter takes, in ems. */
        val advance = max(width * GLYPH_EM_WIDTH * scale, 0.1f) + GLYPH_GAP
    }

    /** The letter as drawn, or its other case when that is all there is. */
    private fun drawnGlyph(font: CustomHandwritingFont, ch: Char): DrawnGlyph? {
        val key = ch.toString()
        for (candidate in listOf(key, key.uppercase(), key.lowercase())) {
            val strokes = font.glyphs[candidate]?.takeIf { it.isNotEmpty() } ?: continue
            val edges = font.glyphEdges[candidate] ?: continue
            val standIn = candidate != key
            val scale = if (standIn && ch.isLowerCase()) 0.74f else if (standIn) 1.2f else 1f
            return DrawnGlyph(strokes, scale, edges.start, edges.endInclusive - edges.start)
        }
        return null
    }

    /** Height of the writing line on the drawing pad, as a share of the pad's height. */
    const val GLYPH_BASELINE = 0.72f

    /** Capitals and figures are drawn between the top line of the pad and the baseline. */
    private const val DRAWN_FIGURE_HEIGHT = (GLYPH_BASELINE - 0.14f) * 0.92f

    /** One unit across a stored letter, in ems. One unit down is 0.92 em. */
    private const val GLYPH_EM_WIDTH = 0.62f
    private const val GLYPH_GAP = 0.09f

    /**
     * Turns strokes drawn on a pad into letter coordinates. Only the pad's height sets the scale, so letters keep
     * their true proportions on every screen; they start at x = 0.
     */
    fun normalizeGlyphStrokes(rawStrokes: List<List<PointF>>, padHeight: Float): List<List<PointF>> {
        val left = rawStrokes.minOfOrNull { stroke -> stroke.minOfOrNull { it.x } ?: Float.MAX_VALUE } ?: return emptyList()
        if (padHeight <= 1f) return emptyList()
        val unit = glyphUnitWidth(padHeight)
        return rawStrokes.filter { it.isNotEmpty() }.map { stroke -> stroke.map { PointF((it.x - left) / unit, (it.y / padHeight).coerceIn(0f, 1f)) } }
    }

    /** Pixels on a pad of [padHeight] that make up one unit across. */
    fun glyphUnitWidth(padHeight: Float): Float = padHeight * GLYPH_EM_WIDTH / 0.92f
}
