package com.example.converter

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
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
import com.example.ui.components.AppButton
import com.example.ui.components.AppField
import com.example.ui.components.AppIcons
import com.example.ui.components.AppMenu
import com.example.ui.components.AppMenuItem
import com.example.ui.components.ChipRow
import com.example.ui.components.ToolButton
import com.example.ui.maths.Hint
import com.example.ui.maths.ResultCard

/** Converts between units; every category works offline, and money uses the last rates that were downloaded. */
@Composable
fun UnitConverter(controller: ConverterController, onInsert: (String) -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { controller.open() }
    ChipRow(UnitCategory.entries, state.category, { it.label }, controller::selectCategory, tag = { "unit_category_${it.name.lowercase()}" }, inset = 18.dp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppField(
            state.inputText, controller::setInput, Modifier.weight(1f).testTag("unit_converter_input"), label = "Amount",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        AppButton("+/−", controller::negate, Modifier.heightIn(min = 56.dp))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        UnitPicker("From", state.fromUnit, state.category, controller::selectFrom, Modifier.weight(1f).testTag("unit_from"))
        ToolButton(AppIcons.Swap, "Swap units", controller::swap, Modifier.testTag("unit_swap"))
        UnitPicker("To", state.toUnit, state.category, controller::selectTo, Modifier.weight(1f).testTag("unit_to"))
    }
    val equation = state.summaryEquation()
    ResultCard(equation?.let { Result.success(it) }, onInsert = { equation?.let(onInsert) }, copy = "${state.formattedResult} ${state.toUnit.symbol}")
    if (state.category == UnitCategory.CURRENCY) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(state.ratesStatusLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            AppButton(if (state.isRefreshingRates) "Updating…" else "Update rates", { controller.refreshRates() }, enabled = !state.isRefreshingRates, small = true)
        }
    }
    if (equation == null) {
        Hint("Type an amount.")
    } else {
        Column {
            for (item in state.quickEquivalents.filter { it.unit.id != state.fromUnitId }) {
                HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Convert to ${item.unit.name}") { controller.selectTo(item.unit.id) }.heightIn(min = 46.dp),
                ) {
                    Text(item.unit.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text("${item.formattedValue} ${item.unit.symbol}", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun UnitPicker(label: String, unit: UnitDefinition, category: UnitCategory, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Box(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceVariant)
                .clickable(source, ripple(), role = Role.DropdownList, onClickLabel = "Change unit") { open = true }.heightIn(min = 56.dp).padding(start = 16.dp, end = 12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Text(unit.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(AppIcons.CaretDown, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
        AppMenu(open, { open = false }) {
            for (option in UnitConversionEngine.unitsFor(category)) {
                AppMenuItem("${option.name} (${option.symbol})", { open = false; onSelect(option.id) }, chosen = option.id == unit.id)
            }
        }
    }
}
