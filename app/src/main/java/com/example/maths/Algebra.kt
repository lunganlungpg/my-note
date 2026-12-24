package com.example.maths

import com.example.graphing.MathExprNode
import com.example.graphing.MathExprNode.BinaryOp
import com.example.graphing.MathExprNode.FunctionCall
import com.example.graphing.MathExprNode.NumberLit
import com.example.graphing.MathExprNode.UnaryOp
import com.example.graphing.MathExprNode.Variable
import java.math.BigInteger

/** Something this small algebra system can't do, with a reason a person can read. */
class NotSupported(message: String) : Exception(message)

/** coefficient · Π baseᵉˣᵖᵒⁿᵉⁿᵗ */
internal class Term(val coefficient: Rational, val factors: Map<String, Factor>) {
    val signature: String = factors.entries.sortedBy { it.key }.joinToString("*") { "${it.key}^${it.value.exponent}" }
}

internal class Factor(val base: MathExprNode, val exponent: Rational)

/**
 * Expressions as sums of simple terms: enough to tidy derivatives, integrate term by term
 * and print results the way they are written on paper.
 */
internal object Algebra {
    private const val MAX_EXPANSION = 16

    fun terms(node: MathExprNode): List<Term> = collect(expand(node))

    private fun constant(value: Rational) = Term(value, emptyMap())

    private fun single(base: MathExprNode, exponent: Rational = Rational.ONE): Term =
        Term(Rational.ONE, mapOf(print(base) to Factor(base, exponent)))

    private fun expand(node: MathExprNode): List<Term> = when (node) {
        is NumberLit -> listOf(constant(Rational.ofDecimal(node.value) ?: throw NotSupported("That number is too large")))
        is Variable -> listOf(single(node))
        is UnaryOp -> when (node.op) {
            '-' -> expand(node.operand).map { Term(-it.coefficient, it.factors) }
            '%' -> expand(node.operand).map { Term(it.coefficient / Rational.of(100), it.factors) }
            '!' -> Numbers.exactValue(node)?.let { listOf(constant(it)) } ?: throw NotSupported("Factorials need a whole number")
            else -> expand(node.operand)
        }
        is BinaryOp -> when (node.op) {
            '+' -> expand(node.left) + expand(node.right)
            '-' -> expand(node.left) + expand(node.right).map { Term(-it.coefficient, it.factors) }
            '*' -> multiply(terms(node.left), terms(node.right))
            '/' -> multiply(terms(node.left), listOf(power(terms(node.right), Rational.of(-1))))
            '^' -> expandPower(node)
            else -> throw NotSupported("Unknown operator ${node.op}")
        }
        is FunctionCall -> expandFunction(node)
    }

    private fun expandPower(node: BinaryOp): List<Term> {
        val exponent = terms(node.right)
        val constantExponent = when {
            exponent.isEmpty() -> Rational.ZERO
            exponent.size == 1 && exponent[0].factors.isEmpty() -> exponent[0].coefficient
            else -> null
        }
        if (constantExponent != null) {
            if (constantExponent.isZero) return listOf(constant(Rational.ONE))
            val base = terms(node.left)
            if (constantExponent == Rational.of(2) && base.size in 2..3 && base.all { it.isPolynomial() }) {
                return multiply(base, base)
            }
            return listOf(power(base, constantExponent))
        }
        // e^x · e^2x = e^3x would need more care; keep exponentials as single building blocks.
        return listOf(single(BinaryOp('^', toNode(terms(node.left)), toNode(exponent))))
    }

    private fun Term.isPolynomial() = factors.values.all { it.base is Variable && it.exponent.isWhole && it.exponent.sign > 0 }

    private fun expandFunction(node: FunctionCall): List<Term> {
        Numbers.exactValue(node)?.let { return listOf(constant(it)) }
        val arg = terms(node.args.last())
        return when (node.name) {
            "sqrt" -> listOf(power(arg, Rational.of(BigInteger.ONE, BigInteger.valueOf(2))))
            "cbrt" -> listOf(power(arg, Rational.of(BigInteger.ONE, BigInteger.valueOf(3))))
            "root" -> {
                val n = Numbers.exactValue(node.args[0]) ?: throw NotSupported("The root's degree must be a number")
                listOf(power(arg, Rational.ONE / n))
            }
            "exp" -> listOf(single(BinaryOp('^', Variable("e"), toNode(arg))))
            else -> listOf(single(FunctionCall(node.name, node.args.dropLast(1) + toNode(arg))))
        }
    }

