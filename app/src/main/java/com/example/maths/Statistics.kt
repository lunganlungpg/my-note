package com.example.maths

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/** One line of a result table: "Mean" to "12.4". */
data class StatLine(val label: String, val value: String)

/** @param headline the one-sentence reading of the test, safe to copy into a report. */
data class StatReport(val title: String, val lines: List<StatLine>, val headline: String? = null)

object Statistics {

    /** Reads numbers separated by spaces, commas, semicolons or new lines. */
    fun parseNumbers(text: String): List<Double> {
        val tokens = text.replace('−', '-').split(Regex("[\\s,;]+")).filter { it.isNotEmpty() }
        return tokens.map { token ->
            token.toDoubleOrNull()?.takeIf { it.isFinite() }
                ?: Rational.parse(token)?.toDouble()
                ?: throw NotSupported("\"$token\" is not a number")
        }
    }

    // --- Summaries ---

    fun mean(x: List<Double>) = x.sum() / x.size

    private fun squares(x: List<Double>): Double {
        val m = mean(x)
        // The second term removes the rounding error left in the mean
        val drift = x.sumOf { it - m }
        return x.sumOf { (it - m) * (it - m) } - drift * drift / x.size
    }

    fun variance(x: List<Double>) = squares(x) / (x.size - 1)
    fun standardDeviation(x: List<Double>) = sqrt(variance(x))

    /** Linear interpolation between ranks, the method Excel, NumPy and R use by default. */
    fun quantile(x: List<Double>, p: Double): Double {
        val sorted = x.sorted()
        val position = p * (sorted.size - 1)
        val below = position.toInt()
        val above = minOf(below + 1, sorted.lastIndex)
        return sorted[below] + (position - below) * (sorted[above] - sorted[below])
    }

    fun describe(x: List<Double>): StatReport {
        need(x.isNotEmpty(), "Enter at least one number")
        val lines = mutableListOf(
            StatLine("Count", x.size.toString()),
            StatLine("Sum", show(x.sum())),
            StatLine("Mean", show(mean(x))),
            StatLine("Median", show(quantile(x, 0.5))),
        )
        val counts = x.groupingBy { it }.eachCount()
        val top = counts.values.max()
        val modes = counts.filterValues { it == top }.keys.sorted()
        lines += StatLine("Mode", if (top == 1) "none" else modes.take(5).joinToString(", ") { show(it) } + if (modes.size > 5) ", …" else "")
        if (x.size >= 2) {
            val sd = standardDeviation(x)
            val se = sd / sqrt(x.size.toDouble())
            val margin = Distributions.tQuantile(0.975, x.size - 1.0) * se
            lines += StatLine("Standard deviation (sample)", show(sd))
            lines += StatLine("Standard deviation (population)", show(sqrt(squares(x) / x.size)))
            lines += StatLine("Variance (sample)", show(variance(x)))
            lines += StatLine("Standard error", show(se))
            lines += StatLine("95% interval for the mean", "${show(mean(x) - margin)} to ${show(mean(x) + margin)}")
        }
        lines += StatLine("Minimum", show(x.min()))
        lines += StatLine("Lower quartile", show(quantile(x, 0.25)))
        lines += StatLine("Upper quartile", show(quantile(x, 0.75)))
        lines += StatLine("Maximum", show(x.max()))
        lines += StatLine("Range", show(x.max() - x.min()))
        return StatReport("Summary", lines)
    }

    // --- Tests ---

    fun oneSampleT(x: List<Double>, expected: Double): StatReport {
        need(x.size >= 2, "Enter at least two numbers")
        val sd = standardDeviation(x)
        need(sd > 0, "All values are equal, so a t-test is not possible")
        val se = sd / sqrt(x.size.toDouble())
        val t = (mean(x) - expected) / se
        val df = x.size - 1.0
        return tReport("One-sample t-test", "The mean", "from ${show(expected)}", mean(x) - expected, se, t, df, abs(mean(x) - expected) / sd)
    }

