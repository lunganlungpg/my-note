package com.example.math

import com.example.model.Point
import com.example.model.computeBounds
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Hold-to-Snap Geometric Shape Recognizer (inspired by Goodnotes 6, Notability, and Apple Notes).
 *
 * When the user holds their stylus/finger still briefly (~420ms) at the end of a pen stroke,
 * snaps wobbly lines into razor-sharp straight lines (with 0°/90° axis lock), closed loops into
 * crisp ellipses/circles, or four-cornered loops into clean rectangles — while intentionally
 * ignoring short strokes so '=' sign doodling is never altered.
 */
object ShapeSnapper {

    enum class SnapKind { LINE, CIRCLE, RECTANGLE }

    data class SnapResult(
        val kind: SnapKind,
        val snappedPoints: List<Point>,
    )

    fun trySnap(
        points: List<Point>,
        density: Float,
        zoom: Float = 1f,
    ): SnapResult? {
        if (points.size < 6) return null
        val safeZoom = zoom.coerceIn(0.45f, 3.0f)
        val unitScale = density / safeZoom
        val bounds = computeBounds(points)
        val maxSpan = max(bounds.width(), bounds.height())

        // Never snap small strokes (protects '=' bars, minus signs, short letters)
        if (maxSpan < 44f * unitScale) return null

        val first = points.first()
        val last = points.last()
        val now = last.timestamp
        val straightDist = hypot(last.x - first.x, last.y - first.y)

        var pathLen = 0f
        for (i in 1 until points.size) {
            pathLen += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
        }
        if (pathLen < 44f * unitScale) return null

        // 1. Straight Line Check (end-to-end distance closely matches total path length)
        if (straightDist >= 44f * unitScale && pathLen <= straightDist * 1.18f) {
            var maxDev = 0f
            for (p in points) {
                val dev = distanceToLine(p.x, p.y, first.x, first.y, last.x, last.y)
                if (dev > maxDev) maxDev = dev
            }
            if (maxDev <= max(14f * unitScale, straightDist * 0.11f)) {
                var endX = last.x
                var endY = last.y
                val angleDeg = Math.toDegrees(atan2((endY - first.y).toDouble(), (endX - first.x).toDouble()))
                val absAngle = abs(angleDeg)
                // Gentle magnetic lock to exact horizontal (0° / 180°) or vertical (90°) within 7°
                if (absAngle <= 7.0 || abs(absAngle - 180.0) <= 7.0) {
                    endY = first.y
                } else if (abs(absAngle - 90.0) <= 7.0) {
                    endX = first.x
                }
                val snapped = interpolateSegment(first.x, first.y, endX, endY, 16, now)
                return SnapResult(SnapKind.LINE, snapped)
            }
        }

        // 2. Closed Shape Check (Circle/Oval or Rectangle)
        val closureDist = straightDist
        val isClosed = closureDist <= max(28f * unitScale, maxSpan * 0.34f)
        if (isClosed && bounds.width() >= 28f * unitScale && bounds.height() >= 28f * unitScale) {
            val cx = bounds.centerX()
            val cy = bounds.centerY()
            val rx = bounds.width() * 0.5f
            val ry = bounds.height() * 0.5f

            // Measure normalized radial fit to ellipse vs. fit to axis-aligned rectangle perimeter
            var ellipseErrSum = 0f
            var rectErrSum = 0f
            for (p in points) {
                val nx = (p.x - cx) / max(rx, 1f)
                val ny = (p.y - cy) / max(ry, 1f)
                ellipseErrSum += abs(hypot(nx, ny) - 1f)

                val dxEdge = minOf(abs(p.x - bounds.left), abs(p.x - bounds.right))
                val dyEdge = minOf(abs(p.y - bounds.top), abs(p.y - bounds.bottom))
                rectErrSum += minOf(dxEdge, dyEdge) / max(maxSpan, 1f)
            }
            val avgEllipseErr = ellipseErrSum / points.size
            val avgRectErr = rectErrSum / points.size

            if (avgEllipseErr <= 0.22f && avgEllipseErr <= avgRectErr * 1.35f) {
                // Snap near-circular loops to a perfect circle
                val aspect = rx / max(ry, 1f)
                val finalRx = if (aspect in 0.82f..1.22f) (rx + ry) * 0.5f else rx
                val finalRy = if (aspect in 0.82f..1.22f) (rx + ry) * 0.5f else ry
                val steps = 48
                val circlePts = ArrayList<Point>(steps + 1)
                for (i in 0..steps) {
                    val theta = (2.0 * PI * i / steps)
                    circlePts.add(
                        Point(
                            x = cx + (finalRx * cos(theta)).toFloat(),
                            y = cy + (finalRy * sin(theta)).toFloat(),
                            timestamp = now,
                        ),
                    )
                }
                return SnapResult(SnapKind.CIRCLE, circlePts)
            }

            if (avgRectErr <= 0.14f) {
                val rectPts = ArrayList<Point>(41)
                rectPts.addAll(interpolateSegment(bounds.left, bounds.top, bounds.right, bounds.top, 10, now))
                rectPts.addAll(interpolateSegment(bounds.right, bounds.top, bounds.right, bounds.bottom, 10, now).drop(1))
                rectPts.addAll(interpolateSegment(bounds.right, bounds.bottom, bounds.left, bounds.bottom, 10, now).drop(1))
                rectPts.addAll(interpolateSegment(bounds.left, bounds.bottom, bounds.left, bounds.top, 10, now).drop(1))
                return SnapResult(SnapKind.RECTANGLE, rectPts)
            }
        }

        return null
    }

    private fun interpolateSegment(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        steps: Int,
        timestamp: Long,
    ): List<Point> {
        val out = ArrayList<Point>(steps + 1)
        for (i in 0..steps) {
            val t = i.toFloat() / steps.toFloat()
            out.add(Point(x1 + (x2 - x1) * t, y1 + (y2 - y1) * t, timestamp))
        }
        return out
    }

    private fun distanceToLine(
        px: Float,
        py: Float,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
    ): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        val len = hypot(dx, dy)
        if (len < 0.001f) return hypot(px - x1, py - y1)
        return abs(dy * px - dx * py + x2 * y1 - y2 * x1) / len
    }
}
