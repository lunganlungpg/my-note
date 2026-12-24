package com.example.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.FreeModelCatalog
import com.example.model.PairedAiProvider
import com.example.model.ThemeMode
import com.example.ui.components.AppButton
import com.example.ui.components.AppField
import com.example.ui.components.AppIcons
import com.example.ui.components.AppSlider
import com.example.ui.components.BottomInsetSpacer
import com.example.ui.components.ButtonLook
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.Group
import com.example.ui.components.MenuRow
import com.example.ui.components.MessageBar
import com.example.ui.components.PaperChoice
import com.example.ui.components.SCREEN_EDGE
import com.example.ui.components.ScreenScaffold
import com.example.ui.components.SectionTitle
import com.example.ui.components.Segmented
import com.example.ui.components.SwitchRow
import com.example.ui.components.currentLocale
import com.example.ui.components.pasteText
import com.example.ui.components.rememberCloseKeyboard
import com.example.ui.theme.Handwritten
import com.example.ui.viewmodel.CanvasUiState
import com.example.ui.viewmodel.CanvasViewModel
import com.example.ui.viewmodel.ConnectionTestUiState
import kotlinx.coroutines.delay

const val SOURCE_CODE_URL = "https://github.com/lunganlungpg/my-note"

/** @param onBack null when Settings was opened from the bar of places. */
@Composable
fun SettingsScreen(
    viewModel: CanvasViewModel,
    onBack: (() -> Unit)?,
    onOpenFontStudio: () -> Unit,
    onSaveBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val update = viewModel::updateSettings
    DisposableEffect(Unit) { onDispose { viewModel.resetConnectionTestState() } }

    Box(Modifier.fillMaxSize()) {
        ScreenScaffold("Settings", "settings_screen", onBack) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = SCREEN_EDGE).testTag("settings_list")) {
                AiKey(settings, state, viewModel, Modifier.padding(top = 6.dp))

                SectionTitle("Answers")
                Group {
                    row {
                        Column {
                            SwitchRow(
                                "Answer when I write =", settings.autoSolveEnabled, { on -> update { it.copy(autoSolveEnabled = on) } }, Modifier.testTag("auto_solve_switch"),
                                detail = if (settings.autoSolveEnabled) null else "Tap the blue = button to get answers", icon = AppIcons.Equals,
                            )
                            if (settings.autoSolveEnabled) WaitBeforeAnswering(settings.debounceMs) { ms -> update { it.copy(debounceMs = ms) } }
                        }
                    }
                    row { SwitchRow("Careful answers", settings.carefulAnswers, { on -> update { it.copy(carefulAnswers = on) } }, detail = "Slower, better for long problems", icon = AppIcons.Careful) }
                    row { SwitchRow("Angles in degrees", settings.angleInDegrees, { on -> update { it.copy(angleInDegrees = on) } }, detail = "Radians when off", icon = AppIcons.Angle) }
                }

                SectionTitle("Writing")
                Group {
                    row {
                        SwitchRow(
                            "Pen writes, finger scrolls", settings.stylusOnlyMode, { on -> update { it.copy(stylusOnlyMode = on) } }, Modifier.testTag("stylus_only_switch"),
                            detail = "Turns on by itself when you first use a pen", icon = AppIcons.Finger,
                        )
                    }
                    row { SwitchRow("Pen pressure", settings.pressureEnabled, { on -> update { it.copy(pressureEnabled = on) } }, detail = "Press harder for a thicker line", icon = AppIcons.Pressure) }
                    row { SwitchRow("Hold to straighten shapes", settings.holdToSnapShapes, { on -> update { it.copy(holdToSnapShapes = on) } }, detail = "Keep still at the end of a line, circle or box", icon = AppIcons.Shapes) }
                    row { MenuRow(AppIcons.Fonts, "Handwriting fonts", onOpenFontStudio, Modifier.testTag("open_font_studio"), detail = "Draw your own letters or load a font", leadsOn = true) }
                    row { SwitchRow("Answers in my font", settings.useCalligraphyFontForMath, { on -> update { it.copy(useCalligraphyFontForMath = on) } }, icon = AppIcons.Pen) }
                }

                SectionTitle("Paper")
                Group {
                    row {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Text("For new notes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 11.dp))
                            PaperChoice(settings.defaultPaperStyle, { style -> update { it.copy(defaultPaperStyle = style) } })
                        }
                    }
                    row { SwitchRow("Dark paper in dark mode", settings.darkPaper, { on -> update { it.copy(darkPaper = on) } }, detail = "PDFs always have white paper", icon = AppIcons.Moon) }
                }

                SectionTitle("Screen")
                Group {
                    row {
                        Segmented(
                            ThemeMode.entries, settings.themeMode, { it.label }, { mode -> update { it.copy(themeMode = mode) } },
                            Modifier.fillMaxWidth().padding(14.dp), tag = { "theme_${it.name.lowercase()}" },
                        )
                    }
                    row { SwitchRow("Full screen while writing", settings.hideSystemBars, { on -> update { it.copy(hideSystemBars = on) } }, detail = "Swipe from the edge to see the clock", icon = AppIcons.FullScreen) }
                    row { SwitchRow("Tools make room for the pen", settings.fadeToolsWhileWriting, { on -> update { it.copy(fadeToolsWhileWriting = on) } }, detail = "They fade while you write next to them", icon = AppIcons.Aside) }
                    row { SwitchRow("Tools on the right in landscape", settings.toolbarOnRight, { on -> update { it.copy(toolbarOnRight = on) } }, icon = AppIcons.Side) }
                }

                SectionTitle("Your notes")
                Group {
                    row { MenuRow(AppIcons.Save, "Save a backup", onSaveBackup, Modifier.testTag("save_backup"), detail = "Every note and font in one file, without AI keys", leadsOn = true) }
                    row { MenuRow(AppIcons.Load, "Restore a backup", onRestoreBackup, Modifier.testTag("restore_backup"), detail = "Adds its notes to the ones you have", leadsOn = true) }
                }
                Remark("Notes are stored only on this device. Save a backup before you change phones or remove the app.")

                SectionTitle("About")
                val links = LocalUriHandler.current
                Group {
                    row { MenuRow(AppIcons.OpenLink, "LiveMaths Note ${BuildConfig.VERSION_NAME}", { runCatching { links.openUri(SOURCE_CODE_URL) } }, detail = "New versions, source code and licences") }
                }
                BottomInsetSpacer()
                Box(Modifier.size(20.dp))
            }
        }
        Messages(state, viewModel, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp))
    }
}

