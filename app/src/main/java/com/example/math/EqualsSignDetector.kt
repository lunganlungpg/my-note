package com.example.math

import android.graphics.PointF
import android.graphics.RectF
import com.example.model.Point
import com.example.model.Stroke
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class EqualsDetectionResult(
    val equalsStrokeIds: Pair<String, String>,
    val equalsBounds: RectF,
    val anchorPoint: PointF,
    val estimatedLineHeight: Float,
    val isVerticalOrientation: Boolean = false,
)

/**
 * Finds equals signs from the shape of the strokes: two fairly straight bars, roughly parallel, of similar length
 * and close together. Works for slanted writing (up to about 38 degrees) and for writing turned 90 degrees, and
 * tells "=" apart from "x", "+", loops and the number 11.
 */
object EqualsSignDetector {

    private const val RECENT_CANDIDATE_WINDOW = 10
    private const val MAX_BAR_SLANT_DEG = 38.0
    private const val MIN_VERTICAL_BAR_ANGLE_DEG = 56.0
    private const val MAX_ANGLE_DIFF_DEG = 26.0

    private data class BarMetrics(
        val length: Float,
        val angleRad: Double,
        val angleDeg: Double,
        val tx: Float,
        val ty: Float,
        val cx: Float,
        val cy: Float,
        val width: Float,
        val height: Float,
        val isVertical: Boolean,
    )

