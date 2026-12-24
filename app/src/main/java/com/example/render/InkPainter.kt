package com.example.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.model.Stroke
import kotlin.math.max
import kotlin.math.min

/** Ink and paper colours for light or dark paper. Notes always keep their original colours; only the view changes. */
enum class InkPalette(val isDark: Boolean) {
    LIGHT(false),
    DARK(true);

    val paper: Int get() = if (isDark) 0xFF14171C.toInt() else 0xFFFDFCF9.toInt()
    val line: Int get() = if (isDark) 0xFF252A32.toInt() else 0xFFE4E8EF.toInt()
    val strongLine: Int get() = if (isDark) 0xFF343B46.toInt() else 0xFFCED6E2.toInt()
    val margin: Int get() = if (isDark) 0x66E57373 else 0x73F28B82
    val accent: Int get() = if (isDark) 0xFF8AB4F8.toInt() else 0xFF1D4ED8.toInt()
    val muted: Int get() = if (isDark) 0xFFA7B0BE.toInt() else 0xFF64748B.toInt()
    val error: Int get() = if (isDark) 0xFFF28B82.toInt() else 0xFFC62828.toInt()
    val good: Int get() = if (isDark) 0xFF81C995.toInt() else 0xFF1B7F4B.toInt()

    /** On dark paper dark inks become light and strong colours are lifted, so everything stays readable. */
    fun ink(color: Int): Int {
        if (!isDark) return color
        val hsl = toHsl(color)
        val grey = hsl[3] < 0.22f
        val lightness = when {
            grey -> if (hsl[2] < 0.55f) 0.94f - hsl[2] * 0.5f else hsl[2]
            else -> max(hsl[2], 0.68f)
        }
        return fromHsl(hsl[0], if (grey) hsl[1] * 0.6f else min(hsl[1], 0.92f), lightness, Color.alpha(color))
    }

    /** Hue, saturation, lightness and how colourful it is overall (0 is grey). */
    private fun toHsl(color: Int): FloatArray {
        val r = Color.red(color) / 255f
        val g = Color.green(color) / 255f
        val b = Color.blue(color) / 255f
        val high = maxOf(r, g, b)
        val low = minOf(r, g, b)
        val l = (high + low) / 2f
        val d = high - low
        if (d < 1e-5f) return floatArrayOf(0f, 0f, l, 0f)
        val s = d / (1f - kotlin.math.abs(2f * l - 1f)).coerceAtLeast(1e-5f)
        val h = when (high) {
            r -> ((g - b) / d + 6f) % 6f
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        } * 60f
        return floatArrayOf(h, s.coerceIn(0f, 1f), l, d)
    }

    private fun fromHsl(h: Float, s: Float, l: Float, alpha: Int): Int {
        val c = (1f - kotlin.math.abs(2f * l - 1f)) * s
        val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (r, g, b) = when ((h / 60f).toInt() % 6) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun channel(v: Float) = ((v + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
        return Color.argb(alpha, channel(r), channel(g), channel(b))
    }
}

/** Draws strokes. Reuse one per thread; it keeps its paints. */
class InkPainter(var palette: InkPalette = InkPalette.LIGHT) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    fun draw(canvas: Canvas, stroke: Stroke) =
        draw(canvas, InkGeometry.shape(stroke), palette.ink(stroke.color), stroke.width)

    /** @param extraWidth used for the glow behind selected strokes. */
    fun draw(canvas: Canvas, shape: InkGeometry.Shape, color: Int, width: Float, extraWidth: Float = 0f) {
        if (shape.filled) {
            fill.color = color
            canvas.drawPath(shape.path, fill)
            if (extraWidth > 0f) {
                line.color = color
                line.strokeWidth = extraWidth
                canvas.drawPath(shape.path, line)
            }
        } else {
            line.color = color
            line.strokeWidth = max(width, 1f) + extraWidth
            canvas.drawPath(shape.path, line)
        }
    }

    /** Draws [stroke] in one flat colour at least [minWidth] wide; used for pictures sent to the AI. */
    fun drawPlain(canvas: Canvas, stroke: Stroke, color: Int, minWidth: Float) {
        val points = stroke.points
        if (points.isEmpty()) return
        val width = max(stroke.width, minWidth)
        val plain = InkGeometry.shape(points.map { if (it.pressure == 1f) it else it.copy(pressure = 1f) }, width, nib = false)
        draw(canvas, plain, color, width)
    }
}
