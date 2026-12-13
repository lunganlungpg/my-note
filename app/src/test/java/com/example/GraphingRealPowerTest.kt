package com.example

import com.example.graphing.EquationParseResult
import com.example.graphing.MathExpressionEvaluator
import com.example.graphing.ParsedPlotEquation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Odd roots of negative numbers are real, so their graphs must not lose the left half. */
class GraphingRealPowerTest {
    private fun y(equation: String, x: Double): Double? {
        val parsed = MathExpressionEvaluator.parseEquation(equation) as EquationParseResult.Success
        return MathExpressionEvaluator.evaluateExplicitY(parsed.equation as ParsedPlotEquation.ExplicitY, x)
    }

    @Test
    fun oddRootsOfNegativeNumbersAreReal() {
        assertEquals(-2.0, y("y = x^(1/3)", -8.0)!!, 1e-12)
        assertEquals(4.0, y("y = x^(2/3)", -8.0)!!, 1e-12)
        assertEquals(-0.5, y("y = x^(-1/3)", -8.0)!!, 1e-12)
        assertEquals(-8.0, y("y = x^(3/5)", -32.0)!!, 1e-9)
    }

    @Test
    fun evenRootsOfNegativeNumbersStayUndefined() {
        assertNull(y("y = x^0.5", -4.0))
        assertNull(y("y = x^(1/2)", -4.0))
        assertNull(y("y = x^pi", -2.0))
    }

    @Test
    fun ordinaryPowersAreUnchanged() {
        assertEquals(-8.0, y("y = x^3", -2.0)!!, 0.0)
        assertEquals(0.25, y("y = x^-2", -2.0)!!, 0.0)
        assertEquals(-4.0, y("y = -x^2", 2.0)!!, 0.0)
    }
}
