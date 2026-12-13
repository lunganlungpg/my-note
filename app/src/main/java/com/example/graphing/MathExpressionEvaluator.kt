package com.example.graphing

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

sealed interface MathExprNode {
    data class NumberLit(val value: Double) : MathExprNode
    data class Variable(val name: String) : MathExprNode
    data class UnaryOp(val op: Char, val operand: MathExprNode) : MathExprNode
    data class BinaryOp(val op: Char, val left: MathExprNode, val right: MathExprNode) : MathExprNode
    data class FunctionCall(val name: String, val arg: MathExprNode) : MathExprNode
}

sealed interface ParsedPlotEquation {
    val rawInput: String
    val parameters: Set<String>

    /** Standard explicit curve: y = f(x, params) */
    data class ExplicitY(
        override val rawInput: String,
        val expr: MathExprNode,
        override val parameters: Set<String>,
    ) : ParsedPlotEquation

    /** Vertical line: x = g(params) */
    data class VerticalX(
        override val rawInput: String,
        val expr: MathExprNode,
        override val parameters: Set<String>,
    ) : ParsedPlotEquation

    /** General implicit relation F(x, y, params) = 0, e.g., x^2 + y^2 = 9 */
    data class ImplicitCurve(
        override val rawInput: String,
        val diffExpr: MathExprNode,
        override val parameters: Set<String>,
    ) : ParsedPlotEquation
}

sealed interface EquationParseResult {
    data class Success(val equation: ParsedPlotEquation) : EquationParseResult
    data class Error(val message: String) : EquationParseResult
}

data class GraphKeyPoint(
    val x: Double,
    val y: Double,
    val label: String,
)

/**
 * Pure Kotlin recursive-descent mathematical expression parser & evaluator.
 * Supports explicit functions (y = ..., f(x) = ..., bare expressions), vertical lines (x = ...),
 * implicit relations (x^2 + y^2 = 9), unicode symbols (π, √, ², −, ×, ÷, |x|),
 * implicit multiplication (2x, 3sin(x), (x+1)(x-1)), and live parameter sliders (a, b, k, m...).
 */
object MathExpressionEvaluator {
    private const val MAX_NESTING_DEPTH = 64
    private const val MAX_EXPRESSION_LENGTH = 1000

    private val knownFunctions: Set<String> = setOf(
        "sin", "cos", "tan", "csc", "sec", "cot",
        "asin", "arcsin", "acos", "arccos", "atan", "arctan",
        "sinh", "cosh", "tanh",
        "ln", "log", "log10", "log2", "exp",
        "sqrt", "cbrt", "abs", "floor", "ceil", "round", "sign",
    )

    private val reservedConstants: Set<String> = setOf("pi", "e", "tau")

