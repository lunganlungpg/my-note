package com.example.math

import android.graphics.PointF
import android.graphics.RectF
import com.example.model.Point
import com.example.model.Stroke
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class EqualsDetectionResult(
    val equalsStrokeIds: Pair<String, String>,
    val equalsBounds: RectF,
    val anchorPoint: PointF,
    val estimatedLineHeight: Float,
)

/**
 * Algorithm A: Resilient Geometric '=' Sign Detector.
 *
 * Uses true stroke orientation angle, chord linearity, inter-bar parallelism, and perpendicular
 * spacing rather than brittle axis-aligned bounding-box ratios. Reliably detects compact (~5dp)
 * and naturally slanted (up to ~38 deg) '=' signs across fast handwriting, calculus, trig, and
 * matrix notations while rejecting crosses (+ / x), loops, arcs, and interfered strokes.
 */
object EqualsSignDetector {

    private const val RECENT_CANDIDATE_WINDOW = 10
    private const val MAX_BAR_SLANT_DEG = 38.0
    private const val MAX_ANGLE_DIFF_DEG = 26.0

    private data class BarMetrics(
        val length: Float,
        val angleRad: Double,
        val angleDeg: Double,
        val cx: Float,
        val cy: Float,
        val width: Float,
        val height: Float,
    )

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

    /**
     * Scans the entire page and returns all valid unsolved '=' pairs in reading order
     * (top-to-bottom, left-to-right). Used by the 1-tap "Solve All =" action.
     */
    fun findAllEquals(
        allStrokes: List<Stroke>,
        density: Float,
        zoom: Float = 1f,
        usedEqualsStrokeIds: Set<String> = emptySet(),
    ): List<EqualsDetectionResult> {
        val inkStrokes = allStrokes.filter { !it.isHighlighter && !it.isSolvedInk }
        if (inkStrokes.size < 2) return emptyList()

        val safeZoom = zoom.coerceIn(0.45f, 3.0f)
        val unitScale = density / safeZoom

        // Pre-filter to strokes that look like straight horizontal/slanted bars for O(K^2) speed
        val barIndices = mutableListOf<Int>()
        for (idx in inkStrokes.indices) {
            val st = inkStrokes[idx]
            if (st.id in usedEqualsStrokeIds) continue
            if (measureBar(st, unitScale, density) != null) {
                barIndices.add(idx)
            }
        }
        if (barIndices.size < 2) return emptyList()

        data class ScoredCandidate(
            val i: Int,
            val j: Int,
            val score: Float,
            val result: EqualsDetectionResult,
        )

        val candidates = mutableListOf<ScoredCandidate>()
        for (a in barIndices.indices) {
            val idx1 = barIndices[a]
            val s1 = inkStrokes[idx1]
            for (b in a + 1 until barIndices.size) {
                val idx2 = barIndices[b]
                val s2 = inkStrokes[idx2]
                val res = detectPair(s1, s2, inkStrokes, density, zoom) ?: continue
                // Prefer temporally adjacent bars (drawn right after each other) & tight geometry
                val indexGap = abs(idx2 - idx1).toFloat()
                val score = indexGap * 12f + abs(s1.bounds.centerX() - s2.bounds.centerX()) * 0.2f
                candidates.add(ScoredCandidate(idx1, idx2, score, res))
            }
        }

        val claimed = HashSet<String>(usedEqualsStrokeIds)
        val chosen = mutableListOf<EqualsDetectionResult>()
        for (cand in candidates.sortedBy { it.score }) {
            val id1 = cand.result.equalsStrokeIds.first
            val id2 = cand.result.equalsStrokeIds.second
            if (id1 in claimed || id2 in claimed) continue
            claimed.add(id1)
            claimed.add(id2)
            chosen.add(cand.result)
        }

        // Return in natural reading order (row bands top-to-bottom, then left-to-right)
        return chosen.sortedWith(
            compareBy<EqualsDetectionResult>(
                { (it.anchorPoint.y / max(it.estimatedLineHeight, 40f)).toInt() },
                { it.anchorPoint.x },
            ),
        )
    }

