package com.example.converter

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.ChoiceRow
import com.example.ui.components.ToolButton
import com.example.ui.maths.Hint
import com.example.ui.maths.ResultCard

/** Converts between units; every category works offline, and money uses the last rates that were downloaded. */
@Composable
fun UnitConverter(controller: ConverterController, onInsert: (String) -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { controller.open() }
    ChoiceRow(UnitCategory.entries, state.category, { it.label }, controller::selectCategory, tag = { "unit_category_${it.name.lowercase()}" })
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            state.inputText, controller::setInput, label = { Text("Amount") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f).testTag("unit_converter_input"),
        )
        TextButton(controller::negate) { Text("+/−") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        UnitPicker("From", state.fromUnit, state.category, controller::selectFrom, Modifier.weight(1f).testTag("unit_from"))
        ToolButton(Icons.Filled.SwapVert, "Swap units", controller::swap, Modifier.testTag("unit_swap"))
        UnitPicker("To", state.toUnit, state.category, controller::selectTo, Modifier.weight(1f).testTag("unit_to"))
    }
    val equation = state.summaryEquation()
    ResultCard(equation?.let { Result.success(it) }, onInsert = { equation?.let(onInsert) }, copy = "${state.formattedResult} ${state.toUnit.symbol}")
    if (state.category == UnitCategory.CURRENCY) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(state.ratesStatusLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton({ controller.refreshRates() }, enabled = !state.isRefreshingRates) { Text(if (state.isRefreshingRates) "Updating…" else "Update rates") }
        }
    }
    if (equation == null) {
        Hint("Type an amount.")
    } else {
        for (item in state.quickEquivalents.filter { it.unit.id != state.fromUnitId }) {
            Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Convert to ${item.unit.name}") { controller.selectTo(item.unit.id) }
                    .heightIn(min = 44.dp).padding(horizontal = 6.dp),
            ) {
                Text(item.unit.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text("${item.formattedValue} ${item.unit.symbol}", style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun UnitPicker(label: String, unit: UnitDefinition, category: UnitCategory, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(role = Role.DropdownList, onClickLabel = "Change unit") { open = true }.heightIn(min = 52.dp).padding(start = 12.dp, end = 4.dp),
        ) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(unit.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(open, { open = false }) {
            for (option in UnitConversionEngine.unitsFor(category)) {
                DropdownMenuItem({ Text("${option.name} (${option.symbol})") }, { open = false; onSelect(option.id) })
            }
        }
    }
}
