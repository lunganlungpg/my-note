package com.example.maths

import com.example.graphing.MathExprNode
import com.example.graphing.MathExpressionEvaluator
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/**
 * Language models read handwriting well but sometimes slip on arithmetic. When the model also reports
 * what it read, the phone redoes the sum itself: right answers get a tick, wrong ones are corrected.
 */
object AnswerCheck {
    sealed interface Verdict {
        /** Nothing here can be recomputed, for example symbolic algebra or a matrix. */
        data object NotCheckable : Verdict
        data object Correct : Verdict

        /** The answer is wrong. [correction] is what the device worked out, when it can do this kind of task. */
        data class Wrong(val correction: String?) : Verdict
    }

    fun check(expression: String?, answer: String?): Verdict {
        val read = expression?.trim().orEmpty().trimEnd('=', ' ')
        val given = answer?.trim().orEmpty()
        if (read.isEmpty() || given.isEmpty() || read.length > 300) return Verdict.NotCheckable
        return if (read.contains('=')) checkRoots(read, given) else checkValue(read, given)
    }

    private fun checkValue(expression: String, answer: String): Verdict {
        val node = MathExpressionEvaluator.parseExpression(expression).getOrNull() ?: return Verdict.NotCheckable
        if (MathExpressionEvaluator.unknownsIn(node).isNotEmpty()) return Verdict.NotCheckable
        val computed = Numbers.evaluate(node)
        if (!computed.decimal.isFinite()) return Verdict.NotCheckable
        // Trigonometry in degrees is written the same way as in radians, so don't judge it.
        if (usesAngles(node)) return Verdict.NotCheckable
        val parsed = parseAnswer(answer) ?: return Verdict.NotCheckable
        return if (matches(computed, parsed, answer)) Verdict.Correct else Verdict.Wrong(computed.display())
    }

    private fun usesAngles(node: MathExprNode): Boolean = when (node) {
        is MathExprNode.NumberLit, is MathExprNode.Variable -> false
        is MathExprNode.UnaryOp -> usesAngles(node.operand)
        is MathExprNode.BinaryOp -> usesAngles(node.left) || usesAngles(node.right)
        is MathExprNode.FunctionCall -> node.name in ANGLE_FUNCTIONS || node.args.any(::usesAngles)
    }

    private fun parseAnswer(answer: String): ComputedValue? {
        val cleaned = answer.removePrefix("⇒").removePrefix("=").removePrefix("≈").trim()
            .replace(Regex("(?<=\\d),(?=\\d{3}(\\D|$))"), "")
            .replace("…", "").removeSuffix("...")
            .replace(Regex("×\\s*10\\s*\\^?\\s*([⁻⁰¹²³⁴-⁹]+)")) { match ->
                "*10^(" + match.groupValues[1].map { SUPERSCRIPT_DIGITS[it] ?: it }.joinToString("") + ")"
            }
        val node = MathExpressionEvaluator.parseExpression(cleaned).getOrNull() ?: return null
        if (MathExpressionEvaluator.unknownsIn(node).isNotEmpty()) return null
        return Numbers.evaluate(node).takeIf { it.decimal.isFinite() }
    }

    private fun matches(computed: ComputedValue, given: ComputedValue, answer: String): Boolean {
        val exact = computed.exact
        val givenExact = given.exact
        if (exact != null && givenExact != null && exact == givenExact) return true
        if (Numbers.nearlyEqual(computed.decimal, given.decimal, 1e-10)) return true
        // 0.667 for 2/3 is correct to the digits shown. Whole numbers and fractions must be exact.
        val decimals = Regex("\\.(\\d+)").find(answer)?.groupValues?.get(1)?.length ?: return false
        if (answer.contains('/')) return false
        val scale = if (answer.contains("10")) magnitude(given.decimal) else 1.0
        return abs(computed.decimal - given.decimal) <= 0.51 * 10.0.pow(-decimals) * scale
    }

    private fun magnitude(value: Double): Double =
        if (value == 0.0) 1.0 else max(1.0, 10.0.pow(floor(log10(abs(value)))))

    /** Puts each reported root back into the equation. */
    private fun checkRoots(equation: String, answer: String): Verdict {
        val sides = equation.split('=')
        if (sides.size != 2) return Verdict.NotCheckable
        val left = MathExpressionEvaluator.parseExpression(sides[0]).getOrNull() ?: return Verdict.NotCheckable
        val right = MathExpressionEvaluator.parseExpression(sides[1]).getOrNull() ?: return Verdict.NotCheckable
        val unknowns = MathExpressionEvaluator.unknownsIn(left) + MathExpressionEvaluator.unknownsIn(right)
        val unknown = unknowns.singleOrNull() ?: return Verdict.NotCheckable
        if (usesAngles(left) || usesAngles(right)) return Verdict.NotCheckable

        val wrong = Verdict.Wrong(EquationSolver.notebookAnswer(equation))
        val expected = EquationSolver.realRoots(equation)
        val stated = answer.removePrefix("⇒").trim()
        if (stated.contains("no real", ignoreCase = true)) {
            return if (expected == null) Verdict.NotCheckable else if (expected.isEmpty()) Verdict.Correct else wrong
        }
        val prefix = Regex("^${Regex.escape(unknown)}\\s*[₀-₉]*\\s*=\\s*", RegexOption.IGNORE_CASE)
        if (!prefix.containsMatchIn(stated)) return Verdict.NotCheckable
        val roots = stated.replace(prefix, "").split(Regex(",|;|\\bor\\b|\\band\\b"))
            .map { it.trim().replace(prefix, "") }
            .filter { it.isNotEmpty() }
            .flatMap { if (it.contains('±')) listOf(it.replace('±', '+'), it.replace('±', '-')) else listOf(it) }
        if (roots.isEmpty()) return Verdict.NotCheckable

        for (root in roots) {
            val value = parseAnswer(root) ?: return Verdict.NotCheckable
            val at = mapOf(unknown to value.decimal)
            val l = Numbers.evaluate(left, values = at).decimal
            val r = Numbers.evaluate(right, values = at).decimal
            if (!l.isFinite() || !r.isFinite()) return wrong
            val slack = if (root.contains('.')) roundingSlack(left, right, unknown, value.decimal, root) else 0.0
            if (abs(l - r) > 1e-7 * maxOf(1.0, abs(l), abs(r)) + slack) return wrong
        }
        // Every stated root works, but a quadratic with only one of its two roots is still incomplete
        return if (expected != null && roots.size < expected.size) wrong else Verdict.Correct
    }

    /** How far off the equation may be because the root was rounded, e.g. x = 1.41 for x² = 2. */
    private fun roundingSlack(left: MathExprNode, right: MathExprNode, unknown: String, at: Double, text: String): Double {
        val decimals = Regex("\\.(\\d+)").find(text)?.groupValues?.get(1)?.length ?: return 0.0
        val step = 0.51 * 10.0.pow(-decimals)
        fun gap(x: Double): Double {
            val values = mapOf(unknown to x)
            return Numbers.evaluate(left, values = values).decimal - Numbers.evaluate(right, values = values).decimal
        }
        val spread = maxOf(abs(gap(at + step) - gap(at)), abs(gap(at - step) - gap(at)))
        return if (spread.isFinite()) spread * 1.05 else 0.0
    }

    private val ANGLE_FUNCTIONS = setOf(
        "sin", "cos", "tan", "csc", "sec", "cot", "asin", "arcsin", "acos", "arccos", "atan", "arctan",
    )
    private val SUPERSCRIPT_DIGITS = "⁰¹²³⁴⁵⁶⁷⁸⁹⁻".zip("0123456789-").toMap()
}