    fun parseEquation(rawInput: String): EquationParseResult {
        val cleaned = normalizeInput(rawInput)
        if (cleaned.isBlank()) {
            return EquationParseResult.Error("Enter an equation such as y = x^2 or x^2 + y^2 = 9")
        }

        val eqParts = splitTopLevelEquals(cleaned)
        if (eqParts != null) {
            val (rawLeft, rawRight) = eqParts
            val leftTrim = rawLeft.trim()
            val rightTrim = rawRight.trim()
            if (leftTrim.isBlank() || rightTrim.isBlank()) {
                return EquationParseResult.Error("Incomplete equation around '='")
            }

            // Case 1: y = expr OR f(x) = expr / g(x) = expr
            val isFunctionPrefix = Regex("^[a-zA-Z][a-zA-Z0-9_]*\\s*\\(\\s*x\\s*\\)$").matches(leftTrim)
            if (leftTrim.equals("y", ignoreCase = true) || isFunctionPrefix) {
                val rhsNode = parseExpr(rightTrim).getOrElse { return EquationParseResult.Error(it.message ?: "Syntax error") }
                val vars = collectVariables(rhsNode)
                if ("y" in vars) {
                    // Recursive reference like y = x^2 - y -> treat as implicit F(x,y) = y - rhs = 0
                    val lhsNode = MathExprNode.Variable("y")
                    val diff = MathExprNode.BinaryOp('-', lhsNode, rhsNode)
                    val params = collectParameters(diff)
                    return EquationParseResult.Success(ParsedPlotEquation.ImplicitCurve(rawInput.trim(), diff, params))
                }
                val params = collectParameters(rhsNode)
                return EquationParseResult.Success(ParsedPlotEquation.ExplicitY(rawInput.trim(), rhsNode, params))
            }

            // Case 2: expr = y (symmetric)
            if (rightTrim.equals("y", ignoreCase = true)) {
                val lhsNode = parseExpr(leftTrim).getOrElse { return EquationParseResult.Error(it.message ?: "Syntax error") }
                val vars = collectVariables(lhsNode)
                if ("y" !in vars) {
                    val params = collectParameters(lhsNode)
                    return EquationParseResult.Success(ParsedPlotEquation.ExplicitY(rawInput.trim(), lhsNode, params))
                }
            }

            // Case 3: x = const/param (vertical line)
            if (leftTrim.equals("x", ignoreCase = true)) {
                val rhsNode = parseExpr(rightTrim).getOrElse { return EquationParseResult.Error(it.message ?: "Syntax error") }
                val vars = collectVariables(rhsNode)
                if ("x" !in vars && "y" !in vars) {
                    val params = collectParameters(rhsNode)
                    return EquationParseResult.Success(ParsedPlotEquation.VerticalX(rawInput.trim(), rhsNode, params))
                }
            }
            if (rightTrim.equals("x", ignoreCase = true)) {
                val lhsNode = parseExpr(leftTrim).getOrElse { return EquationParseResult.Error(it.message ?: "Syntax error") }
                val vars = collectVariables(lhsNode)
                if ("x" !in vars && "y" !in vars) {
                    val params = collectParameters(lhsNode)
                    return EquationParseResult.Success(ParsedPlotEquation.VerticalX(rawInput.trim(), lhsNode, params))
                }
            }

            // Case 4: General implicit curve lhs - rhs = 0
            val lhsNode = parseExpr(leftTrim).getOrElse { return EquationParseResult.Error(it.message ?: "Syntax error") }
            val rhsNode = parseExpr(rightTrim).getOrElse { return EquationParseResult.Error(it.message ?: "Syntax error") }
            val diff = MathExprNode.BinaryOp('-', lhsNode, rhsNode)
            val params = collectParameters(diff)
            return EquationParseResult.Success(ParsedPlotEquation.ImplicitCurve(rawInput.trim(), diff, params))
        }

        // Bare expression without '=' -> y = expr
        val node = parseExpr(cleaned).getOrElse { return EquationParseResult.Error(it.message ?: "Syntax error") }
        val vars = collectVariables(node)
        if ("y" in vars) {
            return EquationParseResult.Success(
                ParsedPlotEquation.ImplicitCurve(rawInput.trim(), node, collectParameters(node)),
            )
        }
        return EquationParseResult.Success(
            ParsedPlotEquation.ExplicitY(rawInput.trim(), node, collectParameters(node)),
        )
    }

