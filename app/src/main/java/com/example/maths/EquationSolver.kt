package com.example.maths

import com.example.graphing.MathExprNode
import com.example.graphing.MathExprNode.BinaryOp
import com.example.graphing.MathExprNode.FunctionCall
import com.example.graphing.MathExprNode.NumberLit
import com.example.graphing.MathExprNode.UnaryOp
import com.example.graphing.MathExprNode.Variable
import com.example.graphing.MathExpressionEvaluator
import java.math.BigInteger
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * @param answers every solution, e.g. ["x = 2", "x = 3"].
 * @param notes short working, in order.
 * @param short the usual way to write the answer when that isn't just the list, e.g. "x = (1 ± √5)/2".
 */
data class Solution(val answers: List<String>, val notes: List<String> = emptyList(), val short: String? = null) {
    /** One line for the notebook: "x = 2, 3" */
    fun inline(): String {
        if (short != null) return short
        val prefixes = answers.map { it.substringBefore(" = ", "") }.distinct()
        return if (answers.size > 1 && prefixes.size == 1 && prefixes[0].isNotEmpty()) {
            "${prefixes[0]} = " + answers.joinToString(", ") { it.substringAfter(" = ") }
        } else {
            answers.joinToString(",  ")
        }
    }
}

object EquationSolver {
    private const val MAX_DEGREE = 12
    private const val SEARCH_LIMIT = 1000.0

    /** One line is solved for its unknown; several lines are solved together as a linear system. */
    fun solve(input: String): Result<Solution> = runCatching {
        val lines = input.lines().flatMap { it.split(';') }.map { it.trim() }.filter { it.isNotEmpty() }
        when (lines.size) {
            0 -> throw NotSupported("Type an equation such as x^2 - 5x + 6 = 0")
            1 -> solveOne(lines[0])
            else -> solveSystem(lines)
        }
    }

    private fun difference(line: String): MathExprNode {
        val sides = line.split('=')
        if (sides.size > 2) throw NotSupported("Use one '=' per line: $line")
        val left = MathExpressionEvaluator.parseExpression(sides[0]).getOrElse { throw NotSupported(it.message ?: "Check $line") }
        if (sides.size == 1) return left
        val right = MathExpressionEvaluator.parseExpression(sides[1]).getOrElse { throw NotSupported(it.message ?: "Check $line") }
        return BinaryOp('-', left, right)
    }

    private fun solveOne(line: String): Solution {
        val node = difference(line)
        val unknowns = MathExpressionEvaluator.unknownsIn(node)
        val x = unknowns.singleOrNull() ?: if (unknowns.isEmpty()) {
            val value = Numbers.evaluate(node).decimal
            return Solution(listOf(if (abs(value) < 1e-9) "Always true" else "Never true"))
        } else {
            return rearrange(node, unknowns)
        }
        val polynomial = toPolynomial(node, x)
        return if (polynomial != null) solvePolynomial(polynomial, x) else searchRoots(node, x)
    }

    /** With several letters, make the first one that appears linearly the subject. */
    private fun rearrange(node: MathExprNode, unknowns: Set<String>): Solution {
        val order = unknowns.sortedByDescending { if (it == "y") "~" else it }
        for (letter in order) {
            val slope = Calculus.derivative(node, letter)
            if (Calculus.dependsOn(slope, letter)) {
                if (Algebra.terms(slope).any { t -> t.factors.values.any { Calculus.dependsOn(it.base, letter) } }) continue
            }
            val rest = substitute(node, letter, NumberLit(0.0))
            val subject = UnaryOp('-', BinaryOp('/', rest, slope))
            return Solution(listOf("$letter = " + Algebra.printTerms(Algebra.terms(subject))))
        }
        throw NotSupported("There are ${unknowns.size} unknowns. Add one equation per line to solve them together.")
    }

