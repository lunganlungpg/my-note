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
 * Unified Calligraphy & Personal Handwriting Renderer.
 * Handles:
 * - All 7 bundled Google Calligraphy Typefaces (cached)
 * - Imported .ttf / .otf personal handwriting Typefaces (cached)
 * - User-drawn stroke-by-stroke vector handwriting fonts with Quadratic Bézier interpolation
 *   and seamless fallback for any character not yet drawn by the user.
 * - Automatic viewport-aware scaling and multi-line word wrapping so Gemini math results
 *   and calligraphy words never extend beyond the visible 100% page bounds.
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
                val fittedSize = (baseFontSizePx * (safeMaxW / singleW)).coerceAtLeast(24f)
                paint.textSize = fittedSize
                return TextLineLayout(rawParagraphs, fittedSize, paint.measureText(rawParagraphs[0]))
            }
        }

        // Otherwise gently adjust font size if very tight, then wrap words cleanly inside safeMaxW
        val wrapSize = if (autoShrinkMinScale < 0.99f) {
            (baseFontSizePx * 0.92f).coerceAtLeast(26f)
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
            val boxW = sizePx * 0.62f
            var width = 0f
            for (ch in line) {
                if (ch == ' ') {
                    width += sizePx * 0.38f
                    continue
                }
                val key = ch.toString()
                val hasGlyph = drawnFont.glyphs[key]?.isNotEmpty() == true ||
                    drawnFont.glyphs[key.lowercase()]?.isNotEmpty() == true ||
                    drawnFont.glyphs[key.uppercase()]?.isNotEmpty() == true
                width += if (hasGlyph) {
                    boxW * 1.04f
                } else {
                    max(fallbackPaint.measureText(key), sizePx * 0.36f)
                }
            }
            return width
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
                val fittedSize = (baseFontSizePx * (safeMaxW / singleW)).coerceAtLeast(24f)
                return TextLineLayout(rawParagraphs, fittedSize, measureLineAt(rawParagraphs[0], fittedSize))
            }
        }

        val wrapSize = if (autoShrinkMinScale < 0.99f) {
            (baseFontSizePx * 0.92f).coerceAtLeast(26f)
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

        val fm = fallbackPaint.fontMetrics
        val boxH = effSize * 0.92f
        val boxW = effSize * 0.62f
        val lineStep = effSize * 1.18f
        val firstTopY = anchorY - boxH / 2f
        var maxRight = anchorX + effSize * 0.5f
        val path = Path()

        layout.lines.forEachIndexed { lineIdx, lineText ->
            val lineCenterY = anchorY + lineIdx * lineStep
            val topY = lineCenterY - boxH / 2f
            val fallbackBaselineY = lineCenterY - (fm.ascent + fm.descent) / 2f
            var cursorX = anchorX

            for (ch in lineText) {
                if (ch == ' ') {
                    cursorX += effSize * 0.38f
                    continue
                }
                val key = ch.toString()
                val glyphStrokes = drawnFont.glyphs[key]
                    ?: drawnFont.glyphs[key.lowercase()]
                    ?: drawnFont.glyphs[key.uppercase()]

                if (glyphStrokes != null && glyphStrokes.isNotEmpty()) {
                    val isLower = ch.isLowerCase() && drawnFont.glyphs[key] == null
                    val scaleY = if (isLower) 0.78f else 1.0f
                    val yOffset = if (isLower) boxH * 0.22f else 0f

                    for (pts in glyphStrokes) {
                        if (pts.isEmpty()) continue
                        if (pts.size == 1) {
                            val px = cursorX + pts[0].x * boxW
                            val py = topY + yOffset + pts[0].y * boxH * scaleY
                            canvas.drawPoint(px, py, strokePaint)
                            continue
                        }
                        path.reset()
                        val x0 = cursorX + pts[0].x * boxW
                        val y0 = topY + yOffset + pts[0].y * boxH * scaleY
                        path.moveTo(x0, y0)
                        for (i in 1 until pts.size) {
                            val px = cursorX + pts[i - 1].x * boxW
                            val py = topY + yOffset + pts[i - 1].y * boxH * scaleY
                            val cx = cursorX + pts[i].x * boxW
                            val cy = topY + yOffset + pts[i].y * boxH * scaleY
                            path.quadTo(px, py, (px + cx) / 2f, (py + cy) / 2f)
                        }
                        val last = pts.last()
                        path.lineTo(
                            cursorX + last.x * boxW,
                            topY + yOffset + last.y * boxH * scaleY,
                        )
                        canvas.drawPath(path, strokePaint)
                    }
                    cursorX += boxW * 1.04f
                } else {
                    canvas.drawText(key, cursorX, fallbackBaselineY, fallbackPaint)
                    cursorX += max(fallbackPaint.measureText(key), effSize * 0.36f)
                }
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

    /**
     * Normalizes raw user strokes drawn inside a square pad of [padWidth] x [padHeight]
     * into [0..1] glyph coordinates with balanced margins for clean kerning.
     */
    fun normalizeGlyphStrokes(
        rawStrokes: List<List<PointF>>,
        padWidth: Float,
        padHeight: Float,
    ): List<List<PointF>> {
        if (rawStrokes.isEmpty() || padWidth <= 1f || padHeight <= 1f) return emptyList()

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        for (stroke in rawStrokes) {
            for (pt in stroke) {
                if (pt.x < minX) minX = pt.x
                if (pt.x > maxX) maxX = pt.x
            }
        }
        val spanX = (maxX - minX).coerceAtLeast(padWidth * 0.25f)
        val centerPadX = (minX + maxX) / 2f
        val normWidth = max(spanX * 1.18f, padWidth * 0.42f)
        val leftRef = centerPadX - normWidth / 2f

        return rawStrokes.map { stroke ->
            stroke.map { pt ->
                PointF(
                    ((pt.x - leftRef) / normWidth).coerceIn(0.04f, 0.96f),
                    (pt.y / padHeight).coerceIn(0.05f, 0.95f),
                )
            }
        }
    }
}
