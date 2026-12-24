package com.example.math

import com.example.model.EraserMode
import com.example.model.Point
import com.example.model.Stroke
import com.example.model.computeBounds
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Removes ink under a moving eraser. The whole path between two touch points counts, so a fast swipe skips nothing. */
object StrokeEraser {
    /** @param touched ids of strokes that were removed or cut. */
    class Result(val strokes: List<Stroke>, val touched: Set<String>)

    /** Returns null when the eraser didn't touch any ink. */
    fun erase(
        strokes: List<Stroke>,
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        radius: Float,
        mode: EraserMode,
    ): Result? {
        val left = min(fromX, toX) - radius
        val right = max(fromX, toX) + radius
        val top = min(fromY, toY) - radius
        val bottom = max(fromY, toY) + radius
        val touched = HashSet<String>()
        val kept = ArrayList<Stroke>(strokes.size)
        for (stroke in strokes) {
            val pad = stroke.width * 0.5f
            val b = stroke.bounds
            if (b.right < left - pad || b.left > right + pad || b.bottom < top - pad || b.top > bottom + pad) {
                kept += stroke
                continue
            }
            val reach = radius + stroke.width * 0.45f
            val pieces = if (mode == EraserMode.STROKE) {
                if (touches(stroke, fromX, fromY, toX, toY, reach)) emptyList() else null
            } else {
                cut(stroke, fromX, fromY, toX, toY, reach)
            }
            if (pieces == null) {
                kept += stroke
            } else {
                touched += stroke.id
                kept += pieces
            }
        }
        return if (touched.isEmpty()) null else Result(kept, touched)
    }

    private fun touches(stroke: Stroke, x1: Float, y1: Float, x2: Float, y2: Float, reach: Float): Boolean {
        val points = stroke.points
        if (points.size == 1) return segmentDistance(points[0].x, points[0].y, x1, y1, x2, y2) <= reach
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            if (segmentsDistance(a.x, a.y, b.x, b.y, x1, y1, x2, y2) <= reach) return true
        }
        return false
    }

    /** The parts of [stroke] outside the eraser's path, or null when it was missed. */
    private fun cut(stroke: Stroke, x1: Float, y1: Float, x2: Float, y2: Float, reach: Float): List<Stroke>? {
        if (!touches(stroke, x1, y1, x2, y2, reach)) return null
        val dense = withExtraPoints(stroke.points, x1, y1, x2, y2, reach)
        val pieces = mutableListOf<List<Point>>()
        var current = mutableListOf<Point>()
        for (p in dense) {
            if (segmentDistance(p.x, p.y, x1, y1, x2, y2) > reach) {
                current += p
            } else if (current.isNotEmpty()) {
                pieces += current
                current = mutableListOf()
            }
        }
        if (current.isNotEmpty()) pieces += current
        // Specks shorter than the pen is wide are dropped rather than left behind as dust
        return pieces.filter { length(it) > stroke.width * 0.6f }.mapIndexed { index, points ->
            stroke.copy(
                id = if (index == 0) stroke.id else "${stroke.id}_${index}_${System.nanoTime().toString(36)}",
                points = points,
                bounds = computeBounds(points),
            )
        }
    }

    /** Long straight segments have few points; add some near the eraser so the cut lands where it should. */
    private fun withExtraPoints(points: List<Point>, x1: Float, y1: Float, x2: Float, y2: Float, reach: Float): List<Point> {
        val step = max(reach * 0.2f, 0.75f)
        val out = ArrayList<Point>(points.size + 16)
        points.firstOrNull()?.let { out += it }
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val length = hypot(b.x - a.x, b.y - a.y)
            if (length > step && segmentsDistance(a.x, a.y, b.x, b.y, x1, y1, x2, y2) <= reach) {
                val parts = ceil(length / step).toInt().coerceAtMost(400)
                for (k in 1 until parts) {
                    val t = k.toFloat() / parts
                    out += Point(
                        a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t,
                        a.timestamp + ((b.timestamp - a.timestamp) * t).toLong(),
                        a.pressure + (b.pressure - a.pressure) * t,
                    )
                }
            }
            out += b
        }
        return out
    }

    private fun length(points: List<Point>): Float {
        var total = 0f
        for (i in 1 until points.size) total += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
        return total
    }

    private fun segmentDistance(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float) =
        StrokeClusterer.distancePointToSegment(px, py, x1, y1, x2, y2)

    private fun segmentsDistance(
        ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, dx: Float, dy: Float,
    ): Float {
        fun side(px: Float, py: Float, qx: Float, qy: Float, rx: Float, ry: Float) = (qx - px) * (ry - py) - (qy - py) * (rx - px)
        val d1 = side(cx, cy, dx, dy, ax, ay)
        val d2 = side(cx, cy, dx, dy, bx, by)
        val d3 = side(ax, ay, bx, by, cx, cy)
        val d4 = side(ax, ay, bx, by, dx, dy)
        if (d1 * d2 < 0 && d3 * d4 < 0) return 0f
        return minOf(
            minOf(segmentDistance(ax, ay, cx, cy, dx, dy), segmentDistance(bx, by, cx, cy, dx, dy)),
            minOf(segmentDistance(cx, cy, ax, ay, bx, by), segmentDistance(dx, dy, ax, ay, bx, by)),
        )
    }
}