    fun evaluateNode(
        node: MathExprNode,
        x: Double = 0.0,
        y: Double = 0.0,
        params: Map<String, Double> = emptyMap(),
    ): Double {
        return when (node) {
            is MathExprNode.NumberLit -> node.value
            is MathExprNode.Variable -> when (node.name) {
                "x" -> x
                "y" -> y
                "pi" -> PI
                "tau" -> 2.0 * PI
                "e" -> kotlin.math.E
                else -> params[node.name] ?: 1.0
            }
            is MathExprNode.UnaryOp -> {
                val v = evaluateNode(node.operand, x, y, params)
                if (node.op == '-') -v else v
            }
            is MathExprNode.BinaryOp -> {
                val l = evaluateNode(node.left, x, y, params)
                val r = evaluateNode(node.right, x, y, params)
                when (node.op) {
                    '+' -> l + r
                    '-' -> l - r
                    '*' -> l * r
                    '/' -> if (abs(r) < 1e-12) Double.NaN else l / r
                    '^' -> realPow(l, r)
                    else -> Double.NaN
                }
            }
            is MathExprNode.FunctionCall -> {
                val a = evaluateNode(node.arg, x, y, params)
                if (!a.isFinite()) return Double.NaN
                when (node.name) {
                    "sin" -> sin(a)
                    "cos" -> cos(a)
                    "tan" -> {
                        val c = cos(a)
                        if (abs(c) < 1e-7) Double.NaN else sin(a) / c
                    }
                    "csc" -> {
                        val s = sin(a)
                        if (abs(s) < 1e-7) Double.NaN else 1.0 / s
                    }
                    "sec" -> {
                        val c = cos(a)
                        if (abs(c) < 1e-7) Double.NaN else 1.0 / c
                    }
                    "cot" -> {
                        val s = sin(a)
                        if (abs(s) < 1e-7) Double.NaN else cos(a) / s
                    }
                    "asin", "arcsin" -> if (a in -1.0..1.0) asin(a) else Double.NaN
                    "acos", "arccos" -> if (a in -1.0..1.0) acos(a) else Double.NaN
                    "atan", "arctan" -> atan(a)
                    "sinh" -> sinh(a)
                    "cosh" -> cosh(a)
                    "tanh" -> tanh(a)
                    "ln" -> if (a > 0.0) ln(a) else Double.NaN
                    "log", "log10" -> if (a > 0.0) log10(a) else Double.NaN
                    "log2" -> if (a > 0.0) log2(a) else Double.NaN
                    "exp" -> exp(a)
                    "sqrt" -> if (a >= 0.0) sqrt(a) else Double.NaN
                    "cbrt" -> cbrt(a)
                    "abs" -> abs(a)
                    "floor" -> floor(a)
                    "ceil" -> ceil(a)
                    "round" -> round(a)
                    "sign" -> sign(a)
                    else -> Double.NaN
                }
            }
        }
    }

    /**
     * Real-valued power. `Double.pow` returns NaN for a negative base with a fractional
     * exponent, so y = x^(1/3) or y = x^(2/3) lost its whole left half. When the exponent
     * is (close to) a fraction p/q with odd q, the real root exists: |l|^r with the sign
     * of l when p is odd. Even-q roots of negatives (x^0.5) stay NaN, as they should.
     */
    private fun realPow(base: Double, exponent: Double): Double {
        val direct = base.pow(exponent)
        if (!direct.isNaN() || base >= 0.0 || !exponent.isFinite()) return direct
        for (q in 3..99 step 2) {
            val p = round(exponent * q)
            if (abs(exponent * q - p) < 1e-9) {
                val magnitude = abs(base).pow(exponent)
                return if (abs(p % 2.0) == 1.0) -magnitude else magnitude
            }
        }
        return Double.NaN
    }

    fun evaluateExplicitY(
        equation: ParsedPlotEquation.ExplicitY,
        x: Double,
        params: Map<String, Double> = emptyMap(),
    ): Double? {
        val v = evaluateNode(equation.expr, x = x, y = 0.0, params = params)
        return if (v.isFinite()) v else null
    }

    fun evaluateDerivativeAt(
        equation: ParsedPlotEquation.ExplicitY,
        x: Double,
        params: Map<String, Double> = emptyMap(),
        h: Double = 1e-4,
    ): Double? {
        val y1 = evaluateExplicitY(equation, x - h, params) ?: return null
        val y2 = evaluateExplicitY(equation, x + h, params) ?: return null
        val slope = (y2 - y1) / (2.0 * h)
        return if (slope.isFinite()) slope else null
    }

