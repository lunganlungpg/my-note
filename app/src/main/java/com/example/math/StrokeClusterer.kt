package com.example.math

import android.graphics.PointF
import android.graphics.RectF
import com.example.model.MathRegion
import com.example.model.SolveState
import com.example.model.Stroke
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class ClusterResult(
    val clusterBounds: RectF,
    val equalsBounds: RectF,
    val clusteredStrokeIds: Set<String>,
    val strokeHash: String,
    val hasRightHandSide: Boolean,
    val anchorPoint: PointF,
)

/**
 * Algorithm C (Part 1): Smart Spatial Clustering (both LHS and RHS of '=') + Algorithm B
 * Deduplication Hashing plus stroke-erase and freeform lasso geometric hit testing.
 *
 * Uses connected horizontal-gap expansion from '=' leftward and rightward so multi-column
 * notes on tablets stay cleanly separated, and hashes a bounded context window so long
 * multi-day pages stay fast and consistent.
 */
object StrokeClusterer {

    fun clusterEquation(
        equalsStrokeIds: Pair<String, String>,
        lineHeight: Float,
        allStrokes: List<Stroke>,
        acceptedRegions: List<MathRegion> = emptyList(),
        density: Float = 2f,
    ): ClusterResult {
        val inkStrokes = allStrokes.filter { !it.isHighlighter }
        val s1 = inkStrokes.firstOrNull { it.id == equalsStrokeIds.first }
        val s2 = inkStrokes.firstOrNull { it.id == equalsStrokeIds.second }
        if (s1 == null || s2 == null) {
            return ClusterResult(
                clusterBounds = RectF(),
                equalsBounds = RectF(),
                clusteredStrokeIds = emptySet(),
                strokeHash = "",
                hasRightHandSide = false,
                anchorPoint = PointF(0f, 0f),
            )
        }

        val eqBounds = RectF(
            min(s1.bounds.left, s2.bounds.left),
            min(s1.bounds.top, s2.bounds.top),
            max(s1.bounds.right, s2.bounds.right),
            max(s1.bounds.bottom, s2.bounds.bottom),
        )
        val eqCenterY = (s1.bounds.centerY() + s2.bounds.centerY()) / 2f
        val safeLine = lineHeight.coerceIn(28f * density, 160f * density)

        val minCanvasX = inkStrokes.minOfOrNull { it.bounds.left }?.coerceAtMost(0f) ?: 0f
        val maxCanvasX = inkStrokes.maxOfOrNull { it.bounds.right }?.coerceAtLeast(eqBounds.right) ?: eqBounds.right
        val minCanvasY = inkStrokes.minOfOrNull { it.bounds.top }?.coerceAtMost(0f) ?: 0f
        val isVerticalEq = EqualsSignDetector.areVerticalBars(s1, s2, density)

        // Identify other '=' signs on the page so clustering never bleeds across sibling horizontal rows or vertical columns
        val otherEqualsStrokeIds = HashSet<String>()
        var leftBarrierX = minCanvasX
        var rightBarrierX = maxCanvasX + 1f
        var topBarrierY = minCanvasY - 1f
        for (reg in acceptedRegions) {
            if (reg.equalsStrokeIds == equalsStrokeIds) continue
            otherEqualsStrokeIds.add(reg.equalsStrokeIds.first)
            otherEqualsStrokeIds.add(reg.equalsStrokeIds.second)
            val o1 = inkStrokes.firstOrNull { it.id == reg.equalsStrokeIds.first }
            val o2 = inkStrokes.firstOrNull { it.id == reg.equalsStrokeIds.second }
            if (o1 != null && o2 != null) {
                val otherCenterY = (o1.bounds.centerY() + o2.bounds.centerY()) * 0.5f
                val otherRight = max(o1.bounds.right, o2.bounds.right)
                val otherLeft = min(o1.bounds.left, o2.bounds.left)
                val otherBottom = max(o1.bounds.bottom, o2.bounds.bottom)
                if (abs(otherCenterY - eqCenterY) <= safeLine * 1.45f) {
                    if (otherRight < eqBounds.left) {
                        leftBarrierX = max(leftBarrierX, otherRight + safeLine * 0.25f)
                    } else if (otherLeft > eqBounds.right) {
                        rightBarrierX = min(rightBarrierX, otherLeft - safeLine * 0.25f)
                    }
                }
                if (otherBottom < eqBounds.top &&
                    otherRight >= eqBounds.left - safeLine * 2.0f &&
                    otherLeft <= eqBounds.right + safeLine * 2.0f
                ) {
                    topBarrierY = max(topBarrierY, max(otherBottom, reg.anchorPoint.y) + safeLine * 0.35f)
                }
            }
        }

        val includedIds = mutableSetOf(s1.id, s2.id)
        val clusterBox = RectF(eqBounds)

        // 1. Connected LHS Expansion leftward from '=' (skipped when '=' is a 90-deg vertical '||')
        val lhsReachX = max(safeLine * 2.0f, 62f * density)
        val primaryBandTop = eqCenterY - 1.28f * safeLine
        val primaryBandBottom = eqCenterY + 1.28f * safeLine
        var lhsMinX = eqBounds.left
        var lhsTop = primaryBandTop
        var lhsBottom = primaryBandBottom

        if (!isVerticalEq) {
            repeat(6) {
                var addedAny = false
                val reachLeft = max(leftBarrierX, lhsMinX - lhsReachX)
                val horizSearch = RectF(
                    reachLeft,
                    primaryBandTop,
                    eqBounds.right + 0.25f * safeLine,
                    primaryBandBottom,
                )
                // Vertical extension box only directly above/below already-captured LHS strokes (fractions, integrals, matrices)
                val vertAttachSearch = if (includedIds.size > 2) {
                    RectF(
                        lhsMinX - 0.25f * safeLine,
                        max(eqCenterY - 2.35f * safeLine, lhsTop - 0.55f * safeLine),
                        eqBounds.left + 0.15f * safeLine,
                        min(eqCenterY + 2.35f * safeLine, lhsBottom + 0.55f * safeLine),
                    )
                } else {
                    null
                }

                for (stroke in inkStrokes) {
                    if (stroke.id in includedIds || stroke.id in otherEqualsStrokeIds) continue
                    if (stroke.bounds.left > eqBounds.right + 0.25f * safeLine) continue
                    if (stroke.bounds.right < leftBarrierX) continue

                    val inHorizBand = RectF.intersects(stroke.bounds, horizSearch) &&
                        abs(stroke.bounds.centerY() - eqCenterY) <= 1.35f * safeLine
                    val inVertAttach = vertAttachSearch != null && RectF.intersects(stroke.bounds, vertAttachSearch)

                    if (inHorizBand || inVertAttach) {
                        includedIds.add(stroke.id)
                        lhsMinX = min(lhsMinX, stroke.bounds.left)
                        lhsTop = min(lhsTop, stroke.bounds.top)
                        lhsBottom = max(lhsBottom, stroke.bounds.bottom)
                        clusterBox.union(stroke.bounds)
                        addedAny = true
                    }
                }
                if (!addedAny) return@repeat
            }

            // Fallback wide sweep if the user left an unusually large horizontal gap before '='
            if (includedIds.size <= 2) {
                val wideSeed = RectF(
                    leftBarrierX,
                    eqCenterY - 1.45f * safeLine,
                    eqBounds.right,
                    eqCenterY + 1.45f * safeLine,
                )
                for (stroke in inkStrokes) {
                    if (stroke.id in includedIds || stroke.id in otherEqualsStrokeIds) continue
                    if (stroke.bounds.left > eqBounds.right + 0.20f * safeLine) continue
                    if (RectF.intersects(stroke.bounds, wideSeed)) {
                        includedIds.add(stroke.id)
                        clusterBox.union(stroke.bounds)
                    }
                }
            }
        }

        // 1B. Vertical Column Expansion (handles 90-degree vertical top-to-bottom equations ending with '||'
        //     AND stacked vertical arithmetic columns above a horizontal '====' underline)
        val hasStrokeStrictlyLeftOfEq = inkStrokes.any { st ->
            st.id in includedIds &&
                st.id != s1.id &&
                st.id != s2.id &&
                st.bounds.right <= eqBounds.left + 0.35f * safeLine &&
                abs(st.bounds.centerY() - eqCenterY) <= 1.25f * safeLine
        }
        var isVerticalStacked = isVerticalEq || !hasStrokeStrictlyLeftOfEq
        if (isVerticalStacked) {
            val maxColExpandX = max(safeLine * 2.0f, eqBounds.width() * 0.6f)
            val colLeftLimit = max(leftBarrierX, eqBounds.left - maxColExpandX)
            val colRightLimit = min(rightBarrierX, eqBounds.right + maxColExpandX)
            val colStepReachY = max(safeLine * 1.95f, 54f * density)
            var colTop = clusterBox.top

            repeat(12) {
                var addedVert = false
                val searchTop = max(topBarrierY, colTop - colStepReachY)
                val colSearch = RectF(
                    colLeftLimit,
                    searchTop,
                    colRightLimit,
                    eqBounds.bottom + 0.35f * safeLine,
                )
                for (stroke in inkStrokes) {
                    if (stroke.id in includedIds || stroke.id in otherEqualsStrokeIds) continue
                    if (stroke.bounds.top > eqBounds.bottom + 0.35f * safeLine) continue
                    if (stroke.bounds.bottom <= topBarrierY) continue
                    if (RectF.intersects(stroke.bounds, colSearch)) {
                        includedIds.add(stroke.id)
                        colTop = min(colTop, stroke.bounds.top)
                        clusterBox.union(stroke.bounds)
                        addedVert = true
                    }
                }
                if (!addedVert) return@repeat
            }

            if (includedIds.size <= 2) {
                isVerticalStacked = false
            }
        }

        // 2. Connected RHS Expansion: pick up right-hand side of horizontal equations like "2x + 3 = 7"
        val rhsHorizontalReach = max(safeLine * 1.15f, 40f * density)
        val rhsBandTop = eqCenterY - 1.25f * safeLine
        val rhsBandBottom = eqCenterY + 1.25f * safeLine
        val rhsBox = RectF(eqBounds.right, rhsBandTop, eqBounds.right, rhsBandBottom)
        var hasRightHandSide = false

        if (!isVerticalStacked) {
            repeat(4) {
                var addedRhs = false
                val reachRight = min(rightBarrierX, rhsBox.right + rhsHorizontalReach)
                val searchBox = RectF(
                    eqBounds.right - 0.12f * safeLine,
                    min(rhsBandTop, rhsBox.top - 0.30f * safeLine),
                    reachRight,
                    max(rhsBandBottom, rhsBox.bottom + 0.30f * safeLine),
                )
                for (stroke in inkStrokes) {
                    if (stroke.id in includedIds || stroke.id in otherEqualsStrokeIds) continue
                    if (stroke.bounds.right <= eqBounds.right) continue
                    if (stroke.bounds.left >= rightBarrierX) continue
                    if (RectF.intersects(stroke.bounds, searchBox)) {
                        includedIds.add(stroke.id)
                        hasRightHandSide = true
                        rhsBox.union(stroke.bounds)
                        clusterBox.union(stroke.bounds)
                        addedRhs = true
                    }
                }
                if (!addedRhs) return@repeat
            }
        }

        // Compute tight bounding box of all clustered equation strokes
        val tightBox = RectF(eqBounds)
        for (stroke in inkStrokes) {
            if (stroke.id in includedIds) {
                tightBox.union(stroke.bounds)
            }
        }

        // Anchor point sits below vertical/stacked math, cleanly after '=' if horizontal expression, or after RHS
        val anchorPoint = if (isVerticalStacked) {
            PointF(
                max(eqBounds.left, tightBox.left),
                eqBounds.bottom + max(safeLine * 0.58f, 18f * density),
            )
        } else {
            val anchorOffsetPx = if (hasRightHandSide) 18f * density else 12f * density
            val anchorX = (if (hasRightHandSide) tightBox.right else eqBounds.right) + anchorOffsetPx
            PointF(anchorX, eqCenterY)
        }

        // Hash equation + bounded local context above/left of it
        val contextTopLimit = tightBox.top - max(safeLine * 12f, 900f)
        val contextCutY = tightBox.bottom + 0.55f * safeLine
        val contextStrokes = inkStrokes
            .filter { st ->
                st.id in includedIds ||
                    (st.bounds.top <= contextCutY && st.bounds.bottom >= contextTopLimit)
            }
            .sortedBy { it.id }

        val contextAccepted = acceptedRegions
            .filter { reg ->
                reg.state == SolveState.ACCEPTED &&
                    reg.anchorPoint.y in contextTopLimit..contextCutY
            }
            .sortedBy { it.id }

        val hashInput = buildString {
            append("EQ:${equalsStrokeIds.first}:${equalsStrokeIds.second}:RHS=$hasRightHandSide|")
            for (st in contextStrokes) {
                append(st.id)
                append(':')
                append((st.bounds.left / 4f).toInt())
                append(',')
                append((st.bounds.top / 4f).toInt())
                append(',')
                append((st.bounds.right / 4f).toInt())
                append(',')
                append((st.bounds.bottom / 4f).toInt())
                append(';')
            }
            for (reg in contextAccepted) {
                append("ACC:${reg.id}:${reg.answerText}:${reg.matrixRows}|")
            }
        }

        return ClusterResult(
            clusterBounds = tightBox,
            equalsBounds = eqBounds,
            clusteredStrokeIds = includedIds,
            strokeHash = sha256Short(hashInput),
            hasRightHandSide = hasRightHandSide,
            anchorPoint = anchorPoint,
        )
    }