    private fun substitute(node: MathExprNode, name: String, value: MathExprNode): MathExprNode = when (node) {
        is NumberLit -> node
        is Variable -> if (node.name == name) value else node
        is UnaryOp -> UnaryOp(node.op, substitute(node.operand, name, value))
        is BinaryOp -> BinaryOp(node.op, substitute(node.left, name, value), substitute(node.right, name, value))
        is FunctionCall -> FunctionCall(node.name, node.args.map { substitute(it, name, value) })
    }

    // --- Polynomials ---

    /** Coefficients from the constant term upwards, or null when [node] is not a polynomial in [x]. */
    fun toPolynomial(node: MathExprNode, x: String): List<Rational>? {
        val result = polynomial(node, x) ?: return null
        return result.dropLastWhile { it.isZero }.ifEmpty { listOf(Rational.ZERO) }
    }

    private fun polynomial(node: MathExprNode, x: String): List<Rational>? {
        if (!Calculus.dependsOn(node, x)) return Numbers.exactValue(node)?.let { listOf(it) }
        return when (node) {
            is Variable -> listOf(Rational.ZERO, Rational.ONE)
            is UnaryOp -> polynomial(node.operand, x)?.map { if (node.op == '-') -it else if (node.op == '%') it / Rational.of(100) else return null }
            is BinaryOp -> {
                val a = polynomial(node.left, x) ?: return null
                when (node.op) {
                    '+', '-' -> {
                        val b = polynomial(node.right, x) ?: return null
                        List(maxOf(a.size, b.size)) { i ->
                            val p = a.getOrElse(i) { Rational.ZERO }
                            val q = b.getOrElse(i) { Rational.ZERO }
                            if (node.op == '+') p + q else p - q
                        }
                    }
                    '*' -> multiply(a, polynomial(node.right, x) ?: return null)
                    '/' -> {
                        val b = polynomial(node.right, x)?.singleOrNull()?.takeUnless { it.isZero } ?: return null
                        a.map { it / b }
                    }
                    '^' -> {
                        val n = polynomial(node.right, x)?.singleOrNull()?.takeIf { it.isWhole && it.sign >= 0 } ?: return null
                        if (n > Rational.of(MAX_DEGREE.toLong()) || (a.size - 1) * n.num.toInt() > MAX_DEGREE) return null
                        var product = listOf(Rational.ONE)
                        repeat(n.num.toInt()) { product = multiply(product, a) ?: return null }
                        product
                    }
                    else -> null
                }
            }
            else -> null
        }
    }

    private fun multiply(a: List<Rational>, b: List<Rational>): List<Rational>? {
        if (a.size + b.size - 2 > MAX_DEGREE) return null
        val out = MutableList(a.size + b.size - 1) { Rational.ZERO }
        for (i in a.indices) for (j in b.indices) out[i + j] = out[i + j] + a[i] * b[j]
        return out
    }

    fun solvePolynomial(coefficients: List<Rational>, x: String): Solution {
        val degree = coefficients.size - 1
        if (degree == 0) return Solution(listOf(if (coefficients[0].isZero) "True for every $x" else "No solution"))
        val notes = mutableListOf<String>()
        val roots = polynomialRoots(coefficients)
        if (degree == 2) {
            val (c, b, a) = coefficients
            val discriminant = b * b - Rational.of(4) * a * c
            notes += "Discriminant b² - 4ac = ${ComputedValue(discriminant, discriminant.toDouble()).display()}"
            if (discriminant.sign < 0) notes += "It is negative, so there are no real solutions"
        }
        if (degree >= 2 && roots.isNotEmpty() && roots.all { it.exact != null }) notes += "Factors: " + factored(coefficients, roots, x)
        val real = roots.filter { it.im == 0.0 }
        if (real.any { it.exact == null && it.text.contains('√') }) {
            notes += "$x ≈ " + real.map { it.re }.distinct().joinToString(", ") { Numbers.format(it, 6) }
        }
        val repeated = roots.groupBy { it.text }.filter { it.value.size > 1 }
        for ((text, same) in repeated) notes += "$x = $text counts ${if (same.size == 2) "twice" else "${same.size} times"}"
        val complex = roots.filter { it.im != 0.0 }
        if (complex.isNotEmpty()) notes += (if (real.isEmpty()) "Complex solutions: " else "Also complex: ") + complex.joinToString(", ") { it.text }
        return Solution(roots.map { "$x = ${it.text}" }.distinct(), notes, short(coefficients, roots, x))
    }