    fun findKeyPointsInRange(
        equation: ParsedPlotEquation.ExplicitY,
        xMin: Double,
        xMax: Double,
        params: Map<String, Double> = emptyMap(),
    ): List<GraphKeyPoint> {
        if (xMax <= xMin) return emptyList()
        val results = mutableListOf<GraphKeyPoint>()
        val samples = 240
        val dx = (xMax - xMin) / samples

        // 1. y-intercept at x = 0 if inside visible domain
        if (0.0 in xMin..xMax) {
            val y0 = evaluateExplicitY(equation, 0.0, params)
            if (y0 != null) {
                results.add(GraphKeyPoint(0.0, y0, "y-int"))
            }
        }

        var prevX = xMin
        var prevY = evaluateExplicitY(equation, prevX, params)
        var prevDiff: Double? = null

        for (i in 1..samples) {
            val curX = xMin + i * dx
            val curY = evaluateExplicitY(equation, curX, params)

            if (prevY != null && curY != null) {
                // Root crossing detection (ignore vertical asymptote sign flips)
                val jumpTooBig = abs(curY - prevY) > max(20.0, (xMax - xMin) * 8.0)
                if (!jumpTooBig) {
                    if (prevY == 0.0) {
                        addUniquePoint(results, GraphKeyPoint(prevX, 0.0, "root"), tol = dx * 1.5)
                    } else if ((prevY < 0.0 && curY > 0.0) || (prevY > 0.0 && curY < 0.0)) {
                        val rootX = refineRoot(equation, prevX, curX, params)
                        if (rootX != null) {
                            addUniquePoint(results, GraphKeyPoint(rootX, 0.0, "root"), tol = dx * 1.5)
                        }
                    }

                    val curDiff = curY - prevY
                    if (prevDiff != null &&
                        ((prevDiff > 0.0 && curDiff < 0.0) || (prevDiff < 0.0 && curDiff > 0.0))
                    ) {
                        val extX = prevX
                        val extY = prevY
                        val label = if (prevDiff > 0.0) "max" else "min"
                        addUniquePoint(results, GraphKeyPoint(extX, extY, label), tol = dx * 2.5)
                    }
                    prevDiff = curDiff
                } else {
                    prevDiff = null
                }
            } else {
                prevDiff = null
            }

            prevX = curX
            prevY = curY
        }

        return results.take(12)
    }

    private fun addUniquePoint(list: MutableList<GraphKeyPoint>, candidate: GraphKeyPoint, tol: Double) {
        val duplicate = list.any {
            it.label == candidate.label &&
                abs(it.x - candidate.x) < tol &&
                abs(it.y - candidate.y) < tol
        }
        if (!duplicate) list.add(candidate)
    }

    private fun refineRoot(
        equation: ParsedPlotEquation.ExplicitY,
        aInit: Double,
        bInit: Double,
        params: Map<String, Double>,
    ): Double? {
        var a = aInit
        var b = bInit
        var fa = evaluateExplicitY(equation, a, params) ?: return null
        repeat(16) {
            val mid = 0.5 * (a + b)
            val fm = evaluateExplicitY(equation, mid, params) ?: return null
            if (abs(fm) < 1e-9) return mid
            if ((fa < 0.0 && fm < 0.0) || (fa > 0.0 && fm > 0.0)) {
                a = mid
                fa = fm
            } else {
                b = mid
            }
        }
        val finalMid = 0.5 * (a + b)
        val fMid = evaluateExplicitY(equation, finalMid, params) ?: return null
        return if (abs(fMid) < 0.5) finalMid else null
    }

