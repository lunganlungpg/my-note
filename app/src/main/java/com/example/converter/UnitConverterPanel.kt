package com.example.converter

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Scale
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioPaper
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceVariant

private val QuickPresetValues = listOf("1", "10", "25", "100", "0", "-40")

@Composable
fun UnitConverterPanel(
    uiState: UnitConverterUiState,
    onClose: () -> Unit,
    onSelectCategory: (UnitCategory) -> Unit,
    onUpdateInput: (String) -> Unit,
    onNegateInput: () -> Unit,
    onSelectFromUnit: (String) -> Unit,
    onSelectToUnit: (String) -> Unit,
    onSwapUnits: () -> Unit,
    onRefreshRates: () -> Unit,
    onInsertToCanvas: () -> Unit,
    onCopiedMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = uiState.isOpen) {
        onClose()
    }

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    AnimatedVisibility(
        visible = uiState.isOpen,
        enter = fadeIn(spring()) + slideInVertically(spring()) { it / 3 },
        exit = fadeOut() + slideOutVertically { it / 3 },
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            // Sibling scrim behind the floating converter sheet
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.24f))
                    .pointerInput(Unit) {
                        detectTapGestures { onClose() }
                    },
            )

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 580.dp)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                val maxPanelH = (maxHeight * 0.86f).coerceAtLeast(280.dp)

                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = StudioSurface,
                    border = BorderStroke(1.dp, StudioBorder),
                    shadowElevation = 14.dp,
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxPanelH)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .testTag("unit_converter_panel"),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Header Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = CobaltContainer,
                                modifier = Modifier.size(34.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.SwapHoriz,
                                        contentDescription = null,
                                        tint = CobaltPrimary,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.unit_converter_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = SlateInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${uiState.category.label} · ${uiState.fromUnit.name} → ${uiState.toUnit.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateInkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            IconButton(
                                onClick = onClose,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(42.dp)
                                    .testTag("unit_converter_close_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.cd_close_unit_converter),
                                    tint = SlateInk,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        HorizontalDivider(color = StudioBorder)

                        // Scrollable Body
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // Category Selector Row (Length / Mass / Temp / Currency)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                UnitCategory.entries.forEach { category ->
                                    val selected = category == uiState.category
                                    Surface(
                                        onClick = { onSelectCategory(category) },
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (selected) CobaltPrimary else StudioSurfaceVariant,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) CobaltPrimary else StudioBorder,
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("unit_category_${category.name.lowercase()}"),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(
                                                imageVector = categoryIcon(category),
                                                contentDescription = null,
                                                tint = if (selected) Color.White else SlateInkMuted,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = category.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (selected) Color.White else SlateInk,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }

                            // Live Currency Status Banner
                            if (uiState.category == UnitCategory.CURRENCY) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (uiState.ratesAreLive) EmeraldContainer.copy(alpha = 0.7f) else StudioSurfaceVariant,
                                    border = BorderStroke(
                                        1.dp,
                                        if (uiState.ratesAreLive) EmeraldSuccess.copy(alpha = 0.35f) else StudioBorder,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("unit_currency_status_bar"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        val eurRate = uiState.usdRates["EUR"] ?: 0.925
                                        Text(
                                            text = "${uiState.ratesStatusLabel} · 1 USD = ${
                                                String.format(java.util.Locale.US, "%.3f", eurRate)
                                            } EUR",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = if (uiState.ratesAreLive) EmeraldSuccess else SlateInkMuted,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (uiState.isRefreshingRates) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = CobaltPrimary,
                                            )
                                        } else {
                                            Surface(
                                                onClick = onRefreshRates,
                                                shape = RoundedCornerShape(10.dp),
                                                color = StudioSurface,
                                                border = BorderStroke(1.dp, StudioBorder),
                                                modifier = Modifier.testTag("unit_refresh_rates_button"),
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Refresh,
                                                        contentDescription = stringResource(R.string.cd_refresh_rates),
                                                        tint = CobaltPrimary,
                                                        modifier = Modifier.size(13.dp),
                                                    )
                                                    Text(
                                                        text = "Refresh",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = CobaltPrimary,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            val categoryUnits = UnitConversionEngine.unitsFor(uiState.category)

                            // FROM Input Card
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = StudioPaper,
                                border = BorderStroke(1.dp, StudioBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        categoryUnits.forEach { unit ->
                                            val isSelected = unit.id == uiState.fromUnitId
                                            UnitChoiceChip(
                                                unit = unit,
                                                selected = isSelected,
                                                onClick = { onSelectFromUnit(unit.id) },
                                                testTag = "unit_from_chip_${unit.id}",
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        BasicTextField(
                                            value = uiState.inputText,
                                            onValueChange = { raw ->
                                                val filtered = raw.filter { it.isDigit() || it == '.' || it == '-' }
                                                onUpdateInput(filtered)
                                            },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            textStyle = MaterialTheme.typography.headlineSmall.copy(
                                                fontFamily = JetBrainsMono,
                                                fontWeight = FontWeight.SemiBold,
                                                color = SlateInk,
                                            ),
                                            cursorBrush = SolidColor(CobaltPrimary),
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(vertical = 4.dp)
                                                .testTag("unit_from_input"),
                                            decorationBox = { inner ->
                                                if (uiState.inputText.isEmpty()) {
                                                    Text(
                                                        text = "0",
                                                        style = MaterialTheme.typography.headlineSmall.copy(
                                                            fontFamily = JetBrainsMono,
                                                        ),
                                                        color = SlateInkMuted.copy(alpha = 0.5f),
                                                    )
                                                }
                                                inner()
                                            },
                                        )

                                        Surface(
                                            onClick = onNegateInput,
                                            shape = RoundedCornerShape(10.dp),
                                            color = StudioSurfaceVariant,
                                            border = BorderStroke(1.dp, StudioBorder),
                                            modifier = Modifier.testTag("unit_negate_button"),
                                        ) {
                                            Text(
                                                text = "+/-",
                                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                                                color = SlateInk,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                            )
                                        }

                                        Surface(
                                            onClick = { onUpdateInput("") },
                                            shape = RoundedCornerShape(10.dp),
                                            color = StudioSurfaceVariant,
                                            border = BorderStroke(1.dp, StudioBorder),
                                            modifier = Modifier.testTag("unit_clear_input_button"),
                                        ) {
                                            Text(
                                                text = "Clear",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SlateInkMuted,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                            )
                                        }
                                    }

                                    // 1-Tap Quick Value Chips
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        QuickPresetValues.forEach { preset ->
                                            Surface(
                                                onClick = { onUpdateInput(preset) },
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (uiState.inputText == preset) CobaltContainer else StudioSurface,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (uiState.inputText == preset) CobaltPrimary else StudioBorder,
                                                ),
                                                modifier = Modifier.testTag("unit_preset_$preset"),
                                            ) {
                                                Text(
                                                    text = preset,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                    color = if (uiState.inputText == preset) CobaltOnContainer else SlateInkMuted,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Center Swap Button Bar
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    onClick = onSwapUnits,
                                    shape = RoundedCornerShape(16.dp),
                                    color = CobaltContainer,
                                    border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.35f)),
                                    modifier = Modifier.testTag("unit_swap_button"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.SwapVert,
                                            contentDescription = stringResource(R.string.cd_swap_units),
                                            tint = CobaltPrimary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = "Swap ${uiState.fromUnit.symbol} ↔ ${uiState.toUnit.symbol}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = CobaltOnContainer,
                                        )
                                    }
                                }
                            }

                            // TO Result Card
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = CobaltContainer.copy(alpha = 0.25f),
                                border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        categoryUnits.forEach { unit ->
                                            val isSelected = unit.id == uiState.toUnitId
                                            UnitChoiceChip(
                                                unit = unit,
                                                selected = isSelected,
                                                onClick = { onSelectToUnit(unit.id) },
                                                testTag = "unit_to_chip_${unit.id}",
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "${uiState.formattedResult} ${uiState.toUnit.symbol}",
                                            style = MaterialTheme.typography.headlineSmall.copy(
                                                fontFamily = JetBrainsMono,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = CobaltPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("unit_to_result"),
                                        )

                                        Surface(
                                            onClick = {
                                                val eq = uiState.summaryEquation() ?: uiState.formattedResult
                                                clipboard.setText(AnnotatedString(eq))
                                                onCopiedMessage("Copied: $eq")
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            color = StudioSurface,
                                            border = BorderStroke(1.dp, StudioBorder),
                                            modifier = Modifier.testTag("unit_copy_result_button"),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.ContentCopy,
                                                    contentDescription = null,
                                                    tint = SlateInk,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                                Text(
                                                    text = "Copy",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = SlateInk,
                                                )
                                            }
                                        }

                                        Surface(
                                            onClick = onInsertToCanvas,
                                            shape = RoundedCornerShape(12.dp),
                                            color = CobaltPrimary,
                                            modifier = Modifier.testTag("unit_insert_to_canvas_button"),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.NoteAdd,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                                Text(
                                                    text = "Insert",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // All Quick Equivalents Strip
                            if (uiState.quickEquivalents.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Quick equivalents",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateInkMuted,
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        uiState.quickEquivalents.forEach { eq ->
                                            val isCurrentTarget = eq.unit.id == uiState.toUnitId
                                            Surface(
                                                onClick = { onSelectToUnit(eq.unit.id) },
                                                shape = RoundedCornerShape(12.dp),
                                                color = if (isCurrentTarget) CobaltContainer else StudioSurfaceVariant,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isCurrentTarget) CobaltPrimary else StudioBorder,
                                                ),
                                                modifier = Modifier.testTag("unit_eq_chip_${eq.unit.id}"),
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Text(
                                                        text = eq.formattedValue,
                                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                                                        color = if (isCurrentTarget) CobaltOnContainer else SlateInk,
                                                    )
                                                    Text(
                                                        text = if (uiState.category == UnitCategory.CURRENCY) eq.unit.id else eq.unit.symbol,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (isCurrentTarget) CobaltPrimary else SlateInkMuted,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnitChoiceChip(
    unit: UnitDefinition,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) CobaltPrimary else StudioSurface,
        border = BorderStroke(1.dp, if (selected) CobaltPrimary else StudioBorder),
        modifier = Modifier.testTag(testTag),
    ) {
        Text(
            text = if (unit.category == UnitCategory.CURRENCY) "${unit.id} ${unit.symbol}" else "${unit.symbol} · ${unit.name}",
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) Color.White else SlateInk,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
        )
    }
}

private fun categoryIcon(category: UnitCategory): ImageVector = when (category) {
    UnitCategory.LENGTH -> Icons.Filled.Straighten
    UnitCategory.MASS -> Icons.Filled.Scale
    UnitCategory.TEMPERATURE -> Icons.Filled.Thermostat
    UnitCategory.CURRENCY -> Icons.Filled.CurrencyExchange
}