    /** @param text exact where possible, without decimals. */
    class Root(val text: String, val exact: Rational?, val re: Double, val im: Double)

    /** Every root with multiplicity: exact fractions and surds where possible, decimals otherwise. */
    fun polynomialRoots(coefficients: List<Rational>): List<Root> {
        var rest = coefficients
        val exact = mutableListOf<Root>()
        while (rest.size > 3 || (rest.size == 3 && hasRationalRoot(rest)) || rest.size == 2) {
            val root = rationalRoot(rest) ?: break
            exact += Root(ComputedValue(root, root.toDouble()).let { v -> if (v.exact!!.isWhole) v.display() else root.toString() }, root, root.toDouble(), 0.0)
            rest = divideByRoot(rest, root)
        }
        val others = when {
            rest.size <= 1 -> emptyList()
            rest.size == 3 -> quadraticRoots(rest)
            else -> numericRoots(rest.map { it.toDouble() })
        }
        return (exact + others).sortedWith(compareBy<Root> { abs(it.im) > 0 }.thenBy { it.re }.thenByDescending { it.im })
    }

    private fun hasRationalRoot(c: List<Rational>): Boolean {
        val d = c[1] * c[1] - Rational.of(4) * c[2] * c[0]
        return d.sign >= 0 && Numbers.wholeSqrt(d.num) != null && Numbers.wholeSqrt(d.den) != null
    }

    private fun rationalRoot(c: List<Rational>): Rational? {
        if (c[0].isZero) return Rational.ZERO
        if (c.size == 2) return -c[0] / c[1]
        val scale = c.fold(BigInteger.ONE) { acc, r -> acc / acc.gcd(r.den) * r.den }
        val whole = c.map { (it * Rational.of(scale)).num }
        val shared = whole.fold(BigInteger.ZERO) { acc, v -> acc.gcd(v) }
        val tops = divisors(whole.first() / shared) ?: return null
        val bottoms = divisors(whole.last() / shared) ?: return null
        for (q in bottoms) for (p in tops) {
            val candidate = Rational.of(p, q)
            if (valueAt(c, candidate).isZero) return candidate
            if (valueAt(c, -candidate).isZero) return -candidate
        }
        return null
    }

    /** Null when the number is too large to factor quickly. */
    private fun divisors(value: BigInteger): List<BigInteger>? {
        val n = value.abs()
        if (n.bitLength() > 40) return null
        val limit = n.toLong()
        val small = mutableListOf<Long>()
        var d = 1L
        while (d * d <= limit) {
            if (limit % d == 0L) { small += d; if (d * d != limit) small += limit / d }
            d++
            if (d > 1_100_000) return null
        }
        return small.sorted().map(BigInteger::valueOf)
    }

    private fun valueAt(c: List<Rational>, x: Rational): Rational =
        c.foldRight(Rational.ZERO) { coefficient, acc -> acc * x + coefficient }

    private fun divideByRoot(c: List<Rational>, root: Rational): List<Rational> {
        val out = MutableList(c.size - 1) { Rational.ZERO }
        var carry = Rational.ZERO
        for (i in c.lastIndex downTo 1) {
            carry = carry * root + c[i]
            out[i - 1] = carry
        }
        return out
    }

    /** Roots written as (p ± q√n)/d, or with i when the discriminant is negative. */
    private class Surd(val p: BigInteger, val radical: String, val d: BigInteger, val centre: Double, val size: Double, val imaginary: Boolean) {
        fun text(sign: String): String {
            val lead = if (sign == "+") "" else sign
            val top = if (p.signum() == 0) lead + radical else "$p $sign $radical"
            return when {
                d == BigInteger.ONE -> top
                p.signum() == 0 -> "$top/$d"
                else -> "($top)/$d"
            }
        }
    }