    fun normalizeInput(raw: String): String {
        var s = raw.trim()
            .replace("$", "")
            .replace("−", "-")
            .replace("–", "-")
            .replace("—", "-")
            .replace("×", "*")
            .replace("·", "*")
            .replace("⋅", "*")
            .replace("÷", "/")
            .replace("π", "pi")
            .replace("τ", "tau")
            .replace("θ", "x")
            .replace("\\left", "")
            .replace("\\right", "")
            .replace("\\cdot", "*")
            .replace("\\times", "*")
            .replace("\\pi", "pi")

        // Convert common LaTeX fractions, roots & functions if an LLM slipped LaTeX
        s = replaceLatexFractions(s)
        s = s.replace(Regex("\\\\sqrt\\{([^{}]+)\\}"), "sqrt($1)")
        s = s.replace(Regex("\\\\(sin|cos|tan|csc|sec|cot|arcsin|arccos|arctan|ln|log|sqrt|abs)"), "$1")
        s = s.replace("²", "^2")
            .replace("³", "^3")
            .replace("⁴", "^4")
            .replace("⁵", "^5")
            .replace("⁶", "^6")
            .replace("⁷", "^7")
            .replace("⁸", "^8")
            .replace("⁹", "^9")
            .replace("⁰", "^0")

        // Convert √(...) and √x -> sqrt(...)
        s = s.replace(Regex("√\\s*\\("), "sqrt(")
        s = s.replace(Regex("√\\s*([a-zA-Z0-9_.]+)"), "sqrt($1)")

        // Replace paired |...| bars with abs(...)
        s = replaceAbsBars(s)
        return s.trim()
    }

    private fun replaceLatexFractions(input: String): String {
        var cur = input
        repeat(4) {
            val idx = cur.indexOf("\\frac{")
            if (idx < 0) return cur
            val firstStart = idx + 6
            val firstEnd = findMatchingBrace(cur, firstStart)
            if (firstEnd < 0 || firstEnd + 1 >= cur.length || cur[firstEnd + 1] != '{') return cur
            val secondStart = firstEnd + 2
            val secondEnd = findMatchingBrace(cur, secondStart)
            if (secondEnd < 0) return cur
            val num = cur.substring(firstStart, firstEnd)
            val den = cur.substring(secondStart, secondEnd)
            cur = cur.substring(0, idx) + "(($num)/($den))" + cur.substring(secondEnd + 1)
        }
        return cur
    }

