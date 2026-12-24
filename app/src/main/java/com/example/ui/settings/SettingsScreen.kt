package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.model.AiProviderType
import com.example.model.FreeModelCatalog
import com.example.model.PairedAiProvider
import com.example.model.PaperStyle
import com.example.model.ThemeMode
import com.example.ui.components.BottomInsetSpacer
import com.example.ui.components.ChoiceRow
import com.example.ui.components.MenuRow
import com.example.ui.components.ScreenScaffold
import com.example.ui.components.SectionTitle
import com.example.ui.components.SwitchRow
import com.example.ui.components.pasteText
import com.example.ui.viewmodel.CanvasViewModel
import com.example.ui.viewmodel.ConnectionTestUiState

const val SOURCE_CODE_URL = "https://github.com/lunganlungpg/my-note"

@Composable
fun SettingsScreen(
    viewModel: CanvasViewModel,
    onBack: () -> Unit,
    onOpenFontStudio: () -> Unit,
    onSaveBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val update = viewModel::updateSettings
    DisposableEffect(Unit) { onDispose { viewModel.resetConnectionTestState() } }

    ScreenScaffold("Settings", "settings_screen", onBack) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).testTag("settings_list")) {
            SectionTitle("AI key", Modifier.padding(top = 0.dp))
            for (provider in settings.pairedProviders) {
                ProviderCard(
                    provider, settings.pairedProviders,
                    isActive = settings.activePairedProvider()?.id == provider.id,
                    isChecking = state.scanningProviderId == provider.id,
                    viewModel = viewModel,
                )
            }
            KeySetup(hasKey = settings.pairedProviders.isNotEmpty(), test = state.connectionTestState, onKey = { viewModel.autoPairApiKey(it) }, onReset = viewModel::resetConnectionTestState)
            if (settings.pairedProviders.isNotEmpty()) {
                SwitchRow("Free models only", settings.freeModelsOnly, { on -> update { it.copy(freeModelsOnly = on) } }, detail = "Never switch to a model that can cost money unless you picked it yourself.")
                SwitchRow("Try another model when one is busy", settings.autoFailoverEnabled, { on -> update { it.copy(autoFailoverEnabled = on) } })
                SwitchRow("Careful answers", settings.carefulAnswers, { on -> update { it.copy(carefulAnswers = on) } }, detail = "Uses the stronger model first. Slower, better for long problems.")
            }

            SectionTitle("Writing")
            SwitchRow("Solve when I write =", settings.autoSolveEnabled, { on -> update { it.copy(autoSolveEnabled = on) } }, Modifier.testTag("auto_solve_switch"), detail = "When off, use the solve button.")
            if (settings.autoSolveEnabled) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Wait", style = MaterialTheme.typography.bodyLarge)
                    Slider(settings.debounceMs / 1000f, { v -> update { it.copy(debounceMs = (v * 20).toInt() * 50L) } }, valueRange = 0.2f..2f, modifier = Modifier.weight(1f))
                    Text(String.format(java.util.Locale.getDefault(), "%.1f s", settings.debounceMs / 1000f), style = MaterialTheme.typography.labelLarge)
                }
            }
            SwitchRow("Pen writes, finger scrolls", settings.stylusOnlyMode, { on -> update { it.copy(stylusOnlyMode = on) } }, Modifier.testTag("stylus_only_switch"), detail = "Turns on by itself the first time a pen touches the screen.")
            SwitchRow("Pen pressure", settings.pressureEnabled, { on -> update { it.copy(pressureEnabled = on) } }, detail = "Press harder for a thicker line, if your pen supports it.")
            SwitchRow("Hold to straighten shapes", settings.holdToSnapShapes, { on -> update { it.copy(holdToSnapShapes = on) } }, detail = "Draw a line, circle, triangle or rectangle and keep still at the end.")
            SwitchRow("Answers in my handwriting font", settings.useCalligraphyFontForMath, { on -> update { it.copy(useCalligraphyFontForMath = on) } })
            MenuRow(Icons.Filled.TextFields, "Handwriting fonts", onOpenFontStudio, Modifier.testTag("open_font_studio"), detail = "Draw your own letters or load a font file")
            SwitchRow("Angles in degrees", settings.angleInDegrees, { on -> update { it.copy(angleInDegrees = on) } }, detail = "For sin, cos and tan. Radians when off.")

            SectionTitle("Screen")
            ChoiceRow(ThemeMode.entries, settings.themeMode, { it.label }, { mode -> update { it.copy(themeMode = mode) } }, tag = { "theme_${it.name.lowercase()}" })
            SwitchRow("Dark paper in dark mode", settings.darkPaper, { on -> update { it.copy(darkPaper = on) } }, detail = "Colours are only changed on screen. PDFs always have white paper.")
            SwitchRow("Full screen while writing", settings.hideSystemBars, { on -> update { it.copy(hideSystemBars = on) } }, detail = "Hides the clock and navigation bar. Swipe from the edge to see them.")
            SwitchRow("Move tools away from the pen", settings.fadeToolsWhileWriting, { on -> update { it.copy(fadeToolsWhileWriting = on) } }, detail = "A toolbar disappears while you write next to it.")
            SwitchRow("Tools on the right in landscape", settings.toolbarOnRight, { on -> update { it.copy(toolbarOnRight = on) } })
            Text("Paper for new notes", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
            ChoiceRow(PaperStyle.entries, settings.defaultPaperStyle, { it.label }, { style -> update { it.copy(defaultPaperStyle = style) } })

            SectionTitle("Backup")
            Text(
                "Notes are stored only on this device. Save a backup before you change phones or reinstall the app.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MenuRow(Icons.Filled.Download, "Save a backup", onSaveBackup, Modifier.testTag("save_backup"), detail = "All notes and fonts in one file. AI keys are not included.")
            MenuRow(Icons.Filled.FileUpload, "Restore a backup", onRestoreBackup, Modifier.testTag("restore_backup"), detail = "Adds the notes to the ones you have.")

            SectionTitle("About")
            val links = LocalUriHandler.current
            MenuRow(Icons.AutoMirrored.Filled.OpenInNew, "LiveMaths Note ${BuildConfig.VERSION_NAME}", { runCatching { links.openUri(SOURCE_CODE_URL) } }, detail = "Source code, new versions and font licences")
            BottomInsetSpacer()
        }
    }
}