    /**
     * Returns true if a newly drawn stroke likely extends or edits an existing equation
     * (for example, writing '0' or '7' or '2x + 1' right after '=', or correcting a digit on the LHS).
     */
    fun isStrokeOnSameEquationLine(
        stroke: Stroke,
        region: MathRegion,
        allStrokes: List<Stroke>,
        density: Float,
    ): Boolean {
        val s1 = allStrokes.firstOrNull { it.id == region.equalsStrokeIds.first } ?: return false
        val s2 = allStrokes.firstOrNull { it.id == region.equalsStrokeIds.second } ?: return false
        val eqCenterY = (s1.bounds.centerY() + s2.bounds.centerY()) / 2f
        val eqBottom = max(s1.bounds.bottom, s2.bounds.bottom)
        val lineH = region.lineHeight.coerceIn(28f * density, 160f * density)

        var minX = min(s1.bounds.left, s2.bounds.left)
        var maxX = max(s1.bounds.right, s2.bounds.right)
        var minY = min(s1.bounds.top, s2.bounds.top)
        var maxY = eqBottom
        for (st in allStrokes) {
            if (st.id in region.clusteredStrokeIds) {
                minX = min(minX, st.bounds.left)
                maxX = max(maxX, st.bounds.right)
                minY = min(minY, st.bounds.top)
                maxY = max(maxY, st.bounds.bottom)
            }
        }

        val isVerticalOrStacked = EqualsSignDetector.areVerticalBars(s1, s2, density) ||
            region.anchorPoint.y > eqBottom + 4f * density
        if (isVerticalOrStacked) {
            val horizReach = max(lineH * 1.4f, 44f * density)
            val vertReach = max(lineH * 1.6f, 48f * density)
            return stroke.bounds.right >= minX - horizReach &&
                stroke.bounds.left <= maxX + horizReach &&
                stroke.bounds.bottom >= minY - vertReach &&
                stroke.bounds.top <= maxY + lineH * 0.6f
        }

        // Must lie in the same vertical line band as the '=' sign (avoid triggering from next line)
        val verticalDist = abs(stroke.bounds.centerY() - eqCenterY)
        if (verticalDist > lineH * 1.15f) return false

        val horizontalReach = max(lineH * 1.9f, 64f * density)
        return stroke.bounds.right >= minX - horizontalReach &&
            stroke.bounds.left <= maxX + horizontalReach
    }

