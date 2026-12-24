package com.example.maths

import com.example.graphing.MathExprNode
import com.example.graphing.MathExprNode.BinaryOp
import com.example.graphing.MathExprNode.FunctionCall
import com.example.graphing.MathExprNode.NumberLit
import com.example.graphing.MathExprNode.UnaryOp
import com.example.graphing.MathExprNode.Variable
import kotlin.math.abs

data class NumericIntegral(val value: Double, val error: Double, val converged: Boolean)

object Calculus {

    /** d/dx as text, e.g. "2x·cos(x²)". Throws [NotSupported] when there is no formula for it. */
    fun derivativeText(node: MathExprNode, variable: String = "x"): String =
        Algebra.printTerms(Algebra.terms(derivative(node, variable)))

    fun derivative(node: MathExprNode, x: String): MathExprNode {
        if (!dependsOn(node, x)) return NumberLit(0.0)
        return when (node) {
            is NumberLit -> NumberLit(0.0)
            is Variable -> NumberLit(1.0)
            is UnaryOp -> when (node.op) {
                '!' -> throw NotSupported("A factorial of $x has no derivative")
                else -> UnaryOp(node.op, derivative(node.operand, x))
            }
            is BinaryOp -> {
                val u = node.left
                val v = node.right
                when (node.op) {
                    '+', '-' -> BinaryOp(node.op, derivative(u, x), derivative(v, x))
                    '*' -> sum(times(derivative(u, x), v), times(u, derivative(v, x)))
                    '/' -> if (!dependsOn(v, x)) {
                        BinaryOp('/', derivative(u, x), v)
                    } else {
                        BinaryOp(
                            '/',
                            BinaryOp('-', times(derivative(u, x), v), times(u, derivative(v, x))),
                            BinaryOp('^', v, NumberLit(2.0)),
                        )
                    }
                    '^' -> when {
                        !dependsOn(v, x) -> times(times(v, BinaryOp('^', u, BinaryOp('-', v, NumberLit(1.0)))), derivative(u, x))
                        !dependsOn(u, x) -> times(times(node, naturalLog(u)), derivative(v, x))
                        else -> times(node, sum(times(derivative(v, x), naturalLog(u)), times(v, BinaryOp('/', derivative(u, x), u))))
                    }
                    else -> throw NotSupported("Unknown operator ${node.op}")
                }
            }
            is FunctionCall -> derivativeOfCall(node, x)
        }
    }

    private fun naturalLog(node: MathExprNode): MathExprNode =
        if (node is Variable && node.name == "e") NumberLit(1.0) else FunctionCall("ln", node)

    private fun derivativeOfCall(call: FunctionCall, x: String): MathExprNode {
        val u = call.args.last()
        if (call.args.size == 2 && dependsOn(call.args[0], x)) throw NotSupported("${call.name} with $x in its first value has no simple derivative")
        val inner = derivative(u, x)
        fun f(name: String) = FunctionCall(name, u)
        val one = NumberLit(1.0)
        val square = BinaryOp('^', u, NumberLit(2.0))
        val outer: MathExprNode = when (call.name) {
            "sin" -> f("cos")
            "cos" -> UnaryOp('-', f("sin"))
            "tan" -> BinaryOp('^', f("sec"), NumberLit(2.0))
            "sec" -> times(f("sec"), f("tan"))
            "csc" -> UnaryOp('-', times(f("csc"), f("cot")))
            "cot" -> UnaryOp('-', BinaryOp('^', f("csc"), NumberLit(2.0)))
            "asin", "arcsin" -> BinaryOp('/', one, FunctionCall("sqrt", BinaryOp('-', one, square)))
            "acos", "arccos" -> UnaryOp('-', BinaryOp('/', one, FunctionCall("sqrt", BinaryOp('-', one, square))))
            "atan", "arctan" -> BinaryOp('/', one, BinaryOp('+', square, one))
            "sinh" -> f("cosh")
            "cosh" -> f("sinh")
            "tanh" -> BinaryOp('/', one, BinaryOp('^', f("cosh"), NumberLit(2.0)))
            "ln" -> BinaryOp('/', one, u)
            "log", "log10" -> BinaryOp('/', one, times(u, FunctionCall("ln", if (call.args.size == 2) call.args[0] else NumberLit(10.0))))
            "log2" -> BinaryOp('/', one, times(u, FunctionCall("ln", NumberLit(2.0))))
            "exp" -> call
            "sqrt" -> BinaryOp('/', one, times(NumberLit(2.0), call))
            "cbrt" -> return derivative(BinaryOp('^', u, BinaryOp('/', one, NumberLit(3.0))), x)
            "root" -> return derivative(BinaryOp('^', u, BinaryOp('/', one, call.args[0])), x)
            "abs" -> BinaryOp('/', u, f("abs"))
            else -> throw NotSupported("${call.name} has no derivative formula")
        }
        return times(outer, inner)
    }

