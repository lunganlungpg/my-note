package com.example.math

import com.example.model.Point
import com.example.model.computeBounds
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Tidies a shape when the pen is held still at the end of it: lines, circles and ovals, triangles, rectangles
 * and other four-sided shapes. Small strokes are left alone so equals signs and letters are never changed.
 */
object ShapeSnapper {

    enum class SnapKind { LINE, CIRCLE, TRIANGLE, RECTANGLE, QUADRILATERAL }

    data class SnapResult(val kind: SnapKind, val snappedPoints: List<Point>)

    private const val MIN_SIZE_DP = 44f

    /** @param density page units per dp at zoom 1. */
    fun trySnap(points: List<Point>, density: Float, zoom: Float = 1f): SnapResult? {
        if (points.size < 6) return null
        val unit = density / zoom.coerceIn(0.35f, 6f)
        val bounds = computeBounds(points)
        val span = max(bounds.width(), bounds.height())
        if (span < MIN_SIZE_DP * unit) return null
        val first = points.first()
        val last = points.last()
        val ends = hypot(last.x - first.x, last.y - first.y)
        val length = pathLength(points)

        if (length <= ends * 1.18f) line(points, ends, unit)?.let { return it }
        val closed = ends <= max(28f * unit, span * 0.3f)
        if (!closed || bounds.width() < 24f * unit || bounds.height() < 24f * unit) return null
        return closedShape(points, span)
    }

    private fun pathLength(points: List<Point>): Float {
        var total = 0f
        for (i in 1 until points.size) total += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
        return total
    }

