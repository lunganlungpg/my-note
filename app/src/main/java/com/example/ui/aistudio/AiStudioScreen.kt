package com.example.ui.aistudio

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ai.StudioModelTarget
import com.example.model.CustomHandwritingFont
import com.example.model.NotePageData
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
import com.example.ui.viewmodel.AiStudioTab
import com.example.ui.viewmodel.AiStudioViewModel
import com.example.ui.viewmodel.StudioModelPoolMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiStudioScreen(
    viewModel: AiStudioViewModel,
    currentNotePage: NotePageData?,
    customFonts: List<CustomHandwritingFont>,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val availableTargets = remember(settings) {
        viewModel.buildAllAvailableTargets(settings)
    }
    val activeQueue = remember(settings, uiState.modelPoolMode, uiState.selectedTargetIds) {
        viewModel.resolveActiveExecutionQueue(settings, uiState)
    }
    val freeTargets = remember(availableTargets) {
        availableTargets.filter { it.isFreeTier }
    }
    val hasAnyPairedKey = availableTargets.isNotEmpty()
    val pairedKeyCount = remember(settings) {
        val explicit = settings.pairedProviders.count { it.apiKey.isNotBlank() }
        if (explicit > 0) explicit else if (settings.customApiKey.trim().startsWith("AIza")) 1 else 0
    }
    val distinctProviderCount = remember(availableTargets) {
        availableTargets.map { it.providerBadge }.distinct().size
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    BackHandler(onBack = onBack)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = StudioPaper,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding(),
            )
        },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StudioSurface,
                    titleContentColor = SlateInk,
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("ai_studio_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back_to_canvas),
                            tint = SlateInk,
                        )
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_livemaths_logo_v6_1796740900823),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.title_ai_studio),
                                style = MaterialTheme.typography.titleMedium,
                                color = SlateInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (hasAnyPairedKey) {
                                    "$pairedKeyCount key(s) · ${freeTargets.size} free models · auto-failover"
                                } else {
                                    "Pair any Gemini, Groq, OpenRouter, or AI key in Settings"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (hasAnyPairedKey) EmeraldSuccess else SlateInkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("ai_studio_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.cd_settings),
                            tint = SlateInk,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(StudioPaper, Color(0xFFF2F6FD)),
                    ),
                )
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 880.dp),
            ) {
                // Missing key prompt banner
                if (!hasAnyPairedKey) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = CobaltContainer,
                        border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.28f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = null,
                                tint = CobaltPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Pair any free or paid API key (Gemini, Groq, OpenRouter, OpenAI, Claude, or Grok) in Settings to unlock Chat, Image Studio, and Deep Research.",
                                style = MaterialTheme.typography.bodySmall,
                                color = CobaltOnContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onOpenSettings,
                                modifier = Modifier.testTag("ai_studio_pair_key_button"),
                            ) {
                                Text("Pair Key", color = CobaltPrimary)
                            }
                        }
                    }
                }

                // Material 3 Segmented Tab Bar: Chat | Image Studio | Deep Research
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("ai_studio_tab_bar"),
                ) {
                    AiStudioTab.entries.forEachIndexed { index, tab ->
                        val icon = when (tab) {
                            AiStudioTab.CHAT -> Icons.Outlined.Forum
                            AiStudioTab.IMAGE -> Icons.Outlined.AutoFixHigh
                            AiStudioTab.RESEARCH -> Icons.Outlined.TravelExplore
                        }
                        SegmentedButton(
                            selected = uiState.activeTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = AiStudioTab.entries.size,
                            ),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = CobaltContainer,
                                activeContentColor = CobaltOnContainer,
                                inactiveContainerColor = StudioSurface,
                                inactiveContentColor = SlateInkMuted,
                                activeBorderColor = CobaltPrimary.copy(alpha = 0.45f),
                                inactiveBorderColor = StudioBorder,
                            ),
                            icon = {},
                            modifier = Modifier.testTag("ai_studio_tab_${tab.name.lowercase()}"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Shared Collapsible Multi-Model & All Free Models Pool Selector
                if (hasAnyPairedKey) {
                    MultiModelPoolBar(
                        mode = uiState.modelPoolMode,
                        selectedTargetIds = uiState.selectedTargetIds,
                        availableTargets = availableTargets,
                        freeCount = freeTargets.size,
                        activeQueueSize = activeQueue.size,
                        showProviderPrefix = distinctProviderCount > 1,
                        expanded = uiState.isModelPickerExpanded,
                        onToggleExpanded = viewModel::toggleModelPickerExpanded,
                        onSelectAutoAll = viewModel::selectAutoAllModels,
                        onSelectAllFree = viewModel::selectAllFreeModels,
                        onToggleTarget = viewModel::toggleStudioModelTarget,
                        onOpenSettings = onOpenSettings,
                    )
                }

                // Active Studio Tab Body
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    when (uiState.activeTab) {
                        AiStudioTab.CHAT -> GeminiChatTab(
                            uiState = uiState,
                            activeQueue = activeQueue,
                            onSelectRole = viewModel::selectChatRole,
                            onAttachCurrentPage = {
                                viewModel.attachNotePageToChat(
                                    page = currentNotePage,
                                    customFonts = customFonts,
                                    useCalligraphyForMath = settings.useCalligraphyFontForMath,
                                    activeCalligraphyFontId = settings.activeCalligraphyFontId,
                                )
                            },
                            onClearAttachment = viewModel::clearChatAttachment,
                            onSendMessage = viewModel::sendChatMessage,
                            onRetryLastMessage = viewModel::retryLastChatMessage,
                            onClearChat = viewModel::clearChatConversation,
                            onCopyMessage = { viewModel.showMessage("Copied response") },
                            onOpenSettings = onOpenSettings,
                        )

                        AiStudioTab.IMAGE -> ImageStudioTab(
                            uiState = uiState,
                            onSelectEngine = viewModel::selectImageEngine,
                            onPickPhotoUri = viewModel::loadImageSourceFromUri,
                            onUseCurrentNotePage = {
                                viewModel.useNotePageAsImageSource(
                                    page = currentNotePage,
                                    customFonts = customFonts,
                                    useCalligraphyForMath = settings.useCalligraphyFontForMath,
                                    activeCalligraphyFontId = settings.activeCalligraphyFontId,
                                )
                            },
                            onClearSourceImage = viewModel::clearImageSource,
                            onGenerateOrEdit = viewModel::generateOrEditImage,
                            onSelectHistoryItem = viewModel::selectGeneratedImage,
                            onEditSelectedResult = viewModel::useSelectedResultAsEditSource,
                            onSavePngToUri = viewModel::saveSelectedImageToUri,
                            onCreateShareUri = viewModel::createShareUriForSelectedImage,
                            onShowMessage = viewModel::showMessage,
                        )

                        AiStudioTab.RESEARCH -> DeepResearchTab(
                            uiState = uiState,
                            onSelectEngine = viewModel::selectResearchEngine,
                            onStartResearch = viewModel::startDeepResearch,
                            onCancelResearch = { viewModel.cancelDeepResearch(silent = false) },
                            onCopyReport = { viewModel.showMessage("Copied research report") },
                            onOpenSettings = onOpenSettings,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiModelPoolBar(
    mode: StudioModelPoolMode,
    selectedTargetIds: Set<String>,
    availableTargets: List<StudioModelTarget>,
    freeCount: Int,
    activeQueueSize: Int,
    showProviderPrefix: Boolean,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectAutoAll: () -> Unit,
    onSelectAllFree: () -> Unit,
    onToggleTarget: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val summaryLabel = when (mode) {
        StudioModelPoolMode.AUTO_ALL -> "Auto Pool · $activeQueueSize models"
        StudioModelPoolMode.ALL_FREE -> "All Free Models · $freeCount active"
        StudioModelPoolMode.CUSTOM_MULTI -> {
            val count = availableTargets.count { it.uniqueId in selectedTargetIds }
            "Multi-Select · $count chosen"
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = StudioSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (mode == StudioModelPoolMode.ALL_FREE) {
                EmeraldSuccess.copy(alpha = 0.38f)
            } else {
                CobaltPrimary.copy(alpha = 0.25f)
            },
        ),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .padding(bottom = 8.dp)
            .testTag("studio_multi_model_bar"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Bolt,
                        contentDescription = null,
                        tint = if (mode == StudioModelPoolMode.ALL_FREE) EmeraldSuccess else CobaltPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = summaryLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = SlateInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = EmeraldContainer,
                    ) {
                        Text(
                            text = "Failover ON",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldSuccess,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse model picker" else "Expand model picker",
                    tint = SlateInkMuted,
                    modifier = Modifier.size(20.dp),
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = mode == StudioModelPoolMode.ALL_FREE,
                            onClick = onSelectAllFree,
                            leadingIcon = if (mode == StudioModelPoolMode.ALL_FREE) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            label = {
                                Text(
                                    text = "All Free ($freeCount)",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldSuccess,
                                selectedLabelColor = Color.White,
                                selectedLeadingIconColor = Color.White,
                            ),
                            modifier = Modifier.testTag("studio_preset_all_free"),
                        )

                        FilterChip(
                            selected = mode == StudioModelPoolMode.AUTO_ALL,
                            onClick = onSelectAutoAll,
                            leadingIcon = if (mode == StudioModelPoolMode.AUTO_ALL) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            label = {
                                Text(
                                    text = "Auto All (${availableTargets.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CobaltPrimary,
                                selectedLabelColor = Color.White,
                                selectedLeadingIconColor = Color.White,
                            ),
                            modifier = Modifier.testTag("studio_preset_auto_all"),
                        )

                        availableTargets.forEach { target ->
                            val isSelected = when (mode) {
                                StudioModelPoolMode.CUSTOM_MULTI -> target.uniqueId in selectedTargetIds
                                StudioModelPoolMode.ALL_FREE -> target.isFreeTier
                                StudioModelPoolMode.AUTO_ALL -> false
                            }
                            val label = if (showProviderPrefix) {
                                "${target.providerBadge} · ${target.displayName}"
                            } else {
                                target.displayName
                            }
                            FilterChip(
                                selected = isSelected,
                                onClick = { onToggleTarget(target.uniqueId) },
                                leadingIcon = if (isSelected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                                label = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        )
                                        if (target.isFreeTier) {
                                            Text(
                                                text = "FREE",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isSelected) Color.White.copy(alpha = 0.9f) else EmeraldSuccess,
                                            )
                                        }
                                    }
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CobaltPrimary,
                                    selectedLabelColor = Color.White,
                                    selectedLeadingIconColor = Color.White,
                                ),
                                modifier = Modifier.testTag("studio_model_chip_${target.modelId}"),
                            )
                        }

                        TextButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("studio_add_more_keys_button"),
                        ) {
                            Text("+ Add Key", style = MaterialTheme.typography.labelSmall, color = CobaltPrimary)
                        }
                    }

                    Text(
                        text = "Tap multiple models to build your active rotation pool — busy or rate-limited models switch automatically.",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateInkMuted,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }
}
