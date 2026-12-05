package com.example.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.OpenInNew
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.R
import com.example.model.AppSettings
import com.example.model.ConnectionMode
import com.example.model.GeminiModelOption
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
    onDismiss: () -> Unit,
    onSaveSettings: (AppSettings) -> Unit,
    onSelectPaperStyle: (PaperStyle) -> Unit,
    onTestConnection: (String, GeminiModelOption) -> Unit,
    onResetConnectionTest: () -> Unit,
) {
    val context = LocalContext.current
    var mode by remember(settings) { mutableStateOf(settings.connectionMode) }
    var apiKey by remember(settings) { mutableStateOf(settings.customApiKey) }
    var showKey by remember { mutableStateOf(false) }
    var selectedModel by remember(settings) { mutableStateOf(settings.defaultModel) }
    var autoSolve by remember(settings) { mutableStateOf(settings.autoSolveEnabled) }
    var debounceMs by remember(settings) { mutableLongStateOf(settings.debounceMs) }
    var paperStyle by remember(currentPaperStyle) { mutableStateOf(currentPaperStyle) }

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
                .fillMaxWidth(0.92f)
                .padding(vertical = 24.dp)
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
                        modifier = Modifier.size(48.dp),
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
                    // 1. Gemini Connection Mode
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.settings_connection_section),
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateInk,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = mode == ConnectionMode.BUILTIN_GEMINI,
                                onClick = {
                                    mode = ConnectionMode.BUILTIN_GEMINI
                                    onResetConnectionTest()
                                },
                                label = { Text(stringResource(R.string.settings_mode_builtin)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CobaltContainer,
                                    selectedLabelColor = CobaltOnContainer,
                                    selectedLeadingIconColor = CobaltPrimary,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("mode_builtin_chip"),
                            )
                            FilterChip(
                                selected = mode == ConnectionMode.CUSTOM_API_KEY,
                                onClick = {
                                    mode = ConnectionMode.CUSTOM_API_KEY
                                    onResetConnectionTest()
                                },
                                label = { Text(stringResource(R.string.settings_mode_custom)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Key,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CobaltContainer,
                                    selectedLabelColor = CobaltOnContainer,
                                    selectedLeadingIconColor = CobaltPrimary,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("mode_custom_key_chip"),
                            )
                        }

                        if (mode == ConnectionMode.BUILTIN_GEMINI) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = StudioSurfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_builtin_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateInkMuted,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = StudioSurfaceVariant,
                                border = BorderStroke(1.dp, StudioBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_custom_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SlateInkMuted,
                                    )

                                    OutlinedTextField(
                                        value = apiKey,
                                        onValueChange = {
                                            apiKey = it
                                            onResetConnectionTest()
                                        },
                                        label = { Text(stringResource(R.string.settings_api_key_label)) },
                                        placeholder = { Text(stringResource(R.string.settings_api_key_placeholder)) },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                            fontFamily = JetBrainsMono,
                                        ),
                                        visualTransformation = if (showKey) {
                                            VisualTransformation.None
                                        } else {
                                            PasswordVisualTransformation()
                                        },
                                        trailingIcon = {
                                            IconButton(onClick = { showKey = !showKey }) {
                                                Icon(
                                                    imageVector = if (showKey) {
                                                        Icons.Filled.VisibilityOff
                                                    } else {
                                                        Icons.Filled.Visibility
                                                    },
                                                    contentDescription = "Toggle key visibility",
                                                )
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("api_key_input"),
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TextButton(
                                            onClick = {
                                                runCatching {
                                                    val intent = Intent(
                                                        Intent.ACTION_VIEW,
                                                        Uri.parse("https://aistudio.google.com/apikey"),
                                                    )
                                                    context.startActivity(intent)
                                                }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.OpenInNew,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Get API Key")
                                        }

                                        OutlinedButton(
                                            onClick = { onTestConnection(apiKey, selectedModel) },
                                            enabled = connectionTestState !is ConnectionTestUiState.Testing,
                                            modifier = Modifier.testTag("test_connection_button"),
                                        ) {
                                            if (connectionTestState is ConnectionTestUiState.Testing) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(15.dp),
                                                    strokeWidth = 2.dp,
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(stringResource(R.string.action_testing_connection))
                                            } else {
                                                Text(stringResource(R.string.action_test_connection))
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
                        }
                    }

                    // 2. Solver Model Selector
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.settings_model_section),
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateInk,
                        )
                        GeminiModelOption.entries.forEach { option ->
                            val isSelected = selectedModel == option
                            Surface(
                                onClick = { selectedModel = option },
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) CobaltContainer.copy(alpha = 0.65f) else StudioSurfaceVariant,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) CobaltPrimary else StudioBorder,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("model_option_${option.name.lowercase()}"),
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = option.displayName,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (isSelected) CobaltOnContainer else SlateInk,
                                        )
                                        Text(
                                            text = option.modelId,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SlateInkMuted,
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = if (option == GeminiModelOption.FLASH_LITE) {
                                            stringResource(R.string.settings_model_fast_desc)
                                        } else {
                                            stringResource(R.string.settings_model_pro_desc)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SlateInkMuted,
                                    )
                                }
                            }
                        }
                    }

                    // 3. Auto-Solve Toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_autosolve_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = SlateInk,
                            )
                            Text(
                                text = stringResource(R.string.settings_autosolve_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateInkMuted,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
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

                    // 4. Debounce Slider (300ms - 2000ms)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_debounce_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = SlateInk,
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = StudioSurfaceVariant,
                            ) {
                                Text(
                                    text = "$debounceMs ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CobaltPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Slider(
                            value = debounceMs.toFloat(),
                            onValueChange = { raw ->
                                debounceMs = ((raw / 50f).roundToLong() * 50L).coerceIn(300L, 2000L)
                            },
                            valueRange = 300f..2000f,
                            colors = SliderDefaults.colors(
                                thumbColor = CobaltPrimary,
                                activeTrackColor = CobaltPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("debounce_slider"),
                        )
                    }

                    // 5. Paper Background Selector
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.settings_paper_section),
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateInk,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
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
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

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
                                    AppSettings(
                                        connectionMode = mode,
                                        customApiKey = apiKey.trim(),
                                        defaultModel = selectedModel,
                                        autoSolveEnabled = autoSolve,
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