    fun areVerticalBars(
        s1: Stroke,
        s2: Stroke,
        density: Float = 2f,
        zoom: Float = 1f,
    ): Boolean {
        val safeZoom = zoom.coerceIn(0.35f, 6.0f)
        val unitScale = density / safeZoom
        val b1 = measureBar(s1, unitScale, density) ?: return false
        val b2 = measureBar(s2, unitScale, density) ?: return false
        return b1.isVertical && b2.isVertical
    }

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
                isAsked = false,
            )
            if (result != null && !isUnderline(result, inkStrokes, usedEqualsStrokeIds)) return result
        }
        return null
    }

    /** Two lines under something that already has an equals sign underline it; they don't ask for another answer. */
    private fun isUnderline(found: EqualsDetectionResult, ink: List<Stroke>, used: Set<String>): Boolean {
        if (found.isVerticalOrientation || used.isEmpty()) return false
        val bars = found.equalsBounds
        val line = found.estimatedLineHeight
        val isRowBeside = ink.any {
            it.id != found.equalsStrokeIds.first && it.id != found.equalsStrokeIds.second &&
                it.bounds.right < bars.left + 0.2f * line && it.bounds.right > bars.left - 2.5f * line && abs(it.bounds.centerY() - bars.centerY()) < 0.5f * line
        }
        if (isRowBeside) return false
        val above = ink.filter { it.bounds.bottom <= bars.top + 0.2f * line && it.bounds.right > bars.left && it.bounds.left < bars.right }
        val nearest = above.maxByOrNull { it.bounds.bottom } ?: return false
        if (bars.top - nearest.bounds.bottom > 1.5f * line) return false
        return ink.any { it.id in used && abs(it.bounds.centerY() - nearest.bounds.centerY()) < 0.9f * line }
    }

    /**
     * Is this pair still an equals sign, now that more has been written? A slash turns it into "≠", and a stem into
     * the letter F or E.
     */
    fun isStillEquals(strokeIds: Pair<String, String>, allStrokes: List<Stroke>, density: Float, zoom: Float = 1f): Boolean {
        val ink = allStrokes.filter { !it.isHighlighter && !it.isSolvedInk }
        val first = ink.firstOrNull { it.id == strokeIds.first } ?: return false
        val second = ink.firstOrNull { it.id == strokeIds.second } ?: return false
        return detectPair(first, second, ink, density, zoom) != null
    }

    /**
     * Every unsolved equals sign on the page in reading order. Used by "Solve page".
     */
    fun findAllEquals(
        allStrokes: List<Stroke>,
        density: Float,
        zoom: Float = 1f,
        usedEqualsStrokeIds: Set<String> = emptySet(),
    ): List<EqualsDetectionResult> {
        val inkStrokes = allStrokes.filter { !it.isHighlighter && !it.isSolvedInk }
        if (inkStrokes.size < 2) return emptyList()

        val safeZoom = zoom.coerceIn(0.35f, 6.0f)
        val unitScale = density / safeZoom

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
                // Prefer horizontal '=' pairs ahead of vertical '||' pairs and temporally adjacent strokes
                val indexGap = abs(idx2 - idx1).toFloat()
                val orientPenalty = if (res.isVerticalOrientation) 60f else 0f
                val geomSpread = if (res.isVerticalOrientation) {
                    abs(s1.bounds.centerY() - s2.bounds.centerY()) * 0.2f
                } else {
                    abs(s1.bounds.centerX() - s2.bounds.centerX()) * 0.2f
                }
                val score = orientPenalty + indexGap * 12f + geomSpread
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
        /** True when the user asked to solve the page, so an unusual sign gets the benefit of the doubt. */
        isAsked: Boolean = true,
    ): EqualsDetectionResult? {
        val safeZoom = zoom.coerceIn(0.35f, 6.0f)
        val unitScale = density / safeZoom
        val anchorOffsetPx = (12f * unitScale).coerceIn(2.5f * density, 22f * density)

        // 1. Angle- & linearity-aware bar check (horizontal <= 38 deg OR vertical >= 56 deg)
        val b1 = measureBar(s1, unitScale, density) ?: return null
        val b2 = measureBar(s2, unitScale, density) ?: return null
        if (b1.isVertical != b2.isVertical) return null

        // 2. Orientation-wraparound-safe parallelism check via unit vector dot product
        val dot = (b1.tx * b2.tx + b1.ty * b2.ty).coerceIn(-1f, 1f)
        val acuteDiffDeg = Math.toDegrees(acos(abs(dot).toDouble()))
        if (acuteDiffDeg > MAX_ANGLE_DIFF_DEG) return null

        // 3. Length similarity (measured along true bar length)
        val maxLen = max(b1.length, b2.length)
        val minLen = min(b1.length, b2.length)
        if (minLen / maxLen < 0.30f) return null

        // 4. Shared bar tangent (polarity-aligned) and perpendicular normal
        val polarity = if (dot >= 0f) 1f else -1f
        val sumTx = b1.tx + polarity * b2.tx
        val sumTy = b1.ty + polarity * b2.ty
        val normLen = hypot(sumTx, sumTy).coerceAtLeast(0.001f)
        val tx = sumTx / normLen
        val ty = sumTy / normLen
        val nx = -ty
        val ny = tx

        val dcx = b2.cx - b1.cx
        val dcy = b2.cy - b1.cy
        val perpGap = abs(dcx * nx + dcy * ny)
        val parShift = abs(dcx * tx + dcy * ty)

        val minPerpGap = 2.4f * unitScale
        val maxPerpGap = max(1.25f * maxLen, 20f * unitScale)
        if (perpGap < minPerpGap || perpGap > maxPerpGap) return null

        val maxParShift = max(0.76f * maxLen, 10f * unitScale)
        if (parShift > maxParShift) return null

        if (b1.isVertical) {
            val minH = b1.height.coerceAtMost(b2.height).coerceAtLeast(1f)
            val overlapY = min(s1.bounds.bottom, s2.bounds.bottom) - max(s1.bounds.top, s2.bounds.top)
            if (overlapY < 0.12f * minH && parShift > 0.52f * maxLen) return null
        } else {
            val minW = min(b1.width, b2.width).coerceAtLeast(1f)
            val overlapX = min(s1.bounds.right, s2.bounds.right) - max(s1.bounds.left, s2.bounds.left)
            if (overlapX < 0.12f * minW && parShift > 0.52f * maxLen) return null
        }

        // Reject strokes that cross each other (like 'x' or '+')
        if (strokesIntersect(s1.points, s2.points)) return null

        // The bar of a '+' or a '≠' has another stroke through its middle; an equals sign never does
        val isCrossed = allInkStrokes.any { other ->
            other.id != s1.id && other.id != s2.id && (crossesMiddle(other, s1, b1) || crossesMiddle(other, s2, b2))
        }
        if (isCrossed) return null
        if (!b1.isVertical && allInkStrokes.any { it.id != s1.id && it.id != s2.id && isStemOf(it, b1, b2, unitScale, density) }) return null

        // 5. Actual Ink Interference Check in the narrow corridor directly between the two bar centers
        val midX = (b1.cx + b2.cx) * 0.5f
        val midY = (b1.cy + b2.cy) * 0.5f
        val parHalf = max(minLen * 0.24f, 2.5f * unitScale)
        val perpHalf = max(perpGap * 0.22f, 1.5f * unitScale)
        val gapRect = if (b1.isVertical) {
            RectF(midX - perpHalf, midY - parHalf, midX + perpHalf, midY + parHalf)
        } else {
            RectF(midX - parHalf, midY - perpHalf, midX + parHalf, midY + perpHalf)
        }
        val hasInterference = allInkStrokes.any { other ->
            other.id != s1.id &&
                other.id != s2.id &&
                RectF.intersects(other.bounds, gapRect) &&
                strokePassesThroughRect(other, gapRect)
        }
        if (hasInterference) return null

        val eqBounds = RectF(
            min(s1.bounds.left, s2.bounds.left),
            min(s1.bounds.top, s2.bounds.top),
            max(s1.bounds.right, s2.bounds.right),
            max(s1.bounds.bottom, s2.bounds.bottom),
        )

        val baseLineHeight = if (b1.isVertical) {
            max(maxLen * 1.15f, 34f * unitScale)
        } else {
            max(max(eqBounds.height(), perpGap) * 2.3f, 34f * unitScale)
        }

        // 6. Two upright bars are nearly always digits: 11, 12, 1 + 1. They are an equals sign only in writing that
        //    runs down the page, below a narrow column such as 2, +, 3.
        if (b1.isVertical) {
            if (minLen < 0.7f * maxLen || perpGap > 0.65f * maxLen || parShift > 0.3f * maxLen) return null
            val others = allInkStrokes.filter { it.id != s1.id && it.id != s2.id }
            val rowReach = max(baseLineHeight * 2.4f, 52f * unitScale)
            val isInRow = others.any {
                abs(it.bounds.centerY() - midY) <= max(maxLen * 0.95f, 22f * unitScale) &&
                    it.bounds.left <= eqBounds.right + rowReach && it.bounds.right >= eqBounds.left - rowReach
            }
            if (isInRow) return null

            val reach = baseLineHeight * 1.3f
            val column = others.filter {
                it.bounds.bottom <= eqBounds.top + 8f * unitScale && it.bounds.bottom >= eqBounds.top - baseLineHeight * 7f &&
                    it.bounds.right >= eqBounds.centerX() - reach && it.bounds.left <= eqBounds.centerX() + reach
            }
            val nearest = column.maxByOrNull { it.bounds.bottom } ?: return null
            if (eqBounds.top - nearest.bounds.bottom > baseLineHeight * 1.6f) return null
            val rowAbove = others.filter { abs(it.bounds.centerY() - nearest.bounds.centerY()) <= baseLineHeight * 0.7f }
            val rowWidth = rowAbove.maxOf { it.bounds.right } - rowAbove.minOf { it.bounds.left }
            if (rowWidth > baseLineHeight * 2f) return null
            val columnHeight = nearest.bounds.bottom - column.minOf { it.bounds.top }
            if (columnHeight < baseLineHeight * 1.5f) return null
            // A list of numbers looks the same, apart from the sign between them
            val hasSign = column.indices.any { i -> (i + 1 until column.size).any { j -> strokesIntersect(column[i].points, column[j].points) } }
            if (!isAsked && !hasSign) return null
        }

        // 7. Trigger anchor point & zoom-aware lineHeight estimation (horizontal left OR vertical above)
        val anchorX = if (b1.isVertical) eqBounds.left else eqBounds.right + anchorOffsetPx
        val anchorY = if (b1.isVertical) eqBounds.bottom + anchorOffsetPx * 1.6f else midY

        val nearbySearchRadiusY = baseLineHeight * 1.45f
        val nearbySearchMaxDistX = max(baseLineHeight * 5.5f, 200f * unitScale)
        val horizontalNearbyHeights = if (b1.isVertical) {
            emptyList()
        } else {
            allInkStrokes
                .filter { stroke ->
                    stroke.id != s1.id &&
                        stroke.id != s2.id &&
                        stroke.bounds.right < eqBounds.left + 12f * unitScale &&
                        stroke.bounds.right >= eqBounds.left - nearbySearchMaxDistX &&
                        abs(stroke.bounds.centerY() - midY) <= nearbySearchRadiusY
                }
                .map { it.bounds.height() }
                .filter { it >= 10f * unitScale }
        }

        // Is there writing on the same line, or is this the end of a column sum?
        val isBeside = !b1.isVertical && allInkStrokes.any { other ->
            val h = other.bounds.height()
            other.id != s1.id && other.id != s2.id && other.bounds.right < eqBounds.left + 12f * unitScale &&
                other.bounds.right >= eqBounds.left - nearbySearchMaxDistX && midY > other.bounds.top - 0.3f * h && midY < other.bounds.bottom + 0.3f * h
        }
        val nearbyHeights = if (horizontalNearbyHeights.isNotEmpty()) {
            horizontalNearbyHeights
        } else {
            val colMarginX = max(baseLineHeight * 1.8f, eqBounds.width() * 0.5f)
            allInkStrokes
                .filter { stroke ->
                    stroke.id != s1.id &&
                        stroke.id != s2.id &&
                        stroke.bounds.bottom <= eqBounds.top + 10f * unitScale &&
                        stroke.bounds.bottom >= eqBounds.top - baseLineHeight * 4.2f &&
                        stroke.bounds.right >= eqBounds.left - colMarginX &&
                        stroke.bounds.left <= eqBounds.right + colMarginX
                }
                .map { it.bounds.height() }
                .filter { it >= 10f * unitScale }
        }

        val minLineH = 26f * unitScale
        val maxLineH = (128f * unitScale).coerceAtLeast(108f)
        val estimatedLineHeight = if (nearbyHeights.isNotEmpty()) {
            val medianish = nearbyHeights.sorted()[nearbyHeights.size / 2]
            // Lines of a table, a box or a drawing are far apart or long compared with the writing around them
            if (!b1.isVertical && (perpGap > medianish * (if (isBeside) 1.1f else 0.75f) || (isBeside && maxLen > medianish * 4f))) return null
            (medianish * 1.15f).coerceIn(minLineH, maxLineH)
        } else {
            baseLineHeight.coerceIn(minLineH, maxLineH)
        }

        return EqualsDetectionResult(
            equalsStrokeIds = s1.id to s2.id,
            equalsBounds = eqBounds,
            anchorPoint = PointF(anchorX, anchorY),
            estimatedLineHeight = estimatedLineHeight,
            isVerticalOrientation = b1.isVertical,
        )
    }

    /**
     * Scans a subset of strokes (e.g., Lasso selection) to find the bottom/right-most valid '=' pair.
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
                    val beatsBest = best == null ||
                        (!candidate.isVerticalOrientation && best.isVerticalOrientation) ||
                        (candidate.equalsBounds.right > best.equalsBounds.right &&
                            candidate.equalsBounds.bottom >= best.equalsBounds.top) ||
                        (candidate.isVerticalOrientation && candidate.equalsBounds.bottom > best.equalsBounds.bottom)
                    if (beatsBest) {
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

        val minLenPx = (5.0f * unitScale).coerceIn(1.1f * density, 12f * density)
        val w = stroke.bounds.width()
        val h = stroke.bounds.height()
        val maxDim = max(w, h)
        if (maxDim < minLenPx) return null

        // Normalize chord direction left -> right (and top -> bottom if dx == 0) so angleDeg in [-90, 90]
        val first = pts.first()
        val last = pts.last()
        val (sx, sy, ex, ey) = if (last.x > first.x || (last.x == first.x && last.y >= first.y)) {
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

        // Support both horizontal bars (|angle| <= 38 deg) AND near-vertical bars (|angle| >= 56 deg)
        val angleRad = atan2(dy.toDouble(), dx.toDouble())
        val angleDeg = Math.toDegrees(angleRad)
        val isVertical = when {
            abs(angleDeg) <= MAX_BAR_SLANT_DEG -> false
            abs(angleDeg) >= MIN_VERTICAL_BAR_ANGLE_DEG -> true
            else -> return null
        }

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
            tx = dx * invLen,
            ty = dy * invLen,
            cx = (sx + ex) * 0.5f,
            cy = (sy + ey) * 0.5f,
            width = w,
            height = max(h, 1f),
            isVertical = isVertical,
        )
    }

    /** The upright stroke of F, E or a bracket, which holds the two bars together at one end. */
    private fun isStemOf(other: Stroke, b1: BarMetrics, b2: BarMetrics, unitScale: Float, density: Float): Boolean {
        val stem = measureBar(other, unitScale, density) ?: return false
        if (!stem.isVertical) return false
        val (upper, lower) = if (b1.cy <= b2.cy) b1 to b2 else b2 to b1
        val near = 0.14f * min(b1.length, b2.length) + 2f * unitScale
        // In a quick F the bars often begin a little before the stem, so it may meet them anywhere in their first part
        fun meets(side: Float): Boolean = listOf(upper, lower).all { bar ->
            val x = stem.cx + (bar.cy - stem.cy) * stem.tx / stem.ty.let { if (abs(it) < 0.01f) 0.01f else it }
            val y = bar.cy + (x - bar.cx) * bar.ty / bar.tx.let { if (abs(it) < 0.01f) 0.01f else it }
            (x - bar.cx) * side in 0.1f * bar.length..0.5f * bar.length + near && y >= other.bounds.top - near && y <= other.bounds.bottom + near
        }
        if (!meets(-1f) && !meets(1f)) return false
        // A "1" right before "=" stands beside the middle of the sign; a stem starts or ends at one of its bars
        val slack = 0.2f * stem.length
        return abs(upper.cy - other.bounds.top) <= slack || abs(lower.cy - other.bounds.bottom) <= slack
    }

    private fun crossesMiddle(other: Stroke, bar: Stroke, metrics: BarMetrics): Boolean {
        val b = other.bounds
        if (b.right < bar.bounds.left || b.left > bar.bounds.right || b.bottom < bar.bounds.top - 1f || b.top > bar.bounds.bottom + 1f) return false
        val reach = metrics.length * 0.34f
        val x1 = metrics.cx - metrics.tx * reach
        val y1 = metrics.cy - metrics.ty * reach
        val x2 = metrics.cx + metrics.tx * reach
        val y2 = metrics.cy + metrics.ty * reach
        val points = other.points
        return (1 until points.size).any { i ->
            segmentsCross(x1, y1, x2, y2, points[i - 1].x, points[i - 1].y, points[i].x, points[i].y)
        }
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
