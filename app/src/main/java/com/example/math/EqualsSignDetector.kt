package com.example.math

import android.graphics.PointF
import android.graphics.RectF
import com.example.model.Point
import com.example.model.Stroke
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class EqualsDetectionResult(
    val equalsStrokeIds: Pair<String, String>,
    val equalsBounds: RectF,
    val anchorPoint: PointF,
    val estimatedLineHeight: Float,
)

/**
 * Algorithm A: Resilient Geometric '=' Sign Detector.
 *
 * Runs immediately on ACTION_UP using the latest ink stroke paired against the last few recent
 * non-highlighter strokes. Tolerates natural slant, varying bar lengths, fast flicks, and any
 * canvas zoom level (0.5x to 3.0x), while rejecting crosses (+ / x), loops, and strokes with
 * unrelated ink cutting directly between the two bars.
 */
object EqualsSignDetector {

    private const val RECENT_CANDIDATE_WINDOW = 6

    fun detect(
        allStrokes: List<Stroke>,
        density: Float,
        zoom: Float = 1f,
        usedEqualsStrokeIds: Set<String> = emptySet(),
    ): EqualsDetectionResult? {
        val inkStrokes = allStrokes.filter { !it.isHighlighter && !it.isSolvedInk }
        if (inkStrokes.size < 2) return null

        val latest = inkStrokes.last()
        if (latest.id in usedEqualsStrokeIds) return null

        // Check most recent preceding strokes first (index size-2 down to size-1-window)
        // so an accidental tiny dot or finishing a nearby letter doesn't break '=' detection.
        val startIdx = (inkStrokes.size - 2).coerceAtLeast(0)
        val minIdx = (inkStrokes.size - 1 - RECENT_CANDIDATE_WINDOW).coerceAtLeast(0)

        for (i in startIdx downTo minIdx) {
            val candidatePartner = inkStrokes[i]
            if (candidatePartner.id in usedEqualsStrokeIds) continue
            val result = detectPair(
                s1 = candidatePartner,
                s2 = latest,
                allInkStrokes = inkStrokes,
                density = density,
                zoom = zoom,
            )
            if (result != null) return result
        }
        return null
    }

