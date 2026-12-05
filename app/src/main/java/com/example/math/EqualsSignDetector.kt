package com.example.math

import android.graphics.PointF
import android.graphics.RectF
import com.example.model.Stroke
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class EqualsDetectionResult(
    val equalsStrokeIds: Pair<String, String>,
    val equalsBounds: RectF,
    val anchorPoint: PointF,
    val estimatedLineHeight: Float,
)

/**
 * Algorithm A: Geometric '=' Sign Detector.
 * Runs immediately on ACTION_UP using the last two non-highlighter strokes (S1, S2).
 */
object EqualsSignDetector {

    fun detect(
        allStrokes: List<Stroke>,
        density: Float,
    ): EqualsDetectionResult? {
        val inkStrokes = allStrokes.filter { !it.isHighlighter && !it.isSolvedInk }
        if (inkStrokes.size < 2) return null

        val s1 = inkStrokes[inkStrokes.size - 2]
        val s2 = inkStrokes[inkStrokes.size - 1]
        return detectPair(s1, s2, inkStrokes, density)
    }

    fun detectPair(
        s1: Stroke,
        s2: Stroke,
        allInkStrokes: List<Stroke>,
        density: Float,
    ): EqualsDetectionResult? {
        val minWidthPx = 14f * density
        val anchorOffsetPx = 12f * density

        val w1 = s1.bounds.width()
        val h1 = max(s1.bounds.height(), 1f)
        val w2 = s2.bounds.width()
        val h2 = max(s2.bounds.height(), 1f)

        // 1. Horizontal Check: predominantly horizontal and wide enough to be an '=' bar
        if (w1 <= 1.85f * h1 || w1 < minWidthPx) return null
        if (w2 <= 1.85f * h2 || w2 < minWidthPx) return null

        // 2. Similarity & Alignment
        val maxW = max(w1, w2)
        val minW = min(w1, w2)
        if (minW / maxW < 0.50f) return null

        val centerDiffX = abs(s1.bounds.centerX() - s2.bounds.centerX())
        if (centerDiffX > 0.40f * maxW) return null

        // 3. Vertical Stacking (allow slightly slanted parallel bars if center Y separation is clear)
        val (top, bottom) = if (s1.bounds.centerY() <= s2.bounds.centerY()) s1 to s2 else s2 to s1
        val verticalGap = bottom.bounds.top - top.bounds.bottom
        val centerGapY = bottom.bounds.centerY() - top.bounds.centerY()
        val minCenterGap = max(4f * density, (h1 + h2) * 0.45f)
        if (centerGapY < minCenterGap) return null
        if (verticalGap < -3f * density || verticalGap > 1.25f * maxW) return null

        // 4. No Interference between S1 and S2
        val gapTop = min(top.bounds.bottom, bottom.bounds.top)
        val gapBottom = max(top.bounds.bottom, bottom.bounds.top)
        val gapRect = RectF(
            min(top.bounds.left, bottom.bounds.left),
            gapTop,
            max(top.bounds.right, bottom.bounds.right),
            gapBottom,
        )
        val hasInterference = allInkStrokes.any { other ->
            other.id != s1.id &&
                other.id != s2.id &&
                RectF.intersects(other.bounds, gapRect)
        }
        if (hasInterference) return null

        // 5. Trigger anchor point and estimate lineHeight from left-side equation strokes
        val eqBounds = RectF(
            min(s1.bounds.left, s2.bounds.left),
            min(s1.bounds.top, s2.bounds.top),
            max(s1.bounds.right, s2.bounds.right),
            max(s1.bounds.bottom, s2.bounds.bottom),
        )
        val anchorX = eqBounds.right + anchorOffsetPx
        val anchorY = (s1.bounds.centerY() + s2.bounds.centerY()) / 2f

        val baseLineHeight = max(eqBounds.height() * 2.2f, 38f * density)
        val nearbyHeights = allInkStrokes
            .filter { stroke ->
                stroke.id != s1.id &&
                    stroke.id != s2.id &&
                    stroke.bounds.right < eqBounds.left + 8f * density &&
                    abs(stroke.bounds.centerY() - anchorY) <= baseLineHeight * 1.4f
            }
            .map { it.bounds.height() }
            .filter { it >= 12f * density }

        val estimatedLineHeight = if (nearbyHeights.isNotEmpty()) {
            val medianish = nearbyHeights.sorted()[nearbyHeights.size / 2]
            (medianish * 1.15f).coerceIn(32f * density, 110f * density)
        } else {
            baseLineHeight.coerceIn(36f * density, 96f * density)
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
    ): EqualsDetectionResult? {
        val inkSubset = subset.filter { !it.isHighlighter && !it.isSolvedInk }
        if (inkSubset.size < 2) return null
        val allInk = allStrokes.filter { !it.isHighlighter && !it.isSolvedInk }

        var best: EqualsDetectionResult? = null
        for (i in inkSubset.indices) {
            for (j in i + 1 until inkSubset.size) {
                val candidate = detectPair(inkSubset[i], inkSubset[j], allInk, density)
                if (candidate != null) {
                    if (best == null || candidate.equalsBounds.right > best.equalsBounds.right) {
                        best = candidate
                    }
                }
            }
        }
        return best
    }
}