    /** (−b ± √D) / 2a with the square root in simplest form. */
    private fun surd(c: List<Rational>): Surd? {
        val a = c[2]
        val centre = -c[1] / (Rational.of(2) * a)
        val d = c[1] * c[1] - Rational.of(4) * a * c[0]
        // √(p/q)/(2a) = (outside/(q·2|a|))·√inside, with outside²·inside = p·q
        val (outside, inside) = simplifyRoot(d.num.abs() * d.den) ?: return null
        val factor = Rational.of(outside, d.den) / (Rational.of(2) * a.abs())
        val i = if (d.sign < 0) "i" else ""
        val den = lcm(centre.den, factor.den)
        val q = (factor * Rational.of(den)).num
        val radical = when {
            inside == BigInteger.ONE -> (if (q == BigInteger.ONE && i.isNotEmpty()) "" else q.toString()) + i
            else -> (if (q == BigInteger.ONE) "" else q.toString()) + i + "√$inside"
        }
        return Surd((centre * Rational.of(den)).num, radical, den, centre.toDouble(), factor.toDouble() * sqrt(inside.toDouble()), d.sign < 0)
    }

    private fun quadraticRoots(c: List<Rational>): List<Root> {
        val surd = surd(c) ?: return numericRoots(c.map { it.toDouble() })
        return listOf("-" to -1, "+" to 1).map { (text, sign) ->
            if (surd.imaginary) {
                Root(surd.text(text), null, surd.centre, sign * surd.size)
            } else {
                val value = surd.centre + sign * surd.size
                Root(surd.text(text), null, value, 0.0)
            }
        }
    }

    /**
     * The short answer to write beside a polynomial equation: "x = 2, 3" or "x = (1 ± √5)/2".
     * Null when the equation is of another kind.
     */
    fun notebookAnswer(equation: String): String? {
        val node = runCatching { difference(equation) }.getOrNull() ?: return null
        val x = MathExpressionEvaluator.unknownsIn(node).singleOrNull() ?: return null
        val c = toPolynomial(node, x)?.takeIf { it.size >= 2 } ?: return null
        return short(c, polynomialRoots(c), x)
    }

    private fun short(c: List<Rational>, roots: List<Root>, x: String): String {
        val real = roots.filter { it.im == 0.0 }.distinctBy { it.text }
        if (c.size == 3 && roots.any { it.exact == null }) surd(c)?.let { return "$x = ${it.text("±")}" }
        if (real.isEmpty()) return "no real solution"
        val exact = real.all { it.exact != null }
        return "$x ${if (exact) "=" else "≈"} " + real.joinToString(", ") { it.exact?.toString() ?: Numbers.format(it.re, 5) }
    }

    /** Different real solutions of a polynomial equation, or null when it isn't one. */
    fun realRoots(equation: String): List<Double>? {
        val node = runCatching { difference(equation) }.getOrNull() ?: return null
        val x = MathExpressionEvaluator.unknownsIn(node).singleOrNull() ?: return null
        val c = toPolynomial(node, x)?.takeIf { it.size >= 2 } ?: return null
        return polynomialRoots(c).filter { it.im == 0.0 }.map { it.re }
            .fold(mutableListOf()) { kept, r -> if (kept.none { Numbers.nearlyEqual(it, r, 1e-6) }) kept += r; kept }
    }

    private fun lcm(a: BigInteger, b: BigInteger) = a / a.gcd(b) * b

    /** n = outside² · inside with inside square-free, or null when n is too large to factor. */
    fun simplifyRoot(n: BigInteger): Pair<BigInteger, BigInteger>? {
        if (n.bitLength() > 62) return null
        var rest = n.toLong()
        if (rest == 0L) return BigInteger.ZERO to BigInteger.ONE
        var outside = 1L
        var f = 2L
        while (f * f <= rest) {
            if (f > 2_000_000) break
            while (rest % (f * f) == 0L) { rest /= f * f; outside *= f }
            f++
        }
        return BigInteger.valueOf(outside) to BigInteger.valueOf(rest)
    }

