package com.example.ui

import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import com.example.model.DrawingTool
import com.example.model.MathRegion
import com.example.model.NotePageData
import com.example.model.Point
import com.example.model.SolveState
import com.example.model.Stroke
import com.example.model.computeBounds
import com.example.render.AnswerLayout
import com.example.render.PageFonts
import com.example.ui.canvas.CanvasListener
import com.example.ui.canvas.CanvasModel
import com.example.ui.canvas.InkCanvasView
import com.example.ui.canvas.Viewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Fingers and pens on the page itself: writing, scrolling, zooming and tapping. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-420dpi")
class PageTouchTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private class Seen : CanvasListener {
        var viewport = Viewport()
        val strokes = ArrayList<List<Point>>()
        val kept = ArrayList<String>()
        val retried = ArrayList<String>()
        val placed = ArrayList<PointF>()
        var undone = 0
        var redone = 0
        override fun onViewportChanged(viewport: Viewport, visible: RectF) { this.viewport = viewport }
        override fun onStrokeFinished(points: List<Point>, zoom: Float) { strokes += points }
        override fun onAnswerTapped(regionId: String) { kept += regionId }
        override fun onRetryTapped(regionId: String) { retried += regionId }
        override fun onPlaceText(x: Float, y: Float) { placed += PointF(x, y) }
        override fun onUndoGesture() { undone++ }
        override fun onRedoGesture() { redone++ }
    }

    private val seen = Seen()
    private val view = InkCanvasView(context).apply {
        listener = seen
        layout(0, 0, 1080, 2340)
        setContentInsets(0, 150, 0, 160)
    }

    private fun stroke(id: String, vararg at: Pair<Float, Float>): Stroke {
        val points = at.mapIndexed { i, (x, y) -> Point(x, y, i * 8L) }
        return Stroke(id, points, 0xFF1E293B.toInt(), 6f, computeBounds(points))
    }

    /** A tall page, so that there is something to scroll. */
    private val page = NotePageData(id = "p", noteId = "n", pageIndex = 0, strokes = listOf(stroke("a", 60f to 100f, 700f to 130f), stroke("b", 60f to 5000f, 700f to 5030f)))

    private fun show(tool: DrawingTool = DrawingTool.PEN, page: NotePageData = this.page) = view.show(CanvasModel(page = page, fonts = PageFonts("caveat", emptyList()), tool = tool))

    private var clock = 10_000L

    private fun send(action: Int, fingers: List<PointF>, index: Int = 0, tool: Int = MotionEvent.TOOL_TYPE_FINGER) {
        val properties = Array(fingers.size) { MotionEvent.PointerProperties().apply { id = it; toolType = tool } }
        val coordinates = Array(fingers.size) { MotionEvent.PointerCoords().apply { x = fingers[it].x; y = fingers[it].y; pressure = 0.5f; touchMajor = 20f; touchMinor = 20f } }
        val event = MotionEvent.obtain(clock, clock, action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), fingers.size, properties, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0)
        view.onTouchEvent(event)
        event.recycle()
        clock += 12
    }

    /** Moves fingers from their first to their last position; one after another down, one after another up. */
    private fun gesture(vararg fingers: Pair<PointF, PointF>, steps: Int = 24) {
        clock += 2_000
        val from = fingers.map { it.first }
        for (n in from.indices) send(if (n == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN, from.take(n + 1), n)
        for (step in 1..steps) {
            val t = step / steps.toFloat()
            send(MotionEvent.ACTION_MOVE, fingers.map { (a, b) -> PointF(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t) })
        }
        val to = fingers.map { it.second }
        for (n in to.indices.reversed()) send(if (n == 0) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP, to.take(n + 1), n)
    }

    private fun tap(x: Float, y: Float) {
        clock += 2_000
        send(MotionEvent.ACTION_DOWN, listOf(PointF(x, y)))
        send(MotionEvent.ACTION_UP, listOf(PointF(x, y)))
    }

    private fun p(x: Float, y: Float) = PointF(x, y)

    @Test
    fun `a finger writes where it touches`() {
        show()
        gesture(p(200f, 500f) to p(600f, 900f))
        val line = seen.strokes.single()
        // 420 dpi is the reference density, and the page starts below the 150 pixel toolbar
        assertEquals(200f, line.first().x, 2f)
        assertEquals(350f, line.first().y, 2f)
        assertEquals(600f, line.last().x, 2f)
        assertEquals(750f, line.last().y, 2f)
    }

    @Test
    fun `two fingers zoom around the spot between them, and 100 percent puts the page back`() {
        show()
        gesture(p(440f, 1000f) to p(290f, 1000f), p(640f, 1000f) to p(790f, 1000f))
        assertEquals(2.5f, seen.viewport.zoom, 0.35f)
        val middle = seen.viewport.x + 540f / seen.viewport.zoom
        assertEquals("the page under the fingers stays there", 540f, middle, 12f)
        assertTrue("no ink from the fingers", seen.strokes.isEmpty())
        view.resetZoom()
        assertEquals(1f, seen.viewport.zoom, 0.001f)
        assertEquals(0f, seen.viewport.x, 0.5f)
    }

    @Test
    fun `pinching back to normal size straightens the page`() {
        show()
        gesture(p(440f, 1000f) to p(290f, 1000f), p(640f, 1000f) to p(790f, 1000f))
        assertTrue(seen.viewport.x > 100f)
        // The first tenth of a pinch still counts as scrolling, so the zoom follows from about 455 pixels on
        val half = 460f / seen.viewport.zoom / 2
        gesture(p(330f, 1000f) to p(580f - half, 1000f), p(830f, 1000f) to p(580f + half, 1000f), steps = 60)
        assertEquals("close to normal size becomes exactly that", 1f, seen.viewport.zoom, 0f)
        assertEquals(0f, seen.viewport.x, 0.5f)
    }

    @Test
    fun `scrolling up stays straight, but going sideways is possible`() {
        show()
        gesture(p(400f, 1700f) to p(430f, 900f), p(600f, 1700f) to p(630f, 900f))
        assertEquals("a little drift is ignored", 0f, seen.viewport.x, 0.5f)
        assertTrue("it did scroll: ${seen.viewport}", seen.viewport.y > 600f)
        gesture(p(700f, 1200f) to p(400f, 1210f), p(900f, 1200f) to p(600f, 1210f))
        assertTrue("clearly sideways: ${seen.viewport}", seen.viewport.x > 100f)
        assertEquals(1f, seen.viewport.zoom, 0.001f)
    }

    @Test
    fun `tapping an answer keeps it, tapping the arrow beside it tries again`() {
        val region = MathRegion("r", "a" to "b", PointF(500f, 400f), 60f, SolveState.PREVIEW, answerText = "56", frameLeft = 0f, frameRight = 1000f)
        val answer = AnswerLayout.place(context, region, "caveat", emptyList())
        show(page = page.copy(mathRegions = listOf(region)))
        for (x in listOf(answer.bounds.left + 4f, answer.bounds.centerX(), answer.bounds.right - 2f)) tap(x, answer.centerY + 150f)
        assertEquals("every part of the answer", listOf("r", "r", "r"), seen.kept)
        assertTrue(seen.retried.isEmpty())
        tap(answer.badge.x, answer.badge.y + 150f)
        assertEquals(listOf("r"), seen.retried)
        assertTrue("taps leave no dots", seen.strokes.isEmpty())
        tap(300f, 1500f)
        assertEquals("elsewhere a tap is a dot", 1, seen.strokes.size)
    }

    @Test
    fun `two fingers undo, three redo, and the text tool finds its spot`() {
        show()
        clock += 2_000
        val two = listOf(p(400f, 1000f), p(600f, 1000f))
        send(MotionEvent.ACTION_DOWN, two.take(1)); send(MotionEvent.ACTION_POINTER_DOWN, two, 1)
        send(MotionEvent.ACTION_POINTER_UP, two, 1); send(MotionEvent.ACTION_UP, two.take(1))
        assertEquals(1 to 0, seen.undone to seen.redone)
        clock += 2_000
        val three = two + p(800f, 1000f)
        send(MotionEvent.ACTION_DOWN, three.take(1)); send(MotionEvent.ACTION_POINTER_DOWN, three.take(2), 1); send(MotionEvent.ACTION_POINTER_DOWN, three, 2)
        send(MotionEvent.ACTION_POINTER_UP, three, 2); send(MotionEvent.ACTION_POINTER_UP, two, 1); send(MotionEvent.ACTION_UP, two.take(1))
        assertEquals(1 to 1, seen.undone to seen.redone)
        assertTrue(seen.strokes.isEmpty())

        show(DrawingTool.TEXT)
        tap(300f, 950f)
        assertEquals(300f, seen.placed.single().x, 2f)
        assertEquals(800f, seen.placed.single().y, 2f)
    }
}