@Composable
private fun Remark(text: String, modifier: Modifier = Modifier) = Text(
    text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = modifier.padding(start = 6.dp, end = 6.dp, top = 9.dp),
)

@Composable
private fun WaitBeforeAnswering(waitMs: Long, onChange: (Long) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 6.dp),
    ) {
        Text("after", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppSlider(waitMs / 1000f, { onChange((it * 20).toInt() * 50L) }, 0.2f..2f, "Wait before answering", Modifier.weight(1f))
        Text(
            String.format(currentLocale(), "%.1f s", waitMs / 1000f), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(min = 34.dp),
        )
    }
}

/** What the app has to say about models and keys, which would otherwise wait on the page. */
@Composable
private fun Messages(state: CanvasUiState, viewModel: CanvasViewModel, modifier: Modifier) {
    val message = state.message?.takeIf { it.action == null }
    if (message != null) {
        LaunchedEffect(message.id) {
            delay(4000)
            viewModel.dismissMessage(message.id)
        }
    }
    AnimatedVisibility(message != null, modifier, enter = fadeIn(), exit = fadeOut()) {
        if (message != null) MessageBar(message.text, null, onAction = {})
    }
}

@Composable
private fun AiKey(settings: AppSettings, state: CanvasUiState, viewModel: CanvasViewModel, modifier: Modifier) {
    val update = viewModel::updateSettings
    val keys = settings.pairedProviders
    Column(modifier) {
        if (keys.isNotEmpty()) {
            Group {
                for (provider in keys) row {
                    ProviderRow(
                        provider, keys, isActive = settings.activePairedProvider()?.id == provider.id,
                        isChecking = state.scanningProviderId == provider.id, viewModel = viewModel,
                    )
                }
                row { SwitchRow("Free models only", settings.freeModelsOnly, { on -> update { it.copy(freeModelsOnly = on) } }, detail = "Never uses one that can cost money unless you pick it", icon = AppIcons.Free) }
                row { SwitchRow("Switch when one is busy", settings.autoFailoverEnabled, { on -> update { it.copy(autoFailoverEnabled = on) } }, detail = "Another model answers instead", icon = AppIcons.Swap) }
            }
        }
        KeySetup(hasKey = keys.isNotEmpty(), test = state.connectionTestState, onKey = { viewModel.autoPairApiKey(it) }, onReset = viewModel::resetConnectionTestState)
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
    val closeKeyboard = rememberCloseKeyboard()
    fun connect() {
        // Without the keyboard there is room to see what happens
        closeKeyboard()
        if (typed.isNotBlank()) onKey(typed)
    }

    if (!open) {
        ConnectionStatus(test, hint, Modifier.padding(start = 6.dp, top = 10.dp))
        AppButton("Add another key", { open = true; onReset() }, Modifier.padding(top = 10.dp).testTag("add_another_key"), ButtonLook.PAPER, AppIcons.Plus, small = true)
        return
    }
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().padding(top = if (hasKey) 12.dp else 0.dp).testTag("key_setup")) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!hasKey) {
                Text("One thing to set up", fontFamily = Handwritten, style = MaterialTheme.typography.headlineLarge)
                Text(
                    "An AI service reads your handwriting and writes the answers. Google offers one for free. You only need a key, which is like a password for the app.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            } else {
                Text("Another key", style = MaterialTheme.typography.titleLarge)
            }
            Step(1, "Open Google AI Studio and sign in.") {
                AppButton("Get a free key", { runCatching { links.openUri(AiProviderType.GOOGLE_GEMINI.apiKeyPortalUrl) } }, Modifier.testTag("get_google_key"), icon = AppIcons.OpenLink)
            }
            Step(2, "Tap “Create API key” and copy it.")
            Step(3, "Come back here and paste it.") {
                AppButton(
                    "Paste my key",
                    {
                        val text = context.pasteText()?.trim().orEmpty()
                        hint = null
                        if (text.length < 16 || text.any { it.isWhitespace() }) hint = "What you copied doesn't look like a key. Copy the key again, then tap Paste." else onKey(text)
                    },
                    Modifier.testTag("paste_key"), ButtonLook.MAIN, AppIcons.Paste, enabled = !testing,
                )
            }
            ConnectionStatus(test, hint)
            AppField(
                typed, { typed = it; hint = null }, Modifier.fillMaxWidth().testTag("api_key_field"), hint = "Or type the key",
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { connect() }),
                trailing = if (typed.isBlank()) null else {
                    { AppButton("Connect", ::connect, Modifier.padding(end = 7.dp).testTag("connect_key"), ButtonLook.MAIN, enabled = !testing, small = true) }
                },
            )
            Text(
                "The key is encrypted on this device and goes only to the service it belongs to. What you want answered is sent there as a picture.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outlineVariant)
            MenuRow(if (others) AppIcons.CaretUp else AppIcons.CaretDown, if (others) "Hide the other services" else "Use another service", { others = !others }, inset = 0.dp)
            if (others) {
                for (type in AiProviderType.entries.filter { it != AiProviderType.GOOGLE_GEMINI }) {
                    MenuRow(AppIcons.OpenLink, type.displayName, { runCatching { links.openUri(type.apiKeyPortalUrl) } }, detail = type.summary, inset = 0.dp)
                }
            }
        }
    }
}