    fun pairedT(x: List<Double>, y: List<Double>): StatReport {
        need(x.size == y.size, "Paired data needs the same number of values in both lists")
        need(x.size >= 2, "Enter at least two pairs")
        val d = x.zip(y) { a, b -> a - b }
        val sd = standardDeviation(d)
        need(sd > 0, "Every pair has the same difference, so a t-test is not possible")
        val se = sd / sqrt(d.size.toDouble())
        return tReport("Paired t-test", "The two sets", "from each other", mean(d), se, mean(d) / se, d.size - 1.0, abs(mean(d)) / sd)
    }

    /** Welch's test, which does not assume the two groups have the same spread. */
    fun welchT(x: List<Double>, y: List<Double>): StatReport {
        need(x.size >= 2 && y.size >= 2, "Each group needs at least two values")
        val a = variance(x) / x.size
        val b = variance(y) / y.size
        need(a + b > 0, "Neither group varies, so a t-test is not possible")
        val difference = mean(x) - mean(y)
        val se = sqrt(a + b)
        val df = (a + b).pow(2) / (a * a / (x.size - 1) + b * b / (y.size - 1))
        val pooled = sqrt((squares(x) + squares(y)) / (x.size + y.size - 2))
        return tReport("Two-group t-test (Welch)", "The group means", "from each other", difference, se, difference / se, df, abs(difference) / pooled)
    }

    private fun tReport(
        title: String, subject: String, versus: String, difference: Double, se: Double, t: Double, df: Double, effect: Double,
    ): StatReport {
        val p = 2 * Distributions.tUpper(abs(t), df)
        val margin = Distributions.tQuantile(0.975, df) * se
        return StatReport(
            title,
            listOf(
                StatLine("Difference in means", show(difference)),
                StatLine("95% interval", "${show(difference - margin)} to ${show(difference + margin)}"),
                StatLine("t", show(t)),
                StatLine("Degrees of freedom", show(df)),
                StatLine("p-value (two-sided)", showP(p)),
                StatLine("Effect size (Cohen's d)", show(effect)),
            ),
            verdict(p, "$subject differ".fixVerb(subject) + " $versus"),
        )
    }

    private fun String.fixVerb(subject: String) = if (subject == "The mean") replace("differ", "differs") else this

    fun anova(groups: List<List<Double>>): StatReport {
        need(groups.size >= 2, "ANOVA needs at least two groups")
        need(groups.all { it.isNotEmpty() }, "One of the groups is empty")
        val all = groups.flatten()
        val between = groups.sumOf { it.size * (mean(it) - mean(all)).pow(2) }
        val within = groups.sumOf(::squares)
        val dfBetween = groups.size - 1.0
        val dfWithin = (all.size - groups.size).toDouble()
        need(dfWithin > 0, "Each group needs more than one value")
        need(within > 0, "The values inside each group are all equal, so ANOVA is not possible")
        val f = (between / dfBetween) / (within / dfWithin)
        val p = Distributions.fUpper(f, dfBetween, dfWithin)
        return StatReport(
            "One-way ANOVA",
            groups.mapIndexed { i, g -> StatLine("Mean of group ${i + 1} (n = ${g.size})", show(mean(g))) } + listOf(
                StatLine("Between groups", "SS ${show(between)}, df ${dfBetween.toInt()}, MS ${show(between / dfBetween)}"),
                StatLine("Within groups", "SS ${show(within)}, df ${dfWithin.toInt()}, MS ${show(within / dfWithin)}"),
                StatLine("F", show(f)),
                StatLine("p-value", showP(p)),
                StatLine("Share of variation explained (η²)", show(between / (between + within))),
            ),
            verdict(p, "At least one group mean differs from the others"),
        )
    }

