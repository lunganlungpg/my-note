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
