package com.example.ui.aistudio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.ChatRolePreset
import com.example.ai.GeminiChatModel
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.TargetRed
import com.example.ui.viewmodel.AiStudioUiState
import com.example.ui.viewmodel.StudioChatMessage

@Composable
fun GeminiChatTab(
    uiState: AiStudioUiState,
    onSelectRole: (ChatRolePreset) -> Unit,
    onSelectModel: (GeminiChatModel) -> Unit,
    onAttachCurrentPage: () -> Unit,
    onClearAttachment: () -> Unit,
    onSendMessage: (String) -> Unit,
    onClearChat: () -> Unit,
    onCopyMessage: () -> Unit,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var promptDraft by remember { mutableStateOf("") }

    LaunchedEffect(uiState.chatMessages.size, uiState.isSendingChat) {
        val total = uiState.chatMessages.size + if (uiState.isSendingChat) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Compact Role & Gemini Model Selector Bar
        Surface(
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Chatbot Role Presets (systemInstruction)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChatRolePreset.entries.forEach { role ->
                            FilterChip(
                                selected = uiState.selectedRole == role,
                                onClick = { onSelectRole(role) },
                                label = { Text(role.title, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CobaltContainer,
                                    selectedLabelColor = CobaltOnContainer,
                                ),
                                modifier = Modifier.testTag("chat_role_${role.name.lowercase()}"),
                            )
                        }
                    }
                    if (uiState.chatMessages.isNotEmpty()) {
                        IconButton(
                            onClick = onClearChat,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("chat_clear_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = "Clear conversation",
                                tint = SlateInkMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                // Gemini Model Picker (Carbon, Neon, Hydrogen, 3.1 Flash-Lite)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GeminiChatModel.entries.forEach { model ->
                        val selected = uiState.selectedModel == model
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectModel(model) },
                            label = {
                                Text(
                                    text = "${model.shortLabel} · ${model.purposeTag}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CobaltPrimary,
                                selectedLabelColor = Color.White,
                            ),
                            modifier = Modifier.testTag("chat_model_${model.name.lowercase()}"),
                        )
                    }
                }
            }
        }

        // Scrollable Multi-Turn Conversation Thread
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("gemini_chat_thread"),
        ) {
            if (uiState.chatMessages.isEmpty() && !uiState.isSendingChat) {
                item {
                    ChatEmptyStateCard(
                        role = uiState.selectedRole,
                        model = uiState.selectedModel,
                        onPickSuggestion = { suggestion ->
                            onSendMessage(suggestion)
                        },
                    )
                }
            }

            items(uiState.chatMessages, key = { it.id }) { message ->
                ChatMessageBubble(
                    message = message,
                    onCopy = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Gemini Response", message.text))
                        onCopyMessage()
                    },
                )
            }

            if (uiState.isSendingChat) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 4.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = CobaltPrimary,
                        )
                        Text(
                            text = "${uiState.selectedModel.modelId} is thinking…",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateInkMuted,
                        )
                    }
                }
            }

            if (!uiState.chatError.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = TargetRed.copy(alpha = 0.09f),
                        border = BorderStroke(1.dp, TargetRed.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = uiState.chatError,
                            style = MaterialTheme.typography.bodySmall,
                            color = TargetRed,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }

        // Bottom Multi-Turn Composer Bar
        Surface(
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
            shadowElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Attached Handwritten Note Page Preview Chip
                if (uiState.attachedChatBitmap != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = CobaltContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Image(
                                bitmap = uiState.attachedChatBitmap.asImageBitmap(),
                                contentDescription = "Attached note page",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                            Text(
                                text = uiState.attachedChatLabel ?: "Attached note page",
                                style = MaterialTheme.typography.labelMedium,
                                color = CobaltOnContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = onClearAttachment,
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Remove attachment",
                                    tint = CobaltOnContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = onAttachCurrentPage,
                        enabled = !uiState.isSendingChat,
                        modifier = Modifier
                            .size(46.dp)
                            .testTag("chat_attach_page_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Description,
                            contentDescription = "Attach current note page",
                            tint = CobaltPrimary,
                        )
                    }

                    OutlinedTextField(
                        value = promptDraft,
                        onValueChange = { promptDraft = it },
                        placeholder = {
                            Text(
                                text = "Ask ${uiState.selectedRole.title}…",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("gemini_chat_input"),
                    )

                    Surface(
                        onClick = {
                            val toSend = promptDraft
                            promptDraft = ""
                            onSendMessage(toSend)
                        },
                        enabled = !uiState.isSendingChat && (promptDraft.isNotBlank() || uiState.attachedChatBitmap != null),
                        shape = RoundedCornerShape(22.dp),
                        color = if (!uiState.isSendingChat && (promptDraft.isNotBlank() || uiState.attachedChatBitmap != null)) {
                            CobaltPrimary
                        } else {
                            StudioSurfaceVariant
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gemini_chat_send_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send message",
                                tint = if (!uiState.isSendingChat && (promptDraft.isNotBlank() || uiState.attachedChatBitmap != null)) {
                                    Color.White
                                } else {
                                    SlateInkMuted
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatEmptyStateCard(
    role: ChatRolePreset,
    model: GeminiChatModel,
    onPickSuggestion: (String) -> Unit,
) {
    val suggestions = listOf(
        "Explain how to find the inverse of a 3×3 matrix step by step",
        "Check my calculus derivative intuition with an example",
        "Quiz me on linear algebra eigenvalues",
    )
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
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
                Text(
                    text = "${role.title} · ${model.modelId}",
                    style = MaterialTheme.typography.titleSmall,
                    color = SlateInk,
                )
            }
            Text(
                text = role.systemInstruction,
                style = MaterialTheme.typography.bodySmall,
                color = SlateInkMuted,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                suggestions.forEach { prompt ->
                    AssistChip(
                        onClick = { onPickSuggestion(prompt) },
                        label = {
                            Text(
                                text = prompt,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(
    message: StudioChatMessage,
    onCopy: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (message.isUser) 20.dp else 6.dp,
                bottomEnd = if (message.isUser) 6.dp else 20.dp,
            ),
            color = if (message.isUser) CobaltPrimary else StudioSurface,
            border = if (message.isUser) null else BorderStroke(1.dp, StudioBorder),
            shadowElevation = if (message.isUser) 2.dp else 1.dp,
            modifier = Modifier.widthIn(max = 620.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (message.imagePreview != null) {
                    Image(
                        bitmap = message.imagePreview.asImageBitmap(),
                        contentDescription = "Attached handwritten note",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                }

                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (message.isUser) Color.White else SlateInk,
                )

                if (!message.isUser) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val meta = buildString {
                            if (!message.modelUsed.isNullOrBlank()) append(message.modelUsed)
                            if (message.latencyMs != null && message.latencyMs > 0L) {
                                if (isNotEmpty()) append(" · ")
                                append("${message.latencyMs}ms")
                            }
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = EmeraldSuccess,
                        )
                        IconButton(
                            onClick = onCopy,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "Copy response",
                                tint = SlateInkMuted,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
