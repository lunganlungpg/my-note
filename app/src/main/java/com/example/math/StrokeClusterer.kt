package com.example.math

import android.graphics.PointF
import android.graphics.RectF
import com.example.model.MathRegion
import com.example.model.SolveState
import com.example.model.Stroke
import com.example.model.include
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
 * Works out which strokes belong to an equals sign: the line to its left, a column stacked above it, and anything
 * written after it. Also holds the hit tests used by the lasso.
 */
object StrokeClusterer {

    /**
     * Distances below are in dp for normal handwriting. When someone zooms in and writes small, they shrink with the
     * writing; otherwise neighbouring lines would be read as one.
     */
    private fun unitFor(lineHeight: Float, density: Float): Float =
        density * (lineHeight / (26f * density)).coerceIn(0.15f, 1f)

    private fun safeLine(lineHeight: Float, density: Float): Float = lineHeight.coerceIn(4f * density, 160f * density)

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
            return ClusterResult(RectF(), RectF(), emptySet(), "", hasRightHandSide = false, anchorPoint = PointF(0f, 0f))
        }

        val eq = RectF(s1.bounds).apply { include(s2.bounds) }
        val centreY = (s1.bounds.centerY() + s2.bounds.centerY()) / 2f
        val line = safeLine(lineHeight, density)
        val unit = unitFor(lineHeight, density)
        val isVerticalEq = EqualsSignDetector.areVerticalBars(s1, s2, density, zoom = density / unit)

        // Other equals signs mark where this equation has to stop
        val otherEquals = HashSet<String>()
        var leftLimit = Float.NEGATIVE_INFINITY
        var rightLimit = Float.POSITIVE_INFINITY
        var rowTop = Float.NEGATIVE_INFINITY
        var rowBottom = Float.POSITIVE_INFINITY
        var columnTop = Float.NEGATIVE_INFINITY
        for (region in acceptedRegions) {
            if (region.equalsStrokeIds == equalsStrokeIds) continue
            otherEquals += region.equalsStrokeIds.first
            otherEquals += region.equalsStrokeIds.second
            val o1 = inkStrokes.firstOrNull { it.id == region.equalsStrokeIds.first } ?: continue
            val o2 = inkStrokes.firstOrNull { it.id == region.equalsStrokeIds.second } ?: continue
            val other = RectF(o1.bounds).apply { include(o2.bounds) }
            val dy = other.centerY() - centreY
            if (abs(dy) <= line * 0.9f) {
                if (other.right < eq.left) leftLimit = max(leftLimit, other.right + line * 0.25f)
                if (other.left > eq.right) rightLimit = min(rightLimit, other.left - line * 0.25f)
            } else {
                // Rows of working: the border is halfway between the two equals signs
                if (dy < 0) rowTop = max(rowTop, centreY + dy / 2f) else rowBottom = min(rowBottom, centreY + dy / 2f)
            }
            if (other.bottom < eq.top && other.right >= eq.left - line * 2f && other.left <= eq.right + line * 2f) {
                columnTop = max(columnTop, max(other.bottom, region.anchorPoint.y) + line * 0.35f)
            }
        }

        // Frames, column dividers and other very tall strokes are not part of any one line
        val candidates = inkStrokes.filter {
            it.id != s1.id && it.id != s2.id && it.id !in otherEquals && it.bounds.height() <= line * 7f
        }
        val included = linkedSetOf(s1.id, s2.id)
        val box = RectF(eq)
        fun take(stroke: Stroke) {
            included += stroke.id
            box.include(stroke.bounds)
        }

        /** Collects one side of the row, spreading away from "=" while the gaps stay small. */
        fun growRow(toLeft: Boolean): Boolean {
            val reach = if (toLeft) max(line * 2f, 62f * unit) else max(line * 1.15f, 40f * unit)
            var edge = if (toLeft) eq.left else eq.right
            val ink = RectF(eq)
            // Fraction bars and tall signs (integrals, brackets, roots) hold parts that sit well above or below the line
            var structured = false
            var found = false
            // From "=" outwards, and as long as there is more: a question in words can fill the whole line
            val outwards = if (toLeft) candidates.sortedByDescending { it.bounds.right } else candidates.sortedBy { it.bounds.left }
            while (true) {
                var added = false
                for (stroke in outwards) {
                    if (stroke.id in included) continue
                    val b = stroke.bounds
                    if (toLeft) {
                        if (b.centerX() > eq.right || b.right < leftLimit) continue
                        // Ink sitting on top of a long "=" is a column sum, not the left side of a row
                        if (b.right > eq.left + line * 0.35f && b.bottom <= eq.top) continue
                    } else {
                        if (b.centerX() <= eq.right || b.left < eq.left || b.left >= rightLimit) continue
                    }
                    if (b.centerY() < rowTop || b.centerY() > rowBottom) continue
                    val gap = if (toLeft) edge - b.right else b.left - edge
                    if (gap > reach) continue
                    val crosses = b.top <= centreY && b.bottom >= centreY
                    val onRow = crosses || abs(b.centerY() - centreY) <= line
                    val slack = if (structured) line * 0.6f else line * 0.22f
                    val attached = found && b.top <= ink.bottom + slack && b.bottom >= ink.top - slack &&
                        b.right >= ink.left - line * 0.25f && b.left <= ink.right + line * 0.25f &&
                        abs(b.centerY() - centreY) <= line * (if (structured) 3.6f else 1.5f)
                    if (!onRow && !attached) continue
                    take(stroke)
                    ink.include(b)
                    edge = if (toLeft) min(edge, b.left) else max(edge, b.right)
                    if (b.height() > line * 1.7f || (b.width() > line * 0.8f && b.height() < b.width() * 0.25f)) structured = true
                    found = true
                    added = true
                }
                if (!added) break
            }
            return found
        }

        if (!isVerticalEq && !growRow(toLeft = true)) {
            // Someone left a large gap before "="
            for (stroke in candidates) {
                val b = stroke.bounds
                if (b.centerX() < eq.left && b.right >= leftLimit && b.centerY() in rowTop..rowBottom && b.top < eq.bottom && b.bottom > eq.top) take(stroke)
            }
        }

        // A column: writing turned 90 degrees that ends in "||", or a sum stacked above a long "="
        val hasInkBeside = candidates.any {
            it.id in included && it.bounds.right <= eq.left + line * 0.35f &&
                it.bounds.bottom > eq.top - line * 0.1f && it.bounds.top < eq.bottom + line * 0.1f
        }
        var isStacked = isVerticalEq || !hasInkBeside
        if (isStacked) {
            val spread = max(line * 2f, eq.width() * 0.6f)
            val columnLeft = max(leftLimit, eq.left - spread)
            val columnRight = min(rightLimit, eq.right + spread)
            val stepUp = max(line * 1.95f, 54f * unit)
            var top = box.top
            for (pass in 0 until 14) {
                var added = false
                for (stroke in candidates) {
                    if (stroke.id in included) continue
                    val b = stroke.bounds
                    if (b.top > eq.bottom + line * 0.35f || b.bottom <= columnTop || b.bottom < top - stepUp) continue
                    if (b.right < columnLeft || b.left > columnRight) continue
                    take(stroke)
                    top = min(top, b.top)
                    added = true
                }
                if (!added) break
            }
            if (included.size <= 2) isStacked = false
        }

        val hasRightHandSide = !isStacked && growRow(toLeft = false)

        val anchorPoint = if (isStacked) {
            PointF(max(eq.left, box.left), eq.bottom + max(line * 0.58f, 18f * unit))
        } else if (hasRightHandSide) {
            PointF(box.right + 18f * unit, centreY)
        } else {
            PointF(eq.right + 12f * unit, centreY)
        }

        return ClusterResult(
            clusterBounds = box,
            equalsBounds = eq,
            clusteredStrokeIds = included,
            strokeHash = contextHash(equalsStrokeIds, hasRightHandSide, box, line, unit, included, inkStrokes, acceptedRegions),
            hasRightHandSide = hasRightHandSide,
            anchorPoint = anchorPoint,
        )
    }

    /** Identifies an equation together with the working above it that its answer may depend on. */
    private fun contextHash(
        equalsStrokeIds: Pair<String, String>, hasRightHandSide: Boolean, box: RectF, line: Float, unit: Float,
        included: Set<String>, inkStrokes: List<Stroke>, regions: List<MathRegion>,
    ): String {
        val from = box.top - max(line * 12f, 340f * unit)
        val to = box.bottom + 0.55f * line
        return sha256Short(
            buildString {
                append(equalsStrokeIds).append(hasRightHandSide)
                inkStrokes.filter { it.id in included || (it.bounds.top <= to && it.bounds.bottom >= from) }
                    .sortedBy { it.id }
                    .forEach { s ->
                        append(s.id).append(s.points.size)
                        append((s.bounds.left / 4f).toInt()).append(',').append((s.bounds.top / 4f).toInt()).append(',')
                        append((s.bounds.right / 4f).toInt()).append(',').append((s.bounds.bottom / 4f).toInt()).append(';')
                    }
                regions.filter { it.state == SolveState.ACCEPTED && it.anchorPoint.y in from..to }
                    .sortedBy { it.id }
                    .forEach { append(it.id).append(it.answerText).append(it.matrixRows) }
            },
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
        val lineH = safeLine(region.lineHeight, density)
        val unit = unitFor(region.lineHeight, density)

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

        val isVerticalOrStacked = EqualsSignDetector.areVerticalBars(s1, s2, density, zoom = density / unit) ||
            region.anchorPoint.y > eqBottom + 4f * unit
        if (isVerticalOrStacked) {
            val horizReach = max(lineH * 1.4f, 44f * unit)
            val vertReach = max(lineH * 1.6f, 48f * unit)
            return stroke.bounds.right >= minX - horizReach &&
                stroke.bounds.left <= maxX + horizReach &&
                stroke.bounds.bottom >= minY - vertReach &&
                stroke.bounds.top <= maxY + lineH * 0.6f
        }

        // Must lie in the same vertical line band as the '=' sign (avoid triggering from next line)
        val verticalDist = abs(stroke.bounds.centerY() - eqCenterY)
        if (verticalDist > lineH * 1.15f) return false

        val horizontalReach = max(lineH * 1.9f, 64f * unit)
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
        val lineH = safeLine(region.lineHeight, density)
        val unit = unitFor(region.lineHeight, density)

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

        val isVerticalOrStacked = EqualsSignDetector.areVerticalBars(s1, s2, density, zoom = density / unit) ||
            region.anchorPoint.y > eqBottom + 4f * unit
        if (isVerticalOrStacked) {
            val horizReach = max(lineH * 1.6f, 52f * unit)
            val vertReach = max(lineH * 1.8f, 56f * unit)
            return x in (minX - horizReach)..(maxX + horizReach) &&
                y in (minY - vertReach)..(maxY + lineH * 0.7f)
        }

        if (abs(y - eqCenterY) > lineH * 1.35f) return false
        val reach = max(lineH * 2.2f, 72f * unit)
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

    /** The word or number a stroke is part of: everything joined to it by gaps smaller than those between words. */
    fun wordAt(strokeId: String, strokes: List<Stroke>): Set<String> {
        val start = strokes.firstOrNull { it.id == strokeId } ?: return emptySet()
        if (start.isHighlighter) return setOf(strokeId)
        fun gapBetween(a: RectF, b: RectF) = max(b.left - a.right, a.left - b.right)
        val ink = strokes.filter { !it.isHighlighter }
        // How tall small letters are here. Dots and dashes would say too little about it, capitals too much
        val own = max(start.bounds.height(), start.bounds.width())
        val near = ink.filter { abs(it.bounds.centerY() - start.bounds.centerY()) < own * 1.5f + 70f }
            .sortedBy { gapBetween(start.bounds, it.bounds) }.take(16).map { it.bounds.height() }
        val letter = near.filter { it > near.max() * 0.22f }.sorted().let { it[it.size * 2 / 5] }.coerceAtLeast(12f)
        fun isLetter(b: RectF) = b.height() < letter * 4.5f && b.width() < letter * 5f
        // A box, a long line or a drawing stands for itself
        if (!isLetter(start.bounds)) return setOf(strokeId)

        val word = linkedSetOf(strokeId)
        val open = ArrayDeque(listOf(start))
        while (open.isNotEmpty()) {
            val a = open.removeFirst().bounds
            for (stroke in ink) {
                val b = stroke.bounds
                if (stroke.id in word || !isLetter(b) || abs(b.centerY() - start.bounds.centerY()) > letter * 2.2f) continue
                // The dot of an i and an apostrophe float above the letters
                val floats = min(a.height(), b.height()) < letter * 0.5f
                if (gapBetween(a, b) > letter * 0.88f || abs(b.centerY() - a.centerY()) > letter * (if (floats) 1.9f else 1.3f)) continue
                word += stroke.id
                open += stroke
            }
        }
        return word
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
            if (stroke.bounds.left > polyBounds.right || stroke.bounds.right < polyBounds.left ||
                stroke.bounds.top > polyBounds.bottom || stroke.bounds.bottom < polyBounds.top
            ) {
                return@filter false
            }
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

    internal fun distancePointToSegment(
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