    /**
     * Fast proximity check used on ACTION_DOWN to decide whether a new touch is continuing
     * an active DEBOUNCING equation (so we delay its timer) vs. starting elsewhere (so we let it fire).
     */
    fun isPointNearEquationLine(
        x: Float,
        y: Float,
        region: MathRegion,
        allStrokes: List<Stroke>,
        density: Float,
    ): Boolean {
        val s1 = allStrokes.firstOrNull { it.id == region.equalsStrokeIds.first } ?: return false
        val s2 = allStrokes.firstOrNull { it.id == region.equalsStrokeIds.second } ?: return false
        val eqCenterY = (s1.bounds.centerY() + s2.bounds.centerY()) / 2f
        val eqBottom = max(s1.bounds.bottom, s2.bounds.bottom)
        val lineH = region.lineHeight.coerceIn(28f * density, 160f * density)

        var minX = min(s1.bounds.left, s2.bounds.left)
        var maxX = max(s1.bounds.right, s2.bounds.right)
        var minY = min(s1.bounds.top, s2.bounds.top)
        var maxY = eqBottom
        for (st in allStrokes) {
            if (st.id in region.clusteredStrokeIds) {
                minX = min(minX, st.bounds.left)
                maxX = max(maxX, st.bounds.right)
                minY = min(minY, st.bounds.top)
                maxY = max(maxY, st.bounds.bottom)
            }
        }

        val isVerticalOrStacked = EqualsSignDetector.areVerticalBars(s1, s2, density) ||
            region.anchorPoint.y > eqBottom + 4f * density
        if (isVerticalOrStacked) {
            val horizReach = max(lineH * 1.6f, 52f * density)
            val vertReach = max(lineH * 1.8f, 56f * density)
            return x in (minX - horizReach)..(maxX + horizReach) &&
                y in (minY - vertReach)..(maxY + lineH * 0.7f)
        }

        if (abs(y - eqCenterY) > lineH * 1.35f) return false
        val reach = max(lineH * 2.2f, 72f * density)
        return x >= minX - reach && x <= maxX + reach
    }