    fun detectPair(
        s1: Stroke,
        s2: Stroke,
        allInkStrokes: List<Stroke>,
        density: Float,
        zoom: Float = 1f,
    ): EqualsDetectionResult? {
        val safeZoom = zoom.coerceIn(0.45f, 3.0f)
        val unitScale = density / safeZoom
        val anchorOffsetPx = (12f * unitScale).coerceIn(8f * density, 22f * density)

        // 1. Angle- & linearity-aware bar check (tolerates compact & slanted bars up to ~38 deg)
        val b1 = measureBar(s1, unitScale, density) ?: return null
        val b2 = measureBar(s2, unitScale, density) ?: return null

        // 2. Parallelism check: the two bars of '=' must share a similar slope
        if (abs(b1.angleDeg - b2.angleDeg) > MAX_ANGLE_DIFF_DEG) return null

        // 3. Length similarity (measured along true bar length, not axis-aligned width)
        val maxLen = max(b1.length, b2.length)
        val minLen = min(b1.length, b2.length)
        if (minLen / maxLen < 0.30f) return null

        // 4. Perpendicular separation & parallel alignment along the bars' shared axis
        val avgRad = (b1.angleRad + b2.angleRad) * 0.5
        val tx = cos(avgRad).toFloat()
        val ty = sin(avgRad).toFloat()
        val nx = -ty
        val ny = tx

        val dcx = b2.cx - b1.cx
        val dcy = b2.cy - b1.cy
        val perpGap = abs(dcx * nx + dcy * ny)
        val parShift = abs(dcx * tx + dcy * ty)

        val minPerpGap = 2.4f * unitScale
        val maxPerpGap = max(1.90f * maxLen, 36f * unitScale)
        if (perpGap < minPerpGap || perpGap > maxPerpGap) return null

        // Allow slightly staggered slanted bars while ensuring clear horizontal pairing
        val maxParShift = max(0.76f * maxLen, 10f * unitScale)
        if (parShift > maxParShift) return null

        val minW = min(b1.width, b2.width).coerceAtLeast(1f)
        val overlapX = min(s1.bounds.right, s2.bounds.right) - max(s1.bounds.left, s2.bounds.left)
        if (overlapX < 0.12f * minW && parShift > 0.52f * maxLen) return null

        // Reject strokes that cross each other (like 'x' or '+')
        if (strokesIntersect(s1.points, s2.points)) return null

        // 5. Actual Ink Interference Check in the narrow corridor directly between the two bar centers
        val midX = (b1.cx + b2.cx) * 0.5f
        val midY = (b1.cy + b2.cy) * 0.5f
        val corridorHalfW = max(minLen * 0.24f, 2.5f * unitScale)
        val corridorHalfH = max(perpGap * 0.22f, 1.5f * unitScale)
        val gapRect = RectF(
            midX - corridorHalfW,
            midY - corridorHalfH,
            midX + corridorHalfW,
            midY + corridorHalfH,
        )
        val hasInterference = allInkStrokes.any { other ->
            other.id != s1.id &&
                other.id != s2.id &&
                RectF.intersects(other.bounds, gapRect) &&
                strokePassesThroughRect(other, gapRect)
        }
        if (hasInterference) return null

        // 6. Trigger anchor point & zoom-aware lineHeight estimation from left-side equation strokes
        val eqBounds = RectF(
            min(s1.bounds.left, s2.bounds.left),
            min(s1.bounds.top, s2.bounds.top),
            max(s1.bounds.right, s2.bounds.right),
            max(s1.bounds.bottom, s2.bounds.bottom),
        )
        val anchorX = eqBounds.right + anchorOffsetPx
        val anchorY = midY

        val baseLineHeight = max(max(eqBounds.height(), perpGap) * 2.3f, 34f * unitScale)
        val nearbySearchRadiusY = baseLineHeight * 1.45f
        val nearbySearchMaxDistX = max(baseLineHeight * 5.5f, 200f * unitScale)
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

        val minLineH = (26f * unitScale).coerceAtLeast(24f)
        val maxLineH = (128f * unitScale).coerceAtLeast(108f)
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

    private fun measureBar(
        stroke: Stroke,
        unitScale: Float,
        density: Float,
    ): BarMetrics? {
        val pts = stroke.points
        if (pts.size < 2) return null

        val minLenPx = (5.0f * unitScale).coerceIn(4f * density, 12f * density)
        val w = stroke.bounds.width()
        val h = stroke.bounds.height()
        val maxDim = max(w, h)
        if (maxDim < minLenPx) return null

        // Normalize chord direction left -> right so angleDeg is in [-90, 90]
        val first = pts.first()
        val last = pts.last()
        val (sx, sy, ex, ey) = if (last.x >= first.x) {
            floatArrayOf(first.x, first.y, last.x, last.y)
        } else {
            floatArrayOf(last.x, last.y, first.x, first.y)
        }
        val dx = ex - sx
        val dy = ey - sy
        val straightDist = hypot(dx, dy)
        if (straightDist < minLenPx) return null

        // Reject loops/circles/digits ('0', '2', '3', 'c') where endpoints double back
        if (straightDist < maxDim * 0.62f) return null

        // Verify path isn't excessively wiggly/looped compared to straight chord length
        var pathLen = 0f
        for (i in 1 until pts.size) {
            pathLen += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        }
        if (pathLen > straightDist * 1.72f + 6f * unitScale) return null

        // True orientation angle (allows up to ~38 deg natural handwriting slant)
        val angleRad = atan2(dy.toDouble(), dx.toDouble())
        val angleDeg = Math.toDegrees(angleRad)
        if (abs(angleDeg) > MAX_BAR_SLANT_DEG) return null

        // Check max perpendicular deviation from chord to reject sharp arcs / '<' / '>' / '(' / ')'
        val invLen = 1f / straightDist
        val maxAllowedDev = max(straightDist * 0.28f, 4.5f * unitScale)
        val step = max(1, pts.size / 12)
        var idx = 0
        while (idx < pts.size) {
            val px = pts[idx].x - sx
            val py = pts[idx].y - sy
            val perpDist = abs(px * dy - py * dx) * invLen
            if (perpDist > maxAllowedDev) return null
            idx += step
        }

        return BarMetrics(
            length = straightDist,
            angleRad = angleRad,
            angleDeg = angleDeg,
            cx = (sx + ex) * 0.5f,
            cy = (sy + ey) * 0.5f,
            width = w,
            height = max(h, 1f),
        )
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
