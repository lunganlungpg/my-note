package com.example.render

import android.graphics.Path
import com.example.model.Point
import com.example.model.Stroke
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** Turns pen points into something a canvas can draw. */
object InkGeometry {
    /** @param filled the path is an outline to fill; otherwise it is a centre line to stroke at the pen's width. */
    class Shape(val path: Path, val filled: Boolean)

    private const val NIB_ANGLE = PI / 4
    private const val MIN_DOT_RADIUS = 1.5f

    fun shape(stroke: Stroke): Shape = shape(stroke.points, stroke.width, stroke.isCalligraphy)

    fun shape(points: List<Point>, width: Float, nib: Boolean): Shape {
        val path = Path()
        if (points.isEmpty()) return Shape(path, filled = true)
        if (points.size == 1 || isDot(points)) {
            val p = points[0]
            path.addCircle(p.x, p.y, max(width * 0.5f * pressureFactor(p.pressure), MIN_DOT_RADIUS), Path.Direction.CW)
            return Shape(path, filled = true)
        }
        if (nib || points.any { it.pressure != 1f }) {
            ribbon(path, points, width, nib)
            return Shape(path, filled = true)
        }
        smoothLine(path, points)
        return Shape(path, filled = false)
    }

    private fun isDot(points: List<Point>): Boolean {
        val first = points[0]
        return points.all { abs(it.x - first.x) < 0.5f && abs(it.y - first.y) < 0.5f }
    }

    /** Light touch draws thinner, a firm press thicker. 1 is reserved for input without pressure. */
    fun pressureFactor(pressure: Float): Float =
        if (pressure == 1f) 1f else 0.35f + pressure.coerceIn(0f, 1f).pow(0.7f)

    /** Quadratic curves through the midpoints: smooth, and never overshoots the points that were drawn. */
    fun smoothLine(path: Path, points: List<Point>) {
        path.moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            path.quadTo(a.x, a.y, (a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
        }
        val last = points.last()
        path.lineTo(last.x, last.y)
    }

    /** The outline of a line whose width changes along the way (pen pressure, or a slanted nib). */
    private fun ribbon(path: Path, points: List<Point>, width: Float, nib: Boolean) {
        val half = width * 0.5f
        val n = points.size
        val capacity = (n + 1) * 5
        val x = FloatArray(capacity)
        val y = FloatArray(capacity)
        val r = FloatArray(capacity)
        var count = 0

        fun add(px: Float, py: Float, pressure: Float) {
            if (count > 0 && hypot(px - x[count - 1], py - y[count - 1]) < 0.15f) return
            if (count == capacity) return
            x[count] = px
            y[count] = py
            r[count] = half * pressureFactor(pressure)
            count++
        }

        add(points[0].x, points[0].y, points[0].pressure)
        for (i in 1 until n) {
            // Curve from the previous midpoint to this one, bending around points[i - 1]
            val before = points[max(i - 2, 0)]
            val control = points[i - 1]
            val next = points[i]
            val x0 = if (i == 1) control.x else (before.x + control.x) * 0.5f
            val y0 = if (i == 1) control.y else (before.y + control.y) * 0.5f
            val x1 = (control.x + next.x) * 0.5f
            val y1 = (control.y + next.y) * 0.5f
            val steps = (hypot(x1 - x0, y1 - y0) / 3f).toInt().coerceIn(1, 4)
            for (s in 1..steps) {
                val t = s.toFloat() / steps
                val u = 1f - t
                add(
                    u * u * x0 + 2 * u * t * control.x + t * t * x1,
                    u * u * y0 + 2 * u * t * control.y + t * t * y1,
                    if (t < 0.5f) control.pressure else (control.pressure + next.pressure) * 0.5f,
                )
            }
        }
        add(points[n - 1].x, points[n - 1].y, points[n - 1].pressure)
        if (count < 2) {
            path.addCircle(x[0], y[0], max(r[0], MIN_DOT_RADIUS), Path.Direction.CW)
            return
        }

        // Even out the width so noisy pressure doesn't make a knobbly line
        for (pass in 0 until 2) for (i in 1 until count - 1) r[i] = (r[i - 1] + 2 * r[i] + r[i + 1]) * 0.25f
        if (nib) {
            for (i in 0 until count) {
                val from = max(i - 1, 0)
                val to = if (i == 0) 1 else i
                val angle = atan2((y[to] - y[from]).toDouble(), (x[to] - x[from]).toDouble())
                r[i] = half * (0.28f + 0.95f * abs(sin(angle - NIB_ANGLE)).toFloat())
            }
            for (pass in 0 until 3) for (i in 1 until count - 1) r[i] = (r[i - 1] + 2 * r[i] + r[i + 1]) * 0.25f
        }

        // Split at sharp turns; the outline of a hairpin would fold over itself and leave holes
        var start = 0
        for (i in 1 until count) {
            val isLast = i == count - 1
            val sharp = !isLast && turnsSharply(x, y, r, i)
            if (sharp || isLast) {
                strip(path, x, y, r, start, i)
                start = i
            }
        }
    }

    private fun turnsSharply(x: FloatArray, y: FloatArray, r: FloatArray, i: Int): Boolean {
        val ax = x[i] - x[i - 1]
        val ay = y[i] - y[i - 1]
        val bx = x[i + 1] - x[i]
        val by = y[i + 1] - y[i]
        val la = hypot(ax, ay)
        val lb = hypot(bx, by)
        if (la == 0f || lb == 0f) return true
        val cos = (ax * bx + ay * by) / (la * lb)
        if (cos < 0.8f) return true
        val bend = kotlin.math.acos(cos.coerceIn(-1f, 1f))
        return bend * r[i] * 1.2f > (la + lb) * 0.5f
    }

    private fun strip(path: Path, x: FloatArray, y: FloatArray, r: FloatArray, from: Int, to: Int) {
        path.addCircle(x[from], y[from], r[from], Path.Direction.CW)
        path.addCircle(x[to], y[to], r[to], Path.Direction.CW)
        if (to <= from) return
        val nx = FloatArray(to - from + 1)
        val ny = FloatArray(to - from + 1)
        for (i in from..to) {
            val a = max(i - 1, from)
            val b = minOf(i + 1, to)
            val dx = x[b] - x[a]
            val dy = y[b] - y[a]
            val length = hypot(dx, dy).coerceAtLeast(1e-4f)
            nx[i - from] = dy / length * r[i]
            ny[i - from] = -dx / length * r[i]
        }
        path.moveTo(x[from] + nx[0], y[from] + ny[0])
        for (i in from + 1..to) path.lineTo(x[i] + nx[i - from], y[i] + ny[i - from])
        for (i in to downTo from) path.lineTo(x[i] - nx[i - from], y[i] - ny[i - from])
        path.close()
    }

    /** How far ink can reach beyond the points themselves. */
    fun reach(width: Float): Float = width * 0.75f + 2f
}