    private fun multiply(a: List<Term>, b: List<Term>): List<Term> {
        if (a.size * b.size > MAX_EXPANSION && a.size > 1 && b.size > 1) {
            return listOf(times(single(toNode(a)), single(toNode(b))))
        }
        return a.flatMap { x -> b.map { y -> times(x, y) } }
    }

    private fun times(a: Term, b: Term): Term {
        val merged = LinkedHashMap(a.factors)
        for ((key, factor) in b.factors) {
            val current = merged[key]
            val exponent = if (current == null) factor.exponent else current.exponent + factor.exponent
            if (exponent.isZero) merged.remove(key) else merged[key] = Factor(factor.base, exponent)
        }
        return Term(a.coefficient * b.coefficient, merged)
    }

    private fun power(base: List<Term>, exponent: Rational): Term {
        if (base.isEmpty()) {
            if (exponent.sign < 0) throw ArithmeticException("Division by zero")
            return constant(Rational.ZERO)
        }
        val only = base.singleOrNull() ?: return single(toNode(base), exponent)
        if (exponent.isWhole && exponent.abs() <= Rational.of(60)) {
            return Term(
                only.coefficient.pow(exponent.num.toInt()),
                only.factors.mapValues { (_, f) -> Factor(f.base, f.exponent * exponent) },
            )
        }
        // √(4x) = 2√x only when the number is a perfect square; √(x²) is |x|, so keep even powers inside.
        val plain = only.factors.values.all { it.exponent == Rational.ONE }
        val number = if (exponent == Rational.of(BigInteger.ONE, BigInteger.valueOf(2))) {
            Numbers.exactValue(FunctionCall("sqrt", numberNode(only.coefficient)))
        } else {
            only.coefficient.takeIf { it == Rational.ONE }
        }
        if (plain && number != null) {
            return Term(number, only.factors.mapValues { (_, f) -> Factor(f.base, exponent) })
        }
        return single(toNode(base), exponent)
    }

    private fun collect(terms: List<Term>): List<Term> =
        terms.groupBy { it.signature }
            .map { (_, group) -> Term(group.fold(Rational.ZERO) { sum, t -> sum + t.coefficient }, group[0].factors) }
            .filterNot { it.coefficient.isZero }
            .sortedWith(compareByDescending<Term> { it.degree() }.thenBy { it.factors.size })

    private fun Term.degree(): Rational =
        factors.values.filter { it.base is Variable }.fold(Rational.ZERO) { sum, f -> sum + f.exponent }

    fun numberNode(value: Rational): MathExprNode {
        val magnitude = value.abs()
        val top = NumberLit(magnitude.num.toDouble())
        val node = if (magnitude.isWhole) top else BinaryOp('/', top, NumberLit(magnitude.den.toDouble()))
        return if (value.sign < 0) UnaryOp('-', node) else node
    }

    fun toNode(terms: List<Term>): MathExprNode {
        if (terms.isEmpty()) return NumberLit(0.0)
        return terms.map(::termNode).reduce { sum, next ->
            if (next is UnaryOp && next.op == '-') BinaryOp('-', sum, next.operand) else BinaryOp('+', sum, next)
        }
    }

    private fun termNode(term: Term): MathExprNode {
        val parts = term.factors.values.map { factor ->
            if (factor.exponent == Rational.ONE) factor.base else BinaryOp('^', factor.base, numberNode(factor.exponent))
        }
        val size = term.coefficient.abs()
        val all = if (size == Rational.ONE && parts.isNotEmpty()) parts else listOf(numberNode(size)) + parts
        val product = all.reduce { a, b -> BinaryOp('*', a, b) }
        return if (term.coefficient.sign < 0) UnaryOp('-', product) else product
    }

    // --- Writing results the way people do ---

    fun print(node: MathExprNode): String = printTerms(terms0(node))

