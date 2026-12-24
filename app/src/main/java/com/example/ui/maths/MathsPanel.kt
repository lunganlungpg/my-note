package com.example.ui.maths

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.converter.ConverterController
import com.example.converter.UnitConverter
import com.example.ui.components.ChoiceRow

private enum class MathsTab(val label: String) {
    CALCULATE("Calculate"),
    SOLVE("Equations"),
    GRAPH("Graph"),
    CALCULUS("Calculus"),
    MATRIX("Matrices"),
    STATISTICS("Statistics"),
    UNITS("Units"),
}

/** Everything here is worked out on the phone: no key, no internet, exact fractions and roots where possible. */
@Composable
fun ColumnScope.MathsPanel(
    converter: ConverterController,
    inDegrees: Boolean,
    onDegrees: (Boolean) -> Unit,
    onInsert: (String) -> Unit,
    onOpenGraph: (equation: String?) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(MathsTab.CALCULATE) }
    ChoiceRow(
        MathsTab.entries, tab, { it.label }, { if (it == MathsTab.GRAPH) onOpenGraph(null) else tab = it },
        Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), tag = { "maths_tab_${it.name.lowercase()}" },
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
    ) {
        when (tab) {
            MathsTab.CALCULATE, MathsTab.GRAPH -> CalculatorTool(inDegrees, onDegrees, onInsert)
            MathsTab.SOLVE -> EquationTool(onInsert, onOpenGraph)
            MathsTab.CALCULUS -> CalculusTool(onInsert, onOpenGraph)
            MathsTab.MATRIX -> MatrixTool(onInsert)
            MathsTab.STATISTICS -> StatisticsTool(onInsert)
            MathsTab.UNITS -> UnitConverter(converter, onInsert)
        }
    }
}
