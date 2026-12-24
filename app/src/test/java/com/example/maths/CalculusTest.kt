package com.example.maths

import com.example.graphing.MathExprNode
import com.example.graphing.MathExpressionEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** Every symbolic result is compared with a numerical one, so a wrong rule can't hide behind matching text. */
class CalculusTest {
    private val functions = listOf(
        "x^2+2", "x^3-3x+1", "sin(x)", "cos(2x)", "x*sin(x)", "sin(x^2)", "e^x", "e^(2x)", "ln(x)", "x^x", "1/x", "x/(x+1)", "sqrt(x)",
        "sqrt(x^2+1)", "tan(x)", "(x+1)^10", "2^x", "log(x)", "asin(x/3)", "atan(x)", "abs(x)", "5", "x", "3(x+1)(x+2)", "sin²(x)",
        "sin^2 x + cos^2 x", "1/(x^2+1)", "x^2 e^x", "cbrt(x)", "(2x+1)^3", "sin(x)cos(x)", "a*x^2", "x^-2", "ln(x^2+1)", "exp(-x^2)",
        "sec(x)", "root(4,x)", "x^(2/3)", "5x^4/4", "sinh(x)", "log(2,x)",
    )
    private val values = mapOf("a" to 1.7)

    private fun parse(text: String): MathExprNode = MathExpressionEvaluator.parseExpression(text).getOrThrow()
    private fun at(node: MathExprNode, x: Double) = MathExpressionEvaluator.evaluateNode(node, x, params = values)
    private fun slope(node: MathExprNode, x: Double, h: Double = 1e-5) = (at(node, x + h) - at(node, x - h)) / (2 * h)

    private fun assertClose(what: String, expected: Double, actual: Double) =
        assertTrue("$what: expected $expected but was $actual", abs(expected - actual) < 1e-4 * max(1.0, abs(expected)))

    @Test
    fun `derivatives agree with the slope of the function`() {
        for (text in functions) {
            val f = parse(text)
            val written = Calculus.derivativeText(f)
            // What is shown to the user must be readable by the app again
            val derivative = parse(written)
            for (x in listOf(0.37, 1.13, 2.4)) assertClose("d/dx $text = $written at $x", slope(f, x), at(derivative, x))
        }
    }

    @Test
    fun `antiderivatives differentiate back to the function`() {
        var found = 0
        for (text in functions) {
            val f = parse(text)
            val written = Calculus.antiderivativeText(f) ?: continue
            found++
            val integral = parse(written.ifBlank { "0" })
            for (x in listOf(0.41, 1.21)) assertClose("∫ $text = $written at $x", at(f, x), slope(integral, x))
        }
        assertTrue("only $found integrals were found", found >= 15)
    }

    @Test
    fun `definite integrals match known values`() {
        fun area(text: String, a: Double, b: Double) = parse(text).let { node -> Calculus.integrate(a, b) { at(node, it) } }
        val inf = Double.POSITIVE_INFINITY
        for ((result, expected) in listOf(
            area("x^2", 0.0, 1.0) to 1.0 / 3, area("sin(x)", 0.0, PI) to 2.0, area("exp(-x^2)", -inf, inf) to sqrt(PI),
            area("1/sqrt(x)", 0.0, 1.0) to 2.0, area("1/x^2", 1.0, inf) to 1.0, area("abs(x-3)", 0.0, 10.0) to 29.0,
            area("x", 2.0, 0.0) to -2.0, area("ln(x)", 0.0, 1.0) to -1.0,
        )) {
            assertTrue(result.converged)
            assertEquals(expected, result.value, 1e-8 * max(1.0, abs(expected)))
        }
    }

    @Test
    fun `an infinite area is reported as such`() {
        assertFalse(Calculus.integrate(0.0, 1.0) { 1 / it }.converged)
    }

    @Test
    fun `odd powers of brackets can be read back`() {
        assertNotNull(Calculus.antiderivativeText(parse("(x+1)^10")))
    }
}
