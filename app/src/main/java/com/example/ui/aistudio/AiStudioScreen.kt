package com.example.ui.aistudio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.AiProviderType
import com.example.model.CustomHandwritingFont
import com.example.model.NotePageData
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioPaper
import com.example.ui.theme.StudioSurface
import com.example.ui.viewmodel.AiStudioTab
import com.example.ui.viewmodel.AiStudioViewModel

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

    val hasGeminiPaired = remember(settings) {
        settings.pairedProviders.any { it.provider == AiProviderType.GOOGLE_GEMINI && it.apiKey.isNotBlank() } ||
            settings.customApiKey.trim().startsWith("AIza")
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = CobaltPrimary,
                            modifier = Modifier.size(20.dp),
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
                                text = if (hasGeminiPaired) {
                                    "Gemini paired · Chat · Images · Research"
                                } else {
                                    "Pair a Gemini API key in Settings"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (hasGeminiPaired) EmeraldSuccess else SlateInkMuted,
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
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 840.dp),
            ) {
                // Missing Gemini key notice banner (direct jump to Multi-AI Settings Hub)
                if (!hasGeminiPaired) {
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
                                text = "Pair a Google Gemini API key (AIza…) in Settings to unlock Chat, Image Studio, and Deep Research.",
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
                        .padding(horizontal = 14.dp, vertical = 10.dp)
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

                // Active Studio Tab Body
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    when (uiState.activeTab) {
                        AiStudioTab.CHAT -> GeminiChatTab(
                            uiState = uiState,
                            onSelectRole = viewModel::selectChatRole,
                            onSelectModel = viewModel::selectChatModel,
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
                            onClearChat = viewModel::clearChatConversation,
                            onCopyMessage = { viewModel.showMessage("Copied response") },
                        )

                        AiStudioTab.IMAGE -> ImageStudioTab(
                            uiState = uiState,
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
