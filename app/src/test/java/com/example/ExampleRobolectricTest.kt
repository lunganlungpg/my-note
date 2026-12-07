package com.example

import android.content.Context
import android.graphics.PointF
import androidx.test.core.app.ApplicationProvider
import com.example.ai.MathSolveResult
import com.example.ai.MathSolverContract
import com.example.math.EqualsSignDetector
import com.example.math.StrokeClusterer
import com.example.model.Point
import com.example.model.Stroke
import com.example.model.computeBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("LiveMaths Note", appName)
    }

    @Test
    fun `equals sign detector triggers on aligned horizontal stacked bars`() {
        val density = 2f
        val exprStroke = makeStroke("expr", listOf(40f to 100f, 120f to 160f))
        val topBar = makeStroke("eq1", listOf(200f to 118f, 260f to 120f))
        val bottomBar = makeStroke("eq2", listOf(202f to 142f, 258f to 144f))

        val detected = EqualsSignDetector.detect(listOf(exprStroke, topBar, bottomBar), density)
        assertNotNull(detected)
        assertEquals("eq1" to "eq2", detected!!.equalsStrokeIds)
        assertTrue(detected.anchorPoint.x > 260f)
    }

    @Test
    fun `equals sign detector rejects interfering stroke between bars`() {
        val density = 2f
        val topBar = makeStroke("eq1", listOf(200f to 100f, 260f to 102f))
        val middleInterference = makeStroke("mid", listOf(230f to 115f, 232f to 125f))
        val bottomBar = makeStroke("eq2", listOf(200f to 135f, 260f to 137f))

        val detected = EqualsSignDetector.detectPair(
            topBar,
            bottomBar,
            listOf(topBar, middleInterference, bottomBar),
            density,
        )
        assertNull(detected)
    }

    @Test
    fun `stroke clusterer groups equation and lasso selects inside polygon`() {
        val expr = makeStroke("e1", listOf(80f to 110f, 140f to 145f))
        val eq1 = makeStroke("eq1", listOf(180f to 120f, 230f to 122f))
        val eq2 = makeStroke("eq2", listOf(180f to 138f, 230f to 140f))
        val strokes = listOf(expr, eq1, eq2)

        val cluster = StrokeClusterer.clusterEquation("eq1" to "eq2", 60f, strokes)
        assertTrue(cluster.clusteredStrokeIds.containsAll(listOf("e1", "eq1", "eq2")))
        assertTrue(cluster.strokeHash.isNotBlank())

        val polygon = listOf(
            PointF(50f, 80f),
            PointF(160f, 80f),
            PointF(160f, 170f),
            PointF(50f, 170f),
        )
        val selected = StrokeClusterer.selectStrokesInPolygon(polygon, strokes)
        assertEquals(setOf("e1"), selected)
    }

    @Test
    fun `math solver json parser handles scalar and matrix answers`() {
        val scalar = MathSolverContract.parseSolutionJson(
            """{"solved": true, "answer_text": "21/2", "is_matrix": false, "matrix_rows": [], "error": null}""",
        )
        assertTrue(scalar is MathSolveResult.Success)
        assertEquals("21/2", (scalar as MathSolveResult.Success).answerText)

        val matrix = MathSolverContract.parseSolutionJson(
            """{"solved": true, "answer_text": "", "is_matrix": true, "matrix_rows": [["-2","1"],["1.5","-0.5"]], "error": null}""",
        )
        assertTrue(matrix is MathSolveResult.Success)
        val m = matrix as MathSolveResult.Success
        assertTrue(m.isMatrix)
        assertEquals(2, m.matrixRows.size)
        assertEquals(listOf("-2", "1"), m.matrixRows[0])
    }

    @Test
    fun `equals sign detector handles natural slant, stray dot, and zoomed-in writing`() {
        val density = 2f
        val exprStroke = makeStroke("expr", listOf(40f to 100f, 120f to 150f))
        // Slightly slanted parallel bars with a stray dot drawn between them
        val topBar = makeStroke("eq1", listOf(200f to 122f, 224f to 117f, 248f to 112f))
        val strayDot = makeStroke("dot", listOf(125f to 96f, 126f to 97f))
        val bottomBar = makeStroke("eq2", listOf(206f to 140f, 228f to 135f, 250f to 130f))

        val detected = EqualsSignDetector.detect(
            allStrokes = listOf(exprStroke, topBar, strayDot, bottomBar),
            density = density,
            zoom = 1f,
        )
        assertNotNull(detected)
        assertEquals("eq1" to "eq2", detected!!.equalsStrokeIds)

        // Small compact '=' drawn while zoomed in at 2.5x
        val smallTop = makeStroke("z1", listOf(300f to 200f, 316f to 201f))
        val smallBottom = makeStroke("z2", listOf(301f to 210f, 317f to 211f))
        val zoomedDetected = EqualsSignDetector.detect(
            allStrokes = listOf(exprStroke, smallTop, smallBottom),
            density = density,
            zoom = 2.5f,
        )
        assertNotNull(zoomedDetected)
        assertEquals("z1" to "z2", zoomedDetected!!.equalsStrokeIds)

        // Crossing strokes ('X') must still be rejected
        val cross1 = makeStroke("x1", listOf(400f to 100f, 445f to 120f))
        val cross2 = makeStroke("x2", listOf(400f to 120f, 445f to 100f))
        assertNull(EqualsSignDetector.detect(listOf(exprStroke, cross1, cross2), density))
    }

    @Test
    fun `context bitmap renderer preserves legibility on huge multi-day pages`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Ancient strokes from days ago far up the page at y = 50
        val oldStroke = makeStroke("old", listOf(50f to 50f, 180f to 110f))
        // Fresh equation written way down the page at y = 9000
        val expr = makeStroke("new_expr", listOf(100f to 9000f, 160f to 9060f))
        val eq1 = makeStroke("new_eq1", listOf(200f to 9020f, 250f to 9021f))
        val eq2 = makeStroke("new_eq2", listOf(200f to 9042f, 250f to 9043f))
        val allStrokes = listOf(oldStroke, expr, eq1, eq2)

        val cluster = StrokeClusterer.clusterEquation("new_eq1" to "new_eq2", 64f, allStrokes)
        val bmp = com.example.math.ContextBitmapRenderer.renderContextBitmap(
            context = context,
            allStrokes = allStrokes,
            acceptedRegions = emptyList(),
            equalsStrokeIds = "new_eq1" to "new_eq2",
            clusterBounds = cluster.clusterBounds,
            lineHeight = 64f,
            fullPageContext = false,
            fastMode = true,
        )
        assertNotNull(bmp)
        // Must crop tightly around the fresh equation instead of shrinking 9000px into 960px
        assertTrue(bmp!!.height < 300)
        bmp.recycle()
    }

    private fun makeStroke(id: String, coords: List<Pair<Float, Float>>): Stroke {
        val pts = coords.mapIndexed { idx, (x, y) -> Point(x, y, idx * 16L) }
        return Stroke(
            id = id,
            points = pts,
            color = 0xFF1A1D23.toInt(),
            width = 6f,
            bounds = computeBounds(pts),
        )
    }
}
