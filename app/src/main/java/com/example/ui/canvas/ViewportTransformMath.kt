package com.example.ui.canvas

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs

/**
 * Pure, deterministic math for canvas zoom & pan viewport transformations.
 * Keeping this isolated ensures pixel-accurate pinch pivoting, button step-zooming,
 * hit-testing, and coordinate round-trips on both phones and tablets.
 */
object ViewportTransformMath {
    const val MIN_ZOOM: Float = 0.45f
    const val MAX_ZOOM: Float = 4.0f
    const val DEFAULT_ZOOM: Float = 1.0f
    const val MAX_PAN_EXTENT_PX: Float = 12000f

    fun clampZoom(zoom: Float): Float {
        if (!zoom.isFinite()) return DEFAULT_ZOOM
        return zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    fun clampPan(pan: Offset): Offset {
        val x = if (pan.x.isFinite()) pan.x.coerceIn(-MAX_PAN_EXTENT_PX, MAX_PAN_EXTENT_PX) else 0f
        val y = if (pan.y.isFinite()) pan.y.coerceIn(-MAX_PAN_EXTENT_PX, MAX_PAN_EXTENT_PX) else 0f
        return Offset(x, y)
    }

    fun screenToCanvas(sx: Float, sy: Float, zoom: Float, panOffset: Offset): Offset {
        val safeZoom = clampZoom(zoom)
        return Offset(
            x = (sx - panOffset.x) / safeZoom,
            y = (sy - panOffset.y) / safeZoom,
        )
    }

    fun canvasToScreen(cx: Float, cy: Float, zoom: Float, panOffset: Offset): Offset {
        val safeZoom = clampZoom(zoom)
        return Offset(
            x = cx * safeZoom + panOffset.x,
            y = cy * safeZoom + panOffset.y,
        )
    }

    /**
     * Applies a 2-finger pinch + pan delta so the canvas point under [prevFocus] stays pinned
     * under [currentFocus] at the new scale.
     */
    fun applyPinchGesture(
        currentZoom: Float,
        currentPan: Offset,
        prevFocus: Offset,
        currentFocus: Offset,
        prevSpan: Float,
        currentSpan: Float,
    ): Pair<Float, Offset> {
        val safePrevZoom = clampZoom(currentZoom)
        val safePrevSpan = prevSpan.coerceAtLeast(1f)
        val rawScale = (currentSpan / safePrevSpan).coerceIn(0.65f, 1.55f)
        val newZoom = clampZoom(safePrevZoom * rawScale)

        val worldFocusX = (prevFocus.x - currentPan.x) / safePrevZoom
        val worldFocusY = (prevFocus.y - currentPan.y) / safePrevZoom
        val newPan = clampPan(
            Offset(
                x = currentFocus.x - worldFocusX * newZoom,
                y = currentFocus.y - worldFocusY * newZoom,
            ),
        )
        return newZoom to newPan
    }

    /**
     * Steps zoom by [factor] (e.g., 1.25f to zoom in, 0.8f to zoom out) while keeping
     * [pivotScreen] fixed on screen. Gently snaps near 1.0x when stepping across 100%.
     */
    fun stepZoomAroundPoint(
        currentZoom: Float,
        currentPan: Offset,
        factor: Float,
        pivotScreen: Offset,
    ): Pair<Float, Offset> {
        val safePrevZoom = clampZoom(currentZoom)
        val safeFactor = if (factor.isFinite() && factor > 0f) factor else 1f
        var newZoom = clampZoom(safePrevZoom * safeFactor)
        if (abs(newZoom - DEFAULT_ZOOM) <= 0.045f) {
            newZoom = DEFAULT_ZOOM
        }
        val worldPivotX = (pivotScreen.x - currentPan.x) / safePrevZoom
        val worldPivotY = (pivotScreen.y - currentPan.y) / safePrevZoom
        val newPan = clampPan(
            Offset(
                x = pivotScreen.x - worldPivotX * newZoom,
                y = pivotScreen.y - worldPivotY * newZoom,
            ),
        )
        return newZoom to newPan
    }
}