    /** Avoids re-expanding atoms while they are being used as keys. */
    private fun terms0(node: MathExprNode): List<Term> = when (node) {
        is Variable -> listOf(Term(Rational.ONE, mapOf(node.name to Factor(node, Rational.ONE))))
        is FunctionCall -> listOf(Term(Rational.ONE, mapOf(printCall(node) to Factor(node, Rational.ONE))))
        is BinaryOp -> if (node.op == '^' && Numbers.exactValue(node.right) == null) {
            listOf(Term(Rational.ONE, mapOf(printExponential(node) to Factor(node, Rational.ONE))))
        } else {
            terms(node)
        }
        else -> terms(node)
    }

    private fun printCall(call: FunctionCall, power: Int = 1): String {
        val name = when (call.name) {
            "asin", "arcsin" -> "arcsin"
            "acos", "arccos" -> "arccos"
            "atan", "arctan" -> "arctan"
            else -> call.name
        }
        val args = call.args.joinToString(", ") { print(it) }
        if (name == "abs") return if (power == 1) "|$args|" else "|$args|${Numbers.superscript(power)}"
        return name + (if (power == 1) "" else Numbers.superscript(power)) + "($args)"
    }

    private fun printExponential(node: BinaryOp): String {
        val base = print(node.left).let { if (it.length == 1 || it.all { c -> c.isDigit() }) it else "($it)" }
        val exponent = print(node.right)
        return if (exponent.length == 1) "$base^$exponent" else "$base^($exponent)"
    }

    fun printTerms(input: List<Term>): String {
        if (input.isEmpty()) return "0"
        // "1 - x²" reads better than "-x² + 1"
        val swap = input.size == 2 && input[0].coefficient.sign < 0 && input[1].coefficient.sign > 0
        val terms = if (swap) input.asReversed() else input
        return buildString {
            terms.forEachIndexed { index, term ->
                val negative = term.coefficient.sign < 0
                append(
                    when {
                        index == 0 -> if (negative) "-" else ""
                        negative -> " - "
                        else -> " + "
                    },
                )
                append(printTerm(term))
            }
        }
    }

    private fun printTerm(term: Term): String {
        val size = term.coefficient.abs()
        val (above, below) = term.factors.values.partition { it.exponent.sign > 0 }
        val top = product(size.num, above)
        if (below.isEmpty() && size.isWhole) return top
        val inverted = below.map { Factor(it.base, -it.exponent) }
        val bottom = product(size.den, inverted)
        val pieces = inverted.size + (if (size.den == BigInteger.ONE) 0 else 1)
        return "$top/" + if (pieces > 1) "($bottom)" else bottom
    }

    private fun product(number: BigInteger, factors: List<Factor>): String {
        // Plain letters first, then brackets and roots, then functions: 2x·cos(x²)
        val ordered = factors.map { it to printFactor(it) }.sortedWith(
            compareBy({ rank(it.first) }, { it.second }),
        )
        return buildString {
            if (number != BigInteger.ONE || ordered.isEmpty()) append(number)
            var previous: Factor? = null
            for ((factor, text) in ordered) {
                val before = previous
                val needsDot = before != null && !(before.base is Variable && (factor.base is Variable || text.startsWith("("))) ||
                    before == null && isNotEmpty() && text.first().isDigit()
                if (needsDot) append('·')
                append(text)
                previous = factor
            }
        }
    }

    private fun rank(factor: Factor): Int = when (factor.base) {
        is Variable -> if (factor.exponent.isWhole) 0 else 2
        is FunctionCall -> 4
        is BinaryOp -> if (factor.base.op == '^') 3 else 1
        else -> 1
    }

    private fun printFactor(factor: Factor): String {
        val base = factor.base
        val exponent = factor.exponent
        if (base is FunctionCall && exponent.isWhole) return printCall(base, exponent.num.toInt())
        val isExponential = base is BinaryOp && base.op == '^' && Numbers.exactValue(base.right) == null
        val text = when {
            base is Variable -> if (base.name == "pi") "π" else base.name
            base is FunctionCall -> printCall(base)
            isExponential -> printExponential(base as BinaryOp)
            else -> "(${print(base)})"
        }
        return when {
            exponent == Rational.ONE -> text
            exponent == Rational.of(BigInteger.ONE, BigInteger.valueOf(2)) ->
                if (base is Variable) "√$text" else "√" + if (text.startsWith("(")) text else "($text)"
            exponent.isWhole -> (if (isExponential) "($text)" else text) + Numbers.superscript(exponent.num.toInt())
            else -> (if (isExponential) "($text)" else text) + "^($exponent)"
        }
    }
}