    private fun factored(c: List<Rational>, roots: List<Root>, x: String): String {
        val lead = c.last()
        return (if (lead == Rational.ONE) "" else if (lead == Rational.of(-1)) "-" else "$lead·") +
            roots.groupBy { it.exact!! }.entries.joinToString("") { (r, same) ->
                val factor = if (r.isZero) x else "($x ${if (r.sign > 0) "-" else "+"} ${r.abs()})"
                factor + if (same.size > 1) Numbers.superscript(same.size) else ""
            }
    }

    /** Durand–Kerner iteration for all complex roots at once, followed by a real Newton polish. */
    fun numericRoots(c: List<Double>): List<Root> {
        val n = c.size - 1
        val monic = c.map { it / c.last() }
        val radius = 1.0 + monic.dropLast(1).maxOf { abs(it) }
        val re = DoubleArray(n) { radius * 0.6 * cos(2.0 * Math.PI * it / n + 0.4) }
        val im = DoubleArray(n) { radius * 0.6 * sin(2.0 * Math.PI * it / n + 0.4) }
        repeat(600) {
            var moved = 0.0
            for (k in 0 until n) {
                var pr = 1.0
                var pi = 0.0
                for (j in n - 1 downTo 0) {
                    val r = pr * re[k] - pi * im[k] + monic[j]
                    pi = pr * im[k] + pi * re[k]
                    pr = r
                }
                var qr = 1.0
                var qi = 0.0
                for (j in 0 until n) if (j != k) {
                    val dr = re[k] - re[j]
                    val di = im[k] - im[j]
                    val r = qr * dr - qi * di
                    qi = qr * di + qi * dr
                    qr = r
                }
                val size = qr * qr + qi * qi
                if (size == 0.0) continue
                val dr = (pr * qr + pi * qi) / size
                val di = (pi * qr - pr * qi) / size
                re[k] -= dr
                im[k] -= di
                moved = maxOf(moved, hypot(dr, di))
            }
            if (moved < 1e-14 * radius) return@repeat
        }
        return (0 until n).map { k ->
            val scale = maxOf(1.0, hypot(re[k], im[k]))
            if (abs(im[k]) < 1e-7 * scale) {
                var x = re[k]
                repeat(4) {
                    var p = 0.0
                    var d = 0.0
                    for (j in n downTo 0) { d = d * x + p; p = p * x + monic[j] }
                    if (d != 0.0 && (p / d).isFinite()) x -= p / d
                }
                Root(Numbers.format(x), null, x, 0.0)
            } else {
                val sign = if (im[k] < 0) "-" else "+"
                val real = if (abs(re[k]) < 1e-10 * scale) "" else Numbers.format(re[k], 7) + " $sign "
                val lead = if (real.isEmpty() && im[k] < 0) "-" else ""
                Root("$real$lead${Numbers.format(abs(im[k]), 7)}i", null, re[k], im[k])
            }
        }
    }

    // --- Everything else: look for sign changes, then bisect ---