    fun regression(x: List<Double>, y: List<Double>): StatReport {
        need(x.size == y.size, "x has ${x.size} values and y has ${y.size}; they need to match")
        need(x.size >= 3, "Enter at least three points")
        val sxx = squares(x)
        val syy = squares(y)
        need(sxx > 0, "All x values are equal, so no line can be fitted")
        val sxy = x.indices.sumOf { (x[it] - mean(x)) * (y[it] - mean(y)) }
        val slope = sxy / sxx
        val intercept = mean(y) - slope * mean(x)
        val residual = x.indices.sumOf { (y[it] - intercept - slope * x[it]).pow(2) }
        val df = x.size - 2.0
        val sigma = sqrt(residual / df)
        val slopeError = sigma / sqrt(sxx)
        val offset = show(abs(intercept))
        val equation = "y = ${show(slope)}x" + if (offset == "0") "" else " ${if (intercept < 0) "-" else "+"} $offset"
        val lines = mutableListOf(StatLine("Line of best fit", equation))
        if (syy == 0.0) return StatReport("Linear regression", lines, "y is the same everywhere, so x explains nothing.")
        val r = (sxy / sqrt(sxx * syy)).coerceIn(-1.0, 1.0)
        lines += StatLine("Correlation (r)", show(r))
        lines += StatLine("R²", show(r * r))
        // A residual this small is rounding, not scatter
        if (residual <= 1e-24 * syy) return StatReport("Linear regression", lines, "The points lie exactly on a straight line.")
        val t = slope / slopeError
        val p = 2 * Distributions.tUpper(abs(t), df)
        val margin = Distributions.tQuantile(0.975, df) * slopeError
        lines += StatLine("Standard error of the slope", show(slopeError))
        lines += StatLine("95% interval for the slope", "${show(slope - margin)} to ${show(slope + margin)}")
        lines += StatLine("t", "${show(t)}, df ${df.toInt()}")
        lines += StatLine("p-value for the slope", showP(p))
        lines += StatLine("Residual standard error", show(sigma))
        return StatReport("Linear regression", lines, verdict(p, "The slope differs from zero"))
    }

    fun chiSquare(table: List<List<Double>>): StatReport {
        need(table.size >= 2 && table[0].size >= 2 && table.all { it.size == table[0].size }, "Enter a table with at least two rows and two columns")
        need(table.all { row -> row.all { it >= 0 } }, "Counts can't be negative")
        val rows = table.map { it.sum() }
        val columns = table[0].indices.map { c -> table.sumOf { it[c] } }
        val total = rows.sum()
        need(rows.all { it > 0 } && columns.all { it > 0 }, "A row or column adds up to zero")
        var statistic = 0.0
        var smallest = Double.MAX_VALUE
        for (r in table.indices) for (c in columns.indices) {
            val expected = rows[r] * columns[c] / total
            smallest = minOf(smallest, expected)
            statistic += (table[r][c] - expected).pow(2) / expected
        }
        val df = (rows.size - 1.0) * (columns.size - 1)
        val p = Distributions.chiSquareUpper(statistic, df)
        return StatReport(
            "Chi-square test of association",
            listOf(
                StatLine("Total count", show(total)),
                StatLine("χ²", show(statistic)),
                StatLine("Degrees of freedom", df.toInt().toString()),
                StatLine("p-value", showP(p)),
                StatLine("Strength (Cramér's V)", show(sqrt(statistic / (total * (minOf(rows.size, columns.size) - 1))))),
                StatLine("Smallest expected count", show(smallest) + if (smallest < 5) " (below 5: treat p with care)" else ""),
            ),
            verdict(p, "The rows and columns are associated"),
        )
    }

    private fun verdict(p: Double, claim: String): String =
        if (p < 0.05) "$claim (p ${showP(p).let { if (it.startsWith("<")) it else "= $it" }})."
        else "Not enough evidence at the 5% level (p = ${showP(p)})."

    private fun show(value: Double) = Numbers.format(value, 6)
    private fun showP(p: Double) = if (p < 0.0001) "< 0.0001" else Numbers.format(p, 4)

    private fun need(condition: Boolean, message: String) {
        if (!condition) throw NotSupported(message)
    }
}

/** Tail areas of the usual distributions, from the incomplete beta and gamma functions. */
object Distributions {
    private val LANCZOS = doubleArrayOf(
        676.5203681218851, -1259.1392167224028, 771.32342877765313, -176.61502916214059,
        12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7,
    )

    fun logGamma(x: Double): Double {
        if (x < 0.5) return ln(Math.PI / abs(kotlin.math.sin(Math.PI * x))) - logGamma(1.0 - x)
        val z = x - 1.0
        var sum = 0.99999999999980993
        for (i in LANCZOS.indices) sum += LANCZOS[i] / (z + i + 1)
        val t = z + LANCZOS.size - 0.5
        return 0.5 * ln(2 * Math.PI) + (z + 0.5) * ln(t) - t + ln(sum)
    }

