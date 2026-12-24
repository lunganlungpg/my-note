package com.example.maths

import com.example.graphing.MathExprNode
import com.example.graphing.MathExpressionEvaluator
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs

/** A calculator result: the exact fraction when there is one, and always a decimal value. */
data class ComputedValue(val exact: Rational?, val decimal: Double) {

    /** "84", "5/6", "0.125" or "1.4142135624": the form most people would write down. */
    fun display(): String {
        val fraction = exact ?: return Numbers.format(decimal)
        if (fraction.isWhole) return Numbers.formatWhole(fraction.num)
        Numbers.terminatingDecimal(fraction)?.let { return it }
        return if (fraction.den < SHOWABLE_DENOMINATOR && fraction.num.abs() < SHOWABLE_DENOMINATOR) {
            fraction.toString()
        } else {
            Numbers.format(decimal)
        }
    }

    /** A second way to read the result, such as the decimal of a fraction, or null when there is nothing to add. */
    fun alternate(): String? {
        val fraction = exact ?: return null
        if (fraction.isWhole) return null
        val main = display()
        val other = if (main.contains('/')) "≈ " + Numbers.format(decimal) else fraction.toString()
        return other.takeIf { it != main && it.length <= 24 }
    }

    private companion object {
        val SHOWABLE_DENOMINATOR: BigInteger = BigInteger.valueOf(100_000)
    }
}

object Numbers {
    /** Up to 10 significant digits, without trailing zeros; very large and small values use ×10ⁿ. */
    fun format(value: Double, significant: Int = 10): String {
        if (value.isNaN()) return "undefined"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        if (value == 0.0) return "0"
        val rounded = BigDecimal(value).round(MathContext(significant, RoundingMode.HALF_EVEN)).stripTrailingZeros()
        val exponent = rounded.precision() - rounded.scale() - 1
        return if (exponent in -6..14) {
            rounded.toPlainString()
        } else {
            val mantissa = rounded.movePointLeft(exponent).stripTrailingZeros().toPlainString()
            "$mantissa×10${superscript(exponent)}"
        }
    }

    fun formatWhole(value: BigInteger): String =
        if (value.abs().bitLength() <= 100) value.toString() else format(value.toDouble())

    /** The full decimal when it ends within 10 places, otherwise null. */
    fun terminatingDecimal(value: Rational): String? {
        var rest = value.den
        var twos = 0
        var fives = 0
        val two = BigInteger.valueOf(2)
        val five = BigInteger.valueOf(5)
        while (rest.mod(two).signum() == 0) { rest = rest.divide(two); twos++ }
        while (rest.mod(five).signum() == 0) { rest = rest.divide(five); fives++ }
        if (rest != BigInteger.ONE || maxOf(twos, fives) > 10) return null
        return BigDecimal(value.num).divide(BigDecimal(value.den)).stripTrailingZeros().toPlainString()
    }

    fun superscript(value: Int): String = value.toString().map { SUPERSCRIPTS.getValue(it) }.joinToString("")

    fun subscript(value: Int): String = value.toString().map { SUBSCRIPTS.getValue(it) }.joinToString("")

    private val SUPERSCRIPTS = "0123456789-".zip("⁰¹²³⁴⁵⁶⁷⁸⁹⁻").toMap()
    private val SUBSCRIPTS = "0123456789-".zip("₀₁₂₃₄₅₆₇₈₉₋").toMap()

    fun evaluate(node: MathExprNode, degrees: Boolean = false, values: Map<String, Double> = emptyMap()): ComputedValue {
        val exact = if (values.isEmpty()) exactValue(node) else null
        val decimal = exact?.toDouble() ?: MathExpressionEvaluator.evaluateNode(
            node = node,
            x = values["x"] ?: 0.0,
            y = values["y"] ?: 0.0,
            params = values,
            degrees = degrees,
        )
        return ComputedValue(exact, decimal)
    }

    /** Exact value of an expression built from numbers with + - × ÷, whole powers, factorials and percentages. */
    fun exactValue(node: MathExprNode): Rational? = try {
        exact(node)
    } catch (_: ArithmeticException) {
        null
    }

    private fun exact(node: MathExprNode): Rational? {
        return when (node) {
            is MathExprNode.NumberLit -> Rational.ofDecimal(node.value)
            is MathExprNode.Variable -> null
            is MathExprNode.UnaryOp -> {
                val v = exact(node.operand) ?: return null
                when (node.op) {
                    '-' -> -v
                    '%' -> v / Rational.of(100)
                    '!' -> if (v.isWhole && v.sign >= 0 && v.num <= BigInteger.valueOf(500)) factorial(v.num.toInt()) else null
                    else -> v
                }
            }
            is MathExprNode.BinaryOp -> {
                val l = exact(node.left) ?: return null
                val r = exact(node.right) ?: return null
                when (node.op) {
                    '+' -> l + r
                    '-' -> l - r
                    '*' -> l * r
                    '/' -> l / r
                    '^' -> if (r.isWhole && r.num.abs() <= BigInteger.valueOf(2000) &&
                        maxOf(l.num.bitLength(), l.den.bitLength()).toLong() * r.num.abs().toLong() <= 20_000
                    ) {
                        l.pow(r.num.toInt())
                    } else {
                        null
                    }
                    else -> null
                }
            }
            is MathExprNode.FunctionCall -> {
                val values = node.args.map { exact(it) ?: return null }
                when (node.name) {
                    "abs" -> values[0].abs()
                    "sqrt" -> exactRoot(values[0])
                    "gcd" -> if (values.all { it.isWhole }) Rational.of(values[0].num.gcd(values[1].num)) else null
                    "min" -> minOf(values[0], values[1])
                    "max" -> maxOf(values[0], values[1])
                    else -> null
                }
            }
        }
    }

    private fun exactRoot(value: Rational): Rational? {
        if (value.sign < 0) return null
        val top = wholeSqrt(value.num) ?: return null
        val bottom = wholeSqrt(value.den) ?: return null
        return Rational.of(top, bottom)
    }

    fun wholeSqrt(value: BigInteger): BigInteger? {
        if (value.signum() < 0) return null
        if (value.signum() == 0) return BigInteger.ZERO
        var guess = BigInteger.ONE.shiftLeft((value.bitLength() + 1) / 2)
        while (true) {
            val next = (guess + value / guess).shiftRight(1)
            if (next >= guess) break
            guess = next
        }
        return guess.takeIf { it * it == value }
    }

    private fun factorial(n: Int): Rational {
        var product = BigInteger.ONE
        for (i in 2..n) product = product.multiply(BigInteger.valueOf(i.toLong()))
        return Rational.of(product)
    }

    fun nearlyEqual(a: Double, b: Double, relative: Double = 1e-9): Boolean =
        a == b || abs(a - b) <= relative * maxOf(1.0, abs(a), abs(b))
}
