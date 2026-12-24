package com.example.maths

import com.example.graphing.MathExpressionEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NumbersAndChecksTest {
    private fun shown(text: String, degrees: Boolean = false) =
        Numbers.evaluate(MathExpressionEvaluator.parseExpression(text).getOrThrow(), degrees).display()

    @Test
    fun `sums are exact where they can be`() {
        for ((sum, answer) in listOf(
            "12*7" to "84", "1/2+1/3" to "5/6", "0.1+0.2" to "0.3", "2^10" to "1024", "5!" to "120", "sqrt(16)" to "4", "15%*80" to "12",
            "1/3" to "1/3", "7/8" to "0.875", "100!/98!" to "9900", "-2^2" to "-4", "2(3+4)" to "14", "root(3,27)" to "3", "|3-7|" to "4",
            "√(9)+1" to "4", "2^-2" to "0.25", "999999999999*999999999999" to "999999999998000000000001", "log(2,8)" to "3", "7×8" to "56", "6÷4" to "1.5",
        )) assertEquals(sum, answer, shown(sum))
        assertTrue(shown("sqrt(2)").startsWith("1.41421356"))
        assertEquals("undefined", shown("1/0"))
    }

    @Test
    fun `angles follow the setting`() {
        assertEquals("0.5", shown("sin(30)", degrees = true))
        assertEquals("30", shown("sin⁻¹(0.5)", degrees = true))
        assertEquals("1", shown("sin²(20)+cos²(20)", degrees = true))
    }

    @Test
    fun `unfinished input is an error, not a crash`() {
        for (text in listOf("((2", "2*", "", "sin(", "^2", "5+)", ")".repeat(300), "(".repeat(5000))) {
            assertTrue(text.take(20), MathExpressionEvaluator.parseExpression(text).isFailure)
        }
    }

    @Test
    fun `answers from the AI are checked`() {
        fun verdict(expression: String, answer: String) = AnswerCheck.check(expression, answer)
        for ((expression, answer) in listOf(
            "12*7" to "84", "2/3" to "0.667", "1/2+1/3" to "5/6", "987654*123456" to "121,931,812,224", "sqrt(2)" to "√2", "sqrt(2)" to "1.41",
            "2*x+3=7" to "x = 2", "x^2-5*x+6=0" to "x = 2, 3", "x^2-x-1=0" to "x = (1 ± √5)/2", "x^2-5x+6=0" to "x₁ = 2, x₂ = 3",
            "x^2=9" to "x = ±3", "e^x=5" to "x = ln(5)", "x^2+x+1=0" to "no real solution", "3x=2" to "x = 0.67", "6.02e3*2" to "1.204×10⁴",
        )) assertEquals("$expression → $answer", AnswerCheck.Verdict.Correct::class, verdict(expression, answer)::class)

        for ((expression, answer, right) in listOf(
            Triple("12*7", "86", "84"), Triple("1/2+1/3", "2/5", "5/6"), Triple("10/4", "2", "2.5"), Triple("2x+3=7", "x = 3", "x = 2"),
            Triple("x^2-5x+6=0", "x = 2", "x = 2, 3"), Triple("x^2-4=0", "no real solutions", "x = -2, 2"), Triple("x^2=2", "x = 1.41", "x = ±√2"),
        )) assertEquals("$expression → $answer", AnswerCheck.Verdict.Wrong(right), verdict(expression, answer))

        // When the phone can't be sure it says nothing
        for ((expression, answer) in listOf("sin(30)" to "0.5", "d/dx x^2" to "2x", "a*b" to "ab", "" to "4", "3+4" to "x", "3*x+2*y=5" to "x=1")) {
            assertEquals("$expression → $answer", AnswerCheck.Verdict.NotCheckable::class, verdict(expression, answer)::class)
        }
    }
}