    fun hitTestStroke(
        x: Float,
        y: Float,
        stroke: Stroke,
        tolerancePx: Float,
    ): Boolean {
        val pad = tolerancePx + stroke.width * 0.5f
        if (x < stroke.bounds.left - pad ||
            x > stroke.bounds.right + pad ||
            y < stroke.bounds.top - pad ||
            y > stroke.bounds.bottom + pad
        ) {
            return false
        }
        val pts = stroke.points
        if (pts.isEmpty()) return false
        if (pts.size == 1) {
            return hypot(x - pts[0].x, y - pts[0].y) <= pad
        }
        for (i in 0 until pts.size - 1) {
            val d = distancePointToSegment(x, y, pts[i].x, pts[i].y, pts[i + 1].x, pts[i + 1].y)
            if (d <= pad) return true
        }
        return false
    }

    /**
     * Precision/partial eraser: removes points within radius of (x, y) and splits any surviving
     * segments into clean independent strokes. Returns null if the stroke was untouched.
     */
    fun eraseStrokePartially(
        x: Float,
        y: Float,
        stroke: Stroke,
        radiusPx: Float,
    ): List<Stroke>? {
        val pad = radiusPx + stroke.width * 0.45f
        if (x < stroke.bounds.left - pad ||
            x > stroke.bounds.right + pad ||
            y < stroke.bounds.top - pad ||
            y > stroke.bounds.bottom + pad
        ) {
            return null
        }

        val pts = stroke.points
        if (pts.isEmpty()) return null

        val hitIndices = BooleanArray(pts.size)
        var anyHit = false
        for (i in pts.indices) {
            if (hypot(pts[i].x - x, pts[i].y - y) <= pad) {
                hitIndices[i] = true
                anyHit = true
            }
        }
        if (!anyHit) {
            // Also check segment intersection for fast swipes between sparse points
            for (i in 0 until pts.size - 1) {
                if (distancePointToSegment(x, y, pts[i].x, pts[i].y, pts[i + 1].x, pts[i + 1].y) <= pad) {
                    hitIndices[i] = true
                    hitIndices[i + 1] = true
                    anyHit = true
                }
            }
        }
        if (!anyHit) return null

        val segments = mutableListOf<List<com.example.model.Point>>()
        var current = mutableListOf<com.example.model.Point>()
        for (i in pts.indices) {
            if (!hitIndices[i]) {
                current.add(pts[i])
            } else {
                if (current.size >= 2) {
                    segments.add(current)
                }
                current = mutableListOf()
            }
        }
        if (current.size >= 2) {
            segments.add(current)
        }

        return segments.mapIndexed { idx, segPts ->
            stroke.copy(
                id = if (idx == 0) stroke.id else "${stroke.id}_p${System.nanoTime()}_$idx",
                points = segPts,
                bounds = com.example.model.computeBounds(segPts),
            )
        }
    }