    /** Regularised incomplete beta I_x(a, b) by Lentz's continued fraction. */
    fun incompleteBeta(x: Double, a: Double, b: Double): Double {
        if (x <= 0.0) return 0.0
        if (x >= 1.0) return 1.0
        if (x > (a + 1.0) / (a + b + 2.0)) return 1.0 - incompleteBeta(1.0 - x, b, a)
        val front = exp(logGamma(a + b) - logGamma(a) - logGamma(b) + a * ln(x) + b * ln(1.0 - x)) / a
        val tiny = 1e-300
        var c = 1.0
        var d = 1.0 - (a + b) * x / (a + 1.0)
        if (abs(d) < tiny) d = tiny
        d = 1.0 / d
        var h = d
        for (m in 1..5000) {
            var step = m * (b - m) * x / ((a + 2 * m - 1) * (a + 2 * m))
            d = 1.0 + step * d; if (abs(d) < tiny) d = tiny
            c = 1.0 + step / c; if (abs(c) < tiny) c = tiny
            d = 1.0 / d
            h *= d * c
            step = -(a + m) * (a + b + m) * x / ((a + 2 * m) * (a + 2 * m + 1))
            d = 1.0 + step * d; if (abs(d) < tiny) d = tiny
            c = 1.0 + step / c; if (abs(c) < tiny) c = tiny
            d = 1.0 / d
            val delta = d * c
            h *= delta
            if (abs(delta - 1.0) < 1e-15) break
        }
        return front * h
    }

    /** Upper regularised incomplete gamma Q(a, x). */
    fun upperGamma(a: Double, x: Double): Double {
        if (x <= 0.0) return 1.0
        val front = exp(a * ln(x) - x - logGamma(a))
        if (x < a + 1.0) {
            var term = 1.0 / a
            var sum = term
            var n = a
            for (i in 1..10_000) {
                n += 1.0
                term *= x / n
                sum += term
                if (abs(term) < abs(sum) * 1e-16) break
            }
            return 1.0 - sum * front
        }
        val tiny = 1e-300
        var b = x + 1.0 - a
        var c = 1.0 / tiny
        var d = 1.0 / b
        var h = d
        for (i in 1..10_000) {
            val an = -i * (i - a)
            b += 2.0
            d = an * d + b; if (abs(d) < tiny) d = tiny
            c = b + an / c; if (abs(c) < tiny) c = tiny
            d = 1.0 / d
            val delta = d * c
            h *= delta
            if (abs(delta - 1.0) < 1e-15) break
        }
        return front * h
    }

    /** P(T > t) for t ≥ 0. */
    fun tUpper(t: Double, df: Double): Double =
        if (t < 0) 1.0 - tUpper(-t, df) else 0.5 * incompleteBeta(df / (df + t * t), df / 2, 0.5)

    fun fUpper(f: Double, d1: Double, d2: Double): Double =
        if (f <= 0) 1.0 else incompleteBeta(d2 / (d2 + d1 * f), d2 / 2, d1 / 2)

    fun chiSquareUpper(x: Double, df: Double): Double = upperGamma(df / 2, x / 2)

    fun normalUpper(z: Double): Double =
        if (z < 0) 1.0 - normalUpper(-z) else 0.5 * upperGamma(0.5, z * z / 2)

    fun tQuantile(p: Double, df: Double): Double = invert(p) { 1.0 - tUpper(it, df) }
    fun normalQuantile(p: Double): Double = invert(p) { 1.0 - normalUpper(it) }

    private fun invert(p: Double, cdf: (Double) -> Double): Double {
        if (p == 0.5) return 0.0
        if (p < 0.5) return -invert(1.0 - p, cdf)
        var low = 0.0
        var high = 1.0
        while (cdf(high) < p && high < 1e12) { low = high; high *= 2.0 }
        repeat(200) {
            val mid = 0.5 * (low + high)
            if (mid == low || mid == high) return mid
            if (cdf(mid) < p) low = mid else high = mid
        }
        return 0.5 * (low + high)
    }
}
