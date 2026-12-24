package com.example.maths

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Expected values come from SciPy 1.x (scipy.stats). */
class StatisticsTest {
    private val a = listOf(5.1, 4.9, 6.2, 5.8, 6.0, 5.5, 5.3)
    private val b = listOf(6.4, 6.9, 5.9, 7.1, 6.8, 6.6)
    private val c = listOf(4.4, 4.9, 5.2, 4.1, 4.8)

    private fun StatReport.value(label: String): Double {
        val line = lines.firstOrNull { it.label == label } ?: lines.firstOrNull { it.label.contains(label) } ?: error("$title has no $label, only ${lines.map { it.label }}")
        return Regex("-?\\d+(\\.\\d+)?(×10[⁻⁰¹²³⁴⁵⁶⁷⁸⁹]+)?").find(line.value)!!.value.toDoubleOrNull() ?: Double.NaN
    }

    @Test
    fun `tail areas match SciPy`() {
        assertEquals(0.035618535729039044, Distributions.tUpper(2.1, 7.5), 1e-12)
        assertEquals(0.06490547151887449, Distributions.fUpper(3.3, 2.0, 15.0), 1e-12)
        assertEquals(0.012525358621074381, Distributions.chiSquareUpper(8.76, 2.0), 1e-12)
        assertEquals(0.024997895148220435, Distributions.normalUpper(1.96), 1e-12)
        assertEquals(2.4469118511449786, Distributions.tQuantile(0.975, 6.0), 1e-9)
        assertEquals(1.959963984540054, Distributions.normalQuantile(0.975), 1e-9)
    }

    @Test
    fun `tail areas stay between 0 and 1 and never increase`() {
        for (df in listOf(1.0, 2.5, 30.0, 4000.0)) {
            var last = 1.0
            for (i in -400..400) {
                val p = Distributions.tUpper(i / 20.0, df)
                assertTrue(p in 0.0..1.0 && p <= last + 1e-15)
                last = p
            }
        }
    }

    @Test
    fun `tests match SciPy`() {
        assertEquals(0.0240725943947707, Statistics.oneSampleT(a, 5.0).value("p-value"), 1e-4)
        assertEquals(0.0013154407659220185, Statistics.welchT(a, b).value("p-value"), 1e-5)
        assertEquals(0.021102296716128607, Statistics.pairedT(a.take(6), b).value("p-value"), 1e-4)
        assertEquals(25.686623863868288, Statistics.anova(listOf(a, b, c)).value("F"), 1e-3)
        assertEquals(0.01061534646197668, Statistics.chiSquare(listOf(listOf(20.0, 30.0, 25.0), listOf(35.0, 15.0, 25.0))).value("p-value"), 1e-4)
        val fit = Statistics.regression((1..6).map { it.toDouble() }, listOf(2.2, 3.9, 6.3, 7.8, 10.4, 11.7))
        assertEquals(0.9971564024049938, fit.value("Correlation (r)"), 1e-5)
        assertEquals(0.07395530917454206, fit.value("Standard error of the slope"), 1e-5)
    }

    @Test
    fun `data problems are explained`() {
        assertThrows(NotSupported::class.java) { Statistics.parseNumbers("1, 2; x") }
        assertThrows(NotSupported::class.java) { Statistics.welchT(listOf(1.0), a) }
        assertThrows(NotSupported::class.java) { Statistics.regression(a, b) }
        assertEquals(listOf(1.0, 2.0, 3.0, 4.5, -0.5, 1000.0), Statistics.parseNumbers("1, 2;3\n4.5  -1/2 1e3"))
    }
}