@Composable
private fun Step(number: Int, text: String, action: (@Composable () -> Unit)? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("$number.", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.widthIn(min = 16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            action?.invoke()
        }
    }
}

@Composable
private fun ConnectionStatus(test: ConnectionTestUiState, hint: String?, modifier: Modifier = Modifier) {
    val live = modifier.semantics { liveRegion = LiveRegionMode.Polite }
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
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Icon(if (error) AppIcons.Problem else AppIcons.Done, contentDescription = null, tint = color, modifier = Modifier.padding(top = 1.dp).size(21.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

@Composable
private fun ProviderRow(provider: PairedAiProvider, all: List<PairedAiProvider>, isActive: Boolean, isChecking: Boolean, viewModel: CanvasViewModel) {
    var open by rememberSaveable(provider.id) { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val chosen = provider.effectiveSelectedModels()
    Column(Modifier.testTag("provider_card_${provider.provider.name.lowercase()}")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuRow(
                AppIcons.Key, provider.displayLabel(all), { open = !open }, Modifier.weight(1f),
                detail = when {
                    isChecking -> "Checking…"
                    chosen.isEmpty() -> "Picks the model by itself"
                    else -> chosen.joinToString { FreeModelCatalog.friendlyModelName(it) }
                },
            )
            if (isActive) {
                Icon(AppIcons.Done, contentDescription = "In use", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(end = 18.dp).size(24.dp))
            } else {
                AppButton("Use this one", { viewModel.selectActiveProvider(provider.id) }, Modifier.padding(end = 12.dp), small = true)
            }
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 56.dp, end = 16.dp, bottom = 14.dp)) {
                Text(provider.maskedKey(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ModelRow("Pick the model by itself", "The quickest one that can read handwriting", chosen.isEmpty()) { on ->
                    if (on) viewModel.chooseModelsAutomatically(provider.id) else viewModel.toggleModel(provider.id, provider.fastModelId)
                }
                for (model in provider.effectiveAllModels()) {
                    ModelRow(
                        FreeModelCatalog.friendlyModelName(model),
                        if (FreeModelCatalog.isFreeModel(provider.provider, model)) "Free" else "May cost money", model in chosen,
                    ) { viewModel.toggleModel(provider.id, model) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    AppButton(if (isChecking) "Checking…" else "Look for new models", { viewModel.scanModelsForProvider(provider.id) }, icon = AppIcons.Again, enabled = !isChecking, small = true)
                    AppButton("Remove key", { removing = true }, look = ButtonLook.DANGER, small = true)
                }
            }
        }
    }
    if (removing) {
        ConfirmDialog(
            "Remove this key?", "The app forgets the key. It still exists in your ${provider.provider.displayName} account, where you can delete it.",
            "Remove", { removing = false; viewModel.removePairedProvider(provider.id) }, { removing = false },
        )
    }
}

@Composable
private fun ModelRow(name: String, detail: String, chosen: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().toggleable(chosen, role = Role.Checkbox, onValueChange = onChange).heightIn(min = 50.dp).padding(vertical = 5.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(Modifier.size(22.dp)) { if (chosen) Icon(AppIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
    }
}