    fun detectPair(
        s1: Stroke,
        s2: Stroke,
        allInkStrokes: List<Stroke>,
        density: Float,
        zoom: Float = 1f,
    ): EqualsDetectionResult? {
        val safeZoom = zoom.coerceIn(0.45f, 3.0f)
        // Apparent screen scale converted into canvas coordinate units
        val unitScale = density / safeZoom
        val minWidthPx = (8.5f * unitScale).coerceIn(6f * density, 16f * density)
        val anchorOffsetPx = (12f * unitScale).coerceIn(8f * density, 22f * density)

        val w1 = s1.bounds.width()
        val h1 = max(s1.bounds.height(), 1f)
        val w2 = s2.bounds.width()
        val h2 = max(s2.bounds.height(), 1f)

        // 1. Horizontal Bar Check (supports slight natural handwriting slant & slight end hooks,
        //    while rejecting vertical strokes, circles, loops, and stray dots)
        if (w1 < minWidthPx || w2 < minWidthPx) return null
        if (!isHorizontalBar(s1, w1, h1, unitScale)) return null
        if (!isHorizontalBar(s2, w2, h2, unitScale)) return null

        // 2. Length Similarity & Horizontal Overlap
        val maxW = max(w1, w2)
        val minW = min(w1, w2)
        if (minW / maxW < 0.36f) return null

        val overlapLeft = max(s1.bounds.left, s2.bounds.left)
        val overlapRight = min(s1.bounds.right, s2.bounds.right)
        val overlapX = overlapRight - overlapLeft
        val centerDiffX = abs(s1.bounds.centerX() - s2.bounds.centerX())
        if (overlapX < 0.28f * minW || centerDiffX > 0.68f * maxW) return null

        // 3. Parallel Vertical Stacking (using center-Y separation so slightly slanted parallel
        //    bars aren't rejected by overlapping axis-aligned bounding boxes)
        val (top, bottom) = if (s1.bounds.centerY() <= s2.bounds.centerY()) s1 to s2 else s2 to s1
        val centerGapY = bottom.bounds.centerY() - top.bounds.centerY()
        val minCenterGap = max(3.5f * unitScale, min(h1, h2) * 0.45f)
        val maxCenterGap = max(1.85f * maxW, 34f * unitScale)
        if (centerGapY < minCenterGap || centerGapY > maxCenterGap) return null

        // Reject strokes that cross each other (like 'x' or '+')
        if (strokesIntersect(top.points, bottom.points)) return null

        // 4. Actual Ink Interference Check (test whether another stroke's ink points or segments
        //    pass directly through the narrow corridor between the two bars — NOT coarse bounds,
        //    so tall nearby brackets or radicals don't cause false rejections)
        val gapLeft = min(top.bounds.left, bottom.bounds.left) + maxW * 0.14f
        val gapRight = max(top.bounds.right, bottom.bounds.right) - maxW * 0.14f
        val gapTop = top.bounds.centerY() + centerGapY * 0.22f
        val gapBottom = bottom.bounds.centerY() - centerGapY * 0.22f

        if (gapRight > gapLeft && gapBottom > gapTop) {
            val gapRect = RectF(gapLeft, gapTop, gapRight, gapBottom)
            val hasInterference = allInkStrokes.any { other ->
                other.id != s1.id &&
                    other.id != s2.id &&
                    RectF.intersects(other.bounds, gapRect) &&
                    strokePassesThroughRect(other, gapRect)
            }
            if (hasInterference) return null
        }

        // 5. Trigger anchor point & zoom-aware lineHeight estimation from left-side equation strokes
        val eqBounds = RectF(
            min(s1.bounds.left, s2.bounds.left),
            min(s1.bounds.top, s2.bounds.top),
            max(s1.bounds.right, s2.bounds.right),
            max(s1.bounds.bottom, s2.bounds.bottom),
        )
        val anchorX = eqBounds.right + anchorOffsetPx
        val anchorY = (s1.bounds.centerY() + s2.bounds.centerY()) / 2f

        val baseLineHeight = max(eqBounds.height() * 2.2f, 36f * unitScale)
        val nearbySearchRadiusY = baseLineHeight * 1.5f
        val nearbySearchMaxDistX = max(baseLineHeight * 6f, 220f * unitScale)
        val nearbyHeights = allInkStrokes
            .filter { stroke ->
                stroke.id != s1.id &&
                    stroke.id != s2.id &&
                    stroke.bounds.right < eqBounds.left + 12f * unitScale &&
                    stroke.bounds.right >= eqBounds.left - nearbySearchMaxDistX &&
                    abs(stroke.bounds.centerY() - anchorY) <= nearbySearchRadiusY
            }
            .map { it.bounds.height() }
            .filter { it >= 10f * unitScale }

        val minLineH = (28f * unitScale).coerceAtLeast(24f)
        val maxLineH = (135f * unitScale).coerceAtLeast(110f)
        val estimatedLineHeight = if (nearbyHeights.isNotEmpty()) {
            val medianish = nearbyHeights.sorted()[nearbyHeights.size / 2]
            (medianish * 1.15f).coerceIn(minLineH, maxLineH)
        } else {
            baseLineHeight.coerceIn(minLineH, maxLineH)
        }

        return EqualsDetectionResult(
            equalsStrokeIds = s1.id to s2.id,
            equalsBounds = eqBounds,
            anchorPoint = PointF(anchorX, anchorY),
            estimatedLineHeight = estimatedLineHeight,
        )
    }

