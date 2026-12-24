package com.example.maths

import java.math.BigInteger
import kotlin.math.abs

/** An exact fraction, always in lowest terms with a positive denominator. */
class Rational private constructor(val num: BigInteger, val den: BigInteger) : Comparable<Rational> {

    val isZero: Boolean get() = num.signum() == 0
    val isWhole: Boolean get() = den == BigInteger.ONE
    val sign: Int get() = num.signum()

    operator fun plus(o: Rational) = of(num * o.den + o.num * den, den * o.den)
    operator fun minus(o: Rational) = of(num * o.den - o.num * den, den * o.den)
    operator fun times(o: Rational) = of(num * o.num, den * o.den)
    operator fun div(o: Rational) = of(num * o.den, den * o.num)
    operator fun unaryMinus() = Rational(num.negate(), den)
    fun abs() = Rational(num.abs(), den)

    fun pow(exponent: Int): Rational = if (exponent >= 0) {
        Rational(num.pow(exponent), den.pow(exponent))
    } else {
        of(den.pow(-exponent), num.pow(-exponent))
    }

    override fun compareTo(other: Rational): Int = (num * other.den).compareTo(other.num * den)

    fun toDouble(): Double {
        val direct = num.toDouble() / den.toDouble()
        if (direct.isFinite()) return direct
        // Both parts can overflow a Double while their ratio does not.
        val shift = maxOf(num.bitLength(), den.bitLength()) - 1000
        return num.shiftRight(shift).toDouble() / den.shiftRight(shift).toDouble()
    }

    override fun equals(other: Any?) = other is Rational && other.num == num && other.den == den
    override fun hashCode() = 31 * num.hashCode() + den.hashCode()
    override fun toString() = if (isWhole) num.toString() else "$num/$den"

    companion object {
        val ZERO = Rational(BigInteger.ZERO, BigInteger.ONE)
        val ONE = Rational(BigInteger.ONE, BigInteger.ONE)

        fun of(value: Long) = Rational(BigInteger.valueOf(value), BigInteger.ONE)

        fun of(num: BigInteger, den: BigInteger = BigInteger.ONE): Rational {
            if (den.signum() == 0) throw ArithmeticException("Division by zero")
            val divisor = num.gcd(den).let { if (den.signum() < 0) it.negate() else it }
            return Rational(num / divisor, den / divisor)
        }

        /** Exact value of a decimal as it was typed: 0.1 becomes 1/10, not its binary approximation. */
        fun ofDecimal(value: Double): Rational? {
            if (!value.isFinite()) return null
            val decimal = java.math.BigDecimal(value.toString()).stripTrailingZeros()
            if (abs(decimal.scale()) > 400) return null
            return if (decimal.scale() <= 0) {
                of(decimal.toBigIntegerExact())
            } else {
                of(decimal.unscaledValue(), BigInteger.TEN.pow(decimal.scale()))
            }
        }

        /** Reads "3", "-2.5" or "7/4". */
        fun parse(text: String): Rational? {
            val clean = text.trim().replace("−", "-").replace(",", "")
            val parts = clean.split("/")
            if (parts.size > 2) return null
            val top = runCatching { java.math.BigDecimal(parts[0].trim()) }.getOrNull() ?: return null
            val bottom = if (parts.size == 2) {
                runCatching { java.math.BigDecimal(parts[1].trim()) }.getOrNull() ?: return null
            } else {
                java.math.BigDecimal.ONE
            }
            if (bottom.signum() == 0 || top.precision() > 60 || abs(top.scale()) > 60 || abs(bottom.scale()) > 60) return null
            return fromDecimal(top) / fromDecimal(bottom)
        }

        private fun fromDecimal(value: java.math.BigDecimal): Rational =
            if (value.scale() <= 0) of(value.toBigIntegerExact()) else of(value.unscaledValue(), BigInteger.TEN.pow(value.scale()))
    }
}
