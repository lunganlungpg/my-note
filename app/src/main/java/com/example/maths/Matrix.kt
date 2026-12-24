package com.example.maths

class Matrix(val rows: List<List<Rational>>) {
    val height: Int get() = rows.size
    val width: Int get() = rows.firstOrNull()?.size ?: 0
    val isSquare: Boolean get() = height == width

    init {
        require(rows.isNotEmpty() && width > 0 && rows.all { it.size == width }) { "Every row needs the same number of values" }
    }

    operator fun plus(o: Matrix) = combine(o) { a, b -> a + b }
    operator fun minus(o: Matrix) = combine(o) { a, b -> a - b }

    private fun combine(o: Matrix, op: (Rational, Rational) -> Rational): Matrix {
        if (height != o.height || width != o.width) throw NotSupported("Adding needs two matrices of the same size")
        return Matrix(rows.mapIndexed { r, row -> row.mapIndexed { c, v -> op(v, o.rows[r][c]) } })
    }

    operator fun times(o: Matrix): Matrix {
        if (width != o.height) {
            throw NotSupported("Can't multiply $height×$width by ${o.height}×${o.width}: the inner sizes must match")
        }
        return Matrix(
            rows.map { row ->
                List(o.width) { c -> row.indices.fold(Rational.ZERO) { sum, k -> sum + row[k] * o.rows[k][c] } }
            },
        )
    }

    fun scaled(factor: Rational) = Matrix(rows.map { row -> row.map { it * factor } })

    fun transposed() = Matrix(List(width) { c -> rows.map { it[c] } })

    fun trace(): Rational {
        needSquare("The trace")
        return rows.indices.fold(Rational.ZERO) { sum, i -> sum + rows[i][i] }
    }

    fun determinant(): Rational {
        needSquare("The determinant")
        val work = rows.map { it.toMutableList() }.toMutableList()
        var result = Rational.ONE
        for (c in 0 until width) {
            val pivot = (c until height).firstOrNull { !work[it][c].isZero } ?: return Rational.ZERO
            if (pivot != c) {
                val swapped = work[pivot]
                work[pivot] = work[c]
                work[c] = swapped
                result = -result
            }
            result *= work[c][c]
            for (r in c + 1 until height) {
                val factor = work[r][c] / work[c][c]
                if (!factor.isZero) for (k in c until width) work[r][k] = work[r][k] - factor * work[c][k]
            }
        }
        return result
    }

    class Reduced(val matrix: Matrix, val pivots: List<Int>)

    fun rref(): Reduced {
        val work = rows.map { it.toMutableList() }.toMutableList()
        val pivots = mutableListOf<Int>()
        var row = 0
        for (c in 0 until width) {
            if (row == height) break
            val pivot = (row until height).firstOrNull { !work[it][c].isZero } ?: continue
            val swapped = work[pivot]
            work[pivot] = work[row]
            work[row] = swapped
            val lead = work[row][c]
            for (k in 0 until width) work[row][k] = work[row][k] / lead
            for (r in 0 until height) {
                if (r == row || work[r][c].isZero) continue
                val factor = work[r][c]
                for (k in 0 until width) work[r][k] = work[r][k] - factor * work[row][k]
            }
            pivots += c
            row++
        }
        return Reduced(Matrix(work), pivots)
    }

    fun rank(): Int = rref().pivots.size

    fun inverse(): Matrix {
        needSquare("An inverse")
        val joined = Matrix(rows.mapIndexed { r, row -> row + List(height) { c -> if (r == c) Rational.ONE else Rational.ZERO } })
        val reduced = joined.rref()
        if (reduced.pivots != (0 until height).toList()) throw NotSupported("The determinant is 0, so there is no inverse")
        return Matrix(reduced.matrix.rows.map { it.drop(height) })
    }

    fun power(n: Int): Matrix {
        needSquare("A power")
        if (n < 0) return inverse().power(-n)
        var result = identity(height)
        var base = this
        var rest = n
        while (rest > 0) {
            if (rest and 1 == 1) result *= base
            base *= base
            rest = rest shr 1
        }
        return result
    }

    /** Characteristic polynomial by the Faddeev–LeVerrier method, constant term first. */
    fun characteristicPolynomial(): List<Rational> {
        needSquare("Eigenvalues")
        val n = height
        val coefficients = MutableList(n + 1) { Rational.ZERO }
        coefficients[n] = Rational.ONE
        var m = Matrix(List(n) { List(n) { Rational.ZERO } })
        for (k in 1..n) {
            m = this * m + identity(n).scaled(coefficients[n - k + 1])
            coefficients[n - k] = -((this * m).trace() / Rational.of(k.toLong()))
        }
        return coefficients
    }

    fun eigenvalues(): List<String> {
        val roots = EquationSolver.polynomialRoots(characteristicPolynomial())
        return roots.groupBy { it.text }.map { (text, same) -> text + if (same.size > 1) "  (×${same.size})" else "" }
    }

    /** Cells as text, ready to draw in brackets. */
    fun toText(): List<List<String>> = rows.map { row -> row.map { ComputedValue(it, it.toDouble()).display() } }

    private fun needSquare(what: String) {
        if (!isSquare) throw NotSupported("$what needs a square matrix; this one is $height×$width")
    }

    override fun equals(other: Any?) = other is Matrix && other.rows == rows
    override fun hashCode() = rows.hashCode()
    override fun toString() = rows.joinToString("; ") { it.joinToString(" ") }

    companion object {
        fun identity(n: Int) = Matrix(List(n) { r -> List(n) { c -> if (r == c) Rational.ONE else Rational.ZERO } })

        /** Reads cells such as "3", "-1/2", "0.25" or "2^3". Blank cells count as 0. */
        fun parse(cells: List<List<String>>): Matrix = Matrix(
            cells.mapIndexed { r, row ->
                row.mapIndexed { c, text ->
                    if (text.isBlank()) {
                        Rational.ZERO
                    } else {
                        Rational.parse(text)
                            ?: com.example.graphing.MathExpressionEvaluator.parseExpression(text).getOrNull()?.let(Numbers::exactValue)
                            ?: throw NotSupported("Row ${r + 1}, column ${c + 1}: \"$text\" is not a number")
                    }
                }
            },
        )
    }
}