    private fun times(a: MathExprNode, b: MathExprNode): MathExprNode = when {
        isNumber(a, 0.0) || isNumber(b, 0.0) -> NumberLit(0.0)
        isNumber(a, 1.0) -> b
        isNumber(b, 1.0) -> a
        else -> BinaryOp('*', a, b)
    }

    private fun sum(a: MathExprNode, b: MathExprNode): MathExprNode = when {
        isNumber(a, 0.0) -> b
        isNumber(b, 0.0) -> a
        else -> BinaryOp('+', a, b)
    }

    private fun isNumber(node: MathExprNode, value: Double) = node is NumberLit && node.value == value

    fun dependsOn(node: MathExprNode, x: String): Boolean = when (node) {
        is NumberLit -> false
        is Variable -> node.name == x
        is UnaryOp -> dependsOn(node.operand, x)
        is BinaryOp -> dependsOn(node.left, x) || dependsOn(node.right, x)
        is FunctionCall -> node.args.any { dependsOn(it, x) }
    }

    /** ∫ f dx term by term, e.g. "x³/3 + ln|x| + C", or null when a term needs a harder technique. */
    fun antiderivativeText(node: MathExprNode, variable: String = "x"): String? {
        val pieces = Algebra.terms(node).map { integrateTerm(it, variable) ?: return null }
        if (pieces.isEmpty()) return "C"
        val total = pieces.reduce { a, b -> BinaryOp('+', a, b) }
        return Algebra.printTerms(Algebra.terms(total)) + " + C"
    }

    private fun integrateTerm(term: Term, x: String): MathExprNode? {
        val (moving, fixed) = term.factors.values.partition { dependsOn(it.base, x) }
        val constant = fixed.fold(Algebra.numberNode(term.coefficient)) { acc, f ->
            BinaryOp('*', acc, BinaryOp('^', f.base, Algebra.numberNode(f.exponent)))
        }
        val factor = moving.singleOrNull() ?: return if (moving.isEmpty()) BinaryOp('*', constant, Variable(x)) else null
        val base = factor.base
        val n = factor.exponent
        val integral: MathExprNode = if (base is FunctionCall && base.args.size == 1 || base is BinaryOp && base.op == '^') {
            val inside = if (base is FunctionCall) base.arg else (base as BinaryOp).right
            val slope = Numbers.exactValue(Algebra.toNode(Algebra.terms(derivative(inside, x)))) ?: return null
            if (slope.isZero) return null
            fun f(name: String) = FunctionCall(name, inside)
            val outer: MathExprNode = when {
                base is BinaryOp && n == Rational.ONE && !dependsOn(base.left, x) -> BinaryOp('/', base, naturalLog(base.left))
                base !is FunctionCall -> return null
                n == Rational.ONE -> when (base.name) {
                    "sin" -> UnaryOp('-', f("cos"))
                    "cos" -> f("sin")
                    "tan" -> UnaryOp('-', FunctionCall("ln", FunctionCall("abs", f("cos"))))
                    "sinh" -> f("cosh")
                    "cosh" -> f("sinh")
                    "ln" -> BinaryOp('-', BinaryOp('*', inside, f("ln")), inside)
                    "log", "log10" -> BinaryOp(
                        '/',
                        BinaryOp('-', BinaryOp('*', inside, f("ln")), inside),
                        FunctionCall("ln", NumberLit(10.0)),
                    )
                    else -> return null
                }
                n == Rational.of(2) && base.name == "sec" -> f("tan")
                n == Rational.of(-2) && base.name == "cos" -> f("tan")
                else -> return null
            }
            BinaryOp('/', outer, Algebra.numberNode(slope))
        } else {
            // (ax + b)ⁿ, which includes plain powers of x
            val slope = Numbers.exactValue(Algebra.toNode(Algebra.terms(derivative(base, x)))) ?: return null
            if (slope.isZero) return null
            val grown = n + Rational.ONE
            val power = if (grown.isZero) {
                FunctionCall("ln", FunctionCall("abs", base))
            } else {
                BinaryOp('/', BinaryOp('^', base, Algebra.numberNode(grown)), Algebra.numberNode(grown))
            }
            BinaryOp('/', power, Algebra.numberNode(slope))
        }
        return BinaryOp('*', constant, integral)
    }