    /**
     * Scans a subset of strokes (e.g., Lasso selection) to find the right-most valid '=' pair.
     */
    fun findEqualsInSubset(
        subset: List<Stroke>,
        allStrokes: List<Stroke>,
        density: Float,
        zoom: Float = 1f,
    ): EqualsDetectionResult? {
        val inkSubset = subset.filter { !it.isHighlighter && !it.isSolvedInk }
        if (inkSubset.size < 2) return null
        val allInk = allStrokes.filter { !it.isHighlighter && !it.isSolvedInk }

        var best: EqualsDetectionResult? = null
        for (i in inkSubset.indices) {
            for (j in i + 1 until inkSubset.size) {
                val candidate = detectPair(inkSubset[i], inkSubset[j], allInk, density, zoom)
                if (candidate != null) {
                    if (best == null || candidate.equalsBounds.right > best.equalsBounds.right) {
                        best = candidate
                    }
                }
            }
        }
        return best
    }

    private fun isHorizontalBar(
        stroke: Stroke,
        w: Float,
        h: Float,
        unitScale: Float,
    ): Boolean {
        val pts = stroke.points
        if (pts.size < 2) return false

        val dx = abs(pts.last().x - pts.first().x)
        val dy = abs(pts.last().y - pts.first().y)
        val straightDist = hypot(dx, dy)
        if (straightDist < w * 0.62f) {
            // Stroke doubled back on itself (e.g. loop '0', 'c', '2', '3') — not a bar
            return false
        }

        // Verify stroke path isn't excessively curvy/looped compared to end-to-end length
        var pathLen = 0f
        for (i in 1 until pts.size) {
            pathLen += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        }
        if (pathLen > straightDist * 1.65f + 6f * unitScale) return false

        // Allow up to ~32° natural slant when clearly linear, or classic wide aspect ratio
        val aspectOk = w >= 1.40f * h
        val slantLinearOk = w >= 1.18f * h && dx >= 1.35f * max(dy, 1f)
        return aspectOk || slantLinearOk
    }

    private fun strokePassesThroughRect(stroke: Stroke, rect: RectF): Boolean {
        val pts = stroke.points
        if (pts.isEmpty()) return false
        for (p in pts) {
            if (rect.contains(p.x, p.y)) return true
        }
        for (i in 1 until pts.size) {
            val midX = (pts[i - 1].x + pts[i].x) * 0.5f
            val midY = (pts[i - 1].y + pts[i].y) * 0.5f
            if (rect.contains(midX, midY)) return true
        }
        return false
    }

    private fun strokesIntersect(a: List<Point>, b: List<Point>): Boolean {
        if (a.size < 2 || b.size < 2) return false
        // Sample at most ~16 segments per bar for O(1) speed
        val stepA = max(1, a.size / 16)
        val stepB = max(1, b.size / 16)
        var i = 0
        while (i < a.size - 1) {
            val nextI = min(i + stepA, a.size - 1)
            val ax1 = a[i].x
            val ay1 = a[i].y
            val ax2 = a[nextI].x
            val ay2 = a[nextI].y
            var j = 0
            while (j < b.size - 1) {
                val nextJ = min(j + stepB, b.size - 1)
                if (segmentsCross(ax1, ay1, ax2, ay2, b[j].x, b[j].y, b[nextJ].x, b[nextJ].y)) {
                    return true
                }
                j = nextJ
            }
            i = nextI
        }
        return false
    }

    private fun segmentsCross(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        x3: Float,
        y3: Float,
        x4: Float,
        y4: Float,
    ): Boolean {
        fun ccw(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): Float {
            return (cy - ay) * (bx - ax) - (by - ay) * (cx - ax)
        }
        val d1 = ccw(x1, y1, x2, y2, x3, y3)
        val d2 = ccw(x1, y1, x2, y2, x4, y4)
        val d3 = ccw(x3, y3, x4, y4, x1, y1)
        val d4 = ccw(x3, y3, x4, y4, x2, y2)
        return ((d1 > 0f && d2 < 0f) || (d1 < 0f && d2 > 0f)) &&
            ((d3 > 0f && d4 < 0f) || (d3 < 0f && d4 > 0f))
    }
}
