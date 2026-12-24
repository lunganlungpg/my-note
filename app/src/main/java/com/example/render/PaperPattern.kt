package com.example.render

import android.graphics.Canvas
import android.graphics.Paint
import com.example.model.PageSpace
import com.example.model.PaperStyle
import kotlin.math.ceil
import kotlin.math.floor

/** Grid, dots or rules behind the ink. Drawn in screen pixels so lines stay thin at every zoom level. */
class PaperPattern(var palette: InkPalette = InkPalette.LIGHT) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var buffer = FloatArray(1024)

    /** @param scale pixels per page unit; [panX], [panY] is where page (0, 0) sits. */
    fun draw(canvas: Canvas, style: PaperStyle, width: Float, height: Float, scale: Float, panX: Float, panY: Float, pixelDensity: Float) {
        when (style) {
            PaperStyle.BLANK -> Unit
            PaperStyle.GRID -> grid(canvas, width, height, scale, panX, panY, pixelDensity)
            PaperStyle.DOTTED -> dots(canvas, width, height, scale, panX, panY, pixelDensity)
            PaperStyle.RULED -> rules(canvas, width, height, scale, panX, panY, pixelDensity)
        }
    }

    private fun grid(canvas: Canvas, w: Float, h: Float, scale: Float, panX: Float, panY: Float, px: Float) {
        // When zoomed far out only every fifth line is drawn, otherwise the page turns grey
        val fine = GRID_STEP * scale
        val step = if (fine < 7f * px) 5 else 1
        for (strong in listOf(false, true)) {
            var n = 0
            fun add(a: Float, b: Float, c: Float, d: Float) {
                if (n + 4 > buffer.size) buffer = buffer.copyOf(buffer.size * 2)
                buffer[n++] = a; buffer[n++] = b; buffer[n++] = c; buffer[n++] = d
            }
            for (i in floor(-panX / fine).toInt()..ceil((w - panX) / fine).toInt()) {
                if (i % step != 0 || (i % 5 == 0) != strong) continue
                val x = panX + i * fine
                add(x, 0f, x, h)
            }
            for (i in floor(-panY / fine).toInt()..ceil((h - panY) / fine).toInt()) {
                if (i % step != 0 || (i % 5 == 0) != strong) continue
                val y = panY + i * fine
                add(0f, y, w, y)
            }
            paint.color = if (strong) palette.strongLine else palette.line
            paint.strokeWidth = (if (strong) 0.6f else 0.5f) * px
            canvas.drawLines(buffer, 0, n, paint)
        }
    }

    private fun dots(canvas: Canvas, w: Float, h: Float, scale: Float, panX: Float, panY: Float, px: Float) {
        var step = GRID_STEP * scale
        while (step < 9f * px) step *= 2f
        var n = 0
        for (r in floor(-panY / step).toInt()..ceil((h - panY) / step).toInt()) {
            for (c in floor(-panX / step).toInt()..ceil((w - panX) / step).toInt()) {
                if (n + 2 > buffer.size) buffer = buffer.copyOf(buffer.size * 2)
                buffer[n++] = panX + c * step
                buffer[n++] = panY + r * step
            }
        }
        paint.color = palette.strongLine
        paint.strokeWidth = 1.9f * px
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawPoints(buffer, 0, n, paint)
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun rules(canvas: Canvas, w: Float, h: Float, scale: Float, panX: Float, panY: Float, px: Float) {
        var step = RULE_STEP * scale
        while (step < 7f * px) step *= 2f
        var n = 0
        for (i in floor(-panY / step).toInt()..ceil((h - panY) / step).toInt()) {
            if (n + 4 > buffer.size) buffer = buffer.copyOf(buffer.size * 2)
            val y = panY + i * step
            buffer[n++] = 0f; buffer[n++] = y; buffer[n++] = w; buffer[n++] = y
        }
        paint.color = palette.strongLine
        paint.strokeWidth = 0.6f * px
        canvas.drawLines(buffer, 0, n, paint)
        val x = panX + MARGIN * scale
        if (x in 0f..w) {
            paint.color = palette.margin
            paint.strokeWidth = 0.9f * px
            canvas.drawLine(x, 0f, x, h, paint)
        }
    }

    companion object {
        const val GRID_STEP: Float = 24f * PageSpace.REFERENCE_DENSITY
        const val RULE_STEP: Float = 32f * PageSpace.REFERENCE_DENSITY
        const val MARGIN: Float = 44f * PageSpace.REFERENCE_DENSITY
    }
}
