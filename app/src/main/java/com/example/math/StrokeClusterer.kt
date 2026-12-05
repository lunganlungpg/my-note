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
    val clusteredStrokeIds: Set<String>,
    val strokeHash: String,
)

/**
 * Algorithm C (Part 1): Smart Spatial Clustering + Algorithm B Deduplication Hashing
 * plus stroke-erase and freeform lasso geometric hit testing.
 */
object StrokeClusterer {

    fun clusterEquation(
        equalsStrokeIds: Pair<String, String>,
        lineHeight: Float,
        allStrokes: List<Stroke>,
        acceptedRegions: List<MathRegion> = emptyList(),
    ): ClusterResult {
        val inkStrokes = allStrokes.filter { !it.isHighlighter }
        val s1 = inkStrokes.firstOrNull { it.id == equalsStrokeIds.first }
        val s2 = inkStrokes.firstOrNull { it.id == equalsStrokeIds.second }
        if (s1 == null || s2 == null) {
            return ClusterResult(RectF(), emptySet(), "")
        }

        val eqBounds = RectF(
            min(s1.bounds.left, s2.bounds.left),
            min(s1.bounds.top, s2.bounds.top),
            max(s1.bounds.right, s2.bounds.right),
            max(s1.bounds.bottom, s2.bounds.bottom),
        )

        val minCanvasX = inkStrokes.minOfOrNull { it.bounds.left }?.coerceAtMost(0f) ?: 0f

        // 1. Seed Region: equals bounds expanded to left edge and +/- 1.5 * lineHeight vertically
        val clusterBox = RectF(
            minCanvasX,
            eqBounds.top - 1.5f * lineHeight,
            eqBounds.right,
            eqBounds.bottom + 1.5f * lineHeight,
        )

        val includedIds = mutableSetOf(s1.id, s2.id)
        val margin = 0.4f * lineHeight

        // 2. Iterative Bounding-Box Expansion (capped at 3 iterations)
        repeat(3) {
            var addedAny = false
            val expandedBox = RectF(
                clusterBox.left - margin,
                clusterBox.top - margin,
                clusterBox.right + margin,
                clusterBox.bottom + margin,
            )
            for (stroke in inkStrokes) {
                if (stroke.id in includedIds) continue
                // Only merge strokes to the left of (or aligned with) the '=' sign
                if (stroke.bounds.left > eqBounds.right + margin) continue
                if (RectF.intersects(stroke.bounds, expandedBox)) {
                    includedIds.add(stroke.id)
                    clusterBox.union(stroke.bounds)
                    addedAny = true
                }
            }
            if (!addedAny) return@repeat
        }

        // Compute tight bounding box of clustered strokes
        val tightBox = RectF(eqBounds)
        for (stroke in inkStrokes) {
            if (stroke.id in includedIds) {
                tightBox.union(stroke.bounds)
            }
        }

        // Also include global context strokes above this equation in the hash so editing an earlier variable invalidates cache
        val contextCutY = tightBox.bottom + 0.5f * lineHeight
        val contextStrokes = inkStrokes
            .filter { it.bounds.top <= contextCutY }
            .sortedBy { it.id }

        val contextAccepted = acceptedRegions
            .filter { it.state == SolveState.ACCEPTED && it.anchorPoint.y <= contextCutY }
            .sortedBy { it.id }

        val hashInput = buildString {
            append("EQ:${equalsStrokeIds.first}:${equalsStrokeIds.second}|")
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
            clusteredStrokeIds = includedIds,
            strokeHash = sha256Short(hashInput),
        )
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