    private fun findMatchingBrace(s: String, contentStart: Int): Int {
        var depth = 1
        var i = contentStart
        while (i < s.length) {
            when (s[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun replaceAbsBars(input: String): String {
        if (!input.contains('|')) return input
        val out = StringBuilder(input.length + 12)
        var open = true
        for (ch in input) {
            if (ch == '|') {
                if (open) {
                    out.append("abs(")
                } else {
                    out.append(')')
                }
                open = !open
            } else {
                out.append(ch)
            }
        }
        if (!open) out.append(')')
        return out.toString()
    }

    private fun splitTopLevelEquals(s: String): Pair<String, String>? {
        var depth = 0
        var eqIndex = -1
        for (i in s.indices) {
            when (s[i]) {
                '(' -> depth++
                ')' -> depth = max(0, depth - 1)
                '=' -> if (depth == 0) {
                    if (eqIndex >= 0) return null // Multiple top-level '='
                    eqIndex = i
                }
            }
        }
        if (eqIndex < 0) return null
        return s.substring(0, eqIndex) to s.substring(eqIndex + 1)
    }

    private sealed interface Token {
        data class Num(val value: Double) : Token
        data class Ident(val name: String) : Token
        data class Op(val ch: Char) : Token
        data object LParen : Token
        data object RParen : Token
    }

    private fun tokenize(input: String): Result<List<Token>> {
        val raw = mutableListOf<Token>()
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                ch.isWhitespace() -> i++
                ch.isDigit() || (ch == '.' && i + 1 < input.length && input[i + 1].isDigit()) -> {
                    val start = i
                    var hasDot = false
                    while (i < input.length && (input[i].isDigit() || (input[i] == '.' && !hasDot))) {
                        if (input[i] == '.') hasDot = true
                        i++
                    }
                    // Support scientific notation like 1.5e-3 only when followed by +/- or digit
                    if (i < input.length && (input[i] == 'e' || input[i] == 'E')) {
                        val expSignOrDigit = input.getOrNull(i + 1)
                        val expAfterSign = input.getOrNull(i + 2)
                        val isSci = (expSignOrDigit != null && expSignOrDigit.isDigit()) ||
                            ((expSignOrDigit == '+' || expSignOrDigit == '-') && expAfterSign != null && expAfterSign.isDigit())
                        if (isSci) {
                            i++
                            if (input[i] == '+' || input[i] == '-') i++
                            while (i < input.length && input[i].isDigit()) i++
                        }
                    }
                    val numVal = input.substring(start, i).toDoubleOrNull()
                        ?: return Result.failure(IllegalArgumentException("Invalid number '${input.substring(start, i)}'"))
                    raw.add(Token.Num(numVal))
                }
                ch.isLetter() || ch == '_' -> {
                    val start = i
                    while (i < input.length && (input[i].isLetterOrDigit() || input[i] == '_')) {
                        i++
                    }
                    val word = input.substring(start, i).lowercase()
                    splitIdentifierTokens(word, raw)
                }
                ch in charArrayOf('+', '-', '*', '/', '^') -> {
                    raw.add(Token.Op(ch))
                    i++
                }
                ch == '(' || ch == '[' -> {
                    raw.add(Token.LParen)
                    i++
                }
                ch == ')' || ch == ']' -> {
                    raw.add(Token.RParen)
                    i++
                }
                else -> return Result.failure(IllegalArgumentException("Unsupported symbol '$ch'"))
            }
        }

        if (raw.isEmpty()) {
            return Result.failure(IllegalArgumentException("Empty expression"))
        }

        // Insert implicit multiplication tokens where mathematically natural:
        // e.g., 2 x -> 2 * x, 2 sin(x) -> 2 * sin(x), ) ( -> ) * (, x ( -> x * (, 2 ( -> 2 * (
        val withImplicitMul = mutableListOf<Token>()
        for (idx in raw.indices) {
            val cur = raw[idx]
            val prev = withImplicitMul.lastOrNull()
            if (prev != null) {
                val prevCanEndTerm = prev is Token.Num || prev is Token.RParen ||
                    (prev is Token.Ident && prev.name !in knownFunctions)
                val curCanStartTerm = cur is Token.Num || cur is Token.Ident || cur is Token.LParen
                if (prevCanEndTerm && curCanStartTerm) {
                    withImplicitMul.add(Token.Op('*'))
                }
            }
            withImplicitMul.add(cur)
        }
        return Result.success(withImplicitMul)
    }

    /**
     * Splits concatenated identifiers such as `2ax`, `xy`, `pi`, `ksin`, or `sinx` cleanly
     * into known functions/constants or single-letter variables (`a..z`).
     */
    private fun splitIdentifierTokens(word: String, out: MutableList<Token>) {
        if (word in knownFunctions || word in reservedConstants || word.length == 1) {
            out.add(Token.Ident(word))
            return
        }
        // Scan prefixes greedily for known functions/constants, otherwise emit 1-char variable
        var pos = 0
        val sortedKeywords = (knownFunctions + reservedConstants).sortedByDescending { it.length }
        while (pos < word.length) {
            val rest = word.substring(pos)
            val matched = sortedKeywords.firstOrNull { kw ->
                rest.startsWith(kw) && (kw in reservedConstants || kw in knownFunctions)
            }
            if (matched != null) {
                out.add(Token.Ident(matched))
                pos += matched.length
            } else {
                out.add(Token.Ident(word[pos].toString()))
                pos++
            }
        }
    }

    private fun parseExpr(input: String): Result<MathExprNode> {
        if (input.length > MAX_EXPRESSION_LENGTH) {
            return Result.failure(IllegalArgumentException("Expression is too long"))
        }
        val tokens = tokenize(input).getOrElse { return Result.failure(it) }
        val parser = RecursiveDescentParser(tokens)
        return parser.parse()
    }

    private class RecursiveDescentParser(private val tokens: List<Token>) {
        private var pos = 0
        private var depth = 0

        private fun peek(): Token? = tokens.getOrNull(pos)

        /** Guards against StackOverflowError on pathological input such as "((((((...". */
        private inline fun <T> nested(block: () -> T): T {
            if (++depth > MAX_NESTING_DEPTH) {
                throw IllegalArgumentException("Expression is nested too deeply")
            }
            try {
                return block()
            } finally {
                depth--
            }
        }
        private fun consume(): Token = tokens[pos++]

        fun parse(): Result<MathExprNode> {
            return try {
                val node = parseAddSub()
                if (pos < tokens.size) {
                    return Result.failure(IllegalArgumentException("Unexpected syntax near '${peek()}'"))
                }
                Result.success(node)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

        private fun parseAddSub(): MathExprNode {
            var left = parseMulDiv()
            while (true) {
                val tok = peek()
                if (tok is Token.Op && (tok.ch == '+' || tok.ch == '-')) {
                    consume()
                    val right = parseMulDiv()
                    left = MathExprNode.BinaryOp(tok.ch, left, right)
                } else {
                    break
                }
            }
            return left
        }

        private fun parseMulDiv(): MathExprNode {
            var left = parseUnary()
            while (true) {
                val tok = peek()
                if (tok is Token.Op && (tok.ch == '*' || tok.ch == '/')) {
                    consume()
                    val right = parseUnary()
                    left = MathExprNode.BinaryOp(tok.ch, left, right)
                } else {
                    break
                }
            }
            return left
        }

        private fun parseUnary(): MathExprNode {
            val tok = peek()
            if (tok is Token.Op && (tok.ch == '+' || tok.ch == '-')) {
                consume()
                val inner = nested { parseUnary() }
                return MathExprNode.UnaryOp(tok.ch, inner)
            }
            return parsePower()
        }

        private fun parsePower(): MathExprNode {
            val base = parsePrimary()
            val tok = peek()
            if (tok is Token.Op && tok.ch == '^') {
                consume()
                // Right-associative: e^-x^2 -> e^(-(x^2))
                val exponent = nested { parseUnary() }
                return MathExprNode.BinaryOp('^', base, exponent)
            }
            return base
        }

        private fun parsePrimary(): MathExprNode {
            val tok = peek() ?: throw IllegalArgumentException("Unexpected end of expression")
            return when (tok) {
                is Token.Num -> {
                    consume()
                    MathExprNode.NumberLit(tok.value)
                }
                is Token.LParen -> {
                    consume()
                    val inner = nested { parseAddSub() }
                    if (peek() !is Token.RParen) {
                        throw IllegalArgumentException("Missing closing ')'")
                    }
                    consume()
                    inner
                }
                is Token.Ident -> {
                    consume()
                    if (tok.name in knownFunctions) {
                        val next = peek()
                        val arg = if (next is Token.LParen) {
                            consume()
                            val inner = nested { parseAddSub() }
                            if (peek() !is Token.RParen) {
                                throw IllegalArgumentException("Missing ')' after ${tok.name}(...)")
                            }
                            consume()
                            inner
                        } else {
                            // Support shorthand sin x or sqrt x (respects sin x^2 -> sin(x^2))
                            nested { parsePower() }
                        }
                        MathExprNode.FunctionCall(tok.name, arg)
                    } else {
                        MathExprNode.Variable(tok.name)
                    }
                }
                else -> throw IllegalArgumentException("Unexpected token inside expression")
            }
        }
    }

    private fun collectVariables(node: MathExprNode): Set<String> {
        val out = linkedSetOf<String>()
        fun walk(n: MathExprNode) {
            when (n) {
                is MathExprNode.NumberLit -> Unit
                is MathExprNode.Variable -> out.add(n.name)
                is MathExprNode.UnaryOp -> walk(n.operand)
                is MathExprNode.BinaryOp -> {
                    walk(n.left)
                    walk(n.right)
                }
                is MathExprNode.FunctionCall -> walk(n.arg)
            }
        }
        walk(node)
        return out
    }

    private fun collectParameters(node: MathExprNode): Set<String> {
        return collectVariables(node)
            .filterTo(linkedSetOf()) { it != "x" && it != "y" && it !in reservedConstants }
    }
}
