package com.example.maths

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.random.Random

class AlgebraTest {
    private fun solved(text: String) = EquationSolver.solve(text).getOrThrow().inline()
    private fun matrix(vararg rows: String) = Matrix.parse(rows.map { it.split(' ') })

    @Test
    fun `equations get exact answers`() {
        for ((equation, answer) in listOf(
            "2x+3=7" to "x = 2",
            "x^2-5x+6=0" to "x = 2, 3",
            "x^2=2" to "x = ±√2",
            "x^2-x-1=0" to "x = (1 ± √5)/2",
            "x/3+1/2=5/6" to "x = 1",
            "0.1x^2-0.3x=0" to "x = 0, 3",
            "x+y=10\n2x-y=2" to "x = 4,  y = 6",
        )) assertEquals(equation, answer, solved(equation))
    }

    @Test
    fun `equations without answers say so`() {
        assertEquals("Always true", solved("5=5"))
        assertEquals("No solution", solved("x+1=x"))
        assertEquals("no real solution", solved("x^4+1=0"))
        assertEquals("x = ±i", solved("x^2+1=0"))
        assertTrue(EquationSolver.solve("x+").isFailure)
    }

    @Test
    fun `working is shown with the answer`() {
        val golden = EquationSolver.solve("x^2-x-1=0").getOrThrow()
        assertTrue("${golden.notes}", golden.notes.any { it.contains("= 5") } && golden.notes.any { it.contains("-0.618034, 1.61803") })
        val triple = EquationSolver.solve("(x-1)^3=0").getOrThrow()
        assertEquals("x = 1", triple.inline())
        assertTrue("${triple.notes}", triple.notes.any { it.contains("3 times") })
    }

    @Test
    fun `roots of random polynomials really are roots`() {
        val random = Random(4)
        repeat(400) {
            val degree = 1 + random.nextInt(6)
            val c = List(degree) { Rational.of(random.nextLong(-20, 21)) } + Rational.of(random.nextLong(1, 6))
            val roots = EquationSolver.polynomialRoots(c)
            assertEquals("$c", degree, roots.size)
            for (z in roots) {
                var re = 0.0
                var im = 0.0
                var size = 0.0
                for (k in degree downTo 0) {
                    val next = re * z.re - im * z.im + c[k].toDouble()
                    im = re * z.im + im * z.re
                    re = next
                    size = size * hypot(z.re, z.im) + abs(c[k].toDouble())
                }
                assertTrue("$c root ${z.text}", hypot(re, im) <= 1e-6 * max(1.0, size))
            }
        }
    }

    @Test
    fun `matrix rules hold for random matrices`() {
        val random = Random(3)
        repeat(300) {
            val n = 1 + random.nextInt(5)
            fun next() = Matrix(List(n) { List(n) { Rational.of(random.nextLong(-9, 10)) } })
            val p = next()
            val q = next()
            assertEquals("det(PQ) = det P · det Q", (p * q).determinant(), p.determinant() * q.determinant())
            assertEquals("(PQ)ᵀ = QᵀPᵀ", (p * q).transposed(), q.transposed() * p.transposed())
            if (!p.determinant().isZero) assertEquals("P·P⁻¹ = I", Matrix.identity(n), p * p.inverse())
            val constant = p.characteristicPolynomial()[0]
            assertEquals("χ(0) = (−1)ⁿ det P", if (n % 2 == 0) p.determinant() else -p.determinant(), constant)
        }
    }

    @Test
    fun `matrix problems are explained`() {
        val singular = matrix("1 2", "2 4")
        assertEquals(1, singular.rank())
        assertThrows(NotSupported::class.java) { singular.inverse() }
        assertThrows(NotSupported::class.java) { matrix("1 2", "3 4") * matrix("1 2") }
        assertThrows(NotSupported::class.java) { matrix("1 2") + matrix("1") }
        assertEquals(listOf("i", "-i").sorted(), matrix("0 -1", "1 0").eigenvalues().sorted())
    }
}
