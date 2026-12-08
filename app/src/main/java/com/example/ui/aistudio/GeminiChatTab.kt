package com.example.ui.aistudio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.ChatRolePreset
import com.example.ai.StudioModelTarget
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldContainer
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
    activeQueue: List<StudioModelTarget>,
    onSelectRole: (ChatRolePreset) -> Unit,
    onAttachCurrentPage: () -> Unit,
    onClearAttachment: () -> Unit,
    onSendMessage: (String) -> Unit,
    onRetryLastMessage: () -> Unit,
    onClearChat: () -> Unit,
    onCopyMessage: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var promptDraft by remember { mutableStateOf("") }

    val primaryTargetLabel = activeQueue.firstOrNull()?.let { "${it.providerBadge} · ${it.displayName}" }
        ?: "No AI paired"

    LaunchedEffect(uiState.chatMessages.size, uiState.isSendingChat) {
        val total = uiState.chatMessages.size + if (uiState.isSendingChat) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Role Preset Selector Bar
        Surface(
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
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
                        primaryModelLabel = primaryTargetLabel,
                        queueSize = activeQueue.size,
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
                        cm?.setPrimaryClip(ClipData.newPlainText("AI Response", message.text))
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
                            text = if (activeQueue.size > 1) {
                                "Thinking via $primaryTargetLabel (+${activeQueue.size - 1} backup models)…"
                            } else {
                                "$primaryTargetLabel is thinking…"
                            },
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
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = uiState.chatError,
                                style = MaterialTheme.typography.bodySmall,
                                color = TargetRed,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (uiState.chatMessages.any { it.isUser }) {
                                    TextButton(
                                        onClick = onRetryLastMessage,
                                        modifier = Modifier.testTag("chat_retry_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Refresh,
                                            contentDescription = null,
                                            tint = CobaltPrimary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Retry with Next Model", color = CobaltPrimary)
                                    }
                                }
                                TextButton(onClick = onOpenSettings) {
                                    Text("Manage Keys", color = SlateInk)
                                }
                            }
                        }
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
                            .size(48.dp)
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
    primaryModelLabel: String,
    queueSize: Int,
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
                Column {
                    Text(
                        text = "${role.title} · $primaryModelLabel",
                        style = MaterialTheme.typography.titleSmall,
                        color = SlateInk,
                    )
                    if (queueSize > 1) {
                        Text(
                            text = "Automatic failover active across $queueSize models — never stuck on busy servers",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldSuccess,
                        )
                    }
                }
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
        val bubbleShape = RoundedCornerShape(
            topStart = 20.dp,
            topEnd = 20.dp,
            bottomStart = if (message.isUser) 20.dp else 6.dp,
            bottomEnd = if (message.isUser) 6.dp else 20.dp,
        )
        Surface(
            shape = bubbleShape,
            color = if (message.isUser) Color.Transparent else StudioSurface,
            border = if (message.isUser) null else BorderStroke(1.dp, StudioBorder),
            shadowElevation = if (message.isUser) 3.dp else 1.dp,
            modifier = Modifier
                .widthIn(max = 640.dp)
                .then(
                    if (message.isUser) {
                        Modifier
                            .clip(bubbleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(CobaltPrimary, Color(0xFF4F46E5)),
                                ),
                            )
                    } else {
                        Modifier
                    },
                ),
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

                if (!message.isUser && !message.failoverNote.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = EmeraldContainer,
                    ) {
                        Text(
                            text = "Auto-failover: ${message.failoverNote}",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldSuccess,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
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
                            if (!message.providerBadge.isNullOrBlank()) append(message.providerBadge)
                            if (!message.modelUsed.isNullOrBlank()) {
                                if (isNotEmpty()) append(" · ")
                                append(message.modelUsed)
                            }
                            if (message.latencyMs != null && message.latencyMs > 0L) {
                                if (isNotEmpty()) append(" · ")
                                append("${message.latencyMs}ms")
                            }
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = EmeraldSuccess,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = onCopy,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "Copy response",
                                tint = SlateInkMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
