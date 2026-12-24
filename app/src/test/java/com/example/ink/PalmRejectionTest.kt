package com.example.ink

import android.view.MotionEvent
import com.example.ui.canvas.PalmRejection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PalmRejectionTest {
    private val density = 2.75f

    private data class Contact(val id: Int, val tool: Int, val x: Float, val y: Float, val touchMajorDp: Float = 10f)

    private fun finger(id: Int, x: Float = 100f, y: Float = 100f) = Contact(id, MotionEvent.TOOL_TYPE_FINGER, x, y)
    private fun palm(id: Int) = Contact(id, MotionEvent.TOOL_TYPE_FINGER, 400f, 900f, touchMajorDp = 120f)
    private fun stylus(id: Int, x: Float = 300f, y: Float = 300f) = Contact(id, MotionEvent.TOOL_TYPE_STYLUS, x, y, touchMajorDp = 1f)

    private fun event(action: Int, contacts: List<Contact>, index: Int = 0): MotionEvent {
        val properties = contacts.map { c -> MotionEvent.PointerProperties().apply { id = c.id; toolType = c.tool } }.toTypedArray()
        val coordinates = contacts.map { c ->
            MotionEvent.PointerCoords().apply {
                x = c.x
                y = c.y
                pressure = 1f
                touchMajor = c.touchMajorDp * density
                touchMinor = c.touchMajorDp * density
            }
        }.toTypedArray()
        return MotionEvent.obtain(0L, 10L, action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), contacts.size, properties, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }

    private fun startsPinch(vararg contacts: Contact, penRecently: Boolean = false) =
        PalmRejection.shouldStartMultiTouch(event(MotionEvent.ACTION_MOVE, contacts.toList()), penRecently, density)

    @Test
    fun `a palm beside the pen never starts a pinch`() {
        assertFalse(startsPinch(stylus(0), palm(1)))
        assertFalse(startsPinch(finger(0), palm(1)))
        assertTrue(startsPinch(finger(0), finger(1, 300f, 300f)))
        assertFalse("two contacts right after writing are the resting hand", startsPinch(finger(0), finger(1, 300f, 300f), penRecently = true))
    }

    @Test
    fun `the pen takes over from a palm or finger that was there first`() {
        for (first in listOf(palm(0), finger(0))) {
            val landing = event(MotionEvent.ACTION_POINTER_DOWN, listOf(first, stylus(1)), 1)
            val routed = PalmRejection.route(landing, trackedPointerId = 0, trackedIsIgnored = false, stylusRecentlyActive = false, density = density)
            assertNotNull(routed)
            assertEquals(MotionEvent.ACTION_DOWN, routed!!.action)
            assertEquals(1, routed.pointerIndex)
            assertTrue(routed.takeover)
        }
    }

    @Test
    fun `a hand landing while the pen writes changes nothing`() {
        fun route(event: MotionEvent, tracked: Int) = PalmRejection.route(event, tracked, trackedIsIgnored = false, stylusRecentlyActive = true, density = density)
        assertNull(route(event(MotionEvent.ACTION_POINTER_DOWN, listOf(stylus(0), palm(1)), 1), 0))
        assertNull(route(event(MotionEvent.ACTION_POINTER_DOWN, listOf(stylus(0), finger(1)), 1), 0))
        // The pen may not be the first pointer in the event
        val move = event(MotionEvent.ACTION_MOVE, listOf(palm(0), stylus(7, 321f, 654f)))
        assertEquals(321f, move.getX(route(move, 7)!!.pointerIndex), 0.01f)
        assertNull(route(event(MotionEvent.ACTION_POINTER_UP, listOf(palm(0), stylus(7)), 0), 7))
        assertEquals(MotionEvent.ACTION_UP, route(event(MotionEvent.ACTION_POINTER_UP, listOf(palm(0), stylus(7)), 1), 7)!!.action)
        assertNull(route(event(MotionEvent.ACTION_MOVE, listOf(palm(0))), MotionEvent.INVALID_POINTER_ID))
    }

    @Test
    fun `sizes are told apart`() {
        assertTrue(PalmRejection.isPalmSized(MotionEvent.TOOL_TYPE_FINGER, 120f * density, density))
        assertFalse(PalmRejection.isPalmSized(MotionEvent.TOOL_TYPE_FINGER, 10f * density, density))
        assertFalse("some phones report no size at all", PalmRejection.isPalmSized(MotionEvent.TOOL_TYPE_FINGER, 0f, density))
        assertFalse("a pen is never a palm", PalmRejection.isPalmSized(MotionEvent.TOOL_TYPE_STYLUS, 120f * density, density))
    }
}
