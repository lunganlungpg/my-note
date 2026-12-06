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
     * Draws text horizontally centered vertically around [anchorY], starting at [anchorX].
     * Uses the user's drawn vector strokes when [fontId] points to a drawn personal font,
     * otherwise uses the resolved Calligraphy or Imported Typeface.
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
        val fm = paint.fontMetrics
        val baselineY = anchorY - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, anchorX, baselineY, paint)

        val measuredW = paint.measureText(text).coerceAtLeast(fontSizePx * 0.6f)
        return RectF(
            anchorX,
            baselineY + fm.ascent,
            anchorX + measuredW,
            baselineY + fm.descent,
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
    ): RectF {
        val safeText = text.ifBlank { "A" }
        val drawnFont = resolveDrawnFont(fontId, customFonts)
        if (drawnFont != null && drawnFont.glyphs.isNotEmpty()) {
            val charAdvance = fontSizePx * 0.64f
            val totalW = safeText.fold(0f) { acc, ch ->
                acc + if (ch == ' ') fontSizePx * 0.38f else charAdvance
            }.coerceAtLeast(fontSizePx * 0.6f)
            val halfH = fontSizePx * 0.56f
            return RectF(anchorX, anchorY - halfH, anchorX + totalW, anchorY + halfH)
        }

        val tf = resolveTypeface(context, fontId, customFonts)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf
            textSize = fontSizePx
        }
        val fm = paint.fontMetrics
        val baselineY = anchorY - (fm.ascent + fm.descent) / 2f
        val w = paint.measureText(safeText).coerceAtLeast(fontSizePx * 0.6f)
        return RectF(anchorX, baselineY + fm.ascent, anchorX + w, baselineY + fm.descent)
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
    ): RectF {
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb
            this.alpha = alpha
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = (fontSizePx * 0.068f * drawnFont.strokeWeightScale).coerceIn(2.2f, 12f)
        }

        val fallbackTypeface = resolveTypeface(context, BuiltinCalligraphyFont.CAVEAT.id, customFonts)
        val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb
            this.alpha = alpha
            typeface = fallbackTypeface
            textSize = fontSizePx * 0.96f
            textAlign = Paint.Align.LEFT
        }
        val fm = fallbackPaint.fontMetrics
        val fallbackBaselineY = anchorY - (fm.ascent + fm.descent) / 2f

        val boxH = fontSizePx * 0.92f
        val boxW = fontSizePx * 0.62f
        val topY = anchorY - boxH / 2f
        var cursorX = anchorX
        val path = Path()

        for (ch in text) {
            if (ch == ' ') {
                cursorX += fontSizePx * 0.38f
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
                cursorX += max(fallbackPaint.measureText(key), fontSizePx * 0.36f)
            }
        }

        return RectF(
            anchorX,
            topY,
            max(cursorX, anchorX + fontSizePx * 0.5f),
            topY + boxH,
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