/** Adding a key, step by step for someone who has never seen one. */
@Composable
private fun KeySetup(hasKey: Boolean, test: ConnectionTestUiState, onKey: (String) -> Unit, onReset: () -> Unit) {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    var typed by remember { mutableStateOf("") }
    var open by rememberSaveable(hasKey) { mutableStateOf(!hasKey) }
    var others by rememberSaveable { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    val testing = test is ConnectionTestUiState.Testing
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun connect() {
        // Without the keyboard there is room to see what happens. Android 7 keeps it open unless told twice.
        focus.clearFocus()
        keyboard?.hide()
        if (typed.isNotBlank()) onKey(typed)
    }

    if (!open) {
        ConnectionStatus(test, hint)
        TextButton({ open = true; onReset() }, Modifier.testTag("add_another_key")) { Text("Add another key") }
        return
    }
    Surface(
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("key_setup"),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!hasKey) Text("The app reads your handwriting with an AI service. Google offers one for free; you only need a key, which is like a password for the app.", style = MaterialTheme.typography.bodyLarge)
            Step(1, "Open Google AI Studio and sign in.")
            OutlinedButton({ runCatching { links.openUri(AiProviderType.GOOGLE_GEMINI.apiKeyPortalUrl) } }, Modifier.testTag("get_google_key")) { Text("Get a free key") }
            Step(2, "Tap “Create API key” and copy it.")
            Step(3, "Come back here and paste it.")
            Button(
                {
                    val text = context.pasteText()?.trim().orEmpty()
                    hint = null
                    if (text.length < 16 || text.any { it.isWhitespace() }) hint = "What you copied doesn't look like a key. Copy the key again, then tap Paste." else onKey(text)
                },
                enabled = !testing, modifier = Modifier.testTag("paste_key"),
            ) {
                Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Paste my key")
            }
            ConnectionStatus(test, hint)
            OutlinedTextField(
                typed, { typed = it; hint = null }, label = { Text("Or type a key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { connect() }),
                trailingIcon = { if (typed.isNotBlank()) TextButton(::connect, enabled = !testing, modifier = Modifier.testTag("connect_key")) { Text("Connect") } },
                modifier = Modifier.fillMaxWidth().testTag("api_key_field"),
            )
            Text(
                "Your key is encrypted on this device and sent only to the service it belongs to. Handwriting you solve is sent to that service as a picture.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton({ others = !others }) { Text(if (others) "Hide other services" else "Use another service") }
            if (others) {
                for (type in AiProviderType.entries.filter { it != AiProviderType.GOOGLE_GEMINI }) {
                    MenuRow(Icons.AutoMirrored.Filled.OpenInNew, type.displayName, { runCatching { links.openUri(type.apiKeyPortalUrl) } }, detail = type.summary)
                }
            }
        }
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("$number.", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ConnectionStatus(test: ConnectionTestUiState, hint: String?) {
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when {
        hint != null -> StatusLine(hint, error = true, live)
        test is ConnectionTestUiState.Testing -> Row(live, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("Trying your key…", style = MaterialTheme.typography.bodyLarge)
        }
        test is ConnectionTestUiState.Error -> StatusLine(test.message, error = true, live.testTag("key_error"))
        test is ConnectionTestUiState.Success -> StatusLine(test.message, error = false, live.testTag("key_success"))
    }
}

@Composable
private fun StatusLine(text: String, error: Boolean, modifier: Modifier) {
    val color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
    Row(modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(if (error) Icons.Filled.ErrorOutline else Icons.Filled.CheckCircle, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

@Composable
private fun ProviderCard(provider: PairedAiProvider, all: List<PairedAiProvider>, isActive: Boolean, isChecking: Boolean, viewModel: CanvasViewModel) {
    var showModels by rememberSaveable(provider.id) { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val chosen = provider.effectiveSelectedModels()
    Surface(
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (isActive) 1.5.dp else 1.dp, if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).testTag("provider_card_${provider.provider.name.lowercase()}"),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(provider.displayLabel(all), style = MaterialTheme.typography.titleMedium)
                    Text(provider.maskedKey(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (isActive) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(" In use", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                } else {
                    TextButton({ viewModel.selectActiveProvider(provider.id) }) { Text("Use this one") }
                }
            }
            val names = chosen.ifEmpty { listOf(provider.fastModelId) }.joinToString { FreeModelCatalog.friendlyModelName(it) }
            Text(if (chosen.isEmpty()) "Model: automatic ($names)" else "Model: $names", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
            FlowRow {
                TextButton({ showModels = !showModels }) { Text(if (showModels) "Hide models" else "Choose models") }
                TextButton({ viewModel.scanModelsForProvider(provider.id) }, enabled = !isChecking) { Text(if (isChecking) "Checking…" else "Check again") }
                TextButton({ removing = true }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            }
            if (showModels) {
                SwitchRow("Automatic", chosen.isEmpty(), { if (it) viewModel.chooseModelsAutomatically(provider.id) else viewModel.toggleModel(provider.id, provider.fastModelId) }, detail = "The app picks the quickest model that can read handwriting.")
                for (model in provider.effectiveAllModels()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(model in chosen, { viewModel.toggleModel(provider.id, model) })
                        Column {
                            Text(FreeModelCatalog.friendlyModelName(model), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                if (FreeModelCatalog.isFreeModel(provider.provider, model)) "Free tier" else "May cost money",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text("Remove this key?") },
            text = { Text("The app forgets the key. It still exists in your ${provider.provider.displayName} account, where you can delete it.") },
            confirmButton = { TextButton({ removing = false; viewModel.removePairedProvider(provider.id) }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ removing = false }) { Text("Keep") } },
        )
    }
}
