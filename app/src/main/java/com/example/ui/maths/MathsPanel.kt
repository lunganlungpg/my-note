package com.example.ui.maths

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.converter.ConverterController
import com.example.converter.UnitConverter
import com.example.ui.components.AppIcons
import com.example.ui.components.ChoiceRow
import com.example.ui.components.ToolButton
import com.example.ui.components.isCramped
import com.example.ui.components.windowHeight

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
    onClose: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(MathsTab.CALCULATE) }
    val insert = { text: String -> onInsert(withMinus(text)) }
    // Typing on a phone held sideways leaves room for the field only; the keyboard's own key closes it
    if (isCramped()) {
        Spacer(Modifier.height(10.dp))
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp, bottom = if (windowHeight() < 680.dp) 0.dp else 4.dp)) {
            ChoiceRow(
                MathsTab.entries, tab, { it.label }, { if (it == MathsTab.GRAPH) onOpenGraph(null) else tab = it },
                Modifier.weight(1f), tag = { "maths_tab_${it.name.lowercase()}" }, inset = 20.dp, follow = true,
            )
            ToolButton(AppIcons.Close, "Close", onClose, Modifier.padding(end = 6.dp).testTag("panel_close"), iconSize = 22.dp)
        }
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(if (windowHeight() < 480.dp) 5.dp else 8.dp),
        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = PANEL_EDGE).padding(bottom = 14.dp),
    ) {
        when (tab) {
            MathsTab.CALCULATE, MathsTab.GRAPH -> CalculatorTool(inDegrees, onDegrees, insert)
            MathsTab.SOLVE -> EquationTool(insert, onOpenGraph)
            MathsTab.CALCULUS -> CalculusTool(insert, onOpenGraph)
            MathsTab.MATRIX -> MatrixTool(insert)
            MathsTab.STATISTICS -> StatisticsTool(insert)
            MathsTab.UNITS -> UnitConverter(converter, insert)
        }
    }
}
