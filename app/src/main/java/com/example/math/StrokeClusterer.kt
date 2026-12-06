package com.example.math

import android.graphics.PointF
import android.graphics.RectF
import com.example.model.MathRegion
import com.example.model.SolveState
import com.example.model.Stroke
import java.security.MessageDigest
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

        val minCanvasX = inkStrokes.minOfOrNull { it.bounds.left }?.coerceAtMost(0f) ?: 0f
        val maxCanvasX = inkStrokes.maxOfOrNull { it.bounds.right }?.coerceAtLeast(eqBounds.right) ?: eqBounds.right

        // 1. Seed Region: expand across the equation band horizontally (both LHS and RHS!)
        // and +/- 1.5 * lineHeight vertically so tall expressions (fractions, exponents, integrals) fit.
        val lhsSeedBox = RectF(
            minCanvasX,
            eqBounds.top - 1.5f * lineHeight,
            eqBounds.right,
            eqBounds.bottom + 1.5f * lineHeight,
        )

        val includedIds = mutableSetOf(s1.id, s2.id)
        val clusterBox = RectF(eqBounds)
        val lhsMargin = 0.45f * lineHeight

        // 2a. Iterative Bounding-Box Expansion for LHS (capped at 3 iterations)
        val lhsWorkingBox = RectF(lhsSeedBox)
        repeat(3) {
            var addedAny = false
            val expandedBox = RectF(
                lhsWorkingBox.left - lhsMargin,
                lhsWorkingBox.top - lhsMargin,
                lhsWorkingBox.right + lhsMargin,
                lhsWorkingBox.bottom + lhsMargin,
            )
            for (stroke in inkStrokes) {
                if (stroke.id in includedIds) continue
                if (stroke.bounds.left > eqBounds.right + lhsMargin) continue
                if (RectF.intersects(stroke.bounds, expandedBox)) {
                    includedIds.add(stroke.id)
                    lhsWorkingBox.union(stroke.bounds)
                    clusterBox.union(stroke.bounds)
                    addedAny = true
                }
            }
            if (!addedAny) return@repeat
        }

        // 2b. Connected RHS Expansion: pick up right-hand side of equations like "2x + 3 = 7" or "x^2 - 5x + 6 = 0"
        val rhsHorizontalReach = max(lineHeight * 1.4f, 52f * density)
        val rhsBandTop = eqCenterY - 1.45f * lineHeight
        val rhsBandBottom = eqCenterY + 1.45f * lineHeight
        val rhsBox = RectF(eqBounds.right, rhsBandTop, eqBounds.right, rhsBandBottom)
        var hasRightHandSide = false

        repeat(4) {
            var addedRhs = false
            val reachRight = min(maxCanvasX + 1f, rhsBox.right + rhsHorizontalReach)
            val searchBox = RectF(
                eqBounds.right - 0.15f * lineHeight,
                min(rhsBandTop, rhsBox.top - 0.35f * lineHeight),
                reachRight,
                max(rhsBandBottom, rhsBox.bottom + 0.35f * lineHeight),
            )
            for (stroke in inkStrokes) {
                if (stroke.id in includedIds) continue
                if (stroke.bounds.right <= eqBounds.right) continue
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

        // Compute tight bounding box of all clustered equation strokes
        val tightBox = RectF(eqBounds)
        for (stroke in inkStrokes) {
            if (stroke.id in includedIds) {
                tightBox.union(stroke.bounds)
            }
        }

        // Anchor point sits cleanly after '=' if expression, or after RHS if full equation
        val anchorOffsetPx = if (hasRightHandSide) 18f * density else 12f * density
        val anchorX = (if (hasRightHandSide) tightBox.right else eqBounds.right) + anchorOffsetPx
        val anchorPoint = PointF(anchorX, eqCenterY)

        // Include global context strokes above and including this equation in the deduplication hash
        val contextCutY = tightBox.bottom + 0.55f * lineHeight
        val contextStrokes = inkStrokes
            .filter { it.bounds.top <= contextCutY }
            .sortedBy { it.id }

        val contextAccepted = acceptedRegions
            .filter { it.state == SolveState.ACCEPTED && it.anchorPoint.y <= contextCutY }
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
        val lineH = region.lineHeight.coerceIn(32f, 120f)

        // Must lie in the same vertical line band as the '=' sign (avoid triggering from next line)
        val verticalDist = kotlin.math.abs(stroke.bounds.centerY() - eqCenterY)
        if (verticalDist > lineH * 1.25f) return false

        // Compute current horizontal span of the equation
        var minX = min(s1.bounds.left, s2.bounds.left)
        var maxX = max(s1.bounds.right, s2.bounds.right)
        for (st in allStrokes) {
            if (st.id in region.clusteredStrokeIds) {
                minX = min(minX, st.bounds.left)
                maxX = max(maxX, st.bounds.right)
            }
        }

        val horizontalReach = max(lineH * 2.2f, 72f * density)
        return stroke.bounds.right >= minX - horizontalReach &&
            stroke.bounds.left <= maxX + horizontalReach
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
            // Select if center or at least 40% of points lie inside lasso polygon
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
