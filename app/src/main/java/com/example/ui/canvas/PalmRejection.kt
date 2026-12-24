package com.example.ui.canvas

import android.os.Build
import android.view.MotionEvent

/**
 * Decides which contact on the page is "the pen" and which are resting hands.
 *
 * Rules, in priority order:
 *  1. A stylus always wins. While a stylus is on the glass every finger/palm contact is ignored,
 *     and a stylus landing while a finger/palm is down takes over (the palm's partial ink is discarded).
 *  2. Palm-sized contacts never draw and never count towards pinch / undo gestures.
 *  3. Shortly after stylus use (or while it hovers), fingers do not draw, pinch or trigger undo taps,
 *     so a hand resting between pen strokes leaves no marks.
 *  4. Drawing follows one pointer by id, so extra contacts can neither hijack nor end the stroke.
 *  5. Contacts that Android itself cancels as palms (FLAG_CANCELED, API 33+) are discarded.
 */
internal object PalmRejection {
    /** After any stylus activity (touch or hover), finger contacts are treated as a resting hand. */
    const val STYLUS_PRIORITY_WINDOW_MS = 900L

    /** A finger contact that grows to palm size this soon after landing is discarded retroactively. */
    const val PALM_GROWTH_WINDOW_MS = 300L

    /**
     * A fingertip is about 7 to 11 mm across, a resting palm 25 mm or more. MotionEvent.getSize() is not used:
     * many screens report a constant for it, which would make every finger look like a palm.
     */
    private const val PALM_TOUCH_MAJOR_DP = 62f

    // Samsung sends these instead of DOWN, UP, MOVE and CANCEL while the S Pen button is held.
    private const val SPEN_BUTTON_DOWN = 211
    private const val SPEN_BUTTON_UP = 212
    private const val SPEN_BUTTON_MOVE = 213
    private const val SPEN_BUTTON_CANCEL = 214

    fun normalisedAction(event: MotionEvent): Int = when (event.actionMasked) {
        SPEN_BUTTON_DOWN -> MotionEvent.ACTION_DOWN
        SPEN_BUTTON_UP -> MotionEvent.ACTION_UP
        SPEN_BUTTON_MOVE -> MotionEvent.ACTION_MOVE
        SPEN_BUTTON_CANCEL -> MotionEvent.ACTION_CANCEL
        else -> event.actionMasked
    }

    /** The button on the side of a pen, which switches to the eraser while it is held. */
    fun isSideButtonDown(event: MotionEvent): Boolean =
        event.actionMasked in SPEN_BUTTON_DOWN..SPEN_BUTTON_CANCEL ||
            (event.buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0

    fun isStylusTool(toolType: Int): Boolean =
        toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER

    fun isPalmSized(toolType: Int, touchMajorPx: Float, density: Float): Boolean =
        toolType == MotionEvent.TOOL_TYPE_FINGER && touchMajorPx > PALM_TOUCH_MAJOR_DP * density

    fun isPalm(event: MotionEvent, index: Int, density: Float): Boolean =
        isPalmSized(event.getToolType(index), event.getTouchMajor(index), density)

    fun hasStylusPointer(event: MotionEvent): Boolean =
        (0 until event.pointerCount).any { isStylusTool(event.getToolType(it)) }

    fun isSystemCanceled(event: MotionEvent): Boolean =
        Build.VERSION.SDK_INT >= 33 && (event.flags and MotionEvent.FLAG_CANCELED) != 0

    /** Fingers (not palms, not stylus) currently on the glass. */
    fun countGestureFingers(event: MotionEvent, density: Float): Int =
        (0 until event.pointerCount).count { i ->
            !isStylusTool(event.getToolType(i)) && !isPalm(event, i, density)
        }

    /**
     * Pinch-zoom / 2-finger undo is only allowed for two or more genuine fingers, with no stylus
     * on the glass, and not while the user is in the middle of writing with a stylus.
     */
    fun shouldStartMultiTouch(event: MotionEvent, stylusRecentlyActive: Boolean, density: Float): Boolean {
        if (event.pointerCount < 2 || stylusRecentlyActive || hasStylusPointer(event)) return false
        return countGestureFingers(event, density) >= 2
    }

    /** A single-pointer action to feed the drawing state machine. */
    data class Routed(
        val action: Int,
        val pointerIndex: Int,
        /** True when this DOWN replaces an existing contact, whose live interaction must be discarded first. */
        val takeover: Boolean = false,
    )

    /**
     * Maps a raw (possibly multi-pointer) [event] onto DOWN / MOVE / UP / CANCEL for the one tracked
     * drawing pointer, or returns null when the event should be swallowed.
     */
    fun route(
        event: MotionEvent,
        trackedPointerId: Int,
        trackedIsIgnored: Boolean,
        stylusRecentlyActive: Boolean,
        density: Float,
    ): Routed? {
        val trackedIndex = if (trackedPointerId == MotionEvent.INVALID_POINTER_ID) {
            -1
        } else {
            event.findPointerIndex(trackedPointerId)
        }
        return when (normalisedAction(event)) {
            MotionEvent.ACTION_DOWN -> Routed(MotionEvent.ACTION_DOWN, 0)

            MotionEvent.ACTION_POINTER_DOWN -> {
                val newIndex = event.actionIndex
                val newIsStylus = isStylusTool(event.getToolType(newIndex))
                val newIsGenuineFinger = !newIsStylus && !stylusRecentlyActive && !isPalm(event, newIndex, density)
                when {
                    trackedIndex < 0 ->
                        if (newIsStylus || newIsGenuineFinger) Routed(MotionEvent.ACTION_DOWN, newIndex) else null
                    isStylusTool(event.getToolType(trackedIndex)) -> null
                    newIsStylus -> Routed(MotionEvent.ACTION_DOWN, newIndex, takeover = true)
                    trackedIsIgnored && newIsGenuineFinger -> Routed(MotionEvent.ACTION_DOWN, newIndex, takeover = true)
                    else -> null
                }
            }

            MotionEvent.ACTION_MOVE ->
                if (trackedIndex >= 0) Routed(MotionEvent.ACTION_MOVE, trackedIndex) else null

            MotionEvent.ACTION_POINTER_UP -> {
                val upIndex = event.actionIndex
                if (event.getPointerId(upIndex) == trackedPointerId) {
                    val action = if (isSystemCanceled(event)) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
                    Routed(action, upIndex)
                } else {
                    null
                }
            }

            MotionEvent.ACTION_UP ->
                if (event.getPointerId(0) == trackedPointerId) {
                    val action = if (isSystemCanceled(event)) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
                    Routed(action, 0)
                } else {
                    null
                }

            MotionEvent.ACTION_CANCEL -> Routed(MotionEvent.ACTION_CANCEL, trackedIndex.coerceAtLeast(0))

            else -> null
        }
    }
}