    private fun searchRoots(node: MathExprNode, x: String): Solution {
        val f = { at: Double -> Numbers.evaluate(node, values = mapOf(x to at)).decimal }
        val roots = sortedSetOf<Double>()
        // Fine steps near zero, coarser far away
        val grid = (0..4000).map { it / 200.0 } + (1..1960).map { 20.0 + it * 0.5 }
        val points = (grid.asReversed().map { -it } + grid.drop(1))
        var lastX = points[0]
        var lastY = f(lastX)
        for (at in points.drop(1)) {
            val y = f(at)
            if (y == 0.0) {
                roots += at
            } else if (lastY.isFinite() && y.isFinite() && lastY != 0.0 && (lastY < 0) != (y < 0)) {
                bisect(f, lastX, at)?.let { roots += it }
            }
            lastX = at
            lastY = y
        }
        val distinct = roots.fold(mutableListOf<Double>()) { kept, r ->
            if (kept.isEmpty() || abs(kept.last() - r) > 1e-7 * maxOf(1.0, abs(r))) kept += r
            kept
        }
        if (distinct.isEmpty()) {
            return Solution(listOf("No solution found"), listOf("Searched $x from -${SEARCH_LIMIT.toInt()} to ${SEARCH_LIMIT.toInt()}"))
        }
        val nearest = distinct.sortedBy { abs(it) }.take(8).sorted()
        val note = if (distinct.size > nearest.size) {
            "Showing the 8 solutions nearest zero of ${distinct.size} between -${SEARCH_LIMIT.toInt()} and ${SEARCH_LIMIT.toInt()}"
        } else {
            "Found numerically between -${SEARCH_LIMIT.toInt()} and ${SEARCH_LIMIT.toInt()}"
        }
        return Solution(nearest.map { "$x ≈ ${Numbers.format(if (abs(it) < 1e-12) 0.0 else it, 9)}" }, listOf(note))
    }

    private fun bisect(f: (Double) -> Double, from: Double, to: Double): Double? {
        var a = from
        var b = to
        var fa = f(a)
        val before = maxOf(abs(fa), abs(f(b)))
        repeat(80) {
            val m = 0.5 * (a + b)
            val fm = f(m)
            if (!fm.isFinite()) return null
            if (fm == 0.0) return m
            if ((fm < 0) == (fa < 0)) { a = m; fa = fm } else b = m
        }
        val root = 0.5 * (a + b)
        // At a pole such as 1/x the sign flips but the value explodes
        return root.takeIf { abs(f(root)) <= maxOf(1e-6, before) }
    }

    // --- Linear systems ---

    private fun solveSystem(lines: List<String>): Solution {
        val nodes = lines.map(::difference)
        val unknowns = nodes.flatMap { MathExpressionEvaluator.unknownsIn(it) }.distinct().sorted()
        if (unknowns.isEmpty()) throw NotSupported("There is nothing to solve for")
        val rows = nodes.mapIndexed { index, node ->
            val zero = unknowns.fold(node) { n, name -> substitute(n, name, NumberLit(0.0)) }
            val constant = Numbers.exactValue(zero) ?: throw NotSupported("Line ${index + 1} is not a linear equation")
            val coefficients = unknowns.map { name ->
                val slope = Calculus.derivative(node, name)
                Numbers.exactValue(Algebra.toNode(Algebra.terms(slope))) ?: throw NotSupported("Line ${index + 1} is not a linear equation")
            }
            coefficients + (-constant)
        }
        val reduced = Matrix(rows).rref()
        val pivots = reduced.pivots
        if (unknowns.size in pivots) return Solution(listOf("No solution"), listOf("The equations contradict each other"))
        val notes = mutableListOf<String>()
        val free = unknowns.indices.filterNot { it in pivots }
        if (free.isNotEmpty()) notes += "Infinitely many solutions: choose any value for " + free.joinToString(", ") { unknowns[it] }
        val answers = pivots.mapIndexed { row, column ->
            val constant = reduced.matrix.rows[row].last()
            val tail = free.filterNot { reduced.matrix.rows[row][it].isZero }.map { it to -reduced.matrix.rows[row][it] }
            val expression = buildString {
                if (!constant.isZero || tail.isEmpty()) append(ComputedValue(constant, constant.toDouble()).display())
                for ((col, k) in tail) {
                    val size = k.abs()
                    append(if (isEmpty()) (if (k.sign < 0) "-" else "") else if (k.sign < 0) " - " else " + ")
                    append(if (size == Rational.ONE) "" else if (size.isWhole) "$size" else "($size)").append(unknowns[col])
                }
            }
            "${unknowns[column]} = $expression"
        }
        return Solution(answers, notes)
    }
}