    private fun line(points: List<Point>, ends: Float, unit: Float): SnapResult? {
        val a = points.first()
        val b = points.last()
        val worst = points.maxOf { distanceToLine(it.x, it.y, a.x, a.y, b.x, b.y) }
        if (worst > max(12f * unit, ends * 0.1f)) return null
        val degrees = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble()))
        val flat = abs(degrees) <= 6 || abs(abs(degrees) - 180) <= 6
        val upright = abs(abs(degrees) - 90) <= 6
        return SnapResult(
            SnapKind.LINE,
            segment(a.x, a.y, if (upright) a.x else b.x, if (flat) a.y else b.y, 16, b.timestamp),
        )
    }

    private fun closedShape(points: List<Point>, span: Float): SnapResult? {
        val time = points.last().timestamp
        val b = computeBounds(points)
        val oval = ellipse(b.centerX(), b.centerY(), b.width() / 2f, b.height() / 2f)
        val candidates = mutableListOf(SnapKind.CIRCLE to oval)
        corners(points, span)?.let { found ->
            when (found.size) {
                3 -> candidates += SnapKind.TRIANGLE to found
                4 -> candidates += if (isUpright(found)) {
                    SnapKind.RECTANGLE to listOf(b.left to b.top, b.right to b.top, b.right to b.bottom, b.left to b.bottom)
                } else {
                    SnapKind.QUADRILATERAL to found
                }
            }
        }
        // The shape whose outline lies closest to what was drawn wins
        val (kind, outline) = candidates.minBy { (_, shape) -> meanGap(points, shape) }
        if (meanGap(points, outline) > span * 0.055f) return null
        if (kind == SnapKind.CIRCLE) {
            val rx = b.width() / 2f
            val ry = b.height() / 2f
            val round = rx / max(ry, 1f) in 0.82f..1.22f
            val r = (rx + ry) / 2f
            return SnapResult(kind, ellipse(b.centerX(), b.centerY(), if (round) r else rx, if (round) r else ry).map { Point(it.first, it.second, time) })
        }
        val out = ArrayList<Point>()
        for (i in outline.indices) {
            val (x1, y1) = outline[i]
            val (x2, y2) = outline[(i + 1) % outline.size]
            val side = segment(x1, y1, x2, y2, 12, time)
            out += if (i == 0) side else side.drop(1)
        }
        return SnapResult(kind, out)
    }

    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): List<Pair<Float, Float>> =
        (0..64).map { i -> (2.0 * PI * i / 64).let { a -> cx + rx * cos(a).toFloat() to cy + ry * sin(a).toFloat() } }

    /** Average distance from the drawn points to the closest side of [outline]. */
    private fun meanGap(points: List<Point>, outline: List<Pair<Float, Float>>): Float {
        val step = max(1, points.size / 80)
        var total = 0f
        var count = 0
        for (i in points.indices step step) {
            val p = points[i]
            var best = Float.MAX_VALUE
            for (k in outline.indices) {
                val (x1, y1) = outline[k]
                val (x2, y2) = outline[(k + 1) % outline.size]
                best = min(best, StrokeClusterer.distancePointToSegment(p.x, p.y, x1, y1, x2, y2))
            }
            total += best
            count++
        }
        return total / count
    }

    /** Corner points of a closed outline, or null when it has no clear corners. */
    private fun corners(points: List<Point>, span: Float): List<Pair<Float, Float>>? {
        // Start at the point furthest from the centre: on a polygon that is always a corner
        val cx = points.sumOf { it.x.toDouble() }.toFloat() / points.size
        val cy = points.sumOf { it.y.toDouble() }.toFloat() / points.size
        val start = points.indices.maxBy { hypot(points[it].x - cx, points[it].y - cy) }
        val ring = (points.drop(start) + points.take(start)).map { it.x to it.y }
        val far = ring.indices.maxBy { hypot(ring[it].first - ring[0].first, ring[it].second - ring[0].second) }
        val simple = simplify(ring.subList(0, far + 1), span * 0.085f).dropLast(1) +
            simplify(ring.subList(far, ring.size) + ring[0], span * 0.085f).dropLast(1)
        // Drop corners that are really the middle of a side
        val kept = simple.filterIndexed { i, p ->
            val a = simple[(i + simple.size - 1) % simple.size]
            val b = simple[(i + 1) % simple.size]
            val angle = abs(atan2(p.second - a.second, p.first - a.first) - atan2(b.second - p.second, b.first - p.first)).toDouble()
            val turn = min(angle, 2 * PI - angle)
            turn > Math.toRadians(28.0) && hypot(p.first - a.first, p.second - a.second) > span * 0.12f
        }
        return kept.takeIf { it.size in 3..4 }
    }

    private fun simplify(line: List<Pair<Float, Float>>, tolerance: Float): List<Pair<Float, Float>> {
        if (line.size < 3) return line
        val (x1, y1) = line.first()
        val (x2, y2) = line.last()
        var worst = 0f
        var at = 0
        for (i in 1 until line.size - 1) {
            val d = StrokeClusterer.distancePointToSegment(line[i].first, line[i].second, x1, y1, x2, y2)
            if (d > worst) { worst = d; at = i }
        }
        if (worst <= tolerance) return listOf(line.first(), line.last())
        return simplify(line.subList(0, at + 1), tolerance).dropLast(1) + simplify(line.subList(at, line.size), tolerance)
    }

    /** True when every side is within 14 degrees of horizontal or vertical. */
    private fun isUpright(corners: List<Pair<Float, Float>>): Boolean = corners.indices.all { i ->
        val (x1, y1) = corners[i]
        val (x2, y2) = corners[(i + 1) % corners.size]
        val degrees = abs(Math.toDegrees(atan2((y2 - y1).toDouble(), (x2 - x1).toDouble()))) % 90
        min(degrees, 90 - degrees) < 14
    }

    private fun segment(x1: Float, y1: Float, x2: Float, y2: Float, steps: Int, time: Long): List<Point> =
        (0..steps).map { i -> (i.toFloat() / steps).let { t -> Point(x1 + (x2 - x1) * t, y1 + (y2 - y1) * t, time) } }

    private fun distanceToLine(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        val length = hypot(dx, dy)
        return if (length < 0.001f) hypot(px - x1, py - y1) else abs(dy * px - dx * py + x2 * y1 - y2 * x1) / length
    }
}