    /** Definite integral by adaptive 15-point Gauss–Kronrod quadrature. Either limit may be infinite. */
    fun integrate(a: Double, b: Double, f: (Double) -> Double): NumericIntegral {
        if (a == b) return NumericIntegral(0.0, 0.0, true)
        if (a > b) return integrate(b, a, f).let { it.copy(value = -it.value) }
        if (a.isInfinite() || b.isInfinite()) {
            // x = t / (1 - t²) maps (-1, 1) onto the whole line
            fun toT(x: Double): Double = when {
                x == Double.POSITIVE_INFINITY -> 1.0
                x == Double.NEGATIVE_INFINITY -> -1.0
                x == 0.0 -> 0.0
                else -> (-1.0 + kotlin.math.sqrt(1.0 + 4.0 * x * x)) / (2.0 * x)
            }
            return integrate(toT(a), toT(b)) { t ->
                val gap = 1.0 - t * t
                if (gap <= 0.0) 0.0 else f(t / gap) * (1.0 + t * t) / (gap * gap)
            }
        }

        class Piece(val lo: Double, val hi: Double, val value: Double, val error: Double)

        fun measure(lo: Double, hi: Double): Piece {
            val centre = 0.5 * (lo + hi)
            val half = 0.5 * (hi - lo)
            var kronrod = 0.0
            var gauss = 0.0
            for (i in KRONROD_NODES.indices) {
                val dx = half * KRONROD_NODES[i]
                val pair = if (i == KRONROD_NODES.lastIndex) f(centre) else f(centre - dx) + f(centre + dx)
                kronrod += KRONROD_WEIGHTS[i] * pair
                if (i % 2 == 1) gauss += GAUSS_WEIGHTS[i / 2] * pair
            }
            return Piece(lo, hi, kronrod * half, abs(kronrod - gauss) * half)
        }

        val queue = java.util.PriorityQueue<Piece>(64) { p, q -> compareValues(q.error, p.error) }
        val first = measure(a, b)
        queue.add(first)
        var value = first.value
        var error = first.error
        var splits = 0
        while (error > maxOf(1e-12, 1e-10 * abs(value)) && splits < 4000 && value.isFinite()) {
            val worst = queue.poll() ?: break
            val middle = 0.5 * (worst.lo + worst.hi)
            if (middle <= worst.lo || middle >= worst.hi) break
            val left = measure(worst.lo, middle)
            val right = measure(middle, worst.hi)
            queue.add(left)
            queue.add(right)
            value += left.value + right.value - worst.value
            error += left.error + right.error - worst.error
            splits++
        }
        val total = queue.sumOf { it.value }
        val uncertainty = queue.sumOf { it.error }
        return NumericIntegral(total, uncertainty, total.isFinite() && uncertainty <= 1e-6 * maxOf(1.0, abs(total)))
    }

    private val KRONROD_NODES = doubleArrayOf(
        0.991455371120812639206854697526329, 0.949107912342758524526189684047851, 0.864864423359769072789712788640926,
        0.741531185599394439863864773280788, 0.586087235467691130294144691693013, 0.405845151377397166906606412076961,
        0.207784955007898467600689403773245, 0.0,
    )
    private val KRONROD_WEIGHTS = doubleArrayOf(
        0.022935322010529224963732008058970, 0.063092092629978553290700663189204, 0.104790010322250183839876322541518,
        0.140653259715525918745189590510238, 0.169004726639267902826583426598550, 0.190350578064785409913256402421014,
        0.204432940075298892414161999234649, 0.209482141084727828012999174891714,
    )
    private val GAUSS_WEIGHTS = doubleArrayOf(
        0.129484966168869693270611432679082, 0.279705391489276667901467771423780, 0.381830050505118944950369775488975,
        0.417959183673469387755102040816327,
    )
}