    fun selectStrokesInPolygon(
        polygon: List<PointF>,
        strokes: List<Stroke>,
    ): Set<String> {
        if (polygon.size < 3) return emptySet()
        val polyBounds = RectF(
            polygon.minOf { it.x },
            polygon.minOf { it.y },
            polygon.maxOf { it.x },
            polygon.maxOf { it.y },
        )
        return strokes.filter { stroke ->
            if (!RectF.intersects(polyBounds, stroke.bounds)) return@filter false
            if (isPointInPolygon(stroke.bounds.centerX(), stroke.bounds.centerY(), polygon)) {
                return@filter true
            }
            val insideCount = stroke.points.count { p -> isPointInPolygon(p.x, p.y, polygon) }
            stroke.points.isNotEmpty() && insideCount.toFloat() / stroke.points.size >= 0.4f
        }.map { it.id }.toSet()
    }

    fun selectRegionsInPolygon(
        polygon: List<PointF>,
        regions: List<MathRegion>,
    ): Set<String> {
        if (polygon.size < 3) return emptySet()
        return regions.filter { region ->
            val box = region.estimatedAnswerBounds()
            isPointInPolygon(box.centerX(), box.centerY(), polygon) ||
                isPointInPolygon(region.anchorPoint.x, region.anchorPoint.y, polygon)
        }.map { it.id }.toSet()
    }

