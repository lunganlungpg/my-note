package com.example.maths

import com.example.converter.UnitCategory
import com.example.converter.UnitConversionEngine
import com.example.graphing.EquationParseResult
import com.example.graphing.GraphViewport
import com.example.graphing.GraphViewportMath
import com.example.graphing.MathExpressionEvaluator
import com.example.graphing.ParsedPlotEquation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class UnitsAndGraphsTest {
    private fun convert(v: Double, from: String, to: String, category: UnitCategory) = UnitConversionEngine.convert(v, from, to, category)!!

    @Test
    fun `known conversions`() {
        assertEquals(1.609344, convert(1.0, "mi", "km", UnitCategory.LENGTH), 1e-12)
        assertEquals(37.0, convert(98.6, "f", "c", UnitCategory.TEMPERATURE), 1e-9)
        assertEquals(4046.8564224, convert(1.0, "acre", "m2", UnitCategory.AREA), 1e-9)
        assertEquals(3.785411784, convert(1.0, "gal", "l", UnitCategory.VOLUME), 1e-12)
        assertEquals(3600.0, convert(1.0, "kwh", "kj", UnitCategory.ENERGY), 1e-9)
        assertEquals(1073.741824, convert(1.0, "gib", "mb", UnitCategory.DATA), 1e-9)
    }

    @Test
    fun `every conversion can be undone`() {
        for (category in UnitCategory.entries) {
            val units = UnitConversionEngine.unitsFor(category)
            assertEquals("unit names in $category must be unique", units.size, units.map { it.id }.toSet().size)
            for (x in units) for (y in units) assertEquals("$x and $y", 7.0, convert(convert(7.0, x.id, y.id, category), y.id, x.id, category), 1e-9)
        }
    }

    private fun y(equation: String, x: Double): Double? {
        val parsed = MathExpressionEvaluator.parseEquation(equation) as EquationParseResult.Success
        return MathExpressionEvaluator.evaluateExplicitY(parsed.equation as ParsedPlotEquation.ExplicitY, x)
    }

    @Test
    fun `odd roots of negative numbers are real`() {
        assertEquals(-2.0, y("y = x^(1/3)", -8.0)!!, 1e-12)
        assertEquals(4.0, y("y = x^(2/3)", -8.0)!!, 1e-12)
        assertEquals(-8.0, y("y = x^(3/5)", -32.0)!!, 1e-9)
        assertNull(y("y = x^0.5", -4.0))
        assertNull(y("y = x^pi", -2.0))
        assertEquals(-4.0, y("y = -x^2", 2.0)!!, 0.0)
    }

    @Test
    fun `equations of every kind are understood`() {
        fun kind(text: String) = (MathExpressionEvaluator.parseEquation(text) as? EquationParseResult.Success)?.equation
        assertTrue(kind("y = 2sin(x)") is ParsedPlotEquation.ExplicitY)
        assertTrue(kind("x² − 3") is ParsedPlotEquation.ExplicitY)
        assertTrue(kind("x = 4") is ParsedPlotEquation.VerticalX)
        assertTrue(kind("x^2 + y^2 = 16") is ParsedPlotEquation.ImplicitCurve)
        assertEquals(setOf("a", "k"), kind("y = a*sin(k*x)")!!.parameters.toSet())
        assertTrue(MathExpressionEvaluator.parseEquation("y = ((x") is EquationParseResult.Error)
    }

    @Test
    fun `roots and turning points are found`() {
        val parsed = (MathExpressionEvaluator.parseEquation("y = x^2 - 4") as EquationParseResult.Success).equation as ParsedPlotEquation.ExplicitY
        val points = MathExpressionEvaluator.findKeyPointsInRange(parsed, -8.0, 8.0, emptyMap())
        for ((x, y) in listOf(-2.0 to 0.0, 2.0 to 0.0, 0.0 to -4.0)) {
            assertTrue("($x, $y) in $points", points.any { abs(it.x - x) < 1e-3 && abs(it.y - y) < 1e-3 })
        }
    }

    @Test
    fun `zooming keeps the point under the fingers still`() {
        val before = GraphViewport()
        val w = 900f
        val h = 700f
        fun worldAt(v: GraphViewport) = GraphViewportMath.screenToWorld(240f, 510f, GraphViewportMath.computeVisibleBounds(v, w, h), w, h)
        val after = GraphViewportMath.zoomViewportAroundScreenPoint(before, 2.4, 240f, 510f, w, h)
        val (ax, ay) = worldAt(before)
        val (bx, by) = worldAt(after)
        assertTrue(hypot(ax - bx, ay - by) < 1e-6)
    }
}
