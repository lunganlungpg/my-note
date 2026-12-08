package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.R
import com.example.ai.AiProviderDetector
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.PaperStyle
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.ErrorContainerLight
import com.example.ui.theme.ErrorOnContainer
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.TargetRed
import com.example.ui.viewmodel.ConnectionTestUiState
import kotlin.math.roundToLong

@Composable
fun SettingsDialog(
    settings: AppSettings,
    currentPaperStyle: PaperStyle,
    connectionTestState: ConnectionTestUiState,
    scanningProviderId: String? = null,
    onDismiss: () -> Unit,
    onSaveSettings: (AppSettings) -> Unit,
    onSelectPaperStyle: (PaperStyle) -> Unit,
    onAutoPairKey: (String, AiProviderType?) -> Unit,
    onSelectActiveProvider: (String) -> Unit,
    onSelectModelForProvider: (String, String) -> Unit = { _, _ -> },
    onSelectAllFreeForProvider: (String) -> Unit = {},
    onScanModelsForProvider: (String) -> Unit = {},
    onRemovePairedProvider: (String) -> Unit,
    onResetConnectionTest: () -> Unit,
    onOpenFontStudio: () -> Unit,
) {
    var apiKeyDraft by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var manualProvider by remember { mutableStateOf<AiProviderType?>(null) }
    var autoSolve by remember(settings) { mutableStateOf(settings.autoSolveEnabled) }
    var turboMode by remember(settings) { mutableStateOf(settings.turboLatencyMode) }
    var autoFailover by remember(settings) { mutableStateOf(settings.autoFailoverEnabled) }
    var useFontForMath by remember(settings) { mutableStateOf(settings.useCalligraphyFontForMath) }
    var stylusOnly by remember(settings) { mutableStateOf(settings.stylusOnlyMode) }
    var holdToSnap by remember(settings) { mutableStateOf(settings.holdToSnapShapes) }
    var debounceMs by remember(settings) { mutableLongStateOf(settings.debounceMs) }
    var paperStyle by remember(currentPaperStyle) { mutableStateOf(currentPaperStyle) }

    val detectedProvider = remember(apiKeyDraft) {
        AiProviderDetector.detectFromPrefix(apiKeyDraft)
    }
    val effectiveProvider = manualProvider ?: detectedProvider

    // Clear input automatically after a successful pair so adding a 2nd/3rd backup key is effortless
    LaunchedEffect(connectionTestState) {
        if (connectionTestState is ConnectionTestUiState.Success) {
            apiKeyDraft = ""
            manualProvider = null
        }
    }

    Dialog(
        onDismissRequest = {
            onResetConnectionTest()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth(0.93f)
                .padding(vertical = 20.dp)
                .testTag("settings_dialog"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.title_settings),
                        style = MaterialTheme.typography.titleLarge,
                        color = SlateInk,
                    )
                    IconButton(
                        onClick = {
                            onResetConnectionTest()
                            onDismiss()
                        },
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_close_dialog),
                            tint = SlateInkMuted,
                        )
                    }
                }

                HorizontalDivider(color = StudioBorder, modifier = Modifier.padding(vertical = 8.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // 1. Multi-AI Auto-Pair Hub
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.settings_multiai_section),
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateInk,
                        )
                        Text(
                            text = stringResource(R.string.settings_multiai_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateInkMuted,
                        )

                        // Unified Auto-Detect Key Input Card
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = StudioSurfaceVariant,
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = apiKeyDraft,
                                    onValueChange = {
                                        apiKeyDraft = it
                                        onResetConnectionTest()
                                    },
                                    label = { Text(stringResource(R.string.settings_pair_key_label)) },
                                    placeholder = { Text(stringResource(R.string.settings_pair_key_placeholder)) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                                    visualTransformation = if (showKey) {
                                        VisualTransformation.None
                                    } else {
                                        PasswordVisualTransformation()
                                    },
                                    trailingIcon = {
                                        IconButton(onClick = { showKey = !showKey }) {
                                            Icon(
                                                imageVector = if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                contentDescription = "Toggle key visibility",
                                            )
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("api_key_input"),
                                )

                                // Optional Provider Picker Chips (Auto-detect by default, or tap a specific provider)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    FilterChip(
                                        selected = manualProvider == null,
                                        onClick = {
                                            manualProvider = null
                                            onResetConnectionTest()
                                        },
                                        label = { Text("Auto", style = MaterialTheme.typography.labelSmall) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = CobaltContainer,
                                            selectedLabelColor = CobaltOnContainer,
                                        ),
                                        modifier = Modifier.testTag("provider_chip_auto"),
                                    )
                                    AiProviderDetector.externalProviders.forEach { prov ->
                                        FilterChip(
                                            selected = manualProvider == prov,
                                            onClick = {
                                                manualProvider = prov
                                                onResetConnectionTest()
                                            },
                                            label = { Text(prov.badgeShort, style = MaterialTheme.typography.labelSmall) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = CobaltContainer,
                                                selectedLabelColor = CobaltOnContainer,
                                            ),
                                            modifier = Modifier.testTag("provider_chip_${prov.name.lowercase()}"),
                                        )
                                    }
                                }

                                // Instant Live Provider Detection Badge + Test & Auto-Pair Button
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (effectiveProvider != null) CobaltContainer else StudioSurface,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Key,
                                                contentDescription = null,
                                                tint = if (effectiveProvider != null) CobaltPrimary else SlateInkMuted,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = when {
                                                    manualProvider != null -> "${manualProvider!!.displayName} selected"
                                                    detectedProvider != null -> "${detectedProvider.displayName} detected"
                                                    else -> "Auto-detects AI provider"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (effectiveProvider != null) CobaltOnContainer else SlateInkMuted,
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = { onAutoPairKey(apiKeyDraft, effectiveProvider) },
                                        enabled = AiProviderDetector.sanitizeApiKey(apiKeyDraft).length >= 8 &&
                                            connectionTestState !is ConnectionTestUiState.Testing,
                                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                                        modifier = Modifier.testTag("test_connection_button"),
                                    ) {
                                        if (connectionTestState is ConnectionTestUiState.Testing) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(15.dp),
                                                strokeWidth = 2.dp,
                                                color = Color.White,
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.action_pairing))
                                        } else {
                                            Text(stringResource(R.string.action_test_and_pair))
                                        }
                                    }
                                }

                                when (connectionTestState) {
                                    is ConnectionTestUiState.Success -> {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = EmeraldContainer,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.CheckCircle,
                                                    contentDescription = null,
                                                    tint = EmeraldSuccess,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Text(
                                                    text = connectionTestState.message,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = SlateInk,
                                                )
                                            }
                                        }
                                    }
                                    is ConnectionTestUiState.Error -> {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = ErrorContainerLight,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.ErrorOutline,
                                                    contentDescription = null,
                                                    tint = TargetRed,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Text(
                                                    text = connectionTestState.message,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = ErrorOnContainer,
                                                )
                                            }
                                        }
                                    }
                                    else -> Unit
                                }
                            }
                        }

                        // Paired Providers Radio List (100% standalone, no Firebase)
                        if (settings.pairedProviders.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = StudioSurfaceVariant,
                                border = BorderStroke(1.dp, StudioBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AutoAwesome,
                                        contentDescription = null,
                                        tint = CobaltPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "No AI paired yet. Paste any Gemini, OpenAI, Claude, Groq, OpenRouter, or xAI key above and tap Test & Pair.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SlateInkMuted,
                                    )
                                }
                            }
                        }

                        settings.pairedProviders.forEach { paired ->
                            val isActive = settings.activeProviderId == paired.id
                            val isScanning = scanningProviderId == paired.id
                            val modelsForKey = remember(paired.availableModels, paired.fastModelId, paired.accuracyModelId, paired.provider) {
                                paired.effectiveAllModels()
                            }
                            val selectedPool = remember(paired.selectedModels, paired.selectedModelId) {
                                paired.effectiveSelectedModels()
                            }
                            val hasFreeModels = remember(modelsForKey, paired.provider) {
                                modelsForKey.any { com.example.model.FreeModelCatalog.isFreeModel(paired.provider, it) }
                            }
                            Surface(
                                onClick = { onSelectActiveProvider(paired.id) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (isActive) CobaltContainer.copy(alpha = 0.55f) else StudioSurfaceVariant,
                                border = BorderStroke(
                                    width = if (isActive) 1.5.dp else 1.dp,
                                    color = if (isActive) CobaltPrimary else StudioBorder,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("provider_card_${paired.id}"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = isActive,
                                            onClick = { onSelectActiveProvider(paired.id) },
                                            colors = RadioButtonDefaults.colors(selectedColor = CobaltPrimary),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = paired.displayLabel(settings.pairedProviders),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = SlateInk,
                                                )
                                                if (paired.lastLatencyMs > 0L) {
                                                    Surface(
                                                        shape = RoundedCornerShape(8.dp),
                                                        color = EmeraldContainer,
                                                    ) {
                                                        Text(
                                                            text = "${paired.lastLatencyMs}ms",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                            color = EmeraldSuccess,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                        )
                                                    }
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = StudioSurface,
                                                ) {
                                                    Text(
                                                        text = if (selectedPool.isEmpty()) {
                                                            "Auto (${modelsForKey.size})"
                                                        } else {
                                                            "${selectedPool.size} selected"
                                                        },
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (selectedPool.isNotEmpty()) CobaltPrimary else SlateInkMuted,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                    )
                                                }
                                            }
                                            val modeDesc = when {
                                                selectedPool.isEmpty() -> "Auto (${com.example.model.FreeModelCatalog.friendlyModelName(paired.effectiveFastModel())})"
                                                selectedPool.size == 1 -> "Pinned: ${com.example.model.FreeModelCatalog.friendlyModelName(selectedPool.first())}"
                                                else -> "Multi-pool (${selectedPool.size} models)"
                                            }
                                            Text(
                                                text = "$modeDesc · ${paired.maskedKey()}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SlateInkMuted,
                                            )
                                        }
                                        IconButton(
                                            onClick = { onScanModelsForProvider(paired.id) },
                                            enabled = scanningProviderId == null,
                                            modifier = Modifier
                                                .size(38.dp)
                                                .testTag("scan_models_${paired.id}"),
                                        ) {
                                            if (isScanning) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp,
                                                    color = CobaltPrimary,
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Filled.Refresh,
                                                    contentDescription = stringResource(R.string.cd_scan_models),
                                                    tint = CobaltPrimary,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { onRemovePairedProvider(paired.id) },
                                            modifier = Modifier.size(38.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DeleteOutline,
                                                contentDescription = "Remove paired AI",
                                                tint = TargetRed,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }

                                    // Multi-Select Model Chips (Auto | All Free | Individual Models)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp)
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        FilterChip(
                                            selected = selectedPool.isEmpty(),
                                            onClick = { onSelectModelForProvider(paired.id, "") },
                                            label = {
                                                Text(
                                                    text = "Auto (All)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = CobaltPrimary,
                                                selectedLabelColor = Color.White,
                                            ),
                                            modifier = Modifier.testTag("model_chip_auto_${paired.id}"),
                                        )
                                        if (hasFreeModels) {
                                            val allFreeIds = modelsForKey.filter {
                                                com.example.model.FreeModelCatalog.isFreeModel(paired.provider, it)
                                            }
                                            val isAllFreeActive = selectedPool.isNotEmpty() &&
                                                selectedPool.size == allFreeIds.size &&
                                                selectedPool.containsAll(allFreeIds)
                                            FilterChip(
                                                selected = isAllFreeActive,
                                                onClick = { onSelectAllFreeForProvider(paired.id) },
                                                label = {
                                                    Text(
                                                        text = "All Free (${allFreeIds.size})",
                                                        style = MaterialTheme.typography.labelSmall,
                                                    )
                                                },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = EmeraldSuccess,
                                                    selectedLabelColor = Color.White,
                                                ),
                                                modifier = Modifier.testTag("model_chip_all_free_${paired.id}"),
                                            )
                                        }
                                        modelsForKey.forEach { modelId ->
                                            val isModelSelected = modelId in selectedPool
                                            val isFree = com.example.model.FreeModelCatalog.isFreeModel(paired.provider, modelId)
                                            FilterChip(
                                                selected = isModelSelected,
                                                onClick = { onSelectModelForProvider(paired.id, modelId) },
                                                label = {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        Text(
                                                            text = com.example.model.FreeModelCatalog.friendlyModelName(modelId),
                                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                        )
                                                        if (isFree) {
                                                            Text(
                                                                text = "FREE",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = if (isModelSelected) Color.White.copy(alpha = 0.9f) else EmeraldSuccess,
                                                            )
                                                        }
                                                    }
                                                },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = CobaltPrimary,
                                                    selectedLabelColor = Color.White,
                                                ),
                                                modifier = Modifier.testTag("model_chip_${paired.id}_$modelId"),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Multi-AI Auto-Failover Switch
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_failover_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SlateInk,
                                )
                                Text(
                                    text = stringResource(R.string.settings_failover_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateInkMuted,
                                )
                            }
                            Switch(
                                checked = autoFailover,
                                onCheckedChange = { autoFailover = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = CobaltPrimary,
                                ),
                            )
                        }
                    }

                    HorizontalDivider(color = StudioBorder)

                    // 2. Speed & Real-Time Solving Performance
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Filled.Bolt, contentDescription = null, tint = CobaltPrimary, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.settings_speed_section),
                                style = MaterialTheme.typography.titleSmall,
                                color = SlateInk,
                            )
                        }

                        // Turbo Latency Mode Toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_turbo_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SlateInk,
                                )
                                Text(
                                    text = stringResource(R.string.settings_turbo_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateInkMuted,
                                )
                            }
                            Switch(
                                checked = turboMode,
                                onCheckedChange = { turboMode = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = CobaltPrimary,
                                ),
                                modifier = Modifier.testTag("turbo_mode_switch"),
                            )
                        }

                        // Auto-Solve on = Toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_autosolve_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SlateInk,
                                )
                                Text(
                                    text = stringResource(R.string.settings_autosolve_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateInkMuted,
                                )
                            }
                            Switch(
                                checked = autoSolve,
                                onCheckedChange = { autoSolve = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = CobaltPrimary,
                                ),
                                modifier = Modifier.testTag("auto_solve_switch"),
                            )
                        }

                        // Debounce Slider (200ms - 1800ms)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_debounce_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SlateInk,
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = StudioSurfaceVariant,
                                ) {
                                    Text(
                                        text = "$debounceMs ms",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = CobaltPrimary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            Slider(
                                value = debounceMs.toFloat(),
                                onValueChange = { raw ->
                                    debounceMs = ((raw / 50f).roundToLong() * 50L).coerceIn(200L, 1800L)
                                },
                                valueRange = 200f..1800f,
                                colors = SliderDefaults.colors(
                                    thumbColor = CobaltPrimary,
                                    activeTrackColor = CobaltPrimary,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("debounce_slider"),
                            )
                        }
                    }

                    HorizontalDivider(color = StudioBorder)

                    // 3. Calligraphy & Personal Handwriting Shortcut + Math Font Toggle
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onOpenFontStudio()
                            },
                            border = BorderStroke(1.dp, CobaltPrimary),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_calligraphy),
                                contentDescription = null,
                                tint = CobaltPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_open_font_studio),
                                color = CobaltPrimary,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.calligraphy_use_for_math),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SlateInk,
                                )
                                Text(
                                    text = "Render solved math answers in your handwriting or calligraphy font",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateInkMuted,
                                )
                            }
                            Switch(
                                checked = useFontForMath,
                                onCheckedChange = { useFontForMath = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = CobaltPrimary,
                                ),
                                modifier = Modifier.testTag("settings_math_font_switch"),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_stylus_only_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SlateInk,
                                )
                                Text(
                                    text = stringResource(R.string.settings_stylus_only_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateInkMuted,
                                )
                            }
                            Switch(
                                checked = stylusOnly,
                                onCheckedChange = { stylusOnly = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = CobaltPrimary,
                                ),
                                modifier = Modifier.testTag("settings_stylus_only_switch"),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_snap_shapes_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SlateInk,
                                )
                                Text(
                                    text = stringResource(R.string.settings_snap_shapes_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateInkMuted,
                                )
                            }
                            Switch(
                                checked = holdToSnap,
                                onCheckedChange = { holdToSnap = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = CobaltPrimary,
                                ),
                                modifier = Modifier.testTag("settings_snap_shapes_switch"),
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.settings_paper_section),
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateInk,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PaperStyle.entries.forEach { style ->
                                FilterChip(
                                    selected = paperStyle == style,
                                    onClick = { paperStyle = style },
                                    label = { Text(style.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CobaltContainer,
                                        selectedLabelColor = CobaltOnContainer,
                                    ),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Footer Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_app_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.labelMedium,
                        color = SlateInkMuted,
                        modifier = Modifier.testTag("settings_version_label"),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                onResetConnectionTest()
                                onDismiss()
                            },
                        ) {
                            Text(stringResource(R.string.action_cancel))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                onSaveSettings(
                                    settings.copy(
                                        autoSolveEnabled = autoSolve,
                                        turboLatencyMode = turboMode,
                                        autoFailoverEnabled = autoFailover,
                                        useCalligraphyFontForMath = useFontForMath,
                                        stylusOnlyMode = stylusOnly,
                                        holdToSnapShapes = holdToSnap,
                                        debounceMs = debounceMs,
                                        defaultPaperStyle = paperStyle,
                                    ),
                                )
                                onSelectPaperStyle(paperStyle)
                                onResetConnectionTest()
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                            modifier = Modifier.testTag("settings_save_button"),
                        ) {
                            Text(stringResource(R.string.action_save))
                        }
                    }
                }
            }
        }
    }
}