    fun selectCalligraphyInPolygon(
        polygon: List<PointF>,
        items: List<com.example.model.CalligraphyItem>,
    ): Set<String> {
        if (polygon.size < 3) return emptySet()
        return items.filter { item ->
            val box = item.estimatedBounds()
            isPointInPolygon(box.centerX(), box.centerY(), polygon) ||
                isPointInPolygon(item.anchorPoint.x, item.anchorPoint.y, polygon)
        }.map { it.id }.toSet()
    }

    fun isPointInPolygon(x: Float, y: Float, polygon: List<PointF>): Boolean {
        var inside = false
        var j = polygon.size - 1
        for (i in polygon.indices) {
            val xi = polygon[i].x
            val yi = polygon[i].y
            val xj = polygon[j].x
            val yj = polygon[j].y
            val intersect = ((yi > y) != (yj > y)) &&
                (x < (xj - xi) * (y - yi) / ((yj - yi).takeIf { it != 0f } ?: 0.0001f) + xi)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    private fun distancePointToSegment(
        px: Float,
        py: Float,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
    ): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        val lenSq = dx * dx + dy * dy
        if (lenSq == 0f) return hypot(px - x1, py - y1)
        val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0f, 1f)
        val projX = x1 + t * dx
        val projY = y1 + t * dy
        return hypot(px - projX, py - projY)
    }

    private fun sha256Short(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }
}
